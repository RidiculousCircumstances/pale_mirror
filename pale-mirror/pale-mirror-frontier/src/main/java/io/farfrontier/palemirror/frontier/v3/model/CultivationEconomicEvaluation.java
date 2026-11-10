package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicRequirements;
import java.util.*;

/** Explicit hypothetical land option of the economic review owner, not a query or reducer. */
public final class CultivationEconomicEvaluation {
    public static Map<ResourceSiteKind,CultivationEconomicIntent> evaluateAll(FrontierWorldState state,SubjectId home,long tick) {
        var preparation=prepare(state,home,tick);
        for(;;) {
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("cultivation forecast interrupted");
            var result=preparation.advance();if(result.isPresent())return result.orElseThrow();
        }
    }
    public static Preparation prepare(FrontierWorldState state,SubjectId home,long tick) {
        return new Preparation(state,home,tick);
    }
    /** Hypothetical options stay private to the economic owner. The land cursor
     * is retained directly, so shared memo eviction cannot restart its flood. */
    public static final class Preparation {
        private final FrontierWorldState state;
        private final SubjectId home;
        private final long tick;
        private final List<ResourceSiteKind> crops;
        private final Map<ResourceSiteKind,CultivationEconomicIntent> result=new EnumMap<>(ResourceSiteKind.class);
        private int index;
        private LandInput input;
        private FieldDevelopmentLand.Preparation land;
        private Map<ResourceSiteKind,CultivationEconomicIntent> completed;
        private Preparation(FrontierWorldState state,SubjectId home,long tick) {
            this.state=state;this.home=home;this.tick=tick;
            crops=enabled(state)?List.copyOf(state.bootstrap().ruleset().fields().cultivationCrops()):List.of();
        }
        public Optional<Map<ResourceSiteKind,CultivationEconomicIntent>> advance() {
            if(completed!=null)return Optional.of(completed);
            if(index<crops.size()) {
                var crop=crops.get(index);
                if(land==null) {
                    input=landInput(state,home,crop);
                    land=FieldDevelopmentLand.prepare(state,home,crop,input.fields(),input.limit());
                }
                var survey=land.advance(512);if(survey.isEmpty())return Optional.empty();
                evaluate(state,home,tick,crop,input.fields(),survey.orElseThrow()).ifPresent(value->result.put(crop,value));
                index++;land=null;input=null;
            }
            if(index<crops.size())return Optional.empty();
            completed=Map.copyOf(result);return Optional.of(completed);
        }
    }
    private static boolean enabled(FrontierWorldState state) {
        return state.bootstrap().ruleset().fields().cultivation().isPresent()
                && state.bootstrap().ruleset().goodsTrade().supplyPlanning().economics().isPresent();
    }
    public static Optional<CultivationEconomicIntent> evaluate(FrontierWorldState state,SubjectId home,long tick) {
        return evaluate(state,home,tick,state.bootstrap().ruleset().fields().cultivationCrop());
    }
    public static Optional<CultivationEconomicIntent> evaluate(FrontierWorldState state, SubjectId home, long atTick,ResourceSiteKind crop) {
        if(!enabled(state))return Optional.empty();
        var input=landInput(state,home,crop);
        return evaluate(state,home,atTick,crop,input.fields(),FieldDevelopmentLand.survey(state,home,crop,input.fields(),input.limit()));
    }
    private record LandInput(List<ResourceSite> fields,int limit) { }
    private static LandInput landInput(FrontierWorldState state,SubjectId home,ResourceSiteKind crop) {
        var rules = state.bootstrap().ruleset().fields().cultivation().orElseThrow();
        var sites = state.resourceSites();
        var fields = state.resourceSiteDescriptors().values().stream().filter(field -> field.settlementId().equals(home) && field.kind() == crop)
                .filter(field -> FacilityFunctionAvailability.mayUse(state, field.facilityId()))
                .filter(field -> { var phase = sites.site(field.id()).phase(); return phase == ResourceSitePhase.GROWING
                        || phase == ResourceSitePhase.READY || phase == ResourceSitePhase.HARVESTING; })
                .sorted(Comparator.comparing(ResourceSite::id)).toList();
        int area = state.resourceSiteDescriptors().values().stream().filter(field -> field.settlementId().equals(home) && field.kind() == crop)
                .mapToInt(field -> field.layout().cells().size()).sum();
        return new LandInput(fields,Math.max(0,rules.maximumCells()-area));
    }
    private static Optional<CultivationEconomicIntent> evaluate(FrontierWorldState state,SubjectId home,long atTick,
            ResourceSiteKind crop,List<ResourceSite> fields,FieldDevelopmentLand.Survey survey) {
        survey.require(state,home,fields);
        var sites=state.resourceSites();var land=survey.cells();
        var possible = new ArrayList<FieldSupplyCapacity.Cell>();
        for (var field : fields) for (var cell : field.layout().cells()) {
            var condition = sites.cycle(field.id()).cell(cell.id());
            if (!sites.hasPendingCellMutation(field.id(), cell.id())) possible.add(new FieldSupplyCapacity.Cell(cell.crop(), condition, true, field.kind()));
        }
        for (var cell : land) possible.add(new FieldSupplyCapacity.Cell(cell.crop(),
                new ResourceFieldCycle.CellState(cell.condition(), ResourceFieldCycle.Crop.ABSENT, 0, false, false), true, crop));
        var participant = state.companies().goodsTrade().participants().participants().get(home);
        var view = GoodsParticipantView.observe(state, participant);
        var otherCrops=FieldSupplyCapacity.installedCells(state,home).stream().filter(cell->cell.kind()!=crop).toList();
        var optionCells=new ArrayList<>(otherCrops);optionCells.addAll(possible);
        var option = SettlementSupplyPlanning.assessCultivation(state, home, view.residents(), view.stocks(), optionCells, true, atTick);
        var economy = option.economy().orElseThrow();
        // Current funded interest may use already developed soil. Only development
        // of new land needs a sustained signal, not ordinary sowing or production.
        var existingCells = possible.subList(0, possible.size() - land.size());
        var currentCells=new ArrayList<>(otherCrops);currentCells.addAll(existingCells);
        var current = SettlementSupplyPlanning.assessCultivation(state, home, view.residents(), view.stocks(), currentCells, atTick);
        long horizon = economy.horizonTicks();
        var basis = SettlementReservePlanning.basis(state, home, atTick);
        var reserves = SettlementReservePlanning.read(state, home, atTick);
        long restart = reserves.get(crop.resourceKind()).timing().leadTicks();
        var arrivals = SettlementDeliveryForecast.read(state, participant);
        var required = new TreeMap<String, Long>(); var covered = new TreeMap<String, Long>();
        basis.needs().forEach((item, need) -> {
            required.put(item, Math.addExact(need.immediate(), Math.addExact(need.consumption().over(restart), reserves.get(item).protectedQuantity())));
            covered.put(item, Math.addExact(view.stocks().get(item).unclaimedInStorage(), arrivals.getOrDefault(item, List.of()).stream()
                    .filter(arrival -> arrival.afterTicks() <= restart).mapToLong(arrival -> arrival.quantity()).sum()));
        });
        long safety = new EconomicRequirements().net(required, covered, basis.flows(), Map.of()).missing().get(crop.resourceKind());
        // This crop's dated net requirement owns its restart decision; an unrelated shortage cannot invent a crop quota.
        boolean safe = safety==0;
        var forecast = new FieldWorkForecast(state,home,FieldWorkForecast.workers(state,home,crop),crop,false,FieldWorkForecast.storagePositions(state,home,crop));
        long existingOutput = possible.subList(0, possible.size() - land.size()).stream()
                .filter(cell -> forecast.lead(cell) <= horizon)
                .mapToLong(cell -> FieldAgronomy.yield(state.bootstrap(), crop, cell.crop())).sum();
        long desired = Math.max(economy.additionalProduction().get(crop.resourceKind()), Math.min(existingOutput,
                current.economy().orElseThrow().additionalProduction().get(crop.resourceKind())));
        return Optional.of(new CultivationEconomicIntent(desired, safety, horizon, safe));
    }
    private CultivationEconomicEvaluation() { }
}
