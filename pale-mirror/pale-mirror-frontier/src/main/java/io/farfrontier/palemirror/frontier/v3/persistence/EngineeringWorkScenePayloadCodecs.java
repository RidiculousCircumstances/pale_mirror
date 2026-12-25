package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodecs;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.BodyPosition;
import io.farfrontier.palemirror.frontier.v3.model.EngineeringWorkSceneCause;
import io.farfrontier.palemirror.frontier.v3.model.EngineeringWorkSceneLeaseHandoff;
import io.farfrontier.palemirror.frontier.v3.model.EngineeringWorkSceneLeasePrepared;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWireTags;
import io.farfrontier.palemirror.frontier.v3.model.SceneLease;
import io.farfrontier.palemirror.frontier.v3.model.SceneLeaseStatus;
import io.farfrontier.palemirror.frontier.v3.model.SceneMember;
import io.farfrontier.palemirror.frontier.v3.model.SceneMemberPosition;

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

/** Stable WAL boundary owned by the typed engineering work-site scene. */
final class EngineeringWorkScenePayloadCodecs {
    private static final int PARTICIPANT_LEASE_MARKER = 0xffe0;
    private EngineeringWorkScenePayloadCodecs() { }

    static PayloadCodecs codecs() {
        return new PayloadCodecs(List.of(new PreparedCodec(), new HandoffCodec()));
    }

    private static final class PreparedCodec implements PayloadCodec {
        @Override public String type() { return "frontier.engineering_work_scene_lease_prepared"; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> writeLease(output, ((EngineeringWorkSceneLeasePrepared) payload).lease())); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes,
                input -> new EngineeringWorkSceneLeasePrepared(readLease(input))); }
    }

    private static final class HandoffCodec implements PayloadCodec {
        @Override public String type() { return "frontier.engineering_work_scene_lease_handoff"; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
            EngineeringWorkSceneLeaseHandoff handoff = (EngineeringWorkSceneLeaseHandoff) payload;
            writeLease(output, handoff.lease()); writeMembers(output, handoff.ambientMembers());
        }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes,
                input -> new EngineeringWorkSceneLeaseHandoff(readLease(input), readMembers(input))); }
    }

    private static void writeLease(DataOutputStream output, SceneLease lease) throws IOException {
        if (!(lease.cause() instanceof EngineeringWorkSceneCause cause)) throw new IllegalArgumentException("engineering scene WAL payload requires its typed cause");
        output.writeShort(PARTICIPANT_LEASE_MARKER);
        FrontierValueCodec.writeString(output, lease.id().value()); FrontierValueCodec.writeString(output, lease.worldId().value());
        FrontierValueCodec.writeSubject(output, cause.projectId()); output.writeInt(cause.workCellIndex());
        writePosition(output, lease.handoffPosition()); output.writeLong(lease.handoffInstant().ticks()); output.writeLong(lease.revision()); output.writeByte(lease.status().wireTag()); output.writeByte(lease.members().size());
        for (SceneMember member : lease.members()) {
            FrontierValueCodec.writeSubject(output, member.actorId());
            FrontierValueCodec.writeString(output, member.entityId().toString());
        }
        output.writeByte(lease.ambientHandoffActorIds().size());
        for (SubjectId actor : lease.ambientHandoffActorIds().stream().sorted().toList()) FrontierValueCodec.writeSubject(output, actor);
    }

    private static SceneLease readLease(DataInputStream input) throws IOException {
        if (input.readUnsignedShort() != PARTICIPANT_LEASE_MARKER) {
            throw new IllegalArgumentException("engineering scene payload requires the current participant-only envelope");
        }
        SceneLeaseId id = new SceneLeaseId(FrontierValueCodec.readString(input)); WorldId world = new WorldId(FrontierValueCodec.readString(input));
        EngineeringWorkSceneCause cause = new EngineeringWorkSceneCause(FrontierValueCodec.readSubject(input).value(), input.readInt());
        BlockPosition handoff = readPosition(input); long instant = input.readLong(); long revision = input.readLong(); int status = input.readUnsignedByte();
        if (status >= SceneLeaseStatus.values().length) throw new IllegalArgumentException("unknown scene lease status");
        List<SceneMember> members = new ArrayList<>();
        for (int index = 0, count = input.readUnsignedByte(); index < count; index++) {
            SubjectId actor = FrontierValueCodec.readSubject(input).value(); members.add(new SceneMember(actor, UUID.fromString(FrontierValueCodec.readString(input))));
        }
        Set<SubjectId> ambient = new LinkedHashSet<>();
        for (int index = 0, count = input.readUnsignedByte(); index < count; index++) ambient.add(FrontierValueCodec.readSubject(input).value());
        return SceneLease.forCause(id, world, cause, handoff, new SimInstant(instant), revision, FrontierWireTags.require(SceneLeaseStatus.class, status),
                members, ambient, Optional.empty());
    }

    private static void writeMembers(DataOutputStream output, List<SceneMemberPosition> members) throws IOException {
        output.writeByte(members.size());
        for (SceneMemberPosition member : members) {
            FrontierValueCodec.writeSubject(output, member.actorId()); writeBody(output, member.body()); output.writeLong(member.health().raw());
        }
    }

    private static List<SceneMemberPosition> readMembers(DataInputStream input) throws IOException {
        List<SceneMemberPosition> members = new ArrayList<>();
        for (int index = 0, count = input.readUnsignedByte(); index < count; index++) {
            members.add(new SceneMemberPosition(FrontierValueCodec.readSubject(input).value(), readBody(input),
                    new io.farfrontier.palemirror.frontier.v3.api.FixedScalar(input.readLong())));
        }
        return members;
    }

    private static void writePosition(DataOutputStream output, BlockPosition position) throws IOException { output.writeInt(position.x()); output.writeInt(position.y()); output.writeInt(position.z()); }
    private static BlockPosition readPosition(DataInputStream input) throws IOException { return new BlockPosition(input.readInt(), input.readInt(), input.readInt()); }
    private static void writeBody(DataOutputStream output, BodyPosition body) throws IOException { output.writeInt(body.x()); output.writeInt(body.y()); output.writeInt(body.z()); }
    private static BodyPosition readBody(DataInputStream input) throws IOException { return new BodyPosition(input.readInt(), input.readInt(), input.readInt()); }
}
