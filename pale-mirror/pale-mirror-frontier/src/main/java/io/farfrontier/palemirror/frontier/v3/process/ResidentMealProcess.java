package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.ScheduleId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Exact edible-portion source, custody and consumption owner; activity hand-off belongs elsewhere. */
public final class ResidentMealProcess {
    public static final String PROGRESS = "frontier.resident.meal.progress";
    private ResidentMealProcess() { }

    /** Only service-pocket waits are parked; physical custody holds remain directly inspected. */
    public static java.util.Set<SubjectId> wakeDependencies(FrontierWorldState state, ScheduledAction action) {
        ResidentMeal meal = state.humanPopulation().meals().get(action.subject());
        if (meal == null) return java.util.Set.of(action.subject());
        if(state.actorExecutions().retainsSuspended(meal.residentId(),io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL,meal.claimId()))return java.util.Set.of(meal.residentId());
        if(state.combat().evasions().containsKey(meal.residentId()))return java.util.Set.of(meal.residentId());
        if (mealSeatMayPlan(state, meal)) return java.util.Set.of();
        if (meal.portable()) return java.util.Set.of();
        if (meal.pendingPhysicalStep().isPresent()
                || !FrontierSceneAdmission.available(state, List.of(meal.residentId()))
                || state.sceneLeases().values().stream().anyMatch(lease -> lease.retainsMemberCustody(meal.residentId()))
                || meal.phase() != ResidentMeal.Phase.MOVE || meal.coldTravel().isPresent()
                || ResidentMealServiceAccess.available(state, meal.depotId(), meal.residentId()))
            return java.util.Set.of();
        return java.util.Set.of(meal.residentId(), meal.depotId(), meal.settlementId());
    }

    /** Read-only COLD projection; never grants a physical lease or consumes a meal effect. */
    public static BodyPosition bodyAt(FrontierWorldState state, SubjectId residentId, long atTick) {
        ResidentMeal meal = state.humanPopulation().meals().get(residentId);
        if (meal != null && meal.coldTravel().isPresent()) {
            TimedKnownRoute travel = meal.coldTravel().orElseThrow();
            // A due but uncommitted arrival cannot be observed as an interaction.
            // The last pre-arrival support is the maximal safe HOT handoff.
            long safeTick = Math.min(atTick, travel.arrivalTick() - 1L);
            int safeIndex = travel.indexAt(safeTick);
            int barrier = firstKnownBarrier(state, travel);
            if (barrier >= 0) safeIndex = Math.min(safeIndex, barrier - 1);
            return BodyPosition.above(travel.route().get(safeIndex));
        }
        ActorLocation actor = state.actorLocations().get(residentId);
        if (actor == null) throw new IllegalArgumentException("resident has no canonical body");
        return actor.body();
    }

    public static ScheduledAction progress(ResidentMeal meal, long dueAt) {
        if (dueAt <= meal.startedAtTick()) throw new IllegalArgumentException("meal progress precedes start");
        return new ScheduledAction(meal.progressScheduleId(),
                new SimInstant(dueAt), 12, meal.residentId(), PROGRESS, 1);
    }

    /** Resume the retained exact continuation, not a coalescible policy review. */
    public static ProposedEvent wake(ResidentMeal meal, long atTick) {
        var action = progress(meal, Math.addExact(atTick, 1L));
        return new ProposedEvent(meal.residentId(), new ScheduleEffect.Rescheduled(action.id(), action));
    }

    static boolean mealSeatMayPlan(FrontierWorldState state, ResidentMeal meal) {
        return (meal.phase() == ResidentMeal.Phase.MOVE || meal.carriesWhileMoving()) && meal.coldTravel().isEmpty()
                && !atOwnReservedApproach(state, meal)
                && !state.combat().evasions().containsKey(meal.residentId()) && meal.pendingPhysicalStep().isEmpty() && !state.actorMovements().containsKey(meal.residentId())
                && ActorExecutionCoordinator.coldAvailable(state, meal.residentId())
                && state.inventory().fungibleResources().bindingsAtAccount(meal.actorAccountId()).isEmpty()
                && SeatAccessClearance.requestedAt(state, meal.residentId()).isPresent()
                && ActorSpatialCourtesy.assess(state, meal.executionId()).ready();
    }
    private static boolean atOwnReservedApproach(FrontierWorldState state, ResidentMeal meal) {
        // Shared approaches are transient access, not exclusive chair ownership.
        // Entering the already reserved chair frees that approach; yielding first
        // would endlessly divert this meal for the neighbouring chair's request.
        return meal.phase() == ResidentMeal.Phase.MOVE_TO_DINING && ResidentMealSeating.use(state, meal)
                .filter(use -> use.phase() == io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse.Phase.RESERVED
                        && use.pendingBody().isEmpty()
                        && use.place().approach().equals(state.actorLocations().get(meal.residentId()).supportingSurface())).isPresent();
    }
    static Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovement> selectMealSeat(FrontierWorldState state, ResidentMeal meal, long tick) {
        if (!mealSeatMayPlan(state, meal)) return Optional.empty();
        var place = SeatAccessClearance.requestedAt(state, meal.residentId()).orElseThrow();
        return ResidentServiceTurnover.selectSeatGoal(state, meal.residentId(), tick, place, meal.executionId(),
                new io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementContext.MealSeatClearance(place.home(), place.id(), meal.claimId()));
    }

    /** HOT or an unresolved physical hand owns the meal; no COLD retry is useful. */
    public static boolean held(FrontierWorldState state, ScheduledAction action) {
        if (!PROGRESS.equals(action.kind())) return false;
        ResidentMeal meal = state.humanPopulation().meals().get(action.subject());
        if (meal == null) return false;
        if(state.actorExecutions().retainsSuspended(meal.residentId(),io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL,meal.claimId()))return true;
        if(state.combat().evasions().containsKey(meal.residentId()) && meal.pendingPhysicalStep().isEmpty())return true;
        if (state.actorMovements().containsKey(meal.residentId()) || meal.pendingPhysicalStep().isPresent()
                || !ActorExecutionCoordinator.coldAvailable(state, meal.residentId()))
            return true;
        if (meal.carriesFood() && !state.inventory().fungibleResources().bindingsAtAccount(meal.actorAccountId()).isEmpty()) return true;
        if (mealSeatMayPlan(state, meal)) return false;
        return switch (meal.phase()) {
            case TAKE -> !ResidentMealApproach.displaced(state, meal)
                    && ReferenceContainerCustody.hasLiveCustody(state, meal.depotId());
            case CONSUME -> !state.inventory().fungibleResources().bindingsAtAccount(meal.actorAccountId()).isEmpty();
            case MOVE, CLEAR_ACCESS, MOVE_TO_DINING -> {
                if (meal.coldTravel().isPresent()) {
                    // A stale earlier due must be corrected by the planner, not
                    // held forever against its own immutable due instant.
                    yield false;
                }
                yield meal.phase() == ResidentMeal.Phase.MOVE
                        && !ResidentMealServiceAccess.available(state, meal.depotId(), meal.residentId())
                        && ResidentMealKnownNavigation.atWaitingPocket(state, meal);
            }
        };
    }

    /** One sparse due action; unavailable HOT custody or route retains the same activity. */
    public static List<ProposedEvent> planProgress(FrontierWorldState state, ScheduledAction action) {
        return planProgress(state, action, action.dueAt().ticks());
    }

    public static List<ProposedEvent> planProgress(FrontierWorldState state, ScheduledAction action, long currentTick) {
        ResidentMeal meal = state.humanPopulation().meals().get(action.subject());
        if (meal == null || !action.equals(progress(meal, action.dueAt().ticks())))
            throw new IllegalArgumentException("meal progress lacks its retained exact activity");
        ActorLocation body = state.actorLocations().get(meal.residentId());
        if (body == null || body.condition().status() != ActorLifeStatus.ALIVE)
            return List.of(new ProposedEvent(meal.residentId(), new ScheduleEffect.Consumed(action.id())));
        long now = Math.max(action.dueAt().ticks(), currentTick);
        if (ActorExecutionCoordinator.coldAvailable(state, meal.residentId()) && !coldEffectHeld(state, meal)
                && meal.coldTravel().isEmpty() && !state.combat().evasions().containsKey(meal.residentId())) {
            var departure = ResidentMealSeating.coldDeparture(state, meal, now);
            if (departure.isPresent()) return List.of(new ProposedEvent(meal.residentId(), departure.orElseThrow()), wake(meal, now));
        }
        var courtesy = selectMealSeat(state, meal, now);
        if (courtesy.isPresent()) return List.of(
                new ProposedEvent(meal.residentId(), new io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementStarted(courtesy.orElseThrow())),
                new ProposedEvent(meal.residentId(), new ScheduleEffect.Created(ActorMovementProcess.progress(courtesy.orElseThrow(), now + 1))),
                wake(meal, now));
        var approach = ResidentMealApproach.plan(state, meal);
        if (approach.isPresent()) return List.of(new ProposedEvent(meal.residentId(), approach.orElseThrow()),
                new ProposedEvent(meal.residentId(), new ScheduleEffect.Rescheduled(action.id(),
                        progress(meal, Math.addExact(now, 1L)))));
        var grounding = ResidentMealGrounding.plan(state, meal, now);
        if (grounding.isPresent()) return List.of(new ProposedEvent(meal.residentId(), grounding.orElseThrow()),
                new ProposedEvent(meal.residentId(), new ScheduleEffect.Rescheduled(action.id(),
                        progress(meal, Math.addExact(now, 1L)))));
        if (ActorExecutionCoordinator.coldAvailable(state, meal.residentId())
                && meal.pendingPhysicalStep().isEmpty() && requiresClearance(state, meal, body.body()))
            return List.of(new ProposedEvent(meal.residentId(), new ResidentMealClearanceRequired(meal.executionId(), body.body())),
                    new ProposedEvent(meal.residentId(), new ScheduleEffect.Rescheduled(action.id(), progress(meal, Math.addExact(now, 1L)))));
        if (ActorExecutionCoordinator.coldAvailable(state, meal.residentId())
                && meal.pendingPhysicalStep().isEmpty() && requiresDining(state, meal, body.body()))
            return List.of(new ProposedEvent(meal.residentId(), new ResidentMealDiningRequired(meal.executionId(), body.body())),
                    new ProposedEvent(meal.residentId(), new ScheduleEffect.Rescheduled(action.id(), progress(meal, Math.addExact(now, 1L)))));
        if (ActorExecutionCoordinator.coldAvailable(state, meal.residentId())) {
            var entrance = ResidentMealSeating.coldEntrance(state, meal);
            if (entrance.isPresent()) return List.of(new ProposedEvent(meal.residentId(), entrance.orElseThrow()),
                    new ProposedEvent(meal.residentId(), new ScheduleEffect.Rescheduled(action.id(),
                            progress(meal, Math.addExact(now, state.bootstrap().ruleset().residentLife().routines().eatingTicks())))));
        }
        Optional<ResidentMealColdStep> step = planColdStep(state, meal.residentId(), now);
        // A waiting side pocket is held by its addressed service wake. A genuinely
        // unavailable known route is retried at a bounded cadence, not every tick.
        if (step.isEmpty()) {
            long retryAt = meal.coldTravel().filter(travel -> firstKnownBarrier(state, travel) < 0
                            && !travel.arrivedBy(now))
                    .map(TimedKnownRoute::arrivalTick).orElse(Math.addExact(now, state.bootstrap().ruleset().resourceHarvestColdTravelTicksPerEdge()));
            var waiting = new java.util.ArrayList<ProposedEvent>();
            if (meal.phase() == ResidentMeal.Phase.MOVE_TO_DINING) {
                var occupants = ResidentMealSeating.use(state, meal)
                        .map(use -> SeatAccessClearance.occupants(state, use))
                        .orElseGet(() -> ResidentDiningPlaces.occupants(state, meal));
                occupants.forEach(actor -> {
                    var incumbent = state.humanPopulation().meals().get(actor);
                    if (incumbent != null && mealSeatMayPlan(state, incumbent)) waiting.add(wake(incumbent, now));
                    else if (ResidentServiceTurnover.mayPlan(state, actor, now)) waiting.add(ResidentActivityProcess.wakeAfterActivity(actor, now));
                });
                // A neighbour who can yield keeps its existing courtesy path.
                // Otherwise the reservation may change without moving either body.
                if (waiting.isEmpty()) {
                    var replacement = ResidentMealSeating.selectColdReplacement(state, meal);
                    if (replacement.isPresent())
                        return List.of(new ProposedEvent(meal.residentId(), replacement.orElseThrow()), wake(meal, now));
                }
            }
            waiting.add(new ProposedEvent(meal.residentId(), new ScheduleEffect.Rescheduled(action.id(), progress(meal, retryAt))));
            return List.copyOf(waiting);
        }
        List<ProposedEvent> events = new java.util.ArrayList<>();
        if (meal.phase() == ResidentMeal.Phase.CONSUME)
            events.addAll(ResidentPhysiologyComposition.BEFORE_NUTRITION.beforeRetirement(state, meal.residentId(), now));
        events.add(new ProposedEvent(meal.residentId(), step.orElseThrow()));
        long nextDue = step.orElseThrow().plannedRoute().map(receipt -> timedRoute(state, meal, receipt.route(), now).arrivalTick())
                .orElseGet(() -> nextColdDue(state, meal, now));
        boolean consumed = meal.phase() == ResidentMeal.Phase.CONSUME;
        if (consumed) {
            events.add(ResidentNeedProcess.requeueAfterConfirmedFood(state, meal.residentId(), now, meal.portion().nutritionUnits()));
            events.add(ResidentActivityProcess.wakeAfterActivity(meal.residentId(), now));
        }
        events.add(new ProposedEvent(meal.residentId(), consumed
                ? new ScheduleEffect.Cancelled(action.id())
                : new ScheduleEffect.Rescheduled(action.id(), progress(meal, nextDue))));
        return List.copyOf(events);
    }

    public static Optional<ResidentMealStarted> selectSourceAtYield(FrontierWorldState state,
                                                                 SubjectId residentId, long now) {
        ResidentProfile resident = state.humanPopulation().resident(residentId);
        if (resident == null || !ActorExecutionComposition.LIFECYCLE.mayBegin(state,residentId) || state.humanPopulation().meals().containsKey(residentId)
                || state.actorMovements().containsKey(residentId)
                || state.actorLocations().get(residentId).condition().status() != ActorLifeStatus.ALIVE
                || state.humanPopulation().migration(residentId) != null
                || ResidentActivityCoordinator.assess(state, residentId, now).kind()
                    != ResidentActivityChoice.Kind.EAT) return Optional.empty();
        if (state.humanPopulation().nutrition(residentId)
                .accrueThrough(now, state.bootstrap().ruleset().residentLife(),
                        resident.characteristics().effectiveMetabolismPermille(now)).satietyUnits() >= state.bootstrap().ruleset().residentLife().eatBelowUnits()) return Optional.empty();
        ResidentMealOpportunity.Source source = ResidentMealOpportunity.find(state, residentId, now).orElse(null);
        if (source == null) return Optional.empty();
        var started = selectedStart(state, residentId, now, source);
        reduceStarted(state, residentId, started);
        return Optional.of(started);
    }

    /** Revalidate a detached positive choice. Ordinary staleness is absence;
     * invariant violations in the authoritative reducer still fail visibly. */
    static Optional<ResidentMealStarted> startSelected(FrontierWorldState state, SubjectId residentId,
            long now, ResidentMealOpportunity.Source source) {
        var resident = state.humanPopulation().resident(residentId);
        var body = state.actorLocations().get(residentId);
        var execution = state.actorExecutions().actors().get(residentId);
        if (resident == null || body == null || body.condition().status() != ActorLifeStatus.ALIVE
                || state.humanPopulation().meals().containsKey(residentId)
                || state.humanPopulation().migration(residentId) != null
                || state.actorMovements().containsKey(residentId)
                || execution != null && execution.suspended().isPresent()
                || !ActorExecutionComposition.LIFECYCLE.mayBegin(state, residentId)
                || ResidentActivityCoordinator.assessSelectedMeal(state, residentId, now).kind()
                    != ResidentActivityChoice.Kind.EAT
                || state.humanPopulation().nutrition(residentId).accrueThrough(now,
                    state.bootstrap().ruleset().residentLife(), resident.characteristics().effectiveMetabolismPermille(now))
                        .satietyUnits() >= state.bootstrap().ruleset().residentLife().eatBelowUnits()) return Optional.empty();
        var started = selectedStart(state, residentId, now, source);
        var meal = started.meal();
        var seats = state.humanPopulation().seats();
        if (!ResidentMealOpportunity.selectedAvailable(state, meal)
                || seats.uses().containsKey(residentId)
                || meal.destination() instanceof MealDestination.Seat seat
                    && !ResidentDiningPlaces.selectedSeatAvailable(state, residentId, meal.settlementId(), seat)
                || meal.portable() && !meal.clearingSurface().equals(body.supportingSurface())
                || !meal.portable() && (!ResidentMealServiceAccess.mayStart(state, meal.depotId(), residentId)
                    || state.inventory().fungibleResources().accounts().containsKey(meal.actorAccountId())
                    || !ServiceAccessCoordinator.selectedMealClearanceAvailable(state, residentId, meal.depotId(),
                        new ServiceClearanceTargets.Selection(meal.clearingSurface(), started.clearingAccess().orElseThrow()))))
            return Optional.empty();
        reduceStarted(state, residentId, started);
        return Optional.of(started);
    }

    private static ResidentMealStarted selectedStart(FrontierWorldState state, SubjectId residentId,
            long now, ResidentMealOpportunity.Source source) {
        var resident = state.humanPopulation().resident(residentId);
        var assignment = HumanAssignmentProjection.compile(state).assignment(residentId);
        var selected = source.selection();
        String suffix = residentId.value().substring("resident:".length());
        SubjectId claimId = new SubjectId("claim:resident-meal-" + suffix + "-" + now);
        SubjectId actorAccount = new SubjectId("custody:resident-meal-" + suffix);
        boolean portable = source.foodSource() instanceof ResidentFoodSource.Personal;
        ResidentMeal meal = new ResidentMeal(residentId, resident.settlementId(), source.foodSource(), source.clearingSurface(), source.destination(),
                portable ? selected.accountId() : actorAccount, source.portion(), claimId,
                assignment.ownerId(), portable ? (source.destination() instanceof MealDestination.Here ? ResidentMeal.Phase.CONSUME
                        : ResidentMeal.Phase.MOVE_TO_DINING) : ResidentMeal.Phase.MOVE, now,
                Optional.empty(), Optional.empty(), Optional.empty(),
                state.actorExecutions().next(residentId, io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL, claimId));
        ResidentMealStarted started = new ResidentMealStarted(meal, source.clearingAccess());
        return started;
    }

    public static FrontierWorldState reduceStarted(FrontierWorldState state, SubjectId subject,
                                                   ResidentMealStarted started) {
        ResidentMeal meal = started.meal();
        meal.portion().validate(state.bootstrap().ruleset().residentLife().foods());
        ResidentProfile resident = state.humanPopulation().resident(meal.residentId());
        if (!subject.equals(meal.residentId()) || resident == null
                || !resident.settlementId().equals(meal.settlementId())
                || state.humanPopulation().meals().containsKey(subject)
                || state.actorMovements().containsKey(subject)
                || !meal.portable() && !ResidentMealServiceAccess.mayStart(state, meal.depotId(), subject)
                || state.humanPopulation().migration(subject) != null
                || state.actorLocations().get(subject).condition().status() != ActorLifeStatus.ALIVE
                || !HumanAssignmentProjection.compile(state).assignment(subject).ownerId()
                    .equals(meal.retainedWorkOwner())
                || ResidentActivityCoordinator.choose(state.humanPopulation().schedule(resident.settlementId()),
                    meal.startedAtTick(), state.humanPopulation().nutrition(subject),
                    HumanAssignmentProjection.compile(state).assignment(subject), Optional.empty(),
                    state.bootstrap().ruleset().residentLife(), ResidentWorkYield.assess(state,
                        HumanAssignmentProjection.compile(state).assignment(subject)).ready(),
                    resident.characteristics().effectiveMetabolismPermille(meal.startedAtTick())).kind() != ResidentActivityChoice.Kind.EAT
                || meal.phase() != (meal.portable() ? (meal.destination() instanceof MealDestination.Here ? ResidentMeal.Phase.CONSUME : ResidentMeal.Phase.MOVE_TO_DINING) : ResidentMeal.Phase.MOVE)
                || meal.waitReason().isPresent()
                || state.humanPopulation().nutrition(subject).accrueThrough(meal.startedAtTick(),
                        state.bootstrap().ruleset().residentLife(),
                        resident.characteristics().effectiveMetabolismPermille(meal.startedAtTick())).satietyUnits() >= state.bootstrap().ruleset().residentLife().eatBelowUnits())
            throw new IllegalArgumentException("meal start requires one hungry safely yielded living resident");
        if (!meal.portable() && ReferenceContainerCustody.blocksCanonicalUse(state, meal.depotId()))
            throw new IllegalArgumentException("meal source depot is unavailable");
        ResidentMealOpportunity.requireSelected(state, meal);
        if (!meal.portable()) ServiceAccessCoordinator.requireMealClearance(state, subject, meal.depotId(),
                new ServiceClearanceTargets.Selection(meal.clearingSurface(), started.clearingAccess().orElseThrow()));
        else if (!meal.clearingSurface().equals(state.actorLocations().get(subject).supportingSurface()))
            throw new IllegalArgumentException("personal meal moved its retained consumption station");
        if (!meal.portable() && state.inventory().fungibleResources().accounts().containsKey(meal.actorAccountId()))
            throw new IllegalArgumentException("meal start cannot replace its selected source or actor hand");
        ClaimAllocation claim = new ClaimAllocation(meal.claimId(), meal.residentId(),
                meal.settlementId(), meal.portion().itemKind(), meal.portion().quantity(),
                meal.portion().lotQuantities(), ClaimPurpose.RESIDENT_MEAL);
        FungibleResourceLedger ledger = state.inventory().fungibleResources();
        var bindings = ledger.bindingsAtAccount(meal.sourceAccountId());
        if (bindings.isEmpty()) ledger = ledger.reserve(claim, meal.sourceAccountId());
        else {
            long epoch = bindings.getFirst().authorityEpoch();
            if ((!meal.portable() && !ReferenceContainerCustody.hasOperationalCustody(state, meal.depotId())
                    || meal.portable() && !ActorBodyAuthority.retainsPhysicalCustody(state, subject))
                    || bindings.stream().anyMatch(binding -> binding.authorityEpoch() != epoch))
                throw new IllegalArgumentException("meal source has no current physical custody");
            ledger = ledger.reserveBound(claim, meal.sourceAccountId(), epoch);
        }
        var transition = ActorExecutionComposition.LIFECYCLE.prepareBegin(state, meal.executionId(), meal.startedAtTick());
        var reserved = ledger;
        return transition.commitFromPrepared(state, prepared -> FrontierWorldStateUpdate.begin()
                .inventory(prepared.inventory().withFungibleResources(reserved))
                .humanPopulation(ResidentMealSeating.reserve(prepared, prepared.humanPopulation().withMeal(meal), meal)));
    }

    public static ActorContainerItemOrder takeOrder(FrontierWorldState state, ResidentMeal meal) {
        if (meal.phase() != ResidentMeal.Phase.TAKE)
            throw new IllegalArgumentException("meal bread take requires the current take phase");
        return new ActorContainerItemOrder(meal.residentId(), meal.residentId(),
                ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(meal.sourceAccountId(),
                        new ResourceCustody.Container(meal.depotId()), meal.actorAccountId(),
                        new ResourceCustody.Actor(meal.residentId()), Optional.of(meal.claimId()),
                        meal.portion().itemKind(), meal.portion().lotQuantities()),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(meal.depotId()),
                serviceSurface(state, meal), meal.inventorySlot(),
                FrontierWireTags.tag(meal.phase()), 1L);
    }

    public static FrontierWorldState reduceHotArrived(FrontierWorldState state, SubjectId subject,
                                                      ResidentMealHotArrived arrived) {
        if (!hotArrivalHasServiceTurn(state, subject, arrived))
            throw new IllegalArgumentException("HOT meal arrival has no current depot service turn");
        ResidentMeal meal = state.humanPopulation().meals().get(arrived.residentId());
        return state.withChanges(FrontierWorldStateUpdate.begin()
                .humanPopulation(state.humanPopulation().advanceMeal(meal, meal.advance(meal.phase() == ResidentMeal.Phase.MOVE ? ResidentMeal.Phase.TAKE : ResidentMeal.Phase.CONSUME))));
    }

    /** A valid HOT body may reach the station before its shared service turn is free. */
    public static boolean hotArrivalHasServiceTurn(FrontierWorldState state, SubjectId subject,
                                                   ResidentMealHotArrived arrived) {
        ResidentMeal meal = state.humanPopulation().meals().get(arrived.residentId());
        AmbientActorLease lease = state.ambientLeases().get(arrived.residentId());
        if (!subject.equals(arrived.residentId()) || meal == null || !meal.executionId().equals(arrived.executionId())
                || meal.phase() != ResidentMeal.Phase.MOVE && meal.phase() != ResidentMeal.Phase.MOVE_TO_DINING
                || meal.pendingPhysicalStep().isPresent() || lease == null
                || lease.status() != AmbientLeaseStatus.HOT || lease.goal() != AmbientGoalKind.MEAL
                || lease.revision() != arrived.ambientRevision()
                || (meal.phase() == ResidentMeal.Phase.MOVE
                    ? !serviceSurface(state, meal).standingBody().equals(arrived.observedBody())
                    : !atDiningDestination(state, meal, arrived.observedBody())))
            throw new IllegalArgumentException("HOT meal arrival lacks its exact retained resident and service station");
        arrived.observation().require(state, meal.executionId(), lease.revision(), arrived.observedBody());
        return meal.phase() == ResidentMeal.Phase.MOVE_TO_DINING || ResidentMealServiceAccess.available(state, meal.depotId(), subject);
    }

    public static FrontierWorldState reduceHotPrepared(FrontierWorldState state, SubjectId subject,
                                                       ResidentMealHotEffectPrepared prepared, long atTick) {
        ResidentMeal meal = hotMeal(state, subject, prepared.residentId(), prepared.step().ambientRevision());
        ResidentMealPhysicalStep step = prepared.step();
        if (!meal.executionId().equals(step.executionId()) || meal.phase() != step.phase() || meal.pendingPhysicalStep().isPresent())
            throw new IllegalArgumentException("HOT meal effect cannot prepare a foreign or second stage");
        if (!ResidentMealPhysicalAuthority.mayPrepare(state, meal))
            throw new IllegalArgumentException("HOT meal effect awaits the current actor interaction owner");
        if (!validHotMealBody(state, meal, state.ambientLeases().get(subject), state.actorLocations().get(subject).body()))
            throw new IllegalArgumentException("HOT meal effect lacks its current interaction body");
        FungibleResourceLedger ledger = state.inventory().fungibleResources();
        if (step.phase() == ResidentMeal.Phase.TAKE) {
            if (!ReferenceContainerCustody.hasOperationalCustody(state, meal.depotId()))
                throw new IllegalArgumentException("meal take has no current physical depot authority");
            List<MaterialSourceSelection.Slice> slices = MaterialSourceSelection.select(ledger, takeOrder(state, meal));
            if (!ResidentMealPhysicalStep.sourceCounts(slices).equals(step.sourceCounts())
                    || slices.stream().anyMatch(slice -> !((PhysicalStackAddress.ContainerSlot) slice.address())
                            .slot().containerId().equals(meal.depotId()) || slice.epoch() != step.sourceEpoch())
                    || step.destinationEpoch() != step.ambientRevision())
                throw new IllegalArgumentException("meal take fence differs from its claimed current chest binding");
        } else {
            if (!ResidentMealSeating.ready(state, meal, atTick)) throw new IllegalArgumentException("meal has not completed its seated eating interval");
            List<PhysicalStackBinding> bindings = ledger.bindings().values().stream()
                    .filter(binding -> binding.accountId().equals(meal.actorAccountId())).toList();
            if (step.consumptionQuantity() != meal.portion().quantity()
                    || bindings.size() != 1 || bindings.getFirst().authorityEpoch() != step.sourceEpoch()
                    || step.destinationEpoch() != 0 || !coversPortion(bindings.getFirst().lotQuantities(), meal.portion())
                    || !bindings.getFirst().address().equals(inventoryAddress(state, meal)))
                throw new IllegalArgumentException("meal consumption fence lacks its exact bound HOT hand");
        }
        var selected = ResidentMealSeating.use(state, meal);
        if (prepared.seatBody().isPresent() != (step.phase() == ResidentMeal.Phase.CONSUME && selected.isPresent()))
            throw new IllegalArgumentException("meal preparation lacks its explicit joint seat exit declaration");
        var base = selected.isPresent() && step.phase() == ResidentMeal.Phase.CONSUME
                ? io.farfrontier.palemirror.frontier.v3.model.seating.SeatContacts.apply(state, subject,
                    new io.farfrontier.palemirror.frontier.v3.model.seating.SeatEvent.Prepared(subject, selected.orElseThrow().revision(),
                            prepared.seatBody().orElseThrow(), io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse.Action.EXIT,
                            io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse.ExecutionMode.COMPOSED_ACTIVITY_EFFECT), atTick)
                : state;
        return base.withHumanPopulation(base.humanPopulation().advanceMeal(meal, meal.prepare(step)));
    }

    public static FrontierWorldState reduceHotCancelled(FrontierWorldState state, SubjectId subject,
                                                        ResidentMealHotEffectCancelled cancelled, long tick) {
        var body = cancelled.body();
        var step = cancelled.step();
        ResidentMeal meal = preparedMeal(state, subject, body.actorId(), step.ambientRevision());
        if (!meal.executionId().equals(step.executionId()) || !meal.pendingPhysicalStep().equals(Optional.of(step))
                || state.actorLocations().get(subject).condition().status() != ActorLifeStatus.ALIVE)
            throw new IllegalArgumentException("meal cancellation lacks its exact living preparation");
        if (!ActorBodyAuthority.retainsRetiredDeparture(state, body)) ActorBodyAuthority.require(state, body);
        var settled = ResidentMealSeating.cancelHot(state, meal, tick);
        return settled.withHumanPopulation(settled.humanPopulation().advanceMeal(meal, meal.cancelPrepared()));
    }

    public static FrontierWorldState reduceHotObserved(FrontierWorldState state, SubjectId subject,
                                                       ResidentMealHotEffectObserved observed, long atTick) {
        ResidentMeal meal = preparedMeal(state, subject, observed.residentId(), observed.ambientRevision());
        if (!meal.executionId().equals(observed.executionId())) throw new IllegalArgumentException("physical receipt belongs to a different meal execution");
        ResidentMealPhysicalStep step = meal.pendingPhysicalStep().orElseThrow(
                () -> new IllegalArgumentException("HOT meal effect lacks its durable pre-effect fence"));
        if (step.phase() != observed.phase() || (step.phase() == ResidentMeal.Phase.CONSUME
                ? !(meal.destination() instanceof MealDestination.Seat
                    ? ResidentMealSeating.confirmedExit(state, meal, observed.observedBody(), atTick)
                    : mayConsumeAt(state, meal, observed.observedBody()))
                : !observed.observedBody().equals(goalSurface(state, meal).standingBody())))
            throw new IllegalArgumentException("HOT meal receipt differs from its exact phase or resident body");
        if (step.phase() == ResidentMeal.Phase.TAKE) {
            PhysicalStackAddress hand = inventoryAddress(state, meal);
            if (observed.destination().size() != 1
                    || !observed.destination().getFirst().address().equals(hand)
                    || !observed.destination().getFirst().itemKind().equals(meal.portion().itemKind())
                    || observed.destination().getFirst().quantity() != meal.portion().quantity())
                throw new IllegalArgumentException("observed meal bread did not enter the exact resident hand");
            ExactInventory inventory = ActorItemCustody.transferObserved(state, takeOrder(state, meal),
                    step.sourceEpoch(), step.destinationEpoch(), observed.remainingSource(), observed.destination());
            return state.withChanges(FrontierWorldStateUpdate.begin().inventory(inventory)
                    .humanPopulation(state.humanPopulation().advanceMeal(meal, meal.advance(ResidentMeal.Phase.CLEAR_ACCESS))));
        }
        if ((!meal.portable() && !observed.remainingSource().isEmpty()) || !observed.destination().isEmpty())
            throw new IllegalArgumentException("observed meal consumption retained a physical bread stack");
        FungibleResourceLedger ledger = state.inventory().fungibleResources().destroyObserved(
                meal.actorAccountId(), step.sourceEpoch(), meal.portion().lotQuantities(),
                Map.of(meal.claimId(), meal.portion().quantity()), observed.remainingSource());
        var settled = ResidentMealSeating.finishHot(state, meal, observed.observedBody(), atTick);
        HumanPopulation people = settled.humanPopulation().consumeResidentFood(subject, atTick, meal.portion().nutritionUnits(),
                        state.bootstrap().ruleset().residentLife())
                .completeMeal(meal);
        FrontierWorldStateSupport.requirePosition(state.bootstrap().bounds(), observed.observedBody().supportingSurface().support());
        return settled.withChanges(FrontierWorldStateUpdate.begin()
                .inventory(state.inventory().withFungibleResources(ledger)).humanPopulation(people)
                .actorExecutions(state.actorExecutions().finish(meal.executionId())));
    }

    /** A witnessed consumption and both affected resident clocks form one command transaction. */
    public static List<ProposedEvent> planHotObserved(FrontierWorldState state,
                                                       ResidentMealHotEffectObserved observed, long atTick, long committedRevision) {
        ResidentMeal meal = state.humanPopulation().meals().get(observed.residentId());
        var applied = reduceHotObserved(state, observed.residentId(), observed, atTick);
        if (observed.phase() == ResidentMeal.Phase.TAKE) {
            // The resource owner and reference-custody owner contribute to ONE commit.
            // A receipt may not advance the meal while leaving the source's old lease live.
            var events = new java.util.ArrayList<ProposedEvent>();
            events.add(new ProposedEvent(observed.residentId(), observed));
            events.addAll(ConfirmedContainerMutationPlan.close(applied, List.of(meal.depotId()), committedRevision));
            return List.copyOf(events);
        }
        var events = new java.util.ArrayList<>(ResidentPhysiologyComposition.BEFORE_NUTRITION.beforeRetirement(state, observed.residentId(), atTick));
        events.addAll(List.of(new ProposedEvent(observed.residentId(), observed),
                ResidentNeedProcess.requeueAfterConfirmedFood(state, observed.residentId(), atTick, meal.portion().nutritionUnits()),
                new ProposedEvent(observed.residentId(), new ScheduleEffect.Cancelled(
                        progress(meal, Math.addExact(meal.startedAtTick(), 1L)).id())),
                ResidentActivityProcess.wakeAfterActivity(observed.residentId(), atTick)));
        return List.copyOf(events);
    }

    /** An already admitted effect outlives HOT presentation demand.
     * Confirmation/cancellation settles that exact fence; it never grants a new HOT action. */
    private static ResidentMeal preparedMeal(FrontierWorldState state, SubjectId subject,
                                            SubjectId residentId, long ambientRevision) {
        var meal = state.humanPopulation().meals().get(residentId);
        var actor = state.actorLocations().get(subject);
        var step = meal == null ? null : meal.pendingPhysicalStep().orElse(null);
        var lease = state.ambientLeases().get(residentId);
        if (!subject.equals(residentId) || meal == null || step == null
                || step.ambientRevision() != ambientRevision || step.phase() != meal.phase()
                || !step.executionId().equals(meal.executionId())
                || lease == null || lease.goal() != AmbientGoalKind.MEAL || lease.revision() != ambientRevision
                || lease.status() != AmbientLeaseStatus.HOT && lease.status() != AmbientLeaseStatus.DRAINING
                    && lease.status() != AmbientLeaseStatus.UNKNOWN_AFTER_RESTART
                || !lease.goalBody().equals(goalSurface(state, meal).standingBody())
                || actor == null || actor.condition().status() != ActorLifeStatus.ALIVE)
            throw new IllegalArgumentException("meal outcome lacks its exact retained living preparation");
        state.actorExecutions().requireCurrent(meal.executionId());
        return meal;
    }

    private static ResidentMeal hotMeal(FrontierWorldState state, SubjectId subject,
                                       SubjectId residentId, long ambientRevision) {
        ResidentMeal meal = state.humanPopulation().meals().get(residentId);
        AmbientActorLease lease = state.ambientLeases().get(residentId);
        ActorLocation actor = state.actorLocations().get(subject);
        if (!subject.equals(residentId) || meal == null || lease == null
                || lease.status() != AmbientLeaseStatus.HOT || lease.goal() != AmbientGoalKind.MEAL
                || lease.revision() != ambientRevision
                || !lease.goalBody().equals(goalSurface(state, meal).standingBody())
                || actor == null)
            throw new IllegalArgumentException("HOT meal step lacks its exact resident, body or lease");
        state.actorExecutions().requireCurrent(meal.executionId());
        return meal;
    }

    private static boolean validHotMealBody(FrontierWorldState state, ResidentMeal meal,
                                            AmbientActorLease lease, BodyPosition body) {
        if (body.equals(goalSurface(state, meal).standingBody())) return true;
        if (meal.phase() == ResidentMeal.Phase.CONSUME) return mayConsumeAt(state, meal, body);
        if (!meal.carriesWhileMoving()) return false;
        if (meal.phase() == ResidentMeal.Phase.MOVE_TO_DINING) return body.equals(lease.handoffBody())
                || ResidentDiningPlaces.contains(state, meal.settlementId(), meal.destination(), body.supportingSurface());
        if (body.equals(serviceSurface(state, meal).standingBody())) return true;
        // COLD may have advanced service clearance before this HOT lease was admitted.
        // The exact admitted handoff is then an authoritative checkpoint inside the
        // depot throat; a later witnessed exit checkpoints a cleared body instead.
        return body.equals(lease.handoffBody()) || port(state, meal).accessBoundary().cleared(body);
    }

    private static ResourceStorageAccess port(FrontierWorldState state, ResidentMeal meal) {
        var access = ResourceStorageAccess.at(state, meal.depotId());
        if (!access.settlementId().equals(meal.settlementId()))
            throw new IllegalArgumentException("meal storage belongs to another household");
        return access;
    }

    /** Eating owns the food effect, not an exact navigation station after access was cleared. */
    public static boolean atDiningDestination(FrontierWorldState state, ResidentMeal meal, BodyPosition body) {
        return ResidentDiningPlaces.contains(state, meal.settlementId(), meal.destination(), body.supportingSurface())
                && ResidentMealSeating.use(state, meal).map(use ->
                        use.phase() == io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse.Phase.SEATED
                                || body.supportingSurface().equals(use.place().approach())).orElse(true)
                && (meal.portable() || port(state, meal).accessBoundary().cleared(body));
    }
    public static boolean mayConsumeAt(FrontierWorldState state, ResidentMeal meal, BodyPosition observedBody) {
        return meal.phase() == ResidentMeal.Phase.CONSUME && atDiningDestination(state, meal, observedBody)
                && ResidentMealSeating.seatedAt(state, meal, observedBody);
    }

    public static boolean requiresDining(FrontierWorldState state, ResidentMeal meal, BodyPosition body) {
        return meal.phase() == ResidentMeal.Phase.CONSUME
                && !atDiningDestination(state, meal, body)
                && !requiresClearance(state, meal, body);
    }

    public static FrontierWorldState reduceDiningRequired(FrontierWorldState state, SubjectId subject,
                                                          ResidentMealDiningRequired required) {
        var meal = state.humanPopulation().meals().get(subject);
        var actor = state.actorLocations().get(subject);
        if (meal == null || actor == null || !meal.executionId().equals(required.execution())
                || !subject.equals(required.execution().actorId()) || actor.condition().status() != ActorLifeStatus.ALIVE
                || !actor.body().equals(required.body()) || !requiresDining(state, meal, required.body()))
            throw new IllegalArgumentException("dining return lacks exact displaced body and portion owner");
        state.actorExecutions().requireCurrent(meal.executionId());
        return state.withHumanPopulation(state.humanPopulation().advanceMeal(meal, meal.requireDining()));
    }

    public static boolean requiresClearance(FrontierWorldState state, ResidentMeal meal, BodyPosition observedBody) {
        return meal.phase() == ResidentMeal.Phase.CONSUME && !meal.portable()
                && port(state, meal).accessBoundary().occupied(observedBody);
    }

    public static FrontierWorldState reduceClearanceRequired(FrontierWorldState state, SubjectId subject,
                                                             ResidentMealClearanceRequired required) {
        ResidentMeal meal = state.humanPopulation().meals().get(subject);
        ActorLocation actor = state.actorLocations().get(subject);
        if (meal == null || actor == null || !meal.executionId().equals(required.execution())
                || !subject.equals(required.execution().actorId()) || actor.condition().status() != ActorLifeStatus.ALIVE
                || !actor.body().equals(required.body()) || !requiresClearance(state, meal, required.body()))
            throw new IllegalArgumentException("meal clearance retry lacks its exact current blocked body and portion owner");
        state.actorExecutions().requireCurrent(required.execution());
        return state.withHumanPopulation(state.humanPopulation().advanceMeal(meal, meal.requireClearance()));
    }

    /** Supported exit releases access and permits eating; further parking travel is not a meal prerequisite. */
    public static FrontierWorldState reduceHotAccessCleared(FrontierWorldState state, SubjectId subject,
                                                             ResidentMealHotAccessCleared cleared) {
        ResidentMeal meal = hotMeal(state, subject, cleared.residentId(), cleared.ambientRevision());
        if (!meal.executionId().equals(cleared.executionId())) throw new IllegalArgumentException("service exit belongs to a stale meal execution");
        cleared.observation().require(state, meal.executionId(),
                state.ambientLeases().get(subject).revision(), cleared.observedBody());
        if (meal.phase() != ResidentMeal.Phase.CLEAR_ACCESS || meal.pendingPhysicalStep().isPresent()
                || !port(state, meal).accessBoundary().cleared(cleared.observedBody()))
            throw new IllegalArgumentException("HOT meal access clearance lacks a witnessed route exit");
        return state.withHumanPopulation(state.humanPopulation().advanceMeal(meal, meal.advance(ResidentMeal.Phase.MOVE_TO_DINING)));
    }

    public static FrontierWorldState reduceHotHandMaterialized(FrontierWorldState state, SubjectId subject,
                                                               ResidentMealHotHandMaterialized observed) {
        ResidentMeal meal = hotMeal(state, subject, observed.residentId(), observed.ambientRevision());
        if (!meal.executionId().equals(observed.executionId())) throw new IllegalArgumentException("hand projection belongs to a stale meal execution");
        if (!meal.carriesFood() || meal.pendingPhysicalStep().isPresent())
            throw new IllegalArgumentException("meal hand projection requires retained consume stage");
        FungibleResourceLedger ledger = state.inventory().fungibleResources();
        if (ledger.bindings().values().stream().anyMatch(binding -> binding.accountId().equals(meal.actorAccountId())))
            throw new IllegalArgumentException("meal hand already has a current HOT binding");
        requireMealHand(state, meal, observed.observedHand());
        return state.withInventory(state.inventory().withFungibleResources(ledger.rebind(meal.actorAccountId(),
                observed.ambientRevision(), FungiblePhysicalObservation.bind(ledger, meal.actorAccountId(),
                        observed.ambientRevision(), List.of(observed.observedHand())))));
    }

    public static FrontierWorldState reduceHotHandReleased(FrontierWorldState state, SubjectId subject,
                                                           ResidentMealHotHandReleased released) {
        ResidentMeal meal = hotMeal(state, subject, released.residentId(), released.ambientRevision());
        if (!meal.executionId().equals(released.executionId())) throw new IllegalArgumentException("hand release belongs to a stale meal execution");
        if (!meal.carriesFood() || meal.pendingPhysicalStep().isPresent())
            throw new IllegalArgumentException("meal hand release requires retained consume stage");
        requireMealHand(state, meal, released.observedHand());
        FungibleResourceLedger ledger = state.inventory().fungibleResources();
        List<PhysicalStackBinding> bindings = ledger.bindings().values().stream()
                .filter(binding -> binding.accountId().equals(meal.actorAccountId())).toList();
        if (bindings.size() != 1 || !bindings.getFirst().address().equals(released.observedHand().address())
                || bindings.getFirst().authorityEpoch() != released.ambientRevision()
                || !coversPortion(bindings.getFirst().lotQuantities(), meal.portion()))
            throw new IllegalArgumentException("meal hand release differs from exact HOT custody");
        return state.withInventory(state.inventory().withFungibleResources(
                ledger.releaseBindings(meal.actorAccountId(), released.ambientRevision())));
    }

    private static void requireMealHand(FrontierWorldState state, ResidentMeal meal,
                                        FungiblePhysicalObservation.Stack observed) {
        if (!observed.address().equals(inventoryAddress(state, meal))
                || !observed.itemKind().equals(meal.portion().itemKind()))
            throw new IllegalArgumentException("meal hand observation does not name one exact resident bread");
        CustodyAccount account = state.inventory().fungibleResources().accounts().get(meal.actorAccountId());
        if (account == null || !account.custody().equals(new ResourceCustody.Actor(meal.residentId()))
                || !coversPortion(account.lotQuantities(), meal.portion())
                || account.lotQuantities().values().stream().mapToInt(Integer::intValue).sum() != observed.quantity()
                || account.claimQuantities().getOrDefault(meal.claimId(), 0) != meal.portion().quantity())
            throw new IllegalArgumentException("meal hand observation has no exact canonical bread and claim");
    }

    /** Plans at most one known COLD edge or stage; no route cursor becomes canonical state. */
    public static Optional<ResidentMealColdStep> planColdStep(FrontierWorldState state,
                                                              SubjectId residentId, long now) {
        ResidentMeal meal = state.humanPopulation().meals().get(residentId);
        if (meal == null || now < meal.startedAtTick()) return Optional.empty();
        if (coldEffectHeld(state, meal)) return Optional.empty();
        if (ResidentMealApproach.displaced(state, meal)) return Optional.empty();
        ActorLocation actor = state.actorLocations().get(residentId);
        if (actor == null || actor.condition().status() != ActorLifeStatus.ALIVE
                || !ActorExecutionCoordinator.coldAvailable(state, residentId))
            return Optional.empty();
        if (requiresClearance(state, meal, actor.body()) || requiresDining(state, meal, actor.body())) return Optional.empty();
        if (meal.carriesWhileMoving()) {
            if (meal.phase() == ResidentMeal.Phase.MOVE_TO_DINING
                    && atDiningDestination(state, meal, actor.body()))
                return Optional.of(new ResidentMealColdStep(residentId, meal.phase(), now, meal.executionId()));
            if (meal.phase() == ResidentMeal.Phase.CLEAR_ACCESS
                    && port(state, meal).accessBoundary().cleared(actor.body()))
                return Optional.of(new ResidentMealColdStep(residentId, meal.phase(), now, meal.executionId()));
            if (meal.coldTravel().isPresent()) return arrivedTravelStep(state, meal, now);
            try {
                var route = routeToBoundary(state, meal);
                if (route.size() < 2) return Optional.empty();
                return Optional.of(routeStep(meal, now, route));
            } catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable unavailable) {
                return Optional.empty();
            }
        }
        if (meal.phase() == ResidentMeal.Phase.CONSUME && (!mayConsumeAt(state, meal, actor.body()) || !ResidentMealSeating.ready(state, meal, now)
                || ResidentMealSeating.use(state, meal).filter(use -> io.farfrontier.palemirror.frontier.v3.model.seating.SeatContacts.coldExit(state, use).isEmpty()).isPresent()))
            return Optional.empty();
        if (meal.phase() != ResidentMeal.Phase.MOVE)
            return Optional.of(new ResidentMealColdStep(residentId, meal.phase(), now, meal.executionId()));
        if (meal.coldTravel().isPresent()) return arrivedTravelStep(state, meal, now);
        try {
            List<SurfaceAnchor> route = ResidentMealKnownNavigation.path(state, meal);
            if (route.size() == 1 && !actor.supportingSurface().equals(serviceSurface(state, meal)))
                return Optional.empty();
            return Optional.of(route.size() > 1 ? routeStep(meal, now, route)
                    : new ResidentMealColdStep(residentId, meal.phase(), now, meal.executionId()));
        } catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable unavailable) {
            return Optional.empty();
        }
    }

    private static boolean coldEffectHeld(FrontierWorldState state, ResidentMeal meal) {
        return state.actorMovements().containsKey(meal.residentId()) || meal.pendingPhysicalStep().isPresent()
                || meal.phase() == ResidentMeal.Phase.TAKE && ReferenceContainerCustody.hasLiveCustody(state, meal.depotId())
                || meal.carriesFood() && !state.inventory().fungibleResources().bindingsAtAccount(meal.actorAccountId()).isEmpty();
    }

    private static ResidentMealColdStep routeStep(ResidentMeal meal, long now, List<SurfaceAnchor> route) {
        if (route.size() > TimedKnownRoute.MAX_SURFACES)
            throw new io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable(
                    io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.SAFETY_LIMIT,
                    "MEAL_LEG_RETENTION_LIMIT");
        return new ResidentMealColdStep(meal.residentId(), meal.phase(), now, Optional.empty(), meal.executionId(),
                Optional.of(new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteReceipt(route)));
    }

    private static Optional<ResidentMealColdStep> arrivedTravelStep(FrontierWorldState state, ResidentMeal meal, long now) {
        TimedKnownRoute travel = meal.coldTravel().orElseThrow();
        if (firstKnownBarrier(state, travel) >= 0
                || meal.phase() == ResidentMeal.Phase.MOVE
                    && !travel.route().getLast().equals(serviceSurface(state, meal))
                    && !ResidentMealKnownNavigation.waitingStationAvailable(state, meal, travel.route().getLast()))
            return Optional.of(new ResidentMealColdStep(meal.residentId(), meal.phase(), now, meal.executionId()));
        if (!travel.arrivedBy(now)) return Optional.empty();
        if (meal.phase() == ResidentMeal.Phase.MOVE
                && travel.route().getLast().equals(serviceSurface(state, meal))
                && !ResidentMealServiceAccess.available(state, meal.depotId(), meal.residentId()))
            return Optional.of(new ResidentMealColdStep(meal.residentId(), meal.phase(), now, meal.executionId()));
        return Optional.of(new ResidentMealColdStep(meal.residentId(), meal.phase(), now,
                Optional.of(travel.route().getLast()), meal.executionId()));
    }

    private static int firstKnownBarrier(FrontierWorldState state, TimedKnownRoute travel) {
        for (int index = 1; index < travel.route().size(); index++) {
            SurfaceAnchor surface = travel.route().get(index);
            BlockPosition support = surface.support();
            if (state.physicalDeltas().containsKey(support)
                    || state.physicalDeltas().containsKey(support.offset(0, 1, 0))
                    || state.physicalDeltas().containsKey(support.offset(0, 2, 0))) return index;
        }
        return -1;
    }

    /** A newly observed change behind the as-of body must not rewind the resident. */
    private static BodyPosition interruptionBodyAt(ResidentMeal meal, long atTick) {
        TimedKnownRoute travel = meal.coldTravel().orElseThrow();
        int index = travel.indexAt(Math.min(atTick, travel.arrivalTick() - 1L));
        return BodyPosition.above(travel.route().get(index));
    }

    /** Exact route-owner match for a newly witnessed physical cell change. */
    public static boolean travelIntersects(ResidentMeal meal, BlockPosition cell) {
        if (meal.coldTravel().isEmpty()) return false;
        List<SurfaceAnchor> route = meal.coldTravel().orElseThrow().route();
        for (int index = 1; index < route.size(); index++) {
            SurfaceAnchor surface = route.get(index);
            BlockPosition support = surface.support();
            if (cell.equals(support) || cell.equals(support.offset(0, 1, 0))
                    || cell.equals(support.offset(0, 2, 0))) return true;
        }
        return false;
    }

    private static long nextColdDue(FrontierWorldState state, ResidentMeal meal, long now) {
        if (meal.phase() == ResidentMeal.Phase.CLEAR_ACCESS
                && port(state, meal).accessBoundary().cleared(state.actorLocations().get(meal.residentId()).body()))
            return Math.addExact(now, 1L);
        if (meal.phase() != ResidentMeal.Phase.MOVE && !meal.carriesWhileMoving())
            return Math.addExact(now, state.bootstrap().ruleset().resourceHarvestColdTravelTicksPerEdge());
        if (meal.coldTravel().isPresent()) {
            TimedKnownRoute travel = meal.coldTravel().orElseThrow();
            return firstKnownBarrier(state, travel) >= 0 ? Math.addExact(now, 1L)
                    : Math.max(Math.addExact(now, 1L), travel.arrivalTick());
        }
        return Math.addExact(now, state.bootstrap().ruleset().resourceHarvestColdTravelTicksPerEdge()); // Initial route clock comes from the accepted receipt.
    }

    private static TimedKnownRoute timedRoute(FrontierWorldState state, ResidentMeal meal,
                                             List<SurfaceAnchor> route, long now) {
        MovementOrder order = new MovementOrder(meal.residentId(), meal.residentId(),
                FrontierWireTags.tag(meal.phase()), 1L, List.of(route.getLast()),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        AmbientActorLease previous = state.ambientLeases().get(meal.residentId());
        long epoch = previous == null ? 1L : Math.addExact(previous.revision(), 1L);
        return new TimedKnownRoute(order, route, now, ResidentWalkingPace.ticksPerEdge(state,meal.residentId(),io.farfrontier.palemirror.frontier.v3.model.navigation.LocomotionMode.WALK), epoch);
    }

    /** Entrance ends at the semantic station; clearance still witnesses the first exit. */
    private static List<SurfaceAnchor> routeToBoundary(FrontierWorldState state, ResidentMeal meal) {
        List<SurfaceAnchor> route = meal.phase() == ResidentMeal.Phase.MOVE
                ? ResidentMealKnownNavigation.path(state, meal)
                : ResidentMealKnownNavigation.returnPath(state, meal);
        if (meal.phase() == ResidentMeal.Phase.MOVE_TO_DINING) return route;
        ServiceAccessBoundary boundary = port(state, meal).accessBoundary();
        if (meal.phase() != ResidentMeal.Phase.MOVE && boundary.occupied(route.getFirst().standingBody())) {
            for (int index = 1; index < route.size() - 1; index++)
                if (boundary.cleared(route.get(index).standingBody()))
                    return List.copyOf(route.subList(0, index + 1));
        }
        return route;
    }

    public static SurfaceAnchor serviceSurface(FrontierWorldState state, ResidentMeal meal) {
        return port(state, meal).interactionStation(state);
    }

    /** Business intent only: the shared pedestrian navigator owns geometry and locomotion. */
    public static SurfaceAnchor goalSurface(FrontierWorldState state, ResidentMeal meal) {
        return switch (meal.phase()) {
            case MOVE, TAKE -> serviceSurface(state, meal);
            case CLEAR_ACCESS -> meal.clearingSurface();
            case MOVE_TO_DINING, CONSUME -> ResidentDiningPlaces.hint(state, meal.settlementId(), meal.destination());
        };
    }

    public static PhysicalStackAddress inventoryAddress(FrontierWorldState state, ResidentMeal meal) {
        var entity = SceneLease.deterministicEntityId(state.bootstrap().worldId(), meal.residentId());
        return switch (meal.inventorySlot()) {
            case ActorItemSlot.Pocket pocket -> new PhysicalStackAddress.ActorPocket(meal.residentId(), entity, pocket.index());
            case ActorItemSlot.Hand hand -> new PhysicalStackAddress.ActorHand(meal.residentId(), entity, hand.hand());
            case ActorItemSlot.AttachedStorage ignored -> throw new IllegalArgumentException("a meal must enter the eater's personal inventory before consumption");
        };
    }

    private static boolean coversPortion(Map<SubjectId, Integer> lots, FoodPortion portion) {
        return portion.lotQuantities().entrySet().stream().allMatch(entry ->
                lots.getOrDefault(entry.getKey(), 0) >= entry.getValue());
    }

    /** Reducer for a witnessed COLD-only stage; no HOT source or hand may be spent here. */
    public static FrontierWorldState reduceColdStep(FrontierWorldState state, SubjectId subject,
                                                     ResidentMealColdStep step) {
        ResidentMeal meal = state.humanPopulation().meals().get(step.residentId());
        if (!subject.equals(step.residentId()) || meal == null || !meal.executionId().equals(step.executionId())
                || meal.phase() != step.expectedPhase()
                || step.atTick() < meal.startedAtTick())
            throw new IllegalArgumentException("cold meal step has no exact retained predecessor");
        ActorLocation actor = state.actorLocations().get(subject);
        if (actor == null || actor.condition().status() != ActorLifeStatus.ALIVE
                || !ActorExecutionCoordinator.coldAvailable(state, subject))
            throw new IllegalArgumentException("cold meal step competes with a loaded or dead resident body");
        state.actorExecutions().requireCurrent(meal.executionId());
        if (coldEffectHeld(state, meal)) throw new IllegalArgumentException("COLD meal step competes with a pending or live physical item effect");
        if (step.plannedRoute().isPresent()) {
            var route = step.plannedRoute().orElseThrow().route();
            if (meal.coldTravel().isPresent() || !route.getFirst().equals(actor.supportingSurface()))
                throw new IllegalArgumentException("accepted meal route lost its exact departure");
            ResidentMealKnownNavigation.requireMovementRoute(state, meal, route);
            return state.withHumanPopulation(state.humanPopulation().advanceMeal(meal,
                    meal.withColdTravel(timedRoute(state, meal, route, step.atTick()))));
        }
        return switch (meal.phase()) {
            case MOVE -> {
                if (meal.coldTravel().isPresent() && !step.equals(arrivedTravelStep(state, meal, step.atTick()).orElse(null)))
                    throw new IllegalArgumentException("meal COLD movement differs from its retained travel");
                if (meal.coldTravel().isEmpty() && (step.nextSurface().isPresent()
                        || !actor.supportingSurface().equals(serviceSurface(state, meal))))
                    throw new IllegalArgumentException("meal movement lacks an accepted route or exact station");
                if (meal.coldTravel().isPresent() && step.nextSurface().isEmpty()) {
                    var actors = ImmutableLookupMap.withEntry(state.actorLocations(), subject,
                            actor.withBody(interruptionBodyAt(meal, step.atTick())));
                    yield state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(actors)
                            .humanPopulation(state.humanPopulation().advanceMeal(meal,
                                    meal.withoutColdTravel())));
                }
                if (step.nextSurface().isPresent()) {
                    var actors = ImmutableLookupMap.withEntry(state.actorLocations(), subject,
                            actor.withBody(BodyPosition.above(step.nextSurface().orElseThrow())));
                    ResidentMeal arrived = meal.withoutColdTravel();
                    yield state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(actors)
                            .humanPopulation(state.humanPopulation().advanceMeal(meal, arrived)));
                }
                if (!actor.supportingSurface().equals(serviceSurface(state, meal)))
                    throw new IllegalArgumentException("meal arrival lacks its exact depot station body");
                if (!ResidentMealServiceAccess.available(state, meal.depotId(), subject))
                    throw new IllegalArgumentException("meal entrance lacks its current access admission");
                yield state.withHumanPopulation(state.humanPopulation().advanceMeal(meal,
                        meal.advance(ResidentMeal.Phase.TAKE)));
            }
            case TAKE -> {
                ExactInventory inventory = ActorItemCustody.transferCold(state, takeOrder(state, meal));
                yield state.withChanges(FrontierWorldStateUpdate.begin().inventory(inventory)
                        .humanPopulation(state.humanPopulation().advanceMeal(meal,
                                meal.advance(ResidentMeal.Phase.CLEAR_ACCESS))));
            }
            case CONSUME -> {
                if (!mayConsumeAt(state, meal, actor.body()) || !ResidentMealSeating.ready(state, meal, step.atTick()))
                    throw new IllegalArgumentException("cold meal consumption lacks its retained eating body outside service access");
                FungibleResourceLedger ledger = state.inventory().fungibleResources()
                        .destroy(meal.actorAccountId(), meal.portion().lotQuantities(),
                                Map.of(meal.claimId(), meal.portion().quantity()));
                var settled = ResidentMealSeating.finishCold(state, meal, step.atTick());
                HumanPopulation people = settled.humanPopulation().consumeResidentFood(subject, step.atTick(), meal.portion().nutritionUnits(),
                        state.bootstrap().ruleset().residentLife())
                        .completeMeal(meal);
                yield settled.withChanges(FrontierWorldStateUpdate.begin()
                        .inventory(state.inventory().withFungibleResources(ledger)).humanPopulation(people)
                        .actorExecutions(state.actorExecutions().finish(meal.executionId())));
            }
            case CLEAR_ACCESS, MOVE_TO_DINING -> {
                if (meal.coldTravel().isPresent() && !step.equals(arrivedTravelStep(state, meal, step.atTick()).orElse(null)))
                    throw new IllegalArgumentException("meal COLD clearance differs from its retained travel");
                if (meal.coldTravel().isEmpty() && step.nextSurface().isPresent())
                    throw new IllegalArgumentException("meal clearance lacks an accepted route");
                if (meal.phase() == ResidentMeal.Phase.CLEAR_ACCESS
                        && port(state, meal).accessBoundary().cleared(actor.body()))
                    yield state.withHumanPopulation(state.humanPopulation().advanceMeal(meal,
                            meal.advance(ResidentMeal.Phase.MOVE_TO_DINING)));
                if (meal.coldTravel().isPresent() && step.nextSurface().isEmpty()) {
                    var actors = ImmutableLookupMap.withEntry(state.actorLocations(), subject,
                            actor.withBody(interruptionBodyAt(meal, step.atTick())));
                    yield state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(actors)
                            .humanPopulation(state.humanPopulation().advanceMeal(meal,
                                    meal.withoutColdTravel())));
                }
                if (step.nextSurface().isPresent()) {
                    var actors = ImmutableLookupMap.withEntry(state.actorLocations(), subject,
                            actor.withBody(BodyPosition.above(step.nextSurface().orElseThrow())));
                    ResidentMeal arrived = meal.withoutColdTravel();
                    yield state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(actors)
                            .humanPopulation(state.humanPopulation().advanceMeal(meal, arrived)));
                }
                if (meal.phase() == ResidentMeal.Phase.MOVE_TO_DINING) {
                    if (!atDiningDestination(state, meal, actor.body()))
                        throw new IllegalArgumentException("meal dining arrival is outside its retained area");
                    yield state.withHumanPopulation(state.humanPopulation().advanceMeal(meal, meal.advance(ResidentMeal.Phase.CONSUME)));
                }
                if (!ResidentMealServiceAccess.cleared(state, meal, actor.body()))
                    throw new IllegalArgumentException("meal cannot release an occupied service throat");
                yield state.withHumanPopulation(state.humanPopulation().advanceMeal(meal, meal.advance(ResidentMeal.Phase.MOVE_TO_DINING)));
            }
        };
    }
}
