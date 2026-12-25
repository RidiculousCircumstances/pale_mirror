package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CultivationPlanningTest {
    private static CultivationPlanning.Prepared detached(FrontierWorldState state,SubjectId home,long tick) {
        var preparation=CultivationPlanning.prepare(state,home,tick);
        for(int turn=0;turn<65536;turn++) {
            var result=preparation.advance();if(result.isPresent())return result.orElseThrow();
        }
        throw new AssertionError("finite cultivation preparation failed to finish");
    }






    @Test void miningSettlementCanAdmitRealCoarseGroundWithoutPretendingItIsAlreadyTilled() {
        var state = prepared(); var home = new SubjectId("settlement:1");
        var fields = state.resourceSiteDescriptors().values().stream().filter(f -> f.settlementId().equals(home)).toList();
        var survey = FieldDevelopmentLand.survey(state, home, fields, 3);
        var land = survey.cells();
        assertFalse(land.isEmpty(), "rocky territory has native-preparable soil");
        assertTrue(land.stream().allMatch(cell -> cell.soil().block().kind().equals("minecraft:coarse_dirt")));
        var admitted = FieldLandAdmission.admit(state, state.resourceSites(), home, fields, survey,
                state.bootstrap().ruleset().fields().cultivation().orElseThrow());
        long coarse = admitted.sites().cycles().values().stream().flatMap(c -> c.layout().cells().stream()
                .map(cell -> c.cell(cell.id()))).filter(cell -> cell.soil() == ResourceFieldCycle.Soil.fromBlock("minecraft:coarse_dirt")).count();
        assertEquals(land.size(), coarse);
        var decoded = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state.withResourceSites(admitted.sites())));
        assertEquals(admitted.sites().declarations(), decoded.resourceSites().declarations());
    }

    @Test void economicReviewAdmitsBoundedLandWithoutGrowingPlantsOrAwardingStockAndSurvivesRecovery() {
        var state = prepared(); var home = new SubjectId("settlement:7");
        state = AcceptedEconomyFixture.publish(state, home, 5000);
        var initialSites = state.resourceSites();
        var beforeInventory = state.inventory();
        var plan = CultivationPlanning.read(state, home, 5000);
        assertNotSame(initialSites, plan.sites());
        var review = plan.sites().cultivation().get(home);
        assertNotNull(review);
        var next = state.withResourceSites(plan.sites());
        assertSame(beforeInventory, next.inventory());
        int added = 0;
        for (var site : next.resourceSiteDescriptors().values()) {
            var old = initialSites.cycles().get(site.id());
            var cycle = next.resourceSites().cycle(site.id());
            for (var cell : cycle.layout().cells()) {
                if (old != null && old.layout().cells().contains(cell)) {
                    assertEquals(old.cell(cell.id()), cycle.cell(cell.id()), "planning never destroys or ages existing plants");
                } else {
                    added++; assertEquals(ResourceFieldCycle.Crop.ABSENT, cycle.cell(cell.id()).crop());
                    assertTrue(cycle.cell(cell.id()).soil().cultivable());
                }
            }
        }
        assertTrue(added <= 64);
        var codec = new FrontierWorldStateCodec(); var recovered = codec.decode(codec.encode(next));
        assertEquals(review, recovered.resourceSites().cultivation().get(home));
        assertEquals(next.resourceSites().declarations(), recovered.resourceSites().declarations());
        for (var field : next.resourceSiteDescriptors().values())
            assertEquals(next.resourceSites().cycle(field.id()).sowing(), recovered.resourceSites().cycle(field.id()).sowing());
    }

    @Test void runtimeLandAdmissionExtendsOnlyRealSurveyedTerrainAndRetainsExistingCellIdentities() {
        var home = new SubjectId("settlement:7");
        var state = AcceptedEconomyFixture.publish(prepared(), home, 4000);
        var fields = state.resourceSiteDescriptors().values().stream().filter(f -> f.settlementId().equals(home)).toList();
        var survey = FieldDevelopmentLand.survey(state, home, fields, 3);
        var land = survey.cells();
        assertFalse(land.isEmpty(), "graybox must expose real cultivable adjacent terrain");
        var outcome = FieldLandAdmission.admit(state, state.resourceSites(), home, fields, survey,
                state.bootstrap().ruleset().fields().cultivation().orElseThrow());
        assertTrue(outcome.sites().cycles().values().stream().mapToInt(c -> c.layout().cells().size()).sum()
                > state.resourceSites().cycles().values().stream().mapToInt(c -> c.layout().cells().size()).sum());
        var next = state.withResourceSites(outcome.sites());
        long ordinary = state.companies().goodsTrade().participants().economicState(home).accepted().orElseThrow().reviewAtTick();
        assertEquals(List.of(GoodsParticipantProcess.review(home, ordinary)), SettlementEconomicReviewRequests.changed(state, next, 4001),
                "admitted additional land must not echo into an immediate full economic replan");
        assertFalse(next.companies().goodsTrade().participants().economicState(home).changes()
                .contains(SettlementEconomicPlanningState.Change.CAPACITY));
        var withdrawn = next.withResourceSites(next.resourceSites().planSowing(fields.getFirst().id(), Set.of()));
        assertEquals(List.of(GoodsParticipantProcess.review(home, 4002)), SettlementEconomicReviewRequests.changed(next, withdrawn, 4001),
                "removing future sowing remains a real capacity loss");
        new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(next));
    }

    @Test void ownedLandUsesCurrentDeclarationsAndRightsWithoutUpdatingHistoricalWorldEconomy() {
        var geometry = prepared(); var home = new SubjectId("settlement:1");
        var fields = geometry.resourceSiteDescriptors().values().stream().filter(field -> field.settlementId().equals(home)).toList();
        var initial = FieldDevelopmentLand.Input.owned(geometry, geometry.resourceSites(), geometry.siteUses(),
                geometry.resourceSites().cycles().entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> entry.getValue().layout())));
        var survey = FieldDevelopmentLand.survey(initial, home, fields, 3);
        var admitted = FieldLandAdmission.admit(initial, geometry.resourceSites(), home, geometry.bootstrap().ruleset().fields().cultivationCrop(), fields, survey,
                geometry.bootstrap().ruleset().fields().cultivation().orElseThrow());
        var layouts = admitted.sites().cycles().entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> entry.getValue().layout()));
        var current = FieldDevelopmentLand.Input.owned(geometry, admitted.sites(), admitted.rights(), layouts);
        var currentFields = admitted.sites().descriptors(geometry.bootstrap()).values().stream().filter(field -> field.settlementId().equals(home)).toList();
        assertNotEquals(fields, currentFields);
        assertThrows(IllegalArgumentException.class, () -> survey.require(current, home, fields), "a prior survey cannot authorize another admission");
        var next = FieldDevelopmentLand.survey(current, home, currentFields, 3);
        assertFalse(next.cells().isEmpty());
        var existing = layouts.values().stream().flatMap(layout -> layout.cells().stream()).map(ResourceFieldLayout.Cell::crop).collect(java.util.stream.Collectors.toSet());
        assertTrue(next.cells().stream().noneMatch(cell -> existing.contains(cell.crop())), "current owned fields protect their actual columns even when geometry retains an older economic image");
        assertThrows(IllegalArgumentException.class, () -> FieldDevelopmentLand.Input.owned(geometry, admitted.sites(), admitted.rights(), Map.of()));
        assertSame(geometry.resourceSites(), initial.resourceSites()); assertSame(admitted.rights(), current.siteUses());
        var areas = new HashMap<>(current.siteUses().areas()); var remote = new SubjectId("land:remote-unrelated");
        areas.put(remote, new SiteUseState.Area(remote, SiteUseState.Kind.CULTIVATION,
                new io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume(new BlockPosition(9000, 60, 9000), new BlockPosition(9015, 90, 9015)), Set.of(home)));
        var rights = new SiteUseState(current.siteUses().revision() + 1, areas, current.siteUses().grants(), current.siteUses().operations());
        var unrelated = FieldDevelopmentLand.Input.owned(geometry, admitted.sites(), rights, layouts);
        assertTrue(next.refreshSelected(unrelated, home, currentFields).isPresent(), "unrelated available land cannot cancel a valid selected admission");
    }

    static FrontierWorldState prepared() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:cultivation"), 125L,
                FrontierRulesets.dynamicFarmingGraybox()));
        for (var id : state.resourceSites().sites().keySet().stream().sorted().toList()) {
            var events = ResourceSiteProcess.planPreparation(state, ResourceSiteProcess.preparation(id, 4000));
            state = ResourceSiteProcess.reducePreparationStarted(state, id, (ResourceSitePreparationStarted) events.getFirst().payload());
            state = ResourceSiteProcess.reducePrepared(state, id, (ResourceSitePrepared) events.get(1).payload());
        }
        return state;
    }
}
