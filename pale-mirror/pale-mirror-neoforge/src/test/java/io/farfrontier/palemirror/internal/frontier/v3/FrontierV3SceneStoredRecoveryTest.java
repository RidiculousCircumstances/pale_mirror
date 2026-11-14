package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ActorKind;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.BodyPosition;
import io.farfrontier.palemirror.frontier.v3.model.SceneMemberPosition;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontierV3SceneStoredRecoveryTest {
    private static final ChunkPos COLUMN = new ChunkPos(0, 0);
    private static final SceneLeaseId LEASE = new SceneLeaseId("lease:stored-patrol");

    @Test void crashWithoutUnloadCallbacksRequiresOneUniqueSavedColumnForEveryMissingIdentity() {
        var first = receipt("resident:crash-one", "b771d9a2-9579-420a-8201-6b97b7df4d21", 19);
        var second = receipt("resident:crash-two", "b771d9a2-9579-420a-8201-6b97b7df4d22", 17);
        var ids = Set.of(first.carrier().identity().entityId(), second.carrier().identity().entityId());
        var census = new FrontierV3StoredEntityCensus.Result(Map.of(
                first.carrier().identity().entityId(), Set.of(COLUMN),
                second.carrier().identity().entityId(), Set.of(COLUMN)), 0L);
        var snapshot = new FrontierV3StoredEntityInspection.StampedSnapshot(
                new FrontierV3StoredEntityInspection.Snapshot(ids,
                        Map.of(first.carrier().identity().entityId(), saved(first),
                                second.carrier().identity().entityId(), saved(second))), 0L);
        var exact = new FrontierV3StoredBodyEvidence.Proof(census,
                Map.of(COLUMN, ids), Map.of(COLUMN, snapshot), ids);
        assertTrue(exact.complete());
        assertTrue(exact.body(first.carrier().identity().entityId()).matches(first));
        assertTrue(exact.body(second.carrier().identity().entityId()).matches(second));
        assertFalse(new FrontierV3StoredBodyEvidence.Proof(census,
                Map.of(COLUMN, Set.of(first.carrier().identity().entityId())),
                Map.of(COLUMN, snapshot), ids).complete(), "one absent worker forbids whole-scene publication");
        assertFalse(new FrontierV3StoredBodyEvidence.Proof(new FrontierV3StoredEntityCensus.Result(Map.of(
                first.carrier().identity().entityId(), Set.of(COLUMN, new ChunkPos(1, 0)),
                second.carrier().identity().entityId(), Set.of(COLUMN)), 0L),
                Map.of(COLUMN, ids), Map.of(COLUMN, snapshot), ids).complete(),
                "a duplicate UUID in another entity column forbids publication");
    }

    private static FrontierV3SceneDeparture receipt(String actorValue, String uuid, long physicalHealth) {
        var actor = new SubjectId(actorValue);
        var id = UUID.fromString(uuid);
        var declaration = new FrontierV3ActorCarrierComposition.Declaration(actor,
                ActorKind.RESIDENT,
                FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, id,
                FrontierV3ActorCarrierComposition.Representation.INACTIVE_CARRIER, 0L, 2);
        return new FrontierV3SceneDeparture(new FrontierV3AmbientCarrierLedger.Carrier(declaration, 7, 3), 1L,
                LEASE, 7, new SceneMemberPosition(actor, new BodyPosition(12, 65, 10), FixedScalar.whole(physicalHealth)),
                FixedScalar.whole(20));
    }

    private static FrontierV3StoredBodyImage saved(FrontierV3SceneDeparture receipt) {
        var identity = receipt.carrier().identity();
        return new FrontierV3StoredBodyImage(identity.entityId(), "minecraft:villager",
                identity.actorId().value(), "RESIDENT", "ACTOR_BODY", "LIVE_BODY", 0, identity.epoch(),
                receipt.residenceGeneration(),
                receipt.observed().body(), receipt.observed().health());
    }
}
