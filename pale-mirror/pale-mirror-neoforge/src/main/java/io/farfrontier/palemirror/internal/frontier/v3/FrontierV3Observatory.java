package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3EconomyProjection.row;

/** Optional bounded observer. Captures one home's immutable references per tick;
 * JSON, projections and disk writes run on its sole diagnostic worker. */
public final class FrontierV3Observatory implements AutoCloseable {
    private static final Map<UUID, FrontierV3Observatory> ACTIVE = new ConcurrentHashMap<>();
    private record Cut(List<FrontierV3OwnerEconomyProjection.Home> homes, long tick) { Cut { homes = List.copyOf(homes); } }
    private final FrontierV3PersistentHost host;
    private final Path directory;
    private final String name;
    private final UUID world, session = UUID.randomUUID();
    private final FrontierV3ObservatoryStream flows, snapshots;
    private final ScheduledExecutorService flowWriter;
    private final AtomicReference<Cut> pending = new AtomicReference<>();
    private final AtomicLong skippedSnapshots = new AtomicLong();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ScheduledExecutorService writer;
    private final FrontierV3TerrainAtlas atlas;
    private final List<FrontierV3OwnerEconomyProjection.Home> capturing = new ArrayList<>();
    private volatile long observedTick;
    private long nextTick, sampledTick = -1;
    private Cut lastCut;
    private boolean stopped;
    private String lastError, lastFlowError;
    private final AtomicLong sequence = new AtomicLong(System.currentTimeMillis());
    static FrontierV3Observatory start(FrontierV3PersistentHost host, ServerLevel level) {
        if (!Boolean.getBoolean("pale_mirror.frontier_v3.economy_analytics")) return null;
        try { return new FrontierV3Observatory(host, level); }
        catch (RuntimeException error) { PaleMirrorMod.LOGGER.warn("PMV3_OBSERVATORY startup failed", error); return null; }
    }
    private FrontierV3Observatory(FrontierV3PersistentHost host, ServerLevel level) {
        this.host = host; world = host.incarnation();
        observedTick = level.getGameTime();
        directory = level.getServer().getWorldPath(LevelResource.ROOT).resolve("economy-analytics");
        name = level.getServer().getWorldData().getLevelName();
        writer = Executors.newSingleThreadScheduledExecutor(task -> { var thread = new Thread(task, "PM-Observatory"); thread.setDaemon(true); return thread; });
        if (ACTIVE.putIfAbsent(world, this) != null) { writer.shutdownNow(); throw new IllegalStateException("analytical observer already owns this runtime"); }
        flows = new FrontierV3ObservatoryStream(directory, world, name, session, sequence, 4096);
        snapshots = new FrontierV3ObservatoryStream(directory, world, name, session, sequence, 1);
        flows.event(row("id", "session:" + session, "kind", "gap", "tick", observedTick, "revision", sequence.get(), "reason", "observer_session_start_no_history_backfill"));
        flowWriter = Executors.newSingleThreadScheduledExecutor(task -> { var thread = new Thread(task, "PM-Observatory-Flows"); thread.setDaemon(true); return thread; });
        atlas = FrontierV3TerrainAtlas.start(world, level);
        writer.scheduleWithFixedDelay(this::drainSafely, 100, 100, TimeUnit.MILLISECONDS);
        flowWriter.scheduleWithFixedDelay(this::drainFlowsSafely, 100, 100, TimeUnit.MILLISECONDS);
    }
    void tick(long tick) {
        observedTick = tick;
        try (var span = io.farfrontier.palemirror.frontier.v3.kernel.FrontierExecutionMetrics.safelyBegin(host.metrics(),
                io.farfrontier.palemirror.frontier.v3.kernel.FrontierExecutionMetrics.Stage.PHYSICAL, "observatory-capture", "world")) { capture(tick); }
        catch (RuntimeException error) {
            capturing.clear(); nextTick = tick + 100; skippedSnapshots.incrementAndGet();
            PaleMirrorMod.LOGGER.warn("PMV3_OBSERVATORY capture failed", error);
        }
    }
    private void capture(long tick) {
        if (tick == sampledTick || capturing.isEmpty() && tick < nextTick) return;
        sampledTick = tick;
        var homes = host.bootstrap().settlements();
        if (capturing.size() >= homes.size()) return;
        var home = homes.get(capturing.size()); var owners = host.diagnosticOwners().orElseThrow();
        var cut = FrontierV3EconomyGraphSnapshot.capture(host, home.id(), tick);
        var transport = Optional.ofNullable(owners.transports().get(home.id())).flatMap(FrontierV3SecurityOwners.TransportHandle::state).flatMap(TransportOwnerState::job);
        var positions = new HashMap<SubjectId, BodyPosition>(); int hot = 0;
        var residents = home.residents().stream().map(value -> value.id()).collect(java.util.stream.Collectors.toSet());
        var selected = new HashSet<>(residents);
        transport.ifPresent(job -> {
            job.group().members().forEach(member -> selected.add(member.actorId()));
            job.asset().ifPresent(asset -> selected.add(asset.actorId()));
        });
        for (var id : selected) {
            var handle = host.actors().get(id);
            var body = handle == null ? Optional.<ActorBodyOwnerState>empty() : handle.bodyView().map(value -> value.state());
            if (body.isPresent()) {
                var value = body.orElseThrow();
                var point = value.poseAt(tick).point();
                positions.put(id, new io.farfrontier.palemirror.frontier.v3.model.BodyPosition((int) Math.floor(point.x()), (int) Math.floor(point.y()), (int) Math.floor(point.z())));
                if (residents.contains(id) && value.body().recovery().current().values().stream().anyMatch(b -> b.phase() == FencedRecoveryPhase.RUNNING)) hot++;
            }
        }
        var economy = owners.economies().get(home.id());
        var plan = economy == null ? Optional.<SettlementProductionPlan>empty() : economy.state().flatMap(SettlementEconomyState::production);
        var outlook = plan.flatMap(p -> economy.productionAssessment(p)).flatMap(OwnedProductionDemand.Result::foodOutlook);
        capturing.add(new FrontierV3OwnerEconomyProjection.Home(home.id(), home.displayName(), home.anchor().x(), home.anchor().y(), home.anchor().z(), cut, transport, positions, hot,
                plan.map(SettlementProductionPlan::sequence).orElse(0L), outlook));
        if (capturing.size() == homes.size()) {
            if (pending.getAndSet(new Cut(capturing, tick)) != null) skippedSnapshots.incrementAndGet();
            nextTick = Math.max(tick + 1, capturing.getFirst().data().tick() + 100);
            capturing.clear();
        }
    }
    static void forecast(ServerLevel level, SubjectId home, ProductionForecast forecast, Map<String, Object> evidence, long acceptedTick) {
        // Continuous economy analytics is independent of an opt-in activity
        // recording. Resolve the runtime incarnation from its actual host.
        var host = FrontierV3PersistentHosts.get(level.getServer());
        if (host == null) return;
        var observer = ACTIVE.get(host.incarnation()); if (observer == null) return;
        if (evidence.isEmpty()) { observer.flows.invalid(); return; }
        observer.flows.event(row("id", "forecast:" + observer.session + ":" + home.value() + ":" + forecast.asOfTick(),
                "kind", "forecast", "tick", acceptedTick, "revision", forecast.asOfTick(), "town", home.value(), "evidence", evidence));
    }
    public static void stock(UUID world, ResourceStockChange change, ResourceStockState before, ResourceStockState after) {
        var observer = ACTIVE.get(world);
        if (observer != null && FrontierV3ObservatoryEvents.relevant(change)) {
            // Resolve the finite input lot kinds while this preimage exists;
            // never retain an entire stock graph behind diagnostic I/O.
            try { FrontierV3ObservatoryEvents.stock(new FrontierV3ObservatoryEvents.Stock(change, before, after.revision(), observer.observedTick)).forEach(observer.flows::event); }
            catch (RuntimeException invalid) { observer.flows.invalid(); }
        }
    }
    public static void trade(UUID world, TradeOwnerState before, TradeOwnerState next) {
        var observer = ACTIVE.get(world); if (observer == null) return;
        before.job().filter(j -> j.phase() == TradeJob.Phase.PAYING).ifPresent(old -> next.job()
                .filter(j -> j.agreement().equals(old.agreement()) && j.phase() == TradeJob.Phase.CLEARING)
                .ifPresent(j -> observer.offer(new FrontierV3ObservatoryEvents.Sale(j.agreement(), j.agreement().quantity(), next.revision(), observer.observedTick))));
        before.group().filter(j -> j.phase() == GroupTradeJob.Phase.PAYING).ifPresent(old -> next.group()
                .filter(j -> j.agreement().equals(old.agreement()) && j.phase() == GroupTradeJob.Phase.CLEARING)
                .filter(j -> j.acquired() > 0).ifPresent(j -> observer.offer(new FrontierV3ObservatoryEvents.Sale(j.agreement(), j.acquired(), next.revision(), observer.observedTick))));
    }
    public static void transport(UUID world, TransportOwnerState before, TransportOwnerState next) {
        var observer = ACTIVE.get(world); if (observer == null) return;
        var previous = before.job().orElse(null); var current = next.job().orElse(null);
        if (current != null && (previous == null || previous.phase() != current.phase() || previous.item() != current.item()
                || previous.group().phase() != current.group().phase() || !previous.admissions().equals(current.admissions())
                || !previous.releases().equals(current.releases()) || !previous.cargo().equals(current.cargo())))
            observer.flows.event(FrontierV3ObservatoryEvents.transport(next, current, current.phase().name(), observer.observedTick));
        else if (current == null && previous != null)
            observer.flows.event(FrontierV3ObservatoryEvents.transport(next, previous, "ACKNOWLEDGED", observer.observedTick));
        var purchase = before.job().flatMap(TransportJob::purchase).orElse(null);
        if (purchase == null || purchase.phase() != TransportPurchase.Phase.SALE_RECEIPT) return;
        next.job().flatMap(TransportJob::purchase).filter(p -> p.agreement().equals(purchase.agreement()) && p.phase() == TransportPurchase.Phase.RETIRING_PAID)
                .ifPresent(p -> observer.offer(new FrontierV3ObservatoryEvents.Sale(p.agreement(), p.agreement().quantity(), next.revision(), observer.observedTick)));
    }
    private void offer(FrontierV3ObservatoryEvents.Sale event) { flows.event(FrontierV3ObservatoryEvents.sale(event)); }
    private void drainFlowsSafely() {
        try { flows.drain(observedTick); lastFlowError = null; }
        catch (Exception error) {
            String message = error.toString();
            if (!message.equals(lastFlowError)) PaleMirrorMod.LOGGER.warn("PMV3_OBSERVATORY flow publication deferred: {}", message);
            lastFlowError = message;
        }
    }
    private void drainSafely() {
        try { drain(); lastError = null; }
        catch (Exception error) {
            String message = error.getClass().getSimpleName() + ":" + error.getMessage();
            if (!message.equals(lastError)) PaleMirrorMod.LOGGER.warn("PMV3_OBSERVATORY unavailable: {}", message);
            lastError = message;
        }
    }
    private void drain() throws java.io.IOException {
        var cut = pending.getAndSet(null); if (cut != null) lastCut = cut;
        if (lastCut == null) return;
        snapshots.drain(observedTick);
        long skipped = skippedSnapshots.getAndSet(0);
        if (skipped > 0) flows.event(row("id", "snapshot-gap:" + session + ":" + System.nanoTime(), "kind", "gap", "tick", observedTick,
                "revision", System.currentTimeMillis(), "reason", "snapshot_skipped", "dropped", skipped));
        if (cut != null || stopped) {
            var snapshot = FrontierV3OwnerEconomyProjection.snapshot(lastCut.homes(), host.bootstrap().bounds(), sequence.updateAndGet(before -> Math.max(before + 1, System.currentTimeMillis())), lastCut.tick(), stopped ? "STOPPED" : "REGISTERED");
            if (!snapshots.offer(snapshot)) skippedSnapshots.incrementAndGet();
            snapshots.drain(observedTick);
        }
    }
    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        ACTIVE.remove(world, this);
        if (atlas != null) atlas.close();
        writer.execute(() -> { stopped = true; drainSafely(); }); writer.shutdown();
        flowWriter.execute(this::drainFlowsSafely); flowWriter.shutdown();
        try {
            if (!writer.awaitTermination(5, TimeUnit.SECONDS)) writer.shutdownNow();
            if (!flowWriter.awaitTermination(5, TimeUnit.SECONDS)) flowWriter.shutdownNow();
        } catch (InterruptedException interrupted) { writer.shutdownNow(); flowWriter.shutdownNow(); Thread.currentThread().interrupt(); }
    }
}
