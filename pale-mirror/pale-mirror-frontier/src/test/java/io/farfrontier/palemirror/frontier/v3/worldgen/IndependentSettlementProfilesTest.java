package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class IndependentSettlementProfilesTest {
    private static final String PREFIX = "frontier-v3-independent-scaling-r1-";

    @Test void nestedPopulationsAndReferenceControlsPreserveDeclaredInputs() {
        var ten = FrontierRulesets.installed(PREFIX + "10");
        for (int count : List.of(1, 3, 5, 10)) {
            var rules = FrontierRulesets.installed(PREFIX + count);
            assertEquals(ten.worldLayout().settlements().subList(0, count), rules.worldLayout().settlements());
            assertEquals(30, rules.genesis().foundingResidents().orElseThrow());
            assertTrue(rules.genesis().natural().orElseThrow().connections().isEmpty());
            assertEquals(ten.production(), rules.production());
            assertEquals(ten.residentLife(), rules.residentLife());
            assertEquals(ten.goodsTrade(), rules.goodsTrade());
            for (int home = 1; home <= count; home++)
                assertEquals(stocks(ten, 1), stocks(rules, home));
        }
        for (int original = 2; original <= 10; original++) {
            var solo = FrontierRulesets.installed(PREFIX + "control-" + original);
            assertEquals(List.of(ten.worldLayout().settlements().get(original - 1)), solo.worldLayout().settlements());
            assertEquals(stocks(ten, original), stocks(solo, 1));
            assertEquals(new SubjectId("settlement:" + original),
                    IndependentSettlementProfiles.declarationHome(solo, new SubjectId("settlement:1")));
            assertEquals(solo, FrontierRulesets.require(solo.id(), solo.schemaVersion(), solo.contentSha256()));
        }
        var old = FrontierRulesets.installed("frontier-v3-natural-three-r44");
        assertEquals(new SubjectId("settlement:1"),
                IndependentSettlementProfiles.declarationHome(old, new SubjectId("settlement:1")));
        assertFalse(old.genesis().natural().orElseThrow().connections().isEmpty());
    }

    @Test void singletonUsesTheSameInitialLayoutAndPersonFactorsAsItsMultiWorldSite() {
        var multi = bootstrap(FrontierRulesets.installed(PREFIX + "3"));
        var solo = bootstrap(FrontierRulesets.installed(PREFIX + "control-2"));
        var a = multi.settlements().get(1);
        var b = solo.settlements().getFirst();
        assertEquals(a.anchor(), b.anchor());
        assertEquals(a.structures().stream().map(s -> List.of(s.kind(), s.anchor(), s.facing(), s.building())).toList(),
                b.structures().stream().map(s -> List.of(s.kind(), s.anchor(), s.facing(), s.building())).toList());
        for (int ordinal = 0; ordinal < a.residents().size(); ordinal++) {
            var original = a.residents().get(ordinal);
            var control = b.residents().get(ordinal);
            assertNotEquals(original.id(), control.id());
            assertEquals(original.home(), control.home());
            var x = HumanPopulation.initialProfile(multi, original, ordinal);
            var y = HumanPopulation.initialProfile(solo, control, ordinal);
            assertEquals(x.role(), y.role());
            assertEquals(x.skills(), y.skills());
            assertEquals(x.characteristics(), y.characteristics());
            assertEquals(x.combatStyle(), y.combatStyle());
            assertEquals(x.combatProfile(), y.combatProfile());
        }
    }

    private static Map<String, Integer> stocks(FrontierRuleset rules, int home) {
        var result = new TreeMap<String, Integer>();
        for (var stock : rules.initialSettlementStocks())
            if (stock.settlementId().equals(new SubjectId("settlement:" + home)))
                result.merge(stock.itemKind(), stock.quantity(), Integer::sum);
        return result;
    }

    private static FrontierBootstrap bootstrap(FrontierRuleset rules) {
        var areas = NaturalPreparationAreas.compile(rules.worldLayout().bounds(), rules.worldLayout().settlements(),
                rules.genesis().hiveAnchors(), rules.genesis().natural().orElseThrow());
        var starts = new int[257];
        var ends = new short[512];
        var ids = new short[512];
        var ground = new short[256];
        for (int column = 0; column < 256; column++) {
            starts[column] = column * 2; ends[column * 2] = 64; ends[column * 2 + 1] = 320;
            ids[column * 2 + 1] = 1; ground[column] = 63;
        }
        starts[256] = 512;
        var tile = new SurveyedTerrain.Tile(32, 320, starts, ends, ids, ground);
        var tiles = new HashMap<PedestrianGeometryRevision.Region, SurveyedTerrain.Tile>();
        for (var area : areas) tiles.put(area, tile);
        var palette = List.of(new NavigationCell(NavigationShape.FULL, true, Optional.of(new NavigationBlockState("minecraft:stone", Map.of()))),
                new NavigationCell(NavigationShape.EMPTY, true, Optional.of(new NavigationBlockState("minecraft:air", Map.of()))));
        var world = new WorldId("frontier:scaling-fixture-test");
        var survey = new WorldTerrainSurvey(WorldTerrainSurvey.Producer.NATIVE_GENERATOR, world, 140, "a".repeat(64),
                new SurveyedTerrain(-64, 320, palette, tiles));
        return FrontierBootstrapper.create(world, 140, rules, TerrainSurfacePlan.surveyed(survey));
    }
}
