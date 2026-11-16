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
    private static final WorldId WORLD = new WorldId("test:owned-mine");
    private static final SubjectId HOME = new SubjectId("settlement:mine"), SITE = new SubjectId("mine:first"), AREA = new SubjectId("area:mine");
    private static final BlockExtraction.Block AIR = block("air"), CAVE_AIR = block("cave_air"), STONE = block("stone"), DIRT = block("dirt");
    private static final SurfaceAnchor ENTRANCE = new SurfaceAnchor(new BlockPosition(-1, 64, 0));
    private static final BlockPosition FIRST = new BlockPosition(0, 65, 0), ORE = new BlockPosition(0, 64, 0);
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
}
