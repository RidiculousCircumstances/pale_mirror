package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OwnedRangedFixtureProfileTest {
    @Test void nativeWorldgenSelectorAndOrdinarySimulationShareAnActuallyUsableRangedPolicy() {
        var rules = FrontierV3FixtureCatalog.ruleset("owned-ranged-guards");
        var configured = FrontierV3FixtureCatalog.configuration("owned-ranged-guards", new WorldId("test:owned-ranged-profile"), 139);
        assertEquals(rules, configured.initialState().bootstrap().ruleset(), "worldgen and simulation cannot select independent profiles");
        assertTrue(GuardEquipment.rangedTarget(rules.security().rangedGuardPercent(), 6) > 0, "a finite crossbow does not enable a disabled staffing policy");
        var item = new ExactItemStack(new SubjectId("item:profile-crossbow"), new SubjectId("settlement:1"), "minecraft:crossbow", 1,
                new InventoryCustody.ContainerSlot(new SubjectId("container:profile-input"), 0), new ItemCondition(465, 0));
        assertTrue(GuardEquipment.requirements(CombatMethod.CROSSBOW).serviceable(rules.tools(), item), "the selected content must admit the actual native input weapon");
    }
}
