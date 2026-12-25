package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExtractionOwnerCodec;
import io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Source-boundary counterexamples; arranged depletion here is not evidence of
 * worker scheduling, native mining, loot or economic tool acquisition. */
class ExtractionOwnerSourceTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
    private static final WorldId WORLD = new WorldId("test:owned-mine");
    private static final SubjectId HOME = new SubjectId("settlement:mine"), SITE = new SubjectId("mine:first"), AREA = new SubjectId("area:mine");
    private static final BlockExtraction.Block AIR = block("air"), CAVE_AIR = block("cave_air"), STONE = block("stone"), DIRT = block("dirt");
    private static final SurfaceAnchor ENTRANCE = new SurfaceAnchor(new BlockPosition(-1, 64, 0));
    private static final BlockPosition FIRST = new BlockPosition(0, 65, 0), ORE = new BlockPosition(0, 64, 0);
    private static List<ExactItemStack> miningTools() {
        return List.of("minecraft:stone_pickaxe", "minecraft:stone_shovel").stream().map(kind -> {
            var tool = RULES.tools().require(kind);
            return new ExactItemStack(new SubjectId("tool:" + kind.substring(kind.indexOf(':') + 1)), HOME, kind, 1,
                    new InventoryCustody.ContainerSlot(new SubjectId("container:tools"), 0), new ItemCondition(tool.durability(), 0));
        }).toList();
    }
    private static BlockExtraction.Block block(String kind) { return new BlockExtraction.Block("minecraft:" + kind, Map.of()); }
    private static ExtractionSite site() {
        var shovel = new ToolRequirement(ToolAbilities.DIG, 0, 1); var pick = new ToolRequirement(ToolAbilities.MINE, 1, 1);
        var cover = new BlockExtraction.Definition("test:dirt", DIRT, AIR, shovel, "minecraft:blocks/dirt", List.of(new BlockExtraction.Output("minecraft:dirt", 1)));
        var ore = new BlockExtraction.Definition("test:iron", block("iron_ore"), AIR, pick, "minecraft:blocks/iron_ore", List.of(new BlockExtraction.Output("minecraft:raw_iron", 1)));
        var layout = ExtractionLayout.surveyed(List.of(new ExtractionLayout.Cell(1, FIRST, ENTRANCE, cover, Set.of()), new ExtractionLayout.Cell(2, ORE, ENTRANCE, ore, Set.of(1L))),
                List.of(ENTRANCE), ENTRANCE, Map.of(ENTRANCE.support(), STONE));
        var target = new NativeMineralTarget(AREA, ore.id(), ORE, FacilityFacing.WEST, ENTRANCE);
        return new ExtractionSite(SITE, HOME, layout, Set.of(), new ExtractionOrigin.Surveyed(WorldTerrainSurvey.Producer.NATIVE_GENERATOR, WORLD, "a".repeat(64), target));
    }
    private static ExtractionOwnerState.Pending proposal() {
        var area = new SiteUseState.Area(AREA, SiteUseState.Kind.EXTRACTION, new BlockVolume(new BlockPosition(-16, 60, 0), new BlockPosition(15, 80, 15)), Set.of(HOME));
        return new ExtractionOwnerState.Pending(site(), new SiteUseState.Operation(SiteUseState.Kind.EXTRACTION, SITE), Map.of(AREA, area));
    }
    private static ExtractionOwnerState apply(ExtractionOwnerState state, ExtractionOwnerState.Change event) {
        var recovered = ExtractionOwnerCodec.event(ExtractionOwnerCodec.event(event)); assertEquals(event, recovered);
        var next = recovered.apply(state); assertEquals(next, ExtractionOwnerCodec.snapshot(ExtractionOwnerCodec.snapshot(next))); return next;
    }
    private static ExtractionOwnerState admitted() {
        var proposal = proposal(); var owner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.EXTRACTION, HOME);
        var land = new LandUseOwnerState(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.LAND_USE, new SubjectId("world:land")), new SiteUseState(0, proposal.areas(), Map.of()));
        var offered = apply(ExtractionOwnerState.fresh(owner), new ExtractionOwnerState.Offered(0, proposal, 20));
        land = proposal.request().apply(land);
        return apply(offered, new ExtractionOwnerState.LandAnswered(proposal, land.rights().operations().get(proposal.operation()), 20));
    }
    private static Map<BlockPosition, BlockExtraction.Block> observed(ExtractionDeposit deposit) {
        var result = new HashMap<BlockPosition, BlockExtraction.Block>();
        for (var point : MiningSurface.footprint(deposit)) result.put(point, CAVE_AIR);
        ExtractionWorksiteBlocks.declared(deposit).forEach(value -> result.put(value.position(), value.block())); return result;
    }
    @Test void newRemoteFieldDoesNotCancelAnOpeningButItsSurfaceAndIrrigationColumnsRemainProtected() {
        var layout = site().layout(); var soil = new SurfaceAnchor(new BlockPosition(32, 80, 0));
        var cell = new ResourceFieldLayout.Cell(new ResourceFieldLayout.CellId(1), soil.support().offset(0, 1, 0), soil, soil);
        var remote = new ResourceFieldLayout(1, 2, List.of(cell), List.of());
        assertTrue(NativeMiningBlueprint.avoidsFields(layout, List.of(remote)), "another field cannot cancel an unrelated surveyed face");
        var aboveOre = new SurfaceAnchor(new BlockPosition(ORE.x(), 80, ORE.z()));
        var intruding = new ResourceFieldLayout(1, 2, List.of(new ResourceFieldLayout.Cell(new ResourceFieldLayout.CellId(1),
                aboveOre.support().offset(0, 1, 0), aboveOre, soil)), List.of());
        assertFalse(NativeMiningBlueprint.avoidsFields(layout, List.of(remote, intruding)), "an underground ore source cannot bypass protected field columns");
        var irrigationAtEntrance = new ResourceFieldLayout(2, 2, List.of(cell), List.of(ENTRANCE.support().offset(0, 16, 0)));
        assertFalse(NativeMiningBlueprint.avoidsFields(layout, List.of(irrigationAtEntrance)), "access substrate is protected even without a crop directly above it");
    }
    @Test void preparedNewFaceSurvivesOtherSourceProgressButNotChangedDeclarationsOrPendingAdmission() {
        var state = admitted(); var basis = state.sourceDeclarations(); long preparedRevision = state.revision();
        var original = state.sources().get(SITE);
        state = apply(state, new ExtractionOwnerState.SourceCaptured(original, observed(original.deposit()), Set.of()));
        var captured = state.sources().get(SITE); var deposit = captured.deposit().extracted(1, 1, "test:other-face-cut");
        var depleted = captured.changed(deposit, captured.surface().orElseThrow().extracted(deposit, 1, false));
        state = new ExtractionOwnerState(state.owner(), state.revision() + 1, Map.of(SITE, depleted), Optional.empty(), 20, 0, Map.of());
        assertNotEquals(original, state.sources().get(SITE));
        assertEquals(basis, state.sourceDeclarations());

        var nextId = new SubjectId("mine:second"); var nextAreaId = new SubjectId("area:second");
        var prior = site(); var entrance = new SurfaceAnchor(ENTRANCE.support().offset(32, 0, 0));
        var cells = prior.layout().cells().stream().map(cell -> new ExtractionLayout.Cell(cell.id(), cell.source().offset(32, 0, 0),
                new SurfaceAnchor(cell.workstation().support().offset(32, 0, 0)), cell.definition(), cell.prerequisites())).toList();
        var layout = ExtractionLayout.surveyed(cells, List.of(entrance), entrance, Map.of(entrance.support(), STONE));
        var target = new NativeMineralTarget(nextAreaId, "test:iron", ORE.offset(32, 0, 0), FacilityFacing.WEST, entrance);
        var nextSite = new ExtractionSite(nextId, HOME, layout, Set.of(),
                new ExtractionOrigin.Surveyed(WorldTerrainSurvey.Producer.NATIVE_GENERATOR, WORLD, "a".repeat(64), target));
        var area = new SiteUseState.Area(nextAreaId, SiteUseState.Kind.EXTRACTION,
                new BlockVolume(new BlockPosition(16, 60, 0), new BlockPosition(47, 80, 15)), Set.of(HOME));
        var proposal = new ExtractionOwnerState.Pending(nextSite, new SiteUseState.Operation(SiteUseState.Kind.EXTRACTION, nextId), Map.of(nextAreaId, area));
        var progressed = state;
        assertThrows(IllegalArgumentException.class, () -> new ExtractionOwnerState.Offered(preparedRevision, proposal, 40).apply(progressed), "old global revision rejects unrelated work");
        var event = state.offer(basis, proposal, 40);
        assertEquals(state.revision(), event.expectedRevision(), "the actor stamps the event after checking relevant dependencies");
        var offered = apply(state, event);
        assertThrows(IllegalArgumentException.class, () -> offered.offer(basis, proposal, 40), "one pending admission cannot be overtaken");
        var accepted = apply(offered, new ExtractionOwnerState.LandAnswered(proposal, Set.of(new SiteUseState.Grant(nextAreaId, SiteUseState.Kind.EXTRACTION, HOME, 2)), 40));
        assertEquals(depleted, accepted.sources().get(SITE), "admitting a new face must preserve previous depletion");
        assertThrows(IllegalArgumentException.class, () -> accepted.offer(basis, proposal, 40), "new source declarations invalidate the prepared basis");
        assertThrows(IllegalArgumentException.class, () -> accepted.offer(accepted.sourceDeclarations(), proposal, 40), "current basis does not permit duplicate source identity");
    }
    @Test void workerSelectionFollowsTheNeededProductWithoutSkippingItsClearingPrerequisites() {
        var state = admitted();
        var faces = OwnedMiningWork.candidates(RULES, state, Map.of("minecraft:raw_iron", 1L), cell -> 0, miningTools());
        assertEquals(List.of(1L), faces.stream().map(value -> value.cell().id()).toList());
        assertEquals("minecraft:dirt", faces.getFirst().cell().definition().coldOutput().getFirst().itemKind(), "ore demand must permit its prerequisite clearing");
        assertTrue(OwnedMiningWork.candidates(RULES, state, Map.of("minecraft:coal", 1L), cell -> 0, miningTools()).isEmpty(), "an unrelated shortage cannot order clearing at this iron source");
        assertTrue(OwnedMiningWork.candidates(RULES, state, Map.of("minecraft:raw_iron", 0L), cell -> 0, miningTools()).isEmpty(), "covered demand cannot admit another job");
        var source = state.sources().get(SITE);
        state = apply(state, new ExtractionOwnerState.SourceCaptured(source, observed(source.deposit()), Set.of(ORE)));
        assertTrue(OwnedMiningWork.candidates(RULES, state, Map.of("minecraft:raw_iron", 1L), cell -> 0, miningTools()).isEmpty(), "a lost ore cannot justify mining its leftover cover");
        assertTrue(state.jobs().isEmpty(), "selection cannot create assignments or extracted resources");
    }
    @Test void grassGrowthCannotPermanentlySealAnUnextractedOrePrerequisiteOrReviveADepletedCell() {
        var rules = FrontierRulesets.marketQuarryGraybox().extraction();
        var grass = new BlockExtraction.Block("minecraft:grass_block", Map.of("snowy", "false"));
        var state = admitted(); var source = state.sources().get(SITE); var image = observed(source.deposit()); image.put(FIRST, grass);
        state = apply(state, new ExtractionOwnerState.SourceCaptured(source, image, Set.of())); source = state.sources().get(SITE);
        assertTrue(OwnedMiningWork.candidates(RULES, state, Map.of("minecraft:raw_iron", 1L), cell -> 0, miningTools()).isEmpty());
        var change = ExtractionOwnerState.reclassifySoil(source, rules).orElseThrow();
        var originalOre = source.deposit().cells().get(2L);
        state = apply(state, change); var updated = state.sources().get(SITE);
        assertEquals(originalOre, updated.deposit().cells().get(2L));
        assertEquals(source.operation(), updated.operation()); assertEquals(source.grants(), updated.grants());
        assertEquals(source.deposit().site().origin(), updated.deposit().site().origin());
        assertEquals(List.of(1L), OwnedMiningWork.candidates(RULES, state, Map.of("minecraft:raw_iron", 1L), cell -> 0, miningTools()).stream().map(value -> value.cell().id()).toList());
        assertEquals(grass, updated.deposit().site().layout().require(1).definition().before());
        assertFalse(updated.surface().orElseThrow().permitsCold(updated.deposit()), "reclassification is not a fresh complete native predecessor");
        var current = state;
        assertThrows(IllegalArgumentException.class, () -> change.apply(current), "the old source cannot reclassify a later generation twice");
        var cut = updated.deposit().extracted(1, updated.deposit().cells().get(1L).revision(), "test:actual-soil-cut");
        assertEquals(List.of(2L), cut.available(Set.of()).stream().map(ExtractionLayout.Cell::id).toList(), "the ore opens only after ordinary extraction");
        var refilled = cut.observe(1, cut.cells().get(1L).revision(), DIRT);
        var replacement = new ExtractionOwnerState.Source(refilled, updated.operation(), updated.areas(), updated.grants(), Optional.empty());
        assertTrue(ExtractionOwnerState.reclassifySoil(replacement, rules).isEmpty(), "even a soil variant cannot revive previously extracted output");
        var foreign = source.deposit().observe(1, source.deposit().cells().get(1L).revision(), block("diamond_ore"));
        assertTrue(ExtractionOwnerState.reclassifySoil(new ExtractionOwnerState.Source(foreign, source.operation(), source.areas(), source.grants(), Optional.empty()), rules).isEmpty());
    }
    @Test void landAndSourceIdentityCannotBeCompletedFromCoordinatesOrAHistoricalOffer() {
        var accepted = admitted(); var proposal = proposal();
        assertThrows(IllegalArgumentException.class, () -> new ExtractionOwnerState.Offered(accepted.revision(), proposal, 30).apply(accepted));
        var noClearance = new SiteUseState.Area(AREA, SiteUseState.Kind.EXTRACTION, new BlockVolume(new BlockPosition(0, 60, 0), new BlockPosition(15, 80, 15)), Set.of(HOME));
        assertThrows(IllegalArgumentException.class, () -> new ExtractionOwnerState.Pending(site(), proposal.operation(), Map.of(AREA, noClearance)));
        assertThrows(IllegalArgumentException.class, () -> new ExtractionOwnerState.Pending(site(), new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, SITE), proposal.areas()));
        var otherWorld = ExtractionOwnerState.fresh(new CanonicalOwnerId(new WorldId("test:other"), CanonicalOwnerId.Kind.EXTRACTION, HOME));
        assertThrows(IllegalArgumentException.class, () -> new ExtractionOwnerState.Offered(0, proposal, 20).apply(otherWorld));
    }
    @Test void coldCutAndChunkExposureRetainExactPredecessorsAndDoNotNormalizeAir() {
        var state = admitted(); var original = state.sources().get(SITE); var observed = observed(original.deposit());
        state = apply(state, new ExtractionOwnerState.SourceCaptured(original, observed, Set.of())); var captured = state.sources().get(SITE);
        assertEquals(List.of(1L), captured.deposit().available(Set.of()).stream().map(ExtractionLayout.Cell::id).toList());
        var surface = captured.surface().orElseThrow(); assertTrue(surface.permitsCold(captured.deposit()));
        var cut = captured.deposit().extracted(1, 1, "test:arranged-cut");
        var coldCut = captured.changed(cut, surface.extracted(cut, 1, false));
        assertEquals(DIRT, coldCut.surface().orElseThrow().saved().get(FIRST), "virtual work retains the exact native predecessor");
        assertEquals(List.of(2L), cut.available(Set.of()).stream().map(ExtractionLayout.Cell::id).toList());
        var recaptured = MiningSurface.capture(cut, coldCut.surface(), observed, Set.of());
        assertEquals(cut, recaptured.deposit(), "an unpresented cut cannot become a new source on capture");
        state = new ExtractionOwnerState(state.owner(), state.revision() + 1, Map.of(SITE, coldCut), Optional.empty(), 20, 0, Map.of());
        var region = new ExtractionRegion(SITE, 0, 0); state = apply(state, new ExtractionOwnerState.SourceLoading(coldCut, region)); var frozen = state.sources().get(SITE);
        assertFalse(frozen.surface().orElseThrow().permitsCold(cut));
        var presented = new HashMap<BlockPosition, BlockExtraction.Block>(); frozen.surface().orElseThrow().saved().keySet().stream().filter(region::contains)
                .forEach(point -> presented.put(point, frozen.surface().orElseThrow().desired(cut, point).orElseThrow()));
        state = apply(state, new ExtractionOwnerState.SourcePresented(frozen, region, presented, Map.of()));
        var shown = state.sources().get(SITE); assertEquals(AIR, shown.surface().orElseThrow().saved().get(FIRST));
        assertEquals(CAVE_AIR, shown.surface().orElseThrow().desired(cut, ENTRANCE.support().offset(0, 2, 0)).orElseThrow());
        var current = state;
        assertThrows(IllegalArgumentException.class, () -> new ExtractionOwnerState.SourceCaptured(original, observed, Set.of()).apply(current));
    }
    @Test void foreignSourcesNeverProduceCreditAndPartialImagesNeverInventAbsence() {
        var state = admitted(); var source = state.sources().get(SITE); var image = observed(source.deposit());
        var missing = new HashMap<>(image); missing.remove(ORE); var initial = state;
        assertThrows(IllegalArgumentException.class, () -> new ExtractionOwnerState.SourceCaptured(source, missing, Set.of()).apply(initial));
        state = apply(state, new ExtractionOwnerState.SourceCaptured(source, image, Set.of(ORE)));
        var withdrawn = state.sources().get(SITE);
        assertEquals(ExtractionDeposit.Disposition.EXTERNALLY_CHANGED, withdrawn.deposit().cells().get(2L).disposition());
        assertTrue(withdrawn.deposit().cells().get(2L).extractionOperation().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> withdrawn.deposit().extracted(2, withdrawn.deposit().cells().get(2L).revision(), "test:forged-credit"));
        var next = apply(state, new ExtractionOwnerState.SourceCaptured(withdrawn, image, Set.of()));
        assertEquals(ExtractionDeposit.Disposition.EXTERNALLY_CHANGED, next.sources().get(SITE).deposit().cells().get(2L).disposition());
    }
    @Test void anotherFacePreservesDepletionAndVirtualPredecessorsInsteadOfReissuingASite() {
        var state = admitted(); var original = state.sources().get(SITE); var observed = observed(original.deposit());
        state = apply(state, new ExtractionOwnerState.SourceCaptured(original, observed, Set.of())); var source = state.sources().get(SITE);
        var cut = source.deposit().extracted(1, 1, "test:arranged-cover").extracted(2, 1, "test:arranged-ore");
        var predecessor = source.changed(cut, source.surface().orElseThrow().extracted(cut, 1, false).extracted(cut, 2, false));
        state = new ExtractionOwnerState(state.owner(), state.revision() + 1, Map.of(SITE, predecessor), Optional.empty(), 20, 0, Map.of());
        var station = new SurfaceAnchor(new BlockPosition(15, 64, 0)); var old = source.deposit().site().layout();
        var addition = ExtractionLayout.surveyed(List.of(new ExtractionLayout.Cell(1, new BlockPosition(16, 65, 0), station, old.require(1).definition(), Set.of()),
                new ExtractionLayout.Cell(2, new BlockPosition(16, 64, 0), station, old.require(2).definition(), Set.of(1L))), List.of(station), station, Map.of(station.support(), STONE));
        var layout = NativeMiningBlueprint.append(old, addition); var newAreaId = new SubjectId("area:next-face");
        var nextArea = new SiteUseState.Area(newAreaId, SiteUseState.Kind.EXTRACTION, new BlockVolume(new BlockPosition(16, 60, 0), new BlockPosition(31, 80, 15)), Set.of(HOME));
        var areas = new HashMap<>(predecessor.areas()); areas.put(newAreaId, nextArea);
        var site = new ExtractionSite(SITE, HOME, layout, Set.of(), predecessor.deposit().site().origin());
        var proposed = new ExtractionOwnerState.Pending(site, predecessor.operation(), areas, Optional.of(predecessor));
        var beforeCatalogue = ProductionSourceCatalog.read(Optional.empty(), Optional.empty(), Optional.of(state), List.of());
        var opportunityCatalogue = new ProductionSourceCatalog(Map.of(), Map.of(), Map.of(), Map.of("next-face",
                new ProductionSourceCatalog.Opportunity(site, proposed.operation(), areas)));
        var sourceUse = new ProductionSourceCatalog.SourceUse(Set.of(), false, true, Set.of("next-face"));
        var stalePredecessor = apply(state, new ExtractionOwnerState.SourceCaptured(predecessor, observed, Set.of()));
        var declarationBasis = state.sourceDeclarations();
        assertThrows(IllegalArgumentException.class, () -> stalePredecessor.offer(declarationBasis, proposed, 40), "extension still depends on its exact predecessor");
        state = apply(state, state.offer(declarationBasis, proposed, 40));
        var grants = new HashSet<>(predecessor.grants()); grants.add(new SiteUseState.Grant(newAreaId, SiteUseState.Kind.EXTRACTION, HOME, 3));
        state = apply(state, new ExtractionOwnerState.LandAnswered(proposed, grants, 40)); var extended = state.sources().get(SITE);
        var admittedCatalogue = ProductionSourceCatalog.read(Optional.empty(), Optional.empty(), Optional.of(state), List.of());
        assertTrue(beforeCatalogue.retainedBy(admittedCatalogue, sourceUse), "adding a face preserves the previous executable declaration");
        assertTrue(opportunityCatalogue.retainedBy(admittedCatalogue, sourceUse), "admission fulfils the selected opportunity instead of revoking it");
        assertFalse(opportunityCatalogue.retainedBy(beforeCatalogue, sourceUse), "the old face alone does not admit the new project");
        assertFalse(admittedCatalogue.retainedBy(beforeCatalogue, sourceUse), "removing declared cuts remains a real invalidation");
        var noRights = new ProductionSourceCatalog(Map.of(), Map.of(), Map.of(SITE,
                new ProductionSourceCatalog.Mine(site, proposed.operation(), areas, Set.of())), Map.of());
        assertFalse(beforeCatalogue.retainedBy(noRights, sourceUse));
        assertFalse(opportunityCatalogue.retainedBy(noRights, sourceUse), "a matching blueprint without admitted rights is not a supply source");
        assertEquals(1, state.sources().size()); assertEquals(4, extended.deposit().cells().size());
        assertEquals(cut.cells().get(1L), extended.deposit().cells().get(1L)); assertEquals(cut.cells().get(2L), extended.deposit().cells().get(2L));
        assertEquals(List.of(3L), extended.deposit().available(Set.of()).stream().map(ExtractionLayout.Cell::id).toList());
        assertEquals(predecessor.surface().orElseThrow().saved(), extended.surface().orElseThrow().saved());
        assertFalse(extended.surface().orElseThrow().permitsCold(extended.deposit()), "new blocks have no saved predecessor yet");
        assertTrue(MiningSurface.regions(extended.deposit()).contains(new ExtractionRegion(SITE, 1, 0)), "extension owns the new source column");
        var nativeImage = observed(extended.deposit()); nativeImage.put(FIRST, DIRT); nativeImage.put(ORE, block("iron_ore"));
        state = apply(state, new ExtractionOwnerState.SourceCaptured(extended, nativeImage, Set.of()));
        var captured = state.sources().get(SITE); assertTrue(captured.surface().orElseThrow().permitsCold(captured.deposit()));
        assertEquals(cut.cells().get(2L), captured.deposit().cells().get(2L), "an old unpresented cut still cannot regenerate ore");
    }

}
