package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.rest.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;

/** One home's retained household activities. Quantities, bodies and activity grants have other owners. */
public record SettlementActivityState(CanonicalOwnerId owner, long revision, Map<SubjectId, Person> people,
        Optional<StockUse> stock) {
    public enum Stage { ADMITTING, ACTIVE, CLEARING, RELEASING }
    public record Meal(ResidentAuthorityChange.Acquire admission, ResidentMeal activity, Optional<ActorContainerItemOrder> storageSupply, Stage stage,
            long phaseAt, SurfaceAnchor dining, SurfaceAnchor returnTo, Optional<ResidentAuthorityChange.Release> release,
            Optional<SeatUse> seat, long routeRevision) {
        /** A fresh meal has no selected physical seat or earlier navigation generation. */
        public Meal(ResidentAuthorityChange.Acquire admission, ResidentMeal activity, Optional<ActorContainerItemOrder> supply, Stage stage,
                long phaseAt, SurfaceAnchor dining, SurfaceAnchor returnTo, Optional<ResidentAuthorityChange.Release> release) {
            this(admission, activity, supply, stage, phaseAt, dining, returnTo, release, Optional.empty(), 1);
        }
        public Meal {
            Objects.requireNonNull(admission); Objects.requireNonNull(activity); Objects.requireNonNull(storageSupply);
            switch (activity.source()) {
                case ResidentFoodSource.Storage ignored -> {
                    var supply = storageSupply.orElseThrow(() -> new IllegalArgumentException("storage meal omitted its declared transfer"));
                    new ActorSupplyVisit(activity.executionId(), activity.settlementId(), supply, Optional.empty());
                    if (!(supply.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion) || !portion.lotQuantities().equals(activity.portion().lotQuantities())
                            || !portion.destinationAccountId().equals(activity.actorAccountId()) || !supply.actorSlot().equals(activity.inventorySlot()))
                        throw new IllegalArgumentException("meal lost its declared food transfer");
                }
                case ResidentFoodSource.Personal ignored -> {
                    if (storageSupply.isPresent()) throw new IllegalArgumentException("personal meal cannot declare a storage transfer");
                }
            }
            Objects.requireNonNull(stage); Objects.requireNonNull(dining); Objects.requireNonNull(returnTo); Objects.requireNonNull(release); Objects.requireNonNull(seat);
            if (routeRevision < 1 || stage == Stage.RELEASING && seat.filter(use -> use.phase() == SeatUse.Phase.SEATED || use.pendingBody().isPresent()).isPresent()
                    || (activity.destination() instanceof MealDestination.Seat) != seat.isPresent()
                    || seat.filter(use -> !use.execution().equals(activity.executionId()) || !use.place().home().equals(activity.settlementId())
                        || !(activity.destination() instanceof MealDestination.Seat selected) || !selected.id().equals(use.place().id())
                        || !dining.equals(use.place().approach())).isPresent())
                throw new IllegalArgumentException("meal lost its exact seat or navigation generation");
            if (!admission.successor().equals(activity.executionId()) || admission.activity().kind() != ActorActivityKind.MEAL
                    || phaseAt < 0 || release.isPresent() != (stage == Stage.RELEASING)
                    || release.filter(value -> !value.execution().equals(activity.executionId())).isPresent())
                throw new IllegalArgumentException("meal lost its retained admission/continuation");
        }
        public Meal(ResidentAuthorityChange.Acquire admission, ResidentMeal activity, ActorContainerItemOrder supply, Stage stage,
                long phaseAt, SurfaceAnchor dining, SurfaceAnchor returnTo, Optional<ResidentAuthorityChange.Release> release) {
            this(admission, activity, Optional.of(supply), stage, phaseAt, dining, returnTo, release);
        }
        public ActorContainerItemOrder supply() { return storageSupply.orElseThrow(() -> new IllegalStateException("personal meal has no storage visit")); }
        public Optional<SurfaceAnchor> chosenDining() {
            return activity.destination() instanceof MealDestination.DiningArea || activity.destination() instanceof MealDestination.Seat
                    ? Optional.of(dining) : Optional.empty();
        }
        public Meal chooseDining(MealDestination.DiningArea area, SurfaceAnchor station, long tick) {
            return new Meal(admission, activity.chooseDining(area, station), storageSupply, stage, tick, station, returnTo, release, Optional.empty(), Math.incrementExact(routeRevision));
        }
        public Meal chooseDining(SeatPlace place, long tick) {
            var next = activity.chooseDining(new MealDestination.Seat(place.id()), place.approach());
            return new Meal(admission, next, storageSupply, stage, tick, place.approach(), returnTo, release,
                    Optional.of(new SeatUse(next.executionId(), place, SeatUse.Phase.RESERVED, Math.incrementExact(routeRevision), tick,
                            Math.incrementExact(routeRevision), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty())), Math.incrementExact(routeRevision));
        }
        public Meal seated(SeatUse next, long tick) {
            if (seat.isEmpty() || !seat.orElseThrow().place().equals(next.place())) throw new IllegalArgumentException("meal cannot replace its retained seat with a receipt");
            boolean entered = seat.orElseThrow().phase() != SeatUse.Phase.SEATED && next.phase() == SeatUse.Phase.SEATED;
            var updated = entered && stage == Stage.ACTIVE ? activity.advance(ResidentMeal.Phase.CONSUME) : activity;
            return new Meal(admission, updated, storageSupply, stage, entered ? tick : phaseAt, dining, returnTo, release, Optional.of(next), routeRevision);
        }
        public boolean seatSettled() { return seat.filter(use -> use.phase() == SeatUse.Phase.SEATED || use.pendingBody().isPresent()).isEmpty(); }
        public Meal reconsiderDining(SurfaceAnchor clearance, long tick) {
            if (!seatSettled()) throw new IllegalArgumentException("an unsettled seat cannot change the dining destination");
            return new Meal(admission, activity.reconsiderDining(clearance), storageSupply, stage, tick, clearance, returnTo, release, Optional.empty(), Math.incrementExact(routeRevision));
        }
        public Meal atRest(SurfaceAnchor point, long tick) {
            boolean personal = activity.portable() && activity.destination() instanceof MealDestination.Here;
            boolean carried = stage == Stage.ACTIVE && activity.carriesWhileMoving() && storageSupply.isPresent();
            if ((!personal && !carried) || activity.pendingPhysicalStep().isPresent() || !seatSettled())
                throw new IllegalArgumentException("in-place eating needs a settled personal or carried meal");
            var source = new ResidentFoodSource.Personal(activity.residentId(), activity.actorAccountId(), activity.inventorySlot());
            var next = new ResidentMeal(activity.residentId(), activity.settlementId(), source, point, new MealDestination.Here(point),
                    activity.actorAccountId(), activity.portion(), activity.claimId(), activity.retainedWorkOwner(), ResidentMeal.Phase.CONSUME,
                    activity.startedAtTick(), Optional.empty(), Optional.empty(), Optional.empty(), activity.executionId());
            return new Meal(admission, next, Optional.empty(), stage, tick, point, point, release, Optional.empty(), Math.incrementExact(routeRevision));
        }
        public MovementOrder pickupMovement() {
            if (stage != Stage.ACTIVE || activity.phase() != ResidentMeal.Phase.MOVE)
                throw new IllegalStateException("pickup movement requires an active moving meal");
            return new MovementOrder(activity.claimId(), activity.residentId(), FrontierWireTags.tag(activity.phase()), routeRevision,
                    List.of(supply().station()), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        }
        public Meal reapproachPickup(SurfaceAnchor station, long tick) {
            pickupMovement();
            return new Meal(admission, activity, Optional.of(supply().withStation(station)), stage, tick, dining, returnTo,
                    release, seat, Math.incrementExact(routeRevision));
        }
        public Meal active(ResidentMeal next, long tick) { return new Meal(admission, next, storageSupply, Stage.ACTIVE, tick, dining, returnTo, Optional.empty(), seat, routeRevision); }
        public Meal clearing(long tick) { return new Meal(admission, activity, storageSupply, Stage.CLEARING, tick, dining, returnTo, Optional.empty(), seat, routeRevision); }
        public Meal returning(SurfaceAnchor destination, long tick) {
            if (stage != Stage.CLEARING) throw new IllegalStateException("only a clearing meal can change its exit");
            return new Meal(admission, activity, storageSupply, stage, tick, dining, destination, Optional.empty(), seat, Math.incrementExact(routeRevision));
        }
        public Meal releasing(ResidentAuthorityChange.Release request, long tick) {
            if (!seatSettled()) throw new IllegalArgumentException("occupied or pending dining cannot release its activity");
            return new Meal(admission, activity, storageSupply, Stage.RELEASING, tick, dining, returnTo, Optional.of(request), seat, routeRevision);
        }
        /** The seat this meal is eaten on right now. Clearing keeps the seat and the phase, but its contact is standing at the return point. */
        public Optional<SeatUse> seatedContact() {
            return stage == Stage.ACTIVE && activity.phase() == ResidentMeal.Phase.CONSUME ? seat : Optional.empty();
        }
        public SurfaceAnchor station() {
            if (stage == Stage.CLEARING) return returnTo;
            return switch (activity.phase()) {
                case MOVE, TAKE -> supply().station();
                case CLEAR_ACCESS -> activity.clearingSurface();
                case MOVE_TO_DINING -> dining;
                case CONSUME -> seatedContact().map(use -> use.place().contact()).orElse(dining);
            };
        }
    }
    /** Fatigue is kept only where the rules let people sleep. One person does one household activity at a time. */
    public record Person(ResidentNutrition nutrition, ResidentStarvation starvation, Optional<Meal> meal, long mealsConsumed, Optional<HouseholdProductionJob> production,
            Optional<ResidentFatigue> fatigue, Optional<ResidentRecreation> recreation, Optional<HouseholdRest> rest) {
        public Person(ResidentNutrition nutrition, ResidentStarvation starvation, Optional<Meal> meal, long mealsConsumed, Optional<HouseholdProductionJob> production) {
            this(nutrition, starvation, meal, mealsConsumed, production, Optional.empty(), Optional.empty(), Optional.empty());
        }
        public Person {
            Objects.requireNonNull(production); if (production.isPresent() && meal.isPresent()) throw new IllegalArgumentException("resident cannot eat and run production concurrently");
            Objects.requireNonNull(nutrition); Objects.requireNonNull(starvation); Objects.requireNonNull(meal);
            if (mealsConsumed < 0) throw new IllegalArgumentException("negative meal count");
            Objects.requireNonNull(fatigue); Objects.requireNonNull(recreation); Objects.requireNonNull(rest);
            if (rest.isPresent() && (meal.isPresent() || production.isPresent()) || fatigue.isPresent() != recreation.isPresent() || rest.isPresent() && fatigue.isEmpty()
                    || fatigue.filter(value -> value.mode() != rest.map(HouseholdRest::mode).orElse(ResidentFatigue.Mode.AWAKE)).isPresent()
                    || recreation.filter(value -> value.mode() != rest.map(HouseholdRest::recreation).orElse(ResidentRecreation.Mode.BUSY)).isPresent())
                throw new IllegalArgumentException("a resting person does nothing else and recovers exactly as they rest");
        }
        public Person withProduction(Optional<HouseholdProductionJob> next) { return new Person(nutrition, starvation, meal, mealsConsumed, next, fatigue, recreation, rest); }
        public Person withMeal(Optional<Meal> next) { return new Person(nutrition, starvation, next, mealsConsumed, production, fatigue, recreation, rest); }
        /** Eating changes food, never how rested somebody is. */
        public Person fed(ResidentNutrition food, ResidentStarvation hunger, Optional<Meal> next, long meals) {
            return new Person(food, hunger, next, meals, production, fatigue, recreation, rest);
        }
        public Person withRest(Optional<HouseholdRest> next, long tick, RestRules rules) {
            return new Person(nutrition, starvation, meal, mealsConsumed, production,
                    fatigue.map(value -> value.changed(next.map(HouseholdRest::mode).orElse(ResidentFatigue.Mode.AWAKE), tick, rules)),
                    recreation.map(value -> value.changed(next.map(HouseholdRest::recreation).orElse(ResidentRecreation.Mode.BUSY), tick, rules.leisure())), next);
        }
    }
    /** Short loan for ONE interaction, never held through travel, seat contact or the eating interval. */
    public record StockUse(SubjectId resident, ResourceStockChange request) {
        public StockUse {
            Objects.requireNonNull(resident); Objects.requireNonNull(request);
            if (!(request instanceof ResourceStockChange.Borrow || request instanceof ResourceStockChange.Prepared || request instanceof ResourceStockColdChange || request instanceof ResourceStockChange.Release))
                throw new IllegalArgumentException("household stock use has no declared request");
        }
        public ResourceStockChange.Borrow access() {
            return switch (request) {
                case ResourceStockChange.Borrow value -> value;
                case ResourceStockChange.Prepared value -> value.access();
                case ResourceStockColdChange value -> value.access();
                case ResourceStockChange.Release value -> value.access();
                default -> throw new IllegalStateException("unreachable household stock request");
            };
        }
    }
    public SettlementActivityState requireDiningSeats(Set<SeatPlace> authoredDining) {
        if (people.values().stream().flatMap(person -> person.meal().stream()).flatMap(meal -> meal.seat().stream())
                .anyMatch(use -> !authoredDining.contains(use.place()))) throw new IllegalArgumentException("household contains a foreign or non-DINING seat");
        return this;
    }
    public SettlementActivityState {
        Objects.requireNonNull(owner); people = Map.copyOf(people); Objects.requireNonNull(stock);
        if (owner.kind() != CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY || revision < 0 || people.isEmpty() || people.size() > SimulationCapacity.MAX_RESIDENTS)
            throw new IllegalArgumentException("invalid home activity owner");
        var seats = new HashSet<SeatPlace.Id>();
        for (var entry : people.entrySet()) entry.getValue().meal().ifPresent(meal -> {
            if (!meal.activity().residentId().equals(entry.getKey()) || !meal.activity().settlementId().equals(owner.subject())
                    || !meal.admission().operation().producer().equals(owner)) throw new IllegalArgumentException("foreign household meal");
            if (meal.seat().filter(use -> !seats.add(use.place().id())).isPresent()) throw new IllegalArgumentException("dining seat has two household reservations");
        });
        for (var entry : people.entrySet()) entry.getValue().rest().ifPresent(sleep -> {
            if (!sleep.admission().target().subject().equals(entry.getKey()) || !sleep.admission().operation().producer().equals(owner))
                throw new IllegalArgumentException("foreign household rest");
            if (sleep.seat().filter(use -> !use.place().home().equals(owner.subject()) || !seats.add(use.place().id())).isPresent())
                throw new IllegalArgumentException("resting place is foreign or taken twice");
        });
        for (var entry : people.entrySet()) entry.getValue().production().ifPresent(job -> {
            if (!job.admission().target().subject().equals(entry.getKey()) || !job.admission().operation().producer().equals(owner))
                throw new IllegalArgumentException("foreign household production grant");
        });
        var members = people;
        stock.ifPresent(use -> {
            if (!members.containsKey(use.resident()) || !use.access().client().equals(owner)
                    || !use.access().activity().execution().actorId().equals(use.resident()))
                throw new IllegalArgumentException("foreign household stock interaction");
        });
    }
    public static SettlementActivityState fresh(CanonicalOwnerId owner, Collection<SubjectId> residents, FrontierRuleset.ResidentLife rules) {
        var people = new LinkedHashMap<SubjectId, Person>();
        for (var actor : residents) if (people.putIfAbsent(actor, new Person(ResidentNutrition.nourishedAtTick(0, rules), ResidentStarvation.NONE, Optional.empty(), 0, Optional.empty(),
                rules.rest().map(rest -> ResidentFatigue.rested(0, rest)), rules.rest().map(rest -> ResidentRecreation.full(0, rest.leisure())), Optional.empty())) != null)
            throw new IllegalArgumentException("duplicate household member");
        return new SettlementActivityState(owner, 0, people, Optional.empty());
    }
    public record Changed(long expectedRevision, SubjectId resident, Person person, Optional<StockUse> stock) {
        public Changed { Objects.requireNonNull(resident); Objects.requireNonNull(person); Objects.requireNonNull(stock); }
        public SettlementActivityState apply(SettlementActivityState state) {
            if (state.revision() != expectedRevision || !state.people().containsKey(resident))
                throw new IllegalArgumentException("household change lost its local predecessor");
            var next = new LinkedHashMap<>(state.people()); next.put(resident, person);
            return new SettlementActivityState(state.owner(), Math.incrementExact(state.revision()), next, stock);
        }
    }
}
