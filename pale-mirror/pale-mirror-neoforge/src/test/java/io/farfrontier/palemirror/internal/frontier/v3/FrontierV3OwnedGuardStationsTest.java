package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3OwnedGuardStationsTest {
    private final MeleeRules rules = MeleeRules.initial();
    private final SurfaceAnchor origin = SurfaceAnchor.at(0, 64, 0);
    private final SurfaceAnchor a = SurfaceAnchor.at(2, 65, 0), b = SurfaceAnchor.at(3, 64, 1);
    private final ActorExecutionId execution = new ActorExecutionId(new SubjectId("test:guard"), ActorActivityKind.GUARD, new SubjectId("test:duty"), 1);
    private final CombatTarget target = new CombatTarget(CombatTarget.Kind.PLAYER, new UUID(1, 2), "test:world");

    @Test void waitsDoNotPoisonDestinationsAndOccludedArrivalCanChooseAnotherThenRetryAfterExpiry() {
        var feedback = new FrontierV3OwnedGuardStations(); var actuation = actuation(execution, 1); var order = order(execution, target, a);
        for (var reason : FrontierV3GoalNavigation.BlockReason.values()) {
            if (reason == FrontierV3GoalNavigation.BlockReason.KNOWN_NO_PATH) continue;
            assertTrue(feedback.observe(actuation, order, origin, true, Optional.of(reason), 100, rules).isEmpty(),
                    "a transient navigation failure cannot permanently reject an unreached station: " + reason);
        }
        assertTrue(feedback.observe(actuation, order, a, false, Optional.empty(), 100, rules).isEmpty(), "visible arrival may hold");
        assertEquals(Set.of(a), feedback.observe(actuation, order, a, true, Optional.empty(), 101, rules), "occluded arrival must permit replanning");
        var next = order(execution, target, b);
        assertEquals(Set.of(a), feedback.observe(actuation, next, origin, true, Optional.empty(), 102, rules), "do not reject a station while still approaching it");
        assertEquals(Set.of(a, b), feedback.observe(actuation, next, b, true, Optional.empty(), 103, rules));
        long expiry = 103 + rules.obstructionTicks();
        assertEquals(Set.of(a, b), feedback.observe(actuation, next, b, true, Optional.empty(), expiry, rules));
        assertTrue(feedback.observe(actuation, next, origin, false, Optional.empty(), expiry + 1, rules).isEmpty(),
                "repeated observations of an unchanged enemy cannot keep every alternative excluded forever");
    }

    @Test void confirmedNoPathFeedbackCannotLeakAcrossBodiesExecutionsOrTargets() {
        var feedback = new FrontierV3OwnedGuardStations(); var actuation = actuation(execution, 1); var order = order(execution, target, a);
        assertEquals(Set.of(a), feedback.observe(actuation, order, origin, false, Optional.of(FrontierV3GoalNavigation.BlockReason.KNOWN_NO_PATH), 100, rules));
        assertTrue(feedback.observe(actuation(execution, 2), order, origin, false, Optional.empty(), 101, rules).isEmpty());
        feedback.observe(actuation, order, origin, false, Optional.of(FrontierV3GoalNavigation.BlockReason.KNOWN_NO_PATH), 102, rules);
        var otherExecution = new ActorExecutionId(execution.actorId(), execution.activityKind(), execution.activityOwnerId(), 2);
        assertTrue(feedback.observe(actuation(otherExecution, 1), order(otherExecution, target, a), origin, false, Optional.empty(), 103, rules).isEmpty());
        feedback.observe(actuation, order, origin, false, Optional.of(FrontierV3GoalNavigation.BlockReason.KNOWN_NO_PATH), 104, rules);
        var otherTarget = new CombatTarget(target.kind(), new UUID(3, 4), target.dimension());
        assertTrue(feedback.observe(actuation, order(execution, otherTarget, a), origin, false, Optional.empty(), 105, rules).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> feedback.observe(actuation, order(otherExecution, target, a), origin, false, Optional.empty(), 106, rules));
    }

    private ActorActuationId actuation(ActorExecutionId execution, long epoch) { return new ActorActuationId(new ActorBodyId(execution.actorId(), epoch), execution); }
    private CombatOrder order(ActorExecutionId execution, CombatTarget target, SurfaceAnchor station) {
        return new CombatOrder(execution, 1, new SubjectId("test:sword"), new CombatPartyId(new SubjectId("test:home")),
                new CombatEnvelope(target, CombatEnvelope.Kind.AREA_DEFENCE, origin, 24), SurfaceAnchor.at(4, 64, 0), 100, 1000,
                origin, UnitNavigationProfile.VILLAGER, Optional.of(station), new CombatStyle(new CombatStyleId("test:style"), "Test", 2200000, 1, 1, 1, 0, 1, 0, 0, 0),
                new CombatProfile(new CombatAttributes(50, 50, 50, 50, 50), Map.of(CombatSkillId.SWORD, 100, CombatSkillId.EVASION, 0, CombatSkillId.WEAPON_DEFENCE, 0)),
                new CombatUse.Melee(CombatMethod.MELEE, CombatSkillId.SWORD, EnumSet.allOf(MeleeAttack.class), MeleeAttack.BASIC_CUT));
    }
}
