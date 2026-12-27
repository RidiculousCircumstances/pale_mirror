package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.agriculture.CultivationAreaPlanner;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate;

/** Resumable land choice using current owner facts and existing area/work arithmetic. No inventory or crop mutation. */
public final class CultivationLandPlanning {
    /** Last computed advice only; neither an admission nor a second land authority. */
    public record Observation(ResourceSiteKind crop, long missingOutput, int workers, int stores, int newCellLimit,
            int originStarts, int surveyedCells, int candidateCells, long minimumHarvestTicks, long horizonTicks,
            int sowCells, CultivationAreaPlanner.Reason selection, String outcome, Rate consumption, Rate requiredRenewal, Rate selectedRenewal,
            FieldDevelopmentLand.SearchObservation search) {
        public boolean needsProspecting() {
            return newCellLimit > 0 && (missingOutput > 0 || selectedRenewal.compareTo(requiredRenewal) < 0)
                    && Set.of("NO_REGISTERED_PARCEL_IN_RANGE", "NO_REACHABLE_CELLS_FOUND", "NO_SUITABLE_CONFIRMED_CELLS",
                            "UNCONFIRMED_APPROACHES", "SEARCH_LIMIT_REACHED").contains(outcome);
        }
    }
    public record Result(ResourceSiteState fields, Optional<LandUseOwnerState.Admit> request, Observation observation) { }
    private final FieldDevelopmentLand.Input input;
    private final CultivationOwnerState owner;
    private final long missing;
    private final Rate consumption;
    private Rate requiredRenewal = Rate.ZERO;
    private final ResourceSiteKind crop;
    private final List<ResourceSite> fields;
    private final FieldWorkForecast forecast;
    private final FieldDevelopmentLand.Preparation survey;
    private Result completed;
    private final int workerCount, storeCount, newCellLimit;
    private FieldDevelopmentLand.Survey proof;
    public CultivationLandPlanning(FieldDevelopmentLand.Input input, CultivationOwnerState owner, ResourceSiteKind crop, long missing, Rate consumption,
            List<ResidentProfile> workers, SettlementDailySchedule schedule, List<BlockPosition> storagePositions) {
        this.input = input; this.owner = owner; this.missing = missing; this.consumption = Objects.requireNonNull(consumption); this.crop = Objects.requireNonNull(crop);
        input.bootstrap().ruleset().fields().require(crop);
        if (missing < 0) throw new IllegalArgumentException("negative crop demand");
        if (input.resourceSites() != owner.fields() || workers.stream().anyMatch(worker -> !worker.settlementId().equals(owner.owner().subject())))
            throw new IllegalArgumentException("cultivation advice lost its current owner or worker view");
        fields = owner.fields().descriptors(input.bootstrap()).values().stream().filter(field -> field.kind() == crop).sorted(Comparator.comparing(ResourceSite::id)).toList();
        forecast = new FieldWorkForecast(input.bootstrap(), schedule, workers, crop, Optional.empty(), storagePositions, input.surveys());
        var rules = input.bootstrap().ruleset().fields().cultivation().orElseThrow();
        int area = owner.fields().cycles().values().stream().mapToInt(field -> field.layout().cells().size()).sum();
        int limit = workers.isEmpty() || missing == 0 && consumption.compareTo(Rate.ZERO) == 0 ? 0 : Math.min(rules.maximumNewCells(), Math.max(0, rules.maximumCells() - area));
        workerCount = workers.size(); storeCount = storagePositions.size(); newCellLimit = limit;
        survey = FieldDevelopmentLand.prepare(input, owner.owner().subject(), crop, fields, limit, limit == 0 ? 0 : need(rules));
    }
    /** New cells this crop still wants beyond its own, in whole development turns so that a small change of demand does
     * not repeat the land search. */
    private int need(io.farfrontier.palemirror.frontier.v3.model.agriculture.CultivationRules rules) {
        var own = fields.stream().flatMap(field -> field.layout().cells().stream()).map(ResourceFieldLayout.Cell::crop).toList();
        var sample = own.stream().filter(cell -> input.yield(crop, cell) > 0).findFirst();
        if (sample.isEmpty()) return rules.maximumNewCells() * 2;
        long period = 1_000L * input.bootstrap().ruleset().residentLife().dayTicks();
        long one = forecast.renewal(new FieldSupplyCapacity.Cell(sample.orElseThrow(),
                new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false), true, crop)).over(period);
        long missingCells = Math.max(0, Math.ceilDiv(renewalWanted().over(period), Math.max(1, one)) - own.size());
        long turns = Math.max(1, Math.ceilDiv(missingCells, rules.maximumNewCells()));
        return (int) Math.min(rules.maximumCells(), turns * rules.maximumNewCells());
    }
    private long horizon() {
        var policy = input.bootstrap().ruleset(); long day = policy.residentLife().dayTicks();
        long stability = Math.multiplyExact((long) policy.fields().cultivation().orElseThrow().stableDemandDays(), day);
        // Demand stability governs investment, not the biological deadline.
        // Use the same registered economic horizon as supply assessment so a
        // viable slow crop is not excluded before a farmer can be appointed.
        return Math.max(stability, policy.goodsTrade().supplyPlanning().economics()
                .map(economics -> Math.multiplyExact(day, economics.horizonDays())).orElse(day));
    }
    /** Standing crop capacity must renew the consumed flow. A finite reserve
     * deficit adds recovery work over the already registered horizon; these
     * potential rates never become ready stock or dated incoming supplies. */
    private Rate renewalWanted() {
        return consumption.compareTo(Rate.ZERO) == 0 ? Rate.ZERO : consumption.plus(Rate.of(missing, horizon()));
    }
    public boolean geometryInputsUnchanged(FrontierWorldState before, FrontierWorldState after) {
        return proof != null && proof.geometryInputsUnchanged(before, after);
    }
    public boolean current(FieldDevelopmentLand.Input actual) {
        if (completed == null || proof == null || !CultivationOwnerState.sameLand(actual.resourceSites(), owner.fields())) return false;
        if (completed.request().isPresent() && completed.request().orElseThrow().areas().entrySet().stream().anyMatch(entry -> entry.getValue().stream()
                .anyMatch(area -> !actual.siteUses().available(area, entry.getKey().kind(), owner.owner().subject())))) return false;
        return proof.refreshSelected(actual, owner.owner().subject(), fields).isPresent();
    }
    public Optional<Result> advance(int budget) {
        if (completed != null) return Optional.of(completed);
        var result = survey.advance(budget); if (result.isEmpty()) return Optional.empty();
        var selected = result.orElseThrow(); proof = selected; var rules = input.bootstrap().ruleset().fields().cultivation().orElseThrow();
        var candidates = new ArrayList<CultivationAreaPlanner.Cell>();
        for (var field : fields) {
            var cycle = owner.fields().cycle(field.id());
            for (var cell : field.layout().cells()) {
                var value = cycle.cell(cell.id());
                if (!value.soil().cultivable() || value.crop() == ResourceFieldCycle.Crop.OBSTRUCTED || value.workAccessBlocked()
                        || input.yield(crop,cell.crop())<=0) continue;
                boolean planted = value.crop() == ResourceFieldCycle.Crop.GROWING || value.crop() == ResourceFieldCycle.Crop.MATURE;
                var source = new FieldSupplyCapacity.Cell(cell.crop(), value, true, crop);
                candidates.add(new CultivationAreaPlanner.Cell(cell.crop(), planted ? CultivationAreaPlanner.Land.PLANTED : CultivationAreaPlanner.Land.RESERVE,
                        input.yield(crop, cell.crop()), forecast.lead(source),
                        cycle.sowing().cells().contains(cell.id()), !planted && cycle.sowing().cells().contains(cell.id()), forecast.renewal(source)));
            }
        }
        for (var cell : selected.cells()) {
            var source = new FieldSupplyCapacity.Cell(cell.crop(), new ResourceFieldCycle.CellState(cell.condition(), ResourceFieldCycle.Crop.ABSENT, 0, false, false), true, crop);
            candidates.add(new CultivationAreaPlanner.Cell(cell.crop(), CultivationAreaPlanner.Land.NEW,
                    input.yield(crop, cell.crop()), forecast.lead(source), false, false, forecast.renewal(source)));
        }
        boolean safe = missing == 0 && consumption.compareTo(Rate.ZERO) == 0;
        long horizon = horizon();
        requiredRenewal = renewalWanted();
        var decision = new CultivationAreaPlanner().plan(new CultivationAreaPlanner.Request(missing, missing, horizon, missing > 0, safe,
                rules, candidates, rules.maximumNewCells(), requiredRenewal));
        var next = owner.fields();
        for (var field : fields) next = next.planSowing(field.id(), field.layout().cells().stream().filter(cell -> decision.sow().contains(cell.crop()))
                .map(ResourceFieldLayout.Cell::id).collect(java.util.stream.Collectors.toSet()));
        var added = selected.cells().stream().filter(cell -> decision.sow().contains(cell.crop())).toList();
        if (added.isEmpty()) { completed = new Result(next, Optional.empty(), observation(selected, candidates, decision, horizon, selected.emptyReason())); return Optional.of(completed); }
        proof = selected.select(added);
        var admitted = FieldLandAdmission.admit(input, next, owner.owner().subject(), crop, fields, selected.select(added), rules);
        if (admitted.deferred()) { completed = new Result(next, Optional.empty(), observation(selected, candidates, decision, horizon, "ADMISSION_DEFERRED")); return Optional.of(completed); }
        var operations = new HashMap<SiteUseState.Operation, Set<SubjectId>>();
        for (var field : admitted.sites().declarations().values()) {
            var operation = new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, field.id());
            var areas = admitted.rights().operations().getOrDefault(operation, Set.of()).stream().map(SiteUseState.Grant::area).collect(java.util.stream.Collectors.toSet());
            if (!areas.isEmpty()) operations.put(operation, areas);
        }
        completed = new Result(admitted.sites(), Optional.of(new LandUseOwnerState.Admit(owner.owner().subject(), operations)),
                observation(selected, candidates, decision, horizon, "ADMISSION_PREPARED"));
        return Optional.of(completed);
    }
    private Observation observation(FieldDevelopmentLand.Survey survey, List<CultivationAreaPlanner.Cell> candidates,
            CultivationAreaPlanner.Decision decision, long horizon, String outcome) {
        return new Observation(crop, missing, workerCount, storeCount, newCellLimit, survey.originStartCount(),
                survey.cells().size(), candidates.size(), candidates.stream().mapToLong(CultivationAreaPlanner.Cell::harvestAfterTicks).min().orElse(-1),
                horizon, decision.sow().size(), decision.reason(), outcome, consumption, requiredRenewal,
                candidates.stream().filter(cell -> decision.sow().contains(cell.position())).map(CultivationAreaPlanner.Cell::renewal).reduce(Rate.ZERO, Rate::plus),
                survey.searchObservation());
    }

}
