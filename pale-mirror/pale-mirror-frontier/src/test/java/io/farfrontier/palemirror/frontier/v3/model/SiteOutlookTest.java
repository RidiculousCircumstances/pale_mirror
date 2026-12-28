package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.land.SiteOutlook;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurfaceClimate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The land divides a start between fuels; it neither adds fuel nor forbids one. */
class SiteOutlookTest {
    private static FrontierBootstrap town(String rules) {
        return NaturalFirstFieldTest.world(new SurfaceClimate("test:plain", 700, 700, true, false), false, FrontierRulesets.installed("frontier-v3-natural-solo-30-" + rules)).bootstrap();
    }
    @Test void aTownDividesTheSameReserveByTheLabourOfItsOwnSite() {
        var world = town("r19"); var home = world.settlements().getFirst().id();
        var reserve = SiteOutlook.fuelReserve(world, home, 30);
        assertEquals(90, reserve.values().stream().mapToLong(Long::longValue).sum());
        assertTrue(reserve.values().stream().allMatch(items -> items >= 18), "nobody relies on one fuel: " + reserve);
        var outlook = SiteOutlook.of(world, home).orElseThrow();
        assertEquals(outlook.logTicks() * 9 / 8 < outlook.coalTicks(), reserve.get("minecraft:charcoal") > 45, outlook + " " + reserve);
        assertEquals(reserve, SiteOutlook.fuelReserve(world, home, 30));
    }
    @Test void earlierRulesKeepTheirFixedReserve() {
        var world = town("r18"); var home = world.settlements().getFirst().id();
        assertEquals(Map.of("minecraft:charcoal", 60L, "minecraft:coal", 30L), SiteOutlook.fuelReserve(world, home, 30));
        assertTrue(SiteOutlook.of(world, home).isEmpty());
    }
}
