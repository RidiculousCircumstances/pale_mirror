package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.ScheduleId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityCapability;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecution;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Exact-resident wake for schedule, need and safe-checkpoint arbitration. */
public final class ResidentActivityProcess {
    public static final String REVIEW = "frontier.resident.activity.review";
    // Unavailable owners are held without a WAL retry. A one-tick due fence
    // lets the exact waiter run promptly after source/work state changes.
    private static final long PENDING_RETRY_TICKS = 1L;
    private record CachedAdmission(ScheduledAction action, ResidentActivityAdmission value, ImmutableDependencies dependencies) { }
    private record AdmissionImage(FrontierBootstrap bootstrap,
            java.util.Map<io.farfrontier.palemirror.frontier.v3.api.ScheduleId, CachedAdmission> values) { }
    private static final int MAX_ADMISSION_QUERIES = 4_096;
    private static final ThreadLocal<AdmissionImage> ADMISSIONS = new ThreadLocal<>();

    private static AdmissionImage admissionImage(FrontierWorldState state) {
        var image = ADMISSIONS.get();
        if (image == null || image.bootstrap() != state.bootstrap()) {
            image = new AdmissionImage(state.bootstrap(), new java.util.HashMap<>());
            ADMISSIONS.set(image);
        }
        return image;
    }

    /** Existing sufficient local proofs survive unrelated publications. Remaining
     * refusal kinds conservatively require the same snapshot until their owning
     * work ports gain narrower read proofs; this is explicitly migration debt.
     * The weak predecessor cannot pin a historical whole world per waiter. */
    static io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold<FrontierWorldState> preparedAdmissionHold(
            FrontierWorldState state, ScheduledAction action, ResidentActivityAdmission.Waiting waiting) {
        var declared = holdProof(state, action);
        if (declared.isPresent()) return declared.orElseThrow();
        var predecessor = new java.lang.ref.WeakReference<>(state);
        return io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold.untimed(action, waiting.dependencies(), predecessor::refersTo);
    }

    /** The kernel consumes a refusal proof without inspecting food, jobs or actors. */
    public static java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold<FrontierWorldState>>
            holdProof(FrontierWorldState state, ScheduledAction action) {
        var mealHold = retainedMealAdmission(state, action);
        if (mealHold.isPresent()) {
            var waiting = mealHold.orElseThrow();
            return java.util.Optional.of(io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold.untimed(action,
                    waiting.dependencies(), current -> retainedMealAdmission(current, action).filter(waiting::equals).isPresent()));
        }
        var retained = admissionImage(state).values().get(action.id());
        if (retained == null || !retained.action().equals(action) || !retained.dependencies().matches(admissionInputs(state, action.subject())))
            return java.util.Optional.empty();
        var waiting = (ResidentActivityAdmission.Waiting) retained.value();
        var bootstrap = state.bootstrap();
        var actor = action.subject();
        if(waiting.reason()==ResidentActivityAdmission.Reason.SAFETY){
            var safety=state.combat().evasions().get(actor);
            return java.util.Optional.of(io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold.untimed(action,waiting.dependencies(),
                    current->current.bootstrap()==bootstrap && java.util.Optional.ofNullable(current.combat().evasions().get(actor)).map(e->e.id().equals(safety.id())).orElse(false)));
        }
        // Only IDLE has a closed, resource-free checkpoint. An assigned owner
        // may read its own work/health/cohort and keeps the conservative proof.
        // With FOOD_STOCK established, foreign actor motion/service turns cannot
        // create a food candidate; geometry can still admit idle buffer turnover.
        if (!HumanAssignmentProjection.compile(state).assignment(actor).active()
                && ResidentMealOpportunity.foodStockAbsent(state, actor)) {
            var dependencies = ImmutableDependencies.of(idleFoodInputs(state, actor));
            boolean inventoryEffect = ActorInventoryInteractionFences.pending(state, actor);
            long now = Math.max(action.dueAt().ticks(), state.humanPopulation().nutrition(actor).lastEvaluatedTick());
            return java.util.Optional.of(io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold.untimed(action,
                    waiting.dependencies(), current -> current.bootstrap() == bootstrap
                        && dependencies.matches(idleFoodInputs(current, actor))
                        && !HumanAssignmentProjection.compile(current).assignment(actor).active()
                        && !ResidentServiceTurnover.mayPlan(current, actor, now)
                        && ActorInventoryInteractionFences.pending(current, actor) == inventoryEffect));
        }
        return java.util.Optional.of(io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold.untimed(
                action, waiting.dependencies(), current -> current.bootstrap() == bootstrap
                        && retained.dependencies().matches(admissionInputs(current, action.subject()))));
    }

    private static Object[] idleFoodInputs(FrontierWorldState state, SubjectId actor) {
        var people = state.humanPopulation();
        // Food absence is re-read from its owner; local service turnover is
        // re-assessed by the caller. Remote progress is neither food nor a change
        // to this idle resident. No world-wide geometry/inventory root is needed.
        return new Object[] { state.bootstrap(), people.resident(actor), people.nutrition().get(actor),
                people.meals().get(actor), people.migrations().get(actor), people.schedules(), people.residents(),
                state.actorLocations().get(actor), state.actorMovements().get(actor),
                state.actorExecutions().actors().get(actor), state.ambientLeases().get(actor),
                ResidentMealOpportunity.foodStockAbsent(state, actor) };
    }
    private ResidentActivityProcess() { }

    public static ScheduledAction review(SubjectId residentId, long dueAt) {
        if (!residentId.value().startsWith("resident:") || dueAt < 1)
            throw new IllegalArgumentException("activity review needs one exact resident and due instant");
        return new ScheduledAction(new ScheduleId("schedule:resident-activity-"
                + residentId.value().substring("resident:".length())), new SimInstant(dueAt),
                11, residentId, REVIEW, 1);
    }

    /**
     * A resident without an executable source has no activity transition to
     * commit. Keep the exact due action in the engine queue until bread,
     * service access or the work checkpoint changes canonical state. The
     * independent need clock still integrates each hunger threshold.
     */
    public static boolean held(FrontierWorldState state, ScheduledAction action) {
        return admission(state, action) instanceof ResidentActivityAdmission.Waiting;
    }

    /** Evaluate actual admission once when due/woken, never turn an unchanged refusal into WAL work. */
    public static ResidentActivityAdmission admission(FrontierWorldState state, ScheduledAction action) {
        var mealHold = retainedMealAdmission(state, action);
        if (mealHold.isPresent()) return mealHold.orElseThrow();
        // Only canonical no-stock/safety refusals are memoized. Clearance
        // admission can depend on external calculation evidence, so it is never
        // retained here. Exact changed read dependencies invalidate the refusal,
        // even if a causal wake was missed. An unrelated infection/diagnostic or
        // another resident's nutrition update cannot invalidate this read set.
        var image = admissionImage(state);
        var retained = image.values().get(action.id());
        if (retained != null && retained.action().equals(action) && retained.dependencies().matches(admissionInputs(state, action.subject())))
            return retained.value();
        try {
            var result = currentAdmission(state, action);
            if (result instanceof ResidentActivityAdmission.Waiting waiting
                    && (waiting.reason() == ResidentActivityAdmission.Reason.FOOD_STOCK
                        || waiting.reason() == ResidentActivityAdmission.Reason.SAFETY)) {
                if (image.values().size() >= MAX_ADMISSION_QUERIES) image.values().clear();
                image.values().put(action.id(), new CachedAdmission(action, result,
                        ImmutableDependencies.of(admissionInputs(state, action.subject()))));
            } else {
                image.values().remove(action.id());
            }
            return result;
        }
        catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable unavailable) {
            // A known obstruction is also an owner-local navigation refusal, not a
            // canonical invariant failure. The plan retains its exact continuation;
            // neither absence nor unknown geometry can authorize an activity transition.
            return new ResidentActivityAdmission.Ready();
        }
    }

    /** Complete conservative canonical read set of admission and its registered
     * work/service/food ports. Immutable owner maps cover foreign participants
     * and incoming occupancy; per-resident nutrition avoids a global need wake.
     * External route evidence is deliberately outside reusable refusal kinds. */
    private static Object[] admissionInputs(FrontierWorldState state, SubjectId resident) {
        var people = state.humanPopulation();
        var plans = state.strategicPlans();
        return new Object[] { state.bootstrap(), people.resident(resident), people.nutrition().get(resident),
                people.residents(), people.health(), people.clinical(), people.households(), people.quarantines(), people.provisions(),
                people.birthJobs(), people.mealResourceObligations(), people.meals(), people.migrations(), people.medicalOperations(), people.schedules(),
                state.combat().evasions().get(resident), state.actorLocations(), state.actorMovements(), state.actorExecutions(), state.inventory(),
                state.sceneLeases(), state.ambientLeases(), state.resourceSites(), state.productionJobs(),
                state.serviceWorks(), state.routeConstructions(), state.routeMaintenances(),
                plans, state.shipments(), state.unitGroups(),
                state.extractionSites(), state.transportFleet(), state.fencedRecovery(), state.physicalIntents(),
                state.physicalDeltas(), state.structureDamage(), state.structureConditions(), state.routeTopology(),
                state.hiveColony(), state.productionStations(), state.replicaCustody(), state.companies(),
                state.physicalObservations(), state.deferredAftermath() };
    }

    /** A retained meal excludes ordinary activity selection without reading work, stores or foreign actors. */
    private static java.util.Optional<ResidentActivityAdmission.Waiting> retainedMealAdmission(FrontierWorldState state, ScheduledAction action) {
        if (!REVIEW.equals(action.kind())) return java.util.Optional.empty();
        var actor = action.subject();
        var body = state.actorLocations().get(actor);
        var meal = state.humanPopulation().meals().get(actor);
        if (body == null || body.condition().status() != ActorLifeStatus.ALIVE || meal == null
                || state.combat().evasions().containsKey(actor)
                || state.actorExecutions().retainsSuspended(actor,
                    io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL, meal.claimId()))
            return java.util.Optional.empty();
        return java.util.Optional.of(new ResidentActivityAdmission.Waiting(ResidentActivityAdmission.Reason.RETAINED_MEAL,
                Set.of(actor, meal.claimId())));
    }

    private static ResidentActivityAdmission currentAdmission(FrontierWorldState state, ScheduledAction action) {
        if (!REVIEW.equals(action.kind())) return new ResidentActivityAdmission.Ready();
        SubjectId residentId = action.subject();
        ResidentProfile resident = state.humanPopulation().resident(residentId);
        ActorLocation actor = state.actorLocations().get(residentId);
        if (resident == null || actor == null || actor.condition().status() != ActorLifeStatus.ALIVE)
            return new ResidentActivityAdmission.Ready();
        long now = Math.max(action.dueAt().ticks(), state.humanPopulation().nutrition(residentId).lastEvaluatedTick());
        if(state.combat().evasions().containsKey(residentId))return waiting(state,residentId,ResidentActivityAdmission.Reason.SAFETY);
        var retainedMeal=state.humanPopulation().meals().get(residentId);
        if(retainedMeal!=null && state.actorExecutions().retainsSuspended(residentId,io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL,retainedMeal.claimId()))
            return new ResidentActivityAdmission.Ready();
        if (retainedMeal!=null)
            return waiting(state, residentId, ResidentActivityAdmission.Reason.RETAINED_MEAL);
        if (state.actorMovements().containsKey(residentId))
            return ResidentActivityExecutionComposition.INTERRUPTION.mayAttempt(state, residentId, now)
                    ? new ResidentActivityAdmission.Ready()
                    : waiting(state, residentId, ResidentActivityAdmission.Reason.MOVEMENT_HANDOFF);
        var execution = state.actorExecutions().actors().get(residentId);
        if (execution != null && execution.suspended()
                .filter(owner -> owner.activityKind() == ActorActivityKind.CLINICAL_CARE).isPresent()
                && canReleaseForResume(execution)
                && ResidentActivityCoordinator.assessEligibility(state, residentId, now).kind() == ResidentActivityChoice.Kind.CARE)
            // Resuming retained care is not admission of a new food visit. The
            // execution lifecycle still checks its exact owner and effect fence.
            return new ResidentActivityAdmission.Ready();
        if (execution != null && execution.suspended().isPresent()
                && ActivityExecutionCapabilities.mayResumeWork(state, HumanAssignmentProjection.compile(state).assignment(residentId)))
            // Finished clearance permits one owner-controlled work resumption.
            // Missing food cannot park the very work that can produce food;
            // the real owner still fences resources/effects before doing it.
            return new ResidentActivityAdmission.Ready();
        ResidentNutrition nutrition = state.humanPopulation().nutrition(residentId).accrueThrough(now,
                state.bootstrap().ruleset().residentLife(), resident.characteristics().effectiveMetabolismPermille(now));
        if (!nutrition.wantsFood(state.bootstrap().ruleset().residentLife())) {
            if (execution != null && execution.suspended().isPresent()
                    && ResidentActivityCoordinator.assessEligibility(state, residentId, now).kind()
                        == ResidentActivityChoice.Kind.WORK
                    && !ResidentServiceTurnover.mayPlan(state, residentId, now))
                return waiting(state, residentId, ResidentActivityAdmission.Reason.WORK_CHECKPOINT);
            return new ResidentActivityAdmission.Ready();
        }
        // An idle obstruction can leave even when food admission is currently blocked.
        // Parking that resident under FOOD_STOCK/MEAL_CLEARANCE would keep the buffer full forever.
        if (ResidentServiceTurnover.mayPlan(state, residentId, now))
            return new ResidentActivityAdmission.Ready();
        var source = ResidentMealOpportunity.candidateAdmission(state, residentId, now);
        if (source.pending().isPresent()) return waiting(state, residentId, switch (source.pending().orElseThrow()) {
            case RESIDENT_STATE -> ResidentActivityAdmission.Reason.RESIDENT_STATE;
            case CONTAINER_CUSTODY -> ResidentActivityAdmission.Reason.CONTAINER_CUSTODY;
            case SERVICE_ACCESS -> ResidentActivityAdmission.Reason.SERVICE_ACCESS;
            case FOOD_STOCK -> ResidentActivityAdmission.Reason.FOOD_STOCK;
            case MISSION_SUPPLY -> ResidentActivityAdmission.Reason.MISSION_SUPPLY;
            case INVENTORY_CAPACITY -> ResidentActivityAdmission.Reason.INVENTORY_CAPACITY;
        });
        if (ResidentActivityCoordinator.assessEligibility(state, residentId, now).pending()
                .filter(wait -> wait == ResidentActivityChoice.Wait.SAFE_CHECKPOINT).isPresent())
            return waiting(state, residentId, ResidentActivityAdmission.Reason.WORK_CHECKPOINT);
        return source.candidate().filter(candidate -> candidate.foodSource() instanceof ResidentFoodSource.Personal
                || ServiceAccessCoordinator.mayPlanMealClearance(state, residentId,
                    ((ResidentFoodSource.Storage) candidate.foodSource()).containerId())).isPresent()
                ? new ResidentActivityAdmission.Ready()
                : waiting(state, residentId, ResidentActivityAdmission.Reason.MEAL_CLEARANCE);
    }

    /** No route search here: queue indexing and operator diagnostics share these causal addresses. */
    public static Set<SubjectId> wakeDependencies(FrontierWorldState state, SubjectId residentId) {
        ResidentProfile resident = state.humanPopulation().resident(residentId);
        if (resident == null) return Set.of(residentId);
        var keys = new java.util.HashSet<SubjectId>();
        keys.add(residentId);
        keys.addAll(ResourceStorageSelection.declaredContainers(state.inventory(), resident.settlementId(),
                Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)));
        keys.add(resident.settlementId());
        var actor = state.actorLocations().get(residentId);
        if (actor != null) keys.addAll(ServiceBoundaryComposition.turnoverWakePoints(state, actor.supportingSurface()));
        var assignment = HumanAssignmentProjection.compile(state).assignment(residentId);
        assignment.ownerId().ifPresent(keys::add);
        keys.addAll(ActivityExecutionCapabilities.resumeWakeKeys(state, assignment));
        var result = Set.copyOf(keys);
        return result;
    }

    private static ResidentActivityAdmission.Waiting waiting(FrontierWorldState state, SubjectId residentId,
            ResidentActivityAdmission.Reason reason) {
        return new ResidentActivityAdmission.Waiting(reason, wakeDependencies(state, residentId));
    }

    /** Activity ownership changes here; the meal owner only changes meal and bread state. */
    public static FrontierWorldState reduceMealStarted(FrontierWorldState state, SubjectId subject,
                                                       ResidentMealStarted started) {
        FrontierWorldState next = ResidentMealProcess.reduceStarted(state, subject, started);
        return retargetHotResident(next, subject, started.meal().startedAtTick());
    }

    /** Meal receipts own food effects; activity orchestration alone retargets the retained HOT executor. */
    public static FrontierWorldState reduceMealEffectObserved(FrontierWorldState state, SubjectId subject,
            ResidentMealHotEffectObserved observed, long atTick) {
        return retargetHotResident(ResidentMealProcess.reduceHotObserved(state, subject, observed, atTick), subject, atTick);
    }

    /** A completed meal changes activity eligibility immediately, not at the next day boundary. */
    public static ProposedEvent wakeAfterActivity(SubjectId residentId, long atTick) {
        ScheduledAction next = review(residentId, Math.addExact(atTick, 1L));
        return new ProposedEvent(residentId, new ScheduleEffect.Rescheduled(next.id(), next));
    }

    static FrontierWorldState retargetHotResident(FrontierWorldState state, SubjectId residentId, long atTick) {
        AmbientActorLease lease = state.ambientLeases().get(residentId);
        if (lease == null || lease.status() != AmbientLeaseStatus.HOT) return state;
        AmbientActorProcess.AmbientGoal goal = AmbientActorProcess.goalFor(state, residentId, atTick);
        return AmbientLeaseStateProcess.retarget(state, residentId, goal.kind(),
                BodyPosition.above(new SurfaceAnchor(goal.position())));
    }

    public static List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
        return plan(state, action, action.dueAt().ticks());
    }

    public static List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action, long currentTick) {
        return plan(state, action, currentTick, ResidentActivityExecutionComposition.INTERRUPTION);
    }

    /** Composition supplies the owner interruption port; selection never examines a service route. */
    static List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action, long currentTick,
                                   ActivityInterruptionPlanner interruptions) {
        try { return planReady(state, action, currentTick, interruptions); }
        catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable unavailable) {
            // A changed or temporarily inaccessible passage does not corrupt the
            // world. Retain the purpose and retry without committing a partial handoff.
            long now = Math.max(Math.max(action.dueAt().ticks(), currentTick),
                    state.humanPopulation().nutrition(action.subject()).lastEvaluatedTick());
            return List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Rescheduled(action.id(),
                    review(action.subject(), Math.addExact(now, PENDING_RETRY_TICKS)))));
        }
    }

    private static boolean canReleaseForResume(ActorExecution execution) {
        return execution.current().stream().allMatch(current -> ActorExecutionComposition.CAPABILITIES
                .require(current.activityKind()).interruption() == ActorActivityCapability.Interruption.RELEASE);
    }

    private static List<ProposedEvent> planReady(FrontierWorldState state, ScheduledAction action, long currentTick,
                                                ActivityInterruptionPlanner interruptions) {
        if (!action.kind().equals(REVIEW) || !action.equals(review(action.subject(), action.dueAt().ticks())))
            throw new IllegalArgumentException("activity review has a foreign scheduled identity");
        ResidentProfile resident = state.humanPopulation().resident(action.subject());
        ActorLocation body = state.actorLocations().get(action.subject());
        if (resident == null || body == null || body.condition().status() != ActorLifeStatus.ALIVE)
            return List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Consumed(action.id())));
        // A HOT consumption can advance this resident's need clock after an older
        // activity review was queued. The review is still due, but assessing hunger
        // at its historical instant would run time backwards and quarantine the world.
        long now = Math.max(Math.max(action.dueAt().ticks(), currentTick),
                state.humanPopulation().nutrition(action.subject()).lastEvaluatedTick());
        List<ProposedEvent> events = new ArrayList<>();
        if (state.actorMovements().containsKey(action.subject())) {
            var assessment = interruption(state, action.subject(), now, interruptions);
            if (assessment instanceof ActivityInterruptionPlanner.Ready ready) {
                events.addAll(ready.events());
                state = ready.following();
            }
        }
        ResidentActivityChoice choice = ResidentActivityCoordinator.assess(state, action.subject(), now);
        var execution = state.actorExecutions().actors().get(action.subject());
        if (execution != null && execution.suspended().isPresent()
                && (choice.kind()==ResidentActivityChoice.Kind.EAT && execution.suspended().orElseThrow().activityKind()==io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL
                    || choice.kind()==ResidentActivityChoice.Kind.CARE && execution.suspended().orElseThrow().activityKind()==io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.CLINICAL_CARE
                    || choice.kind()==ResidentActivityChoice.Kind.WORK && ActivityExecutionCapabilities.mayResumeWork(state, HumanAssignmentProjection.compile(state).assignment(action.subject())))
                && canReleaseForResume(execution)) {
            var suspended = execution.suspended().orElseThrow();
            var successor = state.actorExecutions().next(action.subject(), suspended.activityKind(), suspended.activityOwnerId());
            var resumed = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionResumed(
                    suspended, successor, execution.current(), now);
            state = ActorExecutionComposition.LIFECYCLE.prepareResume(state, suspended, successor, execution.current(), now)
                    .commit(state, FrontierWorldStateUpdate.begin());
            events.add(new ProposedEvent(action.subject(), resumed));
            events.addAll(ActorExecutionComposition.CAPABILITIES.require(successor.activityKind())
                    .continuationAfterResume(state, successor, now));
        }
        FrontierWorldState selectedState = state;
        if (choice.kind() == ResidentActivityChoice.Kind.EAT
                && !state.humanPopulation().meals().containsKey(action.subject())
                && !state.actorMovements().containsKey(action.subject())) {
            ResidentMealProcess.selectSourceAtYield(selectedState, action.subject(), now).ifPresent(started -> {
                events.add(new ProposedEvent(action.subject(), started));
                events.add(new ProposedEvent(action.subject(), new ScheduleEffect.Created(
                        ResidentMealProcess.progress(started.meal(), Math.addExact(now, 1L)))));
            });
        }
        boolean mealStarted = events.stream().anyMatch(event -> event.payload() instanceof ResidentMealStarted);
        if (!mealStarted) ResidentServiceTurnover.select(selectedState, action.subject(), now).ifPresent(movement -> {
            events.add(new ProposedEvent(action.subject(),
                    new io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementStarted(movement)));
            events.add(new ProposedEvent(action.subject(), new ScheduleEffect.Created(
                    ActorMovementProcess.progress(movement, Math.addExact(now, 1L)))));
        });
        var selectedExecution = selectedState.actorExecutions().actors().get(action.subject());
        if (!mealStarted && events.stream().noneMatch(event -> event.payload()
                instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementStarted)
                && (selectedExecution == null || selectedExecution.current().isEmpty())) {
            var presence = selectedState.actorExecutions().next(action.subject(),
                    io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.PRESENCE, action.subject());
            events.add(new ProposedEvent(action.subject(),
                    new io.farfrontier.palemirror.frontier.v3.model.execution.ActorPresenceStarted(presence, now)));
        }
        if (!mealStarted && events.stream().noneMatch(event -> event.payload()
                instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementStarted)
                && HumanAssignmentProjection.compile(selectedState).idle(resident.id())
                && ResidentActivityCoordinator.mayStartOrdinaryWork(selectedState, resident.id(), now)
                && SettlementWorkPolicy.permissions(selectedState, resident.settlementId()).workers().values()
                    .stream().anyMatch(workers -> workers.contains(resident.id()))) {
            events.add(new ProposedEvent(resident.settlementId(), new ScheduleEffect.ReconsiderationRequested(
                    StrategicObjectiveProcess.workforceReconsideration(resident, action, Math.addExact(now, 1L)))));
        }
        long next = nextReview(state, resident, now, choice, mealStarted,
                state.humanPopulation().meals().containsKey(action.subject()));
        events.add(new ProposedEvent(action.subject(), new ScheduleEffect.Rescheduled(action.id(),
                review(action.subject(), next))));
        return List.copyOf(events);
    }

    /** Fresh finalization of a checked positive intent; no source or route search. */
    static List<ProposedEvent> mealStarted(FrontierWorldState state, ScheduledAction action, long now,
            ResidentMealStarted started) {
        var resident = state.humanPopulation().resident(action.subject());
        var choice = new ResidentActivityChoice(action.subject(), ResidentActivityChoice.Kind.EAT,
                started.meal().retainedWorkOwner(), java.util.Optional.empty());
        return List.of(new ProposedEvent(action.subject(), started),
                new ProposedEvent(action.subject(), new ScheduleEffect.Created(
                        ResidentMealProcess.progress(started.meal(), Math.addExact(now, 1L)))),
                new ProposedEvent(action.subject(), new ScheduleEffect.Rescheduled(action.id(),
                        review(action.subject(), nextReview(state, resident, now, choice, true, false)))));
    }

    static List<ProposedEvent> turnoverStarted(FrontierWorldState state, ScheduledAction action, long now,
            io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovement movement,
            ResidentActivityChoice choice) {
        return List.of(new ProposedEvent(action.subject(), new io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementStarted(movement)),
                new ProposedEvent(action.subject(), new ScheduleEffect.Created(ActorMovementProcess.progress(movement, Math.addExact(now,1L)))),
                new ProposedEvent(action.subject(), new ScheduleEffect.Rescheduled(action.id(), review(action.subject(),
                        nextReview(state, state.humanPopulation().resident(action.subject()), now, choice, false, false)))));
    }

    private static ActivityInterruptionPlanner.Assessment interruption(FrontierWorldState state,
            SubjectId residentId, long now, ActivityInterruptionPlanner planner) {
        if (!planner.mayAttempt(state, residentId, now))
            return new ActivityInterruptionPlanner.Waiting(ActivityInterruptionPlanner.Reason.AUTHORITY_HANDOFF);
        var assessment = planner.assess(state, residentId, now);
        if (!(assessment instanceof ActivityInterruptionPlanner.Ready ready)) return assessment;
        ready.validate(state, residentId);
        ResidentActivityChoice next = ResidentActivityCoordinator.assess(ready.following(), residentId, now);
        var movement = state.actorMovements().get(residentId);
        if (movement != null && !ActorMovementProviders.require(movement).permitsReplacement(next.kind()))
            return new ActivityInterruptionPlanner.Waiting(ActivityInterruptionPlanner.Reason.AUTHORITY_HANDOFF);
        if (next.kind() == ResidentActivityChoice.Kind.WORK
                || next.kind() == ResidentActivityChoice.Kind.EAT
                    && ResidentMealOpportunity.find(ready.following(), residentId, now).isPresent()) return ready;
        // An optional idle journey continues unless a real higher-priority activity can replace it.
        return new ActivityInterruptionPlanner.Waiting(ActivityInterruptionPlanner.Reason.AUTHORITY_HANDOFF);
    }

    private static long nextReview(FrontierWorldState state, ResidentProfile resident, long now,
                                   ResidentActivityChoice choice, boolean mealStarted,
                                   boolean mealAlreadyRetained) {
        FrontierRuleset.ResidentLife rules = state.bootstrap().ruleset().residentLife();
        long window = state.humanPopulation().schedule(resident.settlementId()).nextWindowBoundaryAfter(now);
        ResidentNutrition effective = state.humanPopulation().nutrition(resident.id()).accrueThrough(now, rules,
                resident.characteristics().effectiveMetabolismPermille(now));
        long hunger = effective.nextThresholdTick(rules,
                resident.characteristics().effectiveMetabolismPermille(now));
        long next = Math.min(window, hunger);
        if (!mealStarted && !mealAlreadyRetained
                && (choice.pending().isPresent() || effective.wantsFood(rules)))
            next = Math.min(next, Math.addExact(now, PENDING_RETRY_TICKS));
        // A retained work continuation is waiting for its owner's dependency,
        // not for tomorrow's schedule. Keep a due action so the shared hold/wake
        // index can release it when that dependency changes, without retry WAL.
        var execution = state.actorExecutions().actors().get(resident.id());
        if (!mealStarted && !mealAlreadyRetained && choice.kind() == ResidentActivityChoice.Kind.WORK
                && execution != null && execution.suspended().isPresent())
            next = Math.min(next, Math.addExact(now, PENDING_RETRY_TICKS));
        return next;
    }
}
