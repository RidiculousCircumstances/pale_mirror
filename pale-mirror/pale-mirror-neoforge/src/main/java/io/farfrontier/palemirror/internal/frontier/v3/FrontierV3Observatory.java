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
    private final ArrayBlockingQueue<Object> events = new ArrayBlockingQueue<>(128);
    private final AtomicReference<Cut> pending = new AtomicReference<>();
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong skippedSnapshots = new AtomicLong();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ScheduledExecutorService writer;
    private final FrontierV3TerrainAtlas atlas;
    private final List<FrontierV3OwnerEconomyProjection.Home> capturing = new ArrayList<>();
    private volatile long observedTick;
    private long nextTick, sampledTick = -1, sequence = System.currentTimeMillis();
    private Cut lastCut;
    private boolean first = true, stopped;
    private String lastError;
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
        atlas = FrontierV3TerrainAtlas.start(world, level);
        writer.scheduleWithFixedDelay(this::drainSafely, 100, 100, TimeUnit.MILLISECONDS);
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
            capturing.clear(); nextTick = tick + 100;
        }
    }
    public static void stock(UUID world, ResourceStockChange change, ResourceStockState before, ResourceStockState after) {
        var observer = ACTIVE.get(world);
        if (observer != null && FrontierV3ObservatoryEvents.relevant(change)) observer.offer(new FrontierV3ObservatoryEvents.Stock(change, before, after.revision(), observer.observedTick));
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
        var purchase = before.job().flatMap(TransportJob::purchase).orElse(null);
        if (purchase == null || purchase.phase() != TransportPurchase.Phase.SALE_RECEIPT) return;
        next.job().flatMap(TransportJob::purchase).filter(p -> p.agreement().equals(purchase.agreement()) && p.phase() == TransportPurchase.Phase.RETIRING_PAID)
                .ifPresent(p -> observer.offer(new FrontierV3ObservatoryEvents.Sale(p.agreement(), p.agreement().quantity(), next.revision(), observer.observedTick)));
    }
    private void offer(Object event) { if (!events.offer(event)) dropped.incrementAndGet(); }
    private void drainSafely() {
        try { drain(); lastError = null; }
        catch (Exception error) {
            dropped.incrementAndGet();
            String message = error.getClass().getSimpleName() + ":" + error.getMessage();
            if (!message.equals(lastError)) PaleMirrorMod.LOGGER.warn("PMV3_OBSERVATORY unavailable: {}", message);
            lastError = message;
        }
    }
    private void drain() throws java.io.IOException {
        var cut = pending.getAndSet(null); if (cut != null) lastCut = cut;
        if (lastCut == null) return;
        Files.createDirectories(directory);
        try (var paths = Files.list(directory)) {
            long bytes = 0; int count = 0;
            for (var path : paths.filter(p -> p.getFileName().toString().endsWith(".json")).limit(129).toList()) {
                try { bytes += Files.size(path); count++; } catch (NoSuchFileException collected) { /* Collector already committed it. */ }
            }
            if (count >= 128 || bytes >= 56L * 1024 * 1024) { if (cut != null) skippedSnapshots.incrementAndGet(); return; }
        }
        var records = new ArrayList<Map<String, Object>>(); Object event;
        while ((event = events.poll()) != null) {
            try {
                if (event instanceof FrontierV3ObservatoryEvents.Stock stock) records.addAll(FrontierV3ObservatoryEvents.stock(stock));
                else records.add(FrontierV3ObservatoryEvents.sale((FrontierV3ObservatoryEvents.Sale) event));
            } catch (RuntimeException invalid) { dropped.incrementAndGet(); }
        }
        long id = sequence = Math.max(sequence + 1, System.currentTimeMillis());
        if (first) { records.add(row("id", "session:" + session, "kind", "gap", "tick", lastCut.tick(), "revision", id, "reason", "observer_session_start_no_history_backfill")); first = false; }
        long missedCuts = skippedSnapshots.getAndSet(0);
        if (missedCuts > 0) records.add(row("id", "snapshot-gap:" + session + ":" + id, "kind", "gap", "tick", observedTick, "revision", id, "reason", "snapshot_skipped", "dropped", missedCuts));
        long missing = dropped.getAndSet(0);
        if (missing > 0) records.add(row("id", "gap:" + session + ":" + id, "kind", "gap", "tick", observedTick, "revision", id, "reason", "observer_overrun", "dropped", missing));
        if (cut != null || stopped) records.add(FrontierV3OwnerEconomyProjection.snapshot(lastCut.homes(), host.bootstrap().bounds(), id, lastCut.tick(), stopped ? "STOPPED" : "REGISTERED"));
        if (records.isEmpty()) return;
        var data = new com.google.gson.Gson().toJson(row("schema", 1, "world", world.toString(), "name", name, "session", session.toString(), "records", records)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (data.length > 8 * 1024 * 1024) { dropped.addAndGet(records.size()); return; }
        var target = directory.resolve("batch-" + session + "-" + id + ".json"); var temporary = directory.resolve(target.getFileName() + ".tmp");
        Files.write(temporary, data); Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
    }
    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        ACTIVE.remove(world, this);
        if (atlas != null) atlas.close();
        writer.execute(() -> { stopped = true; drainSafely(); }); writer.shutdown();
        try {
            if (!writer.awaitTermination(5, TimeUnit.SECONDS)) writer.shutdownNow();
        } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
    }
}
