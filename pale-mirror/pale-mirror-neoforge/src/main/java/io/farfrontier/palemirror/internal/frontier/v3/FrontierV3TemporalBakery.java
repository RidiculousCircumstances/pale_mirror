package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.Gson;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ProductionStationOwnerCodec;
import io.farfrontier.palemirror.frontier.v3.process.temporal.BreadWorkflowProtocol.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

/** External stage adapter. All methods except allowsStart run on the
 * game thread; callbacks only wake that thread. Temporal alone chooses stages. */
public final class FrontierV3TemporalBakery {
    private static final Gson JSON = new Gson();
    private static final int DISPATCH_BUFFER_ITEMS = 64;
    private static final int MAX_CHECKPOINT_BYTES = 8 * 1024 * 1024;
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(FrontierV3TemporalBakery.class);
    private record Key(String world, String station) { }
    private static final Map<Key, Map<String, Stage>> GRANTS = new ConcurrentHashMap<>();
    private record Saved(Order order, Stage remote, List<Observation> evidence, int baked, int stored, Set<String> receipts) { }
    private final Set<String> enabledHomes;
    private final Map<SubjectId, Entry> orders = new HashMap<>();
    private final Path path;
    private final FrontierBootstrap bootstrap;
    private final Runnable ready;
    private java.util.function.Consumer<SubjectId> outputReady = ignored -> { };
    void onOutputReady(java.util.function.Consumer<SubjectId> listener) { outputReady = Objects.requireNonNull(listener); }
    private final java.util.function.Supplier<java.util.UUID> incarnation;
    private final FrontierV3TemporalRequests http;
    private boolean closed;
    FrontierV3TemporalBakery(ServerLevel level, FrontierBootstrap bootstrap, Runnable ready, java.util.function.Supplier<java.util.UUID> incarnation) {
        this(level.getServer().getWorldPath(LevelResource.ROOT).resolve("frontier-v3/temporal-food.json"), bootstrap, ready, incarnation,
                System.getenv().getOrDefault("PM_TEMPORAL_PILOT_HOME", ""),
                URI.create(System.getenv().getOrDefault("PM_TEMPORAL_BRIDGE_URL", "http://127.0.0.1:8097")));
    }
    FrontierV3TemporalBakery(Path path, FrontierBootstrap bootstrap, Runnable ready, java.util.function.Supplier<java.util.UUID> incarnation, String home, URI endpoint) {
        this.bootstrap = bootstrap; this.ready = ready; this.incarnation = incarnation;
        this.path = path;
        enabledHomes = bootstrap.settlements().stream().map(settlement -> settlement.id().value())
                .filter(id -> home.equals("*") || home.equals(id)).collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (!home.isEmpty() && enabledHomes.isEmpty()) throw new IllegalArgumentException("unknown Temporal bakery settlement: " + home);
        if (!Set.of("127.0.0.1", "localhost").contains(endpoint.getHost())) throw new IllegalArgumentException("food bridge must be loopback");
        http = enabled() ? new FrontierV3TemporalRequests(endpoint) : null;
        try {
            if (Files.exists(path)) {
                if (Files.size(path) > MAX_CHECKPOINT_BYTES) throw new IllegalStateException("food checkpoint too large");
                for (var saved : JSON.fromJson(Files.readString(path), Saved[].class)) {
                    if (!saved.order().world().startsWith(bootstrap.worldId().value() + "@") || !enabledHomes.contains(saved.order().home()))
                        throw new IllegalStateException("food checkpoint needs the same world and an enabled home");
                    if (terminal(saved.remote())) continue;
                    var entry = new Entry(saved.order());
                    saved.evidence().forEach(value -> entry.evidence.put(value.stage(), value));
                    entry.baked = saved.baked(); entry.stored = saved.stored(); entry.receipts.addAll(saved.receipts());
                    orders.put(new SubjectId(saved.order().output()), entry);
                }
            }
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    public static boolean allowsStart(ProductionStationOwnerState state, ProductionOperation operation, ResidentAuthorityState.Grant worker) {
        if (state.machine().operation().filter(value -> value.samePlan(operation)).isPresent() && state.worker().equals(Optional.of(worker))) return true;
        var grant = GRANTS.get(new Key(state.owner().world().value(), state.station().id().value()));
        return grant == null || !grant.containsKey(operation.outputId().value()) || grant.get(operation.outputId().value()) == Stage.BAKE;
    }
    private static boolean terminal(Stage stage) { return stage == Stage.DONE || stage == Stage.NO_DELIVERY || stage == Stage.CANCELLED; }
    boolean enabled() { return !enabledHomes.isEmpty(); }
    /** One producing order overlaps a bounded quantity awaiting delivery.
     * Small completed batches do not each occupy an entire output buffer. */
    boolean manages(ProductionStationOwnerState state) {
        var retained = orders.values().stream().filter(entry -> entry.order.station().equals(state.station().id().value()) && !terminal(entry.remote)).toList();
        // Keep one bookkeeping place until the final workflow acknowledgement,
        // even when its whole quantity has already reached storage.
        return retained.stream().anyMatch(entry -> entry.remote != Stage.STORE)
                || retained.stream().mapToLong(entry -> Math.max(1, (entry.baked > 0 ? entry.baked : entry.plannedQuantity) - entry.stored)).sum() >= DISPATCH_BUFFER_ITEMS;
    }
    private boolean pilot(ProductionStationOwnerState state, StationSupplyOrder order) {
        if (!enabledHomes.contains(state.home().value())) return false;
        String product = bootstrap.ruleset().production().require(order.recipe()).product().itemKind();
        return product.equals("minecraft:bread")
                || bootstrap.ruleset().production().fuels().stream().anyMatch(fuel -> fuel.itemKind().equals(product));
    }
    boolean submit(ProductionStationOwnerState state, StationSupplyOrder order) {
        if (!pilot(state, order)) return false;
        if (manages(state)) return true;
        return submit(state, order, state.prepared(order));
    }
    boolean submit(ProductionStationOwnerState state, StationSupplyOrder order, ProductionStationOwnerState.Changed preparation) {
        if (!pilot(state, order)) return false;
        if (manages(state)) return true;
        state.prepared(order, Optional.of(preparation));
        var plan = Base64.getEncoder().encodeToString(ProductionStationOwnerCodec.event(preparation));
        // A cancellation before Prepare leaves the station revision unchanged.
        // A genuinely new submission must not query that closed workflow again.
        // The physical sequence stays in the encoded owner command; the external
        // execution identity is retained with Entry/Order for HTTP retries and
        // checkpoint recovery, independently of that station command.
        long attempt = Math.max(1, UUID.randomUUID().getMostSignificantBits() & Long.MAX_VALUE);
        orders.put(order.output(), new Entry(new Order(bootstrap.worldId().value() + "@" + incarnation.get(), state.home().value(), state.station().id().value(), attempt, order.output().value(), plan)));
        LOG.info("PM_TEMPORAL_BREAD planned={} batches={} materials={} workflow={}", order.output().value(), order.batches(), order.materials(),
                orders.get(order.output()).order.workflowId());
        ready.run(); return true;
    }
    Optional<StationSupplyOrder> prepare(ProductionStationOwnerState state) {
        if (!state.canPrepare()) return Optional.empty();
        var entry = orders.values().stream().filter(value -> value.order.station().equals(state.station().id().value()) && value.remote == Stage.SUPPLY).findFirst().orElse(null);
        if (entry == null) return Optional.empty();
        return ProductionStationOwnerCodec.event(Base64.getDecoder().decode(entry.order.plan())).supply();
    }
    Optional<ProductionStationOwnerState.Changed> preparationBasis(StationSupplyOrder order) {
        var entry = orders.get(order.output());
        return entry == null ? Optional.empty() : Optional.of(ProductionStationOwnerCodec.event(Base64.getDecoder().decode(entry.order.plan())));
    }
    private static Stage grant(ProductionStationOwnerState state) { return grant(state, false); }
    private static Stage grant(ProductionStationOwnerState state, boolean collecting) {
        var output = collecting ? state.machine().operation().map(ProductionOperation::outputId).or(() -> state.supply().map(StationSupplyOrder::output))
                : state.supply().map(StationSupplyOrder::output).or(() -> state.machine().operation().map(ProductionOperation::outputId));
        var grant = GRANTS.get(new Key(state.owner().world().value(), state.station().id().value()));
        if (grant == null) return null;
        return output.map(value -> grant.get(value.value())).orElse(null);
    }
    /** Staffing/approach is not permission to execute the recipe. */
    boolean allowsAppointment(ProductionStationOwnerState state) {
        var stage = grant(state); return stage == null || stage == Stage.SUPPLY || stage == Stage.BAKE;
    }
    boolean allowsWork(ProductionStationOwnerState state) {
        var stage = grant(state); return stage == null || stage == Stage.BAKE;
    }
    boolean allowsNeed(ProductionStationOwnerState station, CargoDeliveryNeed need, FungibleResourceLedger stock) {
        if (need.fungibleCollection() && need.route() instanceof CargoDeliveryNeed.Collect collect
                && collect.pickup() instanceof ShipmentEndpoint.ProductionPort port && port.port() != ActorContainerItemOrder.StationPort.OUTPUT)
            // The stock owner's released-input request is independent of the
            // old workflow acknowledgement. Pickup still checks the current allocation.
            return station.supply().isEmpty() && station.machine().operation().isEmpty() && station.pending().isEmpty();
        if (need.fungibleCollection()) {
            var material = (CargoDeliveryNeed.Material) need.payload();
            var output = stock.accounts().get(ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.OUTPUT)));
            return output != null && output.lotQuantities().keySet().stream().anyMatch(id -> {
                var lot = stock.lots().get(id);
                return lot.economicOwnerId().equals(station.home()) && lot.itemKind().equals(material.kind())
                        && allowsOutputLots(station.owner(), List.of(id));
            });
        }
        var stage = grant(station, need.route() instanceof CargoDeliveryNeed.Collect);
        if (stage == null) return true;
        return need.route() instanceof CargoDeliveryNeed.Collect ? stage == Stage.STORE
                : stage == Stage.SUPPLY || stage == Stage.BAKE && need.payload() instanceof CargoDeliveryNeed.Material material
                    && (bootstrap.ruleset().production().fuels().stream().anyMatch(fuel -> fuel.itemKind().equals(material.kind()))
                        || need.route() instanceof CargoDeliveryNeed.Supply supply && supply.receiving() instanceof ShipmentEndpoint.ProductionPort port
                            && port.port() == ActorContainerItemOrder.StationPort.INPUT);
    }
    boolean allowsPickup(LogisticsJob job) {
        return !(job.cargo() instanceof LogisticsJob.Materials material) || allowsPickup(job.requester().world(), material.trip().take());
    }
    /** The same finished-output boundary applies to couriers and direct consumers. */
    boolean allowsPickup(io.farfrontier.palemirror.frontier.v3.api.WorldId world, ActorContainerItemOrder order) {
        if (!(order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation pickup)
                || pickup.port() != ActorContainerItemOrder.StationPort.OUTPUT) return true;
        var producer = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PRODUCTION_STATION, pickup.spec().id());
        return allowsOutputLots(producer, ((ActorContainerItemOrder.Portion.Fungible) order.portion()).lotQuantities().keySet());
    }
    /** Immutable unavailable-lot advice, not a second stock authority. */
    Map<SubjectId, Map<SubjectId, Integer>> withheldOutput(ResourceStockState stock, Collection<ProductionStationSpec> stations) {
        var result = new HashMap<SubjectId, Map<SubjectId, Integer>>();
        for (var station : stations) {
            var account = stock.resources().accounts().get(ContainerResourceAccounts.id(station.custody(ActorContainerItemOrder.StationPort.OUTPUT)));
            if (account == null) continue;
            var producer = new CanonicalOwnerId(stock.owner().world(), CanonicalOwnerId.Kind.PRODUCTION_STATION, station.id());
            var blocked = new HashMap<SubjectId, Integer>();
            account.lotQuantities().forEach((lot, count) -> { if (!allowsOutputLots(producer, List.of(lot))) blocked.put(lot, count); });
            if (!blocked.isEmpty()) result.put(account.id(), Map.copyOf(blocked));
        }
        return Map.copyOf(result);
    }
    boolean allowsOutputLots(CanonicalOwnerId producer, Collection<SubjectId> lots) {
        var grants = GRANTS.get(new Key(producer.world().value(), producer.subject().value()));
        return grants == null || lots.stream().allMatch(id -> !grants.containsKey(id.value()) || grants.get(id.value()) == Stage.STORE);
    }
    void advance(ServerLevel level, FrontierV3SecurityOwners.Bindings bindings, java.util.function.Predicate<SubjectId> evidencePending) {
        advance(level.getGameTime(), bindings, evidencePending);
    }
    void advance(long tick, FrontierV3SecurityOwners.Bindings bindings, java.util.function.Predicate<SubjectId> evidencePending) {
        if (closed || orders.isEmpty()) return;
        var reconciledMeals = new HashSet<SubjectId>();
        for (var entry : orders.values()) {
            if (!entry.order.world().equals(bootstrap.worldId().value() + "@" + incarnation.get())) throw new IllegalStateException("food order belongs to another world incarnation");
            var handle = bindings.stations().get(new SubjectId(entry.order.station()));
            entry.wake = () -> { if (handle != null) bindings.economyReady(handle.owner); ready.run(); };
            entry.exchange();
            var state = handle == null ? null : handle.state().orElse(null);
            if (state == null) continue;
            if (entry.grantChanged) {
                // A recovered machine can have an overdue attendance review
                // already removed while the exact workflow grant was pending.
                // Re-arm the station's retained deadline on grant adoption.
                if (entry.remote == Stage.BAKE) {
                    bindings.economicCompletionReady(handle.owner);
                    ready.run();
                }
                var activity = bindings.activities().get(state.home());
                if (activity != null) activity.actor.tell(new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementActivity.StationChanged(state));
                outputReady.accept(state.home());
                LOG.info("PM_TEMPORAL_BREAD stage={} workflow={} tick={}", entry.remote, entry.order.workflowId(), tick);
                entry.grantChanged = false;
            }
            var stock = handle.stock.state().orElse(null); if (stock == null) continue;
            var economicStep = stock.allocations().plan().stream().flatMap(plan -> plan.steps().stream())
                    .filter(step -> step.phase() != SettlementProductionPlan.Phase.RESTOCK && step.id().value().equals(entry.order.output())).findFirst();
            if (stock.allocations().plan().isPresent()) {
                ProgressKind kind; String reason;
                if (economicStep.isEmpty()) {
                    boolean retained = state.supply().filter(order -> order.output().value().equals(entry.order.output())).isPresent()
                            || state.machine().operation().filter(operation -> operation.outputId().value().equals(entry.order.output())).isPresent()
                            || stock.pending().values().stream().anyMatch(pending -> pending.request().access().economicUse().filter(use -> use.step().value().equals(entry.order.output())).isPresent())
                            || bindings.logistics().get(state.home()).state().stream().flatMap(value -> value.jobs().values().stream())
                                .anyMatch(job -> job.economicUse().filter(use -> use.step().value().equals(entry.order.output())).isPresent()
                                        && job.phase() != LogisticsJob.Phase.CLEARING && job.phase() != LogisticsJob.Phase.RELEASING);
                    kind = !retained && entry.baked == 0 ? ProgressKind.CANCELLED : ProgressKind.REPLAN_REQUIRED;
                    reason = retained ? "retained physical work must close before economic cancellation" : "economic step withdrawn; no retained physical work";
                } else {
                    var step = economicStep.orElseThrow();
                    boolean running = state.machine().operation().filter(operation -> operation.outputId().value().equals(entry.order.output()))
                            .flatMap(ProductionOperation::progress).filter(WorkProgress::running).isPresent();
                    boolean assigned = stock.allocations().remaining().entrySet().stream().anyMatch(value -> value.getKey().step().equals(step.id()) && value.getValue() > 0);
                    boolean shortfall = stock.allocations().shortfalls().contains(step.id());
                    kind = running || entry.remote == Stage.STORE ? ProgressKind.RUNNING : assigned && !shortfall ? ProgressKind.ALLOCATED : ProgressKind.WAITING_RESOURCES;
                    reason = running ? "station work clock running" : entry.remote == Stage.STORE ? "dispatching confirmed output"
                            : shortfall ? "stock changed before confirming the complete assignment"
                            : assigned ? "stock-admitted materials; awaiting delivery or execution"
                            : "awaiting physical inputs or upstream output: " + String.join(",", new TreeSet<>(step.dependencies().keySet()));
                }
                entry.progress = new Progress(entry.order.workflowId(), stock.allocations().sequence(), tick, kind, reason);
            }
            if (entry.remote == Stage.SUPPLY && state.supply().filter(order -> order.output().value().equals(entry.order.output())).isPresent()) {
                var order = state.supply().orElseThrow(); var recipe = bootstrap.ruleset().production().require(order.recipe());
                order.readyBatch(recipe, stock, state.station(), state.home()).ifPresent(batch -> entry.observe(Stage.SUPPLY, tick, batch.batches() * recipe.product().quantity(), "actual station INPUT; planned batches=" + order.batches() + "; ready batches=" + batch.batches() + "; stock revision " + stock.revision()));
            }
            if (entry.remote == Stage.BAKE) state.machine().operation().filter(operation -> operation.outputId().value().equals(entry.order.output()) && operation.transformed() && state.pending().isEmpty())
                    .ifPresent(operation -> {
                        entry.baked = operation.outputQuantity();
                        entry.observe(Stage.BAKE, tick, entry.baked, "confirmed recipe output lot " + entry.order.output() + "; stock revision " + stock.revision());
                    });
            if (entry.remote == Stage.STORE && entry.baked > 0 && state.machine().operation().filter(operation -> operation.outputId().value().equals(entry.order.output())).isEmpty()
                    && Optional.ofNullable(stock.resources().accounts().get(ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.OUTPUT))))
                        .filter(account -> account.lotQuantities().containsKey(new SubjectId(entry.order.output()))).isEmpty() && !evidencePending.test(state.home())) {
                var couriers = bindings.logistics().get(state.home());
                if (couriers != null && couriers.state().isPresent()) {
                    // Owner publications can precede adoption of their review futures.
                    // Reconcile confirmed takes once per dispatching household.
                    if (reconciledMeals.add(state.home())) {
                        var household = bindings.activities().get(state.home());
                        if (household != null) household.state().ifPresent(activity -> activity.people().keySet().forEach(actor -> mealDelivered(activity, actor)));
                    }
                    boolean unfinished = couriers.state().orElseThrow().jobs().values().stream().anyMatch(job ->
                            job.requester().equals(state.owner()) && job.cargo() instanceof LogisticsJob.Materials material
                                && ((ActorContainerItemOrder.Portion.Fungible) material.trip().take().portion()).lotQuantities().containsKey(new SubjectId(entry.order.output()))
                                && job.phase() != LogisticsJob.Phase.CLEARING && job.phase() != LogisticsJob.Phase.RELEASING);
                    // Domestic couriers may legitimately eat their own carried food.
                    // Record actual storage admission, not the original upper load,
                    // and wait for remaining output/courier work to close.
                    if (!unfinished) entry.observe(Stage.STORE, tick, entry.stored,
                            "produced=" + entry.baked + "; placed=" + entry.stored + "; output/cargo dispatch closed; receipts=" + String.join(",", entry.receipts));
                }
            }
        }
        orders.values().removeIf(entry -> {
            if (!terminal(entry.remote)) return false;
            entry.removeGrant(); return true;
        });
    }
    /** Capture the actual successful PLACE before a later request overwrites the
     * stock receipt or a meal consumes its deposited lot. Persist this evidence
     * only in the common stopped-world snapshot, never a per-effect journal. */
    void delivered(LogisticsOwnerState before, LogisticsOwnerState after, ResourceStockState stock, Map<SubjectId, ResourceStockGenesis.Source> sources) {
        FrontierV3OwnedLogistics.confirmedMaterialPlacement(before, after, stock).ifPresent(job -> {
            var materials = (LogisticsJob.Materials) job.cargo();
            if (!(materials.trip().take().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation pickup)
                    || pickup.port() != ActorContainerItemOrder.StationPort.OUTPUT) return;
            var place = materials.trip().place(); var source = sources.get(place.containerEndpoint().containerId());
            if (source == null || !ResourceStorageSelection.permitsWithdrawal(source.container(), before.owner().subject(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))) return;
            var portion = (ActorContainerItemOrder.Portion.Fungible) place.portion();
            for (var entry : orders.values()) {
                int count = portion.lotQuantities().getOrDefault(new SubjectId(entry.order.output()), 0);
                if (count > 0 && job.requester().subject().value().equals(entry.order.station()) && entry.receipts.add(job.id().value())) {
                    entry.stored = Math.addExact(entry.stored, count);
                    LOG.info("PM_TEMPORAL_BREAD placed={} produced={} workflow={} receipt={}", entry.stored, entry.baked, entry.order.workflowId(), job.id().value());
                }
            }
        });
    }
    /** carriesFood is the household's confirmed TAKE consequence, not a
     * proposal or an inventory count. A direct diner closes the same dispatch
     * obligation as a courier, once per meal claim and exact output lot. */
    void mealDelivered(SettlementActivityState household, SubjectId actor) {
        var person = household.people().get(actor); if (person == null) return;
        var meal = person.meal().orElse(null);
        if (meal == null || !meal.activity().carriesFood() || meal.storageSupply().isEmpty()
                || !(meal.supply().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation pickup)
                || pickup.port() != ActorContainerItemOrder.StationPort.OUTPUT) return;
        var portion = (ActorContainerItemOrder.Portion.Fungible) meal.supply().portion();
        portion.lotQuantities().forEach((lot, count) -> {
            var entry = orders.get(lot);
            if (entry != null && entry.order.home().equals(household.owner().subject().value())
                    && entry.order.station().equals(pickup.spec().id().value())
                    && entry.receipts.add("meal:" + meal.activity().claimId().value())) {
                entry.stored = Math.addExact(entry.stored, count);
                LOG.info("PM_TEMPORAL_BREAD directMeal={} produced={} workflow={} receipt={}", entry.stored, entry.baked,
                        entry.order.workflowId(), meal.activity().claimId().value());
            }
        });
    }
    /** A committed pickup closes output dispatch regardless of the consumer's
     * domain. Borrow/admission is not evidence that any goods actually moved. */
    void outputPickedUp(ResourceStockChange request, ResourceStockState stock) {
        ActorContainerItemOrder order;
        if (request instanceof ResourceStockColdChange.Transfer cold && stock.accepted(cold)) order = cold.order();
        else if (request instanceof ResourceStockChange.Transfer hot) {
            var closed = stock.closed().get(hot.operation().producer());
            if (closed == null || !closed.observed().request().equals(hot)
                    || closed.observed().outcome() != ResourceStockChange.Outcome.APPLIED) return;
            if (!(hot.order() instanceof ActorContainerItemOrder container)) return;
            order = container;
        } else return;
        if (order.direction() != ActorContainerItemOrder.Direction.TAKE
                || !(order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation pickup)
                || pickup.port() != ActorContainerItemOrder.StationPort.OUTPUT) return;
        var receipt = "pickup:" + request.operation().producer().kind() + ":" + request.operation().producer().subject().value() + ":" + request.operation().sequence();
        var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
        portion.lotQuantities().forEach((lot, count) -> {
            var entry = orders.get(lot);
            if (entry != null && request.target().world().equals(bootstrap.worldId())
                    && entry.order.world().equals(bootstrap.worldId().value() + "@" + incarnation.get())
                    && entry.order.station().equals(pickup.spec().id().value()) && entry.receipts.add(receipt)) {
                entry.stored = Math.addExact(entry.stored, count);
                LOG.info("PM_TEMPORAL_BREAD pickedUp={} produced={} workflow={} receipt={}", entry.stored, entry.baked, entry.order.workflowId(), receipt);
            }
        });
    }
    void close() {
        if (closed) return; closed = true;
        if (!enabled()) return;
        http.close();
        orders.values().forEach(Entry::removeGrant);
        var saved = orders.values().stream().map(value -> new Saved(value.order, value.remote, List.copyOf(value.evidence.values()), value.baked, value.stored, Set.copyOf(value.receipts))).toList();
        try {
            var checkpoint = JSON.toJson(saved);
            if (checkpoint.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_CHECKPOINT_BYTES)
                throw new IllegalStateException("food checkpoint too large");
            Files.createDirectories(path.getParent()); var staged = Files.createTempFile(path.getParent(), ".temporal-food-", ".json");
            Files.writeString(staged, checkpoint); Files.move(staged, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    private final class Entry {
        final Order order;
        final int plannedQuantity;
        final EnumMap<Stage, Observation> evidence = new EnumMap<>(Stage.class);
        final Set<String> receipts = new TreeSet<>();
        Stage remote;
        int baked, stored;
        CompletableFuture<HttpResponse<String>> request;
        boolean observing, reporting, started, grantChanged, readRequired;
        Progress progress, reported, reportingProgress;
        long nextRequest;
        Runnable wake = ready;
        Entry(Order order) {
            this.order = order;
            var supply = ProductionStationOwnerCodec.event(Base64.getDecoder().decode(order.plan())).supply().orElseThrow();
            plannedQuantity = Math.multiplyExact(supply.batches(), bootstrap.ruleset().production().require(supply.recipe()).product().quantity());
            publishGrant(Stage.SUPPLY);
        }
        void publishGrant(Stage stage) {
            GRANTS.compute(new Key(bootstrap.worldId().value(), order.station()), (key, previous) -> {
                var next = new HashMap<>(previous == null ? Map.of() : previous); next.put(order.output(), stage); return Map.copyOf(next);
            });
        }
        void removeGrant() {
            GRANTS.computeIfPresent(new Key(bootstrap.worldId().value(), order.station()), (key, previous) -> {
                var next = new HashMap<>(previous); next.remove(order.output()); return next.isEmpty() ? null : Map.copyOf(next);
            });
        }
        void observe(Stage stage, long tick, int count, String proof) {
            if (evidence.putIfAbsent(stage, new Observation(order.workflowId(), stage, tick, count, proof)) == null)
                LOG.info("PM_TEMPORAL_BREAD observed={} workflow={} quantity={} tick={} proof={}", stage, order.workflowId(), count, tick, proof);
        }
        void exchange() {
            if (request != null) {
                if (!request.isDone()) return;
                try {
                    var response = request.join();
                    if (response.statusCode() == 202 && reporting) reported = reportingProgress;
                    if (response.statusCode() == 200 && !observing && !reporting) {
                        var state = JSON.fromJson(response.body(), State.class);
                        if (!order.equals(state.order())) throw new IllegalStateException("Temporal returned a foreign bread order");
                        started = true; grantChanged |= remote != state.stage(); remote = state.stage(); publishGrant(remote);
                        readRequired = false;
                    }
                } catch (CompletionException unavailable) { /* transport failure retains the exact order; no legacy fallback */ }
                finally { request = null; nextRequest = System.nanoTime() + 500_000_000L; http.wakeAfter(Duration.ofMillis(500), wake); }
            }
            if (System.nanoTime() < nextRequest || terminal(remote)) return;
            var observation = readRequired || remote == null ? null : evidence.get(remote);
            observing = observation != null;
            reporting = !readRequired && !observing && started && progress != null && !progress.sameCondition(reported);
            reportingProgress = reporting ? progress : null;
            request = http.post(observing ? "/observed" : reporting ? "/progress" : started ? "/state" : "/order", observing ? observation : reporting ? reportingProgress : order);
            request.whenComplete((ignored, failure) -> wake.run());
            // A signal can close the workflow even if its HTTP response is lost.
            // Read the authoritative stage before sending another signal.
            if (observing || reporting) readRequired = true;
        }
    }
}
