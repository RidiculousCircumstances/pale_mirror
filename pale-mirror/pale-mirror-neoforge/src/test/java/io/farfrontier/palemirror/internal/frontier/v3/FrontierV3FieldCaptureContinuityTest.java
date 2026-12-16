package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** No native timing claim: concurrent owner changes must not starve a saved
 * field read, while a changed field/load must invalidate that same read. */
class FrontierV3FieldCaptureContinuityTest {
    private static final SubjectId HOME = new SubjectId("settlement:capture"), SITE = new SubjectId("site:capture"), OTHER = new SubjectId("site:other");
    private static final ResourceFieldLayout.CellId CELL = new ResourceFieldLayout.CellId(1);

    @Test void otherFieldAndOwnerTransitionsCannotRestartAnUnchangedFieldRead() {
        var initial = fixture(); var capture = new FrontierV3OwnedFieldSources.Capture(initial,SITE,ResourceFieldPhysicalSurface.chunkOf(initial.fields().cycle(SITE).layout().requireCell(CELL)));
        var other = initial.fields().cycle(OTHER).tilled(CELL);
        var current = copy(initial, initial.revision() + 100, initial.fields().replace(initial.fields().site(OTHER), other), initial.surfaces());
        assertTrue(capture.current(current), "unrelated owner revisions cannot repeatedly erase the bounded read cursor");
        var accepted = CultivationOwnerState.SurfaceCaptured.from(initial,SITE,ResourceFieldPhysicalSurface.chunkOf(initial.fields().cycle(SITE).layout().requireCell(CELL)),initial.fields().cycle(SITE).cellStates()).apply(current);
        assertTrue(accepted.surfaces().get(SITE).permitsCold(accepted.fields().cycle(SITE), CELL));
        assertEquals(other, accepted.fields().cycle(OTHER), "capture must preserve concurrently accepted work in another field");
        assertEquals(current.workSequence(), accepted.workSequence());
        assertDoesNotThrow(() -> CultivationOwnerState.SurfaceCaptured.from(initial,SITE,ResourceFieldPhysicalSurface.chunkOf(initial.fields().cycle(SITE).layout().requireCell(CELL)),
                initial.fields().cycle(SITE).cellStates()).apply(current),"a different field's publication cannot revoke this exact column predecessor");
    }

    @Test void changedTargetCellAndNativeLoadInvalidateTheRead() {
        var initial = fixture(); var capture = new FrontierV3OwnedFieldSources.Capture(initial,SITE,ResourceFieldPhysicalSurface.chunkOf(initial.fields().cycle(SITE).layout().requireCell(CELL)));
        var changed = initial.fields().cycle(SITE).tilled(CELL);
        assertFalse(capture.current(copy(initial, initial.revision() + 1, initial.fields().replace(initial.fields().site(SITE), changed), initial.surfaces())));
        var column = ResourceFieldPhysicalSurface.chunkOf(initial.fields().cycle(SITE).layout().requireCell(CELL));
        var loading = new CultivationOwnerState.SurfaceLoading(SITE, column).apply(initial);
        assertFalse(capture.current(loading), "a native loader changes this field's physical predecessor even with unchanged crop cells");
        var presented = new CultivationOwnerState.SurfacePresented(SITE, loading.surfaces().get(SITE), column, Map.of(), Set.of()).apply(loading);
        assertFalse(capture.current(presented), "a load that already finished still invalidates an older capture");
    }

    private static CultivationOwnerState fixture() {
        var fields = new ResourceSiteState(Map.of(), Map.of(), Map.of());
        var grants = new HashMap<SiteUseState.Operation, Set<SiteUseState.Grant>>();
        for (var site : List.of(SITE, OTHER)) {
            var point = SurfaceAnchor.at(site.equals(SITE) ? 0 : 32, 63, 0);
            var layout = new ResourceFieldLayout(1, 2, List.of(new ResourceFieldLayout.Cell(CELL, point.support().offset(0, 1, 0), point, point)), List.of());
            var ground = new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false);
            var declaration = new ResourceSiteDeclaration(site, HOME, new SubjectId("structure:farm"), ResourceSiteKind.WHEAT_FIELD,
                    new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED, Map.of(CELL, ground.soil())));
            fields = fields.declare(declaration, ResourceFieldCycle.restore(site, layout, 1, Map.of(CELL, ground)));
            grants.put(new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, site), Set.of(new SiteUseState.Grant(new SubjectId("land:" + site.value().replace(':', '-')), SiteUseState.Kind.CULTIVATION, HOME, 1)));
        }
        return new CultivationOwnerState(new CanonicalOwnerId(new WorldId("test:capture"), CanonicalOwnerId.Kind.CULTIVATION, HOME), 1, 1, fields,
                grants, Optional.empty(), 0, 0, Map.of(), Map.of(), 0, Map.of(), Map.of());
    }

    private static CultivationOwnerState copy(CultivationOwnerState state, long revision, ResourceSiteState fields, Map<SubjectId, CultivationSurface> surfaces) {
        return new CultivationOwnerState(state.owner(), revision, state.landRevision(), fields, state.grants(), state.pending(), state.nextReviewTick(), state.workSequence(), state.jobs(), surfaces, state.plantTick(),
            state.produced(), state.harvests());
    }
}
