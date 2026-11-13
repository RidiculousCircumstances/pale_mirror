package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ActorBodyOwnerCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** R43: unload captured sequence62, its one outstanding indexed inspection committed sequence63.
 * Returning/disk evidence must remain usable without admitting arbitrary same-epoch movement.
 */
class FrontierV3OwnedDepartureProgressTest {
    @Test void recoveredInspectionBetweenCaptureAndUnloadKeepsExactDepartureUsable() {
        var world = new WorldId("test:departure-progress"); var actor = new SubjectId("resident:late-inspection");
        var id = new ActorBodyId(actor, 1); var health = FixedScalar.whole(20);
        var origin = new BodyPosition(-1560, 64, -1379);
        var inspected = new BodyPosition(-1559, 64, -1402); var unloaded = new BodyPosition(-1559, 64, -1403);
        var execution = new ActorExecutionId(actor, ActorActivityKind.GUARD, new SubjectId("guard:late-inspection"), 1);
        var body = new ActorBodyState(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor),
                ActorLocation.standingOn(origin.supportingSurface(), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                FencedRecoveryState.empty()).prepare(id).running(id);
        var initial = new ActorBodyOwnerState(body, Optional.empty());
        var identity = new FrontierV3ActorCarrierComposition.Declaration(actor, ActorKind.RESIDENT,
                FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, ActorBodyId.entityId(world, actor),
                FrontierV3ActorCarrierComposition.Representation.INACTIVE_CARRIER, 0, 1);
        var sword = new FrontierV3ActorBodyDeparture.HandStack("minecraft:iron_sword", 1, Optional.of(new SubjectId("item:late-inspection")));
        var receipt = FrontierV3ActorBodyDeparture.load(new FrontierV3ActorBodyDeparture(identity, 1,
                new SceneMemberPosition(actor, unloaded, health), origin, health, Optional.of(execution), Optional.empty(), Optional.of(sword)).save());
        var bounds = new WorldBounds(-2000, -2000, 1000, 1000);
        var inspection = new ActorBodyInspected(id, ActorBodyInspected.Source.INDEXED_LIVING, origin, health,
                inspected, health, Optional.of(execution), Optional.empty(), Optional.empty());
        var event = new ActorBodyOwnerEvent(body.owner(), new UUID(0, 1), 0, new ActorBodyOwnerEvent.Observed(inspection));
        var recovered = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(initial.apply(event, bounds)));
        var saved = new FrontierV3SceneDeparturePersistence.SavedBody(identity.entityId(), "minecraft:villager", actor.value(),
                "RESIDENT", "ACTOR_BODY", "LIVE_BODY", 0, 1, 1, unloaded, health, Optional.empty(), Optional.of(sword));
        assertTrue(receipt.current(initial));
        assertFalse(receipt.current(recovered.body()), "the captured baseline and final native body both differ from the committed inspection");
        assertEquals(receipt, FrontierV3StoredBodyDeparture.forConfirmation(
                new FrontierV3StoredBodyDeparture.Access(recovered, Optional.of(execution)), id, saved, Optional.of(receipt)).orElseThrow());

        assertFalse(receipt.current(new ActorBodyOwnerState(recovered.body(), Optional.empty())), "position drift needs its actual durable receipt");
        for (var source : ActorBodyInspected.Source.values()) {
            var changed = new ActorBodyInspected(id, source, origin, health, inspected, health,
                    Optional.of(new ActorExecutionId(actor, execution.activityKind(), execution.activityOwnerId(), 2)), Optional.empty(), Optional.empty());
            var foreign = initial.apply(new ActorBodyOwnerEvent(body.owner(), new UUID(0, 2), 0, new ActorBodyOwnerEvent.Observed(changed)), bounds);
            assertFalse(receipt.current(foreign), "another execution cannot bridge the captured departure");
        }
        var savedOnly = new ActorBodyInspected(id, ActorBodyInspected.Source.SAVED_DEPARTURE, origin, health,
                inspected, health, Optional.of(execution), Optional.empty(), Optional.empty());
        assertFalse(receipt.current(initial.apply(new ActorBodyOwnerEvent(body.owner(), new UUID(0, 3), 0,
                new ActorBodyOwnerEvent.Observed(savedOnly)), bounds)), "disk evidence cannot impersonate the outstanding live inspection");
        var unrelated = new ActorBodyInspected(id, ActorBodyInspected.Source.INDEXED_LIVING, inspected, health,
                new BodyPosition(-1559, 64, -1401), health, Optional.of(execution), Optional.empty(), Optional.empty());
        assertFalse(receipt.current(recovered.apply(new ActorBodyOwnerEvent(body.owner(), new UUID(0, 4), recovered.sequence(),
                new ActorBodyOwnerEvent.Observed(unrelated)), bounds)), "same-epoch history is not an unlimited movement permission");
        var wrongEpoch = new FrontierV3ActorBodyDeparture(identity.liveBody(identity.owner(), 0, 2).inactiveCarrier(), 1,
                receipt.observed(), origin, health, Optional.of(execution), Optional.empty(), Optional.of(sword));
        assertFalse(wrongEpoch.current(recovered));
        var changedHand = new FrontierV3SceneDeparturePersistence.SavedBody(identity.entityId(), "minecraft:villager", actor.value(),
                "RESIDENT", "ACTOR_BODY", "LIVE_BODY", 0, 1, 1, unloaded, health, Optional.empty(), Optional.empty());
        assertTrue(FrontierV3StoredBodyDeparture.forConfirmation(new FrontierV3StoredBodyDeparture.Access(recovered, Optional.of(execution)),
                id, changedHand, Optional.of(receipt)).isEmpty(), "the inspection bridge never weakens actual saved-hand evidence");
    }
}
