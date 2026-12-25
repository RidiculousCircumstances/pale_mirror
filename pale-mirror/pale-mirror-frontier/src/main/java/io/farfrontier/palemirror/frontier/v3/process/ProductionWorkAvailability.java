package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Production owns all three station-work admissions. A missing task or even
 * the absence of raw input proves refusal without market or route discovery. */
final class ProductionWorkAvailability {
    static boolean available(FrontierWorldState state, ResidentProfile resident, long tick) {
        return BakeryJobAdmission.availableWork(state, resident, tick)
                || EquipmentJobAdmission.availableWork(state, resident, tick) || StockJobAdmission.availableWork(state, resident, tick);
    }
    private static boolean pending(FrontierWorldState state, SubjectId home) {
        return state.strategicPlans().tasksOwnedBy(home).stream().anyMatch(task -> task.ownerId().equals(home)
                && task.kind() == StrategicTaskKind.PRODUCE_AT_STATION && task.status() == StrategicTaskStatus.PENDING);
    }
    /** Productive stock is a conservative superset of immediately usable input:
     * it includes station ports, retained claims and carried stock. If even that
     * lacks an ingredient for every recipe, none of this family's admissions
     * can work. Alternatives deliberately overestimate supply: this is a cheap
     * necessary condition, not another recipe-allocation solver on the writer.
     * Company own-account baking must be included without mixing legal titles. */
    private static boolean materialsAbsent(FrontierWorldState state, SubjectId home) {
        var recipes = state.bootstrap().ruleset().production().recipes();
        var kinds = recipes.stream().flatMap(recipe -> recipe.ingredients().stream())
                .flatMap(input -> input.acceptedItems().stream()).collect(java.util.stream.Collectors.toSet());
        var owners = new HashSet<SubjectId>(); owners.add(home);
        state.companies().companies().values().stream().filter(company -> company.settlementId().equals(home)
                && company.purpose() == CompanyPurpose.WORKS).forEach(company -> owners.add(company.id()));
        for (var owner : owners) {
            var quantities = new HashMap<String, Integer>();
            for (var kind : kinds) quantities.put(kind, (int) Math.min(64, ProductiveResourceStock.held(state.inventory(), owner, kind)));
            if (recipes.stream().anyMatch(recipe -> recipe.ingredients().stream().allMatch(input -> input.acceptedItems().stream()
                    .mapToLong(kind -> quantities.getOrDefault(kind, 0)).sum() >= input.quantity()))) return false;
        }
        return true;
    }
    private static boolean unavailableWithoutDiscovery(FrontierWorldState state, SubjectId home) {
        return !pending(state, home) || materialsAbsent(state, home);
    }
    static Optional<ResidentWorkAvailabilityPort.Read> read(FrontierWorldState state, ResidentProfile resident, long tick) {
        var calculation = prepare(state, resident, tick);
        while (!calculation.advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.inline())) {
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException("production opportunity interrupted");
        }
        return calculation.result();
    }
    static ResidentWorkAvailabilityPort.ReadCalculation prepare(FrontierWorldState state, ResidentProfile resident, long tick) {
        return new ResidentWorkAvailabilityPort.ReadCalculation() {
            private boolean initialized, done;
            private ResidentWorkAvailabilityPort.ReadCalculation baking;
            private Optional<ResidentWorkAvailabilityPort.Read> result = Optional.empty();
            public boolean advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget budget) {
                if (done) return true;
                if (!initialized) {
                    if (!budget.tryAcquire()) return false;
                    initialized = true;
                    if (unavailableWithoutDiscovery(state, resident.settlementId())) {
                        result = Optional.of(new ResidentWorkAvailabilityPort.Read(state.bootstrap(), resident, ResidentWorkKind.PRODUCTION, tick,
                                false, Optional.empty(), (current, now) -> unavailableWithoutDiscovery(current, resident.settlementId())));
                        done = true; return true;
                    }
                    baking = BakeryJobAdmission.prepareAvailability(state, resident, tick);
                    return false;
                }
                // The family owns its budget: consuming a second dispatch step here
                // would starve it when a revoked grant permits just one operation.
                if (!baking.advance(budget)) return false;
                var answer = baking.result();
                if (answer.isEmpty() || answer.orElseThrow().available()) result = answer;
                else if (!hasOtherPendingWork(state, resident.settlementId())) {
                    var refusal = answer.orElseThrow();
                    result = Optional.of(new ResidentWorkAvailabilityPort.Read(state.bootstrap(), resident, ResidentWorkKind.PRODUCTION, tick, false,
                            refusal.recheckAt(), (current, now) -> !hasOtherPendingWork(current, resident.settlementId()) && refusal.current(current, now)));
                }
                done = true; return true;
            }
            public Optional<ResidentWorkAvailabilityPort.Read> result() {
                if (!done) throw new IllegalStateException("production opportunity calculation is not complete");
                return result;
            }
        };
    }
    private static boolean hasOtherPendingWork(FrontierWorldState state, SubjectId home) {
        return state.strategicPlans().tasksOwnedBy(home).stream().filter(task -> task.kind() == StrategicTaskKind.PRODUCE_AT_STATION
                && task.status() == StrategicTaskStatus.PENDING).anyMatch(task -> {
                    var kind = state.strategicPlans().objectives().get(task.objectiveId()).kind();
                    return kind != StrategicObjectiveKind.SETTLEMENT_PRODUCE_BREAD && kind != StrategicObjectiveKind.SETTLEMENT_COMPANY_PRODUCTION;
                });
    }
    private ProductionWorkAvailability() { }
}
