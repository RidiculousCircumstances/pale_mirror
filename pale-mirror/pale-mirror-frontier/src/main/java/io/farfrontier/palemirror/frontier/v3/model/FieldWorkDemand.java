package io.farfrontier.palemirror.frontier.v3.model;

/** Execution reads the admitted sowing intent; it never invents an economic area target. */
public final class FieldWorkDemand {
    public static boolean requested(FrontierWorldState state, ResourceSite site, long atTick) {
        var cycle = state.resourceSites().cycle(site.id());
        // Soil preparation/sowing already have an admitted cultivation intent;
        // an empty/immature work pool needs no market-wide production assessment.
        boolean matureWork = false;
        for (var cell : cycle.layout().cells()) {
            if (!cycle.workAvailable(cell.id())) continue;
            if (cycle.cell(cell.id()).crop() != ResourceFieldCycle.Crop.MATURE) return true;
            matureWork = true;
        }
        return matureWork && ProductionStockDemand.read(state, site.settlementId(),
                site.kind().resourceKind(), atTick).requested();
    }

    public static boolean allowed(ResourceFieldCycle cycle, ResourceFieldLayout.CellId cell, boolean harvestDemand) {
        return cycle.workAvailable(cell)
                && (cycle.cell(cell).crop() != ResourceFieldCycle.Crop.MATURE || harvestDemand);
    }

    public static boolean available(ResourceFieldCycle cycle, boolean harvestDemand) {
        return cycle.layout().cells().stream().anyMatch(cell -> allowed(cycle, cell.id(), harvestDemand));
    }

    /** Current actionable work over one WORK day, using the same agriculture
     * forecast as land/equipment valuation. Biological waiting is not labour.
     * Tools constrain execution, never the demand that will procure those tools. */
    public record Staffing(long workTicks, int cells, int targetWorkers) { }
    public static Staffing staffing(FrontierBootstrap bootstrap, SettlementDailySchedule schedule,
            ResourceSiteState fields, io.farfrontier.palemirror.frontier.v3.api.SubjectId home,
            java.util.List<ResidentProfile> living, java.util.Map<ResourceSiteKind, Long> missing,
            java.util.List<BlockPosition> stores) {
        return staffing(bootstrap,schedule,fields,home,living,missing,stores,java.util.Map.of());
    }
    public static Staffing staffing(FrontierBootstrap bootstrap, SettlementDailySchedule schedule,
            ResourceSiteState fields, io.farfrontier.palemirror.frontier.v3.api.SubjectId home,
            java.util.List<ResidentProfile> living, java.util.Map<ResourceSiteKind, Long> missing,
            java.util.List<BlockPosition> stores,
            java.util.Map<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region,
                    io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain> surveys) {
        var workers = living.stream().filter(worker -> worker.settlementId().equals(home)
                && worker.capability(HumanCapability.AGRICULTURE) > 0).toList();
        long dailyWork = SupplyPlanningWindow.dailyWork(schedule);
        if (workers.isEmpty() || dailyWork == 0) return new Staffing(0, 0, 0);
        var forecasts = new java.util.EnumMap<ResourceSiteKind, FieldWorkForecast>(ResourceSiteKind.class);
        long work = 0; int cells = 0;
        for (var declaration : fields.declarations().values()) {
            if (!declaration.settlementId().equals(home)) continue;
            var phase = fields.site(declaration.id()).phase();
            if (phase == ResourceSitePhase.DESTROYED || phase == ResourceSitePhase.CONFLICT) continue;
            var cycle = fields.cycle(declaration.id()); var kind = declaration.kind();
            for (var cell : cycle.layout().cells()) {
                if (!allowed(cycle, cell.id(), missing.getOrDefault(kind, 0L) > 0)) continue;
                if (FieldAgronomy.yield(bootstrap,kind,cell.crop(),surveys)<=0) continue;
                var forecast = forecasts.computeIfAbsent(kind, crop -> new FieldWorkForecast(bootstrap, schedule, workers, crop, java.util.Optional.empty(),stores,surveys));
                var condition = cycle.cell(cell.id());
                var source = forecast.source(new FieldSupplyCapacity.Cell(cell.crop(), condition, cycle.sowing().cells().contains(cell.id()), kind));
                long effort = condition.crop() == ResourceFieldCycle.Crop.MATURE
                        ? Math.addExact(source.harvest(), source.renew() ? source.repeatPreparation() : 0) : source.preparation();
                work = Math.addExact(work, effort);
                cells = Math.incrementExact(cells);
            }
        }
        long desired = Math.max(bootstrap.ruleset().labour().entries().get(ResidentWorkKind.AGRICULTURE).targetWorkers(), Math.ceilDiv(work, dailyWork));
        int target = Math.toIntExact(Math.min(Math.min(cells, workers.size()), Math.min(ResidentWorkPermissions.MAX_WORKERS_PER_KIND, desired)));
        return new Staffing(work, cells, target);
    }
    private FieldWorkDemand() { }
}
