package io.farfrontier.palemirror.internal.frontier.v3.trace;

import com.google.gson.Gson;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import jdk.jfr.*;

/** Optional observations only. Producers supply meaning; JFR owns buffering and retention. */
public final class ActivityTrace {
    private static final Gson JSON = new Gson();
    private static volatile Session active;
    private ActivityTrace() { }
    public record Scope(UUID incarnation, WorldId world, SubjectId settlement) {
        public Scope { Objects.requireNonNull(incarnation); Objects.requireNonNull(world); Objects.requireNonNull(settlement); }
    }
    public enum Kind { STATE, SAMPLE, DECISION, EVENT, CAPTURE }
    @Name("pale_mirror.ResidentActivity") @Label("Resident activity observation") @Category("Pale Mirror") @StackTrace(false) @Enabled(false)
    public static final class Point extends Event {
        public int schema = 1;
        public long sequence, tick, revision, generation = -1;
        public String capture, incarnation, world, settlement, actor, execution, activity, component, kind, phase, reason, reference, mode, facts;
    }
    public static boolean enabled(Scope scope) { var s = active; return s != null && s.scope.equals(scope) && !s.closed; }
    public static boolean enabled(UUID incarnation) { var s = active; return s != null && s.scope.incarnation().equals(incarnation) && !s.closed; }
    /** No canonical state or callbacks are retained by a capture. */
    public static void record(Scope scope, ActorExecutionId execution, String component, Kind kind, String phase,
            String reason, String reference, long tick, long revision, String mode, Map<String, ?> facts) {
        var s = active;
        if (s == null || !s.scope.equals(scope) || s.closed) return;
        try { s.record(execution, component, kind, phase, reason, reference, tick, revision, mode, facts); }
        catch (RuntimeException diagnosticFailure) {
            s.failure(execution, component, phase, reference, tick, revision, "SERIALIZATION_FAILED",
                    diagnosticFailure.getClass().getName() + ": " + diagnosticFailure.getMessage(), -1);
        }
    }
    public static Session start(Scope scope, Path destination, Duration age, long bytes, Map<String, ?> metadata) throws IOException {
        if (age.isNegative() || age.isZero() || bytes < 1024 * 1024 || bytes > 256L * 1024 * 1024)
            throw new IllegalArgumentException("invalid activity trace retention");
        synchronized (ActivityTrace.class) {
            if (active != null) throw new IllegalStateException("activity trace already active");
            var session = new Session(scope, destination, age, bytes);
            try {
                session.recording.start(); active = session;
                session.record(null, "capture", Kind.CAPTURE, "START", "", "", -1, -1, "", metadata);
                return session;
            } catch (RuntimeException failure) { active = null; session.recording.close(); throw failure; }
        }
    }
    public static final class Session implements AutoCloseable {
        private static final int MAX_KEYS = 4096, MAX_FACT_CHARS = 4096;
        public final UUID id = UUID.randomUUID();
        public final Scope scope;
        public final Path destination;
        private final Recording recording = new Recording();
        private final Map<String, Last> last = new LinkedHashMap<>(128, .75f, true);
        private record Last(String fingerprint, long tick) { }
        private volatile boolean closed;
        private long sequence, errors, evictedKeys;
        private Session(Scope scope, Path destination, Duration age, long bytes) throws IOException {
            this.scope = Objects.requireNonNull(scope); this.destination = Objects.requireNonNull(destination);
            recording.setName("Pale Mirror activities " + id);
            recording.enable(Point.class).withoutStackTrace(); recording.enable("jdk.DataLoss");
            recording.enable("io.farfrontier.palemirror.ProductionPlanSolve").withoutStackTrace();
            recording.enable("io.farfrontier.palemirror.ProductionPlanWitness").withoutStackTrace();
            recording.enable("io.farfrontier.palemirror.ProductionPlanProblem").withStackTrace();
            recording.setToDisk(true); recording.setMaxAge(age); recording.setMaxSize(bytes);
            try { recording.setDestination(destination); recording.setDumpOnExit(true); }
            catch (IOException failure) { recording.close(); throw failure; }
        }
        private synchronized void failure(ActorExecutionId execution, String component, String phase, String reference,
                long tick, long revision, String reason, String error, int characters) {
            if (closed) return;
            errors++;
            // Record primitive bounded provenance through the same JFR buffer.
            // A failed observer must not hide its source or escape into gameplay.
            try {
                String detail = JSON.toJson(Map.of("producerComponent", bounded(component, 96), "producerPhase", bounded(phase, 96),
                        "error", bounded(error, 160), "factCharacters", characters));
                emit(execution, "capture", Kind.EVENT, "PRODUCER_ERROR", reason, bounded(reference, 160), tick, revision, "DIAGNOSTIC", detail);
            } catch (RuntimeException ignored) { /* The error count still certifies incomplete observation. */ }
        }
        private static String bounded(String value, int maximum) {
            value = String.valueOf(value);
            return value.substring(0, Math.min(value.length(), maximum));
        }
        private synchronized void record(ActorExecutionId execution, String component, Kind kind, String phase,
                String reason, String reference, long tick, long revision, String mode, Map<String, ?> facts) {
            if (closed) return;
            String detail = JSON.toJson(new TreeMap<>(facts));
            if (detail.length() > MAX_FACT_CHARS) {
                failure(execution, component, phase, reference, tick, revision, "FACTS_TOO_LARGE", "event facts exceed the retained limit", detail.length());
                return;
            }
            String actor = execution == null ? "" : execution.actorId().value();
            String owner = execution == null ? "" : execution.activityOwnerId().value();
            String key = component + '\n' + actor + '\n' + reference;
            String fingerprint = owner + ":" + (execution == null ? -1 : execution.generation()) + ':' + phase + ':' + reason + ':' + mode + ':' + detail;
            if (kind != Kind.EVENT && kind != Kind.CAPTURE) {
                var previous = last.get(key);
                if (previous != null && (kind == Kind.SAMPLE ? tick >= previous.tick() && tick - previous.tick() < 100 : fingerprint.equals(previous.fingerprint()) && (tick < 0 || tick >= previous.tick() && tick - previous.tick() < 100))) return;
                last.put(key, new Last(fingerprint, tick));
                if (last.size() > MAX_KEYS) { last.remove(last.keySet().iterator().next()); evictedKeys++; }
            }
            emit(execution, component, kind, phase, reason, reference, tick, revision, mode, detail);
        }
        private void emit(ActorExecutionId execution, String component, Kind kind, String phase,
                String reason, String reference, long tick, long revision, String mode, String detail) {
            String actor = execution == null ? "" : execution.actorId().value();
            String owner = execution == null ? "" : execution.activityOwnerId().value();
            var e = new Point(); e.sequence = ++sequence; e.capture = id.toString();
            e.incarnation = scope.incarnation().toString(); e.world = scope.world().value(); e.settlement = scope.settlement().value();
            e.actor = actor; e.execution = owner; e.generation = execution == null ? -1 : execution.generation();
            e.activity = execution == null ? "" : execution.activityKind().name(); e.component = component; e.kind = kind.name();
            e.phase = phase; e.reason = reason; e.reference = reference; e.tick = tick; e.revision = revision; e.mode = mode; e.facts = detail; e.commit();
        }
        public synchronized Map<String, Object> status() {
            return Map.of("capture", id.toString(), "closed", closed, "events", sequence, "errors", errors, "evictedKeys", evictedKeys,
                    "bytes", recording.getSize(), "maxBytes", recording.getMaxSize(), "maxAgeSeconds", recording.getMaxAge().toSeconds(), "file", destination.toString());
        }
        /** Called on the diagnostic I/O worker, never a Minecraft/owner turn. */
        public Path dump(Path target) throws IOException { recording.dump(target); return target; }
        public synchronized Path finish() throws IOException {
            if (closed) return destination;
            synchronized (this) {
                if (!closed) {
                    record(null, "capture", Kind.CAPTURE, "END", "", "", -1, -1, "", Map.of("errors", errors, "evictedKeys", evictedKeys));
                    closed = true;
                }
            }
            synchronized (ActivityTrace.class) { if (active == this) active = null; }
            try { recording.stop(); return destination; } finally { recording.close(); }
        }
        @Override public void close() throws IOException { if (!closed) finish(); }
    }
}
