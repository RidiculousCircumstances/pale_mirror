package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.SettlementEconomyCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Lost delivery must retain one offer; a policy cannot lend a worker reserved for food. */
class SettlementEconomyOfferTest {
    @Test void independentProfilesUseFoodReservesAndCannotOverwriteAnUnacknowledgedOfferAfterRecovery() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:economic-guard"), 139);
        var home = bootstrap.settlements().getFirst();
        var profiles = new ArrayList<SettlementStaffingPolicy.Worker>();
        for (int index = 0; index < home.residents().size(); index++) profiles.add(new SettlementStaffingPolicy.Worker(
                HumanPopulation.initialProfile(bootstrap, home.residents().get(index), index), true, true, true, false));
        var demands = List.of(new SettlementStaffingPort.Demand(ResidentWorkKind.AGRICULTURE, HumanCapability.AGRICULTURE, 1, 1, 1, Set.of()),
                new SettlementStaffingPort.Demand(ResidentWorkKind.PRODUCTION, HumanCapability.INDUSTRY, 1, 1, 1, Set.of()),
                new SettlementStaffingPort.Demand(ResidentWorkKind.GUARD, HumanCapability.SECURITY, 2, 2, 3, Set.of()));
        var permissions = SettlementStaffingPolicy.allocate(home.id(), ResidentWorkPermissions.none(), profiles, demands);
        assertEquals(1, permissions.localReserve(ResidentWorkKind.AGRICULTURE)); assertEquals(1, permissions.localReserve(ResidentWorkKind.PRODUCTION));
        assertEquals(2, permissions.workers(ResidentWorkKind.GUARD).size());
        assertTrue(Collections.disjoint(permissions.workers(ResidentWorkKind.GUARD), permissions.workers(ResidentWorkKind.AGRICULTURE)));
        assertTrue(Collections.disjoint(permissions.workers(ResidentWorkKind.GUARD), permissions.workers(ResidentWorkKind.PRODUCTION)));
        var sponsor = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, home.id());
        var guard = permissions.workers(ResidentWorkKind.GUARD).iterator().next(); var offer = offer(sponsor, guard, 1);
        var initial = SettlementEconomyState.fresh(sponsor, ResidentWorkPermissions.none());
        var opened = new SettlementEconomyEvent.Reviewed(0, permissions, 2, Optional.of(offer));
        var retained = SettlementEconomyCodec.event(SettlementEconomyCodec.event(opened)).apply(initial);
        var recovered = SettlementEconomyCodec.snapshot(SettlementEconomyCodec.snapshot(retained));
        assertEquals(Optional.of(offer), recovered.pending()); assertEquals(1, recovered.offerSequence());
        assertThrows(IllegalArgumentException.class, () -> new SettlementEconomyEvent.Reviewed(recovered.revision(), permissions, 2,
                Optional.of(offer(sponsor, guard, 2))).apply(recovered));
        assertThrows(IllegalArgumentException.class, () -> new SettlementEconomyEvent.Completed(offer(sponsor, guard, 2), true).apply(recovered));
        var completed = new SettlementEconomyEvent.Completed(offer, true).apply(recovered);
        assertTrue(completed.pending().isEmpty()); assertTrue(completed.lastSettled().orElseThrow().appointed());
        assertEquals(permissions, completed.permissions()); assertEquals(1, completed.offerSequence());
        // A demand-only change must survive recovery even if the eligible pool is unchanged.
        var withdrawn = new SettlementEconomyEvent.Reviewed(completed.revision(), permissions, 0, Optional.empty());
        var recalled = SettlementEconomyCodec.event(SettlementEconomyCodec.event(withdrawn)).apply(completed);
        recalled = SettlementEconomyCodec.snapshot(SettlementEconomyCodec.snapshot(recalled));
        assertEquals(0, recalled.guardTarget()); assertEquals(permissions, recalled.permissions());
        assertEquals(1, recalled.offerSequence()); assertTrue(recalled.pending().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new SettlementEconomyEvent.Reviewed(0, permissions, 0, Optional.of(offer)).apply(initial));
        var forbidden = permissions.workers(ResidentWorkKind.AGRICULTURE).iterator().next();
        assertThrows(IllegalArgumentException.class, () -> new SettlementEconomyEvent.Reviewed(0, permissions, 2,
                Optional.of(offer(sponsor, forbidden, 1))).apply(initial));
        byte[] old = SettlementEconomyCodec.snapshot(completed); old[0] = 0;
        assertThrows(IllegalArgumentException.class, () -> SettlementEconomyCodec.snapshot(old));
    }
    @Test void foodStaffingAdvancesWhileRecruitmentWaitsAndLateCompletionCannotRestoreWithdrawnPolicy() {
        var world = new WorldId("test:staffing-during-recruitment"); var home = new SubjectId("settlement:one");
        var guard = new SubjectId("resident:guard"); var baker = new SubjectId("resident:baker");
        var sponsor = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, home);
        var original = new ResidentWorkPermissions(Map.of(ResidentWorkKind.GUARD, Set.of(guard)));
        var request = offer(sponsor, guard, 1);
        var pending = new SettlementEconomyEvent.Reviewed(0, original, 2, Optional.of(request))
                .apply(SettlementEconomyState.fresh(sponsor, ResidentWorkPermissions.none()));
        var foodOnly = new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(baker)));
        var staffing = new SettlementEconomyEvent.Staffed(original, 2, 1, foodOnly, 0);
        var updated = SettlementEconomyCodec.event(SettlementEconomyCodec.event(staffing)).apply(pending);
        updated = SettlementEconomyCodec.snapshot(SettlementEconomyCodec.snapshot(updated));
        assertTrue(updated.permissions().permits(ResidentWorkKind.PRODUCTION, baker));
        assertFalse(updated.permissions().permits(ResidentWorkKind.GUARD, guard));
        assertEquals(Optional.of(request), updated.pending(), "a policy update cannot forget an in-flight acquisition");
        var settled = new SettlementEconomyEvent.Completed(request, true).apply(updated);
        assertEquals(foodOnly, settled.permissions()); assertEquals(0, settled.guardTarget());
        assertTrue(settled.pending().isEmpty()); assertEquals(1, settled.offerSequence());
        var completedBeforeStaffing = new SettlementEconomyEvent.Completed(request, false).apply(pending);
        assertEquals(foodOnly, staffing.apply(completedBeforeStaffing).permissions(), "completion-only revision does not invalidate independent staffing");
        var current = settled;
        assertThrows(IllegalArgumentException.class, () -> staffing.apply(current), "older permissions cannot overwrite the new roster");
        var withoutOfferProof = new SettlementEconomyEvent.Staffed(original, 2, 0, foodOnly, 0);
        assertThrows(IllegalArgumentException.class, () -> withoutOfferProof.apply(pending), "newly issued recruitment changes the reserved worker input");
        assertThrows(IllegalArgumentException.class, () -> new SettlementEconomyEvent.Reviewed(current.revision(), foodOnly, 0,
                Optional.of(offer(sponsor, guard, 2))).apply(current), "retaining the old delivery never authorizes a new unfunded appointment");
    }
    @Test void admittedJobSurvivesWithdrawalOfItsStartPermissionWithoutLendingItsWorkerToAnotherFamily() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:retained-after-withdrawal"), 139);
        var home = bootstrap.settlements().getFirst();
        var active = HumanPopulation.initialProfile(bootstrap, home.residents().get(0), 0);
        var idle = HumanPopulation.initialProfile(bootstrap, home.residents().get(1), 1);
        var workers = List.of(new SettlementStaffingPolicy.Worker(active, true, true, false, false),
                new SettlementStaffingPolicy.Worker(idle, true, true, true, false));
        var retained = new SettlementStaffingPort.Demand(ResidentWorkKind.FORESTRY, HumanCapability.EXTRACTION, 1, 1, 3, Set.of(active.id()));
        var competing = new SettlementStaffingPort.Demand(ResidentWorkKind.PRODUCTION, HumanCapability.INDUSTRY, 1, 1, 1, Set.of());
        var next = SettlementStaffingPolicy.allocate(home.id(), ResidentWorkPermissions.none(), workers, List.of(competing, retained));
        assertEquals(Set.of(active.id()), next.workers(ResidentWorkKind.FORESTRY));
        assertEquals(Set.of(idle.id()), next.workers(ResidentWorkKind.PRODUCTION));
        assertEquals(1, next.localReserve(ResidentWorkKind.FORESTRY));
        var noJob = List.of(new SettlementStaffingPolicy.Worker(active, true, true, true, false), workers.get(1));
        assertThrows(IllegalArgumentException.class, () -> SettlementStaffingPolicy.allocate(home.id(), next, noJob, List.of(retained)),
                "a withdrawn permission does not allow inventing a job for an idle worker");
        var foreign = new SettlementStaffingPort.Demand(ResidentWorkKind.FORESTRY, HumanCapability.EXTRACTION, 1, 1, 3, Set.of(new SubjectId("resident:foreign")));
        assertThrows(IllegalArgumentException.class, () -> SettlementStaffingPolicy.allocate(home.id(), next, workers, List.of(foreign)));
    }
    private static GuardRecruitmentOffer offer(CanonicalOwnerId sponsor, SubjectId actor, long sequence) {
        var itemId = new SubjectId("test:funded-sword"); var container = new SubjectId("test:weapons");
        return new GuardRecruitmentOffer(new CanonicalOwnerId(sponsor.world(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, sponsor.subject()),
                new OwnerOperationId(sponsor, OwnerOperationId.Kind.GUARD_RECRUITMENT_OFFER, sequence), new SubjectId("test:duty"),
                new CanonicalOwnerId(sponsor.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor), 0,
                new CanonicalOwnerId(sponsor.world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, itemId),
                new ExactItemStack(itemId, sponsor.subject(), "minecraft:iron_sword", 1, new InventoryCustody.ContainerSlot(container, 0), new ItemCondition(250, 0)), 0,
                new ShipmentEndpoint.Storage(sponsor.subject(), container, SurfaceAnchor.at(1, 70, 1), Optional.empty(), SurfaceAnchor.at(1, 70, 2)), CombatMethod.MELEE, 2);
    }
}
