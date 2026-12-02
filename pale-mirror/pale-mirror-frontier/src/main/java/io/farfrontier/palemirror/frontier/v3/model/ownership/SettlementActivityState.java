package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.*;

/** One home's retained household activities. Quantities, bodies and activity grants have other owners. */
public record SettlementActivityState(CanonicalOwnerId owner, long revision, Map<SubjectId, Person> people,
        Optional<StockUse> stock) {
    public enum Stage { ADMITTING, ACTIVE, CLEARING, RELEASING }
    public record Meal(ResidentAuthorityChange.Acquire admission, ResidentMeal activity, Optional<ActorContainerItemOrder> storageSupply, Stage stage,
            long phaseAt, SurfaceAnchor dining, SurfaceAnchor returnTo, Optional<ResidentAuthorityChange.Release> release) {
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
            Objects.requireNonNull(stage); Objects.requireNonNull(dining); Objects.requireNonNull(returnTo); Objects.requireNonNull(release);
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
            return new Meal(admission, activity.chooseDining(area, station), storageSupply, stage, tick, station, returnTo, release);
        }
        public Meal reconsiderDining(SurfaceAnchor clearance, long tick) {
            return new Meal(admission, activity.reconsiderDining(clearance), storageSupply, stage, tick, clearance, returnTo, release);
        }
        public Meal atRest(SurfaceAnchor point, long tick) {
            boolean personal = activity.portable() && activity.destination() instanceof MealDestination.Here;
            boolean carried = stage == Stage.ACTIVE && activity.carriesWhileMoving() && storageSupply.isPresent();
            if ((!personal && !carried) || activity.pendingPhysicalStep().isPresent())
                throw new IllegalArgumentException("in-place eating needs a settled personal or carried meal");
            var source = new ResidentFoodSource.Personal(activity.residentId(), activity.actorAccountId(), activity.inventorySlot());
            var next = new ResidentMeal(activity.residentId(), activity.settlementId(), source, point, new MealDestination.Here(point),
                    activity.actorAccountId(), activity.portion(), activity.claimId(), activity.retainedWorkOwner(), ResidentMeal.Phase.CONSUME,
                    activity.startedAtTick(), Optional.empty(), Optional.empty(), Optional.empty(), activity.executionId());
            return new Meal(admission, next, Optional.empty(), stage, tick, point, point, release);
        }
        public Meal active(ResidentMeal next, long tick) { return new Meal(admission, next, storageSupply, Stage.ACTIVE, tick, dining, returnTo, Optional.empty()); }
        public Meal clearing(long tick) { return new Meal(admission, activity, storageSupply, Stage.CLEARING, tick, dining, returnTo, Optional.empty()); }
        public Meal returning(SurfaceAnchor destination, long tick) {
            if (stage != Stage.CLEARING) throw new IllegalStateException("only a clearing meal can change its exit");
            return new Meal(admission, activity, storageSupply, stage, tick, dining, destination, Optional.empty());
        }
        public Meal releasing(ResidentAuthorityChange.Release request, long tick) { return new Meal(admission, activity, storageSupply, Stage.RELEASING, tick, dining, returnTo, Optional.of(request)); }
        public SurfaceAnchor station() {
            if (stage == Stage.CLEARING) return returnTo;
            return switch (activity.phase()) {
                case MOVE, TAKE -> supply().station();
                case CLEAR_ACCESS -> activity.clearingSurface();
                case MOVE_TO_DINING, CONSUME -> dining;
            };
        }
    }
    public record Person(ResidentNutrition nutrition, Optional<Meal> meal, long mealsConsumed, Optional<HouseholdProductionJob> production) {
        public Person(ResidentNutrition nutrition, Optional<Meal> meal, long mealsConsumed) { this(nutrition, meal, mealsConsumed, Optional.empty()); }
        public Person {
            Objects.requireNonNull(production); if (production.isPresent() && meal.isPresent()) throw new IllegalArgumentException("resident cannot eat and run production concurrently");
            Objects.requireNonNull(nutrition); Objects.requireNonNull(meal);
            if (mealsConsumed < 0) throw new IllegalArgumentException("negative meal count");
        }
        public Person withProduction(Optional<HouseholdProductionJob> next) { return new Person(nutrition, meal, mealsConsumed, next); }
        public Person withMeal(Optional<Meal> next) { return new Person(nutrition, next, mealsConsumed, production); }
    }
    /** Short loan for ONE interaction, never held during walking, sitting or working. */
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
    public SettlementActivityState {
        Objects.requireNonNull(owner); people = Map.copyOf(people); Objects.requireNonNull(stock);
        if (owner.kind() != CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY || revision < 0 || people.isEmpty() || people.size() > SimulationCapacity.MAX_RESIDENTS)
            throw new IllegalArgumentException("invalid home activity owner");
        for (var entry : people.entrySet()) entry.getValue().meal().ifPresent(meal -> {
            if (!meal.activity().residentId().equals(entry.getKey()) || !meal.activity().settlementId().equals(owner.subject())
                    || !meal.admission().operation().producer().equals(owner)) throw new IllegalArgumentException("foreign household meal");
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
        for (var actor : residents) if (people.putIfAbsent(actor, new Person(ResidentNutrition.nourishedAtTick(0, rules), Optional.empty(), 0)) != null)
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
