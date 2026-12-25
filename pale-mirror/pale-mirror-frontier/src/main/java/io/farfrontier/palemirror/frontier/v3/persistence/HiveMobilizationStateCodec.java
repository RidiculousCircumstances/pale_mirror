package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWireTags;
import io.farfrontier.palemirror.frontier.v3.model.HiveMobilization;
import io.farfrontier.palemirror.frontier.v3.model.HiveAssemblyBlockage;
import io.farfrontier.palemirror.frontier.v3.model.HiveMobilizationStatus;
import io.farfrontier.palemirror.frontier.v3.model.HiveTaskAssembly;
import io.farfrontier.palemirror.frontier.v3.model.HiveReturnAssembly;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Stable bounded snapshot section for task-owned exact hive mobilizations. */
final class HiveMobilizationStateCodec {
    private HiveMobilizationStateCodec() { }

    static void write(DataOutputStream output, Map<SubjectId, HiveMobilization> mobilizations) throws IOException {
        FrontierValueCodec.writeCount(output, mobilizations.size());
        for (HiveMobilization mobilization : mobilizations.values().stream().sorted(java.util.Comparator.comparing(HiveMobilization::id)).toList()) {
            FrontierValueCodec.writeString(output, mobilization.id().value());
            FrontierValueCodec.writeString(output, mobilization.hiveId().value());
            FrontierValueCodec.writeString(output, mobilization.nestId().value());
            FrontierValueCodec.writeString(output, mobilization.taskId().value());
            FrontierValueCodec.writeString(output, mobilization.settlementId().value());
            FrontierValueCodec.writeString(output, mobilization.sighting().scoutId().value());
            FrontierValueCodec.writePosition(output, mobilization.sighting().settlementAnchor());
            output.writeLong(mobilization.sighting().observedAt());
            FrontierValueCodec.writeString(output, mobilization.overseerId().value());
            FrontierValueCodec.writeCount(output, mobilization.memberIds().size());
            for (SubjectId member : mobilization.memberIds()) FrontierValueCodec.writeString(output, member.value());
            FrontierValueCodec.writeCount(output, mobilization.releasedMemberIds().size());
            for (SubjectId member : mobilization.releasedMemberIds()) FrontierValueCodec.writeString(output, member.value());
            output.writeBoolean(mobilization.releasingMemberId().isPresent());
            if (mobilization.releasingMemberId().isPresent()) FrontierValueCodec.writeString(output, mobilization.releasingMemberId().orElseThrow().value());
            output.writeBoolean(mobilization.assembly().isPresent());
            if (mobilization.assembly().isPresent()) writeAssembly(output, mobilization.assembly().orElseThrow());
            output.writeBoolean(mobilization.returnAssembly().isPresent());
            if (mobilization.returnAssembly().isPresent()) writeReturnAssembly(output, mobilization.returnAssembly().orElseThrow());
            output.writeByte(mobilization.status().wireTag());
            output.writeBoolean(mobilization.conflictReason().isPresent());
            if (mobilization.conflictReason().isPresent()) output.writeByte(mobilization.conflictReason().orElseThrow().wireTag());
            writeBlockage(output, mobilization.assemblyBlockage());
            output.writeLong(mobilization.startedAt());
        }
    }

    static Map<SubjectId, HiveMobilization> read(DataInputStream input) throws IOException {
        Map<SubjectId, HiveMobilization> mobilizations = new LinkedHashMap<>();
        for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) {
            SubjectId id = new SubjectId(FrontierValueCodec.readString(input));
            SubjectId hive = new SubjectId(FrontierValueCodec.readString(input));
            SubjectId nest = new SubjectId(FrontierValueCodec.readString(input));
            SubjectId task = new SubjectId(FrontierValueCodec.readString(input));
            SubjectId settlement = new SubjectId(FrontierValueCodec.readString(input));
            io.farfrontier.palemirror.frontier.v3.model.HiveSettlementKnowledge.Sighting sighting = new io.farfrontier.palemirror.frontier.v3.model.HiveSettlementKnowledge.Sighting(
                    settlement, new SubjectId(FrontierValueCodec.readString(input)), FrontierValueCodec.readPosition(input), input.readLong());
            SubjectId overseer = new SubjectId(FrontierValueCodec.readString(input));
            List<SubjectId> members = new ArrayList<>();
            for (int member = 0, memberCount = FrontierValueCodec.readCount(input); member < memberCount; member++) {
                members.add(new SubjectId(FrontierValueCodec.readString(input)));
            }
            List<SubjectId> released = new ArrayList<>();
            for (int member = 0, releasedCount = FrontierValueCodec.readCount(input); member < releasedCount; member++) {
                released.add(new SubjectId(FrontierValueCodec.readString(input)));
            }
            Optional<SubjectId> releasing = input.readBoolean()
                    ? Optional.of(new SubjectId(FrontierValueCodec.readString(input))) : Optional.empty();
            Optional<HiveTaskAssembly> assembly = input.readBoolean() ? Optional.of(readAssembly(input)) : Optional.empty();
            Optional<HiveReturnAssembly> returnAssembly = input.readBoolean() ? Optional.of(readReturnAssembly(input)) : Optional.empty();
            HiveMobilizationStatus status = FrontierWireTags.require(HiveMobilizationStatus.class, input.readUnsignedByte());
            Optional<io.farfrontier.palemirror.frontier.v3.model.HiveMobilizationConflictReason> reason = input.readBoolean()
                    ? Optional.of(FrontierWireTags.require(io.farfrontier.palemirror.frontier.v3.model.HiveMobilizationConflictReason.class, input.readUnsignedByte()))
                    : Optional.empty();
            HiveMobilization mobilization = new HiveMobilization(id, hive, nest, task, settlement, sighting, overseer, members, released, releasing, assembly, returnAssembly, status, reason,
                    readBlockage(input), input.readLong());
            if (mobilizations.put(id, mobilization) != null) throw new IllegalArgumentException("duplicate hive mobilization");
        }
        return Map.copyOf(mobilizations);
    }

    private static void writeBlockage(DataOutputStream output, Optional<HiveAssemblyBlockage> blockage) throws IOException {
        output.writeBoolean(blockage.isPresent());
        if (blockage.isEmpty()) return;
        HiveAssemblyBlockage value = blockage.orElseThrow();
        FrontierValueCodec.writeString(output, value.actorId().value());
        output.writeShort(value.expectedCursor()); output.writeLong(value.routeRevision()); output.writeShort(value.approachCursor());
        output.writeInt(value.target().x()); output.writeInt(value.target().y()); output.writeInt(value.target().z());
    }

    private static Optional<HiveAssemblyBlockage> readBlockage(DataInputStream input) throws IOException {
        if (!input.readBoolean()) return Optional.empty();
        return Optional.of(new HiveAssemblyBlockage(new SubjectId(FrontierValueCodec.readString(input)), input.readUnsignedShort(), input.readLong(), input.readShort(),
                io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor.at(input.readInt(), input.readInt(), input.readInt())));
    }

    private static void writeAssembly(DataOutputStream output, HiveTaskAssembly assembly) throws IOException {
        FrontierValueCodec.writeString(output, assembly.ganglionId().value());
        FrontierValueCodec.writeCount(output, assembly.members().size());
        for (var entry : assembly.members().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            FrontierValueCodec.writeString(output, entry.getKey().value());
            HiveTraversalCodec.writeMember(output, entry.getValue());
        }
    }

    private static HiveTaskAssembly readAssembly(DataInputStream input) throws IOException {
        SubjectId ganglion = new SubjectId(FrontierValueCodec.readString(input));
        Map<SubjectId, HiveTaskAssembly.Member> members = new LinkedHashMap<>();
        for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) {
            SubjectId actor = new SubjectId(FrontierValueCodec.readString(input));
            if (members.put(actor, HiveTraversalCodec.readMember(input)) != null) {
                throw new IllegalArgumentException("duplicate hive assembly member");
            }
        }
        return new HiveTaskAssembly(ganglion, members);
    }

    static void writeReturnAssembly(DataOutputStream output, HiveReturnAssembly assembly) throws IOException {
        FrontierValueCodec.writeString(output, assembly.nestId().value());
        FrontierValueCodec.writeCount(output, assembly.members().size());
        for (var entry : assembly.members().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            FrontierValueCodec.writeString(output, entry.getKey().value());
            HiveTraversalCodec.writeMember(output, entry.getValue());
        }
    }

    static HiveReturnAssembly readReturnAssembly(DataInputStream input) throws IOException {
        SubjectId nest = new SubjectId(FrontierValueCodec.readString(input));
        Map<SubjectId, HiveTaskAssembly.Member> members = new LinkedHashMap<>();
        for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) {
            SubjectId actor = new SubjectId(FrontierValueCodec.readString(input));
            if (members.put(actor, HiveTraversalCodec.readMember(input)) != null) {
                throw new IllegalArgumentException("duplicate hive return member");
            }
        }
        return new HiveReturnAssembly(nest, members);
    }
}
