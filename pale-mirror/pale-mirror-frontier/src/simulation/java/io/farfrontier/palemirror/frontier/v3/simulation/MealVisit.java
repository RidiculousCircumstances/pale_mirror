package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.ResidentAuthorityRules;
import java.util.*;

/** COLD access to published food. A storage promise gives neither custody nor nutrition. */
final class MealVisit {
    private final SettlementAdmission admission;
    private final WorkshopHousehold household;
    private final Map<SubjectId, ResidentAuthorityState> people;
    private final Map<SubjectId, ActorBodyOwnerState> bodies;
    private final ResidentAuthorityRules policy;
    /** Current public or building access of one resident and the contacts of a food source. */
    interface Access {
        /** Building passages a new visit may use now. An accepted visit keeps the ones it left with. */
        List<KnownPedestrianRouteKnowledge.SettlementPassage> passages();
        KnownPedestrianRouteKnowledge knowledge(SubjectId resident, List<KnownPedestrianRouteKnowledge.SettlementPassage> passages);
        List<SurfaceAnchor> contacts(ShipmentEndpoint source, UnitNavigationProfile profile);
        boolean finishedOutput();
        default boolean barred(TimedKnownRoute route) { return false; }
        /** False while the accepted plan already refused this resident's withdrawal and nothing changed since. */
        default boolean reconsiders(SubjectId resident) { return true; }
        /** The workshop bench has one unchanging map and one declared food contact. */
        static Access fixed(KnownPedestrianRouteKnowledge map) {
            return new Access() {
                @Override public List<KnownPedestrianRouteKnowledge.SettlementPassage> passages() { return List.of(); }
                @Override public KnownPedestrianRouteKnowledge knowledge(SubjectId resident,
                        List<KnownPedestrianRouteKnowledge.SettlementPassage> passages) { return map; }
                @Override public List<SurfaceAnchor> contacts(ShipmentEndpoint source,
                        UnitNavigationProfile profile) { return List.of(source.station()); }
                @Override public boolean finishedOutput() { return false; }
            };
        }
    }
    static final String WITHDRAWAL_REFUSED = "WITHDRAWAL_REFUSED";
    /** The household has one short stock access. Another member is using it; this visitor keeps its place. */
    static final String STOCK_IN_USE = "STOCK_IN_USE";
    private Access geometry;
    private Access departed;
    private List<KnownPedestrianRouteKnowledge.SettlementPassage> granted = List.of();

    void observe(Access current) { geometry = Objects.requireNonNull(current); }
    private ResourceStockState stock;
    private final SubjectId actor;
    private final SettlementMealReview.Offer offer;
    private long tick;
    private boolean opened;
    private boolean withdrawn;

    MealVisit(WorkshopMap map, WorkshopHousehold household, QuarryShift.StationDispatch dispatch,
            Map<SubjectId, ResidentAuthorityState> people, Map<SubjectId, ActorBodyOwnerState> bodies,
            ResidentAuthorityRules policy, Access geometry, long now) {
        this(household, dispatch.stock(), people, bodies, policy, geometry, now, null);
    }

    private MealVisit(WorkshopHousehold household, ResourceStockState stock,
            Map<SubjectId, ResidentAuthorityState> people, Map<SubjectId, ActorBodyOwnerState> bodies,
            ResidentAuthorityRules policy, Access geometry, long now, SettlementAdmission admission) {
        this.admission = admission;
        this.household = household;
        this.people = people;
        this.bodies = bodies;
        this.policy = policy;
        this.geometry = geometry;
        this.stock = stock;
        tick = now;
        offer = admission == null ? household.readyVisit(now, this::proposal)
                : household.availableVisit(now, this::proposal).orElse(null);
        actor = offer == null ? null : offer.admission().target().subject();
    }

    static Optional<MealVisit> ready(WorkshopHousehold household, SettlementAdmission owners,
            Map<SubjectId, ResidentAuthorityState> people, Map<SubjectId, ActorBodyOwnerState> bodies,
            ResidentAuthorityRules policy, Access geometry, long now) {
        var visit = new MealVisit(household, owners.stock(), people, bodies, policy, geometry, now, owners);
        return visit.offer == null ? Optional.empty() : Optional.of(visit);
    }

    /** Food one resident could go for now, asked before that resident leaves other work. */
    static boolean reachable(WorkshopHousehold household, SettlementAdmission owners, Map<SubjectId, ResidentAuthorityState> people,
            Map<SubjectId, ActorBodyOwnerState> bodies, ResidentAuthorityRules policy, Access geometry, long now, SubjectId id) {
        return new MealVisit(household, people, bodies, policy, geometry, now, owners, id).offer != null;
    }

    /** The visit of a resident who keeps a longer job and continues it afterwards. */
    static MealVisit interrupting(WorkshopHousehold household, SettlementAdmission owners, Map<SubjectId, ResidentAuthorityState> people,
            Map<SubjectId, ActorBodyOwnerState> bodies, ResidentAuthorityRules policy, Access geometry, long now, SubjectId id) {
        var visit = new MealVisit(household, people, bodies, policy, geometry, now, owners, id);
        if (visit.offer == null) throw new IllegalStateException("meal offer changed inside one review");
        return visit;
    }

    private MealVisit(WorkshopHousehold household, Map<SubjectId, ResidentAuthorityState> people, Map<SubjectId, ActorBodyOwnerState> bodies,
            ResidentAuthorityRules policy, Access geometry, long now, SettlementAdmission admission, SubjectId candidate) {
        this.admission = admission;
        this.household = household;
        this.people = people;
        this.bodies = bodies;
        this.policy = policy;
        this.geometry = geometry;
        stock = admission.stock();
        tick = now;
        actor = candidate;
        offer = available(candidate).orElse(null);
    }

    SubjectId residentId() { return actor; }

    private Optional<SettlementMealReview.Offer> proposal(SubjectId id) {
        // A closing work appointment outlives the resident's grant by one publication.
        return people.get(id).current().isPresent() || household.view().people().get(id).production().isPresent()
                ? Optional.empty() : available(id);
    }

    private Optional<SettlementMealReview.Offer> available(SubjectId id) {
        var state = household.view();
        if (!geometry.reconsiders(id) || state.people().get(id).sleep().isPresent()) return Optional.empty();
        var authority = people.get(id);
        var body = bodies.get(id);
        if (!authority.alive() || authority.pending().isPresent()
                || !authority.continuations().isEmpty() || body.travel().isPresent()) return Optional.empty();
        var life = household.rules.residentLife();
        var nutrition = state.people().get(id).nutrition().accrueThrough(tick, life,
                authority.profile().orElseThrow().characteristics().effectiveMetabolismPermille(tick));
        if (!nutrition.wantsFood(life)) return Optional.empty();
        var location = body.body().location();
        var personal = SettlementMealReview.personal(state.owner(), authority, stock, location.supportingSurface(), nutrition, life, tick);
        if (personal.isPresent()) return personal;
        var slot = ActorConsumables.freePocket(stock.resources(), id);
        if (slot.isEmpty()) return Optional.empty();
        var food = life.foods().require(FoodCatalog.BREAD);
        var unavailable = SettlementMealReview.pendingStoragePortions(state, stock.resources());
        var providers = OwnedStockAvailability.withdrawable(household.world, household.home, stock.resources(), household.stores,
                food.itemKind(), geometry.finishedOutput(), unavailable);
        var knowledge = geometry.knowledge(id, geometry.passages()).forProfile(location.navigationProfile());
        ResourceStorageSelection.Source from = null;
        ShipmentEndpoint endpoint = null;
        for (var candidate : providers.stream().sorted(Comparator.comparing(source -> SupplySourceAccess.Rank.of(store(source.endpoint()),
                source.endpoint(), source.accountId(), location.supportingSurface()))).toList()) {
            var contact = contact(knowledge, candidate.endpoint(), location);
            if (contact.isEmpty()) continue;
            from = candidate;
            endpoint = candidate.endpoint() instanceof ShipmentEndpoint.ProductionPort ? candidate.endpoint()
                    : candidate.endpoint().withStation(contact.orElseThrow());
            break;
        }
        if (from == null) return Optional.empty();
        int count = food.portionFor(nutrition.nutritionWanted(life), Math.min(64, from.quantity()));
        var portion = FungibleResourceCustodySupport.selectAtAccount(stock.resources(), from.accountId(), household.home,
                food.itemKind(), count, unavailable.getOrDefault(from.accountId(), Map.of()));
        if (portion.isEmpty()) return Optional.empty();
        long epoch = authority.acceptedSequences().getOrDefault(state.owner(), 0L) + 1;
        var claim = new SubjectId("claim:household-meal-" + id.value().replace(':', '-') + "-" + epoch);
        var account = new SubjectId("custody:household-food-" + id.value().replace(':', '-'));
        var prior = authority.current().map(ResidentAuthorityState.Grant::execution);
        var request = new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(state.owner(),
                OwnerOperationId.Kind.ACTIVITY_ACQUIRE, epoch), authority.generation(), prior,
                new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, claim,
                        ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()),
                prior.isEmpty() ? ResidentAuthorityChange.Admission.VACANT : ResidentAuthorityChange.Admission.SUSPEND, Optional.empty());
        var lots = portion.orElseThrow().lotQuantities();
        var order = new ActorContainerItemOrder(claim, id, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(from.accountId(), endpoint.custody(), account,
                        new ResourceCustody.Actor(id), Optional.empty(), food.itemKind(), lots), endpoint.pickupPort(), endpoint.station(),
                slot.get(), FrontierWireTags.tag(ResidentMeal.Phase.TAKE), 1);
        var start = location.supportingSurface();
        var source = new ResidentFoodSource.Storage(household.home, endpoint.containerId(), from.accountId(), order.actorSlot());
        var visit = new ResidentMeal(id, household.home, source, start, new MealDestination.Pending(), account,
                new FoodPortion(food.itemKind(), food.nutritionPerItem(), lots), claim,
                prior.map(io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId::activityOwnerId), ResidentMeal.Phase.MOVE,
                tick, Optional.empty(), Optional.empty(), Optional.empty(), request.successor());
        return Optional.of(new SettlementMealReview.Offer(request, visit, order, start, start));
    }

    private ContainerRecord store(ShipmentEndpoint endpoint) {
        return household.stores.stream().filter(value -> value.id().equals(endpoint.containerId())).findFirst().orElseThrow();
    }
    private Optional<SurfaceAnchor> contact(KnownPedestrianRouteKnowledge knowledge, ShipmentEndpoint source, ActorLocation location) {
        try {
            return OnwardApproach.search(household.home, knowledge, location.supportingSurface(),
                    geometry.contacts(source, location.navigationProfile()), location.navigationProfile(),
                    PedestrianRouteExtent.COMPLETE).map(OnwardApproach.Reached::contact);
        } catch (KnownPedestrianNavigation.RouteUnavailable closed) {
            if (closed.awaitable()) throw new IllegalStateException("complete map left a food route unresolved", closed);
            return Optional.empty();
        }
    }

    ResourceStockState stock() { return stock; }
    private boolean usesStock() { return household.view().stock().filter(use -> use.resident().equals(actor)).isPresent(); }
    private ResidentAuthorityState person() { return people.get(actor); }
    private ActorBodyOwnerState body() { return bodies.get(actor); }
    private SettlementActivityState.Person resident() { return household.view().people().get(actor); }
    private ActorBodyTravel.Vacancy vacancy() {
        return new ActorBodyTravel.Vacancy(body().body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
    }

    private void move(ActorBodyOwnerEvent.Change change) {
        var before = body();
        var message = new ActorBodyOwnerEvent(before.body().owner(), new UUID(5, before.sequence() + 1), before.sequence(), change);
        bodies.put(actor, before.apply(message, household.world.bounds()));
    }

    private long leave(SettlementActivityState.Meal meal) {
        var from = body().body().location();
        granted = geometry.passages();
        var speed = ResidentWalkingPace.read(household.rules, person().profile().orElseThrow(), LocomotionMode.WALK);
        var grant = person().current().filter(active -> person().permitsActuation(active.execution())
                && active.execution().equals(meal.activity().executionId())).orElseThrow();
        var walk = BodyWalk.toward(geometry.knowledge(actor, granted).forProfile(from.navigationProfile()).localPlaceRequest(household.home,
                from.supportingSurface(), List.of(meal.supply().station()), PedestrianRouteExtent.COMPLETE), from, meal.pickupMovement(), tick, Math.max(1L, (long) Math.ceil(1.0 / speed.blocksPerTick())),
                grant.execution().generation(), vacancy());
        walk.settling().ifPresent(this::move);
        var route = walk.journey();
        departed = geometry;
        move(new ActorBodyOwnerEvent.TravelStarted(new ActorBodyTravel(grant, route, vacancy())));
        return route.arrivalTick();
    }

    private void handoff(ResidentAuthorityChange change) {
        var authority = person();
        if (!policy.admits(authority, change)) throw new IllegalStateException("meal handoff declined");
        var leaving = authority.current().map(ResidentAuthorityState.Grant::controller);
        authority = new ResidentAuthorityEvent.Opened(change).apply(authority);
        if (leaving.isPresent()) {
            if (usesStock() || body().travel().isPresent())
                throw new IllegalStateException("meal access still active");
            vacancy().require(body().body());
            for (var receipt : List.of(
                    new ResidentAuthorityChange.Checkpoint(change, ResidentAuthorityChange.Party.ACTIVITY, leaving.orElseThrow()),
                    new ResidentAuthorityChange.Checkpoint(change, ResidentAuthorityChange.Party.PHYSICAL, body().body().owner()))) {
                if (!policy.admits(authority, receipt)) throw new IllegalStateException("meal checkpoint declined");
                authority = new ResidentAuthorityEvent.Checkpointed(receipt).apply(authority);
            }
        }
        if (!policy.completes(authority)) throw new IllegalStateException("authority release lacks a witness");
        people.put(actor, new ResidentAuthorityEvent.Completed(change).apply(authority));
    }

    private Optional<ResourceStockColdChange> transaction(ResourceStockColdChange.Actor witness, SettlementActivityState.Meal meal) {
        var permission = household.view().stock().filter(use -> use.resident().equals(actor)).map(SettlementActivityState.StockUse::request)
                .filter(ResourceStockChange.Borrow.class::isInstance).filter(stock::accepted).map(ResourceStockChange.Borrow.class::cast);
        if (permission.isEmpty()) return Optional.empty();
        var take = meal.activity().phase() == ResidentMeal.Phase.TAKE;
        var key = take ? OwnerOperationId.Kind.RESOURCE_TRANSFER : OwnerOperationId.Kind.RESOURCE_CONSUME;
        var owner = household.view().owner();
        var op = new OwnerOperationId(owner, key, stock.operationSequences().getOrDefault(new ResourceStockState.Requester(owner, key), 0L) + 1);
        if (take) {
            var port = stock.sources().containers().get(meal.supply().containerEndpoint().containerId());
            if (port == null || !port.permitsCold()) throw new UnsupportedOperationException("no detached withdrawal");
            return Optional.of(new ResourceStockColdChange.Transfer(stock.owner(), op, permission.get(), witness, meal.supply(), port));
        }
        if (meal.activity().phase() != ResidentMeal.Phase.CONSUME || tick - meal.phaseAt() < household.rules.residentLife().routines().eatingTicks())
            return Optional.empty();
        var held = stock.resources().accounts().get(meal.activity().actorAccountId());
        return Optional.of(new ResourceStockColdChange.Consume(stock.owner(), op, permission.get(), witness, held,
                meal.activity().portion().lotQuantities()));
    }

    record Reading(long tick, long wake, String event, String stage, String resident, long revision, long stockRevision,
            int breadInStore, int carriedBread, long meals, ResidentNutrition reading, boolean closed) { }

    private Reading emit(long wake, String key) {
        var value = resident();
        int stored = OwnedStockAvailability.stored(stock, household.stores).getOrDefault(FoodCatalog.BREAD, 0);
        int carried = stock.resources().accounts().values().stream().filter(row -> row.custody().equals(new ResourceCustody.Actor(actor)))
                .mapToInt(account -> stock.resources().unclaimedQuantity(account.id(), household.home, FoodCatalog.BREAD)).sum();
        return new Reading(tick, wake, key, value.meal().map(meal -> meal.activity().phase().name()).orElse("CLOSED"),
                actor.value(), household.view().revision(), stock.revision(), stored, carried, value.mealsConsumed(), value.nutrition(),
                withdrawn || opened && value.meal().isEmpty() && person().current().isEmpty() && !usesStock());
    }

    Reading step(long now) {
        if (now < tick) throw new IllegalArgumentException("meal clock reversed");
        tick = now;
        if (admission != null) stock = admission.stock();
        if (body().travel().isPresent()) {
            var travel = body().travel().orElseThrow();
            if (!travel.journey().arrivedBy(now)) return emit(travel.journey().arrivalTick(), "IN_TRANSIT");
            if (travel.journey() instanceof WaterJourney water) {
                move(BodyWalk.landing(travel, water, geometry.knowledge(actor, granted).forProfile(body().body().location().navigationProfile()).geometry(), now));
                return emit(now, "MEAL_LANDFALL");
            }
            var route = (TimedKnownRoute) travel.journey();
            // The live body host only stops at a known barrier; ground behind the visitor may change.
            if (admission != null && geometry != departed && geometry.barred(route))
                throw new UnsupportedOperationException("meal walk met a new barrier at " + now);
            move(new ActorBodyOwnerEvent.TravelCheckpointed(travel, now, route.indexAt(now)));
            return emit(now, "MEAL_CONTACT");
        }
        var state = household.view();
        var meal = resident().meal();
        if (meal.isPresent() && meal.get().stage() == SettlementActivityState.Stage.ADMITTING
                && person().current().filter(active -> active.execution().equals(meal.get().activity().executionId())).isEmpty()) {
            if (!policy.admits(person(), meal.get().admission())) {
                // Another activity was admitted after this offer. The resident is hungry again on the next offer.
                household.settle(new SettlementActivityState.Changed(state.revision(), actor, resident().withMeal(Optional.empty()), state.stock()));
                withdrawn = true;
                return emit(now, "MEAL_REFUSED");
            }
            handoff(meal.get().admission());
            return emit(now, "MEAL_GRANT");
        }
        if (meal.flatMap(SettlementActivityState.Meal::release).isPresent() && person().current().isPresent()) {
            handoff(meal.get().release().orElseThrow());
            return emit(now, "MEAL_RELEASE");
        }
        if (state.stock().filter(use -> use.resident().equals(actor) && !stock.accepted(use.request())).isPresent()) {
            var request = state.stock().get().request();
            if (admission == null) stock = household.book.apply(stock, request, tick);
            else if (admission.refusal(request).isPresent()) {
                household.settle(HouseholdStockRefusal.reconsider(state, request, stock, person()).orElseThrow());
                return emit(now, WITHDRAWAL_REFUSED);
            } else {
                admission.transfer(request, tick);
                stock = admission.stock();
            }
            if (!stock.accepted(request)) throw new IllegalStateException("meal request not accepted");
            return emit(now, request.operation().kind().name());
        }
        var cold = new ResourceStockColdChange.Actor(body(), vacancy());
        var input = new SettlementMealReview.Input(state.revision(), resident(), person(), body(), stock,
                Optional.empty(), Optional.empty(), Optional.of(cold), meal.flatMap(job -> transaction(cold, job)),
                Optional.empty(), opened ? Optional.empty() : Optional.of(offer), Optional.empty(), false,
                now, Optional.of(body().body().location().supportingSurface()), Optional.empty());
        var decision = SettlementMealReview.review(state, input, household.rules.residentLife(), Set.of());
        if (decision.isPresent()) {
            household.settle(decision.get());
            opened = true;
            return emit(now, "MEAL_REVIEW");
        }
        var active = meal.orElseThrow(() -> new IllegalStateException("meal request declined"));
        if (active.activity().phase() == ResidentMeal.Phase.MOVE
                && !body().body().location().supportingSurface().equals(active.supply().station()))
            return emit(leave(active), "MEAL_DEPART");
        long end = Math.addExact(active.phaseAt(), household.rules.residentLife().routines().eatingTicks());
        if (active.activity().phase() == ResidentMeal.Phase.CONSUME && end > now) return emit(end, "EATING");
        if (state.stock().filter(use -> !use.resident().equals(actor)).isPresent()) return emit(now, STOCK_IN_USE);
        throw new IllegalStateException("meal stalled in " + active.stage() + "/" + active.activity().phase());
    }
}
