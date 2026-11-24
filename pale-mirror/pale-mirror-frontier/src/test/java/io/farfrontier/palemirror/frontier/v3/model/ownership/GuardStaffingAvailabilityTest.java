package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GuardStaffingAvailabilityTest {
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:guard-staffing"), 140);
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
    private static final SubjectId HOME = BOOT.settlements().getFirst().id();
    private static final CanonicalOwnerId ECONOMY = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
    private static final GuardRecruitmentState SECURITY = GuardRecruitmentState.fresh(
            new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME), RULES);

    @Test void unarmedSecurityDemandLeavesPeopleForFoodWithoutCancellingWeaponOrders() {
        int desired = 2;
        int executable = GuardStaffingAvailability.staffable(desired, SECURITY, Optional.empty(), List.of());
        var people = BOOT.settlements().getFirst().residents().stream().limit(6)
                .map(person -> HumanPopulation.initialProfile(BOOT, person, 0)).toList();
        var demands = List.of(new SettlementStaffingPort.Demand(ResidentWorkKind.GUARD, HumanCapability.SECURITY, executable, executable, 1, Set.of()),
                new SettlementStaffingPort.Demand(ResidentWorkKind.AGRICULTURE, HumanCapability.AGRICULTURE, people.size(), 1, 2, Set.of()));
        var policy = SettlementStaffingPolicy.allocate(HOME, ResidentWorkPermissions.none(), people.stream()
                .map(person -> new SettlementStaffingPolicy.Worker(person, true, true, true, false)).toList(), demands);
        assertTrue(policy.workers(ResidentWorkKind.GUARD).isEmpty());
        assertEquals(people.size(), policy.workers(ResidentWorkKind.AGRICULTURE).size());
        var economy = new SettlementEconomyState(ECONOMY, 0, policy, desired, 0, Optional.empty(), Optional.empty());
        assertEquals(2, OwnedGuardEquipmentDemand.read(economy, SECURITY).size(), "weapons must be ordered before their workers can be reserved");
        assertTrue(OwnedGuardAmmunitionDemand.read(RULES, economy, SECURITY).target() > 0);
    }
    @Test void wrongWeaponMixAndRepeatedExactItemCannotFundExtraPlaces() {
        var sword = new GuardStaffingAvailability.Weapon(new SubjectId("item:sword"), Set.of(CombatMethod.MELEE));
        var secondSword = new GuardStaffingAvailability.Weapon(new SubjectId("item:second-sword"), Set.of(CombatMethod.MELEE));
        var bow = new GuardStaffingAvailability.Weapon(new SubjectId("item:bow"), Set.of(CombatMethod.CROSSBOW));
        assertEquals(1, GuardStaffingAvailability.staffable(2, SECURITY, Optional.empty(), List.of(sword, secondSword)));
        assertEquals(1, GuardStaffingAvailability.staffable(2, SECURITY, Optional.empty(), List.of(sword, sword)));
        assertEquals(2, GuardStaffingAvailability.staffable(2, SECURITY, Optional.empty(), List.of(sword, bow)));
    }
    @Test void acceptedOfferKeepsItsWorkerEvenWhenNoOtherWeaponIsAvailable() {
        var person = BOOT.settlements().getFirst().residents().getFirst().id();
        var container = new SubjectId("container:weapons");
        var anchor = new SurfaceAnchor(new BlockPosition(0, 64, 0));
        var item = new ExactItemStack(new SubjectId("item:offered-sword"), HOME, "minecraft:iron_sword", 1,
                new InventoryCustody.ContainerSlot(container, 0), RULES.tools().require("minecraft:iron_sword").pristine());
        var offer = new GuardRecruitmentOffer(SECURITY.owner(), new OwnerOperationId(ECONOMY, OwnerOperationId.Kind.GUARD_RECRUITMENT_OFFER, 1),
                new SubjectId("duty:test"), new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, person), 0,
                new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()), item, 0,
                new ShipmentEndpoint.Storage(HOME, container, anchor, Optional.empty(), anchor), CombatMethod.MELEE, 2);
        var repeated = new GuardStaffingAvailability.Weapon(item.id(), Set.of(CombatMethod.MELEE));
        assertEquals(1, GuardStaffingAvailability.staffable(2, SECURITY, Optional.of(offer), List.of(repeated)));
        assertEquals(1, GuardStaffingAvailability.staffable(0, SECURITY, Optional.of(offer), List.of()), "release follows the real operation, never a lower target alone");
    }
}
