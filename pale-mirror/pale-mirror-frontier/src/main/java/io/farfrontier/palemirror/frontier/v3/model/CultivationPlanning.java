package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.agriculture.*;
import java.util.*;

/** Economic/land composition. Only the registry accepts its proposal; this owner never writes blocks or assigns workers. */
public final class CultivationPlanning {
    public record Plan(ResourceSiteState sites, io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState rights, List<SubjectId> declared) {
        public Plan { Objects.requireNonNull(sites); declared = List.copyOf(declared); }
    }
    private record Key(SubjectId home, long atTick) { }
    private static final ImmutableResultView<Key, Plan> CACHE = new ImmutableResultView<>(8);
    public static Plan read(FrontierWorldState state, SubjectId home, long atTick) {
        return CACHE.get(List.of(state), new Key(home, atTick), () -> plan(state, home, atTick));
    }
    private record CropPlan(Plan plan,Optional<CultivationReview> review,int newSelections) { }
    private static Plan plan(FrontierWorldState state,SubjectId home,long atTick) {
        var projected=state;var declared=new ArrayList<SubjectId>();Optional<CultivationReview> primary=Optional.empty();
        var economicState=state.companies().goodsTrade().participants().economicState(home);
        var intents=economicState.accepted().map(SettlementEconomicPlan::cultivations).orElseGet(Map::of);
        var blocked=economicState.awaitingResources(atTick,state.bootstrap().ruleset().goodsTrade().supplyPlanning().commodities().keySet());
        int pending=state.bootstrap().ruleset().fields().cultivationCrops().stream().mapToInt(crop->pendingPreparations(state.resourceSites(),home,crop)).sum();
        int remaining=Math.max(0,state.bootstrap().ruleset().fields().cultivation().orElseThrow().maximumNewCells()-pending);
        var priorities=new EnumMap<ResourceSiteKind,io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPriority>(ResourceSiteKind.class);
        for(var crop:state.bootstrap().ruleset().fields().cultivationCrops()) {
            var intent=intents.get(crop);long target=intent==null || blocked.contains(crop.resourceKind())?0:Math.max(intent.desiredOutput(),intent.safetyOutput());
            var priority=io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPriority.from(target,target,
                    economicState.accepted().map(plan->plan.complete().require(crop.resourceKind())),state.bootstrap().ruleset().goodsTrade().supplyPlanning().require(crop.resourceKind()).leadTicks());
            if(intent!=null && !intent.safe())priority=new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPriority(
                    io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPriority.Tier.CRITICAL,Math.min(priority.deadlineTicks(),intent.horizonTicks()),target,target);
            priorities.put(crop,priority);
        }
        var ordered=state.bootstrap().ruleset().fields().cultivationCrops().stream().sorted(Comparator.<ResourceSiteKind,io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPriority>comparing(priorities::get)
                .thenComparingInt(ResourceSiteKind::wireTag)).toList();
        for(var crop:ordered) {
            var intent=blocked.contains(crop.resourceKind())?null:intents.get(crop);
            var turn=planCrop(projected,home,crop,atTick,remaining,intent);declared.addAll(turn.plan().declared());
            if(turn.review().isPresent() && (primary.isEmpty() || crop==state.bootstrap().ruleset().fields().cultivationCrop()))primary=turn.review();
            remaining=Math.max(0,remaining-turn.newSelections());
            projected=projected.withChanges(FrontierWorldStateUpdate.begin().resourceSites(turn.plan().sites()).siteUses(turn.plan().rights()));
        }
        var sites=projected.resourceSites();
        if(primary.isPresent())sites=sites.reviewed(home,primary.orElseThrow());
        return new Plan(sites,projected.siteUses(),declared);
    }
    private static CropPlan planCrop(FrontierWorldState state, SubjectId home,ResourceSiteKind crop, long atTick,int remainingDevelopment,CultivationEconomicIntent economic) {
        var rules = state.bootstrap().ruleset().fields().cultivation().orElseThrow();
        var sites = state.resourceSites();
        if(economic==null)return new CropPlan(new Plan(sites,state.siteUses(),List.of()),Optional.empty(),0);
        var fields = state.resourceSiteDescriptors().values().stream().filter(field -> field.settlementId().equals(home) && field.kind() == crop)
                .filter(field -> FacilityFunctionAvailability.mayUse(state, field.facilityId()))
                .filter(field -> { var phase = sites.site(field.id()).phase(); return phase == ResourceSitePhase.GROWING
                        || phase == ResourceSitePhase.READY || phase == ResourceSitePhase.HARVESTING; })
                .sorted(Comparator.comparing(ResourceSite::id)).toList();
        int area = state.resourceSiteDescriptors().values().stream().filter(field -> field.settlementId().equals(home))
                .mapToInt(field -> field.layout().cells().size()).sum();
        var survey = FieldDevelopmentLand.survey(state, home,crop, fields, Math.min(remainingDevelopment,Math.max(0, rules.maximumCells() - area)));
        var land = survey.cells();
        long horizon = economic.horizonTicks(), desired = economic.desiredOutput(), safety = economic.safetyOutput();
        boolean safe = economic.safe();
        var candidates = new ArrayList<CultivationAreaPlanner.Cell>();
        var estimate = new FieldWorkForecast(state, home, FieldWorkForecast.workers(state, home,crop),crop,false,FieldWorkForecast.storagePositions(state,home,crop));
        for (var field : fields) {
            var cycle = sites.cycle(field.id());
            for (var cell : field.layout().cells()) {
                var value = cycle.cell(cell.id());
                if (!value.soil().cultivable() || value.crop() == ResourceFieldCycle.Crop.OBSTRUCTED || value.workAccessBlocked()
                        || sites.hasPendingCellMutation(field.id(), cell.id())) continue;
                boolean planted = value.crop() == ResourceFieldCycle.Crop.GROWING || value.crop() == ResourceFieldCycle.Crop.MATURE;
                candidates.add(new CultivationAreaPlanner.Cell(cell.crop(), planted ? CultivationAreaPlanner.Land.PLANTED : CultivationAreaPlanner.Land.RESERVE,
                        FieldAgronomy.yield(state.bootstrap(), crop, cell.crop()), estimate.lead(
                                new FieldSupplyCapacity.Cell(cell.crop(), value, true, crop)),
                        cycle.sowing().cells().contains(cell.id()), !planted && cycle.sowing().cells().contains(cell.id())));
            }
        }
        for (var cell : land) candidates.add(new CultivationAreaPlanner.Cell(cell.crop(), CultivationAreaPlanner.Land.NEW,
                FieldAgronomy.yield(state.bootstrap(), crop, cell.crop()), estimate.lead(
                        new FieldSupplyCapacity.Cell(cell.crop(), new ResourceFieldCycle.CellState(cell.condition(),
                                ResourceFieldCycle.Crop.ABSENT, 0, false, false), true, crop)), false, false));
        var decision = new CultivationAreaPlanner().plan(new CultivationAreaPlanner.Request(
                desired, safety, horizon, !safe, safe, rules, candidates,Math.min(rules.maximumNewCells(),remainingDevelopment+pendingPreparations(sites,home,crop))));
        var next = sites;
        // Existing plants and current effects survive contraction. Only their next sowing permission changes.
        for (var field : fields) next = next.planSowing(field.id(), field.layout().cells().stream()
                .filter(cell -> decision.sow().contains(cell.crop())).map(ResourceFieldLayout.Cell::id).collect(java.util.stream.Collectors.toSet()));
        var additions = land.stream().filter(cell -> decision.sow().contains(cell.crop())).toList();
        var admitted = FieldLandAdmission.admit(state, next, home,crop, fields, survey.select(additions), rules);
        next = admitted.sites();
        int selected = 0, planted = 0, reserve = 0; long output = 0, first = Long.MAX_VALUE;
        for (var declaration : next.declarations().values()) if (declaration.settlementId().equals(home) && declaration.kind() == crop) {
            var cycle = next.cycle(declaration.id()); selected += cycle.sowing().cells().size();
            for (var cell : cycle.layout().cells()) {
                var value = cycle.cell(cell.id());
                boolean plant = value.crop() == ResourceFieldCycle.Crop.GROWING || value.crop() == ResourceFieldCycle.Crop.MATURE;
                if (plant) planted++; else if (value.soil().cultivable()) reserve++;
                if (cycle.sowing().cells().contains(cell.id())) {
                    output += FieldAgronomy.yield(state.bootstrap(), crop, cell.crop());
                    first = Math.min(first, estimate.lead(new FieldSupplyCapacity.Cell(cell.crop(), value, true, crop)));
                }
            }
        }
        var reason = admitted.deferred() || remainingDevelopment==0 && decision.expectedOutput()<decision.targetOutput()
                ? CultivationAreaPlanner.Reason.DEVELOPMENT_LIMIT : decision.reason();
        var review = new CultivationReview(crop,atTick, decision.targetOutput(), output, first, horizon,
                selected, planted, reserve, reason);
        var newlySelected=new HashSet<>(selectedPositions(next,home,crop));newlySelected.removeAll(selectedPositions(sites,home,crop));
        return new CropPlan(new Plan(next, admitted.rights(), admitted.declared()),Optional.of(review),newlySelected.size());
    }
    private static Set<BlockPosition> selectedPositions(ResourceSiteState sites,SubjectId home,ResourceSiteKind crop) {
        var result=new HashSet<BlockPosition>();
        for(var declaration:sites.declarations().values())if(declaration.settlementId().equals(home) && declaration.kind()==crop) {
            var cycle=sites.cycle(declaration.id());
            cycle.layout().cells().stream().filter(cell->cycle.sowing().cells().contains(cell.id())).map(ResourceFieldLayout.Cell::crop).forEach(result::add);
        }
        return result;
    }
    private static int pendingPreparations(ResourceSiteState sites,SubjectId home,ResourceSiteKind crop) {
        int pending=0;
        for(var declaration:sites.declarations().values())if(declaration.settlementId().equals(home) && declaration.kind()==crop) {
            var cycle=sites.cycle(declaration.id());
            for(var cell:cycle.layout().cells())if(cycle.sowing().cells().contains(cell.id())
                    && cycle.cell(cell.id()).crop()!=ResourceFieldCycle.Crop.GROWING && cycle.cell(cell.id()).crop()!=ResourceFieldCycle.Crop.MATURE)pending++;
        }
        return pending;
    }
    private CultivationPlanning() { }
}
