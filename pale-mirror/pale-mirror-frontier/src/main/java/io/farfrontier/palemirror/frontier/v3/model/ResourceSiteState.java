package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Bounded canonical register for every deterministic renewable site in one Frontier v3 world. */
public record ResourceSiteState(Map<SubjectId, ResourceSiteLifecycle> sites,
                                Map<SubjectId, ResourceFieldCycle> cycles) {
    public ResourceSiteState {
        sites = Map.copyOf(Objects.requireNonNull(sites, "resource-site lifecycles"));
        cycles = Map.copyOf(Objects.requireNonNull(cycles, "resource-site cell cycles"));
        if (!sites.keySet().equals(cycles.keySet()))
            throw new IllegalArgumentException("every resource-site lifecycle needs one exact cell cycle");
        for (Map.Entry<SubjectId, ResourceSiteLifecycle> entry : sites.entrySet()) {
            if (!entry.getKey().equals(entry.getValue().siteId())) throw new IllegalArgumentException("resource-site map key must match lifecycle identity");
            ResourceSiteLifecycle lifecycle = entry.getValue();
            ResourceFieldCycle cycle = cycles.get(entry.getKey());
            if (!entry.getKey().equals(cycle.siteId()))
                throw new IllegalArgumentException("resource-site cell cycle declares another site owner");
            if (cycle.epoch() != lifecycle.growthEpoch())
                throw new IllegalArgumentException("resource-site cell cycle must share its lifecycle epoch");
            if (lifecycle.phase() == ResourceSitePhase.HARVESTING) {
                ResourceSiteHarvestJob job = lifecycle.activeWork().filter(ResourceSiteHarvestJob.class::isInstance)
                        .map(ResourceSiteHarvestJob.class::cast).orElseThrow();
                if (job.progress().totalCropSlots() != cycle.layout().cells().size())
                    throw new IllegalArgumentException("field worker must retain its exact admitted layout size");
                if (cycle.accountedCount() != job.progress().completedCropSlots())
                    throw new IllegalArgumentException("field cell work and retained farmer cursor disagree");
            } else if ((lifecycle.phase() == ResourceSitePhase.GROWING || lifecycle.phase() == ResourceSitePhase.READY)
                    && cycle.accountedCount() != 0) {
                throw new IllegalArgumentException("non-harvesting field retains unretired cell work");
            }
        }
    }

    public static ResourceSiteState initial(FrontierBootstrap bootstrap) {
        Map<SubjectId, ResourceSiteLifecycle> values = new LinkedHashMap<>();
        Map<SubjectId, ResourceFieldCycle> cells = new LinkedHashMap<>();
        FrontierResourceSitePlan.compile(bootstrap).forEach((siteId, site) -> {
            values.put(siteId, ResourceSiteLifecycle.unprepared(siteId));
            cells.put(siteId, ResourceFieldCycle.unsurveyed(siteId, site.layout(), 0));
        });
        return new ResourceSiteState(values, cells);
    }

    void validate(FrontierBootstrap bootstrap) {
        Map<SubjectId, ResourceSite> expected = FrontierResourceSitePlan.compile(bootstrap);
        if (!expected.keySet().equals(sites.keySet())) throw new IllegalArgumentException("resource-site state must retain every and only bootstrap resource site");
        for (ResourceSite site : expected.values()) {
            ResourceSiteLifecycle lifecycle = sites.get(site.id());
            Settlement settlement = FrontierWorldStateSupport.settlement(bootstrap, site.settlementId());
            SettlementStructure facility = FrontierWorldStateSupport.structure(settlement, site.facilityId());
            if (facility.kind() != StructureKind.FARM || site.kind() != ResourceSiteKind.WHEAT_FIELD) {
                throw new IllegalArgumentException("resource-site lifecycle must bind an owning farm");
            }
            if (!cycles.get(site.id()).layout().equals(site.layout()))
                throw new IllegalArgumentException("resource-site cell plan differs from its current bootstrap geometry");
        }
    }

    public ResourceSiteLifecycle site(SubjectId id) {
        ResourceSiteLifecycle lifecycle = sites.get(Objects.requireNonNull(id, "resource-site id"));
        if (lifecycle == null) throw new IllegalArgumentException("unknown resource site: " + id.value());
        return lifecycle;
    }

    public ResourceFieldCycle cycle(SubjectId id) {
        ResourceFieldCycle cycle = cycles.get(Objects.requireNonNull(id, "resource-site id"));
        if (cycle == null) throw new IllegalArgumentException("unknown resource-site cell cycle: " + id.value());
        return cycle;
    }

    public ResourceSiteState replace(ResourceSiteLifecycle lifecycle) {
        Objects.requireNonNull(lifecycle, "resource-site lifecycle");
        if (!sites.containsKey(lifecycle.siteId())) throw new IllegalArgumentException("unknown resource site: " + lifecycle.siteId().value());
        Map<SubjectId, ResourceSiteLifecycle> next = new LinkedHashMap<>(sites); next.put(lifecycle.siteId(), lifecycle);
        return new ResourceSiteState(next, cycles);
    }

    public ResourceSiteState replace(ResourceSiteLifecycle lifecycle, ResourceFieldCycle cycle) {
        Objects.requireNonNull(lifecycle, "resource-site lifecycle");
        Objects.requireNonNull(cycle, "resource-site cell cycle");
        if (!sites.containsKey(lifecycle.siteId()) || !cycle.siteId().equals(lifecycle.siteId())
                || !cycle.layout().equals(cycles.get(lifecycle.siteId()).layout()))
            throw new IllegalArgumentException("resource-site cell replacement has a foreign owner or layout");
        Map<SubjectId, ResourceSiteLifecycle> nextSites = new LinkedHashMap<>(sites);
        nextSites.put(lifecycle.siteId(), lifecycle);
        Map<SubjectId, ResourceFieldCycle> nextCycles = new LinkedHashMap<>(cycles);
        nextCycles.put(lifecycle.siteId(), cycle);
        return new ResourceSiteState(nextSites, nextCycles);
    }
}
