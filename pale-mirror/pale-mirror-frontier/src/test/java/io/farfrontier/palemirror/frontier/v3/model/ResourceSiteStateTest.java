package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;

import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourceSiteStateTest {
    @Test
    void fieldLifecycleKeepsOneExactWorkIdentityAndRecoversWithoutChangingIt() {
        FrontierWorldState baseline = initial();
        SubjectId siteId = new SubjectId("site:1-wheat-field");
        ResourceSitePreparationJob preparation = new ResourceSitePreparationJob(new SubjectId("job:site-prepare-1-wheat-field"), siteId,
                new PhysicalIntentId("intent:site-prepare-1-wheat-field"));
        ResourceSiteLifecycle preparing = baseline.resourceSites().site(siteId).preparing(preparation);
        FrontierWorldState recovered = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(
                baseline.withResourceSites(baseline.resourceSites().replace(preparing))));

        assertEquals(preparing, recovered.resourceSites().site(siteId));
        ResourceSiteLifecycle growing = preparing.prepared();
        for (int stage = 0; stage < ResourceSiteLifecycle.MATURE_STAGE; stage++) growing = growing.advanceGrowth();
        assertEquals(ResourceSitePhase.READY, growing.phase());
        SubjectId jobId = new SubjectId("job:site-harvest-1-wheat-field-1");
        ResourceSite site = FrontierResourceSitePlan.compile(baseline.bootstrap()).get(siteId);
        ActorLocation worker = baseline.actorLocations().get(new SubjectId("resident:1-1"));
        ResourceSiteHarvestJob harvest = new ResourceSiteHarvestJob(new SubjectId("job:site-harvest-1-wheat-field-1"), new SubjectId("task:field-harvest-1"), siteId,
                new SubjectId("resident:1-1"), new SubjectId("item:site-harvest-1-wheat-field-1"),
                new InventoryCustody.ContainerSlot(FrontierWorldState.depotId(new SubjectId("settlement:1")), 1),
                new PhysicalIntentId("intent:site-harvest-1-wheat-field-1"), completeProgress(),
                ResourceSiteHarvestTraversal.compile(baseline.bootstrap(), site, worker, jobId),
                ResourceSiteHarvestTraversal.compile(baseline.bootstrap(), site, worker, jobId).linearCorridorSurfaces().size()
                        - ResourceSiteHarvestTraversal.workReturnStationCount() - 1);
        ResourceFieldCycle unworked = ResourceFieldCycle.seeded(siteId, site.layout(), 1);
        ResourceSiteLifecycle ready = growing;
        assertThrows(IllegalArgumentException.class, () -> new ResourceSiteState(Map.of(siteId, ready),
                Map.of(siteId, ResourceFieldCycle.seeded(new SubjectId("site:foreign"), site.layout(), 1))),
                "the map key and matching geometry cannot adopt another site's cycle");
        ResourceSiteLifecycle falselyComplete = growing.harvesting(harvest);
        assertThrows(IllegalArgumentException.class,
                () -> new ResourceSiteState(Map.of(siteId, falselyComplete), Map.of(siteId, unworked)),
                "a complete farmer cursor cannot exist without its exact cell work outcomes");
        ResourceSiteLifecycle harvested = growing.harvesting(harvest).harvested();
        assertEquals(ResourceSitePhase.GROWING, harvested.phase());
        assertEquals(2L, harvested.growthEpoch()); assertEquals(0, harvested.growthStage());
    }

    @Test
    void nextGrowthEpochKeepsTheSameFarmerAtItsCollisionClearTerminalStationWithoutCollapsingTheNextSlotVisit() {
        FrontierWorldState baseline = initial();
        SubjectId siteId = new SubjectId("site:1-wheat-field");
        ResourceSite site = FrontierResourceSitePlan.compile(baseline.bootstrap()).get(siteId);
        SubjectId workerId = new SubjectId("resident:1-1");
        SurfaceAnchor terminal = ResourceSiteHarvestTraversal.workReturnSurface(baseline.bootstrap(), site);
        ActorLocation retained = new ActorLocation(terminal.standingBody(), baseline.actorLocations().get(workerId).condition());

        TraversalTopology nextEpoch = ResourceSiteHarvestTraversal.compile(baseline.bootstrap(), site, retained,
                new SubjectId("job:site-harvest-1-wheat-field-2"));

        assertEquals(terminal, nextEpoch.linearCorridorSurfaces().getFirst(), "the successor begins from the exact retained body support");
        int firstCropCursor = nextEpoch.linearCorridorSurfaces().size() - site.cropSlots().size()
                - ResourceSiteHarvestTraversal.workReturnStationCount();
        assertEquals(site.cropSlots().stream().map(crop -> new SurfaceAnchor(crop.offset(0, -1, 0))).toList(),
                nextEpoch.linearCorridorSurfaces().subList(firstCropCursor, firstCropCursor + site.cropSlots().size()),
                "the immutable per-slot plan remains complete, including its later terminal-slot visit");
        assertEquals(terminal, nextEpoch.linearCorridorSurfaces().getLast(),
                "the terminal field-edge station remains the collision-clear post-harvest receipt station");
    }

    private static ResourceSiteHarvestProgress completeProgress() {
        ResourceSiteHarvestProgress progress = ResourceSiteHarvestProgress.notStarted(ResourceSiteHarvestProgress.TOTAL_CROP_SLOTS);
        for (int index = 0; index < ResourceSiteHarvestProgress.TOTAL_CROP_SLOTS; index++) {
            progress = progress.prepareNextCrop().confirmPreparedCrop();
        }
        return progress;
    }

    @Test
    void registerRejectsMissingSitesAndIllegalLifecycleTransitions() {
        FrontierWorldState baseline = initial(); SubjectId siteId = new SubjectId("site:1-wheat-field");
        assertThrows(IllegalArgumentException.class, () -> baseline.withResourceSites(new ResourceSiteState(Map.of(), Map.of())));
        assertThrows(IllegalArgumentException.class, () -> new ResourceSiteLifecycle(siteId, ResourceSitePhase.READY, 0L,
                ResourceSiteLifecycle.MATURE_STAGE, java.util.Optional.empty()));
        assertThrows(IllegalStateException.class, () -> baseline.resourceSites().site(siteId).advanceGrowth());
        assertTrue(baseline.resourceSites().sites().values().stream().allMatch(site -> site.phase() == ResourceSitePhase.UNPREPARED));
    }

    @Test
    void destroyedFarmRetiresOnlyItsOwnResourceSite() {
        FrontierWorldState baseline = initial();
        FrontierWorldState destroyed = baseline.withStructureCondition(new SubjectId("structure:1-farm"), StructureCondition.DESTROYED);
        assertEquals(ResourceSitePhase.DESTROYED, destroyed.resourceSites().site(new SubjectId("site:1-wheat-field")).phase());
        assertEquals(ResourceSitePhase.UNPREPARED, destroyed.resourceSites().site(new SubjectId("site:2-wheat-field")).phase());
        assertEquals(destroyed, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(destroyed)));
    }

    private static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:resource-site-state"), 1234L));
    }
}
