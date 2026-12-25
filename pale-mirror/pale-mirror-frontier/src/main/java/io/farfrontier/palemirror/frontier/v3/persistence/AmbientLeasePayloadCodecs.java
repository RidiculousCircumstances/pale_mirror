package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/** Isolated WAL codecs for the persisted ambient HOT/COLD execution boundary. */
final class AmbientLeasePayloadCodecs {
    private AmbientLeasePayloadCodecs() { }
    static PayloadCodec prepared() { return new PreparedCodec(); }
    static PayloadCodec bodyConfirmed() { return new BodyConfirmedCodec(); }
    static PayloadCodec transition() { return new TransitionCodec(); }
    static PayloadCodec released() { return new ReleasedCodec(); }
    static PayloadCodec restartAbsenceObserved() { return new RestartAbsenceObservedCodec(); }

    private static final class PreparedCodec implements PayloadCodec {
        @Override public String type() { return "frontier.ambient_lease_prepared"; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> writeLease(output, ((AmbientLeasePrepared) payload).lease())); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> new AmbientLeasePrepared(readLease(input))); }
    }
    private static final class BodyConfirmedCodec implements PayloadCodec {
        @Override public String type() { return "frontier.ambient_body_confirmed"; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
            AmbientBodyConfirmed confirmed = (AmbientBodyConfirmed) payload;
            FrontierValueCodec.writeSubject(output, confirmed.actorId()); output.writeLong(confirmed.leaseRevision());
            output.writeByte(confirmed.boundary().wireTag()); writeBody(output, confirmed.previousBody()); writeBody(output, confirmed.observedBody());
            FrontierValueCodec.writeSubject(output, confirmed.bodyId().actorId()); output.writeLong(confirmed.bodyId().physicalEpoch());
            PedestrianRouteReceiptCodec.write(output, confirmed.placementRoute());
        }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input ->
                new AmbientBodyConfirmed(FrontierValueCodec.readSubject(input).value(), input.readLong(),
                        AmbientBodyConfirmed.Boundary.fromWireTag(input.readUnsignedByte()), readBody(input), readBody(input),
                        new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(
                                FrontierValueCodec.readSubject(input).value(), input.readLong()),
                        PedestrianRouteReceiptCodec.read(input))); }
    }
    private static final class TransitionCodec implements PayloadCodec {
        @Override public String type() { return "frontier.ambient_lease_transition"; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> { AmbientLeaseTransition transition = (AmbientLeaseTransition) payload;
            FrontierValueCodec.writeSubject(output, transition.actorId()); output.writeByte(transition.status().wireTag()); }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> {
            var actor = FrontierValueCodec.readSubject(input); int status = input.readUnsignedByte();
            if (status >= AmbientLeaseStatus.values().length) throw new IllegalArgumentException("unknown ambient lease status");
            return new AmbientLeaseTransition(actor.value(), FrontierWireTags.require(AmbientLeaseStatus.class, status));
        }); }
    }
    private static final class ReleasedCodec implements PayloadCodec {
        @Override public String type() { return "frontier.ambient_lease_released"; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> { AmbientLeaseReleased release = (AmbientLeaseReleased) payload;
            FrontierValueCodec.writeSubject(output, release.actorId()); writeBody(output, release.body()); output.writeLong(release.health().raw()); }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> new AmbientLeaseReleased(
                FrontierValueCodec.readSubject(input).value(), readBody(input), new FixedScalar(input.readLong()))); }
    }
    private static final class RestartAbsenceObservedCodec implements PayloadCodec {
        @Override public String type() { return "frontier.ambient_lease_restart_absence_observed"; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
            AmbientLeaseRestartAbsenceObserved absence = (AmbientLeaseRestartAbsenceObserved) payload;
            FrontierValueCodec.writeSubject(output, absence.actorId()); writeBody(output, absence.body());
            FrontierValueCodec.writeDiagnosticTuple(output, absence.diagnostic());
        }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> new AmbientLeaseRestartAbsenceObserved(
                FrontierValueCodec.readSubject(input).value(), readBody(input), FrontierValueCodec.readDiagnosticTuple(input))); }
    }
    private static void writeLease(DataOutputStream output, AmbientActorLease lease) throws IOException {
        FrontierValueCodec.writeSubject(output, lease.actorId()); writeBody(output, lease.handoffBody()); output.writeLong(lease.handoffInstant().ticks());
        output.writeLong(lease.revision()); output.writeByte(lease.status().wireTag()); output.writeByte(lease.goal().wireTag()); writeBody(output, lease.goalBody());
    }
    private static AmbientActorLease readLease(DataInputStream input) throws IOException {
        var actor = FrontierValueCodec.readSubject(input); BodyPosition handoff = readBody(input);
        long instant = input.readLong(); long revision = input.readLong(); int status = input.readUnsignedByte(); int goal = input.readUnsignedByte();
        BodyPosition goalBody = readBody(input);
        if (status >= AmbientLeaseStatus.values().length) throw new IllegalArgumentException("unknown ambient lease value");
        return new AmbientActorLease(actor.value(), handoff, new SimInstant(instant), revision, FrontierWireTags.require(AmbientLeaseStatus.class, status), FrontierWireTags.require(AmbientGoalKind.class, goal), goalBody);
    }
    private static void writeBody(DataOutputStream output, BodyPosition body) throws IOException { output.writeInt(body.x()); output.writeInt(body.y()); output.writeInt(body.z()); }
    private static BodyPosition readBody(DataInputStream input) throws IOException { return new BodyPosition(input.readInt(), input.readInt(), input.readInt()); }
}
