package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;

import java.util.LinkedHashSet;
import java.util.Set;

/** Stable binary codec for loaded-world proof that exact restart-scene recovery is impossible. */
final class SceneRecoveryPayloadCodec implements PayloadCodec {
    @Override public String type() { return "frontier.scene_lease_recovery_unresolved"; }
    @Override public byte[] encode(FrontierPayload payload) {
        return FrontierPayloadIO.encodePayload(output -> {
            SceneLeaseRecoveryUnresolved unresolved = (SceneLeaseRecoveryUnresolved) payload;
            FrontierValueCodec.writeString(output, unresolved.leaseId().value()); output.writeByte(unresolved.missingActorIds().size());
            for (SubjectId actor : unresolved.missingActorIds().stream().sorted().toList()) FrontierValueCodec.writeSubject(output, actor);
            FrontierValueCodec.writeDiagnosticTuple(output, unresolved.diagnostic());
        });
    }
    @Override public FrontierPayload decode(byte[] bytes) {
        return FrontierPayloadIO.decodePayload(bytes, input -> {
            SceneLeaseId lease = new SceneLeaseId(FrontierValueCodec.readString(input)); Set<SubjectId> missing = new LinkedHashSet<>();
            for (int index = 0, count = input.readUnsignedByte(); index < count; index++) missing.add(FrontierValueCodec.readSubject(input).value());
            return new SceneLeaseRecoveryUnresolved(lease, missing, FrontierValueCodec.readDiagnosticTuple(input));
        });
    }
}
