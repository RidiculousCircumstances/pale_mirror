package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LandUseOwnerTest {
    @Test void observedTerritorySurvivesRecoveryBeforeIndependentExclusiveAdmission() {
        var world = new WorldId("test:survey");
        var first = new SubjectId("settlement:one");
        var second = new SubjectId("settlement:two");
        var id = new SubjectId("natural:scouted-forest");
        var kind = SiteUseState.Kind.FORESTRY;
        var ground = new BlockVolume(new BlockPosition(320, -64, 320), new BlockPosition(335, 319, 335));
        var initial = new LandUseOwnerState(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.LAND_USE, new SubjectId("world:land")),
                new SiteUseState(0, Map.of(), Map.of()));
        var discovered = new LandUseOwnerState.Discover(first, new SiteUseState.Area(id, kind, ground, Set.of(first)));
        var surveyed = LandUseOwnerCodec.discovery(LandUseOwnerCodec.discovery(discovered)).apply(initial);
        var resumed = LandUseOwnerCodec.snapshot(LandUseOwnerCodec.snapshot(surveyed));
        assertSame(resumed, discovered.apply(resumed));
        assertTrue(resumed.rights().grants().isEmpty());
        var other = new LandUseOwnerState.Discover(second, new SiteUseState.Area(id, kind, ground, Set.of(second)));
        var operation = new SiteUseState.Operation(kind, id);
        var admitted = new LandUseOwnerState.Admit(first, Map.of(operation, Set.of(id))).apply(resumed);
        assertThrows(IllegalArgumentException.class, () -> other.apply(admitted));
        assertTrue(admitted.rights().permits(operation, first, new BlockPosition(321, 70, 321)));
        assertFalse(admitted.rights().permits(operation, second, new BlockPosition(321, 70, 321)));
    }
    @Test void sharedLandRemainsExclusiveAndIdempotentAcrossRecoveryAndUnrelatedAdmissions() {
        var world = new WorldId("test:land-ownership"); var first = new SubjectId("settlement:one"); var second = new SubjectId("settlement:two");
        var a = new SubjectId("land:a"); var b = new SubjectId("land:b"); var kind = SiteUseState.Kind.CULTIVATION;
        var bounds = new BlockVolume(new BlockPosition(0, 60, 0), new BlockPosition(31, 90, 31));
        var state = new LandUseOwnerState(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.LAND_USE, new SubjectId("world:land")),
                new SiteUseState(0, Map.of(a, new SiteUseState.Area(a, kind, bounds, Set.of(first, second)),
                        b, new SiteUseState.Area(b, kind, bounds, Set.of(first, second))), Map.of()));
        var operation = new SiteUseState.Operation(kind, new SubjectId("site:first"));
        var request = new LandUseOwnerState.Admit(first, Map.of(operation, Set.of(a)));
        state = LandUseOwnerCodec.snapshot(LandUseOwnerCodec.snapshot(LandUseOwnerCodec.change(LandUseOwnerCodec.event(request)).apply(state)));
        var granted = state.rights().operations().get(operation);
        assertSame(state, request.apply(state), "a lost reply resumes the same nominal admission without another generation");
        var competitor = new LandUseOwnerState.Admit(second, Map.of(new SiteUseState.Operation(kind, new SubjectId("site:competitor")), Set.of(a)));
        var recovered = state; assertThrows(IllegalArgumentException.class, () -> competitor.apply(recovered));
        state = new LandUseOwnerState.Admit(second, Map.of(new SiteUseState.Operation(kind, new SubjectId("site:other")), Set.of(b))).apply(state);
        assertEquals(granted, state.rights().operations().get(operation)); assertSame(state, request.apply(state), "another owner's land revision cannot revoke this completed admission");
        assertTrue(state.rights().permits(operation, first, new BlockPosition(2, 70, 2)));
        assertFalse(state.rights().permits(operation, second, new BlockPosition(2, 70, 2)));
    }
    @Test void unfinishedFieldAdmissionRecoversWithoutGrantingFreeSoilWorkOrCrops() {
        var world = new WorldId("test:field-land-recovery"); var home = new SubjectId("settlement:one");
        var registration = new WorldRegistration(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:root")), UUID.randomUUID(), 140, "a".repeat(64));
        var initial = CultivationOwnerState.fresh(registration, home); var field = new SubjectId("site:field"); var area = new SubjectId("land:field");
        var bounds = new BlockVolume(new BlockPosition(0, 60, 0), new BlockPosition(31, 90, 31));
        var land = new LandUseOwnerState(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.LAND_USE, new SubjectId("world:land")),
                new SiteUseState(0, Map.of(area, new SiteUseState.Area(area, SiteUseState.Kind.CULTIVATION, bounds, Set.of(home))), Map.of()));
        var cells = new ArrayList<ResourceFieldLayout.Cell>(); var soil = new LinkedHashMap<ResourceFieldLayout.CellId, ResourceFieldCycle.Soil>();
        var conditions = new LinkedHashMap<ResourceFieldLayout.CellId, ResourceFieldCycle.CellState>();
        for (int i = 1; i <= 3; i++) {
            var id = new ResourceFieldLayout.CellId(i); var support = new SurfaceAnchor(new BlockPosition(i, 64, 1));
            cells.add(new ResourceFieldLayout.Cell(id, support.support().offset(0, 1, 0), support, support));
            soil.put(id, ResourceFieldCycle.Soil.DIRT); conditions.put(id, new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false));
        }
        var layout = new ResourceFieldLayout(1, 4, cells, List.of());
        var bare = initial.fields().declare(new ResourceSiteDeclaration(field, home, new SubjectId("structure:farm"), ResourceSiteKind.WHEAT_FIELD,
                new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED, soil)), ResourceFieldCycle.restore(field, layout, 1, conditions));
        var request = new LandUseOwnerState.Admit(home, Map.of(new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, field), Set.of(area)));
        var pending = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(CultivationOwnerCodec.event(CultivationOwnerCodec.event(initial.propose(initial.fields(), bare, request, 100))).apply(initial)));
        assertTrue(pending.fields().declarations().isEmpty(), "proposed soil does not own land while the shared authority has not replied");
        assertThrows(IllegalArgumentException.class, () -> pending.landAnswered(true, land));
        var admitted = pending.landAnswered(true, request.apply(land)).apply(pending);
        admitted = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(admitted));
        assertTrue(admitted.pending().isEmpty()); assertEquals(3, admitted.fields().cycle(field).layout().cells().size());
        assertTrue(admitted.fields().cycle(field).cellStates().values().stream().allMatch(cell -> cell.crop() == ResourceFieldCycle.Crop.ABSENT
                && cell.soil() == ResourceFieldCycle.Soil.DIRT && !cell.accounted() && !cell.yielded()), "land admission performs no tilling, sowing or harvesting");
    }

    @Test void delayedLandAdvicePreservesNewerSoilAndPlantGenerations() {
        var home = new SubjectId("settlement:one"); var field = new SubjectId("site:field"); var area = new SubjectId("land:field");
        var world = new WorldId("test:land-and-biology"); var cell = new ResourceFieldLayout.CellId(1);
        var support = new SurfaceAnchor(new BlockPosition(1, 64, 1));
        var layout = new ResourceFieldLayout(1, 2, List.of(new ResourceFieldLayout.Cell(cell, support.support().offset(0, 1, 0), support, support)), List.of());
        var declaration = new ResourceSiteDeclaration(field, home, new SubjectId("structure:farm"), ResourceSiteKind.WHEAT_FIELD,
                new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED, Map.of(cell, ResourceFieldCycle.Soil.DIRT)));
        var bare = new ResourceSiteState(Map.of(), Map.of(), Map.of()).declare(declaration, ResourceFieldCycle.restore(field, layout, 1,
                Map.of(cell, new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false))));
        var operation = new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, field);
        var land = new LandUseOwnerState(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.LAND_USE, new SubjectId("world:land")),
                new SiteUseState(0, Map.of(area, new SiteUseState.Area(area, operation.kind(),
                        new BlockVolume(new BlockPosition(0, 60, 0), new BlockPosition(31, 90, 31)), Set.of(home))), Map.of()));
        var request = new LandUseOwnerState.Admit(home, Map.of(operation, Set.of(area))); land = request.apply(land);
        var owner = new CultivationOwnerState(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.CULTIVATION, home), 1, 1,
                bare, Map.of(operation, land.rights().operations().get(operation)), Optional.empty(), 0, 0, Map.of(), Map.of(), 0, Map.of(), Map.of());
        var selected = bare.planSowing(field, Set.of());
        // A real later cell consequence is represented here as an isolated owner fixture.
        var tilled = bare.replace(bare.site(field), bare.cycle(field).tilled(cell));
        var progressed = new CultivationOwnerState(owner.owner(), 2, owner.landRevision(), tilled, owner.grants(), Optional.empty(), 0, 0, Map.of(), Map.of(), 0, owner.produced(), owner.harvests());
        var chosen = progressed.select(bare, selected, 100).apply(progressed);
        assertEquals(tilled.cycle(field).cell(cell), chosen.fields().cycle(field).cell(cell));
        assertEquals(tilled.cycle(field).generation(cell), chosen.fields().cycle(field).generation(cell));
        assertEquals(Set.of(), chosen.fields().cycle(field).sowing().cells());
        assertThrows(IllegalArgumentException.class, () -> chosen.select(bare, bare, 100), "newer sowing invalidates the old land decision");
        var pending = progressed.propose(bare, selected, request, 100).apply(progressed);
        var planted = pending.fields().replace(pending.fields().site(field), pending.fields().cycle(field).planted(cell));
        pending = new CultivationOwnerState(pending.owner(), pending.revision() + 1, pending.landRevision(), planted, pending.grants(), pending.pending(), pending.nextReviewTick(), pending.workSequence(), pending.jobs(),
            pending.surfaces(), 0, pending.produced(), pending.harvests());
        pending = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(pending));
        var answered = pending.landAnswered(true, land).apply(pending);
        assertEquals(planted.cycle(field).cell(cell), answered.fields().cycle(field).cell(cell));
        assertEquals(planted.cycle(field).generation(cell), answered.fields().cycle(field).generation(cell));
    }

}
