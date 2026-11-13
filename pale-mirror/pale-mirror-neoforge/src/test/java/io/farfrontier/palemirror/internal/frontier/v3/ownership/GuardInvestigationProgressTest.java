package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.frontier.v3.persistence.GuardRecruitmentCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Recovery and competing observations must not reset a search clock or authorize a stale continuation. */
class GuardInvestigationProgressTest {
    @Test void actualArrivalsAdvanceRecoveredSearchWhileNewSightingsAndRevocationRejectOldWork() {
        var world = new WorldId("test:search"); var home = new SubjectId("test:home"); var person = new SubjectId("test:person");
        var guard = new SubjectId("test:guard"); var item = new SubjectId("test:item");
        var owner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, home);
        var execution = new ActorExecutionId(person, ActorActivityKind.GUARD, guard, 1);
        var source = new ShipmentEndpoint.Storage(home, new SubjectId("test:store"), SurfaceAnchor.at(0, 70, 0), Optional.empty(), SurfaceAnchor.at(0, 70, 0));
        var duty = new GuardDuty(guard, home, execution, item, source, GuardDuty.Phase.ON_DUTY, 1, CombatMethod.MELEE);
        var appointment = new GuardRecruitmentState.Appointment(duty, new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, item), new OwnerOperationId(owner, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), (duty).source());
        var state = new GuardRecruitmentState(owner, new GuardRecruitmentState.Policy(1, 0), 1, 1, 3, Map.of(guard, appointment), Optional.empty(), Optional.empty());
        var target = new CombatTarget(CombatTarget.Kind.PLAYER, new UUID(1, 2), "test:dimension");
        var actuation = new ActorActuationId(new ActorBodyId(person, 1), execution);
        var contact = SurfaceAnchor.at(25, 70, 0); var post = new GuardMission(ProtectedTarget.Kind.SETTLEMENT, home, SurfaceAnchor.at(20, 70, 0), 7, 0, GuardMission.Stage.PATROL);
        state = state.sighted(actuation, target, contact.support(), post.station().support(), 10);
        var response = new SecurityState.Response(guard, new SecurityState.ContactKey(home, target), 10,
                new CombatEnvelope(target, CombatEnvelope.Kind.SELF_DEFENCE, post.station(), 64));
        state = state.mission(guard, duty.revision(), post.responding(contact.offset(-1, 0, 0), target), Optional.of(response), 10);
        duty = state.appointments().get(guard).duty(); var mission = duty.mission().orElseThrow();
        var location = ActorLocation.standingOn(post.station(), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER);
        var body = new ActorActuationFacts(world, person, location, Optional.empty(), Optional.of(execution), true);
        var policy = SecurityRules.initial();
        try (var rules = new GuardRecruitmentRules(1)) {
            var first = new GuardRecruitmentEvent.MissionChanged(guard, duty.revision(), mission.searching(contact.offset(-1, 0, 0), 0, 0, 1), Optional.of(response), 80);
            assertTrue(rules.admitsInvestigation(permission(state, first, body, false, policy)));
            state = first.apply(state); duty = state.appointments().get(guard).duty(); mission = duty.mission().orElseThrow();
            var pause = new GuardRecruitmentEvent.MissionChanged(guard, duty.revision(), mission.searching(mission.station(), 0, 120, 1), Optional.of(response), 80);
            assertFalse(rules.admitsInvestigation(permission(state, pause, body, true, policy)), "arrival flag cannot replace the actual retained position");
            var arrived = new ActorActuationFacts(world, person, location.withBody(mission.station().standingBody()), Optional.empty(), Optional.of(execution), true);
            assertTrue(rules.admitsInvestigation(permission(state, pause, arrived, true, policy)));
            state = GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(pause.apply(state)));
            assertEquals(120, state.appointments().get(guard).duty().mission().orElseThrow().search().orElseThrow().pauseUntil());
            assertFalse(rules.admitsInvestigation(permission(state, pause, arrived, true, policy)), "late duplicate cannot restart a recovered pause");
            duty = state.appointments().get(guard).duty(); mission = duty.mission().orElseThrow();
            var next = mission.searching(contact.offset(1, 0, 0), 1, 0, 1);
            var early = new GuardRecruitmentEvent.MissionChanged(guard, duty.revision(), next, Optional.of(response), 119);
            assertFalse(rules.admitsInvestigation(permission(state, early, arrived, true, policy)));
            var ready = new GuardRecruitmentEvent.MissionChanged(guard, duty.revision(), next, Optional.of(response), 120);
            var oldPermission = permission(state, ready, arrived, true, policy);
            assertTrue(rules.admitsInvestigation(oldPermission));
            var revoked = new ActorActuationFacts(world, person, arrived.location(), Optional.empty(), Optional.of(new ActorExecutionId(person, ActorActivityKind.GUARD, guard, 2)), true);
            assertFalse(rules.admitsInvestigation(permission(state, ready, revoked, true, policy)));
            var refreshed = state.sighted(actuation, target, contact.offset(2, 0, 0).support(), mission.station().support(), 120);
            assertFalse(rules.admitsInvestigation(new GuardInvestigationPermission(refreshed, ready, arrived, true,
                    oldPermission.observationRevision(), oldPermission.sighting(), policy, false)), "new observation revokes the old prepared probe");
            state = ready.apply(state);
            assertEquals(2, state.appointments().get(guard).duty().mission().orElseThrow().search().orElseThrow().visited().size());
            duty = state.appointments().get(guard).duty();
            var returned = new GuardRecruitmentEvent.MissionChanged(guard, duty.revision(), duty.mission().orElseThrow().post().mission(), Optional.empty(), 411);
            assertTrue(rules.admitsInvestigation(permission(state, returned, arrived, false, policy)), "expired sighting ends even an unfinished approach");
            state = returned.apply(state);
            assertEquals(post.post(), state.appointments().get(guard).duty().mission().orElseThrow().post());
            assertTrue(state.security().response(guard).isEmpty());
        }
    }
    private static GuardInvestigationPermission permission(GuardRecruitmentState state, GuardRecruitmentEvent.MissionChanged event,
            ActorActuationFacts body, boolean arrived, SecurityRules rules) {
        var target = state.appointments().get(event.duty()).duty().mission().orElseThrow().response().orElseThrow();
        return new GuardInvestigationPermission(state, event, body, arrived, state.security().observationRevision(),
                Optional.ofNullable(state.security().contact(state.owner().subject(), target)), rules, false);
    }
}
