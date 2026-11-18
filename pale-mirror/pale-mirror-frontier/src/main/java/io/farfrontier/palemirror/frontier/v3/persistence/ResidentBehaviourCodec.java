package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.routine.ResidentRoutine;
import io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse;
import java.io.*;
import java.util.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.CombatWire.*;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentBehaviourState.*;

/** Bounded current personal-purpose checkpoint. No aggregate world or legacy routine reducer. */
public final class ResidentBehaviourCodec {
    private static final int FORMAT = 3, MAX_BYTES = 4 * 1024 * 1024;
    private ResidentBehaviourCodec() { }
    public static byte[] snapshot(ResidentBehaviourState state) { return write(out -> state(out, state)); }
    public static ResidentBehaviourState snapshot(byte[] bytes) { return read(bytes, ResidentBehaviourCodec::state); }
    public static byte[] event(Changed event) { return write(out -> { out.writeLong(event.predecessor()); state(out, event.next()); }); }
    public static Changed event(byte[] bytes) { return read(bytes, in -> new Changed(in.readLong(), state(in))); }
    private static void state(DataOutputStream out, ResidentBehaviourState state) throws IOException {
        ResidentAuthorityCodec.owner(out, state.owner()); out.writeLong(state.revision()); out.writeLong(state.sequence());
        out.writeInt(state.residents().size()); for (var actor : state.residents().stream().sorted().toList()) id(out, actor);
        out.writeInt(state.jobs().size()); for (var job : new TreeMap<>(state.jobs()).values()) job(out, job);
        out.writeInt(state.threats().size()); for (var entry : new TreeMap<>(state.threats()).entrySet()) {
            id(out, entry.getKey()); var value = entry.getValue(); out.writeUTF(value.observation().value()); ResidentAuthorityCodec.owner(out, value.source());
            out.writeLong(value.sourceRevision()); id(out, value.victim().actorId()); out.writeLong(value.victim().physicalEpoch()); target(out, value.target());
            surface(out, value.incident()); out.writeBoolean(value.visibleTarget().isPresent()); if (value.visibleTarget().isPresent()) surface(out, value.visibleTarget().orElseThrow()); out.writeLong(value.atTick());
                out.writeLong(value.quietUntil());
        }
        out.writeInt(state.cooldowns().size()); for (var entry : new TreeMap<>(state.cooldowns()).entrySet()) { id(out, entry.getKey()); out.writeLong(entry.getValue().completedSequence()); out.writeLong(entry.getValue().eligibleAt()); }
    }
    private static ResidentBehaviourState state(DataInputStream in) throws IOException {
        var owner = ResidentAuthorityCodec.owner(in); long revision = in.readLong(), sequence = in.readLong(); var members = new HashSet<SubjectId>();
        int n = count(in); for (int i = 0; i < n; i++) if (!members.add(id(in))) throw new IOException("duplicate personal member");
        var jobs = new HashMap<SubjectId, Job>(); n = count(in); for (int i = 0; i < n; i++) { var job = job(in); if (jobs.putIfAbsent(job.actor(), job) != null) throw new IOException("duplicate personal purpose"); }
        var threats = new HashMap<SubjectId, Threat>(); n = count(in); for (int i = 0; i < n; i++) {
            var actor = id(in); var observation = new CommandId(in.readUTF()); var source = ResidentAuthorityCodec.owner(in); long sourceRevision = in.readLong();
            var body = new ActorBodyId(id(in), in.readLong()); var target = target(in); var incident = surface(in);
            var visible = in.readBoolean() ? Optional.of(surface(in)) : Optional.<SurfaceAnchor>empty();
            if (threats.putIfAbsent(actor, new Threat(observation, source, sourceRevision, body, target, incident, visible, in.readLong(), in.readLong())) != null) throw new IOException("duplicate personal threat");
        }
        var cooldowns = new HashMap<SubjectId, Cooldown>(); n = count(in);
        for (int i = 0; i < n; i++) if (cooldowns.putIfAbsent(id(in), new Cooldown(in.readLong(), in.readLong())) != null) throw new IOException("duplicate personal cooldown");
        return new ResidentBehaviourState(owner, revision, members, jobs, threats, cooldowns, sequence);
    }
    private static void job(DataOutputStream out, Job job) throws IOException {
        out.writeByte(job.purpose().wireTag()); out.writeBoolean(job.routine().isPresent()); if (job.routine().isPresent()) out.writeByte(job.routine().orElseThrow().wireTag());
        ResidentAuthorityCodec.change(out, job.admission()); surface(out, job.target()); surface(out, job.origin()); out.writeByte(job.phase().wireTag());
        out.writeLong(job.startedAt()); out.writeLong(job.phaseAt()); out.writeLong(job.goalRevision());
        out.writeBoolean(job.seat().isPresent()); if (job.seat().isPresent()) SeatStateCodec.use(out, job.seat().orElseThrow());
        out.writeBoolean(job.release().isPresent()); if (job.release().isPresent()) ResidentAuthorityCodec.change(out, job.release().orElseThrow());
        out.writeBoolean(job.routeHint().isPresent()); if (job.routeHint().isPresent()) PedestrianPathProofCodec.write(out, job.routeHint().orElseThrow());
    }
    private static Job job(DataInputStream in) throws IOException {
        var purpose = Purpose.require(in.readUnsignedByte()); var routine = in.readBoolean() ? Optional.of(ResidentRoutine.Kind.fromWireTag(in.readUnsignedByte())) : Optional.<ResidentRoutine.Kind>empty();
        if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Acquire admission)) throw new IOException("personal job lost its admission");
        var target = surface(in); var origin = surface(in); var phase = Phase.require(in.readUnsignedByte()); long started = in.readLong(), at = in.readLong(), goal = in.readLong();
        var seat = in.readBoolean() ? Optional.of(SeatStateCodec.use(in)) : Optional.<SeatUse>empty();
        var release = Optional.<ResidentAuthorityChange.Release>empty(); if (in.readBoolean()) {
            if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Release value)) throw new IOException("personal release has wrong kind"); release = Optional.of(value);
        }
        var route = in.readBoolean() ? Optional.of(PedestrianPathProofCodec.read(in)) : Optional.<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof>empty();
        return new Job(purpose, routine, admission, target, origin, phase, started, at, goal, seat, release, route);
    }
    private static void surface(DataOutputStream out, SurfaceAnchor point) throws IOException { FrontierWorldStateCodec.writePosition(out, point.support()); }
    private static SurfaceAnchor surface(DataInputStream in) throws IOException { return new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)); }
    private static int count(DataInputStream in) throws IOException { return UnitGroupStateCodec.count(in, SimulationCapacity.MAX_RESIDENTS); }
    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try { var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { out.writeByte(FORMAT); writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IOException("personal checkpoint bound"); return bytes.toByteArray(); }
        catch (IOException error) { throw new IllegalArgumentException("cannot encode personal checkpoint", error); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length < 1 || bytes.length > MAX_BYTES) throw new IllegalArgumentException("personal checkpoint bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported personal schema; create a fresh world");
            var result = reader.read(in); if (in.available() != 0) throw new IOException("trailing personal bytes"); return result;
        } catch (IOException error) { throw new IllegalArgumentException("cannot decode personal checkpoint", error); }
    }
}
