package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Demand withdrawal before pickup must settle the retained loan without inventing a native return. */
class GuardEconomicRecallTest {
    @Test void unissuedRecallSurvivesRecoveryAndRequiresBothHandoffPartiesBeforeReassignment() {
        var world = new WorldId("test:guard-recall"); var town = new SubjectId("test:town"); var person = new SubjectId("test:person");
        var security = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, town);
        var economy = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, town);
        var resident = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.ACTOR_EXECUTION, person);
        var equipment = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, new SubjectId("test:sword"));
        var sword = new ExactItemStack(equipment.subject(), town, "minecraft:iron_sword", 1,
                new InventoryCustody.ContainerSlot(new SubjectId("test:store"), 0), new ItemCondition(250, 0));
        var source = new ShipmentEndpoint.Storage(town, new SubjectId("test:store"), SurfaceAnchor.at(0, 70, 0), Optional.empty(), SurfaceAnchor.at(1, 70, 0));
        var offer = new GuardRecruitmentOffer(security, new OwnerOperationId(economy, OwnerOperationId.Kind.GUARD_RECRUITMENT_OFFER, 1),
                new SubjectId("test:guard"), resident, 0, equipment, sword, 0, source, CombatMethod.MELEE, 1);
        var home = GuardRecruitmentState.fresh(security, FrontierRulesets.installed("frontier-v3-clinical-care-r35")).opened(offer);
        var claim = home.pending().orElseThrow().reserve();
        var item = ExactEquipmentState.fresh(equipment, sword, Map.of(security, Set.of(ActorActivityKind.GUARD))).apply(claim);
        var authority = ResidentAuthorityState.vacant(resident, Map.of(security, Set.of(ActorActivityKind.GUARD))).opened(claim.activity()).completed();
        home = home.reserved(offer.operation()).appointed(offer.operation(), claim.activity().successor());
        var appointment = home.appointments().get(offer.duty());
        var permissions = new ResidentWorkPermissions(Map.of(ResidentWorkKind.GUARD, Map.of(person, 1)), Map.of());
        var policy = new SettlementEconomyEvent.Reviewed(0, permissions, 0, Optional.empty()).apply(SettlementEconomyState.fresh(economy, ResidentWorkPermissions.none()));
        // This policy predates the accepted offer and cannot revoke its successor.
        try (var rules = new GuardRecruitmentRules(1); var activities = new ResidentAuthorityRules(1)) {
            assertTrue(rules.recall(new GuardRecruitmentRules.RecallInput(home, policy, appointment, Optional.of(item)),
                    FrontierRulesets.installed("frontier-v3-clinical-care-r35").tools()).isEmpty());
            policy = new SettlementEconomyState(economy, policy.revision(), permissions, 0, 1, Optional.empty(), Optional.empty());
            assertEquals(Optional.of(GuardRecruitmentRules.RecallPurpose.RELEASE_UNISSUED),
                    rules.recall(new GuardRecruitmentRules.RecallInput(home, policy, appointment, Optional.of(item)),
                    FrontierRulesets.installed("frontier-v3-clinical-care-r35").tools()));
            assertTrue(rules.recall(new GuardRecruitmentRules.RecallInput(home, policy, appointment, Optional.empty()),
                    FrontierRulesets.installed("frontier-v3-clinical-care-r35").tools()).isEmpty(), "missing equipment is unknown, not proof of stored stock");
            var release = new GuardRecruitmentState.StoredRecall(new GuardRecruitmentState.Retirement(
                    new ExactEquipmentChange.Release(equipment, new OwnerOperationId(security, OwnerOperationId.Kind.EQUIPMENT_RELEASE, home.lastOperationSequence() + 1), claim.operation()),
                    new ResidentAuthorityChange.Release(resident, new OwnerOperationId(security, OwnerOperationId.Kind.ACTIVITY_RELEASE, home.lastOperationSequence() + 2),
                            authority.generation(), claim.activity().successor()), GuardRecruitmentState.RetirementPhase.RELEASING_LOAN));
            var boundary = StorageInteractionStations.boundary(new BlockPosition(0, 71, 0));
            var outside = SurfaceAnchor.at(5, 70, 0);
            var exitOrder = new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(offer.duty(), person, 1,
                    release.release().activity().operation().sequence(), List.of(outside), TraversalCapability.PEDESTRIAN,
                    io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.ANY_DECLARED_STATION);
            var exit = new GuardRecruitmentState.ServiceExit(boundary, exitOrder);
            var clearing = release.release().withPhase(GuardRecruitmentState.RetirementPhase.CLEARING_SERVICE);
            var plannedExit = new GuardRecruitmentEvent.ServiceExitPlanned(offer.duty(), clearing, exit);
            assertEquals(plannedExit, GuardRecruitmentCodec.event(GuardRecruitmentCodec.event(plannedExit)), "recovery retains the exact service footprint and chosen goal");
            assertThrows(IllegalArgumentException.class, () -> new GuardRecruitmentState.StoredRecall(clearing), "an unissued loan cannot claim a physical return exit");
            var insideOrder = new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(offer.duty(), person, 1,
                    exitOrder.goalRevision(), List.of(source.station()), TraversalCapability.PEDESTRIAN,
                    io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.ANY_DECLARED_STATION);
            assertThrows(IllegalArgumentException.class, () -> new GuardRecruitmentState.ServiceExit(boundary, insideOrder));
            var opened = new GuardRecruitmentEvent.StoredRecallOpened(economy, policy.revision(), offer.duty(), appointment.duty().revision(), release);
            home = GuardRecruitmentCodec.event(GuardRecruitmentCodec.event(opened)).apply(home);
            home = GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(home));
            assertTrue(home.appointments().get(offer.duty()).lastEquipment().isEmpty());
            var beforeLoan = home; assertThrows(IllegalArgumentException.class, () -> beforeLoan.storedRecallRetired(offer.duty(), release));
            item = item.apply(release.release().loan()); assertEquals(sword, item.item()); assertTrue(item.reservation().isEmpty());
            home = home.storedRecallAdvanced(offer.duty(), release, GuardRecruitmentState.RetirementPhase.RELEASING_ACTIVITY);
            authority = authority.opened(release.release().activity());
            assertFalse(authority.permitsActuation(claim.activity().successor()));
            authority = authority.checkpointed(new ResidentAuthorityChange.Checkpoint(release.release().activity(), ResidentAuthorityChange.Party.ACTIVITY, security));
            assertFalse(activities.completes(authority), "a logical release cannot fabricate the physical fence");
            authority = ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(authority));
            authority = authority.checkpointed(new ResidentAuthorityChange.Checkpoint(release.release().activity(), ResidentAuthorityChange.Party.PHYSICAL,
                    new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, person))).completed();
            assertTrue(authority.current().isEmpty()); assertTrue(authority.pending().isEmpty());
            var waiting = home.appointments().get(offer.duty()).storedRecall().orElseThrow();
            home = new GuardRecruitmentEvent.StoredRecallRetired(offer.duty(), waiting).apply(home);
            assertTrue(GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(home)).appointments().isEmpty());
            var next = new GuardRecruitmentOffer(security, new OwnerOperationId(economy, OwnerOperationId.Kind.GUARD_RECRUITMENT_OFFER, 2), offer.duty(),
                    resident, authority.generation(), equipment, item.item(), item.revision(), source, CombatMethod.MELEE, 1);
            assertTrue(rules.admits(home,
                    FrontierRulesets.installed("frontier-v3-clinical-care-r35").tools(), next));
        }
    }
}
