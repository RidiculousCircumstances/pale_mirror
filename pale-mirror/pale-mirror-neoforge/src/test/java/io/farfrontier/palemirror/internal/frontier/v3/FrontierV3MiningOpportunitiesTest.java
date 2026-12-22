package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.worldgen.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Nonbinding source advice must survive unrelated development but lose its
 * validity when its own selected inputs change. No native excavation is asserted. */
class FrontierV3MiningOpportunitiesTest {
    @Test void changedPreviewWakesRenewalEvenWithoutAStockOrMiningOwnerMutation() {
        var before = basis(List.of(OPPORTUNITY)); var after = basis(List.of());
        assertTrue(before.sameRenewalInputs(basis(List.of(OPPORTUNITY))));
        assertFalse(before.sameRenewalInputs(after), "volatile preview revocation is a new planning input");
        assertTrue(before.continuationGate(after, new ProductionSourceCatalog.SourceUse(Set.of(), false, true, Set.of(OPPORTUNITY.processId())))
                .startsWith("SOURCE_DECLARATION_CHANGED/OPPORTUNITY/"), "coalescing must not suppress the same change that prohibits continuation");
        var selected = new ProductionSourceCatalog.SourceUse(Set.of(), false, true, Set.of(OPPORTUNITY.processId()));
        var home = new FrontierV3OwnedProductionAllocation.Home(HOME);
        var stale = preparation(before, 1); var current = preparation(after, 2);
        home.localRenewal = stale; home.localRenewalBasis = before;
        home.preparations.put(OwnedProductionDemand.Purpose.DOMESTIC, current);
        assertTrue(home.reconsiderSources(selected, after), "revocation must wake replanning before the old solver produces another prefix");
        assertTrue(stale.future().isCancelled()); assertNull(home.localRenewal); assertNull(home.localRenewalBasis);
        assertSame(current, home.preparations.get(OwnedProductionDemand.Purpose.DOMESTIC));
        assertFalse(current.future().isDone(), "a search already using the new catalogue must retain its cursor");
        assertFalse(home.reconsiderSources(selected, after), "ordinary owner turns cannot restart the current search");
    }
    private static FrontierV3OwnedProductionAllocation.Preparation preparation(FrontierV3OwnedProductionAllocation.Basis basis, long sequence) {
        var identity = new OwnerCalculationDependency("test:source-renewal", sequence,
                new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, HOME), Optional.empty());
        return new FrontierV3OwnedProductionAllocation.Preparation(new FrontierV3OwnedProductionAllocation.Snapshot(null, null, List.of(), basis),
                OwnedProductionDemand.Purpose.DOMESTIC, new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation(),
                new FrontierV3CalculationFuture<>(identity), new java.util.concurrent.atomic.AtomicReference<>(), new java.util.concurrent.atomic.AtomicReference<>(),
                new java.util.concurrent.atomic.AtomicLong(1), false, true, FrontierV3OwnedProductionAllocation.PreparationScope.LOCAL_RENEWAL,
                new FrontierV3PreparationContinuation());
    }
    private static FrontierV3OwnedProductionAllocation.Basis basis(List<MiningSourceOpportunity> opportunities) {
        var empty = Map.of();
        return new FrontierV3OwnedProductionAllocation.Basis(empty, empty, empty, empty, empty, empty, opportunities,
                ProductionSourceCatalog.read(Optional.empty(), Optional.empty(), Optional.empty(), opportunities), empty, 0, empty, 0, Set.of(),
                List.of(), List.of(), List.of(), List.of(), empty, empty, List.of(), List.of(), Map.of(),
                new HouseholdFoodDemand.Demand(0, 0, 0, 0, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate.ZERO, 0), List.of(), List.of(), Map.of());
    }
    @Test void firstRevocationRetainsTheActualPredicateInputsInsteadOfInferringThemFromALaterArchive() {
        var surveys = Map.of(LOCAL, terrain(LOCAL, "minecraft:stone")); var reviews = published(surveys);
        var occupied = RIGHTS.acquire(AREA, SiteUseState.Kind.EXTRACTION, PEER, 0);
        assertTrue(reviews.read(STATE, occupied, NO_FIELDS, surveys, 15).isEmpty());
        var first = reviews.firstRevocations().get(OPPORTUNITY.product());
        assertEquals(15L, first.get("tick")); assertSame(OPPORTUNITY, first.get("previousOpportunity"));
        assertSame(STATE, first.get("mine")); assertSame(occupied, first.get("rights"));
        assertEquals(false, ((Map<?, ?>) first.get("opportunityPredicates")).get("rights"));
        assertEquals(true, ((Map<?, ?>) first.get("opportunityPredicates")).get("lifetime"));
        assertTrue(reviews.expire(STATE, occupied, NO_FIELDS, surveys, 1001));
        assertSame(first, reviews.firstRevocations().get(OPPORTUNITY.product()), "later expiry must not rewrite the first revocation");
        var json = FrontierV3ServerDiagnostic.jsonTree(first).getAsJsonObject();
        assertEquals("mine:coal", json.getAsJsonObject("previousOpportunity").getAsJsonObject("proposal").getAsJsonObject("site").getAsJsonObject("id").get("value").getAsString());
        assertTrue(json.getAsJsonArray("surveyReads").size() > 0);
    }
    @Test void exactPendingProjectSurvivesRecoveryAndReadReconciliationRequiresItsActualResult() {
        var proposal = OPPORTUNITY.proposal().withDevelopment(OPPORTUNITY.processId());
        var offered = STATE.offer(Map.of(), proposal, 100).apply(STATE);
        var recovered = io.farfrontier.palemirror.frontier.v3.persistence.ExtractionOwnerCodec.snapshot(
                io.farfrontier.palemirror.frontier.v3.persistence.ExtractionOwnerCodec.snapshot(offered));
        assertEquals(Optional.of(OPPORTUNITY.processId()), recovered.pending().orElseThrow().development());
        assertTrue(FrontierV3OwnedMining.admittedProposal(recovered, proposal));
        assertFalse(FrontierV3OwnedMining.admittedProposal(recovered, proposal.withDevelopment("mining-opportunity:another-project")));
        var newer = new ExtractionOwnerState(STATE.owner(), 20, STATE.sources(), Optional.empty(), 100, STATE.workSequence(), STATE.jobs());
        assertFalse(FrontierV3OwnedMining.admittedProposal(newer, proposal), "a newer revision alone cannot reconcile a lost offer reply");
        var grant = new SiteUseState.Grant(AREA, SiteUseState.Kind.EXTRACTION, HOME, 1);
        var admitted = new ExtractionOwnerState.LandAnswered(proposal, Set.of(grant), 100).apply(recovered);
        assertTrue(admitted.pending().isEmpty()); assertTrue(FrontierV3OwnedMining.admittedProposal(admitted, proposal),
                "land admission may finish before the offer reply is adopted; the exact resulting site is authoritative");
    }
    private static final WorldId WORLD = new WorldId("test:mineral-review");
    private static final SubjectId HOME = new SubjectId("settlement:1"), PEER = new SubjectId("settlement:2"), AREA = new SubjectId("area:coal");
    private static final Region LOCAL = new Region(0, 0), NEIGHBOR = new Region(-1, 0), REMOTE = new Region(99, 99);
    private static final ExtractionOwnerState STATE = ExtractionOwnerState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.EXTRACTION, HOME));
    private static final SiteUseState.Area PARCEL = new SiteUseState.Area(AREA, SiteUseState.Kind.EXTRACTION,
            new BlockVolume(new BlockPosition(-8, 60, -8), new BlockPosition(24, 70, 8)), Set.of(HOME, PEER));
    private static final SiteUseState RIGHTS = new SiteUseState(0, Map.of(AREA, PARCEL), Map.of());
    private static final Map<SubjectId, ResourceFieldLayout> NO_FIELDS = Map.of();
    private static final MiningSourceOpportunity OPPORTUNITY = opportunity();
    private static MiningSourceOpportunity opportunity() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
        var coal = rules.extraction().definitions().stream().filter(d -> d.before().kind().equals("minecraft:coal_ore")).findFirst().orElseThrow();
        var standing = SurfaceAnchor.at(0, 64, 0); var point = new BlockPosition(1, 65, 0);
        var layout = ExtractionLayout.surveyed(List.of(new ExtractionLayout.Cell(1, point, standing, coal, Set.of())),
                List.of(standing), standing, Map.of(standing.support(), rules.extraction().source().before()));
        var target = new NativeMineralTarget(AREA, coal.id(), point, FacilityFacing.WEST, standing);
        var site = new ExtractionSite(new SubjectId("mine:coal"), HOME, layout, Set.of(),
                new ExtractionOrigin.Surveyed(WorldTerrainSurvey.Producer.NATIVE_GENERATOR, WORLD, "a".repeat(64), target));
        var proposal = new ExtractionOwnerState.Pending(site, new SiteUseState.Operation(SiteUseState.Kind.EXTRACTION, site.id()), Map.of(AREA, PARCEL));
        return new MiningSourceOpportunity("minecraft:coal", target, new NativeMiningBlueprint.Plan(layout, Set.of(AREA)), proposal, Map.of(), 1000);
    }
    private static SurveyedTerrain terrain(Region region, String block) {
        int[] starts = new int[257]; short[] ends = new short[256], cells = new short[256], ground = new short[256];
        for (int c = 0; c < 256; c++) { starts[c + 1] = c + 1; ends[c] = 65; ground[c] = 64; }
        var cell = new NavigationCell(NavigationShape.FULL, true, Optional.of(new NavigationBlockState(block, Map.of())));
        return new SurveyedTerrain(64, 65, List.of(cell), Map.of(region, new SurveyedTerrain.Tile(64, 65, starts, ends, cells, ground)));
    }
    private static FrontierV3MiningOpportunities published(Map<Region, SurveyedTerrain> surveys) {
        var reviews = new FrontierV3MiningOpportunities();
        reviews.publish(OPPORTUNITY.product(), STATE, RIGHTS, NO_FIELDS, surveys, Set.of(LOCAL, NEIGHBOR), 1000, Optional.of(OPPORTUNITY));
        return reviews;
    }
    private static Map<SubjectId, ResourceFieldLayout> fieldAt(int x) {
        var soil = SurfaceAnchor.at(x, 64, 0);
        return Map.of(new SubjectId("field:test"), new ResourceFieldLayout(1, 2, List.of(new ResourceFieldLayout.Cell(
                new ResourceFieldLayout.CellId(1), soil.support().offset(0, 1, 0), soil, soil)), List.of()));
    }
    @Test void unrelatedLandFieldsAndSurveysRetainTheSameProjectWithoutExtendingItsLifetime() {
        var local = terrain(LOCAL, "minecraft:stone"); var surveys = Map.of(LOCAL, local); var reviews = published(surveys);
        var remoteParcel = new SiteUseState.Area(new SubjectId("area:remote"), SiteUseState.Kind.EXTRACTION,
                new BlockVolume(new BlockPosition(100, 60, 100), new BlockPosition(120, 70, 120)), Set.of(PEER));
        var changedRights = RIGHTS.discover(remoteParcel, PEER).acquire(remoteParcel.id(), remoteParcel.kind(), PEER, 1);
        var changedSurveys = Map.of(LOCAL, terrain(LOCAL, "minecraft:stone"), REMOTE, terrain(REMOTE, "minecraft:dirt"));
        var result = reviews.read(STATE, changedRights, fieldAt(200), changedSurveys, 999);
        assertEquals(1, result.size()); assertSame(OPPORTUNITY, result.getFirst());
        assertFalse(reviews.expire(STATE, changedRights, fieldAt(200), changedSurveys, 999));
        assertTrue(reviews.read(STATE, changedRights, NO_FIELDS, changedSurveys, 1000).isEmpty(), "retention must not renew a quotation");
    }
    @Test void changedKnownRegionOrNewlyKnownCollisionNeighborRevokesTheForecast() {
        var surveys = Map.of(LOCAL, terrain(LOCAL, "minecraft:stone"));
        for (var changed : List.of(Map.of(LOCAL, terrain(LOCAL, "minecraft:dirt")), Map.<Region, SurveyedTerrain>of(),
                Map.of(LOCAL, surveys.get(LOCAL), NEIGHBOR, terrain(NEIGHBOR, "minecraft:stone")))) {
            var reviews = published(surveys);
            assertTrue(reviews.read(STATE, RIGHTS, NO_FIELDS, changed, 1).isEmpty());
            assertTrue(reviews.expire(STATE, RIGHTS, NO_FIELDS, changed, 1));
        }
    }
    @Test void competingRightsOrAFieldOnTheOpeningStillRevokeTheForecast() {
        var surveys = Map.of(LOCAL, terrain(LOCAL, "minecraft:stone")); var reviews = published(surveys);
        assertTrue(reviews.read(STATE, RIGHTS.acquire(AREA, SiteUseState.Kind.EXTRACTION, PEER, 0), NO_FIELDS, surveys, 1).isEmpty());
        assertTrue(reviews.read(STATE, RIGHTS, fieldAt(0), surveys, 1).isEmpty());
    }
    @Test void aNegativeSearchStillReopensWhenItsBroaderInputsChange() {
        var reviews = new FrontierV3MiningOpportunities(); Map<Region, SurveyedTerrain> surveys = Map.of();
        reviews.publish("minecraft:coal", STATE, RIGHTS, NO_FIELDS, surveys, Set.of(), 1000, Optional.empty());
        assertFalse(reviews.expire(STATE, RIGHTS, NO_FIELDS, surveys, 1));
        assertTrue(reviews.expire(STATE, RIGHTS.reviseSurvey(), NO_FIELDS, surveys, 1));
        reviews.publish("minecraft:coal", STATE, RIGHTS, NO_FIELDS, surveys, Set.of(), 1000, Optional.empty());
        assertTrue(reviews.expire(STATE, RIGHTS, NO_FIELDS, Map.of(REMOTE, terrain(REMOTE, "minecraft:stone")), 1));
    }
}
