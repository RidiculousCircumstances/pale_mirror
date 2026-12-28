package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.ExactItemStack;
import io.farfrontier.palemirror.frontier.v3.model.ResourceCustody;
import java.util.*;

/** Read-only observations for the currently selected production review. A
 * difference in advice is not evidence of a useful physical effect. */
final class FrontierV3ReplanEvidence {
    enum Cause { CURRENT_SUPPLY_CHANGED, OPTIONAL_REFINEMENT, RECONSIDER, BASIS_CHANGED, AUDIT_DUE, NO_ASSESSMENT,
        FORECAST_DUE, PREPARATION_CHANGED, UNBACKED_REMAINDER, LOCAL_ALLOWANCE_RENEWAL, SOURCE_LOST,
        PROGRAMME_EXPIRED, FOOD_DEFICIT }
    enum FullReviewOrigin { NONE, LOCAL_PREFIX_ACCEPTED, CURRENT_SUPPLY_STARTED }
    enum PlanField { STEPS, ALLOCATIONS, SOURCES, CONSUMPTIONS, TARGETS, SHORTFALLS, CHAIN, SUPPLY, URGENT_FLOORS,
        MANAGED_STOCK, MATERIAL_PROGRAMME_IDENTITY }
    record Reasons(boolean currentSupply, boolean optional, boolean reconsider, boolean basisChanged, boolean audit,
            boolean noAssessment, boolean forecast, boolean preparation, boolean unbacked, boolean localAllowance,
            boolean sourceLost, boolean expired, boolean foodDeficit, Set<Cause> notEvaluated) {
        Reasons {
            notEvaluated = Set.copyOf(notEvaluated);
        }
        Reasons(boolean currentSupply, boolean optional, boolean reconsider, boolean basisChanged, boolean audit,
                boolean noAssessment, boolean forecast, boolean preparation, boolean unbacked, boolean localAllowance,
                boolean sourceLost, boolean expired, boolean foodDeficit) {
            this(currentSupply, optional, reconsider, basisChanged, audit, noAssessment, forecast, preparation,
                    unbacked, localAllowance, sourceLost, expired, foodDeficit, Set.of());
        }
        Reasons withNotEvaluated(Set<Cause> causes) {
            return new Reasons(currentSupply, optional, reconsider, basisChanged, audit, noAssessment, forecast,
                    preparation, unbacked, localAllowance, sourceLost, expired, foodDeficit, causes);
        }
        String preferredDomestic() {
            return optional ? "OPTIONAL_REFINEMENT" : reconsider ? "RECONSIDER" : basisChanged ? "BASIS_CHANGED"
                    : audit ? "AUDIT_DUE" : noAssessment ? "NO_ASSESSMENT" : null;
        }
        /** The accepted plan still holds and is carried out step by step; only small facts moved or its turn came round.
         * Such a review may wait for its interval. Lost sources, an expired plan or a missing assessment may not. */
        boolean routine() {
            return !currentSupply && !optional && !reconsider && !noAssessment && !preparation && !sourceLost && !expired && (basisChanged || audit);
        }
        Set<Cause> all() {
            var result = EnumSet.noneOf(Cause.class);
            if (currentSupply) result.add(Cause.CURRENT_SUPPLY_CHANGED);
            if (optional) result.add(Cause.OPTIONAL_REFINEMENT);
            if (reconsider) result.add(Cause.RECONSIDER);
            if (basisChanged) result.add(Cause.BASIS_CHANGED);
            if (audit) result.add(Cause.AUDIT_DUE);
            if (noAssessment) result.add(Cause.NO_ASSESSMENT);
            if (forecast) result.add(Cause.FORECAST_DUE);
            if (preparation) result.add(Cause.PREPARATION_CHANGED);
            if (unbacked) result.add(Cause.UNBACKED_REMAINDER);
            if (localAllowance) result.add(Cause.LOCAL_ALLOWANCE_RENEWAL);
            if (sourceLost) result.add(Cause.SOURCE_LOST);
            if (expired) result.add(Cause.PROGRAMME_EXPIRED);
            if (foodDeficit) result.add(Cause.FOOD_DEFICIT);
            return Set.copyOf(result);
        }
    }
    record Difference(boolean priorPresent, Set<PlanField> fields, boolean stepIdentitiesChanged) {
        Difference { fields = Set.copyOf(fields); }
        /** The material programme includes witness bindings, so an identity
         * difference cannot alone classify the calculation as beneficial. */
        String quality() {
            if (!priorPresent) return "NO_PRIOR_PLAN";
            if (fields.isEmpty()) return "SAME_OBSERVED_TERMS";
            return fields.equals(Set.of(PlanField.MATERIAL_PROGRAMME_IDENTITY)) ? "UNRESOLVED_WITNESS_IDENTITY" : "CHANGED_OBSERVED_TERMS";
        }
    }
    private record PreparationTerms(int batches, Map<String, Integer> materials, Optional<ExactItemStack> maintenance) {
        PreparationTerms(StationSupplyOrder order) { this(order.batches(), order.materials(), order.maintenance()); }
    }
    private record StepTerms(CanonicalOwnerId producer, String recipe, SettlementProductionPlan.Phase phase,
            ResourceCustody.Container input, Optional<ResourceCustody.Container> fuelPort, Map<String, Integer> materials, Optional<PreparationTerms> preparation,
            Map<String, Long> fuels, Optional<String> preferredFuel, long heat, long currentHeat, Map<String, Long> dependencies) {
        StepTerms(SettlementProductionPlan.Step step) {
            this(step.producer(), step.recipe().value(), step.phase(), step.input(), step.fuelPort(), step.materials(),
                    step.preparation().map(PreparationTerms::new), step.fuels(), step.preferredFuel(), step.heat(), step.currentHeat(), step.dependencies());
        }
    }
    private record AllocationTerms(int step, boolean required, Map<String, Long> materials, Map<String, Long> fuel,
            int batches, Map<String, Integer> operationMaterials) { }
    private static List<AllocationTerms> allocations(SettlementProductionPlan plan) {
        var positions = new HashMap<SubjectId, Integer>();
        for (int index = 0; index < plan.steps().size(); index++) positions.put(plan.steps().get(index).id(), index);
        return plan.allocations().stream().map(group -> new AllocationTerms(positions.get(group.step()), group.required(), group.materials(),
                group.fuel(), group.operationBatches(), group.operationMaterials())).toList();
    }
    private record SourceTerms(ProductionSourceWitness witness, long quantity) {
        SourceTerms(SourceProductionRequest request) { this(request.witness(), request.quantity()); }
    }
    static Difference compare(Optional<SettlementProductionPlan> previous, SettlementProductionPlan next) {
        if (previous.isEmpty()) return new Difference(false, Set.of(), false);
        var old = previous.orElseThrow(); var fields = EnumSet.noneOf(PlanField.class);
        if (!old.steps().stream().map(StepTerms::new).toList().equals(next.steps().stream().map(StepTerms::new).toList())) fields.add(PlanField.STEPS);
        if (!allocations(old).equals(allocations(next))) fields.add(PlanField.ALLOCATIONS);
        if (!old.sourceRequests().stream().map(SourceTerms::new).toList().equals(next.sourceRequests().stream().map(SourceTerms::new).toList())) fields.add(PlanField.SOURCES);
        if (!old.consumptions().equals(next.consumptions())) fields.add(PlanField.CONSUMPTIONS);
        if (!old.targets().equals(next.targets())) fields.add(PlanField.TARGETS);
        if (!old.shortfalls().equals(next.shortfalls())) fields.add(PlanField.SHORTFALLS);
        if (!old.chain().equals(next.chain())) fields.add(PlanField.CHAIN);
        if (!old.supply().equals(next.supply())) fields.add(PlanField.SUPPLY);
        if (!old.minimumUrgent().equals(next.minimumUrgent())) fields.add(PlanField.URGENT_FLOORS);
        if (!old.stores().equals(next.stores()) || !old.managedItems().equals(next.managedItems())) fields.add(PlanField.MANAGED_STOCK);
        if (!old.materialProgramme().equals(next.materialProgramme())) fields.add(PlanField.MATERIAL_PROGRAMME_IDENTITY);
        boolean stepIdentitiesChanged = !old.steps().stream().map(SettlementProductionPlan.Step::id).toList()
                .equals(next.steps().stream().map(SettlementProductionPlan.Step::id).toList());
        return new Difference(true, fields, stepIdentitiesChanged);
    }
    private FrontierV3ReplanEvidence() { }
}
