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

/** A saved absent guard must retain its approach across recovery without using stale custody or awarding arrival. */
class GuardColdResponseProgressTest {
    @Test void savedVacancyAllowsAnAssignedApproachButLiveBodiesAndRevokedDependenciesRejectIt() {
        var world = new WorldId("test:cold-response"); var home = new SubjectId("test:home"); var actor = new SubjectId("test:actor");
        var guard = new SubjectId("test:guard"); var weapon = new SubjectId("test:weapon");
        var owner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, home);
        var physicalOwner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
        var resident = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor);
        var resource = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, weapon);
        var post = new GuardMission(ProtectedTarget.Kind.SETTLEMENT, home, SurfaceAnchor.at(0, 70, 0), 7, 200, GuardMission.Stage.WATCH);
        var source = new ShipmentEndpoint.Storage(home, new SubjectId("test:store"), post.station(), Optional.empty(), post.station());
        var acquire = new ResidentAuthorityChange.Acquire(resident, new OwnerOperationId(owner, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 2), 0,
                Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD, guard, ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var authority = ResidentAuthorityState.vacant(resident, Map.of(owner, Set.of(ActorActivityKind.GUARD))).opened(acquire).completed();
        var stored = new ExactItemStack(weapon, home, "minecraft:iron_sword", 1, new InventoryCustody.ContainerSlot(source.containerId(), 0), new ItemCondition(250, 0));
        var loan = new ExactEquipmentChange.Reserve(resource, new OwnerOperationId(owner, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, stored, acquire, source);
        var item = new ExactEquipmentState(resource, stored.withCustody(new InventoryCustody.Actor(actor)), 1, Map.of(owner, Set.of(ActorActivityKind.GUARD)),
                Map.of(owner, 1L), Optional.of(loan), Optional.of(loan), Optional.empty(), Optional.empty(), MeleeEquipmentUse.State.empty(), EquipmentDeath.State.empty(), RangedEquipmentUse.State.empty(),
                EquipmentGroundPickup.State.empty(), EquipmentPlayerToss.State.empty(),
                EquipmentGroundLoss.State.empty(),EquipmentContainerMove.State.empty(),
                    io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentActorDrop.State.empty(), io.farfrontier.palemirror.frontier.v3.model.ownership.ColdEquipmentUse.State.empty(), java.util.Optional.empty());
        var duty = new GuardDuty(guard, home, acquire.successor(), weapon, source, GuardDuty.Phase.ON_DUTY, 1, CombatMethod.MELEE).withMission(post);
        var appointment = new GuardRecruitmentState.Appointment(duty, resource, loan.operation(), (duty).source());
        var target = new CombatTarget(CombatTarget.Kind.PLAYER, new UUID(1, 2), "test:world");
        var contact = new SecurityState.Contact(home, target, new BlockPosition(120, 70, 0), 100, 1);
        var response = new SecurityState.Response(guard, new SecurityState.ContactKey(home, target), 100,
                new CombatEnvelope(target, CombatEnvelope.Kind.REINFORCEMENT, post.station(), 256));
        var knowledge = SecurityState.empty().observed(contact);
        var security = new SecurityState(knowledge.hostility(), knowledge.contacts(), Map.of(guard, response), knowledge.observationRevision(), knowledge.awareness());
        var state = new GuardRecruitmentState(owner, new GuardRecruitmentState.Policy(1, 0), 1, 1, 3, Map.of(guard, appointment), Optional.empty(), Optional.empty(), security, Optional.empty());
        var binding = ActorBodyId.recoveryBindingId(actor);
        var retired = new FencedRecoveryTombstone(binding, FencedRecoveryAsset.BODY, actor, 0, 1, FencedRecoveryDisposition.RESUME_COLD, "unit-saved-body");
        var body = new ActorBodyState(physicalOwner, ActorLocation.standingOn(post.station(), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                new FencedRecoveryState(Map.of(), Map.of(binding, retired), 1));
        var physical = new ActorBodyOwnerState(body, Optional.empty());
        var vacancy = new ActorColdTravel.Vacancy(physicalOwner, ActorColdTravel.Vacancy.Kind.FENCED_SAVED, 1, 1, 1);
        var event = new GuardRecruitmentEvent.MissionChanged(guard, duty.revision(), post.responding(SurfaceAnchor.at(119, 70, 0), target), Optional.of(response.approaching(contact, 101, 1200, 400)), 101);
        var policy = SecurityRules.initial();
        try (var rules = new GuardRecruitmentRules(1)) {
            assertTrue(rules.admitsColdResponse(new GuardColdResponsePermission(state, event, physical, vacancy, authority, item, 1, contact, policy, 1200)));
            var active = new ActorBodyOwnerState(body.prepare(new ActorBodyId(actor, 2)), Optional.empty());
            assertFalse(rules.admitsColdResponse(new GuardColdResponsePermission(state, event, active, vacancy, authority, item, 1, contact, policy, 1200)), "a returning body defeats a saved absence token");
            var wrongEpoch = new ActorColdTravel.Vacancy(physicalOwner, ActorColdTravel.Vacancy.Kind.FENCED_SAVED, 2, 1, 1);
            assertFalse(rules.admitsColdResponse(new GuardColdResponsePermission(state, event, physical, wrongEpoch, authority, item, 1, contact, policy, 1200)));
            var returned = new ExactEquipmentState(item.owner(), stored, item.revision() + 1, item.permittedUses(), item.acceptedSequences(),
                    item.reservation(), item.lastAccepted(), item.transfer(), item.lastSettled(), item.meleeUse(), item.death(), item.rangedUse(), item.groundPickup(), item.playerToss(), item.groundLoss(),item.containerMove(),
                    io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentActorDrop.State.empty(), io.farfrontier.palemirror.frontier.v3.model.ownership.ColdEquipmentUse.State.empty(), java.util.Optional.empty());
            assertFalse(rules.admitsColdResponse(new GuardColdResponsePermission(state, event, physical, vacancy, authority, returned, 1, contact, policy, 1200)));
            var release = new ResidentAuthorityChange.Release(resident, new OwnerOperationId(owner, OwnerOperationId.Kind.ACTIVITY_RELEASE, 3), 1, acquire.successor());
            assertFalse(rules.admitsColdResponse(new GuardColdResponsePermission(state, event, physical, vacancy, authority.opened(release), item, 1, contact, policy, 1200)));
            var newKnowledge = security.observed(new SecurityState.Contact(home, target, contact.position().offset(5, 0, 0), 101, 2));
            var refreshed = new GuardRecruitmentState(owner, state.policy(), state.revision() + 1, 1, 3, state.appointments(), Optional.empty(), Optional.empty(), newKnowledge, Optional.empty());
            assertFalse(rules.admitsColdResponse(new GuardColdResponsePermission(refreshed, event, physical, vacancy, authority, item, 1, contact, policy, 1200)));
            var expired = new GuardRecruitmentEvent.MissionChanged(guard, duty.revision(), event.mission(), Optional.of(response), 161);
            assertFalse(rules.admitsColdResponse(new GuardColdResponsePermission(state, expired, physical, vacancy, authority, item, 1, contact, policy, 1200)));
            var lastSeen = new GuardRecruitmentEvent.MissionChanged(guard, duty.revision(), event.mission().searching(event.mission().station(), 0, 0, contact.revision()), Optional.of(response.approaching(contact, 161, 1200, 400)), 161);
            assertTrue(rules.admitsColdResponse(new GuardColdResponsePermission(state, lastSeen, physical, vacancy, authority, item, 1, contact, policy, 1200)), "aging during route preparation starts finite search, not an endless retry");
            var delayed = new SecurityDispatch.Candidate(guard, post.station(), Optional.empty(), Optional.empty(), Optional.of(response));
            var reinforcement = new SecurityDispatch.Reinforcement(post.station(), Set.of(target));
            var retained = SecurityDispatch.select(policy, home, 161, List.of(contact), List.of(delayed), reinforcement, Map.of(guard, response));
            assertEquals(Map.of(guard, response), retained, "an explicitly pending current grant survives freshness expiry without renewing its history");
            var historyOnly = new SecurityDispatch.Candidate(guard, post.station(), Optional.empty(), Optional.empty());
            assertTrue(SecurityDispatch.select(policy, home, 161, List.of(contact), List.of(historyOnly), reinforcement, Map.of(guard, response)).isEmpty(), "completed mission history is not an unstarted grant");
            assertTrue(SecurityDispatch.select(policy, home, 161, List.of(contact), List.of(delayed), reinforcement, Map.of()).isEmpty(), "a revoked grant cannot be recreated from a prepared candidate");
            assertTrue(SecurityDispatch.select(policy, home, 501, List.of(contact), List.of(delayed), reinforcement, retained).isEmpty(), "waiting never renews the original investigation deadline");
            var facts = new ActorActuationFacts(world, actor, body.location(), Optional.empty(), Optional.of(duty.execution()), true);
            assertTrue(rules.admitsInvestigation(new GuardInvestigationPermission(state, lastSeen, facts, false, 1, Optional.of(contact), policy, false, 1200)), "a delayed first station enters the ordinary bounded investigation");
            var resumed = GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(lastSeen.apply(state)));
            assertEquals(100, resumed.security().response(guard).orElseThrow().assignedAt());
            assertEquals(post.post(), resumed.appointments().get(guard).duty().mission().orElseThrow().post());
            assertEquals(0, resumed.appointments().get(guard).duty().mission().orElseThrow().search().orElseThrow().pauseUntil(), "waiting and recovery do not fabricate a pause arrival");
            var forgotten = new GuardRecruitmentEvent.MissionChanged(guard, duty.revision(), lastSeen.mission(), Optional.of(response), 501);
            assertFalse(rules.admitsColdResponse(new GuardColdResponsePermission(state, forgotten, physical, vacancy, authority, item, 1, contact, policy, 1200)));
            var tooFar = new GuardRecruitmentEvent.MissionChanged(guard, duty.revision(), post.responding(SurfaceAnchor.at(110, 70, 0), target), Optional.of(response.approaching(contact, 101, 1200, 400)), 101);
            assertFalse(rules.admitsColdResponse(new GuardColdResponsePermission(state, tooFar, physical, vacancy, authority, item, 1, contact, policy, 1200)));
            var recovered = GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.event(GuardRecruitmentCodec.event(event)).apply(state)));
            assertEquals(event.mission(), recovered.appointments().get(guard).duty().mission().orElseThrow());
            assertEquals(post.post(), recovered.appointments().get(guard).duty().mission().orElseThrow().post());
            assertEquals(event.response(), recovered.security().response(guard));
            assertEquals(post.station(), physical.body().location().supportingSurface(), "selecting a mission cannot move its body or award arrival");
            assertFalse(rules.admitsColdResponse(new GuardColdResponsePermission(recovered, event, physical, vacancy, authority, item, 1, contact, policy, 1200)), "duplicate cannot reset the mission after recovery");
        }
    }
}
