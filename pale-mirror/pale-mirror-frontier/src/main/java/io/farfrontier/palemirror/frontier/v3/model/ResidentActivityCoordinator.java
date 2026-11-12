package io.farfrontier.palemirror.frontier.v3.model;

import java.util.Objects;
import java.util.Optional;

/** Pure first-cut arbitration. An owner adapter, not this selector, proves the safe checkpoint. */
public final class ResidentActivityCoordinator {
    /** Sufficient ordinary-work admission which reads no food source or route.
     * Hungry residents need the food owner's separate feasibility proof. */
    public static boolean mayStartNourishedWork(FrontierWorldState state,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId residentId, long dueAt) {
        var resident = state.humanPopulation().resident(residentId);
        if (resident == null || state.combat().evasions().containsKey(residentId)
                || state.humanPopulation().meals().containsKey(residentId) || state.actorMovements().containsKey(residentId)) return false;
        long now = Math.max(dueAt, state.humanPopulation().nutrition(residentId).lastEvaluatedTick());
        var rules = state.bootstrap().ruleset().residentLife();
        return ResidentActivityPreferences.work(state.humanPopulation().schedule(resident.settlementId()), now)
                    .outranks(ResidentActivityPreferences.Priority.IDLE)
                && state.humanPopulation().nutrition(residentId).accrueThrough(now, rules,
                    resident.characteristics().effectiveMetabolismPermille(now)).satietyUnits() >= rules.eatBelowUnits();
    }
    private ResidentActivityCoordinator() { }

    /** Earlier of the nutrition and timetable boundaries used by nourished work.
     * A saved admission cannot hold a route wait across this point unnoticed. */
    public static long nourishedWorkRecheckAt(FrontierWorldState state,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId actor, long atTick) {
        var resident = Objects.requireNonNull(state.humanPopulation().resident(actor));
        var nutrition = state.humanPopulation().nutrition(actor);
        long assessedAt = Math.max(atTick, nutrition.lastEvaluatedTick());
        var rules = state.bootstrap().ruleset().residentLife();
        int metabolism = resident.characteristics().effectiveMetabolismPermille(assessedAt);
        return Math.min(nutrition.accrueThrough(assessedAt, rules, metabolism).nextThresholdTick(rules, metabolism),
                state.humanPopulation().schedule(resident.settlementId()).nextWindowBoundaryAfter(assessedAt));
    }

    /** Admission policy for an as-yet-unassigned worker; WORK cannot be selected before the job exists. */
    public static boolean mayStartOrdinaryWork(FrontierWorldState state,
                                               io.farfrontier.palemirror.frontier.v3.api.SubjectId residentId,
                                               long dueAt) {
        ResidentProfile resident = state.humanPopulation().resident(residentId);
        if (resident == null || state.combat().evasions().containsKey(residentId) || state.humanPopulation().meals().containsKey(residentId)
                || state.actorMovements().containsKey(residentId)) return false;
        long assessedAt = Math.max(dueAt, state.humanPopulation().nutrition(residentId).lastEvaluatedTick());
        return ResidentActivityPreferences.work(state.humanPopulation().schedule(resident.settlementId()), assessedAt)
                .outranks(ResidentActivityPreferences.Priority.IDLE)
                && (state.humanPopulation().nutrition(residentId).accrueThrough(assessedAt,
                        state.bootstrap().ruleset().residentLife(),
                        resident.characteristics().effectiveMetabolismPermille(assessedAt)).satietyUnits()
                    >= state.bootstrap().ruleset().residentLife().eatBelowUnits()
                    || !ResidentMealOpportunity.mayPlan(state, residentId, assessedAt));
    }

    public static long nextOrdinaryWorkAdmission(FrontierWorldState state,
                                                 io.farfrontier.palemirror.frontier.v3.api.SubjectId residentId,
                                                 long dueAt) {
        long assessedAt = Math.max(dueAt, state.humanPopulation().nutrition(residentId).lastEvaluatedTick());
        return Math.addExact(assessedAt, 20L);
    }

    /** Intent precedes authority transfer. Never ask the admission result whether its blocked request exists. */
    public static boolean requestsYield(FrontierWorldState state,
                                        io.farfrontier.palemirror.frontier.v3.api.SubjectId residentId,
                                        long canonicalTick) {
        ResidentProfile resident = state.humanPopulation().resident(residentId);
        if (resident == null) return false;
        long assessedAt = Math.max(canonicalTick, state.humanPopulation().nutrition(residentId).lastEvaluatedTick());
        return state.combat().evasions().containsKey(residentId) || state.humanPopulation().meals().containsKey(residentId)
                || state.actorMovements().containsKey(residentId)
                || ServiceAccessCoordinator.turnoverPoint(state, residentId).isPresent()
                    && ActivityExecutionCapabilities.waitingForServiceResource(state,
                        HumanAssignmentProjection.compile(state).assignment(residentId))
                || io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalAuthority.needsCare(state,residentId)
                || state.humanPopulation().nutrition(residentId).accrueThrough(assessedAt,
                        state.bootstrap().ruleset().residentLife(),
                        resident.characteristics().effectiveMetabolismPermille(assessedAt))
                    .wantsFood(state.bootstrap().ruleset().residentLife())
                    && ResidentMealOpportunity.mayPlan(state, residentId, assessedAt);
    }

    /** A work owner asks the same arbiter used by self-care before admitting its next safe step. */
    public static boolean shouldYieldAtOwnerCheckpoint(FrontierWorldState state,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId residentId, long atTick) {
        return requestsYield(state, residentId, atTick)
                && ActivityExecutionCapabilities.assess(state,
                    HumanAssignmentProjection.compile(state).assignment(residentId)).ready();
    }

    /** A work owner asks the same arbiter used by self-care before admitting its next safe step. */
    public static boolean ordinaryWorkPermitted(FrontierWorldState state,
                                                io.farfrontier.palemirror.frontier.v3.api.SubjectId residentId,
                                                long dueAt) {
        if (state.actorMovements().containsKey(residentId)) return false;
        long assessedAt = Math.max(dueAt, state.humanPopulation().nutrition(residentId).lastEvaluatedTick());
        return assessEligibility(state, residentId, assessedAt).kind() == ResidentActivityChoice.Kind.WORK;
    }

    /** Preserve the retained job while another executable activity owns the person. */
    public static long nextOrdinaryWorkCheck(FrontierWorldState state,
                                             io.farfrontier.palemirror.frontier.v3.api.SubjectId residentId,
                                             long dueAt) {
        long assessedAt = Math.max(dueAt, state.humanPopulation().nutrition(residentId).lastEvaluatedTick());
        return Math.addExact(assessedAt, 20L);
    }

    /** Derived assessment only; a work owner must acknowledge its yield before EAT starts. */
    public static ResidentActivityChoice assess(FrontierWorldState state, io.farfrontier.palemirror.frontier.v3.api.SubjectId residentId,
                                                long canonicalTick) {
        return assess(state, residentId, canonicalTick, false);
    }

    /** A selected source is separately checked by the food owner. Its admission
     * can arbitrate priority without rediscovering every other pantry and route. */
    public static ResidentActivityChoice assessSelectedMeal(FrontierWorldState state,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId resident, long atTick) {
        return assess(state, resident, atTick, true, Optional.of(true));
    }

    /** The caller retains a current stock-absence fact, so no pantry search can
     * change this priority assessment. Never accepts a cached absence. */
    public static ResidentActivityChoice assessWithoutFoodStock(FrontierWorldState state,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId resident, long atTick) {
        if (!ResidentMealOpportunity.foodStockAbsent(state, resident))
            throw new IllegalArgumentException("resource-free assessment lost its current absence fact");
        return assess(state, resident, atTick, true, Optional.of(false));
    }

    /** Queue polling asks whether to try admission, not whether a route can be committed. */
    public static ResidentActivityChoice assessEligibility(FrontierWorldState state,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId residentId, long canonicalTick) {
        return assess(state, residentId, canonicalTick, true);
    }

    /** A safe movement checkpoint permits considering food, not acquiring food or retiring its route. */
    public static ResidentActivityChoice assessMovementInterruptionEligibility(FrontierWorldState state,
            io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementInterrupted checkpoint) {
        var candidate = ResidentMealOpportunity.candidateForMovementInterruption(state, checkpoint);
        return assess(state, checkpoint.actorId(), checkpoint.atTick(), true, Optional.of(candidate.isPresent()));
    }

    /** Food intent at an owner-proved route checkpoint is not permission to release work.
     * The interruption planner still validates the following owner's actual safe boundary. */
    public static boolean requestsFoodAtMovementCheckpoint(FrontierWorldState state,
            io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementInterrupted checkpoint) {
        var resident = Objects.requireNonNull(state.humanPopulation().resident(checkpoint.actorId()), "movement resident");
        var rules = state.bootstrap().ruleset().residentLife();
        return state.humanPopulation().nutrition(resident.id()).accrueThrough(checkpoint.atTick(), rules,
                resident.characteristics().effectiveMetabolismPermille(checkpoint.atTick())).wantsFood(rules)
                && ResidentActivityPreferences.Priority.FOOD.outranks(ResidentActivityPreferences.work(
                    state.humanPopulation().schedule(resident.settlementId()), checkpoint.atTick()))
                && ResidentMealOpportunity.candidateForMovementInterruption(state, checkpoint).isPresent();
    }

    private static ResidentActivityChoice assess(FrontierWorldState state,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId residentId, long canonicalTick,
            boolean eligibilityOnly) {
        return assess(state, residentId, canonicalTick, eligibilityOnly, Optional.empty());
    }

    private static ResidentActivityChoice assess(FrontierWorldState state,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId residentId, long canonicalTick,
            boolean eligibilityOnly, Optional<Boolean> checkpointFoodCandidate) {
        Objects.requireNonNull(state, "activity state");
        ResidentProfile resident = state.humanPopulation().resident(residentId);
        if (resident == null) throw new IllegalArgumentException("activity has no exact resident");
        long assessedAt = Math.max(canonicalTick, state.humanPopulation().nutrition(residentId).lastEvaluatedTick());
        HumanAssignment assignment = HumanAssignmentProjection.compile(state).assignment(residentId);
        if(state.combat().evasions().containsKey(residentId))return new ResidentActivityChoice(residentId,ResidentActivityChoice.Kind.SAFETY,assignment.ownerId(),Optional.empty());
        var care=state.humanPopulation().clinical().taskFor(residentId)
                .filter(t->t.role()==io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalTask.Role.PATIENT);
        if(care.isPresent()&&!state.humanPopulation().meals().containsKey(residentId)
                &&(!io.farfrontier.palemirror.frontier.v3.process.ClinicalCareProcess.hungry(state,residentId,assessedAt)||!ActorExecutionComposition.LIFECYCLE.mayBegin(state,residentId)))
            return new ResidentActivityChoice(residentId,ResidentActivityChoice.Kind.CARE,assignment.ownerId(),Optional.empty());
        ResidentWorkYield checkpoint = ResidentWorkYield.assess(state, assignment);
        ResidentActivityChoice choice = choose(state.humanPopulation().schedule(resident.settlementId()), assessedAt,
                state.humanPopulation().nutrition(residentId), assignment,
                Optional.ofNullable(state.humanPopulation().meals().get(residentId)),
                state.bootstrap().ruleset().residentLife(), checkpoint.ready(),
                resident.characteristics().effectiveMetabolismPermille(assessedAt));
        if (state.humanPopulation().meals().containsKey(residentId)
                || state.humanPopulation().nutrition(residentId).accrueThrough(assessedAt,
                        state.bootstrap().ruleset().residentLife(),
                        resident.characteristics().effectiveMetabolismPermille(assessedAt)).satietyUnits()
                    >= state.bootstrap().ruleset().residentLife().eatBelowUnits()
                || checkpointFoodCandidate.orElseGet(() -> eligibilityOnly
                    ? ResidentMealOpportunity.mayPlan(state, residentId, assessedAt)
                    : ResidentMealOpportunity.find(state, residentId, assessedAt).isPresent())) return choice;
        // No executable meal exists. An available work assignment outranks idle in either window;
        // the activity wake still retries food independently without losing the assignment.
        if (assignment.active() && ResidentActivityPreferences.work(
                state.humanPopulation().schedule(resident.settlementId()), assessedAt)
                .outranks(ResidentActivityPreferences.Priority.IDLE))
            return new ResidentActivityChoice(residentId, ResidentActivityChoice.Kind.WORK,
                    assignment.ownerId(), Optional.empty());
        if (choice.kind() == ResidentActivityChoice.Kind.WORK) return choice;
        return new ResidentActivityChoice(residentId, ResidentActivityChoice.Kind.IDLE,
                assignment.ownerId(), Optional.empty());
    }

    public static ResidentActivityChoice choose(SettlementDailySchedule schedule, long canonicalTick,
                                                ResidentNutrition nutrition,
                                                HumanAssignment assignment,
                                                boolean safeToYield) {
        return choose(schedule, canonicalTick, nutrition, assignment, Optional.empty(), safeToYield);
    }

    public static ResidentActivityChoice choose(SettlementDailySchedule schedule, long canonicalTick,
                                                ResidentNutrition nutrition,
                                                HumanAssignment assignment,
                                                Optional<ResidentMeal> retainedMeal,
                                                boolean safeToYield) {
        return choose(schedule, canonicalTick, nutrition, assignment, retainedMeal,
                FrontierRuleset.ResidentLife.initial(), safeToYield,
                ResidentCharacteristics.DEFAULT_METABOLISM_PERMILLE);
    }

    public static ResidentActivityChoice choose(SettlementDailySchedule schedule, long canonicalTick,
                                                ResidentNutrition nutrition,
                                                HumanAssignment assignment,
                                                Optional<ResidentMeal> retainedMeal,
                                                FrontierRuleset.ResidentLife rules,
                                                boolean safeToYield) {
        return choose(schedule, canonicalTick, nutrition, assignment, retainedMeal, rules,
                safeToYield, ResidentCharacteristics.DEFAULT_METABOLISM_PERMILLE);
    }

    public static ResidentActivityChoice choose(SettlementDailySchedule schedule, long canonicalTick,
                                                ResidentNutrition nutrition,
                                                HumanAssignment assignment,
                                                Optional<ResidentMeal> retainedMeal,
                                                FrontierRuleset.ResidentLife rules,
                                                boolean safeToYield, int metabolismPermille) {
        Objects.requireNonNull(schedule, "settlement schedule");
        Objects.requireNonNull(nutrition, "resident need");
        Objects.requireNonNull(assignment, "resident assignment");
        Objects.requireNonNull(rules, "resident life rules");
        retainedMeal = Objects.requireNonNull(retainedMeal, "retained resident meal");
        if (retainedMeal.isPresent()) {
            ResidentMeal meal = retainedMeal.orElseThrow();
            if (!meal.residentId().equals(assignment.residentId()))
                throw new IllegalArgumentException("retained meal cannot replace a foreign resident activity");
            if (!meal.retainedWorkOwner().equals(assignment.ownerId()))
                throw new IllegalArgumentException("retained meal lost or replaced its exact work assignment");
            // An unconsumed retained meal owns execution; consumption retires it.
            // Optional later movement is a separate, safely interruptible activity.
            return new ResidentActivityChoice(assignment.residentId(),
                    ResidentActivityChoice.Kind.EAT, meal.retainedWorkOwner(), Optional.empty());
        }
        var need = nutrition.accrueThrough(canonicalTick, rules, metabolismPermille);
        boolean activeWork = assignment.active();
        var workPriority = ResidentActivityPreferences.work(schedule, canonicalTick);
        if (need.wantsFood(rules) && ResidentActivityPreferences.Priority.FOOD.outranks(workPriority)) {
            if (!activeWork || safeToYield) return new ResidentActivityChoice(assignment.residentId(),
                    ResidentActivityChoice.Kind.EAT, assignment.ownerId(), Optional.empty());
            return new ResidentActivityChoice(assignment.residentId(), ResidentActivityChoice.Kind.WORK,
                    assignment.ownerId(), Optional.of(ResidentActivityChoice.Wait.SAFE_CHECKPOINT));
        }
        return new ResidentActivityChoice(assignment.residentId(),
                activeWork && workPriority.outranks(ResidentActivityPreferences.Priority.IDLE)
                        ? ResidentActivityChoice.Kind.WORK : ResidentActivityChoice.Kind.IDLE,
                assignment.ownerId(), Optional.empty());
    }
}
