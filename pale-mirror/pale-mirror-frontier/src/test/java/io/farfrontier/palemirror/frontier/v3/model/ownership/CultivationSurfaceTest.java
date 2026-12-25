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
    @Test void extendingAFieldPreservesItsPreviousSupplyButRewritingItsCellsDoesNot() {
        var original=ProductionSourceCatalog.read(Optional.of(fixture()),Optional.empty(),Optional.empty(),List.of());
        var field=original.fields().get(SITE);var layout=field.layout();var old=layout.cells().getLast();
        var id=new ResourceFieldLayout.CellId(layout.nextCellId());var soil=SurfaceAnchor.at(old.soil().x()+32,old.soil().y(),old.soil().z());
        var added=new ResourceFieldLayout.Cell(id,soil.support().offset(0,1,0),soil,soil);
        var extended=layout.extend(List.of(added),id.value()+1,Map.of(id,ResourceFieldCycle.Soil.GRASS));
        var use=new ProductionSourceCatalog.SourceUse(Set.of(ResourceSiteKind.WHEAT_FIELD),false,false,Set.of());
        var grown=new ProductionSourceCatalog(Map.of(SITE,new ProductionSourceCatalog.Field(field.declaration(),extended,field.rights(),true)),Map.of(),Map.of(),Map.of());
        assertTrue(original.retainedBy(grown,use),"adding workable land cannot discard a feasible existing supply plan");
        var rewritten=new ResourceFieldLayout(extended.revision(),extended.nextCellId(),List.of(added),List.of());
        var lost=new ProductionSourceCatalog(Map.of(SITE,new ProductionSourceCatalog.Field(field.declaration(),rewritten,field.rights(),true)),Map.of(),Map.of(),Map.of());
        assertFalse(original.retainedBy(lost,use));
        assertEquals(Optional.of("FIELD/"+SITE.value()),original.retentionFailure(lost,use));
    }
    @Test void economicSourceIdentitySurvivesCellProgressAndNewFieldsButNotLostRightsOrLayout() {
        var initial = fixture();
        var before = ProductionSourceCatalog.read(Optional.of(initial), Optional.empty(), Optional.empty(), List.of());
        var use = new ProductionSourceCatalog.SourceUse(Set.of(ResourceSiteKind.WHEAT_FIELD), false, false, Set.of());
        var cycle = initial.fields().cycle(SITE);
        var fields = initial.fields().replace(initial.fields().site(SITE), cycle.tilled(A));
        var worked = new CultivationOwnerState(initial.owner(), initial.revision() + 1, initial.landRevision(), fields,
                initial.grants(), initial.pending(), initial.nextReviewTick(), initial.workSequence(), initial.jobs(), initial.surfaces(), initial.plantTick(), initial.produced(), initial.harvests());
        var after = ProductionSourceCatalog.read(Optional.of(worked), Optional.empty(), Optional.empty(), List.of());
        assertTrue(before.retainedBy(after, use), "ordinary tilling cannot invalidate the source catalogue");
        var entry = after.fields().get(SITE);
        var extraId = new SubjectId("site:new-field");
        var extra = new ResourceSiteDeclaration(extraId, HOME, entry.declaration().facilityId(), entry.declaration().kind(), entry.declaration().land());
        var expanded = new HashMap<>(after.fields()); expanded.put(extraId,
                new ProductionSourceCatalog.Field(extra, entry.layout(), entry.rights(), true));
        assertTrue(before.retainedBy(new ProductionSourceCatalog(expanded, Map.of(), Map.of(), Map.of()), use),
                "a newly discovered opportunity does not revoke the already feasible proposal");
        for (var lost : List.of(new ProductionSourceCatalog.Field(entry.declaration(), entry.layout(), Set.of(), true),
                new ProductionSourceCatalog.Field(entry.declaration(), entry.layout(), entry.rights(), false),
                new ProductionSourceCatalog.Field(extra, entry.layout(), entry.rights(), true)))
            assertFalse(before.retainedBy(new ProductionSourceCatalog(Map.of(SITE, lost), Map.of(), Map.of(), Map.of()), use));
    }
    @Test void stockBackedRecipesAndWheatHarvestDoNotDependOnAnUnselectedCottonField() {
        var original = ProductionSourceCatalog.read(Optional.of(fixture()), Optional.empty(), Optional.empty(), List.of());
        var wheat = original.fields().get(SITE);
        var id = new SubjectId("site:cotton");
        var declaration = new ResourceSiteDeclaration(id, HOME, wheat.declaration().facilityId(), ResourceSiteKind.COTTON_FIELD, wheat.declaration().land());
        var fields = new HashMap<>(original.fields()); fields.put(id,
                new ProductionSourceCatalog.Field(declaration, wheat.layout(), wheat.rights(), true));
        var mixed = new ProductionSourceCatalog(fields, Map.of(), Map.of(), Map.of());
        var useWheat = new ProductionSourceCatalog.SourceUse(Set.of(ResourceSiteKind.WHEAT_FIELD), false, false, Set.of());
        assertTrue(mixed.retainedBy(original, useWheat), "losing unused cotton cannot cancel a wheat proposal");
        var empty = new ProductionSourceCatalog(Map.of(), Map.of(), Map.of(), Map.of());
        assertTrue(mixed.retainedBy(empty, ProductionSourceCatalog.SourceUse.NONE), "recipes using held inputs need no field rights");
        assertFalse(mixed.retainedBy(empty, useWheat), "selected source rights still fence the proposal");
    }
    @Test void repeatedAccessStillRejectsChangedLayoutsAndForeignSavedCells() {
        var initial = fixture(); var cycle = initial.fields().cycle(SITE);
        var surface = capture(initial, cycle.cellStates()).surfaces().get(SITE);
        assertTrue(surface.permitsCold(cycle, A));
        assertTrue(surface.permitsCold(cycle.tilled(A), B));
        var cells = cycle.layout().cells();
        var foreignLayout = new ResourceFieldLayout(cycle.layout().revision(), 4,
                List.of(cells.getFirst(), new ResourceFieldLayout.Cell(new ResourceFieldLayout.CellId(3),
                        cells.getLast().crop(), cells.getLast().soil(), cells.getLast().workstation())), List.of());
        var foreign = ResourceFieldCycle.unsurveyed(SITE, foreignLayout, 1);
        // Same revision and chunk footprint; only an unrelated saved cell is
        // foreign. A warm access cache must not turn this into permission for A.
        assertThrows(IllegalArgumentException.class, () -> surface.permitsCold(foreign, A));
        assertTrue(surface.permitsCold(cycle, A));
        var saved = new HashMap<>(surface.saved());
        var generations = new HashMap<>(surface.savedGenerations());
        var id = new ResourceFieldLayout.CellId(3);
        saved.put(id, saved.get(A)); generations.put(id, 0L);
        var foreignSurface = new CultivationSurface(surface.generation(), surface.layoutRevision(), saved,
                surface.pending(), surface.columns(), generations);
        assertThrows(IllegalArgumentException.class, () -> foreignSurface.permitsCold(cycle, A));
    }
    @Test void independentNativeRepliesMergeIntoCurrentSurfaceInsteadOfReplacingOtherColumns() {
        var initial=fixture();var cycle=initial.fields().cycle(SITE);var saved=capture(initial,cycle.cellStates());
        var a=ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(A));
        var b=ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(B));
        var loading=event(event(saved,new CultivationOwnerState.SurfaceLoading(SITE,a)),new CultivationOwnerState.SurfaceLoading(SITE,b));
        var expected=loading.surfaces().get(SITE);
        var first=event(loading,new CultivationOwnerState.SurfacePresented(SITE,expected,a,Map.of(A,ResourceFieldPhysicalSurface.Condition.of(cycle.cell(A))),Set.of()));
        var second=event(first,new CultivationOwnerState.SurfacePresented(SITE,expected,b,Map.of(B,ResourceFieldPhysicalSurface.Condition.of(cycle.cell(B))),Set.of()));
        assertTrue(second.surfaces().get(SITE).loading().isEmpty());
        assertTrue(second.surfaces().get(SITE).permitsNative(cycle,A));
        assertTrue(second.surfaces().get(SITE).permitsNative(cycle,B));
        assertEquals(first.surfaces().get(SITE).saved().get(A),second.surfaces().get(SITE).saved().get(A));
    }
    @Test void declarationInAnAlreadyLoadedColumnNeverGrantsDetachedMutation() {
        var initial=fixture();var cycle=initial.fields().cycle(SITE);var column=ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(A));
        var observation=CultivationOwnerState.SurfaceCaptured.from(initial,SITE,column,Map.of(A,cycle.cell(A))).nativeObservation();
        var nativeState=event(initial,observation);var surface=nativeState.surfaces().get(SITE);
        assertTrue(surface.permitsNative(cycle,A));assertFalse(surface.permitsCold(cycle,A));
        assertFalse(surface.permitsNative(cycle,B));assertFalse(surface.permitsCold(cycle,B));
        var accessed=CultivationJob.Source.at(SITE,cycle,surface,A,CultivationJob.Source.Access.NATIVE);
        var loading=event(nativeState,new CultivationOwnerState.SurfaceLoading(SITE,column));
        assertFalse(accessed.available(loading.surfaces().get(SITE),cycle,A));
        assertThrows(IllegalArgumentException.class,() -> observation.apply(loading));
    }
    @Test void aCellAddedInsideACapturedColumnIsReadBeforeDetachedWorkWaitsForIt() {
        var initial = fixture(); var cycle = initial.fields().cycle(SITE);
        var captured = capture(initial, cycle.cellStates()).surfaces().get(SITE);
        var column = ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(B));
        assertFalse(captured.needsObservation(cycle, column));
        var id = new ResourceFieldLayout.CellId(3); var ground = new SurfaceAnchor(new BlockPosition(1, 65, 0));
        var layout = cycle.layout().extend(List.of(new ResourceFieldLayout.Cell(id, ground.support().offset(0, 1, 0), ground, ground)), 4,
                Map.of(id, ResourceFieldCycle.Soil.DIRT));
        var grown = cycle.extended(layout, Map.of(id, ResourceFieldCycle.Soil.DIRT));
        var surface = captured.relayout(grown);
        assertEquals(CultivationSurface.Residence.DETACHED, surface.columns().get(column).residence());
        assertFalse(surface.permitsCold(grown, id), "an unread cell has no saved source");
        assertTrue(surface.needsObservation(grown, column), "the retained residence must not hide the new cell");
        assertTrue(surface.permitsCold(grown, B), "existing cells keep their evidence");
        assertFalse(surface.needsObservation(grown, ResourceFieldPhysicalSurface.chunkOf(layout.requireCell(A))));
    }
    private static final SubjectId SITE = new SubjectId("site:field"), HOME = new SubjectId("settlement:home");
    private static final ResourceFieldLayout.CellId A = new ResourceFieldLayout.CellId(1), B = new ResourceFieldLayout.CellId(2);
    static CultivationOwnerState recoveryField(ResidentAuthorityState.Grant grant, SurfaceAnchor station) {
        var key = new ResourceFieldLayout.CellId(1);
        var cell = new ResourceFieldLayout.Cell(key, station.support().offset(0, 1, 0), station, station);
        var layout = new ResourceFieldLayout(1, 2, List.of(cell), List.of());
        var home = grant.controller().subject();
        var site = new ResourceSiteDeclaration(SITE, home, new SubjectId("structure:recovery-field"), ResourceSiteKind.WHEAT_FIELD,
                new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED, Map.of(key, ResourceFieldCycle.Soil.DIRT)));
        var cycle = ResourceFieldCycle.restore(SITE, layout, 1, Map.of(key,
                new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false)));
        var land = new ResourceSiteState(Map.of(), Map.of(), Map.of()).declare(site, cycle);
        var use = new SiteUseState.Grant(new SubjectId("land:recovery"), SiteUseState.Kind.CULTIVATION, home, 1);
        var visible = new CultivationSurface(1, layout.revision(), Map.of(key, ResourceFieldPhysicalSurface.Condition.of(cycle.cell(key))),
                Set.of(), Map.of(ResourceFieldPhysicalSurface.chunkOf(cell),
                        new CultivationSurface.Column(1, CultivationSurface.Residence.DETACHED)), Map.of(key, cycle.generation(key)));
        return new CultivationOwnerState(grant.controller(), 1, 1, land,
                Map.of(new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, SITE), Set.of(use)), Optional.empty(), 0, 0,
                Map.of(), Map.of(SITE, visible), 0, Map.of(), Map.of());
    }

    static void verifyRecoveredCell(CultivationOwnerState state, ResidentAuthorityState.Grant grant, ExactEquipmentState held,
            ResourceStockState stock, OwnedWorkEffect.ColdResult cold, ExactEquipmentChange.Reserve claim,
            ShipmentEndpoint endpoint, FrontierBootstrap bootstrap) {
        var cycle = state.fields().cycle(SITE);
        var cell = cycle.layout().cells().getFirst();
        var step = ResourceFieldCycle.Soil.catalog().step(cycle.cell(A).soil());
        var labour = bootstrap.ruleset().workCatalog().require(ResourceSiteKind.WHEAT_FIELD.resourceKind(), step.operation()).workUnits();
        var work = new CultivationJob.CellWork(UUID.randomUUID(), cycle.target(A), cell, cycle.cell(A), cycle.expectedWorkOutcome(A),
                WorkProgress.pending(labour, 0).resume(0, 1000, labour).pause(labour), Optional.empty(), Optional.empty());
        var job = new CultivationJob(grant.request(), SITE, CultivationJob.Phase.WORK, claim,
                new CultivationJob.ToolReturn(endpoint, (InventoryCustody.ContainerSlot) claim.expectedItem().custody()),
                Optional.empty(), Optional.of(work), Optional.empty(), Optional.empty(), cell.workstation(), Optional.empty(), 0);
        var executing = new CultivationOwnerState(state.owner(), 2, 1, state.fields(), state.grants(), state.pending(), 0, 1,
                Map.of(job.actor(), job), state.surfaces(), 0, Map.of(), Map.of());
        var access = CultivationJob.Source.Access.DETACHED;
        assertTrue(OwnedFieldColdWork.prepare(bootstrap, executing, job, grant, null, stock, cold, access).isEmpty());
        var effect = OwnedFieldColdWork.prepare(bootstrap, executing, job, grant, held, stock, cold, access).orElseThrow();
        var completion = OwnedFieldColdWork.completion(job, effect, held, stock);
        var wear = completion.tool().orElseThrow();
        var used = held.apply(wear);
        assertEquals(held.item().condition().damage() + step.tool().wear(), used.item().condition().damage());
        assertEquals(held.item().id(), used.item().id());
        assertEquals(used, used.apply(wear));
        var finished = job.transition(CultivationJob.Phase.EFFECT, Optional.empty(), Optional.of(work.prepare(effect).finish(completion)),
                job.stock(), Optional.empty(), Optional.empty(), labour);
        var posted = new CultivationOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(finished)).apply(executing);
        var applied = event(posted, new CultivationOwnerState.CellApplied(finished, labour + 1));
        assertEquals(cycle.tilled(A).cell(A), applied.fields().cycle(SITE).cell(A));
        assertThrows(IllegalArgumentException.class, () -> new CultivationOwnerState.CellApplied(finished, labour + 2).apply(applied));
    }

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
                Map.of(new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, SITE), Set.of(rightToWork)), Optional.empty(), 0, 0, Map.of(), Map.of(), 0, Map.of(), Map.of());
    }
    private static CultivationOwnerState event(CultivationOwnerState state, CultivationOwnerState.Change change) {
        return CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(CultivationOwnerCodec.event(CultivationOwnerCodec.event(change)).apply(state)));
    }
    private static CultivationSurface surface(ResourceFieldCycle cycle,long generation,Map<ResourceFieldLayout.CellId,ResourceFieldPhysicalSurface.Condition> saved,
            Set<ResourceFieldLayout.ChunkColumn> pending,CultivationSurface.Residence residence) {
        var columns=new HashMap<ResourceFieldLayout.ChunkColumn,CultivationSurface.Column>();
        cycle.layout().occupiedChunks().forEach(column->columns.put(column,new CultivationSurface.Column(generation,residence)));
        var plants=new HashMap<ResourceFieldLayout.CellId,Long>();saved.keySet().forEach(cell -> plants.put(cell,cycle.generation(cell)));
        return new CultivationSurface(generation,cycle.layout().revision(),saved,pending,columns,plants);
    }
    private static CultivationOwnerState capture(CultivationOwnerState state,Map<ResourceFieldLayout.CellId,ResourceFieldCycle.CellState> raw) {
        var cycle=state.fields().cycle(SITE);
        for(var column:cycle.layout().occupiedChunks()) {
            var image=new HashMap<ResourceFieldLayout.CellId,ResourceFieldCycle.CellState>();
            cycle.layout().cellsIn(column).forEach(cell->{if(raw.containsKey(cell.id()))image.put(cell.id(),raw.get(cell.id()));});
            state=event(state,CultivationOwnerState.SurfaceCaptured.from(state,SITE,column,image));
        }
        return state;
    }
    @Test void firstLoadExcludesLateCaptureWithoutInventingSavedOrColdAuthority() {
        var initial = fixture(); var cycle = initial.fields().cycle(SITE); var column = ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(A));
        var capture = CultivationOwnerState.SurfaceCaptured.from(initial,SITE,column,Map.of(A,cycle.cell(A)));
        assertThrows(IllegalArgumentException.class, () -> CultivationOwnerState.SurfaceCaptured.from(initial,SITE,column,Map.of(B,cycle.cell(B))).apply(initial));
        var loading = event(initial, new CultivationOwnerState.SurfaceLoading(SITE, column));
        assertThrows(IllegalArgumentException.class, () -> capture.apply(loading), "a first read must invalidate an already queued no-load capture");
        assertFalse(loading.surfaces().get(SITE).permitsCold(cycle, A)); assertTrue(loading.surfaces().get(SITE).saved().isEmpty());
        var exposed = event(loading, new CultivationOwnerState.SurfacePresented(SITE, loading.surfaces().get(SITE), column, Map.of(), Set.of()));
        assertEquals(cycle, exposed.fields().cycle(SITE)); assertFalse(exposed.surfaces().get(SITE).cold());
        assertTrue(exposed.surfaces().get(SITE).loading().isEmpty());
        var saved = capture(exposed, cycle.cellStates());
        assertTrue(saved.surfaces().get(SITE).permitsCold(cycle, A));
        assertThrows(IllegalArgumentException.class, () -> new CultivationOwnerState.CellObserved(cycle.target(A), cycle.cell(A),
                new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.OBSTRUCTED, ResourceFieldCycle.Crop.OBSTRUCTED, 0, false, false)).apply(saved));
    }
    @Test void partialLoadAndForeignCellCannotDiscardOrExposeAnotherColumnsPendingChange() {
        var initial = fixture(); var cycle = initial.fields().cycle(SITE);
        var saved = capture(initial, cycle.cellStates());
        var surface = saved.surfaces().get(SITE);
        var bAccess=CultivationJob.Source.at(SITE,cycle,surface,B,CultivationJob.Source.Access.DETACHED);
        var aColumn = ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(A)); var bColumn = ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(B));
        // Isolated canonical fixture: two paid COLD till operations await native projection.
        var tilled = cycle.tilled(A).tilled(B); surface = surface.changed(tilled, A, false).changed(tilled, B, false);
        var changed = new CultivationOwnerState(saved.owner(), saved.revision() + 1, saved.landRevision(), saved.fields().replace(saved.fields().site(SITE), tilled), saved.grants(),
                saved.pending(), saved.nextReviewTick(), saved.workSequence(), saved.jobs(), Map.of(SITE, surface), 0, saved.produced(), saved.harvests());
        var loading = event(changed, new CultivationOwnerState.SurfaceLoading(SITE, aColumn)); var frozen = loading.surfaces().get(SITE);
        assertTrue(frozen.permitsCold(tilled, B), "loading another column must preserve this cell's COLD access");
        assertTrue(bAccess.available(frozen,tilled,B),"a retained operation proof must survive another column's handoff");
        assertThrows(IllegalArgumentException.class, () -> new CultivationOwnerState.SurfacePresented(SITE, frozen, aColumn, Map.of(), Set.of(B)).apply(loading));
        assertThrows(IllegalArgumentException.class, () -> new CultivationOwnerState.SurfacePresented(SITE, frozen, aColumn, Map.of(), Set.of()).apply(loading));
        var presentation = new CultivationOwnerState.SurfacePresented(SITE, frozen, aColumn, Map.of(), Set.of(A));
        var exposed = event(loading, presentation);
        assertEquals(ResourceFieldCycle.Soil.OBSTRUCTED, exposed.fields().cycle(SITE).cell(A).soil());
        assertTrue(bAccess.available(exposed.surfaces().get(SITE),exposed.fields().cycle(SITE),B),"native presentation in A cannot revoke B's retained source");
        assertEquals(tilled.cell(B), exposed.fields().cycle(SITE).cell(B)); assertEquals(Set.of(bColumn), exposed.surfaces().get(SITE).pending());
        assertFalse(exposed.surfaces().get(SITE).saved().containsKey(A)); assertFalse(exposed.surfaces().get(SITE).cold());
        assertThrows(IllegalArgumentException.class, () -> presentation.apply(exposed), "a stale projection cannot overwrite the next accepted source state");
        var raw = new HashMap<>(exposed.fields().cycle(SITE).cellStates());
        raw.put(B, cycle.cell(B)); // Actual disk still has the pre-COLD dirt.
        var recaptured = capture(exposed, raw);
        assertEquals(tilled.cell(B), recaptured.fields().cycle(SITE).cell(B), "recapture cannot mistake the saved preimage for loss of virtual work");
        assertEquals(Set.of(bColumn), recaptured.surfaces().get(SITE).pending()); assertTrue(recaptured.surfaces().get(SITE).permitsCold(recaptured.fields().cycle(SITE), B));
        var second = event(exposed, new CultivationOwnerState.SurfaceLoading(SITE, bColumn));
        var done = event(second, new CultivationOwnerState.SurfacePresented(SITE, second.surfaces().get(SITE), bColumn, Map.of(B, ResourceFieldPhysicalSurface.Condition.of(tilled.cell(B))), Set.of()));
        assertTrue(done.surfaces().get(SITE).pending().isEmpty()); assertTrue(done.surfaces().get(SITE).loading().isEmpty());
        assertEquals(ResourceFieldCycle.Soil.OBSTRUCTED, done.fields().cycle(SITE).cell(A).soil());
    }
    @Test void nativeAndVirtualAgeMergeWithoutReplacingUnprojectedSowingOrHarvest() {
        var initial = fixture(); var cycle = initial.fields().cycle(SITE).tilled(A).planted(A);
        var planted = new CultivationOwnerState(initial.owner(), initial.revision(), initial.landRevision(), initial.fields().replace(initial.fields().site(SITE), cycle),
                initial.grants(), initial.pending(), initial.nextReviewTick(), initial.workSequence(), initial.jobs(), Map.of(), 0, initial.produced(), initial.harvests());
        var captured = capture(planted, cycle.cellStates());
        var column = ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(A));
        var loading = event(captured, new CultivationOwnerState.SurfaceLoading(SITE, column));
        var grown = cycle.advanceGrowth(A).advanceGrowth(A); var actual = ResourceFieldPhysicalSurface.Condition.of(grown.cell(A));
        var exposed = event(loading, new CultivationOwnerState.SurfacePresented(SITE, loading.surfaces().get(SITE), column, Map.of(A, actual), Set.of()));
        assertEquals(grown.cell(A), exposed.fields().cycle(SITE).cell(A));
        assertEquals(cycle.target(A).generation(), exposed.fields().cycle(SITE).target(A).generation());
        assertEquals(actual, exposed.surfaces().get(SITE).saved().get(A));
        var virtual = cycle.advanceGrowth(A); var pending = captured.surfaces().get(SITE).changed(virtual, A, false).beginLoad(virtual, column);
        assertEquals(actual, pending.loaded(virtual, column, Map.of(A, actual), Set.of()).saved().get(A),
                "the later native age of the same witnessed plant is not a foreign change");
        var virtualState = new CultivationOwnerState(captured.owner(), captured.revision() + 1, captured.landRevision(),
                captured.fields().replace(captured.fields().site(SITE), virtual), captured.grants(), captured.pending(), captured.nextReviewTick(),
                captured.workSequence(), captured.jobs(), Map.of(SITE, captured.surfaces().get(SITE).changed(virtual, A, false)), captured.plantTick(), captured.produced(), captured.harvests());
        var imported = capture(virtualState, grown.cellStates());
        assertEquals(grown.cell(A), imported.fields().cycle(SITE).cell(A), "unloaded recapture must accept the same plant's later native age too");
        var ahead = grown.advanceGrowth(A);
        var aheadState = new CultivationOwnerState(imported.owner(), imported.revision() + 1, imported.landRevision(),
                imported.fields().replace(imported.fields().site(SITE), ahead), imported.grants(), imported.pending(), imported.nextReviewTick(),
                imported.workSequence(), imported.jobs(), Map.of(SITE, imported.surfaces().get(SITE).changed(ahead, A, false)), imported.plantTick(), imported.produced(), imported.harvests());
        var stillVirtual = capture(aheadState, grown.cellStates());
        assertEquals(ahead.cell(A), stillVirtual.fields().cycle(SITE).cell(A));
        assertEquals(actual, stillVirtual.surfaces().get(SITE).saved().get(A), "recapture cannot acknowledge age which was not written to disk");
        assertTrue(stillVirtual.surfaces().get(SITE).pending().contains(column));
        var before = ResourceFieldPhysicalSurface.Condition.of(cycle.cell(A));
        var desired = ResourceFieldPhysicalSurface.Condition.of(virtual.cell(A));
        assertEquals(actual, desired.mergeGrowth(actual, before).orElseThrow());
        assertEquals(actual, actual.mergeGrowth(desired, before).orElseThrow(), "projection must not rewind a later canonical age either");
        var bare = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.ABSENT, 0);
        assertTrue(desired.mergeGrowth(actual, bare).isEmpty(), "an unprojected sow is not growth of the saved plant");
        var ripe = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.MATURE, ResourceSiteLifecycle.MATURE_STAGE);
        assertTrue(bare.mergeGrowth(actual, ripe).isEmpty(), "a harvest cannot be replaced by another growing crop");
        var oldPlant = cycle;
        for (int stage = 0; stage < ResourceSiteLifecycle.MATURE_STAGE; stage++) oldPlant = oldPlant.advanceGrowth(A);
        var replacement = oldPlant.harvested(A).planted(A).advanceGrowth(A).advanceGrowth(A).advanceGrowth(A);
        var replacementSurface = captured.surfaces().get(SITE).changed(replacement, A, false);
        var replaced = new CultivationOwnerState(captured.owner(), captured.revision() + 1, captured.landRevision(),
                captured.fields().replace(captured.fields().site(SITE), replacement), captured.grants(), captured.pending(), captured.nextReviewTick(),
                captured.workSequence(), captured.jobs(), Map.of(SITE, replacementSurface), captured.plantTick(), captured.produced(), captured.harvests());
        var recaptured = capture(replaced, cycle.cellStates());
        var retained = recaptured.surfaces().get(SITE);
        assertEquals(replacement, recaptured.fields().cycle(SITE), "reading the old disk preimage cannot undo a paid harvest and new sowing");
        assertEquals(cycle.generation(A), retained.savedGenerations().get(A).longValue(), "recapture and recovery retain the disk plant's generation");
        var oldNativeAge = cycle.advanceGrowth(A).advanceGrowth(A).advanceGrowth(A).advanceGrowth(A);
        var staleAge = ResourceFieldPhysicalSurface.Condition.of(oldNativeAge.cell(A));
        assertTrue(retained.mergeGrowth(replacement, A, staleAge).isEmpty(), "older plant's native age cannot accelerate a re-sown plant");
        var reloading = retained.beginLoad(replacement, column);
        assertThrows(IllegalArgumentException.class, () -> reloading.loaded(replacement, column, Map.of(A, staleAge), Set.of()));
        var projected = reloading.loaded(replacement, column, Map.of(A, ResourceFieldPhysicalSurface.Condition.of(replacement.cell(A))), Set.of());
        assertTrue(projected.samePlant(replacement, A), "successful projection establishes the replacement generation's physical witness");
        var lost = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.ABSENT, 0);
        assertThrows(IllegalArgumentException.class, () -> loading.surfaces().get(SITE).loaded(cycle, column, Map.of(A, lost), Set.of()), "crop loss is not monotonic growth");
    }
    @Test void coalescedBiologyMatchesEveryClimateBoundaryAndRecoveryDoesNotGrowTwice() {
        var initial = fixture(); var cycle = initial.fields().cycle(SITE).tilled(A).planted(A).tilled(B).planted(B);
        var planted = new CultivationOwnerState(initial.owner(), initial.revision(), initial.landRevision(), initial.fields().replace(initial.fields().site(SITE), cycle),
                initial.grants(), initial.pending(), initial.nextReviewTick(), initial.workSequence(), initial.jobs(), Map.of(), 0, initial.produced(), initial.harvests());
        var cold = capture(planted, cycle.cellStates());
        var bootstrap = FrontierBootstrapper.create(initial.owner().world(), 140L, FrontierRulesets.marketQuarryGraybox());
        long interval = bootstrap.ruleset().cadence().resourceGrowthStageInterval();
        var stepped = cold;
        for (int boundary = 1; boundary <= 5; boundary++) stepped = event(stepped, CultivationGrowth.advance(bootstrap, stepped, boundary * interval).orElseThrow());
        var proposal = CultivationGrowth.advance(bootstrap, cold, 5 * interval).orElseThrow(); var coalesced = event(cold, proposal);
        assertEquals(stepped.fields(), coalesced.fields(), "coalescing cannot skip intermediate climate-divisible boundaries");
        for (var cell : cycle.layout().cells()) assertEquals(5 / FieldAgronomy.growthPeriods(bootstrap, cell.crop()), coalesced.fields().cycle(SITE).cell(cell.id()).growthStage());
        assertEquals(stepped.surfaces(), coalesced.surfaces()); assertEquals(cold.landRevision(), coalesced.landRevision());
        assertTrue(CultivationGrowth.advance(bootstrap, coalesced, 5 * interval + interval - 1).isEmpty(), "recovery/current-boundary repeat gives no second growth");
        assertThrows(IllegalArgumentException.class, () -> proposal.apply(coalesced));
        assertEquals(ResourceFieldPhysicalSurface.Condition.of(cycle.cell(A)), coalesced.surfaces().get(SITE).saved().get(A), "virtual growth retains the actual native predecessor");
        assertFalse(coalesced.surfaces().get(SITE).pending().isEmpty());
        var column = ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(A));
        var loading = event(cold, new CultivationOwnerState.SurfaceLoading(SITE, column));
        var advancing = event(loading, CultivationGrowth.advance(bootstrap, loading, 5 * interval).orElseThrow());
        assertEquals(coalesced.fields(), advancing.fields(), "physical loading cannot discard a living plant's elapsed growth time");
        assertEquals(cold.surfaces().get(SITE).saved(), advancing.surfaces().get(SITE).saved(), "growth must retain the actual disk preimage during loading");
        var outdated = new CultivationOwnerState.SurfacePresented(SITE, loading.surfaces().get(SITE), column,
                Map.of(A, ResourceFieldPhysicalSurface.Condition.of(cycle.cell(A))), Set.of());
        assertThrows(IllegalArgumentException.class, () -> outdated.apply(advancing), "an older load cannot rewind accepted plant age");
        var prepared = new CultivationOwnerState.SurfacePresented(SITE, advancing.surfaces().get(SITE), column,
                Map.of(A, ResourceFieldPhysicalSurface.Condition.of(advancing.fields().cycle(SITE).cell(A))), Set.of());
        var later = event(advancing, CultivationGrowth.advance(bootstrap, advancing, 6 * interval).orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> prepared.apply(later), "an already pending column must also reject an overtaken projection");
        var latest = ResourceFieldPhysicalSurface.Condition.of(later.fields().cycle(SITE).cell(A));
        var exposed = event(later, new CultivationOwnerState.SurfacePresented(SITE, later.surfaces().get(SITE), column, Map.of(A, latest), Set.of()));
        assertEquals(later.fields(), exposed.fields(), "retry presents the latest accepted age without another biological step");
        assertEquals(latest, exposed.surfaces().get(SITE).saved().get(A));
        assertTrue(exposed.surfaces().get(SITE).permitsNative(exposed.fields().cycle(SITE), A));
        assertTrue(exposed.surfaces().get(SITE).pending().contains(ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(B))), "another column keeps its unapplied growth");
        assertTrue(CultivationGrowth.advance(bootstrap, exposed, 6 * interval).isEmpty(), "loading and recovery cannot count the interval twice");
        var fresh = event(initial, CultivationGrowth.advance(bootstrap, initial, 5 * interval).orElseThrow());
        var latePlant = new CultivationOwnerState(fresh.owner(), fresh.revision(), fresh.landRevision(), planted.fields(), fresh.grants(), fresh.pending(), fresh.nextReviewTick(),
                fresh.workSequence(), fresh.jobs(), Map.of(), fresh.plantTick(), fresh.produced(), fresh.harvests());
        latePlant = capture(latePlant, cycle.cellStates());
        assertTrue(CultivationGrowth.advance(bootstrap, latePlant, 5 * interval).isEmpty(), "a new plant cannot inherit time preceding its planting");
        var next = event(latePlant, CultivationGrowth.advance(bootstrap, latePlant, 6 * interval).orElseThrow());
        int periods = FieldAgronomy.growthPeriods(bootstrap, cycle.layout().requireCell(A).crop());
        assertEquals(6 % periods == 0 ? 1 : 0, next.fields().cycle(SITE).cell(A).growthStage());
    }

    @Test void hotAgeAcknowledgementKeepsTheOtherColumnsPendingAndRejectsOldOrColdReceipts() {
        var initial = fixture(); var cycle = initial.fields().cycle(SITE).tilled(A).planted(A).tilled(B).planted(B);
        var source = surface(cycle,1,Map.of(A,ResourceFieldPhysicalSurface.Condition.of(cycle.cell(A)),B,ResourceFieldPhysicalSurface.Condition.of(cycle.cell(B))),Set.of(),CultivationSurface.Residence.NATIVE);
        var hot = new CultivationOwnerState(initial.owner(), initial.revision(), initial.landRevision(), initial.fields().replace(initial.fields().site(SITE), cycle),
                initial.grants(), initial.pending(), initial.nextReviewTick(), initial.workSequence(), initial.jobs(), Map.of(SITE, source), 0, initial.produced(), initial.harvests());
        var bootstrap = FrontierBootstrapper.create(initial.owner().world(), 140L, FrontierRulesets.marketQuarryGraybox());
        var grown = event(hot, CultivationGrowth.advance(bootstrap, hot, 5 * bootstrap.ruleset().cadence().resourceGrowthStageInterval()).orElseThrow());
        var current = grown.fields().cycle(SITE); var columnA = ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(A));
        var columnB = ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(B));
        var acknowledgement = new CultivationGrowth.Presented(current.target(A), source.saved().get(A), ResourceFieldPhysicalSurface.Condition.of(current.cell(A)));
        var shown = event(grown, acknowledgement);
        assertEquals(grown.fields(), shown.fields()); assertEquals(grown.plantTick(), shown.plantTick());
        assertFalse(shown.surfaces().get(SITE).pending().contains(columnA)); assertTrue(shown.surfaces().get(SITE).pending().contains(columnB));
        assertEquals(source.saved().get(B), shown.surfaces().get(SITE).saved().get(B));
        assertThrows(IllegalArgumentException.class, () -> acknowledgement.apply(shown));
        assertThrows(IllegalArgumentException.class, () -> new CultivationGrowth.Presented(current.target(A), source.saved().get(A), source.saved().get(A)).apply(grown));
        var cold = new CultivationOwnerState(grown.owner(), grown.revision(), grown.landRevision(), grown.fields(), grown.grants(), grown.pending(), grown.nextReviewTick(), grown.workSequence(), grown.jobs(),
                Map.of(SITE, surface(cycle,source.generation(),source.saved(),grown.surfaces().get(SITE).pending(),CultivationSurface.Residence.DETACHED)), grown.plantTick(), grown.produced(), grown.harvests());
        assertThrows(IllegalArgumentException.class, () -> acknowledgement.apply(cold));
    }

}
