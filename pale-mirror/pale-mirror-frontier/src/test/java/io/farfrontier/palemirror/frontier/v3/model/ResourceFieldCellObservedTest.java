package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.ResourceSiteProcess;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ResourceFieldCellObservedTest {
    @Test void declaredCropLossAndSoilDamageStayLocalAcrossSnapshotRecovery() {
        FrontierWorldState ready = ResourceSiteHarvestProcessTest.ready(ResourceSiteHarvestProcessTest.initial());
        SubjectId site = new SubjectId("site:1-wheat-field");
        ResourceFieldCycle field = ready.resourceSites().cycle(site);
        ResourceFieldLayout.CellId cell = field.layout().cells().getFirst().id();
        ResourceFieldLayout.CellId neighbor = field.layout().cells().get(1).id();
        var mature = ResourceFieldPhysicalSurface.Condition.of(field.cell(cell));
        var prepared = new ResourceFieldPlayerBreakPrepared(site, field.layout().revision(), cell, mature,
                java.util.UUID.fromString("00000000-0000-0000-0000-000000000123"), "player:test-break-1");
        assertEquals(prepared, FrontierWorldRuntimeDefinition.payloadCodecs().decode(prepared.type(),
                FrontierWorldRuntimeDefinition.payloadCodecs().encode(prepared)));
        FrontierWorldState pending = ResourceSiteProcess.reducePlayerBreakPrepared(ready, site, prepared);
        pending = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(pending));
        assertEquals(prepared.actionId(), pending.resourceSites().cycle(site).pendingPlayerBreaks().get(cell).actionId());
        var bare = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.ABSENT, 0);
        var removed = new ResourceFieldCellObserved(site, field.layout().revision(), cell, mature, bare,
                ResourceFieldCellObserved.Change.CROP_REMOVED, ResourceFieldCellObserved.Source.PLAYER, "player:test-break-1");
        assertEquals(removed, FrontierWorldRuntimeDefinition.payloadCodecs().decode(removed.type(),
                FrontierWorldRuntimeDefinition.payloadCodecs().encode(removed)));
        FrontierWorldState changed = ResourceSiteProcess.reduceCellObserved(pending, site, removed);
        assertEquals(ResourceSitePhase.READY, changed.resourceSites().site(site).phase());
        assertEquals(ResourceFieldCycle.Crop.ABSENT, changed.resourceSites().cycle(site).cell(cell).crop());
        assertEquals(ResourceFieldCycle.Crop.MATURE, changed.resourceSites().cycle(site).cell(neighbor).crop());
        assertEquals(0, changed.resourceSites().cycle(site).harvestedCount());
        assertEquals(0, changed.resourceSites().cycle(site).pendingPlayerBreaks().size());
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteProcess.reduceCellObserved(changed, site, removed),
                "a repeated physical observation cannot remove the same crop twice");

        var dirt = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0);
        var soilChanged = new ResourceFieldCellObserved(site, field.layout().revision(), cell, bare, dirt,
                ResourceFieldCellObserved.Change.SOIL_BECAME_DIRT, ResourceFieldCellObserved.Source.WORLD, "world:test-soil-change-1");
        FrontierWorldState damaged = ResourceSiteProcess.reduceCellObserved(changed, site, soilChanged);
        FrontierWorldState recovered = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(damaged));
        assertEquals(ResourceFieldCycle.Soil.DIRT, recovered.resourceSites().cycle(site).cell(cell).soil());
        assertEquals(ResourceFieldCycle.Crop.MATURE, recovered.resourceSites().cycle(site).cell(neighbor).crop());
        assertEquals(ready.resourceSites().site(site), recovered.resourceSites().site(site));
    }

    @Test void staleOrUnprovedCellObservationCannotChangeCanonicalField() {
        FrontierWorldState ready = ResourceSiteHarvestProcessTest.ready(ResourceSiteHarvestProcessTest.initial());
        SubjectId site = new SubjectId("site:1-wheat-field");
        ResourceFieldCycle field = ready.resourceSites().cycle(site);
        ResourceFieldLayout.CellId cell = field.layout().cells().getFirst().id();
        var mature = ResourceFieldPhysicalSurface.Condition.of(field.cell(cell));
        var bare = new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.ABSENT, 0);
        assertThrows(IllegalArgumentException.class, () -> new ResourceFieldCellObserved(site, field.layout().revision(), cell,
                mature, mature, ResourceFieldCellObserved.Change.CROP_REMOVED,
                ResourceFieldCellObserved.Source.PLAYER, "player:cancelled-click"),
                "an unchanged postcondition cannot declare crop loss");
        var stale = new ResourceFieldCellObserved(site, field.layout().revision() + 1, cell, mature, bare,
                ResourceFieldCellObserved.Change.CROP_REMOVED, ResourceFieldCellObserved.Source.PLAYER, "player:stale");
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteProcess.reduceCellObserved(ready, site, stale));
        var wrongPrior = new ResourceFieldCellObserved(site, field.layout().revision(), cell,
                new ResourceFieldPhysicalSurface.Condition(ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.GROWING, 6), bare,
                ResourceFieldCellObserved.Change.CROP_REMOVED, ResourceFieldCellObserved.Source.PLAYER, "player:wrong-prior");
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteProcess.reduceCellObserved(ready, site, wrongPrior));
        var valid = new ResourceFieldCellObserved(site, field.layout().revision(), cell, mature, bare,
                ResourceFieldCellObserved.Change.CROP_REMOVED, ResourceFieldCellObserved.Source.PLAYER, "player:valid");
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteProcess.reduceCellObserved(ready, site, valid),
                "a player postcondition without a durable prepared action is inadmissible");
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteProcess.reduceCellObserved(ready,
                new SubjectId("site:2-wheat-field"), valid));
    }

    @Test void cancelledPlayerBreakClosesOnlyItsExactPermissionWithoutLosingTheCrop() {
        FrontierWorldState ready = ResourceSiteHarvestProcessTest.ready(ResourceSiteHarvestProcessTest.initial());
        SubjectId site = new SubjectId("site:1-wheat-field");
        ResourceFieldCycle field = ready.resourceSites().cycle(site);
        ResourceFieldLayout.CellId cell = field.layout().cells().getFirst().id();
        var mature = ResourceFieldPhysicalSurface.Condition.of(field.cell(cell));
        var prepared = new ResourceFieldPlayerBreakPrepared(site, field.layout().revision(), cell, mature,
                java.util.UUID.fromString("00000000-0000-0000-0000-000000000124"), "player:cancelled");
        FrontierWorldState pending = ResourceSiteProcess.reducePlayerBreakPrepared(ready, site, prepared);
        var unchanged = new ResourceFieldCellObserved(site, field.layout().revision(), cell, mature, mature,
                ResourceFieldCellObserved.Change.UNCHANGED, ResourceFieldCellObserved.Source.PLAYER, prepared.actionId());
        FrontierWorldState closed = ResourceSiteProcess.reduceCellObserved(pending, site, unchanged);
        assertEquals(field, closed.resourceSites().cycle(site));
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteProcess.reduceCellObserved(closed, site, unchanged));
    }
}
