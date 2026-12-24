package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierExecutionMetrics;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Bounded, server-thread-only timing collector for the v3 execution boundary.
 *
 * <p>It is diagnostic state only: no value reaches the canonical engine, WAL or snapshot. The
 * histogram exposes conservative logarithmic percentile upper bounds without retaining a
 * server-lifetime list of samples.</p>
 */
final class FrontierV3PerformanceMetrics implements FrontierExecutionMetrics {
    private static final int MAX_STAGE_ATTRIBUTIONS = 256;
    private static final int MAX_QUEUE_ATTRIBUTIONS = 256;
    enum EconomicPhase { ALLOCATION, CAPTURE, MARKET, STAFFING, APPLY, ROUTE }
    enum EconomicStep { AUDIT, ORDINARY, RESIDENT, ADOPTION, CURRENT, CURRENT_READY }
    enum EconomicService { ORDINARY, READY, CLOCK }
    private static final Span DISABLED = () -> { };
    private static final int MAX_ECONOMIC_PHASE_ATTRIBUTIONS =
            io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity.MAX_SETTLEMENTS * EconomicPhase.values().length;
    private final boolean economicProfiling;
    private final java.util.function.LongSupplier economicClock;

    FrontierV3PerformanceMetrics() {
        this(Boolean.parseBoolean(System.getProperty("pale_mirror.economicProfiling", "true")), System::nanoTime);
    }
    FrontierV3PerformanceMetrics(boolean economicProfiling, java.util.function.LongSupplier economicClock) {
        this.economicProfiling = economicProfiling;
        this.economicClock = java.util.Objects.requireNonNull(economicClock);
    }
    boolean economicProfiling() { return economicProfiling; }
    private final Map<Key, Timing> economicStages = new TreeMap<>();
    private final Map<Key, Timing> economicSteps = new TreeMap<>();
    private EconomicServiceSpan activeEconomicService;
    private EconomicSpan activeEconomicScope;
    private final Map<String, MarketInputs> marketInputs = new TreeMap<>();
    private final Map<String, CaptureInputs> captureInputs = new TreeMap<>();
    private static final class MarketInputs {
        long captures, publisherRecords, peerPairs, purchaseOffers, exportOffers, qualifications;
        long publicationBuilds, publicationReuses, peerRefreshes;
        void record(int publishers, int peers, int purchases, int exports, int qualified, long builds, long reuses, int refreshed) {
            captures++; publisherRecords += publishers; peerPairs += peers;
            purchaseOffers += purchases; exportOffers += exports; qualifications += qualified;
            publicationBuilds += builds; publicationReuses += reuses; peerRefreshes += refreshed;
        }
        Map<String, Long> facts() {
            return Map.of("captures", captures, "publisherRecords", publisherRecords, "peerPairs", peerPairs,
                    "purchaseOffers", purchaseOffers, "exportOffers", exportOffers, "qualifications", qualifications,
                    "publicationBuilds", publicationBuilds, "publicationReuses", publicationReuses, "peerRefreshes", peerRefreshes);
        }
    }
    private static final class CaptureInputs {
        long captures, people, stations, stores;
        void record(int residents, int machines, int containers) {
            captures++; people += residents; stations += machines; stores += containers;
        }
        Map<String, Long> facts() { return Map.of("captures", captures, "people", people, "stations", stations, "stores", stores); }
    }

    void marketInputs(io.farfrontier.palemirror.frontier.v3.api.SubjectId home, int publishers, int peers,
            int purchases, int exports, int qualified, long builds, long reuses, int refreshed) {
        if (economicProfiling) marketInputs.computeIfAbsent(home.value(), ignored -> new MarketInputs())
                .record(publishers, peers, purchases, exports, qualified, builds, reuses, refreshed);
    }
    void captureInputs(io.farfrontier.palemirror.frontier.v3.api.SubjectId home, int people, int stations, int stores) {
        if (economicProfiling) captureInputs.computeIfAbsent(home.value(), ignored -> new CaptureInputs()).record(people, stations, stores);
    }
    Map<String, Object> economicInputDiagnostic() {
        if (!economicProfiling) return Map.of("enabled", false);
        var market = new TreeMap<String, Object>();
        var capture = new TreeMap<String, Object>();
        marketInputs.forEach((home, inputs) -> market.put(home, inputs.facts()));
        captureInputs.forEach((home, inputs) -> capture.put(home, inputs.facts()));
        return Map.of("enabled", true, "marketByHome", market, "captureByHome", capture);
    }
    static Span routePhase(net.minecraft.server.level.ServerLevel level,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId home) {
        var host = FrontierV3PersistentHosts.get(level.getServer());
        return host == null ? DISABLED : host.metrics().economicPhase(EconomicPhase.ROUTE, home);
    }

    private long completedBudgetTicks, exceededBudgetTicks, remainingBudgetNanos, exceededBudgetNanos, maxBudgetOverrunNanos;
    private long hostOver50Millis;
    private final Map<Key, Timing> stages = new TreeMap<>();
    private final Map<QueueKey, Queue> queues = new TreeMap<>();
    private long droppedAttributions;
    private long auditReadyWithoutWake;
    private QueuePressure pressure;
    private long hostSamples, longestWorkNanos;
    private Key longestWork;

    @Override
    public Span begin(Stage stage, String kind, String owner) {
        Key key = new Key(stage, kind, owner); long started = System.nanoTime();
        var traced = FrontierV3DelayTrace.stage(stage, kind, owner);
        if (stage == Stage.HOST_TICK) { longestWork = null; longestWorkNanos = 0L; }
        return () -> {
            FrontierV3DelayTrace.close(traced);
            long elapsed = Math.max(0L, System.nanoTime() - started);
            timing(key).record(elapsed);
            if (stage != Stage.HOST_TICK && stage != Stage.HOST_TURN && elapsed > longestWorkNanos) {
                longestWork = key; longestWorkNanos = elapsed;
            }
            if (stage == Stage.HOST_TICK) {
                hostSamples++; if (elapsed > 50_000_000L) hostOver50Millis++;
                // Exact outliers, not a sampled recent-64 window: diagnostic only.
                if (elapsed > 80_000_000L) io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info(
                        "PMV3_SLOW_TICK sample={} durationNanos={} longestStage={} longestNanos={}",
                        hostSamples, elapsed, longestWork, longestWorkNanos);
            }
            if (stage == Stage.HOST_TURN && kind.equals("pm-ready-continuation") && elapsed > 80_000_000L)
                io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info(
                        "PMV3_SLOW_READY_TURN durationNanos={} longestStage={} longestNanos={}", elapsed, longestWork, longestWorkNanos);
        };
    }

    /** Inclusive cost of the one registered operation dispatched by the parent budget.
     * Do not add this to the exclusive phase totals. */
    Span economicStep(EconomicStep step, io.farfrontier.palemirror.frontier.v3.api.SubjectId home) {
        if (!economicProfiling) return DISABLED;
        var measured = step == EconomicStep.CURRENT && activeEconomicService != null
                && activeEconomicService.service == EconomicService.READY ? EconomicStep.CURRENT_READY : step;
        var key = new Key(Stage.PHYSICAL, "economy-step/" + measured.name().toLowerCase(java.util.Locale.ROOT), home.value());
        long started = economicClock.getAsLong();
        return () -> {
            int maximum = io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity.MAX_SETTLEMENTS * EconomicStep.values().length
                    + 2 * EconomicService.values().length;
            var selected = key;
            if (!economicSteps.containsKey(key) && economicSteps.size() >= maximum) {
                selected = new Key(Stage.PHYSICAL, "economy-step/other", "other");
                droppedAttributions++;
            }
            long elapsed = Math.max(0L, economicClock.getAsLong() - started);
            economicSteps.computeIfAbsent(selected, ignored -> new Timing()).record(elapsed);
            if (activeEconomicService != null) activeEconomicService.attributed += elapsed;
        };
    }

    /** The whole native economy service and its world-owned residual, which
     * includes routing, dispatch, deadlines and accounting overhead. */
    Span economicService(EconomicService service) {
        if (!economicProfiling) return DISABLED;
        if (activeEconomicService != null) throw new IllegalStateException("economic service spans overlap");
        activeEconomicService = new EconomicServiceSpan(service, economicClock.getAsLong());
        return activeEconomicService;
    }
    private final class EconomicServiceSpan implements Span {
        private final EconomicService service;
        private final long started;
        private long attributed;
        EconomicServiceSpan(EconomicService service, long started) { this.service = service; this.started = started; }
        public void close() {
            if (activeEconomicService != this) throw new IllegalStateException("economic service closed out of order");
            long elapsed = Math.max(0L, economicClock.getAsLong() - started);
            activeEconomicService = null;
            String name = service.name().toLowerCase(java.util.Locale.ROOT);
            economicSteps.computeIfAbsent(new Key(Stage.PHYSICAL, "economy-service/" + name, "world"), ignored -> new Timing()).record(elapsed);
            economicSteps.computeIfAbsent(new Key(Stage.PHYSICAL, "economy-overhead/" + name, "world"), ignored -> new Timing())
                    .record(Math.max(0L, elapsed - attributed));
        }
    }

    /** Exclusive server-thread cost. A nested measured phase is subtracted
     * from its parent's duration, so market work is not also counted in capture. */
    Span economicPhase(EconomicPhase phase, io.farfrontier.palemirror.frontier.v3.api.SubjectId home) {
        if (!economicProfiling) return DISABLED;
        var key = new Key(Stage.PHYSICAL, "economy-exclusive/" + phase.name().toLowerCase(java.util.Locale.ROOT), home.value());
        var scope = new EconomicSpan(key, activeEconomicScope, economicClock.getAsLong());
        activeEconomicScope = scope;
        return scope;
    }

    private final class EconomicSpan implements Span {
        private final Key key;
        private final EconomicSpan parent;
        private final long started;
        private long nested;
        private EconomicSpan(Key key, EconomicSpan parent, long started) {
            this.key = key; this.parent = parent; this.started = started;
        }
        @Override public void close() {
            if (activeEconomicScope != this) throw new IllegalStateException("economic timing scopes closed out of order");
            long elapsed = Math.max(0L, economicClock.getAsLong() - started);
            activeEconomicScope = parent;
            if (parent != null) parent.nested += elapsed;
            var selected = key;
            if (!economicStages.containsKey(key) && economicStages.size() >= MAX_ECONOMIC_PHASE_ATTRIBUTIONS) {
                selected = new Key(Stage.PHYSICAL, "economy-exclusive/other", "other");
                droppedAttributions++;
            }
            economicStages.computeIfAbsent(selected, ignored -> new Timing()).record(Math.max(0L, elapsed - nested));
        }
    }

    void completedNativeBudget(long allowance, long spent) {
        if (!economicProfiling) return;
        completedBudgetTicks++;
        if (spent > allowance) {
            long overrun = spent - allowance;
            exceededBudgetTicks++;
            exceededBudgetNanos += overrun;
            maxBudgetOverrunNanos = Math.max(maxBudgetOverrunNanos, overrun);
        } else remainingBudgetNanos += allowance - spent;
    }

    Map<String, Object> economicBudgetDiagnostic() {
        if (!economicProfiling) return Map.of("enabled", false);
        return Map.of("enabled", true, "completedBudgetTicks", completedBudgetTicks,
                "exceededBudgetTicks", exceededBudgetTicks, "remainingBudgetNanos", remainingBudgetNanos,
                "exceededBudgetNanos", exceededBudgetNanos, "maxBudgetOverrunNanos", maxBudgetOverrunNanos,
                "hostTickSamples", hostSamples, "hostTicksOver50Millis", hostOver50Millis);
    }

    @Override public boolean detailsEnabled() { return FrontierV3DelayTrace.stagesEnabled(); }
    @Override public Span detail(Stage stage, String kind, String owner) {
        var traced = FrontierV3DelayTrace.stage(stage, kind, owner);
        return traced == null ? null : () -> FrontierV3DelayTrace.close(traced);
    }

    @Override public Span action(io.farfrontier.palemirror.frontier.v3.api.WorldId world, ScheduledAction action,
            io.farfrontier.palemirror.frontier.v3.api.Revision revision, SimInstant at) {
        return FrontierV3DelayTrace.action(world, action, revision, at);
    }
    @Override public void transaction(io.farfrontier.palemirror.frontier.v3.kernel.TransactionRecord transaction, boolean published) {
        FrontierV3DelayTrace.transaction(transaction, published);
    }

    @Override
    public void observeQueue(SimInstant instant, int queueDepth, Optional<ScheduledAction> deferred) {
        if (queueDepth < 0) throw new IllegalArgumentException("queue depth cannot be negative");
        ScheduledAction action = deferred.orElse(null);
        QueueKey key = action == null ? new QueueKey("idle", "world") : new QueueKey(action.kind(), action.subject().value());
        long lag = action == null ? 0L : Math.max(0L, instant.ticks() - action.dueAt().ticks());
        queue(key).record(queueDepth, lag, instant.ticks());
        queue(new QueueKey("budget-deferred", "world")).record(action == null ? 0 : 1, lag, instant.ticks());
    }

    @Override
    public void observeQueue(SimInstant instant, int queueDepth, int parkedDepth,
                             Optional<ScheduledAction> deferred) {
        if (parkedDepth < 0 || parkedDepth > queueDepth)
            throw new IllegalArgumentException("parked depth exceeds canonical queue depth");
        observeQueue(instant, queueDepth, deferred);
        queue(new QueueKey("held-waiters", "world")).record(parkedDepth, 0L, instant.ticks());
        queue(new QueueKey("unparked-depth", "world")).record(queueDepth - parkedDepth,
                deferred.map(action -> Math.max(0L, instant.ticks() - action.dueAt().ticks())).orElse(0L), instant.ticks());
    }

    @Override public void observePressure(QueuePressure value) { pressure = value; }
    @Override public void observePressure(io.farfrontier.palemirror.frontier.v3.api.WorldId world, QueuePressure value) {
        pressure = value; FrontierV3DelayTrace.pressure(world.value(), value);
    }

    @Override
    public void observeWakeAudit(long count) {
        if (count < 0L) throw new IllegalArgumentException("wake audit count cannot be negative");
        auditReadyWithoutWake = count;
    }

    @Override
    public Snapshot snapshot() { return snapshot(true); }

    /** Keep the ordinary operator response within its existing size envelope. */
    Snapshot hostSnapshot() { return snapshot(false); }
    long[] completeTickHistogram() {
        var timing = stages.get(new Key(Stage.HOST_TICK, "minecraft-complete-tick", "world"));
        return timing == null ? new long[64] : timing.bins.clone();
    }


    List<StageSample> economicAreaSamples(String area) {
        var result = new ArrayList<StageSample>();
        economicStages.forEach((key, value) -> { if (key.owner().equals(area)) result.add(value.snapshot(key)); });
        result.addAll(economicServiceSamples(area));
        return List.copyOf(result);
    }

    List<StageSample> economicServiceSamples(String area) {
        return economicSteps.entrySet().stream()
                .filter(entry -> area.equals("all") || entry.getKey().owner().equals(area))
                .map(entry -> entry.getValue().snapshot(entry.getKey())).toList();
    }

    private Snapshot snapshot(boolean includeEconomicSteps) {
        List<StageSample> stageSamples = new ArrayList<>(stages.size());
        stages.forEach((key, value) -> stageSamples.add(value.snapshot(key)));
        economicStages.forEach((key, value) -> stageSamples.add(value.snapshot(key)));
        if (includeEconomicSteps) stageSamples.addAll(economicServiceSamples("all"));
        List<QueueSample> queueSamples = new ArrayList<>(queues.size());
        queues.forEach((key, value) -> queueSamples.add(value.snapshot(key)));
        return new Snapshot(stageSamples, queueSamples, droppedAttributions, auditReadyWithoutWake, Optional.ofNullable(pressure));
    }

    private Timing timing(Key requested) {
        Timing current = stages.get(requested);
        if (current != null) return current;
        Key selected = stages.size() < MAX_STAGE_ATTRIBUTIONS || requested.stage() == Stage.HOST_TURN || requested.stage() == Stage.HOST_TICK
                ? requested : new Key(requested.stage(), "other", "other");
        if (!selected.equals(requested)) droppedAttributions = droppedAttributions == Long.MAX_VALUE ? Long.MAX_VALUE : droppedAttributions + 1L;
        return stages.computeIfAbsent(selected, ignored -> new Timing());
    }

    private Queue queue(QueueKey requested) {
        Queue current = queues.get(requested);
        if (current != null) return current;
        QueueKey selected = queues.size() < MAX_QUEUE_ATTRIBUTIONS ? requested : new QueueKey("other", "other");
        if (!selected.equals(requested)) droppedAttributions = droppedAttributions == Long.MAX_VALUE ? Long.MAX_VALUE : droppedAttributions + 1L;
        return queues.computeIfAbsent(selected, ignored -> new Queue());
    }

    private record Key(Stage stage, String kind, String owner) implements Comparable<Key> {
        @Override public int compareTo(Key other) {
            int byStage = stage.compareTo(other.stage); if (byStage != 0) return byStage;
            int byKind = kind.compareTo(other.kind); return byKind != 0 ? byKind : owner.compareTo(other.owner);
        }
    }

    private record QueueKey(String kind, String owner) implements Comparable<QueueKey> {
        @Override public int compareTo(QueueKey other) {
            int byKind = kind.compareTo(other.kind); return byKind != 0 ? byKind : owner.compareTo(other.owner);
        }
    }

    private static final class Timing {
        private final long[] bins = new long[64];
        private final long[] recent = new long[64];
        private int recentCursor, recentCount;
        private long samples, totalNanos, maxNanos;

        private void record(long nanos) {
            samples = saturatingAdd(samples, 1L); totalNanos = saturatingAdd(totalNanos, nanos); maxNanos = Math.max(maxNanos, nanos);
            int bin = bin(nanos); bins[bin] = saturatingAdd(bins[bin], 1L);
            recent[recentCursor] = nanos; recentCursor = (recentCursor + 1) % recent.length;
            recentCount = Math.min(recent.length, recentCount + 1);
        }

        private StageSample snapshot(Key key) {
            return new StageSample(key.stage(), key.kind(), key.owner(), samples, totalNanos, maxNanos,
                    percentile(50), percentile(95), percentile(99), recentCount == 0 ? 0 : recent[(recentCursor + recent.length - 1) % recent.length],
                    recentCount, java.util.Arrays.stream(recent).reduce(0L, Timing::saturatingAdd), java.util.Arrays.stream(recent).max().orElse(0));
        }

        private long percentile(int percentile) {
            if (samples == 0L) return 0L;
            long wholeHundreds = samples / 100L, remainder = samples % 100L;
            long required = Math.max(1L, wholeHundreds * percentile + Math.ceilDiv(remainder * percentile, 100L));
            long observed = 0L;
            for (int index = 0; index < bins.length; index++) {
                observed += bins[index];
                if (observed >= required) return index == 63 ? Long.MAX_VALUE : 1L << (index + 1);
            }
            throw new IllegalStateException("timing histogram is inconsistent");
        }

        private static int bin(long nanos) {
            if (nanos <= 1L) return 0;
            return Math.min(63, 63 - Long.numberOfLeadingZeros(nanos));
        }

        private static long saturatingAdd(long left, long right) {
            return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
        }
    }

    private static final class Queue {
        private long samples, currentLagTicks, maxLagTicks, observedAtTicks = -1;
        private int currentDepth, maxDepth;

        private void record(int depth, long lag, long observedAt) {
            samples = samples == Long.MAX_VALUE ? Long.MAX_VALUE : samples + 1L; currentDepth = depth; maxDepth = Math.max(maxDepth, depth);
            currentLagTicks = lag; maxLagTicks = Math.max(maxLagTicks, lag);
            observedAtTicks = observedAt;
        }

        private QueueSample snapshot(QueueKey key) {
            return new QueueSample(key.kind(), key.owner(), samples, currentDepth, maxDepth, currentLagTicks, maxLagTicks, observedAtTicks);
        }
    }
}
