package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Records all work open to a resident at the moment one job ends or its tool is about to be returned.
 * It only reads published owners: it posts no turn and nothing in the run depends on it. */
final class SettlementBoard {
    private final SettlementOpening opening;
    private final SettlementAdmission owners;
    private final SettlementFields fields;
    private final SettlementTimber forest;
    private final SettlementMining mines;
    private final List<Map<String, Object>> audit = new ArrayList<>();
    private record Post(String kind, String place, boolean leaving) { }
    private Map<SubjectId, Post> posts = Map.of();
    private List<Object> seen = List.of();

    SettlementBoard(SettlementOpening opening, SettlementAdmission owners, SettlementFields fields, SettlementTimber forest, SettlementMining mines) {
        this.opening = opening;
        this.owners = owners;
        this.fields = fields;
        this.forest = forest;
        this.mines = mines;
    }

    List<Map<String, Object>> audit() { return List.copyOf(audit); }

    /** Called after the tick has closed, so every publication of that tick is visible. */
    void observe(long tick) {
        var people = opening.population.view();
        var current = List.<Object>of(fields.state().jobs(), forest.state().jobs(), mines.state().jobs(), opening.logistics.jobs(), people);
        boolean same = seen.size() == current.size();
        for (int i = 0; same && i < seen.size(); i++) same = seen.get(i) == current.get(i);
        if (same) return;
        seen = current;
        var next = new TreeMap<SubjectId, Post>();
        people.people().forEach((id, person) -> person.production().ifPresent(job ->
                next.put(id, new Post("PRODUCTION", job.station().id().value(), false))));
        fields.state().jobs().forEach((id, job) -> next.put(id, new Post("AGRICULTURE", job.site().value(), returning(job.phase().name()))));
        forest.state().jobs().forEach((id, job) -> next.put(id, new Post("FORESTRY", "forest", returning(job.phase().name()))));
        mines.state().jobs().forEach((id, job) -> next.put(id, new Post("EXTRACTION", "mine", returning(job.phase().name()))));
        opening.logistics.jobs().forEach((id, job) -> next.put(id, new Post("LOGISTICS", job.request().value(), false)));
        for (var id : opening.authorities.keySet()) {
            var before = posts.get(id);
            var now = next.get(id);
            if (Objects.equals(before, now)) continue;
            if (now != null && now.leaving() && (before == null || !before.leaving())) audit.add(moment(tick, id, "LEAVING", now, true));
            else if (now == null && before != null) audit.add(moment(tick, id, "FREE", before, true));
            else if (now != null && !now.leaving() && (before == null || !before.kind().equals(now.kind()) || !before.place().equals(now.place())))
                audit.add(moment(tick, id, "TOOK", now, false));
        }
        posts = next;
    }

    private static boolean returning(String phase) {
        return phase.equals("TO_RETURN_TOOL") || phase.equals("RETURN_TOOL") || phase.equals("RELEASE_TOOL")
                || phase.equals("CLEARING") || phase.equals("RELEASING");
    }

    private Map<String, Object> moment(long tick, SubjectId id, String event, Post post, boolean board) {
        var at = opening.bodies.get(id).body().location().supportingSurface();
        var row = new TreeMap<String, Object>();
        row.put("tick", tick);
        row.put("actor", id.value());
        row.put("event", event);
        row.put("kind", post.kind());
        row.put("place", post.place());
        row.put("at", position(at));
        if (!board) return row;
        var profile = opening.state.people.stream().filter(value -> value.id().equals(id)).findFirst().orElseThrow();
        row.put("able", Arrays.stream(HumanCapability.values()).filter(value -> profile.capability(value) > 0).map(Enum::name).toList());
        var offers = new ArrayList<Map<String, Object>>();
        fieldWork(at, offers);
        haulage(at, offers);
        extraction(at, tick, offers);
        stations(at, tick, offers);
        row.put("offers", offers);
        return row;
    }

    private static List<Integer> position(SurfaceAnchor at) { return List.of(at.support().x(), at.support().y(), at.support().z()); }

    private static Map<String, Object> offer(String kind, String place, long amount, SurfaceAnchor from, SurfaceAnchor at) {
        var result = new TreeMap<String, Object>();
        result.put("kind", kind);
        result.put("place", place);
        result.put("amount", amount);
        result.put("distance", from.manhattanDistance(at));
        return result;
    }

    /** Cells nobody works at yet, with the harvest limited to what the accepted plan still asks for. */
    private void fieldWork(SurfaceAnchor from, List<Map<String, Object>> offers) {
        var state = fields.state();
        var scope = CultivationProductionRequests.staffingScope(opening.state.world, state, owners.stock(), fields.surveys());
        for (var site : new TreeMap<>(state.fields().declarations()).values()) {
            var cycle = state.fields().cycle(site.id());
            var occupied = scope.occupied().getOrDefault(site.id(), Set.of());
            long ripe = 0;
            long bare = 0;
            SurfaceAnchor nearest = null;
            for (var cell : cycle.layout().cells()) {
                var condition = cycle.cell(cell.id());
                if (occupied.contains(cell.id()) || condition.crop() == ResourceFieldCycle.Crop.GROWING || !cycle.workAvailable(cell.id())
                        || state.fields().hasPendingCellMutation(site.id(), cell.id())
                        || !FieldWorkDemand.allowed(cycle, cell.id(), scope.permits(site.id(), cell.id()))) continue;
                if (condition.crop() == ResourceFieldCycle.Crop.MATURE) ripe++;
                else bare++;
                if (nearest == null || from.manhattanDistance(cell.workstation()) < from.manhattanDistance(nearest)) nearest = cell.workstation();
            }
            if (nearest == null) continue;
            var row = offer("AGRICULTURE", site.id().value(), ripe + bare, from, nearest);
            row.put("ripe", ripe);
            row.put("workers", state.jobs().values().stream().filter(job -> job.site().equals(site.id()) && !returning(job.phase().name())).count());
            offers.add(row);
        }
    }

    private Optional<SurfaceAnchor> contact(SubjectId container) {
        return opening.port(container).container().storage().map(storage -> storage.endpoint().station());
    }

    private void haulage(SurfaceAnchor from, List<Map<String, Object>> offers) {
        var jobs = opening.logistics.jobs().values();
        for (var open : opening.deliveries) {
            var need = open.remainingAfter(jobs, owners.stock().allocations()).orElse(null);
            if (need == null) continue;
            SurfaceAnchor target = need.route() instanceof CargoDeliveryNeed.Supply supply ? supply.receiving().station()
                    : need.route() instanceof CargoDeliveryNeed.Relocate move ? move.receiving().station() : null;
            SurfaceAnchor pickup = null;
            long stock = 1;
            if (need.route() instanceof CargoDeliveryNeed.Collect collect) pickup = collect.pickup().station();
            else if (need.route() instanceof CargoDeliveryNeed.Drain drain) pickup = drain.pickup().station();
            else if (need.route() instanceof CargoDeliveryNeed.Relocate move) pickup = move.pickup().station();
            else if (need.payload() instanceof CargoDeliveryNeed.Material material) {
                var sources = OwnedStockAvailability.withdrawable(opening.state.world, opening.state.home, owners.stock().resources(),
                        opening.state.storage, material.kind(), true);
                var receiver = target;
                pickup = sources.stream().map(ResourceStorageSelection.Source::contact)
                        .min(Comparator.comparingLong(value -> value.manhattanDistance(receiver))).orElse(null);
                stock = sources.stream().mapToLong(ResourceStorageSelection.Source::quantity).sum();
            } else if (need.payload() instanceof CargoDeliveryNeed.Equipment exact && opening.tools.get(exact.item().subject()) instanceof ExactEquipmentState tool
                    && tool.item().custody() instanceof InventoryCustody.ContainerSlot slot) pickup = contact(slot.containerId()).orElse(null);
            if (pickup == null) continue;
            var material = need.payload() instanceof CargoDeliveryNeed.Material value ? value : null;
            var row = offer("LOGISTICS", need.id().value(), material == null ? 1 : material.quantity(), from, pickup);
            row.put("item", material == null ? "tool" : material.kind());
            row.put("useful", material == null ? 1 : material.usefulQuantity());
            row.put("stock", stock);
            row.put("priority", need.priority().name());
            row.put("route", need.route().getClass().getSimpleName());
            row.put("pickup", position(pickup));
            if (target != null) row.put("haul", pickup.manhattanDistance(target));
            need.timing().ifPresent(timing -> row.put("usefulBy", timing.usefulByTick()));
            offers.add(row);
        }
    }

    private void extraction(SurfaceAnchor from, long tick, List<Map<String, Object>> offers) {
        var rules = opening.state.world.ruleset();
        var wood = forest.state();
        int places = TimberProductionRequests.staffing(owners.stock(), wood, rules, opening.living(), opening.equipment(), tick).positions() - wood.jobs().size();
        var taken = new HashSet<Object>();
        wood.jobs().values().forEach(job -> job.work().ifPresent(work -> taken.add(work.felling().tree().id())));
        if (places > 0) wood.sources().values().stream().filter(source -> source.tree().remaining() > 0 && !taken.contains(source.tree().declaration().id()))
                .map(source -> new SurfaceAnchor(source.tree().declaration().logs().position(source.tree().declaration().origin(), 0)))
                .min(Comparator.comparingLong(from::manhattanDistance)).ifPresent(tree -> offers.add(offer("FORESTRY", "forest", places, from, tree)));
        var state = mines.state();
        var policy = rules.labour().entries().get(ResidentWorkKind.EXTRACTION);
        int faces = policy == null ? 0 : MiningProductionRequests.staffingTarget(owners.stock(), state, policy.targetWorkers()) - state.jobs().size();
        if (faces > 0) state.sources().values().stream().filter(source -> source.surface().isPresent())
                .flatMap(source -> MiningSurface.footprint(source.deposit()).stream()).map(SurfaceAnchor::new)
                .min(Comparator.comparingLong(from::manhattanDistance)).ifPresent(face -> offers.add(offer("EXTRACTION", "mine", faces, from, face)));
    }

    private void stations(SurfaceAnchor from, long tick, List<Map<String, Object>> offers) {
        var attended = new HashSet<SubjectId>();
        opening.population.view().people().values().forEach(person -> person.production().ifPresent(job -> attended.add(job.station().id())));
        for (var station : opening.stations())
            if (!attended.contains(station.station().id()) && StationSupplyPlanning.readyForStaffing(opening.state.world.ruleset(), station, owners.stock(),
                    opening.equipment(), opening.living(), tick, opening.arrivedSupplies(), opening.approachingSupplies(tick)))
                offers.add(offer("PRODUCTION", station.station().id().value(), 1, from, station.station().workerStation()));
    }
}
