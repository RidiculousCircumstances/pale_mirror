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

/** One-home external stage adapter. All methods except allowsStart run on the
 * game thread; callbacks only wake that thread. Temporal alone chooses stages. */
public final class FrontierV3TemporalBakery {
    private static final Gson JSON = new Gson();
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(FrontierV3TemporalBakery.class);
    private record Key(String world, String station) { }
    private record Grant(String output, Stage stage) { }
    private static final Map<Key, Grant> GRANTS = new ConcurrentHashMap<>();
    private record Saved(Order order, Stage remote, List<Observation> evidence, int baked, int stored, Set<String> receipts) { }
    private final String home = System.getenv().getOrDefault("PM_TEMPORAL_PILOT_HOME", "");
    private final URI endpoint = URI.create(System.getenv().getOrDefault("PM_TEMPORAL_BRIDGE_URL", "http://127.0.0.1:8097"));
    private final Map<SubjectId, Entry> orders = new HashMap<>();
    private final Path path;
    private final FrontierBootstrap bootstrap;
    private final Runnable ready;
    private final java.util.function.Supplier<java.util.UUID> incarnation;
    private final HttpClient http;
    private boolean closed;
    FrontierV3TemporalBakery(ServerLevel level, FrontierBootstrap bootstrap, Runnable ready, java.util.function.Supplier<java.util.UUID> incarnation) {
        this.bootstrap = bootstrap; this.ready = ready; this.incarnation = incarnation;
        path = level.getServer().getWorldPath(LevelResource.ROOT).resolve("frontier-v3/temporal-food.json");
        if (!Set.of("127.0.0.1", "localhost").contains(endpoint.getHost())) throw new IllegalArgumentException("food bridge must be loopback");
        http = home.isEmpty() ? null : HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        try {
            if (Files.exists(path)) {
                if (Files.size(path) > 262144) throw new IllegalStateException("food checkpoint too large");
                for (var saved : JSON.fromJson(Files.readString(path), Saved[].class)) {
                    if (!saved.order().world().startsWith(bootstrap.worldId().value() + "@") || !saved.order().home().equals(home))
                        throw new IllegalStateException("food checkpoint needs the same world and pilot home");
                    var entry = new Entry(saved.order()); entry.remote = terminal(saved.remote()) ? saved.remote() : null;
                    if (terminal(entry.remote)) GRANTS.put(new Key(bootstrap.worldId().value(), entry.order.station()), new Grant(entry.order.output(), entry.remote));
                    saved.evidence().forEach(value -> entry.evidence.put(value.stage(), value));
                    entry.baked = saved.baked(); entry.stored = saved.stored(); entry.receipts.addAll(saved.receipts());
                    orders.put(new SubjectId(saved.order().station()), entry);
                }
            }
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    public static boolean allowsStart(ProductionStationOwnerState state, ProductionOperation operation, ResidentAuthorityState.Grant worker) {
        if (state.machine().operation().filter(value -> value.samePlan(operation)).isPresent() && state.worker().equals(Optional.of(worker))) return true;
        var grant = GRANTS.get(new Key(state.owner().world().value(), state.station().id().value()));
        return grant == null || grant.output().equals(operation.outputId().value()) && grant.stage() == Stage.BAKE;
    }
    private static boolean terminal(Stage stage) { return stage == Stage.DONE || stage == Stage.NO_DELIVERY; }
    boolean enabled() { return !home.isEmpty(); }
    boolean manages(ProductionStationOwnerState state) { return orders.containsKey(state.station().id()) && !terminal(orders.get(state.station().id()).remote); }
    private boolean pilot(ProductionStationOwnerState state, StationSupplyOrder order) {
        return !home.isEmpty() && state.home().value().equals(home) && bootstrap.ruleset().production().require(order.recipe()).product().itemKind().equals("minecraft:bread");
    }
    boolean submit(ProductionStationOwnerState state, StationSupplyOrder order) {
        if (!pilot(state, order)) {
            // A completed bread pilot must not fence a later different recipe.
            var previous = orders.get(state.station().id());
            if (previous != null && terminal(previous.remote)) {
                orders.remove(state.station().id()); GRANTS.remove(new Key(bootstrap.worldId().value(), state.station().id().value()));
            }
            return false;
        }
        var prior = orders.get(state.station().id());
        if (prior != null && !terminal(prior.remote)) return true;
        var plan = Base64.getEncoder().encodeToString(ProductionStationOwnerCodec.event(state.prepared(order)));
        orders.put(state.station().id(), new Entry(new Order(bootstrap.worldId().value() + "@" + incarnation.get(), state.home().value(), state.station().id().value(), order.sequence(), order.output().value(), plan)));
        ready.run(); return true;
    }
    Optional<StationSupplyOrder> prepare(ProductionStationOwnerState state) {
        var entry = orders.get(state.station().id());
        if (entry == null || entry.remote != Stage.SUPPLY || state.supply().isPresent() || state.machine().operation().isPresent()) return Optional.empty();
        return ProductionStationOwnerCodec.event(Base64.getDecoder().decode(entry.order.plan())).supply();
    }
    private static Stage grant(ProductionStationOwnerState state) {
        var output = state.supply().map(StationSupplyOrder::output).or(() -> state.machine().operation().map(ProductionOperation::outputId));
        var grant = GRANTS.get(new Key(state.owner().world().value(), state.station().id().value()));
        if (grant == null) return null;
        return output.filter(value -> value.value().equals(grant.output())).isPresent() ? grant.stage() : Stage.DONE;
    }
    boolean allowsWork(ProductionStationOwnerState state) {
        var stage = grant(state); return stage == null || stage == Stage.BAKE;
    }
    boolean allowsNeed(ProductionStationOwnerState station, CargoDeliveryNeed need) {
        var stage = grant(station);
        if (stage == null) return true;
        return need.route() instanceof CargoDeliveryNeed.Collect ? stage == Stage.STORE
                : stage == Stage.SUPPLY || stage == Stage.BAKE && need.payload() instanceof CargoDeliveryNeed.Material material
                    && bootstrap.ruleset().production().fuels().stream().anyMatch(fuel -> fuel.itemKind().equals(material.kind()));
    }
    void advance(ServerLevel level, FrontierV3SecurityOwners.Bindings bindings, java.util.function.Predicate<SubjectId> evidencePending) {
        if (closed || home.isEmpty()) return;
        for (var entry : orders.values()) {
            if (!entry.order.world().equals(bootstrap.worldId().value() + "@" + incarnation.get())) throw new IllegalStateException("food order belongs to another world incarnation");
            entry.exchange();
            var handle = bindings.stations().get(new SubjectId(entry.order.station()));
            var state = handle == null ? null : handle.state().orElse(null);
            if (state == null) continue;
            if (entry.grantChanged) {
                var activity = bindings.activities().get(state.home());
                if (activity != null) activity.actor.tell(new io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementActivity.StationChanged(state));
                LOG.info("PM_TEMPORAL_BREAD stage={} workflow={} tick={}", entry.remote, entry.order.workflowId(), level.getGameTime());
                entry.grantChanged = false;
            }
            var stock = handle.stock.state().orElse(null); if (stock == null) continue;
            if (entry.remote == Stage.SUPPLY && state.supply().filter(order -> order.output().value().equals(entry.order.output())).isPresent()) {
                var order = state.supply().orElseThrow(); var recipe = bootstrap.ruleset().production().require(order.recipe());
                order.readyBatch(recipe, stock, state.station(), state.home()).ifPresent(batch -> entry.observe(Stage.SUPPLY, level.getGameTime(), batch.batches() * recipe.product().quantity(), "actual station INPUT; stock revision " + stock.revision()));
            }
            if (entry.remote == Stage.BAKE) state.machine().operation().filter(operation -> operation.outputId().value().equals(entry.order.output()) && operation.transformed() && state.pending().isEmpty())
                    .ifPresent(operation -> {
                        entry.baked = operation.outputQuantity();
                        entry.observe(Stage.BAKE, level.getGameTime(), entry.baked, "confirmed recipe output lot " + entry.order.output() + "; stock revision " + stock.revision());
                    });
            if (entry.remote == Stage.STORE && entry.baked > 0 && state.machine().operation().isEmpty() && !evidencePending.test(state.home())) {
                var couriers = bindings.logistics().get(state.home());
                if (couriers != null && couriers.state().isPresent()) {
                    boolean unfinished = couriers.state().orElseThrow().jobs().values().stream().anyMatch(job ->
                            job.requester().equals(state.owner()) && job.cargo() instanceof LogisticsJob.Materials material
                                && ((ActorContainerItemOrder.Portion.Fungible) material.trip().take().portion()).lotQuantities().containsKey(new SubjectId(entry.order.output()))
                                && job.phase() != LogisticsJob.Phase.CLEARING && job.phase() != LogisticsJob.Phase.RELEASING);
                    // Domestic couriers may legitimately eat their own carried food.
                    // Record actual storage admission, not the original upper load,
                    // and wait for remaining output/courier work to close.
                    if (!unfinished) entry.observe(Stage.STORE, level.getGameTime(), entry.stored,
                            "produced=" + entry.baked + "; placed=" + entry.stored + "; output/cargo dispatch closed; receipts=" + String.join(",", entry.receipts));
                }
            }
        }
    }
    /** Capture the actual successful PLACE before a later request overwrites the
     * stock receipt or a meal consumes its deposited lot. Persist this evidence
     * only in the common stopped-world snapshot, never a per-effect journal. */
    void delivered(LogisticsOwnerState before, LogisticsOwnerState after, ResourceStockState stock, Map<SubjectId, ResourceStockGenesis.Source> sources) {
        var use = before.stock().orElse(null); if (use == null) return;
        boolean applied = use instanceof ResourceStockColdChange.Transfer cold && stock.accepted(cold)
                || use instanceof ResourceStockChange.Prepared prepared && Optional.ofNullable(stock.closed().get(before.owner()))
                    .filter(value -> value.observed().request().equals(prepared) && value.observed().outcome() == ResourceStockChange.Outcome.APPLIED).isPresent();
        if (!applied) return;
        for (var job : before.jobs().values()) {
            var next = after.jobs().get(job.actor());
            if (job.phase() != LogisticsJob.Phase.PLACE || next == null || next.phase() != LogisticsJob.Phase.CLEARING || !(job.cargo() instanceof LogisticsJob.Materials materials)) continue;
            if (!(materials.trip().take().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation pickup)
                    || pickup.port() != ActorContainerItemOrder.StationPort.OUTPUT) continue;
            var place = materials.trip().place(); var source = sources.get(place.containerEndpoint().containerId());
            if (source == null || !ResourceStorageSelection.permitsWithdrawal(source.container(), before.owner().subject(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))) continue;
            var portion = (ActorContainerItemOrder.Portion.Fungible) place.portion();
            for (var entry : orders.values()) {
                int count = portion.lotQuantities().getOrDefault(new SubjectId(entry.order.output()), 0);
                if (count > 0 && job.requester().subject().value().equals(entry.order.station()) && entry.receipts.add(job.id().value())) {
                    entry.stored = Math.addExact(entry.stored, count);
                    LOG.info("PM_TEMPORAL_BREAD placed={} produced={} workflow={} receipt={}", entry.stored, entry.baked, entry.order.workflowId(), job.id().value());
                }
            }
        }
    }
    void close() {
        if (closed) return; closed = true;
        if (home.isEmpty()) return;
        http.shutdownNow();
        var saved = orders.values().stream().map(value -> new Saved(value.order, value.remote, List.copyOf(value.evidence.values()), value.baked, value.stored, Set.copyOf(value.receipts))).toList();
        try {
            Files.createDirectories(path.getParent()); var staged = Files.createTempFile(path.getParent(), ".temporal-food-", ".json");
            Files.writeString(staged, JSON.toJson(saved)); Files.move(staged, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    private final class Entry {
        final Order order;
        final EnumMap<Stage, Observation> evidence = new EnumMap<>(Stage.class);
        final Set<String> receipts = new TreeSet<>();
        Stage remote;
        int baked, stored;
        CompletableFuture<HttpResponse<String>> request;
        boolean observing, started, grantChanged;
        long nextRequest;
        Entry(Order order) { this.order = order; GRANTS.put(new Key(bootstrap.worldId().value(), order.station()), new Grant(order.output(), Stage.SUPPLY)); }
        void observe(Stage stage, long tick, int count, String proof) {
            if (evidence.putIfAbsent(stage, new Observation(order.workflowId(), stage, tick, count, proof)) == null)
                LOG.info("PM_TEMPORAL_BREAD observed={} workflow={} quantity={} tick={} proof={}", stage, order.workflowId(), count, tick, proof);
        }
        void exchange() {
            if (request != null) {
                if (!request.isDone()) return;
                try {
                    var response = request.join();
                    if (response.statusCode() == 200 && !observing) {
                        var state = JSON.fromJson(response.body(), State.class);
                        if (!order.equals(state.order())) throw new IllegalStateException("Temporal returned a foreign bread order");
                        started = true; grantChanged |= remote != state.stage(); remote = state.stage(); GRANTS.put(new Key(bootstrap.worldId().value(), order.station()), new Grant(order.output(), remote));
                    }
                } catch (CompletionException unavailable) { /* transport failure retains the exact order; no legacy fallback */ }
                finally { request = null; nextRequest = System.nanoTime() + 500_000_000L; }
            }
            if (System.nanoTime() < nextRequest || terminal(remote)) return;
            var observation = remote == null ? null : evidence.get(remote);
            observing = observation != null;
            var message = HttpRequest.newBuilder(endpoint.resolve(observing ? "/observed" : started ? "/state" : "/order"))
                    .timeout(Duration.ofSeconds(5)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(JSON.toJson(observing ? observation : order))).build();
            request = http.sendAsync(message, HttpResponse.BodyHandlers.ofString());
            request.whenComplete((ignored, failure) -> ready.run());
            // After a signal, query the authoritative stage on the next visit.
            if (observing) remote = null;
        }
    }
}
