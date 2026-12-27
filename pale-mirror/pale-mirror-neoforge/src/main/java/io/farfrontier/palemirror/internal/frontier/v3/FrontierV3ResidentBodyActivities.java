package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.LocomotionMode;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

/** Composition of adopted families' body capabilities. The shared body/travel owners do not interpret guard phases. */
final class FrontierV3ResidentBodyActivities implements FrontierV3OwnedBodyTravel.Source {
    @FunctionalInterface private interface GoalFactory {
        Optional<FrontierV3OwnedBodyTravel.Goal> read(FrontierV3ResidentBodyActivities composition, ResidentAuthorityState authority,
                ActorBodyState body, FrontierWorldState geometry, ResidentAuthorityState.Grant grant);
    }
    private record Capability(GoalFactory goal, java.util.function.BiPredicate<FrontierV3SecurityOwners.Bindings, ResidentAuthorityState.Grant> departure,
            java.util.function.BiPredicate<FrontierV3SecurityOwners.Bindings, ResidentAuthorityState.Grant> birth,
            java.util.function.BiPredicate<FrontierV3SecurityOwners.Bindings, ResidentAuthorityState.Grant> courtesy) { }
    /** Family adapters are named only here; shared body/travel code consumes this contract. */
    private static final Map<ActorActivityKind, Capability> CAPABILITIES = Map.ofEntries(
            Map.entry(ActorActivityKind.PRESENCE, new Capability(FrontierV3ResidentBodyActivities::presence, (addresses, grant) -> true, (addresses, grant) -> true, FrontierV3ResidentBodyActivities::presenceCourtesy)),
            Map.entry(ActorActivityKind.MEAL, new Capability(FrontierV3ResidentBodyActivities::meal, FrontierV3ResidentBodyActivities::mealSaved, FrontierV3ResidentBodyActivities::mealDeparture, FrontierV3ResidentBodyActivities::mealCourtesy)),
            Map.entry(ActorActivityKind.REST, new Capability(FrontierV3ResidentBodyActivities::sleep, FrontierV3ResidentBodyActivities::sleepSaved, FrontierV3ResidentBodyActivities::sleepDeparture,
                FrontierV3ResidentBodyActivities::sleepCourtesy)),
            Map.entry(ActorActivityKind.PRODUCTION, new Capability(FrontierV3ResidentBodyActivities::production, (addresses, grant) -> true, (addresses, grant) -> true, FrontierV3ResidentBodyActivities::productionCourtesy)),
            Map.entry(ActorActivityKind.FIELD_HARVEST, new Capability(FrontierV3ResidentBodyActivities::field, FrontierV3ResidentBodyActivities::fieldDeparture, FrontierV3ResidentBodyActivities::fieldBirth,
                FrontierV3ResidentBodyActivities::fieldCourtesy)),
            Map.entry(ActorActivityKind.EXTRACTION, new Capability(FrontierV3ResidentBodyActivities::mine, FrontierV3ResidentBodyActivities::mineDeparture, FrontierV3ResidentBodyActivities::mineBirth, FrontierV3ResidentBodyActivities::mineCourtesy)),
            Map.entry(ActorActivityKind.FORESTRY, new Capability(FrontierV3ResidentBodyActivities::forest, FrontierV3ResidentBodyActivities::forestDeparture, FrontierV3ResidentBodyActivities::forestBirth,
                FrontierV3ResidentBodyActivities::forestCourtesy)),
            Map.entry(ActorActivityKind.CLINICAL_CARE, new Capability(FrontierV3ResidentBodyActivities::clinical, FrontierV3ResidentBodyActivities::clinicalDeparture, FrontierV3ResidentBodyActivities::clinicalBirth,
                    FrontierV3ResidentBodyActivities::clinicalDeparture)),
            Map.entry(ActorActivityKind.COURIER, new Capability(FrontierV3ResidentBodyActivities::courier, FrontierV3ResidentBodyActivities::courierDeparture, FrontierV3ResidentBodyActivities::courierBirth,
                FrontierV3ResidentBodyActivities::courierDeparture)),
            Map.entry(ActorActivityKind.TRADE_TRANSPORT, new Capability(FrontierV3ResidentBodyActivities::trade, FrontierV3ResidentBodyActivities::tradeDeparture, FrontierV3ResidentBodyActivities::tradeBirth,
                FrontierV3ResidentBodyActivities::tradeDeparture)),
            Map.entry(ActorActivityKind.GROUP_MEMBER, new Capability((composition, authority, body, geometry, grant) ->
                    FrontierV3TransportBody.goal(composition.bindings.get(), authority, body, geometry, grant), FrontierV3TransportBody::departure, FrontierV3TransportBody::birth,
                    FrontierV3TransportBody::departure)),
            Map.entry(ActorActivityKind.GUARD, new Capability(FrontierV3ResidentBodyActivities::guard, FrontierV3ResidentBodyActivities::guardDeparture, (addresses, grant) -> true, FrontierV3ResidentBodyActivities::guardDeparture)),
            Map.entry(ActorActivityKind.LEISURE, new Capability(FrontierV3ResidentBodyActivities::personal, FrontierV3ResidentBodyActivities::personalSaved, FrontierV3ResidentBodyActivities::personalDeparture,
                FrontierV3ResidentBodyActivities::personalDeparture)),
            Map.entry(ActorActivityKind.SAFETY, new Capability(FrontierV3ResidentBodyActivities::personal, FrontierV3ResidentBodyActivities::personalSaved, FrontierV3ResidentBodyActivities::personalDeparture,
                FrontierV3ResidentBodyActivities::personalDeparture)));
    private final Supplier<FrontierV3SecurityOwners.Bindings> bindings;
    FrontierV3ResidentBodyActivities(Supplier<FrontierV3SecurityOwners.Bindings> bindings) { this.bindings = bindings; }
    /** Free time belongs to the household where people rest by need, and to personal behaviour elsewhere. */
    private static Capability require(ResidentAuthorityState.Grant grant) {
        var kind = grant.execution().activityKind();
        var capability = CAPABILITIES.get(kind == ActorActivityKind.LEISURE && grant.controller().kind() == CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY ? ActorActivityKind.REST : kind);
        if (capability == null) throw new IllegalArgumentException("activity has no registered independent body capability: " + kind);
        return capability;
    }
    /** Every family owns its safe spatial checkpoint; the coordinator sees only this answer. */
    boolean courtesyReady(ResidentAuthorityState authority, ActorBodyState body) {
        var addresses = bindings.get(); var grant = authority.current().orElse(null); var actor = authority.owner().subject();
        if (addresses == null || grant == null || !authority.permitsActuation(grant.execution()) || !FrontierV3OwnedBodyStock.idle(addresses, actor)) return false;
        if (addresses.actorEquipment(actor).stream().anyMatch(item -> item.preparingCold() || item.failed() || item.state().isEmpty()
                || item.state().orElseThrow().nativePending())) return false;
        if (grant.execution().activityKind() == ActorActivityKind.MEAL) {
            var person = householdPerson(addresses, grant); var meal = person == null ? null : person.meal().orElse(null);
            if (meal != null && meal.activity().phase() == ResidentMeal.Phase.MOVE_TO_DINING && meal.seat()
                    .filter(use -> body.location().supportingSurface().equals(use.place().approach())).isPresent()) return false;
        }
        return require(grant).courtesy().test(addresses, grant);
    }
    private static SettlementActivityState.Person householdPerson(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        if (grant.controller().kind() != CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY) return null;
        var home = addresses.activities().get(grant.controller().subject());
        if (home == null || home.failed() || !home.owner.equals(grant.controller())) return null;
        return home.state().map(state -> state.people().get(grant.execution().actorId())).orElse(null);
    }
    private static boolean presenceCourtesy(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var person = householdPerson(addresses, grant);
        return person != null && person.meal().isEmpty() && person.production().isEmpty() && person.rest().isEmpty();
    }
    private static Optional<HouseholdRest> sleeping(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var person = householdPerson(addresses, grant);
        return person == null ? Optional.empty() : person.rest().filter(sleep -> sleep.admission().successor().equals(grant.execution()));
    }
    private static boolean sleepSaved(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) { return sleeping(addresses, grant).isPresent(); }
    private static boolean sleepDeparture(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        return sleeping(addresses, grant).filter(HouseholdRest::seatSettled).isPresent();
    }
    /** Somebody walking to bed steps aside for others; a sleeper does not. */
    private static boolean sleepCourtesy(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        return sleeping(addresses, grant).filter(sleep -> sleep.seatSettled() && !sleep.settled()).isPresent();
    }
    private Optional<FrontierV3OwnedBodyTravel.Goal> sleep(ResidentAuthorityState authority, ActorBodyState body, FrontierWorldState geometry, ResidentAuthorityState.Grant grant) {
        var addresses = bindings.get(); if (addresses == null || !FrontierV3OwnedBodyStock.idle(addresses, authority.owner().subject())) return Optional.empty();
        var sleep = sleeping(addresses, grant).filter(value -> !value.settled()).orElse(null); if (sleep == null) return Optional.empty();
        var profile = authority.profile().orElseThrow(); var place = sleep.seat().map(SeatUse::place);
        long ticks = Math.max(1L, (long) Math.ceil(1.0 / ResidentWalkingPace.read(geometry.bootstrap().ruleset(), profile, LocomotionMode.WALK).blocksPerTick()));
        return SettlementRestReview.movement(sleep).map(order -> new FrontierV3OwnedBodyTravel.Goal(grant, order, ticks, LocomotionMode.WALK, ScheduledExecutionUrgency.ORDINARY, geometry, () -> {
            var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, profile.settlementId(), body.location().supportingSurface()));
            place.ifPresent(value -> passages.addAll(io.farfrontier.palemirror.frontier.v3.model.seating.SeatContacts.passages(geometry, value)));
            return PedestrianLocalDeparture.forOwnedResident(geometry, profile, ActorActuationFacts.owned(body.owner(), body.location(),
                    Optional.ofNullable(body.recovery().current().get(ActorBodyId.recoveryBindingId(authority.owner().subject()))), authority), passages);
        }));
    }
    private static boolean mealSaved(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var person = householdPerson(addresses, grant);
        return person != null && person.meal().filter(meal -> meal.activity().executionId().equals(grant.execution())).isPresent();
    }
    private static boolean mealDeparture(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var person = householdPerson(addresses, grant);
        return person != null && person.meal().filter(meal -> meal.activity().executionId().equals(grant.execution()) && meal.seatSettled()).isPresent();
    }
    private static boolean mealCourtesy(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var person = householdPerson(addresses, grant); var job = person == null ? null : person.meal().orElse(null);
        return job != null && job.activity().executionId().equals(grant.execution()) && job.seatSettled()
                && (job.stage() == SettlementActivityState.Stage.CLEARING || job.stage() == SettlementActivityState.Stage.ACTIVE
                    && job.activity().phase() != ResidentMeal.Phase.TAKE && job.activity().phase() != ResidentMeal.Phase.CONSUME);
    }
    private static boolean productionCourtesy(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var person = householdPerson(addresses, grant); var job = person == null ? null : person.production().orElse(null);
        if (job == null || !job.admission().successor().equals(grant.execution())) return false;
        if (job.stage() == SettlementActivityState.Stage.CLEARING) return true;
        if (job.stage() != SettlementActivityState.Stage.ACTIVE) return false;
        if (job.phase() == HouseholdProductionJob.Phase.TO_SOURCE || job.phase() == HouseholdProductionJob.Phase.TO_DESTINATION) return true;
        if (job.awaitingSupply().isPresent() || job.phase() == HouseholdProductionJob.Phase.WAITING_ORDER) return true;
        if (job.phase() != HouseholdProductionJob.Phase.WORK) return false;
        var handle = addresses.stations().get(job.station().id());
        return handle != null && !handle.failed() && handle.state().filter(state -> state.station().equals(job.station())
                && state.permitsCourtesy(grant, job.operation())).isPresent();
    }
    private static boolean fieldCourtesy(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        if (!fieldDeparture(addresses, grant)) return false;
        var job = addresses.cultivations().get(grant.controller().subject()).state().orElseThrow().jobs().get(grant.execution().actorId());
        return job.admission().successor().equals(grant.execution()) && job.work().filter(value -> value.completed().isPresent()).isEmpty() && switch (job.phase()) {
            case TO_TOOL, TAKE_TOOL, SELECT_CELL, TO_CELL, TO_STORE, TO_RETURN_TOOL, RETURN_TOOL, CLEARING -> true;
            default -> false;
        };
    }
    private static boolean forestCourtesy(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        if (!forestDeparture(addresses, grant)) return false;
        var job = addresses.forestries().get(grant.controller().subject()).state().orElseThrow().jobs().get(grant.execution().actorId());
        return job.admission().successor().equals(grant.execution()) && job.work().filter(value -> value.completed().isPresent()).isEmpty() && switch (job.phase()) {
            case TO_TOOL, TAKE_TOOL, TO_TREE, TO_GROVE, TO_STORE, TO_RETURN_TOOL, RETURN_TOOL, CLEARING -> true;
            default -> false;
        };
    }
    private static boolean mineCourtesy(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        if (!mineDeparture(addresses, grant)) return false;
        var job = addresses.extractions().get(grant.controller().subject()).state().orElseThrow().jobs().get(grant.execution().actorId());
        return job.admission().successor().equals(grant.execution()) && job.work().filter(value -> value.completed().isPresent()).isEmpty() && switch (job.phase()) {
            case TO_TOOL, TAKE_TOOL, TO_FACE, TO_STORE, TO_RETURN_TOOL, RETURN_TOOL, CLEARING -> true;
            default -> false;
        };
    }
    @Override public Optional<VitalityRecovery> recovery(SubjectId actor) {
        var addresses = bindings.get(); if (addresses == null) return Optional.empty();
        var home = addresses.residentHome(actor); var handle = addresses.clinicals().get(home);
        if (handle == null || handle.state().isEmpty()) return Optional.empty();
        if (handle.failed()) throw new IllegalStateException("clinical recovery owner stopped");
        var request = Optional.ofNullable(handle.state().orElseThrow().recovery().get(actor));
        if (request.filter(value -> !value.source().equals(handle.owner)).isPresent()) throw new IllegalArgumentException("foreign clinical recovery source");
        return request;
    }
    @Override public Optional<FrontierV3OwnedBodyTravel.Goal> goal(ResidentAuthorityState authority, ActorBodyState body, FrontierWorldState geometry) {
        var grant = authority.current().orElse(null); if (grant == null || !authority.permitsActuation(grant.execution())) return Optional.empty();
        return require(grant).goal().read(this, authority, body, geometry, grant);
    }
    private static boolean personalDeparture(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var handle = addresses.behaviours().get(grant.controller().subject());
        var job = handle == null || handle.failed() ? null : handle.state().map(state -> state.jobs().get(grant.execution().actorId())).orElse(null);
        return job != null && job.grant().equals(grant) && job.seat().filter(value -> value.phase() == io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse.Phase.SEATED || value.pendingBody().isPresent()).isEmpty();
    }
    /** Actual saved absence may retire a seated body; logical occupancy is retained until the local exit receipt. */
    private static boolean personalSaved(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var handle = addresses.behaviours().get(grant.controller().subject());
        return handle != null && !handle.failed() && handle.state().map(state -> state.jobs().get(grant.execution().actorId()))
                .filter(job -> job.grant().equals(grant)).isPresent();
    }
    private static Optional<SeatUse> retainedSeat(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        if (grant.controller().kind() == CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY) {
            var person = householdPerson(addresses, grant);
            return person == null ? Optional.empty() : person.meal().filter(meal -> meal.activity().executionId().equals(grant.execution())).flatMap(SettlementActivityState.Meal::seat)
                    .or(() -> sleeping(addresses, grant).flatMap(HouseholdRest::seat));
        }
        if (grant.controller().kind() != CanonicalOwnerId.Kind.RESIDENT_BEHAVIOUR) return Optional.empty();
        var handle = addresses.behaviours().get(grant.controller().subject());
        return handle == null || handle.failed() ? Optional.empty() : handle.state().map(state -> state.jobs().get(grant.execution().actorId()))
                .filter(job -> job.grant().equals(grant)).flatMap(ResidentBehaviourState.Job::seat);
    }
    @Override public Optional<ActorSeatExit> seatExit(ResidentAuthorityState authority, ActorBodyOwnerState body,
            FrontierWorldState geometry, ActorBodyTravel.Vacancy vacancy) {
        var addresses = bindings.get(); var grant = authority.current().orElse(null);
        if (addresses == null || grant == null || !FrontierV3OwnedBodyStock.idle(addresses, authority.owner().subject())) return Optional.empty();
        var use = retainedSeat(addresses, grant).filter(value -> value.phase() == SeatUse.Phase.SEATED && value.pendingBody().isEmpty()).orElse(null);
        if (use == null) return Optional.empty();
        if (body.lastAccepted().map(ActorBodyOwnerEvent::change).filter(value -> value instanceof ActorBodyOwnerEvent.SeatExited exited && exited.contact().seat().equals(use)).isPresent()) return Optional.empty();
        var origin = body.body().location().supportingSurface();
        try {
            var facts = ActorActuationFacts.owned(body.body().owner(), body.body().location(), Optional.empty(), authority);
            var knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, authority.profile().orElseThrow(), facts,
                    io.farfrontier.palemirror.frontier.v3.model.seating.SeatContacts.passages(geometry, use.place()));
            var exits = new LinkedHashSet<SurfaceAnchor>();
            if (!origin.equals(use.place().contact())) exits.add(origin);
            else { exits.add(use.place().egress()); for (var facing : FacilityFacing.values()) exits.add(new SurfaceAnchor(use.place().chair().offset(facing.x(), -1, facing.z()))); }
            return exits.stream().filter(point -> !point.equals(use.place().contact())).filter(knowledge::clearStation).findFirst()
                    .map(point -> new ActorSeatExit(grant, use, vacancy, origin, point));
        } catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable unavailable) { return Optional.empty(); }
    }
    @Override public boolean localPosePending(ResidentAuthorityState authority) {
        var addresses = bindings.get(); var grant = authority.current().orElse(null); if (addresses == null || grant == null) return false;
        return retainedSeat(addresses, grant).filter(value -> value.phase() == SeatUse.Phase.SEATED || value.pendingBody().isPresent()).isPresent();
    }
    private Optional<FrontierV3OwnedBodyTravel.Goal> personal(ResidentAuthorityState authority, ActorBodyState body, FrontierWorldState geometry, ResidentAuthorityState.Grant grant) {
        var addresses = bindings.get(); if (addresses == null || !FrontierV3OwnedBodyStock.idle(addresses, authority.owner().subject())) return Optional.empty();
        var handle = addresses.behaviours().get(grant.controller().subject());
        var job = handle == null || handle.failed() ? null : handle.state().map(state -> state.jobs().get(authority.owner().subject())).orElse(null);
        if (job == null || !job.grant().equals(grant) || !job.phase().isMovement()) return Optional.empty();
        var order = new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(grant.execution().activityOwnerId(), authority.owner().subject(),
                job.goalRevision(), job.goalRevision(), List.of(job.target()), TraversalCapability.PEDESTRIAN,
                io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.EXACT_STATION);
        var locomotion = job.purpose() == ResidentBehaviourState.Purpose.SAFETY ? LocomotionMode.RUN : LocomotionMode.WALK;
        var urgency = job.purpose() == ResidentBehaviourState.Purpose.SAFETY ? ScheduledExecutionUrgency.COMBAT : ScheduledExecutionUrgency.BACKGROUND;
        long ticks = Math.max(1L, (long) Math.ceil(1.0 / ResidentWalkingPace.read(geometry.bootstrap().ruleset(), authority.profile().orElseThrow(), locomotion).blocksPerTick()));
        var goal = new FrontierV3OwnedBodyTravel.Goal(grant, order, ticks, locomotion, urgency, geometry, () ->
                PedestrianLocalDeparture.forOwnedResident(geometry, authority.profile().orElseThrow(),
                        ActorActuationFacts.owned(body.owner(), body.location(), Optional.ofNullable(body.recovery().current().get(ActorBodyId.recoveryBindingId(authority.owner().subject()))), authority),
                        job.seat().map(use -> io.farfrontier.palemirror.frontier.v3.model.seating.SeatContacts.passages(geometry, use.place()))
                            .orElseGet(() -> PedestrianLocalDeparture.interiorPassages(geometry, authority.profile().orElseThrow().settlementId(), body.location().supportingSurface()))),
                job.routeHint().map(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof::surfaces).orElseGet(List::of));
        if (job.phase() == ResidentBehaviourState.Phase.ESCAPING) {
            var path = job.routeHint().orElseThrow();
            goal = goal.within(LocalNavigationEnvelope.along(path.surfaces(), List.of(path.destination())));
        }
        return Optional.of(goal);
    }
    private Optional<FrontierV3OwnedBodyTravel.Goal> presence(ResidentAuthorityState authority, ActorBodyState body, FrontierWorldState geometry, ResidentAuthorityState.Grant grant) {
        if (grant.controller().kind() != CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY) throw new IllegalArgumentException("presence body capability has another controller");
        return Optional.empty();
    }
    private static boolean guardDeparture(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var home = addresses.homes().get(grant.controller().subject());
        if (home == null || !home.owner().equals(grant.controller()) || home.failed() || home.view().isEmpty()) return false;
        var appointment = home.view().orElseThrow().state().appointments().get(grant.execution().activityOwnerId());
        return appointment != null && appointment.duty().execution().equals(grant.execution()) && clear(addresses, appointment);
    }
    private Optional<FrontierV3OwnedBodyTravel.Goal> meal(ResidentAuthorityState authority, ActorBodyState body, FrontierWorldState geometry, ResidentAuthorityState.Grant grant) {
        var addresses = bindings.get(); if (addresses == null || !FrontierV3OwnedBodyStock.idle(addresses, authority.owner().subject())) return Optional.empty();
        var home = addresses.activities().get(grant.controller().subject());
        if (home == null || home.failed() || !home.owner.equals(grant.controller())) return Optional.empty();
        var person = home.state().map(value -> value.people().get(authority.owner().subject())).orElse(null);
        var job = person == null ? null : person.meal().orElse(null);
        if (job == null || !job.seatSettled() || (job.stage() != SettlementActivityState.Stage.ACTIVE && job.stage() != SettlementActivityState.Stage.CLEARING) || !job.activity().executionId().equals(grant.execution())) return Optional.empty();
        var meal = job.activity();
        var station = job.stage() == SettlementActivityState.Stage.CLEARING ? job.returnTo() : switch (meal.phase()) {
            case MOVE -> job.supply().station();
            case CLEAR_ACCESS -> meal.clearingSurface();
            case MOVE_TO_DINING -> job.dining();
            case TAKE, CONSUME -> null;
        };
        if (station == null) return Optional.empty();
        boolean waitingAfterPickup = job.stage() == SettlementActivityState.Stage.ACTIVE
                && meal.phase() == ResidentMeal.Phase.CLEAR_ACCESS && meal.destination() instanceof MealDestination.Pending;
        var pickup = job.storageSupply().isPresent()
                ? addresses.resources().get(grant.controller().subject()).sources.get(meal.depotId()) : null;
        var order = job.stage() == SettlementActivityState.Stage.ACTIVE && meal.phase() == ResidentMeal.Phase.MOVE
                ? job.pickupMovement() : new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(meal.claimId(), meal.residentId(), job.stage() == SettlementActivityState.Stage.CLEARING ? 100 : FrontierWireTags.tag(meal.phase()), job.routeRevision(),
                List.of(station), TraversalCapability.PEDESTRIAN, io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.EXACT_STATION);
        long ticks = Math.max(1L, (long) Math.ceil(1.0 / ResidentWalkingPace.read(geometry.bootstrap().ruleset(), authority.profile().orElseThrow(), LocomotionMode.WALK).blocksPerTick()));
        var goal = new FrontierV3OwnedBodyTravel.Goal(grant, order, ticks, LocomotionMode.WALK, ScheduledExecutionUrgency.ORDINARY, geometry,
                () -> {
                    var passages = new ArrayList<>(ResidentDiningPlaces.passages(geometry, meal.settlementId(), meal.destination()));
                    passages.addAll(PedestrianLocalDeparture.interiorPassages(geometry, meal.settlementId(), job.returnTo()));
                    if (meal.source() instanceof ResidentFoodSource.Storage storage) {
                        var source = addresses.resources().get(grant.controller().subject()).sources.get(storage.containerId());
                        if (source != null) ShipmentEndpointComposition.withdrawal(geometry.bootstrap(), source.container(), meal.settlementId(),
                                ((ActorContainerItemOrder.Portion.Fungible) job.supply().portion()).sourceCustody(), true)
                                .ifPresent(endpoint -> passages.addAll(ShipmentEndpointComposition.passages(geometry, endpoint)));
                    }
                    return PedestrianLocalDeparture.forOwnedResident(geometry, authority.profile().orElseThrow(),
                            io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts.owned(body.owner(), body.location(),
                                Optional.ofNullable(body.recovery().current().get(io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.recoveryBindingId(meal.residentId()))), authority), passages);
                });
        if (job.stage() == SettlementActivityState.Stage.CLEARING || waitingAfterPickup)
            goal = goal.withCheckpoint(point -> FrontierV3MealContact.safeParking(geometry, body.location().navigationProfile(), pickup, point));
        return Optional.of(goal);
    }
    private Optional<FrontierV3OwnedBodyTravel.Goal> production(ResidentAuthorityState authority, ActorBodyState body, FrontierWorldState geometry, ResidentAuthorityState.Grant grant) {
        var addresses = bindings.get(); if (addresses == null || !FrontierV3OwnedBodyStock.idle(addresses, authority.owner().subject())) return Optional.empty();
        var home = addresses.activities().get(grant.controller().subject());
        if (home == null || home.failed() || !home.owner.equals(grant.controller())) return Optional.empty();
        var job = home.state().map(value -> value.people().get(authority.owner().subject())).flatMap(SettlementActivityState.Person::production).orElse(null);
        if (job == null || !job.admission().successor().equals(grant.execution())
                || job.stage() != SettlementActivityState.Stage.ACTIVE && job.stage() != SettlementActivityState.Stage.CLEARING
                || job.stage() == SettlementActivityState.Stage.ACTIVE && (job.phase() == HouseholdProductionJob.Phase.TAKE || job.phase() == HouseholdProductionJob.Phase.PLACE || job.phase() == HouseholdProductionJob.Phase.WAITING_RETURN || job.phase() == HouseholdProductionJob.Phase.PARKING)) return Optional.empty();
        var order = job.movementOrder();
        long ticks = Math.max(1L, (long) Math.ceil(1.0 / ResidentWalkingPace.read(geometry.bootstrap().ruleset(), authority.profile().orElseThrow(), LocomotionMode.WALK).blocksPerTick()));
        return Optional.of(new FrontierV3OwnedBodyTravel.Goal(grant, order, ticks, LocomotionMode.WALK, ScheduledExecutionUrgency.ORDINARY, geometry, () -> {
            var passages = productionPassages(addresses, geometry, home.owner.subject(), job);
            return PedestrianLocalDeparture.forOwnedResident(geometry, authority.profile().orElseThrow(),
                    ActorActuationFacts.owned(body.owner(), body.location(), Optional.ofNullable(body.recovery().current().get(ActorBodyId.recoveryBindingId(grant.execution().actorId()))), authority), passages);
        }));
    }
    static List<KnownPedestrianRouteKnowledge.SettlementPassage> productionPassages(FrontierV3SecurityOwners.Bindings addresses,
            FrontierWorldState geometry, SubjectId home, HouseholdProductionJob job) {
        var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, home, job.returnTo()));
        passages.addAll(PedestrianLocalDeparture.interiorPassages(geometry, home, job.station().workerStation()));
        var resources = addresses.resources().get(home);
        if (job.output() instanceof HouseholdProductionJob.EquipmentDelivery delivery)
            passages.addAll(ShipmentEndpointComposition.passages(geometry, delivery.destination()));
        job.maintenance().ifPresent(target -> {
            passages.addAll(ShipmentEndpointComposition.passages(geometry, target.transport().source()));
            passages.addAll(ShipmentEndpointComposition.passages(geometry, target.transport().destination()));
        });
        job.materialReturn().flatMap(HouseholdProductionJob.MaterialReturn::placement).ifPresent(order -> {
            var source = resources.sources.get(order.containerEndpoint().containerId());
            if (source != null && source.container().storage().isPresent()) passages.addAll(ShipmentEndpointComposition.passages(geometry, source.container().storage().orElseThrow().endpoint()));
        });
        for (var trip : job.transports()) {
            for (var endpoint : List.of(trip.take().containerEndpoint(), trip.place().containerEndpoint())) {
                var source = resources.sources.get(endpoint.containerId());
                if (source != null && source.container().storage().isPresent()) passages.addAll(ShipmentEndpointComposition.passages(geometry, source.container().storage().orElseThrow().endpoint()));
            }
        }
        return passages;
    }
    private static TradeJob tradeJob(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        if (grant.controller().kind() != CanonicalOwnerId.Kind.TRADE) return null;
        var handle = addresses.trades().get(grant.controller().subject());
        return handle == null || handle.failed() || !handle.owner.equals(grant.controller()) ? null : handle.state().flatMap(TradeOwnerState::job)
                .filter(value -> value.admission().successor().equals(grant.execution())).orElse(null);
    }
    private static boolean tradeBirth(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var job = tradeJob(addresses, grant); if (job == null) return false;
        for (var declared : List.of(job.cargo().source(), job.cargo().destination())) {
            var stock = addresses.resources().get(declared.subject());
            if (stock == null || stock.failed() || !stock.owner.equals(declared) || stock.state().isEmpty()) return false;
            if (stock.state().orElseThrow().cargo().carriers().contains(job.actor()) && !addresses.stockInputs(job.actor()).contains(stock)) return false;
        }
        return addresses.trades().get(grant.controller().subject()).state().orElseThrow().resource().filter(ResourceStockColdChange.class::isInstance).isEmpty()
                && job.phase() != TradeJob.Phase.EXPORTING && job.phase() != TradeJob.Phase.IMPORTING && job.phase() != TradeJob.Phase.ACKNOWLEDGING;
    }
    private static boolean tradeDeparture(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        return tradeBirth(addresses, grant) && addresses.trades().get(grant.controller().subject()).state().orElseThrow().resource().isEmpty();
    }
    private Optional<FrontierV3OwnedBodyTravel.Goal> trade(ResidentAuthorityState authority, ActorBodyState body, FrontierWorldState geometry, ResidentAuthorityState.Grant grant) {
        var addresses = bindings.get(); if (addresses == null || !FrontierV3OwnedBodyStock.idle(addresses, authority.owner().subject())) return Optional.empty();
        var job = tradeJob(addresses, grant);
        if (job == null || job.phase() != TradeJob.Phase.TO_SOURCE && job.phase() != TradeJob.Phase.TO_DESTINATION && job.phase() != TradeJob.Phase.CLEARING) return Optional.empty();
        var order = job.movementOrder();
        long ticks = Math.max(1L, (long) Math.ceil(1.0 / ResidentWalkingPace.read(geometry.bootstrap().ruleset(), authority.profile().orElseThrow(), LocomotionMode.WALK).blocksPerTick()));
        return Optional.of(new FrontierV3OwnedBodyTravel.Goal(grant, order, ticks, LocomotionMode.WALK, ScheduledExecutionUrgency.ORDINARY, geometry, () -> {
            var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, grant.controller().subject(), job.returnTo()));
            passages.addAll(ShipmentEndpointComposition.passages(geometry, job.cargo().pickup())); passages.addAll(ShipmentEndpointComposition.passages(geometry, job.cargo().receiving()));
            return PedestrianLocalDeparture.forOwnedResident(geometry, authority.profile().orElseThrow(),
                    ActorActuationFacts.owned(body.owner(), body.location(), Optional.ofNullable(body.recovery().current().get(ActorBodyId.recoveryBindingId(job.actor()))), authority), passages);
        }));
    }
    private static LogisticsJob courierJob(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        if (grant.controller().kind() != CanonicalOwnerId.Kind.LOGISTICS) return null;
        var handle = addresses.logistics().get(grant.controller().subject());
        if (handle == null || handle.failed() || !handle.owner.equals(grant.controller())) return null;
        return handle.state().map(value -> value.jobs().get(grant.execution().actorId())).filter(value -> value.grant().equals(grant)).orElse(null);
    }
    private static boolean courierBirth(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var job = courierJob(addresses, grant); if (job == null) return false;
        return addresses.logistics().get(grant.controller().subject()).state().orElseThrow().stock()
                .filter(value -> value instanceof ResourceStockColdChange && LogisticsOwnerState.access(value).activity().execution().actorId().equals(job.actor())).isEmpty();
    }
    private static boolean courierDeparture(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var job = courierJob(addresses, grant); if (job == null) return false;
        return addresses.logistics().get(grant.controller().subject()).state().orElseThrow().stock()
                .filter(value -> LogisticsOwnerState.access(value).activity().execution().actorId().equals(job.actor())).isEmpty()
                && (!(job.cargo() instanceof LogisticsJob.Equipment item) || item.pending().isEmpty());
    }
    private Optional<FrontierV3OwnedBodyTravel.Goal> courier(ResidentAuthorityState authority, ActorBodyState body, FrontierWorldState geometry, ResidentAuthorityState.Grant grant) {
        var addresses = bindings.get(); if (addresses == null || !FrontierV3OwnedBodyStock.idle(addresses, authority.owner().subject())) return Optional.empty();
        var job = courierJob(addresses, grant);
        if (job == null || job.phase() != LogisticsJob.Phase.TO_SOURCE && job.phase() != LogisticsJob.Phase.TO_DESTINATION && job.phase() != LogisticsJob.Phase.CLEARING) return Optional.empty();
        var order = new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(job.id(), job.actor(), job.phase().tag(), job.transition(),
                List.of(job.target()), TraversalCapability.PEDESTRIAN, io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.EXACT_STATION);
        long ticks = Math.max(1L, (long) Math.ceil(1.0 / ResidentWalkingPace.read(geometry.bootstrap().ruleset(), authority.profile().orElseThrow(), LocomotionMode.WALK).blocksPerTick()));
        var goal = new FrontierV3OwnedBodyTravel.Goal(grant, order, ticks, LocomotionMode.WALK, ScheduledExecutionUrgency.ORDINARY, geometry, () -> {
            var passages = new ArrayList<>(courierPassages(addresses, geometry, job));
            passages.addAll(PedestrianLocalDeparture.interiorPassages(geometry, grant.controller().subject(), job.returnTo()));
            passages.addAll(PedestrianLocalDeparture.interiorPassages(geometry, grant.controller().subject(), job.target()));
            return PedestrianLocalDeparture.forOwnedResident(geometry, authority.profile().orElseThrow(),
                    ActorActuationFacts.owned(body.owner(), body.location(), Optional.ofNullable(body.recovery().current().get(ActorBodyId.recoveryBindingId(job.actor()))), authority), passages);
        });
        if (job.phase() == LogisticsJob.Phase.TO_DESTINATION) {
            var prepared = addresses.logistics().get(grant.controller().subject()).departures.get(job.actor());
            if (prepared != null && prepared.matches(grant.execution(), body.location().navigationProfile(), order))
                goal = goal.withDeparture(prepared);
        }
        if (job.phase() == LogisticsJob.Phase.CLEARING)
            goal = goal.withCheckpoint(point -> ServiceClearanceRoutes.publicParkingPosition(geometry, body.location().navigationProfile(), point));
        return Optional.of(goal);
    }
    static List<KnownPedestrianRouteKnowledge.SettlementPassage> courierPassages(FrontierV3SecurityOwners.Bindings addresses,
            FrontierWorldState geometry, LogisticsJob job) {
        var passages = new ArrayList<KnownPedestrianRouteKnowledge.SettlementPassage>();
        if (job.cargo() instanceof LogisticsJob.Equipment item) {
            passages.addAll(ShipmentEndpointComposition.passages(geometry, item.pickup()));
            passages.addAll(ShipmentEndpointComposition.passages(geometry, item.receiving()));
        } else if (job.cargo() instanceof LogisticsJob.Materials material) {
            var sources = addresses.resources().get(job.admission().operation().producer().subject()).sources;
            for (var endpoint : List.of(material.trip().take().containerEndpoint(), material.trip().place().containerEndpoint())) {
                var source = sources.get(endpoint.containerId());
                if (source != null) source.container().storage().ifPresent(storage -> passages.addAll(ShipmentEndpointComposition.passages(geometry, storage.endpoint())));
            }
        }
        return passages;
    }
    private static boolean clinicalBirth(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var handle = addresses.clinicals().get(grant.controller().subject());
        return handle != null && !handle.failed() && handle.owner.equals(grant.controller()) && handle.state().flatMap(ClinicalOwnerState::session)
                .filter(session -> session.id().equals(grant.execution().activityOwnerId()) && session.participant(grant.execution().actorId()) != null
                    && session.participant(grant.execution().actorId()).grant().equals(grant)
                    && session.stock().filter(use -> use.request() instanceof ResourceStockColdChange).isEmpty()).isPresent();
    }
    private static boolean clinicalDeparture(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var handle = addresses.clinicals().get(grant.controller().subject());
        if (handle == null || handle.failed() || !handle.owner.equals(grant.controller())) return false;
        return handle.state().flatMap(ClinicalOwnerState::session).filter(session -> session.id().equals(grant.execution().activityOwnerId())
                && session.participant(grant.execution().actorId()) != null && session.participant(grant.execution().actorId()).grant().equals(grant)
                && session.stock().isEmpty()).isPresent();
    }
    private Optional<FrontierV3OwnedBodyTravel.Goal> clinical(ResidentAuthorityState authority, ActorBodyState body, FrontierWorldState geometry, ResidentAuthorityState.Grant grant) {
        if (grant.controller().kind() != CanonicalOwnerId.Kind.CLINICAL) throw new IllegalArgumentException("clinical body capability has another controller");
        var addresses = bindings.get(); if (addresses == null || !FrontierV3OwnedBodyStock.idle(addresses, authority.owner().subject())) return Optional.empty();
        var handle = addresses.clinicals().get(grant.controller().subject());
        if (handle == null || handle.failed() || !handle.owner.equals(grant.controller())) return Optional.empty();
        var session = handle.state().flatMap(ClinicalOwnerState::session).orElse(null); var actor = authority.owner().subject();
        if (session == null || session.participant(actor) == null || !session.participant(actor).grant().equals(grant)
                || session.phase() == ClinicalOwnerState.Phase.ADMITTING || session.phase() == ClinicalOwnerState.Phase.RELEASING) return Optional.empty();
        var order = new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(session.id(), actor, session.phase().wireTag(), 1,
                List.of(session.station(actor)), TraversalCapability.PEDESTRIAN, io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.EXACT_STATION);
        long ticks = Math.max(1L, (long) Math.ceil(1.0 / ResidentWalkingPace.read(geometry.bootstrap().ruleset(), authority.profile().orElseThrow(), LocomotionMode.WALK).blocksPerTick()));
        return Optional.of(new FrontierV3OwnedBodyTravel.Goal(grant, order, ticks, LocomotionMode.WALK, ScheduledExecutionUrgency.ORDINARY, geometry, () -> {
            var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, handle.owner.subject(), session.participant(actor).returnTo()));
            passages.addAll(PedestrianLocalDeparture.interiorPassages(geometry, handle.owner.subject(), session.station(actor)));
            session.supply().ifPresent(supply -> {
                var source = addresses.resources().get(handle.owner.subject()).sources.get(supply.containerEndpoint().containerId());
                if (source != null) passages.addAll(ShipmentEndpointComposition.passages(geometry, source.container().storage().orElseThrow().endpoint()));
            });
            return PedestrianLocalDeparture.forOwnedResident(geometry, authority.profile().orElseThrow(),
                    ActorActuationFacts.owned(body.owner(), body.location(), Optional.ofNullable(body.recovery().current().get(ActorBodyId.recoveryBindingId(actor))), authority), passages);
        }));
    }
    private static boolean fieldBirth(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var home = addresses.cultivations().get(grant.controller().subject());
        return home != null && home.owner.equals(grant.controller()) && !home.failed() && home.state().isPresent() && !home.coldBusy(grant.execution().actorId());
    }
    private static boolean fieldDeparture(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var home = addresses.cultivations().get(grant.controller().subject());
        if (home == null || home.failed() || !home.owner.equals(grant.controller()) || home.state().isEmpty()) return false;
        var job = home.state().orElseThrow().jobs().get(grant.execution().actorId());
        return job != null && job.id().equals(grant.execution().activityOwnerId()) && job.toolRequest().isEmpty() && job.stock().isEmpty()
                && job.work().filter(value -> value.execution().isPresent()).isEmpty();
    }
    private Optional<FrontierV3OwnedBodyTravel.Goal> field(ResidentAuthorityState authority, ActorBodyState body, FrontierWorldState geometry, ResidentAuthorityState.Grant grant) {
        if (grant.controller().kind() != CanonicalOwnerId.Kind.CULTIVATION) throw new IllegalArgumentException("field body capability has another controller");
        var addresses = bindings.get(); if (addresses == null || !FrontierV3OwnedBodyStock.idle(addresses, authority.owner().subject())) return Optional.empty();
        var home = addresses.cultivations().get(grant.controller().subject());
        if (home == null || home.failed() || !home.owner.equals(grant.controller())) return Optional.empty();
        var job = home.state().map(value -> value.jobs().get(authority.owner().subject())).orElse(null);
        if (job == null || !job.admission().successor().equals(grant.execution()) || job.goal().isEmpty() || job.toolRequest().isPresent()) return Optional.empty();
        var order = job.movementOrder().orElseThrow();
        return sourceWalk(authority, body, geometry, grant, order, addresses, job.returnTo(), job.equipment().map(value -> value.claim().source()).orElse(null),
                job.equipment().map(value -> value.returning().endpoint()).orElse(null), job.delivery());
    }
    private static boolean forestBirth(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var home = addresses.forestries().get(grant.controller().subject());
        return home != null && home.owner.equals(grant.controller()) && !home.failed() && home.state().isPresent() && !home.coldBusy(grant.execution().actorId());
    }
    private static boolean forestDeparture(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var home = addresses.forestries().get(grant.controller().subject());
        if (home == null || home.failed() || !home.owner.equals(grant.controller()) || home.state().isEmpty()) return false;
        var job = home.state().orElseThrow().jobs().get(grant.execution().actorId());
        return job != null && job.id().equals(grant.execution().activityOwnerId()) && job.toolRequest().isEmpty() && job.stock().isEmpty()
                && job.work().filter(value -> value.execution().isPresent()).isEmpty();
    }
    private Optional<FrontierV3OwnedBodyTravel.Goal> forest(ResidentAuthorityState authority, ActorBodyState body, FrontierWorldState geometry, ResidentAuthorityState.Grant grant) {
        if (grant.controller().kind() != CanonicalOwnerId.Kind.FORESTRY) throw new IllegalArgumentException("forest body capability has another controller");
        var addresses = bindings.get(); if (addresses == null || !FrontierV3OwnedBodyStock.idle(addresses, authority.owner().subject())) return Optional.empty();
        var home = addresses.forestries().get(grant.controller().subject());
        if (home == null || home.failed() || !home.owner.equals(grant.controller())) return Optional.empty();
        var job = home.state().map(value -> value.jobs().get(authority.owner().subject())).orElse(null);
        if (job == null || !job.admission().successor().equals(grant.execution()) || job.goal().isEmpty() || job.toolRequest().isPresent()) return Optional.empty();
        var order = job.movementOrder().orElseThrow();
        return sourceWalk(authority, body, geometry, grant, order, addresses, job.returnTo(), job.toolClaim().source(),
                job.toolReturn(), job.delivery());
    }
    private static boolean mineBirth(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var home = addresses.extractions().get(grant.controller().subject());
        return home != null && home.owner.equals(grant.controller()) && !home.failed() && home.state().isPresent() && !home.coldBusy(grant.execution().actorId());
    }
    private static boolean mineDeparture(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState.Grant grant) {
        var home = addresses.extractions().get(grant.controller().subject());
        if (home == null || home.failed() || !home.owner.equals(grant.controller()) || home.state().isEmpty()) return false;
        var job = home.state().orElseThrow().jobs().get(grant.execution().actorId());
        return job != null && job.id().equals(grant.execution().activityOwnerId()) && job.toolRequest().isEmpty() && job.stock().isEmpty()
                && job.work().filter(value -> value.execution().isPresent()).isEmpty();
    }
    private Optional<FrontierV3OwnedBodyTravel.Goal> mine(ResidentAuthorityState authority, ActorBodyState body, FrontierWorldState geometry, ResidentAuthorityState.Grant grant) {
        if (grant.controller().kind() != CanonicalOwnerId.Kind.EXTRACTION) throw new IllegalArgumentException("mine body capability has another controller");
        var addresses = bindings.get(); if (addresses == null || !FrontierV3OwnedBodyStock.idle(addresses, authority.owner().subject())) return Optional.empty();
        var home = addresses.extractions().get(grant.controller().subject());
        if (home == null || home.failed() || !home.owner.equals(grant.controller())) return Optional.empty();
        var job = home.state().map(value -> value.jobs().get(authority.owner().subject())).orElse(null);
        if (job == null || !job.admission().successor().equals(grant.execution()) || job.goal().isEmpty() || job.toolRequest().isPresent()) return Optional.empty();
        var order = job.movementOrder().orElseThrow();
        return sourceWalk(authority, body, geometry, grant, order, addresses, job.returnTo(), job.toolClaim().source(),
                job.toolReturn(), job.delivery());
    }
    private static Optional<FrontierV3OwnedBodyTravel.Goal> sourceWalk(ResidentAuthorityState authority, ActorBodyState body,
            FrontierWorldState geometry, ResidentAuthorityState.Grant grant, io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder order,
            FrontierV3SecurityOwners.Bindings addresses, SurfaceAnchor returnTo, ShipmentEndpoint toolSource, ShipmentEndpoint toolReturn,
            Optional<ActorContainerItemOrder> deliveryOrder) {
        long ticks = Math.max(1L, (long) Math.ceil(1.0 / ResidentWalkingPace.read(geometry.bootstrap().ruleset(), authority.profile().orElseThrow(), LocomotionMode.WALK).blocksPerTick()));
        return Optional.of(new FrontierV3OwnedBodyTravel.Goal(grant, order, ticks, LocomotionMode.WALK, ScheduledExecutionUrgency.ORDINARY, geometry, () -> {
            var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, grant.controller().subject(), returnTo));
            if (toolSource != null) passages.addAll(ShipmentEndpointComposition.passages(geometry, toolSource));
            if (toolReturn != null) passages.addAll(ShipmentEndpointComposition.passages(geometry, toolReturn));
            deliveryOrder.ifPresent(delivery -> {
                var resource = addresses.resources().get(grant.controller().subject()); var source = resource == null ? null : resource.sources.get(delivery.containerEndpoint().containerId());
                if (source != null && source.container().storage().isPresent()) passages.addAll(ShipmentEndpointComposition.passages(geometry, source.container().storage().orElseThrow().endpoint()));
            });
            return PedestrianLocalDeparture.forOwnedResident(geometry, authority.profile().orElseThrow(),
                    ActorActuationFacts.owned(body.owner(), body.location(), Optional.ofNullable(body.recovery().current().get(ActorBodyId.recoveryBindingId(order.actorId()))), authority), passages);
        }));
    }
    record GuardMotion(GuardRecruitmentState.Appointment appointment, boolean grouped,
            Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder> order, List<SurfaceAnchor> hint) { }
    /** The goal reader and readiness comparison share the same immutable facts;
     * passive native coordinates and unrelated security observations are excluded. */
    static Map<SubjectId, List<GuardMotion>> guardMotions(GuardRecruitmentState state) {
        return state.appointments().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(entry -> guardMotion(state, entry.getValue()))
                .collect(java.util.stream.Collectors.groupingBy(value -> value.appointment().duty().execution().actorId()));
    }
    private static GuardMotion guardMotion(GuardRecruitmentState state, GuardRecruitmentState.Appointment appointment) {
        var duty = appointment.duty();
        var order = appointment.retirement().filter(value -> value.phase() == GuardRecruitmentState.RetirementPhase.CLEARING_SERVICE)
                .flatMap(GuardRecruitmentState.Retirement::exit).map(GuardRecruitmentState.ServiceExit::order)
                .orElseGet(() -> duty.phase() == GuardDuty.Phase.ON_DUTY ? duty.mission().map(ignored -> duty.missionOrder()).orElse(null) : duty.order());
        var inspections = state.routePatrols();
        boolean grouped = inspections.controls(duty.execution()) && state.security().response(duty.id()).isEmpty()
                && appointment.retirement().isEmpty();
        if (grouped) order = inspections.movement(duty).orElse(null);
        var hint = List.<SurfaceAnchor>of();
        if (order != null && grouped && inspections.patrol().filter(value -> value.mode() == GuardRoutePatrol.Mode.REJOINING).isEmpty()) {
            var origin = inspections.selection().filter(value -> value.member(duty.execution())).map(value -> value.origins().get(duty.execution().actorId()))
                    .orElseGet(() -> inspections.patrol().orElseThrow().bodies().get(duty.execution().actorId()));
            hint = List.of(origin.supportingSurface(), order.legalStations().getFirst()).stream().distinct().toList();
        }
        return new GuardMotion(appointment, grouped, Optional.ofNullable(order), hint);
    }

    private Optional<FrontierV3OwnedBodyTravel.Goal> guard(ResidentAuthorityState authority, ActorBodyState body, FrontierWorldState geometry, ResidentAuthorityState.Grant grant) {
        if (grant.controller().kind() != CanonicalOwnerId.Kind.SETTLEMENT_SECURITY) throw new IllegalArgumentException("guard body capability has another controller");
        var addresses = bindings.get(); if (addresses == null) return Optional.empty();
        var home = addresses.homes().get(grant.controller().subject());
        if (home == null || !home.owner().equals(grant.controller()) || home.view().isEmpty()) return Optional.empty();
        var state = home.view().orElseThrow().state();
        var appointment = state.appointments().get(grant.execution().activityOwnerId());
        if (appointment == null || !appointment.duty().execution().equals(grant.execution()) || !clear(addresses, appointment)) return Optional.empty();
        var duty = appointment.duty(); var motion = guardMotion(state, appointment);
        if (motion.order().isEmpty() || !body.owner().subject().equals(duty.execution().actorId())) return Optional.empty();
        var profile = authority.profile().orElseThrow();
        long ticks = Math.max(1L, (long) Math.ceil(1.0 / ResidentWalkingPace.read(geometry.bootstrap().ruleset(), profile, LocomotionMode.WALK).blocksPerTick()));
        var urgency = duty.mission().flatMap(io.farfrontier.palemirror.frontier.v3.model.security.GuardMission::response).isPresent()
                ? ScheduledExecutionUrgency.COMBAT : ScheduledExecutionUrgency.ORDINARY;
        return Optional.of(new FrontierV3OwnedBodyTravel.Goal(grant, motion.order().orElseThrow(), ticks, LocomotionMode.WALK, urgency, geometry,
                () -> KnownPedestrianRouteKnowledge.forPublicJourney(geometry, duty.home(), List.of()).forProfile(body.location().navigationProfile()), motion.hint()));
    }
    private static boolean clear(FrontierV3SecurityOwners.Bindings addresses, GuardRecruitmentState.Appointment appointment) {
        if(appointment.stock().flatMap(GuardStockService::transfer).isPresent())return false;
        if(!FrontierV3OwnedBodyStock.idle(addresses,appointment.duty().execution().actorId()))return false;
        var item = addresses.equipment().get(appointment.equipmentOwner().subject());
        var fight = addresses.combat().get(appointment.duty().id());
        if (appointment.retirement().filter(value -> value.phase() == GuardRecruitmentState.RetirementPhase.CLEARING_SERVICE && value.exit().isPresent()).isPresent())
            return item != null && item.owner.equals(appointment.equipmentOwner()) && item.state().filter(value ->
                    (value.retired() || !value.item().custody().equals(new InventoryCustody.Actor(appointment.duty().execution().actorId())))
                    && value.transfer().isEmpty() && !value.combatPending() && value.death().pending().isEmpty() && value.actorDrop().pending().isEmpty()).isPresent();
        return appointment.returnDisposal().isEmpty() && appointment.equipmentTransfer().isEmpty() && appointment.retirement().isEmpty() && appointment.storedDeath().isEmpty() && appointment.storedRecall().isEmpty()
                && item != null && item.owner.equals(appointment.equipmentOwner()) && item.state().filter(value -> value.transfer().isEmpty()
                    && !value.combatPending() && value.death().pending().isEmpty() && value.actorDrop().pending().isEmpty()
                    && value.reservation().filter(loan -> loan.operation().equals(appointment.reservation())).isPresent()).isPresent()
                && (fight == null || fight.state().filter(value -> !value.busy()).isPresent());
    }
    static FrontierV3NativeEffect.Admission prepareBirth(ServerLevel level, FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState authority, Mob body) {
        var actor = authority.owner().subject();
        if (addresses == null) return FrontierV3NativeEffect.Admission.waiting("RESOURCE_OWNER_BINDINGS");
        if (java.util.stream.Stream.concat(authority.current().stream(), authority.continuations().stream())
                .anyMatch(grant -> !require(grant).birth().test(addresses, grant)))
            return FrontierV3NativeEffect.Admission.waiting("ACTIVITY_RESOURCE_CHECKPOINT");
        var equipment = addresses.actorEquipment(actor);
        if (equipment.stream().anyMatch(item -> item.failed())) throw new IllegalStateException("birth exact-resource owner failed");
        if (equipment.stream().anyMatch(item -> item.preparingCold() || item.state().isEmpty() || item.state().orElseThrow().nativePending()))
            return FrontierV3NativeEffect.Admission.waiting("EXACT_RESOURCE_PUBLICATION_OR_EFFECT");
        var attached = FrontierV3OwnedAttachedStock.prepareBirth(level, addresses, authority, body);
        if (!attached.ready()) return attached;
        var carried = FrontierV3OwnedBodyStock.expected(addresses, actor);
        if (carried.isEmpty()) return FrontierV3NativeEffect.Admission.waiting("CARRIED_STOCK_PUBLICATION_OR_EFFECT");
        var expected = new LinkedHashMap<>(carried.orElseThrow());
        var item = held(addresses, actor);
        var main = new ActorItemSlot.Hand(ActorContainerItemOrder.Hand.MAIN);
        if (item != null && expected.putIfAbsent(main, FrontierV3OwnedExactAddress.materializedStack(item.owner(), item.item())) != null)
            throw new IllegalStateException("birth exact and fungible owners claim the same hand");
        if (expected.isEmpty()) {
            if (FrontierV3ActorResourceSlots.supportedSlots(body).stream().anyMatch(slot -> !FrontierV3ActorResourceSlots.get(body, slot).isEmpty()))
                throw new IllegalStateException("empty owned birth image conflicts with private inventory");
            return FrontierV3NativeEffect.Admission.READY;
        }
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElse(null);
        if (declaration == null || !declaration.actorId().equals(actor)) throw new IllegalStateException("birth inventory has a foreign body declaration");
        var ledger = FrontierV3AmbientCarrierLedger.get(level, addresses.world());
        var permit = FrontierV3BodyInsertionPermit.get(level, addresses.world(), actor);
        var binding = FrontierV3ActorOwnerBinding.body(declaration);
        if (permit == null || !permit.current(ledger) || level.getEntity(declaration.entityId()) != null)
            return FrontierV3NativeEffect.Admission.waiting("BODY_INSERTION_PERMISSION");
        if (!permit.binding().equals(binding)) throw new IllegalStateException("birth inventory changed its insertion declaration");
        var adoption = ledger.pendingAdoption(actor).orElse(null);
        // FIRST is an exact current insertion permission (including proven
        // absence). Item custody is already settled by its independent owner;
        // a replaceable "last pickup" receipt grants no additional authority.
        boolean firstResources = permit.admission() == FrontierV3ActorBodyController.Admission.FIRST
                && (item == null || item.permitsPrivateHand(actor));
        if (!firstResources && (adoption == null || !adoption.admittedBinding().equals(binding)))
            throw new IllegalStateException("birth hand lacks current insertion or exact adoption");
        if (!FrontierV3OwnedBodyStock.previousIncarnationReleased(addresses, actor, body))
            return FrontierV3NativeEffect.Admission.waiting("CARRIED_STOCK_PRIOR_INCARNATION");
        var supported = FrontierV3ActorResourceSlots.supportedSlots(body);
        if (!supported.containsAll(expected.keySet())) throw new IllegalStateException("owned birth stock uses unsupported native slots");
        for (var slot : supported) {
            var actual = FrontierV3ActorResourceSlots.get(body, slot); var desired = expected.getOrDefault(slot, net.minecraft.world.item.ItemStack.EMPTY);
            if (!actual.isEmpty() && !(slot.equals(main) && item != null ? FrontierV3ActorHandEvidence.matches(actual, desired) : net.minecraft.world.item.ItemStack.matches(actual, desired)))
                throw new IllegalStateException("private birth slot conflicts with its owned image");
        }
        if (item != null && !FrontierV3ActorExactItemProjection.prepareOwned(actor, item, body))
            return FrontierV3NativeEffect.Admission.waiting("EXACT_HAND_PUBLICATION");
        carried.orElseThrow().forEach((slot, stack) -> FrontierV3ActorResourceSlots.set(body, slot, stack.copy()));
        return FrontierV3NativeEffect.Admission.READY;
    }
    static boolean departureReady(FrontierV3SecurityOwners.Bindings addresses, ResidentAuthorityState authority, FrontierV3ActorBodyDeparture departure) {
        var actor = authority.owner().subject();
        if (addresses == null) return false;
        if (!FrontierV3OwnedAttachedStock.departureReady(addresses, departure)) return false;
        // Suspended work retains its resource obligations while another activity
        // owns the body. Dispatch by those exact grants, never assignment discovery.
        if (java.util.stream.Stream.concat(authority.current().stream(), authority.continuations().stream())
                .anyMatch(grant -> !require(grant).departure().test(addresses, grant))) return false;
        if (addresses.actorEquipment(actor).stream().anyMatch(item -> item.preparingCold() || item.failed() || item.state().isEmpty() || item.state().orElseThrow().nativePending())) return false;
        var carried=FrontierV3OwnedBodyStock.expected(addresses,actor);if(carried.isEmpty())return false;
        var expected=new LinkedHashMap<>(carried.orElseThrow());
        var item = held(addresses, actor);
        if(item!=null && expected.putIfAbsent(new ActorItemSlot.Hand(ActorContainerItemOrder.Hand.MAIN),FrontierV3OwnedExactAddress.materializedStack(item.owner(),item.item()))!=null)return false;
        return FrontierV3OwnedBodyStock.matchesDeparture(expected,departure);
    }
    private static ExactEquipmentState held(FrontierV3SecurityOwners.Bindings addresses, SubjectId actor) {
        if (addresses == null) return null;
        var held = addresses.actorEquipment(actor).stream().map(item -> {
                    if (item.failed() || item.state().isEmpty()) throw new IllegalStateException("body resource owner unavailable");
                    return item.state().orElseThrow();
                }).filter(item -> !item.retired() && item.item().custody().equals(new InventoryCustody.Actor(actor))).toList();
        if (held.size() > 1) throw new IllegalStateException("body has competing mainhand resource owners");
        return held.isEmpty() ? null : held.getFirst();
    }
}
