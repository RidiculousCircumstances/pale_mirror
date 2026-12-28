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

    @Test void explicitlyIsolatedProfilesPreserveGeographyAndRemoveRemoteMarketAddresses() {
        var isolatedThree = FrontierRulesets.installed(PREFIX + "isolated-3");
        var historicalThree = FrontierRulesets.installed(PREFIX + "3");
        var isolatedParticipants = GoodsParticipantDeclarations.initial(bootstrap(isolatedThree)).participants();
        var historicalParticipants = GoodsParticipantDeclarations.initial(bootstrap(historicalThree)).participants();
        assertTrue(isolatedParticipants.values().stream().allMatch(participant -> participant.known().isEmpty()));
        assertTrue(historicalParticipants.values().stream().allMatch(participant -> participant.known().size() == 2));
        for (int count : List.of(1,3,5,10)) {
            var isolated = FrontierRulesets.installed(PREFIX + "isolated-" + count);
            var historical = FrontierRulesets.installed(PREFIX + count);
            assertEquals(historical.worldLayout(), isolated.worldLayout());
            assertEquals(historical.initialSettlementStocks(), isolated.initialSettlementStocks());
            assertEquals(historical.production(), isolated.production());
            assertEquals(historical.residentLife(), isolated.residentLife());
            assertEquals(historical.goodsTrade(), isolated.goodsTrade());
        }
        for (int site = 2; site <= 10; site++) {
            var control = FrontierRulesets.installed(PREFIX + "isolated-control-" + site);
            assertEquals(List.of(FrontierRulesets.installed(PREFIX + "10").worldLayout().settlements().get(site-1)),
                    control.worldLayout().settlements());
            assertEquals(new SubjectId("settlement:" + site), IndependentSettlementProfiles.declarationHome(control, new SubjectId("settlement:1")));
        }
    }

    @Test void neighboursDifferFromIsolatedTownsOnlyByKnowingEachOther() {
        for (var world : List.of("", "seed141-")) {
            var apart = FrontierRulesets.installed(PREFIX + world + "isolated-3-economy-r19");
            var near = FrontierRulesets.installed(PREFIX + world + "neighbours-3-economy-r19");
            assertEquals(apart.worldLayout(), near.worldLayout());
            assertEquals(apart.initialSettlementStocks(), near.initialSettlementStocks());
            assertEquals(apart.goodsTrade(), near.goodsTrade());
            if (!world.isEmpty()) continue; // the fixture survey belongs to seed 140
            var alone = GoodsParticipantDeclarations.initial(bootstrap(apart));
            var market = GoodsParticipantDeclarations.initial(bootstrap(near));
            assertTrue(alone.participants().values().stream().allMatch(town -> town.known().isEmpty()));
            assertEquals(3, market.participants().size());
            assertTrue(market.participants().values().stream().allMatch(town -> town.known().size() == 2));
        }
    }

    @Test void linkedAndDenseDiagnosticWorldsRetainTheSameUnequalOpeningStocks() {
        var linked = FrontierRulesets.installed(PREFIX + "linked-five");
        var dense = FrontierRulesets.installed(PREFIX + "dense-five");
        assertEquals(linked.worldLayout(), dense.worldLayout());
        assertEquals(linked.initialSettlementStocks(), dense.initialSettlementStocks());
        assertEquals(4, linked.genesis().natural().orElseThrow().connections().size());
        assertEquals(10, dense.genesis().natural().orElseThrow().connections().size());
        assertEquals(30, dense.genesis().foundingResidents().orElseThrow());
        var linkedParticipants = GoodsParticipantDeclarations.initial(bootstrap(linked)).participants();
        var denseParticipants = GoodsParticipantDeclarations.initial(bootstrap(dense)).participants();
        assertEquals(List.of(1, 2, 2, 2, 1), java.util.stream.IntStream.rangeClosed(1,5)
                .mapToObj(i -> linkedParticipants.get(new SubjectId("settlement:" + i)).known().size()).toList());
        assertTrue(denseParticipants.values().stream().allMatch(participant -> participant.known().size() == 4));

        assertEquals(384, stocks(dense, 1).get("minecraft:bread"));
        assertFalse(stocks(dense, 3).containsKey("minecraft:bread"));
        for (var rules : List.of(linked, dense)) assertFalse(NaturalPreparationAreas.compile(rules.worldLayout().bounds(),
                rules.worldLayout().settlements(), rules.genesis().hiveAnchors(), rules.genesis().natural().orElseThrow()).isEmpty());
    }
    @Test void localMarketPairKeepsTheSameInputsAndBoundsTheFullSurvey() {
        var linked = FrontierRulesets.installed(PREFIX + "local-linked-five");
        var dense = FrontierRulesets.installed(PREFIX + "local-dense-five");
        var original = FrontierRulesets.installed(PREFIX + "dense-five");
        assertEquals(linked.worldLayout(), dense.worldLayout());
        assertEquals(linked.initialSettlementStocks(), dense.initialSettlementStocks());
        assertEquals(original.initialSettlementStocks(), dense.initialSettlementStocks());
        assertEquals(original.genesis().foundingResidents(), dense.genesis().foundingResidents());
        assertEquals(4, linked.genesis().natural().orElseThrow().connections().size());
        assertEquals(10, dense.genesis().natural().orElseThrow().connections().size());
        var known = GoodsParticipantDeclarations.initial(bootstrap(dense)).participants();
        assertEquals(5, known.size());
        assertTrue(known.values().stream().allMatch(home -> home.known().size() == 4));
        for (var rules : List.of(linked, dense)) {
            var policy = rules.genesis().natural().orElseThrow();
            assertEquals(original.genesis().natural().orElseThrow().routeCorridorHalfWidth(), policy.routeCorridorHalfWidth());
            var regions = NaturalPreparationAreas.compile(rules.worldLayout().bounds(), rules.worldLayout().settlements(),
                    rules.genesis().hiveAnchors(), policy);
            assertEquals(rules == linked ? 4793 : 7176, regions.size());
        }
    }

    @Test void foundingPopulationAndOpeningMaterialTotalsMatchTheLargeAndSplitFixtures() {
        var large = FrontierRulesets.installed(PREFIX + "large-forty");
        var split = FrontierRulesets.installed(PREFIX + "split-forty");
        assertEquals(1, large.worldLayout().settlements().size());
        assertEquals(2, split.worldLayout().settlements().size());
        assertEquals(40, large.genesis().foundingResidents().orElseThrow());
        assertEquals(20, split.genesis().foundingResidents().orElseThrow());
        var combined = new TreeMap<>(stocks(split, 1));
        stocks(split, 2).forEach((item, quantity) -> combined.merge(item, quantity, Integer::sum));
        assertEquals(stocks(large, 1), combined);
        assertTrue(GoodsParticipantDeclarations.initial(bootstrap(split)).participants().values().stream()
                .allMatch(participant -> participant.known().isEmpty()));
    }
    @Test void overloadAndThirtyHomeStressAreExplicitDiagnosticInputs() {
        var overload = FrontierRulesets.installed(PREFIX + "overloaded-five");
        var overloadControl = FrontierRulesets.installed(PREFIX + "overload-control-five");
        assertEquals(overload.worldLayout(), overloadControl.worldLayout());
        assertEquals("Southgate", overload.worldLayout().settlementNames().get(4));
        assertFalse(stocks(overload, 5).containsKey("minecraft:bread"));
        assertEquals(384, stocks(overloadControl, 5).get("minecraft:bread"));
        for (int home = 1; home < 5; home++) assertEquals(stocks(overload, home), stocks(overloadControl, home));
        var stress = FrontierRulesets.installed(PREFIX + "stress-thirty");
        assertEquals(30, stress.worldLayout().settlements().size());
        assertEquals(30, stress.genesis().foundingResidents().orElseThrow());
        assertEquals(30, new HashSet<>(stress.worldLayout().settlements()).size());
        var preparation = stress.genesis().natural().orElseThrow();
        var regions = NaturalPreparationAreas.compile(stress.worldLayout().bounds(), stress.worldLayout().settlements(),
                stress.genesis().hiveAnchors(), preparation);
        assertFalse(regions.isEmpty());
        assertEquals(SurveyedTerrain.MAX_TILES, preparation.maximumChunks());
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

    @Test void threeIsolatedSettlementsAllOpenWithTheSuppliesOfTheSoloEconomy() {
        var three = FrontierRulesets.installed(PREFIX + "isolated-3-economy-r15");
        var solo = FrontierRulesets.installed(PREFIX + "control-2-economy-r15");
        assertEquals(3, three.worldLayout().settlements().size());
        for (int home = 1; home <= 3; home++) assertEquals(stocks(solo, 1), stocks(three, home));
        assertEquals(solo.production(), three.production());
        assertEquals(solo.labour(), three.labour());
        assertEquals(solo.goodsTrade().supplyPlanning(), three.goodsTrade().supplyPlanning());
        assertEquals(solo.extraction().nativeSources(), three.extraction().nativeSources());
        assertTrue(GoodsParticipantDeclarations.initial(bootstrap(three)).participants().values().stream().allMatch(participant -> participant.known().isEmpty()));
    }

    @Test void anotherSeedKeepsTheSameEconomy() {
        var known = FrontierRulesets.installed(PREFIX + "isolated-3-economy-r15");
        var other = FrontierRulesets.installed(PREFIX + "seed141-isolated-3-economy-r15");
        assertEquals(141, other.genesis().natural().orElseThrow().seed());
        assertNotEquals(known.worldLayout().settlements(), other.worldLayout().settlements());
        for (int home = 1; home <= 3; home++) assertEquals(stocks(known, home), stocks(other, home));
        assertEquals(known.production(), other.production());
        assertEquals(known.labour(), other.labour());
        assertEquals(known.goodsTrade(), other.goodsTrade());
        assertEquals(known.tools(), other.tools());
        assertEquals(known.fields(), other.fields());
    }

    @Test void commonWorkClearsEarthWithoutStoringItAndLeavesEarlierRulesAlone() {
        var before = FrontierRulesets.installed(PREFIX + "control-2-economy-r14").extraction().nativeSources().orElseThrow().materials();
        var after = FrontierRulesets.installed(PREFIX + "control-2-economy-r15").extraction().nativeSources().orElseThrow().materials();
        assertEquals(before.stream().map(value -> value.before()).toList(), after.stream().map(value -> value.before()).toList());
        for (int i = 0; i < before.size(); i++) {
            boolean earth = java.util.Set.of("minecraft:dirt", "minecraft:grass_block", "minecraft:coarse_dirt", "minecraft:rooted_dirt")
                    .contains(before.get(i).before().kind());
            if (earth) {
                assertEquals(1, before.get(i).coldOutput().size());
                assertTrue(after.get(i).coldOutput().isEmpty());
                assertEquals(before.get(i).toolRequirement(), after.get(i).toolRequirement());
            } else assertEquals(before.get(i), after.get(i));
        }
    }
}
