package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.persistence.CultivationOwnerCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Saved-source race and before-exposure conflict tests, not native evidence. */
class CultivationSurfaceTest {
    private static final SubjectId SITE = new SubjectId("site:field"), HOME = new SubjectId("settlement:home");
    private static final ResourceFieldLayout.CellId A = new ResourceFieldLayout.CellId(1), B = new ResourceFieldLayout.CellId(2);
    private static CultivationOwnerState fixture() {
        var left = new SurfaceAnchor(new BlockPosition(-1, 63, -1)); var right = new SurfaceAnchor(new BlockPosition(0, 65, 0));
        var layout = new ResourceFieldLayout(1, 3, List.of(new ResourceFieldLayout.Cell(A, left.support().offset(0, 1, 0), left, left),
                new ResourceFieldLayout.Cell(B, right.support().offset(0, 1, 0), right, right)), List.of());
        var ground = new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false);
        var declaration = new ResourceSiteDeclaration(SITE, HOME, new SubjectId("structure:farm"), ResourceSiteKind.WHEAT_FIELD,
                new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED, Map.of(A, ground.soil(), B, ground.soil())));
        var fields = new ResourceSiteState(Map.of(), Map.of(), Map.of()).declare(declaration, ResourceFieldCycle.restore(SITE, layout, 1, Map.of(A, ground, B, ground)));
        var rightToWork = new SiteUseState.Grant(new SubjectId("land:field"), SiteUseState.Kind.CULTIVATION, HOME, 1);
        return new CultivationOwnerState(new CanonicalOwnerId(new WorldId("test:field-surface"), CanonicalOwnerId.Kind.CULTIVATION, HOME), 1, 1, fields,
                Map.of(new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, SITE), Set.of(rightToWork)), Optional.empty(), 0, 0, Map.of(), Map.of());
    }
    private static CultivationOwnerState event(CultivationOwnerState state, CultivationOwnerState.Change change) {
        return CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(CultivationOwnerCodec.event(CultivationOwnerCodec.event(change)).apply(state)));
    }
    @Test void firstLoadExcludesLateCaptureWithoutInventingSavedOrColdAuthority() {
        var initial = fixture(); var cycle = initial.fields().cycle(SITE); var column = ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(A));
        var capture = new CultivationOwnerState.SurfaceCaptured(initial.revision(), SITE, cycle.cellStates());
        assertThrows(IllegalArgumentException.class, () -> new CultivationOwnerState.SurfaceCaptured(initial.revision(), SITE, Map.of(A, cycle.cell(A))).apply(initial));
        var loading = event(initial, new CultivationOwnerState.SurfaceLoading(SITE, column));
        assertThrows(IllegalArgumentException.class, () -> capture.apply(loading), "a first read must invalidate an already queued no-load capture");
        assertFalse(loading.surfaces().get(SITE).permitsCold(cycle, A)); assertTrue(loading.surfaces().get(SITE).saved().isEmpty());
        var exposed = event(loading, new CultivationOwnerState.SurfacePresented(SITE, loading.surfaces().get(SITE), column, Map.of(), Set.of()));
        assertEquals(cycle, exposed.fields().cycle(SITE)); assertFalse(exposed.surfaces().get(SITE).cold());
        assertTrue(exposed.surfaces().get(SITE).loading().isEmpty());
        var saved = event(exposed, new CultivationOwnerState.SurfaceCaptured(exposed.revision(), SITE, cycle.cellStates()));
        assertTrue(saved.surfaces().get(SITE).permitsCold(cycle, A));
        assertThrows(IllegalArgumentException.class, () -> new CultivationOwnerState.CellObserved(cycle.target(A), cycle.cell(A),
                new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.OBSTRUCTED, ResourceFieldCycle.Crop.OBSTRUCTED, 0, false, false)).apply(saved));
    }
    @Test void partialLoadAndForeignCellCannotDiscardOrExposeAnotherColumnsPendingChange() {
        var initial = fixture(); var cycle = initial.fields().cycle(SITE);
        var saved = event(initial, new CultivationOwnerState.SurfaceCaptured(initial.revision(), SITE, cycle.cellStates()));
        var surface = saved.surfaces().get(SITE); var aColumn = ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(A)); var bColumn = ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(B));
        // Isolated canonical fixture: two paid COLD till operations await native projection.
        var tilled = cycle.tilled(A).tilled(B); surface = surface.changed(tilled, A, false).changed(tilled, B, false);
        var changed = new CultivationOwnerState(saved.owner(), saved.revision() + 1, saved.landRevision(), saved.fields().replace(saved.fields().site(SITE), tilled), saved.grants(),
                saved.pending(), saved.nextReviewTick(), saved.workSequence(), saved.jobs(), Map.of(SITE, surface));
        var loading = event(changed, new CultivationOwnerState.SurfaceLoading(SITE, aColumn)); var frozen = loading.surfaces().get(SITE);
        assertFalse(frozen.permitsCold(tilled, B), "one exposed column closes further whole-field COLD admission");
        assertThrows(IllegalArgumentException.class, () -> new CultivationOwnerState.SurfacePresented(SITE, frozen, aColumn, Map.of(), Set.of(B)).apply(loading));
        assertThrows(IllegalArgumentException.class, () -> new CultivationOwnerState.SurfacePresented(SITE, frozen, aColumn, Map.of(), Set.of()).apply(loading));
        var presentation = new CultivationOwnerState.SurfacePresented(SITE, frozen, aColumn, Map.of(), Set.of(A));
        var exposed = event(loading, presentation);
        assertEquals(ResourceFieldCycle.Soil.OBSTRUCTED, exposed.fields().cycle(SITE).cell(A).soil());
        assertEquals(tilled.cell(B), exposed.fields().cycle(SITE).cell(B)); assertEquals(Set.of(bColumn), exposed.surfaces().get(SITE).pending());
        assertFalse(exposed.surfaces().get(SITE).saved().containsKey(A)); assertFalse(exposed.surfaces().get(SITE).cold());
        assertThrows(IllegalArgumentException.class, () -> presentation.apply(exposed), "a stale projection cannot overwrite the next accepted source state");
        var raw = new HashMap<>(exposed.fields().cycle(SITE).cellStates());
        raw.put(B, cycle.cell(B)); // Actual disk still has the pre-COLD dirt.
        var recaptured = event(exposed, new CultivationOwnerState.SurfaceCaptured(exposed.revision(), SITE, raw));
        assertEquals(tilled.cell(B), recaptured.fields().cycle(SITE).cell(B), "recapture cannot mistake the saved preimage for loss of virtual work");
        assertEquals(Set.of(bColumn), recaptured.surfaces().get(SITE).pending()); assertTrue(recaptured.surfaces().get(SITE).permitsCold(recaptured.fields().cycle(SITE), B));
        var second = event(exposed, new CultivationOwnerState.SurfaceLoading(SITE, bColumn));
        var done = event(second, new CultivationOwnerState.SurfacePresented(SITE, second.surfaces().get(SITE), bColumn, Map.of(B, ResourceFieldPhysicalSurface.Condition.of(tilled.cell(B))), Set.of()));
        assertTrue(done.surfaces().get(SITE).pending().isEmpty()); assertTrue(done.surfaces().get(SITE).loading().isEmpty());
        assertEquals(ResourceFieldCycle.Soil.OBSTRUCTED, done.fields().cycle(SITE).cell(A).soil());
    }
    @Test void savedNativeGrowthIsImportedButCannotReplaceAnUnprojectedVirtualConsequence() {
        var initial = fixture(); var cycle = initial.fields().cycle(SITE).tilled(A).planted(A);
        var planted = new CultivationOwnerState(initial.owner(), initial.revision(), initial.landRevision(), initial.fields().replace(initial.fields().site(SITE), cycle),
                initial.grants(), initial.pending(), initial.nextReviewTick(), initial.workSequence(), initial.jobs(), Map.of());
        var captured = event(planted, new CultivationOwnerState.SurfaceCaptured(planted.revision(), SITE, cycle.cellStates()));
        var column = ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(A));
        var loading = event(captured, new CultivationOwnerState.SurfaceLoading(SITE, column));
        var grown = cycle.advanceGrowth(A).advanceGrowth(A); var actual = ResourceFieldPhysicalSurface.Condition.of(grown.cell(A));
        var exposed = event(loading, new CultivationOwnerState.SurfacePresented(SITE, loading.surfaces().get(SITE), column, Map.of(A, actual), Set.of()));
        assertEquals(grown.cell(A), exposed.fields().cycle(SITE).cell(A));
        assertEquals(cycle.target(A).generation(), exposed.fields().cycle(SITE).target(A).generation());
        assertEquals(actual, exposed.surfaces().get(SITE).saved().get(A));
        var virtual = cycle.advanceGrowth(A); var pending = captured.surfaces().get(SITE).changed(virtual, A, false).beginLoad(virtual, column);
        assertThrows(IllegalArgumentException.class, () -> pending.loaded(virtual, column, Map.of(A, actual), Set.of()),
                "native age cannot substitute for the exact preimage of an unprojected virtual change");
        var lost = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.ABSENT, 0);
        assertThrows(IllegalArgumentException.class, () -> loading.surfaces().get(SITE).loaded(cycle, column, Map.of(A, lost), Set.of()), "crop loss is not monotonic growth");
    }
}
