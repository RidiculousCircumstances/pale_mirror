package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.frontier.v3.persistence.GuardRecruitmentCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A recovered watch must retain its clock and require arrival; a stale watch cannot restart it. */
class GuardPatrolProgressTest {
    @Test void recoveredWatchClosesOnceAndNextVisitRequiresItsActualDeadline() {
        var world = new WorldId("test:patrol"); var home = new SubjectId("test:home"); var person = new SubjectId("test:person");
        var guard = new SubjectId("test:guard"); var item = new SubjectId("test:item");
        var owner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, home);
        var resource = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, item);
        var execution = new ActorExecutionId(person, ActorActivityKind.GUARD, guard, 1);
        var source = new ShipmentEndpoint.Storage(home, new SubjectId("test:store"), SurfaceAnchor.at(0, 70, 0), Optional.empty(), SurfaceAnchor.at(0, 70, 0));
        var duty = new GuardDuty(guard, home, execution, item, source, GuardDuty.Phase.ON_DUTY, 1, CombatMethod.MELEE);
        var appointment = new GuardRecruitmentState.Appointment(duty, resource, new OwnerOperationId(owner, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), (duty).source());
        var state = new GuardRecruitmentState(owner, new GuardRecruitmentState.Policy(1, 0), 1, 1, 3, Map.of(guard, appointment), Optional.empty(), Optional.empty());
        var target = new ProtectedTarget(ProtectedTarget.Kind.SETTLEMENT, new SubjectId("test:hall"), home, SurfaceAnchor.at(20, 70, 0), 3);
        var post = new GuardMission(target.kind(), target.id(), SurfaceAnchor.at(23, 70, 0), 0, 0, GuardMission.Stage.PATROL);
        var location = ActorLocation.standingOn(source.station(), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER);
        var body = new ActorActuationFacts(world, person, location, Optional.empty(), Optional.of(execution), true);
        try (var rules = new GuardRecruitmentRules(1)) {
            var selected = new GuardRecruitmentEvent.MissionChanged(guard, 1, post, Optional.empty(), 10);
            assertTrue(rules.admitsPatrol(new GuardPatrolPermission(state, selected, body, false, false, Optional.of(target), 160)));
            state = selected.apply(state); duty = state.appointments().get(guard).duty();
            var watch = new GuardRecruitmentEvent.MissionChanged(guard, duty.revision(), post.watching(180), Optional.empty(), 20);
            assertFalse(rules.admitsPatrol(new GuardPatrolPermission(state, watch, body, true, false, Optional.empty(), 160)), "a claimed arrival cannot replace the actual body position");
            var arrived = new ActorActuationFacts(world, person, location.withBody(post.station().standingBody()), Optional.empty(), Optional.of(execution), true);
            assertTrue(rules.admitsPatrol(new GuardPatrolPermission(state, watch, arrived, true, false, Optional.empty(), 160)));
            state = GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(watch.apply(state)));
            assertEquals(180, state.appointments().get(guard).duty().mission().orElseThrow().watchUntil());
            assertFalse(rules.admitsPatrol(new GuardPatrolPermission(state, watch, arrived, true, false, Optional.empty(), 160)), "duplicate watch cannot reset its recovered clock");
            var next = new GuardMission(target.kind(), target.id(), SurfaceAnchor.at(17, 70, 0), 1, 0, GuardMission.Stage.PATROL);
            var premature = new GuardRecruitmentEvent.MissionChanged(guard, state.appointments().get(guard).duty().revision(), next, Optional.empty(), 179);
            assertFalse(rules.admitsPatrol(new GuardPatrolPermission(state, premature, arrived, true, false, Optional.of(target), 160)));
            var ready = new GuardRecruitmentEvent.MissionChanged(guard, premature.expectedRevision(), next, Optional.empty(), 180);
            assertTrue(rules.admitsPatrol(new GuardPatrolPermission(state, ready, arrived, true, false, Optional.of(target), 160)));
            state = ready.apply(state);
            assertEquals(1, state.appointments().get(guard).duty().mission().orElseThrow().visitOrdinal());
            assertFalse(rules.admitsPatrol(new GuardPatrolPermission(state, ready, arrived, true, false, Optional.of(target), 160)), "late previous-visit delivery cannot replace the successor");
        }
    }
}
