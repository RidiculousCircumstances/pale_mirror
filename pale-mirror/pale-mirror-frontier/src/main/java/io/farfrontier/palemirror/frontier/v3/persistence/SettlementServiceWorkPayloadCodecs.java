package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodecs;
import io.farfrontier.palemirror.frontier.v3.model.*;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Stable WAL codecs owned by the settlement-service-work process. */
final class SettlementServiceWorkPayloadCodecs {
    private SettlementServiceWorkPayloadCodecs() { }

    static PayloadCodecs codecs() { return new PayloadCodecs(List.of(new Started(), new Prepared(), new Handoff(),
            new TraversalAdvanced(), new TraversalBlocked(), new Progressed())); }

    private static final class Started implements PayloadCodec {
        @Override public String type() { return "frontier.settlement_service_work_started"; }

        @Override public byte[] encode(FrontierPayload payload) {
            SettlementServiceWorkStarted started = (SettlementServiceWorkStarted) payload;
            return FrontierPayloadIO.encodePayload(output -> {
                FrontierValueCodec.writeSubject(output, started.taskId());
                SettlementServiceWorkStateCodec.writeOne(output, started.work());
                PhysicalIntentPayloadCodec.write(output, started.inputIssueIntent());
                PhysicalIntentPayloadCodec.write(output, started.endpointIntent());
                ActorExecutionStateCodec.writeId(output, started.execution());
            });
        }

        @Override public FrontierPayload decode(byte[] bytes) {
            return FrontierPayloadIO.decodePayload(bytes, input -> {
                SubjectId task = FrontierValueCodec.readSubject(input).value();
                SettlementServiceWork work = SettlementServiceWorkStateCodec.readOne(input);
                PhysicalIntent inputIssue = PhysicalIntentPayloadCodec.read(input);
                PhysicalIntent endpoint = PhysicalIntentPayloadCodec.read(input);
                return new SettlementServiceWorkStarted(task, work, inputIssue, endpoint, ActorExecutionStateCodec.readId(input));
            });
        }
    }

    private static final class Prepared implements PayloadCodec {
        @Override public String type() { return "frontier.settlement_service_work_scene_lease_prepared"; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output ->
                writeLease(output, ((SettlementServiceWorkSceneLeasePrepared) payload).lease())); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input ->
                new SettlementServiceWorkSceneLeasePrepared(readLease(input))); }
    }

    private static final class Handoff implements PayloadCodec {
        @Override public String type() { return "frontier.settlement_service_work_scene_lease_handoff"; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
            SettlementServiceWorkSceneLeaseHandoff handoff = (SettlementServiceWorkSceneLeaseHandoff) payload;
            writeLease(output, handoff.lease()); writeMembers(output, handoff.ambientMembers());
        }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input ->
                new SettlementServiceWorkSceneLeaseHandoff(readLease(input), readMembers(input))); }
    }

    private static final class TraversalAdvanced implements PayloadCodec {
        @Override public String type() { return "frontier.settlement_service_work_traversal_advanced"; }
        @Override public byte[] encode(FrontierPayload payload) { SettlementServiceWorkTraversalAdvanced advanced = (SettlementServiceWorkTraversalAdvanced) payload;
            return FrontierPayloadIO.encodePayload(output -> { writeIdLeaseBody(output, advanced.workId(), advanced.leaseId(), advanced.observedWorker()); output.writeShort(advanced.nextCursor());
                    WorkObservationCodecs.writeService(output, advanced.observation()); }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> {
            IdLeaseBody value = readIdLeaseBody(input); return new SettlementServiceWorkTraversalAdvanced(value.workId(), value.leaseId(), value.body(), input.readUnsignedShort(), WorkObservationCodecs.readService(input)); }); }
    }

    private static final class TraversalBlocked implements PayloadCodec {
        @Override public String type() { return "frontier.settlement_service_work_traversal_blocked"; }
        @Override public byte[] encode(FrontierPayload payload) { SettlementServiceWorkTraversalBlocked blocked = (SettlementServiceWorkTraversalBlocked) payload;
            return FrontierPayloadIO.encodePayload(output -> { writeIdLeaseBody(output, blocked.workId(), blocked.leaseId(), blocked.observedWorker()); output.writeShort(blocked.blockedNextCursor());
                    WorkObservationCodecs.writeService(output, blocked.observation()); }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> {
            IdLeaseBody value = readIdLeaseBody(input); return new SettlementServiceWorkTraversalBlocked(value.workId(), value.leaseId(), value.body(), input.readUnsignedShort(), WorkObservationCodecs.readService(input)); }); }
    }

    private static final class Progressed implements PayloadCodec {
        @Override public String type() { return "frontier.settlement_service_work_progressed"; }
        @Override public byte[] encode(FrontierPayload payload) { SettlementServiceWorkProgressed progressed = (SettlementServiceWorkProgressed) payload;
            return FrontierPayloadIO.encodePayload(output -> { writeIdLeaseBody(output, progressed.workId(), progressed.leaseId(), progressed.observedWorker());
                output.writeByte(progressed.nextPhase().wireTag()); output.writeByte(progressed.completedWorkTicks()); WorkObservationCodecs.writeService(output, progressed.observation()); }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> {
            IdLeaseBody value = readIdLeaseBody(input);
            return new SettlementServiceWorkProgressed(value.workId(), value.leaseId(), value.body(),
                    SettlementServiceWorkPhase.fromWireTag(input.readUnsignedByte()), input.readUnsignedByte(), WorkObservationCodecs.readService(input)); }); }
    }

    private static void writeIdLeaseBody(DataOutputStream output, SubjectId work, SceneLeaseId lease, BodyPosition body) throws IOException {
        FrontierValueCodec.writeSubject(output, work); FrontierValueCodec.writeString(output, lease.value()); ActorLocationCodec.writeBody(output, body);
    }
    private static IdLeaseBody readIdLeaseBody(DataInputStream input) throws IOException {
        return new IdLeaseBody(FrontierValueCodec.readSubject(input).value(), new SceneLeaseId(FrontierValueCodec.readString(input)), ActorLocationCodec.readBody(input));
    }
    private static final int PARTICIPANT_LEASE_MARKER = 0xffe0;
    private static void writeLease(DataOutputStream output, SceneLease lease) throws IOException {
        output.writeShort(PARTICIPANT_LEASE_MARKER);
        if (!(lease.cause() instanceof SettlementServiceWorkSceneCause cause)) throw new IllegalArgumentException("service-work payload requires its typed cause");
        FrontierValueCodec.writeString(output, lease.id().value()); FrontierValueCodec.writeString(output, lease.worldId().value());
        FrontierValueCodec.writeSubject(output, cause.workId());
        FrontierValueCodec.writePosition(output, lease.handoffPosition());
        output.writeLong(lease.handoffInstant().ticks()); output.writeLong(lease.revision());
        output.writeByte(lease.status().wireTag());
        output.writeByte(lease.members().size());
        for (SceneMember member : lease.members()) {
            FrontierValueCodec.writeSubject(output, member.actorId()); FrontierValueCodec.writeString(output, member.entityId().toString());
        }
        output.writeByte(lease.ambientHandoffActorIds().size());
        for (SubjectId actor : lease.ambientHandoffActorIds().stream().sorted().toList()) FrontierValueCodec.writeSubject(output, actor);
    }
    private static SceneLease readLease(DataInputStream input) throws IOException {
        if (input.readUnsignedShort() != PARTICIPANT_LEASE_MARKER)
            throw new IllegalArgumentException("service-work payload requires current participant-only envelope");
        SceneLeaseId id = new SceneLeaseId(FrontierValueCodec.readString(input)); WorldId world = new WorldId(FrontierValueCodec.readString(input));
        SettlementServiceWorkSceneCause cause = new SettlementServiceWorkSceneCause(FrontierValueCodec.readSubject(input).value());
        BlockPosition handoff = FrontierValueCodec.readPosition(input); long instant = input.readLong(), revision = input.readLong();
        SceneLeaseStatus status = FrontierWireTags.require(SceneLeaseStatus.class, input.readUnsignedByte());
        List<SceneMember> members = new ArrayList<>();
        for (int index = 0, count = input.readUnsignedByte(); index < count; index++) {
            SubjectId actor = FrontierValueCodec.readSubject(input).value(); members.add(new SceneMember(actor, UUID.fromString(FrontierValueCodec.readString(input))));
        }
        Set<SubjectId> ambient = new LinkedHashSet<>();
        for (int index = 0, count = input.readUnsignedByte(); index < count; index++) ambient.add(FrontierValueCodec.readSubject(input).value());
        return SceneLease.forCause(id, world, cause, handoff, new SimInstant(instant), revision, status, members, ambient, Optional.empty());
    }
    private static void writeMembers(DataOutputStream output, List<SceneMemberPosition> members) throws IOException {
        output.writeByte(members.size());
        for (SceneMemberPosition member : members) { FrontierValueCodec.writeSubject(output, member.actorId()); ActorLocationCodec.writeBody(output, member.body()); output.writeLong(member.health().raw()); }
    }
    private static List<SceneMemberPosition> readMembers(DataInputStream input) throws IOException {
        List<SceneMemberPosition> members = new ArrayList<>();
        for (int index = 0, count = input.readUnsignedByte(); index < count; index++) {
            SubjectId actor = FrontierValueCodec.readSubject(input).value();
            BodyPosition body = ActorLocationCodec.readBody(input);
            members.add(new SceneMemberPosition(actor, body, new io.farfrontier.palemirror.frontier.v3.api.FixedScalar(input.readLong())));
        }
        return members;
    }
    private record IdLeaseBody(SubjectId workId, SceneLeaseId leaseId, BodyPosition body) { }
}
