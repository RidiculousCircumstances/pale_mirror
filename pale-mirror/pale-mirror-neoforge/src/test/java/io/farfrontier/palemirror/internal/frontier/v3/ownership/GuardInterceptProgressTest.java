package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.frontier.v3.persistence.GuardRecruitmentCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Independent sightings must not starve a valid intercept; target/grant changes still revoke it. */
class GuardInterceptProgressTest {
    @Test void renewalAndOtherSightingsPreserveProgressButMovementExpiryAndRevocationDoNot() {
        var world = new WorldId("test:intercept"); var home = new SubjectId("test:home");
        var actor = new SubjectId("test:person"); var guard = new SubjectId("test:guard"); var item = new SubjectId("test:item");
        var owner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, home);
        var resource = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, item);
        var execution = new ActorExecutionId(actor, ActorActivityKind.GUARD, guard, 1);
        var source = new ShipmentEndpoint.Storage(home, new SubjectId("test:store"), SurfaceAnchor.at(0, 70, 0), Optional.empty(), SurfaceAnchor.at(0, 70, 0));
        var post = new GuardMission(ProtectedTarget.Kind.SETTLEMENT, home, SurfaceAnchor.at(0, 70, 0), 0, 0, GuardMission.Stage.PATROL);
        var duty = new GuardDuty(guard, home, execution, item, source, GuardDuty.Phase.ON_DUTY, 1, CombatMethod.MELEE, Optional.of(post));
        var appointment = new GuardRecruitmentState.Appointment(duty, resource, new OwnerOperationId(owner, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), (duty).source());
        var target = new CombatTarget(CombatTarget.Kind.HOSTILE_MOB, new UUID(1, 2), "test:world");
        var contact = new SecurityState.Contact(home, target, new BlockPosition(4, 70, 0), 100, 1);
        var state = new GuardRecruitmentState(owner, new GuardRecruitmentState.Policy(1, 0), 1, 1, 3,
                Map.of(guard, appointment), Optional.empty(), Optional.empty(), SecurityState.empty().observed(contact), Optional.empty());
        var envelope = new CombatEnvelope(target, CombatEnvelope.Kind.AREA_DEFENCE, post.station(), 24);
        var response = new SecurityState.Response(guard, new SecurityState.ContactKey(home, target), 100, envelope);
        var selected = new GuardRecruitmentEvent.MissionChanged(guard, duty.revision(), post.responding(SurfaceAnchor.at(3, 70, 0), target), Optional.of(response), 100);
        var policy = SecurityRules.initial();
        try (var rules = new GuardRecruitmentRules(1)) {
            var other = new CombatTarget(CombatTarget.Kind.HOSTILE_MOB, new UUID(3, 4), "test:world");
            var knowledge = state.security().observed(new SecurityState.Contact(home, other, new BlockPosition(8, 70, 0), 105, 2))
                    .observed(new SecurityState.Contact(home, target, contact.position(), 110, 3));
            var refreshed = withKnowledge(state, knowledge);
            var permission = new GuardInterceptPermission(refreshed, selected, Optional.of(contact), Optional.empty(), policy, 111);
            assertTrue(rules.admitsIntercept(permission), "unrelated contacts and same-position renewal must not cancel the prepared intercept");

            var moved = withKnowledge(refreshed, knowledge.observed(new SecurityState.Contact(home, target, contact.position().offset(1, 0, 0), 111, 4)));
            assertFalse(rules.admitsIntercept(new GuardInterceptPermission(moved, selected, Optional.of(contact), Optional.empty(), policy, 111)),
                    "a target move requires fresh station selection even while the old goal remains in the envelope");
            assertFalse(rules.admitsIntercept(new GuardInterceptPermission(refreshed, selected, Optional.of(contact), Optional.empty(), policy,
                    111 + policy.contactLifetime())), "a once-current contact cannot grant a future intercept after expiry");

            var admitted = GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(selected.apply(refreshed)));
            assertEquals(post.post(), admitted.appointments().get(guard).duty().mission().orElseThrow().post());
            assertEquals(Optional.of(response), admitted.security().response(guard));
            assertFalse(rules.admitsIntercept(new GuardInterceptPermission(admitted, selected, Optional.of(contact), Optional.empty(), policy, 111)),
                    "the recovered successor cannot accept the old mission twice");

            var next = new GuardRecruitmentEvent.MissionChanged(guard, admitted.appointments().get(guard).duty().revision(),
                    selected.mission(), Optional.of(response), 111);
            var current = knowledge.contact(home, target);
            assertTrue(rules.admitsIntercept(new GuardInterceptPermission(admitted, next, Optional.of(current), Optional.of(response), policy, 111)));
            var revoked = withKnowledge(admitted, new SecurityState(knowledge.hostility(), knowledge.contacts(), Map.of(), knowledge.observationRevision(), knowledge.awareness()));
            assertFalse(rules.admitsIntercept(new GuardInterceptPermission(revoked, next, Optional.of(current), Optional.of(response), policy, 111)),
                    "revoked response grants cannot be resurrected by an otherwise fresh station result");
        }
    }

    private static GuardRecruitmentState withKnowledge(GuardRecruitmentState home, SecurityState knowledge) {
        return new GuardRecruitmentState(home.owner(), home.policy(), home.revision(), home.acceptedOfferSequence(), home.lastOperationSequence(),
                home.appointments(), home.pending(), home.lastSettled(), knowledge, home.lastNative());
    }
}
