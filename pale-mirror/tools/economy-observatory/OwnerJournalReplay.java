import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.*;

/** Offline replay of the captured, independent owner journals. No game or database connection. */
final class OwnerJournalReplay {
    private static final Gson JSON = new GsonBuilder().serializeNulls().create();
    private static final long MAX_EVENTS = 250_000;
    private record Row(String owner, long sequence, long time, long offset, int length) { }
    private record Holding(String account, String custody, String economicOwner, String item, String lot) { }
    private record TickBounds(long lower, long upper) { }
    private final FrontierRuleset rules;
    private final Map<String, Object> states = new HashMap<>();
    private final Map<String, Long> sequences = new HashMap<>();
    private final Map<SubjectId, ResourceStockState> stocks = new HashMap<>();
    private final Map<SubjectId, SettlementEconomyState> economies = new HashMap<>();
    private final Map<SubjectId, LogisticsOwnerState> logistics = new HashMap<>();
    private final Map<SubjectId, ProductionStationOwnerState> stations = new TreeMap<>();
    private final Set<String> unavailable = new TreeSet<>();
    private final Map<CanonicalOwnerId, String> ownerIds = new HashMap<>();
    private final NavigableMap<Long, Long> ticks = new TreeMap<>();
    private final Map<SubjectId, Map<String, Object>> lastStation = new HashMap<>();
    private final BufferedWriter observations;
    private final BufferedWriter balances;
    private final BufferedWriter timeline;

    private OwnerJournalReplay(FrontierRuleset rules, Path panel, Path output) throws IOException {
        this.rules = rules;
        Files.createDirectory(output);
        observations = Files.newBufferedWriter(output.resolve("observations.jsonl"));
        balances = Files.newBufferedWriter(output.resolve("holdings.jsonl"));
        timeline = Files.newBufferedWriter(output.resolve("stations.jsonl"));
        try (var rows = Files.lines(panel)) {
            for (String row : (Iterable<String>) rows::iterator) {
                var value = JsonParser.parseString(row).getAsJsonObject();
                ticks.put(value.get("revision").getAsLong(), value.get("tick").getAsLong());
            }
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 4 || args.length > 5) throw new IllegalArgumentException("capture-dir panel-jsonl output-dir ruleset [independent-closing-dir]");
        var replay = new OwnerJournalReplay(FrontierRulesets.installed(args[3]), Path.of(args[1]), Path.of(args[2]));
        try {
            replay.read(Path.of(args[0]), args.length == 5 ? Optional.of(Path.of(args[4])) : Optional.empty());
        } finally {
            replay.observations.close(); replay.balances.close(); replay.timeline.close();
        }
    }

    private void read(Path path, Optional<Path> independentClosing) throws Exception {
        var opening = new HashMap<String, Long>();
        long openingTick;
        try (var coverage = Files.newBufferedReader(path.resolve("coverage.jsonl"))) {
            var receipt = JsonParser.parseString(coverage.readLine()).getAsJsonObject();
            var initial = receipt.getAsJsonObject("initial");
            openingTick = receipt.getAsJsonObject("after").get("last_tick").getAsLong();
            initial.entrySet().forEach(entry -> opening.put(entry.getKey(), entry.getValue().getAsLong()));
        }
        try (var rows = Files.lines(path.resolve("opening-snapshots.tsv"))) {
            for (String row : (Iterable<String>) rows::iterator) {
                var fields = row.split("\t", -1);
                update(fields[0], Long.parseLong(fields[1]), snapshot(fields[0], bytes(fields)));
            }
        }
        if (!states.keySet().equals(opening.keySet())) throw new IllegalArgumentException("opening owner identity mismatch");
        var journal = path.resolve("events.tsv");
        var later = new ArrayList<Row>();
        try (var reader = Files.newBufferedReader(journal, StandardCharsets.US_ASCII)) {
            long offset = 0;
            String line;
            while ((line = reader.readLine()) != null) {
                int length = line.length();
                var fields = line.split("\t", -1);
                long sequence = Long.parseLong(fields[1]);
                if (sequence <= opening.get(fields[0])) {
                    apply(fields, false, 0);
                } else {
                    if (later.size() >= MAX_EVENTS) throw new IllegalArgumentException("offline event window exceeds bound");
                    later.add(new Row(fields[0], sequence, millis(fields[2]), offset, length));
                }
                offset = Math.addExact(offset, Math.addExact(length, 1));
            }
        }
        try (var file = new RandomAccessFile(journal.toFile(), "r")) {
            for (var entry : opening.entrySet()) {
                if (!Objects.equals(sequences.get(entry.getKey()), entry.getValue())) unavailable.add(entry.getKey());
            }
            holdings("opening");
            long openingTime = ticks.entrySet().stream().filter(entry -> entry.getValue() >= openingTick).findFirst().orElseThrow().getKey();
            stationFacts(null, openingTime, null, -1, null);
            // The database clock establishes only an observation order across owners.
            // A single owner is always replayed in its persisted sequence order.
            var queues = new TreeMap<String, ArrayDeque<Row>>();
            later.sort(Comparator.comparing(Row::owner).thenComparingLong(Row::sequence));
            for (var row : later) queues.computeIfAbsent(row.owner(), ignored -> new ArrayDeque<>()).add(row);
            var ready = new PriorityQueue<Row>(Comparator.comparingLong(Row::time).thenComparing(Row::owner));
            for (var queue : queues.values()) ready.add(queue.remove());
            while (!ready.isEmpty()) {
                var row = ready.remove(); file.seek(row.offset());
                byte[] bytes = new byte[row.length()]; file.readFully(bytes);
                apply(new String(bytes, StandardCharsets.US_ASCII).split("\t", -1), true, row.time());
                var queue = queues.get(row.owner()); if (!queue.isEmpty()) ready.add(queue.remove());
            }
            if (independentClosing.isPresent()) independentClosing(independentClosing.orElseThrow());
            holdings("closing");
            write(observations, Map.of("type", "coverage", "unavailableOwners", unavailable, "sequences", sequences,
                    "independentClosing", independentClosing.isPresent()));
        }
    }

    /** Read an independently acquired endpoint and replay any additional
     * accepted effects needed to reach its per-owner sequence boundary. */
    private void independentClosing(Path endpoint) throws IOException {
        var independent = new HashMap<String, ResourceStockState>();
        var cursor = new HashMap<String, Long>();
        try (var rows = Files.lines(endpoint.resolve("snapshots.tsv"))) {
            for (String row : (Iterable<String>) rows::iterator) {
                var fields = row.split("\t", -1);
                if (!fields[0].startsWith("fungible-stock-")) continue;
                independent.put(fields[0], ResourceStockCodec.snapshot(bytes(fields)));
                cursor.put(fields[0], Long.parseLong(fields[1]));
            }
        }
        // The closing capture keeps all events after the earlier of the
        // previous cursor and its snapshot. Order is guaranteed per owner;
        // station timeline is deliberately not extended from mixed boundaries.
        try (var rows = Files.lines(endpoint.resolve("events.tsv"))) {
            for (String row : (Iterable<String>) rows::iterator) {
                var fields = row.split("\t", -1); String owner = fields[0];
                if (!independent.containsKey(owner)) continue;
                long next = Long.parseLong(fields[1]);
                if (next > cursor.get(owner)) {
                    if (next != cursor.get(owner) + 1) { unavailable.add(owner); continue; }
                    independent.put(owner, independent.get(owner).apply(ResourceStockCodec.event(bytes(fields))));
                    cursor.put(owner, next);
                }
                if (next > sequences.get(owner) && !unavailable.contains(owner)) {
                    long time = millis(fields[2]);
                    if (next != sequences.get(owner) + 1) { unavailable.add(owner); continue; }
                    var before = (ResourceStockState) states.get(owner); var effect = ResourceStockCodec.event(bytes(fields));
                    var after = before.apply(effect);
                    if (!before.resources().equals(after.resources())) effects(owner, next, time, before, after, effect);
                    update(owner, next, after);
                }
            }
        }
        var checked = new ArrayList<String>();
        for (var entry : independent.entrySet()) {
            String owner = entry.getKey(); var state = entry.getValue();
            if (unavailable.contains(owner) || !Objects.equals(cursor.get(owner), sequences.get(owner))
                    || !state.resources().equals(((ResourceStockState) states.get(owner)).resources())) {
                unavailable.add(owner); continue;
            }
            checked.add(owner);
            for (var holding : holdings(state).entrySet()) write(balances, Map.of("boundary", "independentClosing", "town", state.owner().subject().value(),
                    "stockOwner", owner, "holding", holding.getKey(), "quantity", holding.getValue()));
        }
        write(observations, Map.of("type", "endpoint", "checkedStockOwners", checked, "closingCursors", cursor));
    }

    private static byte[] bytes(String[] fields) { return HexFormat.of().parseHex(fields[3]); }
    private static long millis(String value) {
        return OffsetDateTime.parse(value.replace(' ', 'T')).toInstant().toEpochMilli();
    }
    private static Object snapshot(String pid, byte[] data) {
        if (pid.startsWith("production-station-")) return ProductionStationOwnerCodec.snapshot(data);
        if (pid.startsWith("fungible-stock-")) return ResourceStockCodec.snapshot(data);
        if (pid.startsWith("logistics-")) return LogisticsOwnerCodec.snapshot(data);
        if (pid.startsWith("settlement-economy-")) return SettlementEconomyCodec.snapshot(data);
        throw new IllegalArgumentException("unsupported owner " + pid);
    }
    private void update(String pid, long sequence, Object state) {
        states.put(pid, state); sequences.put(pid, sequence);
        switch (state) {
            case ResourceStockState stock -> { stocks.put(stock.owner().subject(), stock); ownerIds.put(stock.owner(), pid); }
            case ProductionStationOwnerState station -> { stations.put(station.station().id(), station); ownerIds.put(station.owner(), pid); }
            case SettlementEconomyState economy -> { economies.put(economy.owner().subject(), economy); ownerIds.put(economy.owner(), pid); }
            case LogisticsOwnerState carrier -> { logistics.put(carrier.owner().subject(), carrier); ownerIds.put(carrier.owner(), pid); }
            default -> throw new IllegalArgumentException("unsupported owner state");
        }
    }
    private void apply(String[] fields, boolean observe, long time) throws IOException {
        String pid = fields[0]; long sequence = Long.parseLong(fields[1]);
        if (unavailable.contains(pid) || sequence <= sequences.get(pid)) return;
        if (sequence != sequences.get(pid) + 1) {
            unavailable.add(pid);
            write(observations, Map.of("type", "gap", "owner", pid, "from", sequences.get(pid) + 1, "until", sequence));
            return;
        }
        Object previous = states.get(pid); byte[] data = bytes(fields);
        SubjectId town;
        Object next; String stockOperation = null;
        switch (previous) {
            case ResourceStockState stock -> {
                var event = ResourceStockCodec.event(data); var updated = stock.apply(event);
                stockOperation = event.operation().toString();
                if (observe && !stock.resources().equals(updated.resources())) effects(pid, sequence, time, stock, updated, event);
                town = stock.owner().subject(); next = updated;
            }
            case ProductionStationOwnerState station -> {
                next = ProductionStationOwnerCodec.event(data).apply(station); town = station.home();
            }
            case SettlementEconomyState economy -> {
                next = SettlementEconomyCodec.event(data).apply(economy); town = economy.owner().subject();
            }
            case LogisticsOwnerState carrier -> {
                next = LogisticsOwnerCodec.event(data).apply(carrier); town = carrier.owner().subject();
            }
            default -> throw new IllegalArgumentException("unsupported owner event");
        }
        update(pid, sequence, next);
        if (observe) stationFacts(town, time, pid, sequence, stockOperation);
    }

    private static Map<Holding, Integer> holdings(ResourceStockState state) {
        var result = new HashMap<Holding, Integer>(); var ledger = state.resources();
        for (var account : ledger.accounts().values()) for (var entry : account.lotQuantities().entrySet()) {
            var lot = ledger.lots().get(entry.getKey());
            result.put(new Holding(account.id().value(), account.custody().toString(), lot.economicOwnerId().value(),
                    lot.itemKind(), lot.id().value()), entry.getValue());
        }
        return result;
    }
    private void holdings(String boundary) throws IOException {
        for (var entry : stocks.entrySet()) for (var holding : holdings(entry.getValue()).entrySet()) {
            write(balances, Map.of("boundary", boundary, "town", entry.getKey().value(), "stockOwner", ownerIds.get(entry.getValue().owner()),
                    "holding", holding.getKey(), "quantity", holding.getValue()));
        }
    }
    private void effects(String pid, long sequence, long time, ResourceStockState before, ResourceStockState after, ResourceStockChange effect) throws IOException {
        var old = holdings(before); var updated = holdings(after);
        var keys = new HashSet<>(old.keySet()); keys.addAll(updated.keySet());
        var postings = new ArrayList<Map<String, Object>>();
        for (var holding : keys) {
            int delta = updated.getOrDefault(holding, 0) - old.getOrDefault(holding, 0);
            if (delta != 0) postings.add(Map.of("holding", holding, "delta", delta));
        }
        if (postings.isEmpty()) return;
        var event = new LinkedHashMap<String, Object>();
        event.put("type", "effect"); event.put("owner", pid); event.put("sequence", sequence);
        event.put("operation", effect.operation().toString()); event.put("kind", effect.getClass().getSimpleName());
        event.put("town", before.owner().subject().value()); event.put("observedMillis", time);
        event.put("ticks", bounds(time)); event.put("postings", postings);
        event.put("references", effectReferences(effect));
        write(observations, event);
    }
    /** Only a stock effect that changed the ledger is projected here. In particular, a HOT prepare is not an effect. */
    private static Map<String, Object> effectReferences(ResourceStockChange effect) {
        var references = new LinkedHashMap<String, Object>();
        switch (effect) {
            case StationStockCold cold -> stationReferences(references, cold.use());
            case ResourceStockNativeChange.Observed observed -> {
                if (observed.request().effect() instanceof StationStockNative station)
                    stationReferences(references, station.use());
            }
            case ResourceStockColdChange.Transfer transfer -> transferReferences(references, transfer.access(), transfer.order());
            case ResourceStockColdChange.MobileTransfer transfer -> transferReferences(references, transfer.access(), transfer.order());
            case ResourceStockColdChange.Consume consume -> {
                references.put("action", "CONSUME");
                references.put("actor", consume.actor().id().value());
            }
            case ResourceStockChange.Observed observed -> {
                switch (observed.request()) {
                    case ResourceStockChange.Transfer transfer -> transferReferences(references, transfer.access(), transfer.order());
                    case ResourceStockSourceTransfer transfer -> transferReferences(references, transfer.access(), transfer.order());
                    case ResourceStockChange.Consume consume -> {
                        references.put("action", "CONSUME");
                        references.put("actor", consume.actuation().body().actorId().value());
                    }
                    default -> { }
                }
            }
            default -> { }
        }
        return references;
    }
    private static void transferReferences(Map<String, Object> references, ResourceStockChange.Borrow access,
            ActorResourceItemOrder order) {
        references.put("actor", order.actorId().value());
        references.put("request", order.ownerId().value());
        references.put("action", order instanceof ActorContainerItemOrder container ? container.direction().name() : "TRANSFER");
        access.economicUse().ifPresent(use -> references.put("step", use.step().value()));
        access.obligation().ifPresent(obligation -> {
            references.put("intent", obligation.consumer().resultKey());
            references.put("role", obligation.role().name());
            references.put("obligationQuantity", obligation.quantity());
        });
    }
    private static void stationReferences(Map<String, Object> references, StationStockUse use) {
        references.put("station", use.station().id().value());
        references.put("action", use.getClass().getSimpleName());
        var lots = new TreeMap<String, Integer>();
        use.lots().forEach((id, quantity) -> lots.put(id.value(), quantity));
        references.put("inputLots", lots);
        var operation = switch (use) {
            case StationStockUse.Recipe recipe -> recipe.operation();
            case StationStockUse.Manufacture manufacture -> manufacture.operation();
            case StationStockUse.Repair repair -> repair.operation();
            case StationStockUse.Fuel fuel -> {
                fuel.intent().ifPresent(intent -> references.put("intent", intent.resultKey()));
                yield null;
            }
        };
        if (operation != null) {
            references.put("order", operation.orderId().value());
            references.put("productionOperation", operation.id().value().value());
            references.put("recipe", operation.recipeId().value());
            references.put("output", operation.outputId().value());
            operation.intent().ifPresent(intent -> references.put("intent", intent.resultKey()));
        }
    }
    private TickBounds bounds(long time) {
        var lower = ticks.floorEntry(time); var upper = ticks.ceilingEntry(time);
        return new TickBounds(lower == null ? -1 : lower.getValue(), upper == null ? -1 : upper.getValue());
    }
    private Map<String, Long> port(ProductionStationOwnerState station, ResourceStockState stock, ActorContainerItemOrder.StationPort port, boolean free) {
        var quantities = new TreeMap<String, Long>();
        if (port == ActorContainerItemOrder.StationPort.FUEL && station.station().fuelSlot().isEmpty()) return quantities;
        var account = stock.resources().accounts().get(ContainerResourceAccounts.id(station.station().custody(port)));
        if (account == null) return quantities;
        for (var entry : account.lotQuantities().entrySet()) {
            var lot = stock.resources().lots().get(entry.getKey());
            quantities.merge(lot.itemKind(), (long) entry.getValue(), Math::addExact);
        }
        if (free) quantities.replaceAll((kind, amount) -> (long) stock.resources().unclaimedQuantity(account.id(), station.home(), kind));
        return quantities;
    }
    private void stationFacts(SubjectId town, long time, String eventOwner, long eventSequence, String stockOperation) throws IOException {
        for (var station : stations.values()) {
            if (town != null && !station.home().equals(town)) continue;
            var stock = stocks.get(station.home()); if (stock == null || unavailable.contains(ownerIds.get(stock.owner())) || unavailable.contains(ownerIds.get(station.owner()))) continue;
            var owner = station.owner(); var order = station.supply(); var operation = station.machine().operation();
            var facts = new LinkedHashMap<String, Object>();
            facts.put("town", station.home().value()); facts.put("station", station.station().id().value());
            facts.put("order", order.map(value -> value.output().value()).orElse(null));
            facts.put("recipe", order.map(value -> value.recipe().value()).orElse(null));
            facts.put("orderMaterials", order.map(StationSupplyOrder::materials).orElse(Map.of()));
            facts.put("retained", order.filter(value -> stock.allocations().retains(owner, value.output())).isPresent());
            var step = stock.allocations().plan().flatMap(value -> value.step(owner));
            facts.put("step", step.map(value -> value.id().value()).orElse(null));
            facts.put("stepPhase", step.map(value -> value.phase().name()).orElse(null));
            facts.put("stepMaterials", step.map(SettlementProductionPlan.Step::materials).orElse(Map.of()));
            facts.put("stepFuels", step.map(SettlementProductionPlan.Step::fuels).orElse(Map.of()));
            facts.put("restock", stock.allocations().plan().stream().flatMap(value -> value.steps().stream())
                    .filter(value -> value.producer().equals(owner) && value.phase() == SettlementProductionPlan.Phase.RESTOCK)
                    .map(value -> Map.of("id", value.id().value(), "materials", value.materials(), "fuels", value.fuels())).toList());
            var remaining = new TreeMap<String, Long>();
            stock.allocations().remaining().forEach((use, amount) -> { if (use.producer().equals(owner)) remaining.merge(use.item(), amount, Math::addExact); });
            facts.put("remainingAssignments", remaining);
            var warehouse = new TreeMap<String, Long>();
            for (var account : stock.resources().accounts().values()) {
                if (!(account.custody() instanceof ResourceCustody.Container container) || !container.section().equals(ContainerSectionId.STOCK)) continue;
                var source = stock.sources().containers().get(container.containerId());
                if (source == null || !source.available()) continue;
                var kinds = new TreeSet<String>();
                for (var lot : account.lotQuantities().keySet()) kinds.add(stock.resources().lots().get(lot).itemKind());
                for (var kind : kinds) warehouse.merge(kind, (long) stock.resources().unclaimedQuantity(account.id(), station.home(), kind), Math::addExact);
            }
            facts.put("warehouseUnclaimed", warehouse);
            facts.put("unassigned", new TreeMap<>(stock.allocations().unassigned()));
            var carrier = logistics.get(station.home());
            var couriers = new ArrayList<Map<String, Object>>();
            if (carrier != null && !unavailable.contains(ownerIds.get(carrier.owner()))) {
                for (var job : carrier.jobs().values().stream().sorted(Comparator.comparing(LogisticsJob::actor)).toList()) {
                    if (!job.requester().equals(owner) || !(job.cargo() instanceof LogisticsJob.Materials materials)) continue;
                    var trip = materials.trip();
                    var portion = (ActorContainerItemOrder.Portion.Fungible) trip.place().portion();
                    var entry = new LinkedHashMap<String, Object>();
                    entry.put("actor", job.actor().value()); entry.put("request", job.request().value()); entry.put("phase", job.phase().name());
                    entry.put("step", job.economicUse().map(use -> use.step().value()).orElse(null));
                    entry.put("item", portion.itemKind()); entry.put("plannedLots", portion.lotQuantities().toString());
                    entry.put("source", trip.take().containerEndpoint().toString()); entry.put("destination", trip.place().containerEndpoint().toString());
                    couriers.add(entry);
                }
                facts.put("couriers", couriers);
            } else facts.put("couriers", null);
            facts.put("input", port(station, stock, ActorContainerItemOrder.StationPort.INPUT, false));
            facts.put("freeInput", port(station, stock, ActorContainerItemOrder.StationPort.INPUT, true));
            facts.put("fuel", port(station, stock, ActorContainerItemOrder.StationPort.FUEL, false));
            facts.put("freeFuel", port(station, stock, ActorContainerItemOrder.StationPort.FUEL, true));
            facts.put("output", port(station, stock, ActorContainerItemOrder.StationPort.OUTPUT, false));
            facts.put("combustionStart", station.machine().combustion().map(FuelCombustion::startedAtTick).orElse(null));
            facts.put("combustionEnd", station.machine().combustion().map(FuelCombustion::endsAtTick).orElse(null));
            facts.put("worker", station.worker().map(value -> value.execution().actorId().value()).orElse(null));
            facts.put("operation", operation.map(value -> value.id().value().value()).orElse(null));
            facts.put("transformed", operation.filter(ProductionOperation::transformed).isPresent());
            facts.put("pending", station.pending().isPresent());
            var economy = economies.get(station.home());
            facts.put("productionPermissions", economy == null || unavailable.contains(ownerIds.get(economy.owner())) ? null : economy.permissions().workers(ResidentWorkKind.PRODUCTION).stream().map(SubjectId::value).sorted().toList());
            // Readiness is diagnostic at an assumed worker speed. A DB timestamp
            // brackets rather than proves the game tick, especially for ignition.
            var bound = bounds(time);
            long ignition = station.machine().combustion().map(FuelCombustion::startedAtTick).orElse(0L);
            if (bound.lower() >= ignition && bound.upper() >= bound.lower()) {
                boolean lower = StationSupplyPlanning.ready(rules, station, stock, List.of(), 1000, bound.lower());
                boolean upper = StationSupplyPlanning.ready(rules, station, stock, List.of(), 1000, bound.upper());
                facts.put("ready1000", lower == upper ? lower : null);
            } else facts.put("ready1000", null);
            if (order.isPresent() && order.orElseThrow().maintenance().isEmpty()) {
                var supply = order.orElseThrow(); var recipe = rules.production().require(supply.recipe());
                facts.put("firstBatchInputsReady", supply.readyBatch(recipe, stock, station.station(), station.home()).isPresent());
                boolean space = recipe.outcome() instanceof ProductionRecipeOutcome.Fungible
                        ? StationOutputCapacity.remaining(stock.resources(), station.station(), station.home(), recipe.product().itemKind()) >= recipe.product().quantity()
                        : !stock.resources().accounts().containsKey(ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.OUTPUT)));
                facts.put("outputSpaceReady", space);
                if (!recipe.requiresCombustion()) facts.put("firstBatchHeatReady", true);
                else if (bound.lower() >= ignition && bound.upper() >= bound.lower()) {
                    long required = ProductionFuelPolicy.batchBurnTicks(rules.workCatalog(), recipe, 1000);
                    long earlyHeat = StationSupplyPlanning.heatAtPort(rules.production(), station, stock, bound.lower());
                    long lateHeat = StationSupplyPlanning.heatAtPort(rules.production(), station, stock, bound.upper());
                    facts.put("firstBatchHeatReady", (earlyHeat >= required) == (lateHeat >= required) ? earlyHeat >= required : null);
                    long unlit = earlyHeat - station.machine().burnRemaining(bound.lower());
                    if (unlit < required && station.machine().combustion().isPresent())
                        facts.put("readyUntilTick", station.machine().combustion().orElseThrow().endsAtTick() - (required - unlit));
                }
            }
            facts.put("rawShortfalls", stock.allocations().rawRequirements());
            facts.put("requiredAllocationBlocked", step.filter(value -> stock.allocations().shortfalls().contains(value.id())).isPresent());
            if (facts.equals(lastStation.get(station.station().id()))) continue;
            lastStation.put(station.station().id(), new LinkedHashMap<>(facts));
            facts.put("observedMillis", time); facts.put("ticks", bound);
            facts.put("stockRevision", stock.revision()); facts.put("stationRevision", station.revision());
            facts.put("eventOwner", eventOwner); facts.put("eventSequence", eventSequence); facts.put("stockOperation", stockOperation);
            write(timeline, facts);
        }
    }
    private static void write(BufferedWriter writer, Object value) throws IOException {
        writer.write(JSON.toJson(value)); writer.newLine();
    }
}
