package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ActorKind;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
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

class FrontierV3StoredBodyCensusProofTest {
    private static final ChunkPos COLUMN = new ChunkPos(0, 0);

    @Test void crashWithoutUnloadCallbacksRequiresOneUniqueSavedColumnForEveryMissingIdentity() {
        var first = receipt("resident:crash-one", "b771d9a2-9579-420a-8201-6b97b7df4d21", 19);
        var second = receipt("resident:crash-two", "b771d9a2-9579-420a-8201-6b97b7df4d22", 17);
        var ids = Set.of(first.identity().entityId(), second.identity().entityId());
        var census = new FrontierV3StoredEntityCensus.Result(Map.of(
                first.identity().entityId(), Set.of(COLUMN),
                second.identity().entityId(), Set.of(COLUMN)), 0L);
        var snapshot = new FrontierV3StoredEntityInspection.StampedSnapshot(
                new FrontierV3StoredEntityInspection.Snapshot(ids,
                        Map.of(first.identity().entityId(), saved(first),
                                second.identity().entityId(), saved(second))), 0L);
        var exact = new FrontierV3StoredBodyEvidence.Proof(census,
                Map.of(COLUMN, ids), Map.of(COLUMN, snapshot), ids);
        assertTrue(exact.complete());
        assertTrue(exact.body(first.identity().entityId()).matches(first));
        assertTrue(exact.body(second.identity().entityId()).matches(second));
        assertFalse(new FrontierV3StoredBodyEvidence.Proof(census,
                Map.of(COLUMN, Set.of(first.identity().entityId())),
                Map.of(COLUMN, snapshot), ids).complete(), "one absent declared body forbids publication");
        assertFalse(new FrontierV3StoredBodyEvidence.Proof(new FrontierV3StoredEntityCensus.Result(Map.of(
                first.identity().entityId(), Set.of(COLUMN, new ChunkPos(1, 0)),
                second.identity().entityId(), Set.of(COLUMN)), 0L),
                Map.of(COLUMN, ids), Map.of(COLUMN, snapshot), ids).complete(),
                "a duplicate UUID in another entity column forbids publication");
    }

    private static FrontierV3ActorBodyDeparture receipt(String actorValue, String uuid, long physicalHealth) {
        var actor = new SubjectId(actorValue);
        var id = UUID.fromString(uuid);
        var declaration = new FrontierV3ActorCarrierComposition.Declaration(actor,
                ActorKind.RESIDENT,
                FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, id,
                FrontierV3ActorCarrierComposition.Representation.INACTIVE_CARRIER, 0L, 2);
        return new FrontierV3ActorBodyDeparture(declaration, 1L,
                new SceneMemberPosition(actor, new BodyPosition(12, 65, 10), FixedScalar.whole(physicalHealth)),
                new BodyPosition(12, 65, 10), FixedScalar.whole(20), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), new FrontierV3ActorPocketEvidence.Pockets(8, Map.of()));
    }

    private static FrontierV3StoredBodyImage saved(FrontierV3ActorBodyDeparture receipt) {
        var identity = receipt.identity();
        return new FrontierV3StoredBodyImage(identity.entityId(), "minecraft:villager",
                identity.actorId().value(), "RESIDENT", "ACTOR_BODY", "LIVE_BODY", 0, identity.epoch(),
                receipt.residenceGeneration(),
                receipt.observed().body(), receipt.observed().health(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), receipt.pockets());
    }
}
