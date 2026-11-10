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
    private record CropPlan(Plan plan,Optional<CultivationReview> review,int newSelections,FieldLandAdmission.DeclarationCapacity capacity) { }
    private record CropSelection(List<ResourceSite> fields, FieldDevelopmentLand.Survey survey,
            CultivationAreaPlanner.Decision decision, FieldWorkForecast estimate, CultivationEconomicIntent economic) { }
    private record Inputs(List<Object> values) { private Inputs { values=List.copyOf(values); } }
    private record SelectedCrop(Inputs inputs,CropSelection selection,List<SubjectId> declarations,FieldLandAdmission.DeclarationCapacity capacity) {
        private SelectedCrop { declarations=List.copyOf(declarations); }
    }
    private record CropTurn(ResourceSiteKind crop,int remaining,Optional<SelectedCrop> selected) { }
    /** Ephemeral explanation only; never persisted or consulted by policy. */
    public enum Refusal { NONE, OWNER, BOOTSTRAP, TIME, EXPIRED, ECONOMIC_PLAN, PRIOR_REVIEW, ECONOMIC_DEADLINE,
        FIELD_INPUT, DECLARATION, RETENTION, LAND }
    public record Revalidation(Optional<Plan> plan,Refusal refusal) {
        public Revalidation {
            Objects.requireNonNull(plan);Objects.requireNonNull(refusal);
            if(plan.isPresent()!=(refusal==Refusal.NONE))throw new IllegalArgumentException("inconsistent cultivation assessment");
        }
        private static Revalidation reject(Refusal refusal) { return new Revalidation(Optional.empty(),refusal); }
    }
    /** Private CPU cursor, addressed by the cultivation producer to its settlement.
     * Land discovery yields between bounded slices; no canonical state or physical effect is published. */
    public static final class Preparation {
        private final FrontierWorldState snapshot;
        private final SubjectId home;
        private final long atTick;
        private FrontierWorldState projected;
        private final Map<ResourceSiteKind,CultivationEconomicIntent> intents;
        private final Set<String> blocked;
        private final List<ResourceSiteKind> crops;
        private final List<CropTurn> turns=new ArrayList<>();
        private int remaining,index;
        private FieldDevelopmentLand.Preparation landPreparation;
        private List<ResourceSite> sourceFields;
        private Prepared completed;
        private Preparation(FrontierWorldState state,SubjectId home,long atTick) {
            this.snapshot=state;this.projected=state;this.home=home;this.atTick=atTick;
            var economy=state.companies().goodsTrade().participants().economicState(home);
            intents=economy.accepted().map(SettlementEconomicPlan::cultivations).orElseGet(Map::of);
            blocked=blocked(state,home,atTick);crops=orderedCrops(state,economy,intents,blocked);
            remaining=Math.max(0,state.bootstrap().ruleset().fields().cultivation().orElseThrow().maximumNewCells()
                    -state.bootstrap().ruleset().fields().cultivationCrops().stream()
                        .mapToInt(crop->pendingPreparations(state.resourceSites(),home,crop)).sum());
        }
        public Optional<Prepared> advance() {
            if(completed!=null)return Optional.of(completed);
            if(index<crops.size()) {
                var crop=crops.get(index);var economic=blocked.contains(crop.resourceKind())?null:intents.get(crop);
                if(economic==null)turns.add(new CropTurn(crop,remaining,Optional.empty()));
                else {
                    if(landPreparation==null) {
                        var input=landInput(projected,home,crop,remaining);sourceFields=input.fields();
                        landPreparation=FieldDevelopmentLand.prepare(projected,home,crop,sourceFields,input.limit());
                    }
                    var survey=landPreparation.advance(512);
                    if(survey.isEmpty())return Optional.empty();
                    var inputs=inputs(projected,home,crop);
                    var selection=selectCrop(projected,home,crop,remaining,economic,sourceFields,survey.orElseThrow());
                    var turn=applyCrop(projected,home,crop,atTick,remaining,selection);
                    turns.add(new CropTurn(crop,remaining,Optional.of(new SelectedCrop(inputs,selection,turn.plan().declared(),turn.capacity()))));
                    remaining=Math.max(0,remaining-turn.newSelections());
                    projected=projected.withChanges(FrontierWorldStateUpdate.begin().resourceSites(turn.plan().sites()).siteUses(turn.plan().rights()));
                }
                index++;landPreparation=null;sourceFields=null;
            }
            if(index<crops.size())return Optional.empty();
            completed=new Prepared(snapshot,home,atTick,blocked,turns);projected=null;
            return Optional.of(completed);
        }
    }
    /** Time-free choices and complete owning read evidence, never an old global
     * ResourceSiteState/SiteUseState that could overwrite another settlement. */
    public static final class Prepared {
        private final FrontierBootstrap bootstrap;
        private final SubjectId home;
        private final long atTick;
        private final Optional<SettlementEconomicPlan> economy;
        private final Optional<CultivationReview> prior;
        private final Set<String> blocked;
        private final List<CropTurn> turns;
        private Prepared(FrontierWorldState state,SubjectId home,long atTick,Set<String> blocked,List<CropTurn> turns) {
            bootstrap=state.bootstrap();this.home=home;this.atTick=atTick;this.blocked=Set.copyOf(blocked);this.turns=List.copyOf(turns);
            economy=state.companies().goodsTrade().participants().economicState(home).accepted();
            prior=Optional.ofNullable(state.resourceSites().cultivation().get(home));
        }
        public boolean supportsConditionalAdmission() {
            return turns.stream().flatMap(turn->turn.selected().stream())
                    .allMatch(selected->selected.selection().survey().supportsConditionalAdmission());
        }
        public Revalidation assess(FrontierWorldState current,SubjectId owner,long now) {
            if(!home.equals(owner))return Revalidation.reject(Refusal.OWNER);
            if(bootstrap!=current.bootstrap())return Revalidation.reject(Refusal.BOOTSTRAP);
            if(now<atTick)return Revalidation.reject(Refusal.TIME);
            if(now-atTick>=bootstrap.ruleset().goodsTrade().reviewInterval())return Revalidation.reject(Refusal.EXPIRED);
            if(!economy.equals(current.companies().goodsTrade().participants().economicState(home).accepted()))return Revalidation.reject(Refusal.ECONOMIC_PLAN);
            if(!prior.equals(Optional.ofNullable(current.resourceSites().cultivation().get(home)))
                    || prior.filter(review->review.atTick()>=now).isPresent())return Revalidation.reject(Refusal.PRIOR_REVIEW);
            if(!blocked.equals(blocked(current,home,now)))return Revalidation.reject(Refusal.ECONOMIC_DEADLINE);
            var projected=current;var declared=new ArrayList<SubjectId>();Optional<CultivationReview> primary=Optional.empty();
            for(var turn:turns) {
                if(turn.selected().isEmpty())continue;
                var selected=turn.selected().orElseThrow();
                if(!selected.inputs().equals(inputs(projected,home,turn.crop())))return Revalidation.reject(Refusal.FIELD_INPUT);
                if(selected.capacity()!=FieldLandAdmission.DeclarationCapacity.UNREAD
                        && selected.capacity()!=FieldLandAdmission.declarationCapacity(projected.resourceSites()))return Revalidation.reject(Refusal.RETENTION);
                // New declarations require current absence, including a foreign
                // declaration with a colliding exact ID; no name implies ownership.
                for(var id:selected.declarations())if(projected.resourceSites().declarations().containsKey(id))return Revalidation.reject(Refusal.DECLARATION);
                if(projected.resourceSites().declarations().size()+selected.declarations().size()>ResourceSiteState.MAX_SITES)return Revalidation.reject(Refusal.RETENTION);
                var selection=selected.selection();
                var survey=selection.survey().refresh(projected,home,selection.fields());
                if(survey.isEmpty())return Revalidation.reject(Refusal.LAND);
                var fresh=new CropSelection(selection.fields(),survey.orElseThrow(),selection.decision(),selection.estimate(),selection.economic());
                var applied=applyCrop(projected,home,turn.crop(),now,turn.remaining(),fresh);
                declared.addAll(applied.plan().declared());
                if(applied.review().isPresent() && (primary.isEmpty() || turn.crop()==bootstrap.ruleset().fields().cultivationCrop()))primary=applied.review();
                projected=projected.withChanges(FrontierWorldStateUpdate.begin().resourceSites(applied.plan().sites()).siteUses(applied.plan().rights()));
            }
            var sites=projected.resourceSites();if(primary.isPresent())sites=sites.reviewed(home,primary.orElseThrow());
            var result=new Plan(sites,projected.siteUses(),declared);
            return new Revalidation(Optional.of(CACHE.get(List.of(current),new Key(home,now),()->result)),Refusal.NONE);
        }
    }
    public static Preparation prepare(FrontierWorldState state,SubjectId home,long atTick) {
        if(atTick<0 || state.bootstrap().ruleset().fields().cultivation().isEmpty())throw new IllegalArgumentException("undeclared cultivation preparation");
        FrontierWorldStateSupport.settlement(state.bootstrap(),home);
        return new Preparation(state,home,atTick);
    }
    private static Set<String> blocked(FrontierWorldState state,SubjectId home,long tick) {
        return state.companies().goodsTrade().participants().economicState(home)
                .awaitingResources(tick,state.bootstrap().ruleset().goodsTrade().supplyPlanning().commodities().keySet());
    }
    private static Inputs inputs(FrontierWorldState state,SubjectId home,ResourceSiteKind crop) {
        var values=new ArrayList<Object>();var sites=state.resourceSites();var ids=sites.siteIdsIn(home);
        values.add(ids);
        for(var id:ids) {
            values.add(sites.declarations().get(id));values.add(sites.site(id));values.add(sites.cycle(id));
            values.addAll(sites.cellMutationInputs(id));
            values.add(FacilityFunctionAvailability.mayUse(state,sites.declarations().get(id).facilityId()));
        }
        values.add(state.humanPopulation().schedule(home));
        values.add(FieldWorkForecast.workers(state,home,crop));values.add(FieldWorkForecast.storagePositions(state,home,crop));
        return new Inputs(values);
    }
    private static Plan plan(FrontierWorldState state,SubjectId home,long atTick) {
        var projected=state;var declared=new ArrayList<SubjectId>();Optional<CultivationReview> primary=Optional.empty();
        var economicState=state.companies().goodsTrade().participants().economicState(home);
        var intents=economicState.accepted().map(SettlementEconomicPlan::cultivations).orElseGet(Map::of);
        var blocked=economicState.awaitingResources(atTick,state.bootstrap().ruleset().goodsTrade().supplyPlanning().commodities().keySet());
        int pending=state.bootstrap().ruleset().fields().cultivationCrops().stream().mapToInt(crop->pendingPreparations(state.resourceSites(),home,crop)).sum();
        int remaining=Math.max(0,state.bootstrap().ruleset().fields().cultivation().orElseThrow().maximumNewCells()-pending);
        var ordered=orderedCrops(state,economicState,intents,blocked);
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
    private static List<ResourceSiteKind> orderedCrops(FrontierWorldState state,SettlementEconomicPlanningState economicState,
            Map<ResourceSiteKind,CultivationEconomicIntent> intents,Set<String> blocked) {
        var priorities=new EnumMap<ResourceSiteKind,io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPriority>(ResourceSiteKind.class);
        for(var crop:state.bootstrap().ruleset().fields().cultivationCrops()) {
            var intent=intents.get(crop);long target=intent==null || blocked.contains(crop.resourceKind())?0:Math.max(intent.desiredOutput(),intent.safetyOutput());
            var priority=io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPriority.from(target,target,
                    economicState.accepted().map(plan->plan.complete().require(crop.resourceKind())),state.bootstrap().ruleset().goodsTrade().supplyPlanning().require(crop.resourceKind()).leadTicks());
            if(intent!=null && !intent.safe())priority=new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPriority(
                    io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPriority.Tier.CRITICAL,Math.min(priority.deadlineTicks(),intent.horizonTicks()),target,target);
            priorities.put(crop,priority);
        }
        return state.bootstrap().ruleset().fields().cultivationCrops().stream().sorted(Comparator.<ResourceSiteKind,io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPriority>comparing(priorities::get)
                .thenComparingInt(ResourceSiteKind::wireTag)).toList();
    }
    private static CropPlan planCrop(FrontierWorldState state, SubjectId home,ResourceSiteKind crop, long atTick,int remainingDevelopment,CultivationEconomicIntent economic) {
        if(economic==null)return new CropPlan(new Plan(state.resourceSites(),state.siteUses(),List.of()),Optional.empty(),0,FieldLandAdmission.DeclarationCapacity.UNREAD);
        return applyCrop(state,home,crop,atTick,remainingDevelopment,selectCrop(state,home,crop,remainingDevelopment,economic));
    }
    private static CropSelection selectCrop(FrontierWorldState state, SubjectId home,ResourceSiteKind crop,
            int remainingDevelopment,CultivationEconomicIntent economic) {
        var input=landInput(state,home,crop,remainingDevelopment);
        return selectCrop(state,home,crop,remainingDevelopment,economic,input.fields(),
                FieldDevelopmentLand.survey(state,home,crop,input.fields(),input.limit()));
    }
    private record LandInput(List<ResourceSite> fields,int limit) { }
    private static LandInput landInput(FrontierWorldState state,SubjectId home,ResourceSiteKind crop,int remainingDevelopment) {
        var rules = state.bootstrap().ruleset().fields().cultivation().orElseThrow();
        var sites = state.resourceSites();
        var fields = sites.siteIdsIn(home).stream().map(state::resourceSite).filter(field -> field.kind() == crop)
                .filter(field -> FacilityFunctionAvailability.mayUse(state, field.facilityId()))
                .filter(field -> { var phase = sites.site(field.id()).phase(); return phase == ResourceSitePhase.GROWING
                        || phase == ResourceSitePhase.READY || phase == ResourceSitePhase.HARVESTING; })
                .sorted(Comparator.comparing(ResourceSite::id)).toList();
        int area = sites.siteIdsIn(home).stream().mapToInt(id -> sites.cycle(id).layout().cells().size()).sum();
        return new LandInput(fields,Math.min(remainingDevelopment,Math.max(0,rules.maximumCells()-area)));
    }
    private static CropSelection selectCrop(FrontierWorldState state,SubjectId home,ResourceSiteKind crop,
            int remainingDevelopment,CultivationEconomicIntent economic,List<ResourceSite> fields,FieldDevelopmentLand.Survey survey) {
        survey.require(state,home,fields);
        var rules=state.bootstrap().ruleset().fields().cultivation().orElseThrow();var sites=state.resourceSites();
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
        return new CropSelection(fields,survey,decision,estimate,economic);
    }
    private static CropPlan applyCrop(FrontierWorldState state,SubjectId home,ResourceSiteKind crop,long atTick,
            int remainingDevelopment,CropSelection selection) {
        var sites=state.resourceSites();var rules=state.bootstrap().ruleset().fields().cultivation().orElseThrow();
        var fields=selection.fields();var survey=selection.survey();var land=survey.cells();
        var decision=selection.decision();var estimate=selection.estimate();long horizon=selection.economic().horizonTicks();
        var next = sites;
        // Existing plants and current effects survive contraction. Only their next sowing permission changes.
        for (var field : fields) next = next.planSowing(field.id(), field.layout().cells().stream()
                .filter(cell -> decision.sow().contains(cell.crop())).map(ResourceFieldLayout.Cell::id).collect(java.util.stream.Collectors.toSet()));
        var additions = land.stream().filter(cell -> decision.sow().contains(cell.crop())).toList();
        var admitted = FieldLandAdmission.admit(state, next, home,crop, fields, survey.select(additions), rules);
        next = admitted.sites();
        int selected = 0, planted = 0, reserve = 0; long output = 0, first = Long.MAX_VALUE;
        for (var id : next.siteIdsIn(home)) {
            var declaration=next.declarations().get(id);if(declaration.kind()!=crop)continue;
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
        return new CropPlan(new Plan(next, admitted.rights(), admitted.declared()),Optional.of(review),newlySelected.size(),admitted.capacity());
    }
    private static Set<BlockPosition> selectedPositions(ResourceSiteState sites,SubjectId home,ResourceSiteKind crop) {
        var result=new HashSet<BlockPosition>();
        for(var id:sites.siteIdsIn(home)) {
            var declaration=sites.declarations().get(id);if(declaration.kind()!=crop)continue;
            var cycle=sites.cycle(declaration.id());
            cycle.layout().cells().stream().filter(cell->cycle.sowing().cells().contains(cell.id())).map(ResourceFieldLayout.Cell::crop).forEach(result::add);
        }
        return result;
    }
    private static int pendingPreparations(ResourceSiteState sites,SubjectId home,ResourceSiteKind crop) {
        int pending=0;
        for(var id:sites.siteIdsIn(home)) {
            var declaration=sites.declarations().get(id);if(declaration.kind()!=crop)continue;
            var cycle=sites.cycle(declaration.id());
            for(var cell:cycle.layout().cells())if(cycle.sowing().cells().contains(cell.id())
                    && cycle.cell(cell.id()).crop()!=ResourceFieldCycle.Crop.GROWING && cycle.cell(cell.id()).crop()!=ResourceFieldCycle.Crop.MATURE)pending++;
        }
        return pending;
    }
    private CultivationPlanning() { }
}
