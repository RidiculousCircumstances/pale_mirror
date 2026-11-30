package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.Gson;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.process.temporal.FieldWorkflowProtocol.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentCultivation;
import java.io.*;
import java.net.URI;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Main-thread projection of admitted visits into external macro coordination.
 * Only boundary changes cross the bridge; cell work never performs an RPC. */
final class FrontierV3TemporalFields implements AutoCloseable {
    private static final Gson JSON = new Gson();
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(FrontierV3TemporalFields.class);
    record Saved(Order order, Observation pending, long depositedStep, long knownStep) { }
    private final String home = System.getenv().getOrDefault("PM_TEMPORAL_FIELDS_HOME", "");
    private final FrontierV3TemporalRequests http;
    private final Path path;
    private final String world;
    private final java.util.function.Supplier<UUID> incarnation;
    private final Runnable ready;
    private final Map<SubjectId, Entry> visits = new HashMap<>();
    private volatile boolean closed;
    private final Map<SubjectId, java.util.function.Consumer<SubjectId>> actorWakeups = new java.util.concurrent.ConcurrentHashMap<>();
    void onReady(SubjectId home, java.util.function.Consumer<SubjectId> wake) {
        if (manages(home) && actorWakeups.putIfAbsent(home, Objects.requireNonNull(wake)) != null)
            throw new IllegalStateException("duplicate field continuation receiver");
    }
    FrontierV3TemporalFields(ServerLevel level, String world, java.util.function.Supplier<UUID> incarnation, Runnable ready) {
        this.world = world; this.incarnation = incarnation; this.ready = ready;
        path = level.getServer().getWorldPath(LevelResource.ROOT).resolve("frontier-v3/temporal-fields.json");
        http = home.isEmpty() ? null : new FrontierV3TemporalRequests(URI.create(System.getenv().getOrDefault("PM_TEMPORAL_BRIDGE_URL", "http://127.0.0.1:8097")));
        try {
            if (Files.exists(path)) {
                if (Files.size(path) > 1048576) throw new IllegalStateException("field process checkpoint too large");
                for (var saved : JSON.fromJson(Files.readString(path), Saved[].class)) {
                    if (!saved.order().world().startsWith(world + "@") || !saved.order().home().equals(home)) throw new IllegalStateException("foreign field process checkpoint");
                    var entry = new Entry(saved.order()); entry.pending = saved.pending(); entry.depositedStep = saved.depositedStep();
                    entry.knownStep = saved.knownStep();
                    visits.put(new SubjectId(saved.order().visit()), entry);
                }
            }
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    boolean manages(SubjectId settlement) { return settlement.value().equals(home); }
    boolean enabled() { return !home.isEmpty(); }
    Set<SubjectId> pendingActors(SubjectId settlement) {
        if (!manages(settlement)) return Set.of();
        return visits.values().stream().filter(entry -> entry.remote == null || entry.remote.stage() != Stage.DONE)
                .map(entry -> new SubjectId(entry.order.actor())).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    CultivationProcessControl.Operation operation(CultivationJob job) {
        if (!manages(job.admission().operation().producer().subject())) return CultivationProcessControl.Operation.LOCAL;
        var entry = visits.get(job.id());
        return entry == null || entry.remote == null || entry.remote.stage() == Stage.DONE ? CultivationProcessControl.Operation.WAIT
                : CultivationProcessControl.Operation.valueOf(entry.remote.stage().name());
    }
    void advance(ServerLevel level, FrontierV3SecurityOwners.Bindings bindings, ActorSystem<?> system) {
        if (closed || home.isEmpty()) return;
        var handle = bindings.cultivations().get(new SubjectId(home));
        var state = handle == null ? null : handle.state().orElse(null); if (state == null) return;
        for (var job : state.jobs().values()) visits.computeIfAbsent(job.id(), ignored -> new Entry(new Order(world + "@" + incarnation.get(), home,
                job.id().value(), job.actor().value(), job.site().value(), initial(job))));
        var active = state.jobs().values().stream().map(CultivationJob::id).collect(java.util.stream.Collectors.toSet());
        for (var entry : visits.values()) {
            var addressed = actorWakeups.get(handle.owner.subject());
            entry.wake = () -> { if (!closed) {
                bindings.economyReady(handle.owner);
                if (addressed != null) addressed.accept(new SubjectId(entry.order.actor()));
                ready.run();
            } };
            if (!entry.order.world().equals(world + "@" + incarnation.get())) throw new IllegalStateException("field process incarnation changed");
            entry.exchange(entry.wake);
            var job = state.jobs().get(new SubjectId(entry.order.actor()));
            if (job != null && !job.id().value().equals(entry.order.visit())) job = null;
            if (entry.remote == null || entry.remote.stage() == Stage.DONE) continue;
            if (job == null) {
                var empty = new Boundary(false, false, 0, 0, 0, 1);
                entry.observe(entry.remote.stage() == Stage.CLOSE ? Kind.FINISHED : Kind.ABORTING, level.getGameTime(), empty, "admitted job released by cultivation owner");
            } else if (closing(job) && entry.remote.stage() != Stage.CLOSE) {
                entry.observe(Kind.ABORTING, level.getGameTime(), new Boundary(false, false, 0, 0, 0, 1), "owner completing interruption/cleanup; phase=" + job.phase());
            }
            if (job != null) entry.install(handle, system, entry.wake);
        }
        visits.values().removeIf(entry -> !active.contains(new SubjectId(entry.order.visit())) && entry.remote != null && entry.remote.stage() == Stage.DONE && entry.request == null);
    }
    private static Stage initial(CultivationJob job) {
        if (closing(job)) return Stage.CLOSE;
        return switch (job.phase()) {
            case ADMITTING, RESERVING_TOOL, TO_TOOL, TAKE_TOOL -> Stage.EQUIP;
            case SELECT_STORE, TO_STORE, DEPOSIT -> Stage.DEPOSIT;
            default -> Stage.CULTIVATE;
        };
    }
    private static boolean closing(CultivationJob job) {
        return switch (job.phase()) {
            case TO_RETURN_TOOL, RETURN_TOOL, RELEASE_TOOL, CLEARING, RELEASING -> true;
            default -> false;
        };
    }
    void boundary(CultivationJob job, Boundary facts, long tick) {
        var entry = visits.get(job.id());
        if (entry == null || entry.remote == null || job.phase() != CultivationJob.Phase.SELECT_CELL || job.stock().isPresent() || job.toolRequest().isPresent()) return;
        switch (entry.remote.stage()) {
            case EQUIP -> entry.observe(Kind.EQUIPPED, tick, facts, "tool issue adopted; safe cell boundary");
            case CULTIVATE -> {
                if (facts.coordinatorNeeded()) entry.observe(Kind.BOUNDARY, tick, facts, "current work/tool/cell/cargo boundary");
            }
            case DEPOSIT -> {
                if (facts.cargo() == 0) entry.observe(entry.depositedStep == entry.remote.step() ? Kind.DEPOSIT_CLOSED : Kind.CARGO_EXHAUSTED, tick, facts,
                        entry.depositedStep == entry.remote.step() ? "actual stock transfer adopted and visit released its loan" : "no remaining cargo; no deposit claimed");
            }
            default -> { }
        }
    }
    /** Exactly the existing owner's successful transfer adoption, not aggregate stock coincidence. */
    void deposited(CultivationWorkReview.Input input, CultivationOwnerState after) {
        var before = input.expected().orElse(null);
        if (before == null || before.phase() != CultivationJob.Phase.DEPOSIT || before.stock().isEmpty()) return;
        var next = after.jobs().get(before.actor());
        if (next == null || !next.id().equals(before.id()) || next.phase() != CultivationJob.Phase.SELECT_CELL || next.delivery().isPresent()) return;
        var entry = visits.get(before.id()); if (entry == null) return;
        var request = before.stock().orElseThrow().request(); var stock = input.stock();
        boolean applied = request instanceof ResourceStockColdChange.Transfer cold && stock.accepted(cold)
                || request instanceof ResourceStockChange.Prepared prepared && Optional.ofNullable(stock.closed().get(after.owner()))
                    .filter(receipt -> receipt.observed().request().equals(prepared) && receipt.observed().outcome() == ResourceStockChange.Outcome.APPLIED).isPresent();
        if (applied) entry.depositedStep = entry.knownStep;
    }
    private final class Entry {
        final Order order;
        State remote;
        Observation pending;
        boolean started, observing;
        long depositedStep = -1, knownStep = 1;
        long nextRequest;
        CompletableFuture<HttpResponse<String>> request;
        CompletableFuture<PersistentCultivation.Receipt> granting;
        CultivationProcessControl.Grant installed, installing;
        UUID installedEpoch, installingEpoch;
        Runnable wake = ready;
        Entry(Order order) { this.order = order; }
        void observe(Kind kind, long tick, Boundary facts, String proof) {
            if (pending != null || remote == null || remote.stage() == Stage.DONE) return;
            pending = new Observation(order.workflowId(), remote.step(), remote.stage(), kind, tick, facts, proof);
            wake.run();
        }
        void install(FrontierV3SecurityOwners.CultivationHandle handle, ActorSystem<?> system, Runnable signal) {
            if (granting != null) {
                if (!granting.isDone()) return;
                if (!granting.isCompletedExceptionally() && granting.join().accepted() && Objects.equals(installingEpoch, handle.processEpoch)) {
                    installed = installing; installedEpoch = installingEpoch;
                }
                granting = null;
            }
            var desired = new CultivationProcessControl.Grant(new SubjectId(order.visit()), remote.step(), CultivationProcessControl.Operation.valueOf(remote.stage().name()));
            if (desired.equals(installed) && Objects.equals(installedEpoch, handle.processEpoch)) return;
            installing = desired; installingEpoch = handle.processEpoch;
            granting = AskPattern.<PersistentCultivation.Command, PersistentCultivation.Receipt>ask(handle.actor,
                    reply -> new PersistentCultivation.ProcessGrant(new SubjectId(order.actor()), desired, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            granting.whenComplete((ignored, failure) -> signal.run());
        }
        void exchange(Runnable signal) {
            if (request != null) {
                if (!request.isDone()) return;
                try {
                    var response = request.join();
                    if (response.statusCode() == 200 && !observing) {
                        var value = JSON.fromJson(response.body(), State.class);
                        if (!order.equals(value.order())) throw new IllegalStateException("foreign field process reply");
                        if (value.step() < knownStep) throw new IllegalStateException("field coordinator regressed");
                        if (remote == null || remote.step() != value.step()) {
                            LOG.info("PM_TEMPORAL_FIELD stage={} step={} workflow={}", value.stage(), value.step(), order.workflowId());
                        }
                        remote = value; knownStep = value.step(); started = true;
                        if (pending != null && (pending.step() < remote.step() || pending.stage() != remote.stage())) pending = null;
                    }
                } catch (CompletionException unavailable) { /* retain exact process and pending evidence */ }
                finally {
                    request = null; nextRequest = System.nanoTime() + 500_000_000L;
                    if (pending != null || remote == null) http.wakeAfter(Duration.ofMillis(500), signal);
                }
            }
            if (System.nanoTime() < nextRequest || remote != null && remote.stage() == Stage.DONE) return;
            // This workflow has no independent timer: after a confirmed grant,
            // it can change only on our next boundary evidence. Park the RPC.
            if (started && remote != null && pending == null) return;
            // A signal is followed by a query. Retain the signal until that query
            // proves its step advanced, so lost replies are safely retryable.
            observing = pending != null && !observing;
            request = http.post(observing ? "/field-observed" : started ? "/field-state" : "/field-order", observing ? pending : order);
            request.whenComplete((ignored, failure) -> signal.run());
        }
    }
    @Override public void close() {
        if (closed) return; closed = true;
        if (home.isEmpty()) return;
        actorWakeups.clear();
        http.close();
        var saved = visits.values().stream().map(entry -> new Saved(entry.order, entry.pending, entry.depositedStep, entry.knownStep)).toList();
        try {
            Files.createDirectories(path.getParent()); var staged = Files.createTempFile(path.getParent(), ".temporal-fields-", ".json");
            Files.writeString(staged, JSON.toJson(saved)); Files.move(staged, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
}
