package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Fresh-world WAL codec for the retained exact-recipient provision scene. */
final class ProvisionServingScenePayloadCodecs {
    private static final int MARKER = 0xfffc;
    private ProvisionServingScenePayloadCodecs() { }
    static PayloadCodecs codecs() { return new PayloadCodecs(List.of(new PreparedCodec(), new HandoffCodec())); }

    private static final class PreparedCodec implements PayloadCodec {
        @Override public String type() { return "frontier.provision_serving_scene_lease_prepared"; }
        @Override public byte[] encode(FrontierPayload payload) {
            return FrontierWorldPayloadCodecs.encodeProduction(output -> writeLease(output, ((ProvisionServingSceneLeasePrepared) payload).lease()));
        }
        @Override public FrontierPayload decode(byte[] bytes) {
            return FrontierWorldPayloadCodecs.decodeProduction(bytes, input -> new ProvisionServingSceneLeasePrepared(readLease(input)));
        }
    }

    private static final class HandoffCodec implements PayloadCodec {
        @Override public String type() { return "frontier.provision_serving_scene_lease_handoff"; }
        @Override public byte[] encode(FrontierPayload payload) {
            ProvisionServingSceneLeaseHandoff handoff = (ProvisionServingSceneLeaseHandoff) payload;
            return FrontierWorldPayloadCodecs.encodeProduction(output -> {
                writeLease(output, handoff.lease()); writeMembers(output, handoff.ambientMembers());
            });
        }
        @Override public FrontierPayload decode(byte[] bytes) {
            return FrontierWorldPayloadCodecs.decodeProduction(bytes,
                    input -> new ProvisionServingSceneLeaseHandoff(readLease(input), readMembers(input)));
        }
    }

    private static void writeLease(DataOutputStream output, SceneLease lease) throws IOException {
        if (!(lease.cause() instanceof ProvisionServingSceneCause cause)) throw new IllegalArgumentException("provision serving payload requires its typed cause");
        output.writeShort(MARKER); FrontierWorldPayloadCodecs.writeString(output, lease.id().value());
        FrontierWorldPayloadCodecs.writeString(output, lease.worldId().value()); FrontierWorldPayloadCodecs.writeSubject(output, cause.settlementId());
        FrontierWorldPayloadCodecs.writeSubject(output, cause.allocationId()); writePosition(output, lease.handoffPosition());
        output.writeLong(lease.handoffInstant().ticks()); output.writeLong(lease.revision()); output.writeByte(lease.status().wireTag());
        output.writeByte(lease.members().size());
        for (SceneMember member : lease.members()) {
            FrontierWorldPayloadCodecs.writeSubject(output, member.actorId()); FrontierWorldPayloadCodecs.writeString(output, member.entityId().toString());
            BodyPosition body = lease.memberPosition(member.actorId()); output.writeInt(body.x()); output.writeInt(body.y()); output.writeInt(body.z());
        }
        output.writeByte(lease.ambientHandoffActorIds().size());
        for (SubjectId actor : lease.ambientHandoffActorIds().stream().sorted().toList()) FrontierWorldPayloadCodecs.writeSubject(output, actor);
    }

    private static SceneLease readLease(DataInputStream input) throws IOException {
        if (input.readUnsignedShort() != MARKER) throw new IllegalArgumentException("provision serving payload requires the current typed-body envelope");
        SceneLeaseId id = new SceneLeaseId(FrontierWorldPayloadCodecs.readString(input)); WorldId world = new WorldId(FrontierWorldPayloadCodecs.readString(input));
        ProvisionServingSceneCause cause = new ProvisionServingSceneCause(FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readSubject(input).value());
        BlockPosition handoff = readPosition(input); long instant = input.readLong(); long revision = input.readLong(); int status = input.readUnsignedByte();
        java.util.ArrayList<SceneMember> members = new java.util.ArrayList<>(); Map<SubjectId, BodyPosition> positions = new java.util.LinkedHashMap<>();
        for (int index = 0, count = input.readUnsignedByte(); index < count; index++) {
            SubjectId actor = FrontierWorldPayloadCodecs.readSubject(input).value(); members.add(new SceneMember(actor, UUID.fromString(FrontierWorldPayloadCodecs.readString(input))));
            positions.put(actor, new BodyPosition(input.readInt(), input.readInt(), input.readInt()));
        }
        Set<SubjectId> ambient = new java.util.LinkedHashSet<>();
        for (int index = 0, count = input.readUnsignedByte(); index < count; index++) ambient.add(FrontierWorldPayloadCodecs.readSubject(input).value());
        return SceneLease.forCause(id, world, cause, handoff, new SimInstant(instant), revision, FrontierWireTags.require(SceneLeaseStatus.class, status), members, positions, ambient, Optional.empty());
    }
    private static void writeMembers(DataOutputStream output, List<SceneMemberPosition> members) throws IOException {
        output.writeByte(members.size());
        for (SceneMemberPosition member : members) {
            FrontierWorldPayloadCodecs.writeSubject(output, member.actorId()); output.writeInt(member.body().x()); output.writeInt(member.body().y()); output.writeInt(member.body().z());
            output.writeLong(member.health().raw());
        }
    }
    private static List<SceneMemberPosition> readMembers(DataInputStream input) throws IOException {
        java.util.ArrayList<SceneMemberPosition> members = new java.util.ArrayList<>();
        for (int index = 0, count = input.readUnsignedByte(); index < count; index++) members.add(new SceneMemberPosition(
                FrontierWorldPayloadCodecs.readSubject(input).value(), new BodyPosition(input.readInt(), input.readInt(), input.readInt()),
                new io.farfrontier.palemirror.frontier.v3.api.FixedScalar(input.readLong())));
        return List.copyOf(members);
    }
    private static void writePosition(DataOutputStream output, BlockPosition position) throws IOException { output.writeInt(position.x()); output.writeInt(position.y()); output.writeInt(position.z()); }
    private static BlockPosition readPosition(DataInputStream input) throws IOException { return new BlockPosition(input.readInt(), input.readInt(), input.readInt()); }
}
