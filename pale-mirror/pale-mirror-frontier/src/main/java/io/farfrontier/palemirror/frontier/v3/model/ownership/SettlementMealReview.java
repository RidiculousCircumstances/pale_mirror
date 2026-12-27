package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;

/** Bounded household decision over actual owner projections. No routes or Minecraft calls. */
public final class SettlementMealReview {
    public record Offer(ResidentAuthorityChange.Acquire admission, ResidentMeal meal, Optional<ActorContainerItemOrder> storageSupply, SurfaceAnchor dining, SurfaceAnchor returnTo) {
        public Offer { Objects.requireNonNull(storageSupply); }
        public Offer(ResidentAuthorityChange.Acquire admission, ResidentMeal meal, ActorContainerItemOrder supply, SurfaceAnchor dining, SurfaceAnchor returnTo) {
            this(admission, meal, Optional.of(supply), dining, returnTo);
        }
        public ActorContainerItemOrder supply() { return storageSupply.orElseThrow(() -> new IllegalStateException("personal food has no storage visit")); }
    }
    public sealed interface DiningUpdate {
        record Choice(MealDestination.DiningArea area, SurfaceAnchor station, SurfaceAnchor departure, Optional<SeatPlace> seat) implements DiningUpdate {
            public Choice(MealDestination.DiningArea area, SurfaceAnchor station, SurfaceAnchor departure) { this(area, station, departure, Optional.empty()); }
            public Choice {
                Objects.requireNonNull(area); Objects.requireNonNull(station); Objects.requireNonNull(departure); Objects.requireNonNull(seat);
                if (seat.filter(place -> !place.approach().equals(station) || !place.id().buildingId().equals(area.facilityId())).isPresent())
                    throw new IllegalArgumentException("dining choice differs from its exact chair approach");
            }
        }
        record Unreachable() implements DiningUpdate { }
        record Rejected(SurfaceAnchor station) implements DiningUpdate { }
        record Clearance(SurfaceAnchor from, SurfaceAnchor previous, SurfaceAnchor destination) implements DiningUpdate { }
    }
    /** A completed refusal of the current pickup and the bounded source planner's answer.
     * The adapter verifies geometry against the route owner's evidence before submitting it. */
    public record PickupRecovery(ResidentAuthorityState.Grant grant, MovementOrder order, SurfaceAnchor origin,
            PedestrianRouteResult.Status failure, Optional<SurfaceAnchor> alternative) {
        public PickupRecovery {
            Objects.requireNonNull(grant); Objects.requireNonNull(order); Objects.requireNonNull(origin);
            Objects.requireNonNull(alternative);
            if (failure != PedestrianRouteResult.Status.NO_PATH && failure != PedestrianRouteResult.Status.FORECAST_EXHAUSTED
                    && failure != PedestrianRouteResult.Status.SAFETY_LIMIT)
                throw new IllegalArgumentException("pickup recovery requires a completed route refusal");
        }
    }
    public record Input(long expectedRevision, SettlementActivityState.Person expectedPerson, ResidentAuthorityState authority, ActorBodyOwnerState body,
            ResourceStockState resources, Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival, Optional<ResourceStockColdChange.Actor> coldActor, Optional<ResourceStockColdChange> coldAction,
            Optional<ResourceStockSourceTransfer> sourceAction, Optional<Offer> offer,
            Optional<ActorItemTransferStep> transfer, boolean transferUnavailable, long tick, Optional<SurfaceAnchor> publicClearance, Optional<DiningUpdate> dining,
            Optional<ResidentSeatProgress> seatProgress, Optional<PickupRecovery> pickupRecovery) {
        public Input(long expectedRevision, SettlementActivityState.Person expectedPerson, ResidentAuthorityState authority, ActorBodyOwnerState body,
                ResourceStockState resources, Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival, Optional<ResourceStockColdChange.Actor> coldActor,
                Optional<ResourceStockColdChange> coldAction, Optional<ResourceStockSourceTransfer> sourceAction, Optional<Offer> offer,
                Optional<ActorItemTransferStep> transfer, boolean transferUnavailable, long tick, Optional<SurfaceAnchor> publicClearance, Optional<DiningUpdate> dining,
                Optional<ResidentSeatProgress> seatProgress) {
            this(expectedRevision, expectedPerson, authority, body, resources, actuation, arrival, coldActor, coldAction, sourceAction, offer,
                    transfer, transferUnavailable, tick, publicClearance, dining, seatProgress, Optional.empty());
        }
        public Input(long expectedRevision, SettlementActivityState.Person expectedPerson, ResidentAuthorityState authority, ActorBodyOwnerState body,
                ResourceStockState resources, Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival, Optional<ResourceStockColdChange.Actor> coldActor,
                Optional<ResourceStockColdChange> coldAction, Optional<ResourceStockSourceTransfer> sourceAction, Optional<Offer> offer,
                Optional<ActorItemTransferStep> transfer, boolean transferUnavailable, long tick, Optional<SurfaceAnchor> publicClearance, Optional<DiningUpdate> dining) {
            this(expectedRevision, expectedPerson, authority, body, resources, actuation, arrival, coldActor, coldAction, sourceAction, offer,
                    transfer, transferUnavailable, tick, publicClearance, dining, Optional.empty());
        }
        public Input(long expectedRevision, SettlementActivityState.Person expectedPerson, ResidentAuthorityState authority, ActorBodyOwnerState body,
                ResourceStockState resources, Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival, Optional<ResourceStockColdChange.Actor> coldActor, Optional<ResourceStockColdChange> coldAction,
                Optional<ResourceStockSourceTransfer> sourceAction, Optional<Offer> offer, Optional<ActorItemTransferStep> transfer, boolean transferUnavailable, long tick) {
            this(expectedRevision, expectedPerson, authority, body, resources, actuation, arrival, coldActor, coldAction, sourceAction, offer, transfer, transferUnavailable, tick, Optional.empty(), Optional.empty());
        }
        public Input(long expectedRevision, SettlementActivityState.Person expectedPerson, ResidentAuthorityState authority, ActorBodyOwnerState body,
                ResourceStockState resources, Optional<ActorActuationId> actuation, Optional<ActorStationArrival> arrival, Optional<ResourceStockColdChange.Actor> coldActor,
                Optional<ResourceStockColdChange> coldAction, Optional<ResourceStockSourceTransfer> sourceAction, Optional<Offer> offer,
                Optional<ActorItemTransferStep> transfer, boolean transferUnavailable, long tick, Optional<SurfaceAnchor> publicClearance) {
            this(expectedRevision, expectedPerson, authority, body, resources, actuation, arrival, coldActor, coldAction, sourceAction, offer, transfer, transferUnavailable, tick, publicClearance, Optional.empty());
        }
        public Input {
            Objects.requireNonNull(pickupRecovery); Objects.requireNonNull(expectedPerson); Objects.requireNonNull(authority); Objects.requireNonNull(seatProgress); Objects.requireNonNull(dining); Objects.requireNonNull(body); Objects.requireNonNull(resources);
            Objects.requireNonNull(actuation); Objects.requireNonNull(arrival); Objects.requireNonNull(coldActor); Objects.requireNonNull(coldAction); Objects.requireNonNull(offer); Objects.requireNonNull(publicClearance);
            if (coldActor.filter(value -> !value.state().equals(body)).isPresent() || coldAction.filter(value -> !coldActor.equals(Optional.of(value.actor()))).isPresent())
                throw new IllegalArgumentException("COLD meal input has another current body witness"); Objects.requireNonNull(transfer);
            if(sourceAction.filter(value -> !coldActor.equals(Optional.of(value.actor()))).isPresent())throw new IllegalArgumentException("native source meal has another absent body");
            if (!body.body().owner().subject().equals(authority.owner().subject()) || !body.body().owner().world().equals(authority.owner().world()) || tick < 0)
                throw new IllegalArgumentException("household input names another body or time");
        }
    }
    private SettlementMealReview() { }
    /** Real carried portions use the same household self-care and authority
     * handoff as dining; there is no invented container or take operation. */
    public static Optional<Offer> personal(CanonicalOwnerId household, ResidentAuthorityState authority, ResourceStockState stock,
            SurfaceAnchor point, ResidentNutrition nutrition, FrontierRuleset.ResidentLife rules, long tick) {
        if (household.kind() != CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY || !household.subject().equals(stock.owner().subject()) || !household.world().equals(stock.owner().world())
                || !authority.owner().world().equals(household.world()) || !authority.profile().orElseThrow().settlementId().equals(household.subject()))
            throw new IllegalArgumentException("personal meal lost its actual household, person or food owner");
        if (!authority.alive() || authority.pending().isPresent() || !authority.continuations().isEmpty() || !nutrition.wantsFood(rules)) return Optional.empty();
        var prior = authority.current();
        if (prior.filter(value -> value.request().activity().interruption() == ActorActivityCapability.Interruption.TERMINAL_ONLY).isPresent()) return Optional.empty();
        var actor = authority.owner().subject(); long sequence = authority.acceptedSequences().getOrDefault(household, 0L) + 1;
        var claim = new SubjectId("claim:household-meal-" + actor.value().replace(':', '-') + "-" + sequence);
        for (var account : ActorCarriedResources.accounts(stock.resources(), actor)) for (var food : new TreeMap<>(rules.foods().foods()).values()) {
            if (!account.claimQuantities().isEmpty()) continue;
            int count = food.portionFor(nutrition.nutritionWanted(rules), stock.resources().unclaimedQuantity(account.id(), household.subject(), food.itemKind()));
            if (count == 0 || account.actorPresentation().isEmpty()) continue;
            var portion = FungibleResourceCustodySupport.selectAtAccount(stock.resources(), account.id(), household.subject(), food.itemKind(), count).orElseThrow();
            var admission = prior.isEmpty() ? ResidentAuthorityChange.Admission.VACANT : prior.orElseThrow().request().activity().interruption() == ActorActivityCapability.Interruption.RETAIN_CONTINUATION
                    ? ResidentAuthorityChange.Admission.SUSPEND : ResidentAuthorityChange.Admission.REPLACE;
            var acquire = new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(household, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, sequence), authority.generation(),
                    prior.map(ResidentAuthorityState.Grant::execution), new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, claim,
                        ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()), admission, Optional.empty());
            var meal = new ResidentMeal(actor, household.subject(), new ResidentFoodSource.Personal(actor, account.id(), account.actorPresentation().orElseThrow()), point, new MealDestination.Here(point),
                    account.id(), new FoodPortion(food.itemKind(), food.nutritionPerItem(), portion.lotQuantities()), claim, prior.map(value -> value.execution().activityOwnerId()),
                    ResidentMeal.Phase.CONSUME, tick, Optional.empty(), Optional.empty(), Optional.empty(), acquire.successor());
            return Optional.of(new Offer(acquire, meal, Optional.empty(), point, point));
        }
        return Optional.empty();
    }
    public static Optional<SettlementActivityState.Changed> review(SettlementActivityState state, Input input, FrontierRuleset.ResidentLife rules, Set<SeatPlace> authoredDining) {
        var actor = input.authority().owner().subject(); var before = state.people().get(actor);
        if (input.expectedRevision() > state.revision() || before == null || !before.equals(input.expectedPerson()) || !input.resources().owner().subject().equals(state.owner().subject())
                || !input.authority().owner().world().equals(state.owner().world()) || !input.resources().owner().world().equals(state.owner().world())) return Optional.empty();
        if (before.production().isPresent()) return Optional.empty();
        int metabolism = input.authority().profile().orElseThrow().characteristics().effectiveMetabolismPermille(input.tick());
        boolean living = input.authority().alive() && input.body().body().location().condition().status() == ActorLifeStatus.ALIVE;
        // Close the old interval before changing satiety. A late death notification
        // has no death tick and must not manufacture additional exposure/recovery.
        var starvation = living ? before.starvation().integrateThrough(before.nutrition(), input.tick(), rules, metabolism) : before.starvation();
        var nutrition = before.nutrition().accrueThrough(input.tick(), rules, metabolism);
        var use = state.stock().filter(value -> value.resident().equals(actor)).orElse(null);
        var meal = before.meal().orElse(null);
        if (meal != null && meal.seat().isPresent() && input.seatProgress().isPresent()) {
            var progress = input.seatProgress().orElseThrow();
            boolean preparation = progress.expected().pendingBody().isEmpty() && progress.next().pendingBody().isPresent();
            boolean stockFree = use == null && !input.resources().access().containsKey(state.owner()) && !input.resources().pending().containsKey(state.owner());
            var grant = new ResidentAuthorityState.Grant(meal.admission(), meal.activity().executionId());
            if (!progress.expected().equals(progress.next()) && (!preparation || stockFree)
                    && progress.accepted(input.authority(), input.body(), input.coldActor().map(ResourceStockColdChange.Actor::vacancy), grant,
                        meal.seat().orElseThrow(), seatAction(meal, input.authority(), input.coldActor().isPresent()), input.tick())) {
                var next = meal.seated(progress.next(), input.tick());
                if (progress.expected().pendingAction().equals(Optional.of(SeatUse.Action.ENTER))
                        && next.seatSettled() && next.stage() == SettlementActivityState.Stage.ACTIVE)
                    next = next.reconsiderDining(meal.activity().clearingSurface(), input.tick());
                return changed(state, actor, before.withMeal(Optional.of(next)), state.stock());
            }
        }
        if (use != null) {
            var request = use.request(); var stock = input.resources();
            if (request instanceof ResourceStockChange.Release release && stock.accepted(release))
                return changed(state, actor, before, Optional.empty());
            if (request instanceof ResourceStockColdChange cold) {
                if (!stock.accepted(cold)) return Optional.empty();
                var next = before;
                if (meal != null) {
                    if (cold instanceof ResourceStockColdChange.Transfer) {
                        if (meal.activity().phase() != ResidentMeal.Phase.TAKE) throw new IllegalArgumentException("COLD meal take completed in another phase");
                        next = before.withMeal(Optional.of(meal.active(meal.activity().advance(ResidentMeal.Phase.CLEAR_ACCESS), input.tick())));
                    } else if (cold instanceof ResourceStockColdChange.Consume consume) {
                        if (meal.activity().phase() != ResidentMeal.Phase.CONSUME || !consume.lots().equals(meal.activity().portion().lotQuantities()))
                            throw new IllegalArgumentException("COLD food debit belongs to another retained portion");
                        var fed = before.nutrition().consumeNutritionAt(input.tick(), meal.activity().portion().nutritionUnits(), rules, metabolism);
                        next = new SettlementActivityState.Person(fed, starvation, Optional.of(meal.clearing(input.tick())), Math.incrementExact(before.mealsConsumed()), Optional.empty());
                    }
                }
                var release = new ResourceStockChange.Release(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE,
                        Math.incrementExact(use.access().operation().sequence())), use.access());
                return changed(state, actor, next, Optional.of(new SettlementActivityState.StockUse(actor, release)));
            }
            if (request instanceof ResourceStockChange.Prepared prepared) {
                var closed = Optional.ofNullable(stock.closed().get(state.owner())).filter(value -> value.observed().request().equals(prepared)).orElse(null);
                var unused = Optional.ofNullable(stock.unattempted().get(state.owner())).filter(value -> value.request().equals(prepared)).orElse(null);
                if (closed == null && unused == null) return Optional.empty();
                var next = before;
                if ((closed == null || closed.observed().outcome() == ResourceStockChange.Outcome.UNUSED) && meal != null
                        && input.authority().permitsActuation(meal.activity().executionId())) {
                    if (meal.seat().isEmpty() && !arrived(input, meal.station())) next = before.withMeal(Optional.of(reapproach(meal, input)));
                    else if (prepared instanceof ResourceStockChange.Transfer || prepared instanceof ResourceStockSourceTransfer) next = before.withMeal(Optional.of(meal.clearing(input.tick())));
                }
                if (closed != null && closed.observed().outcome() == ResourceStockChange.Outcome.APPLIED && meal != null) {
                    if (prepared instanceof ResourceStockChange.Transfer || prepared instanceof ResourceStockSourceTransfer) {
                        if (meal.activity().phase() != ResidentMeal.Phase.TAKE) throw new IllegalArgumentException("meal take closed in another phase");
                        next = before.withMeal(Optional.of(meal.active(meal.activity().advance(ResidentMeal.Phase.CLEAR_ACCESS), input.tick())));
                    } else if (prepared instanceof ResourceStockChange.Consume consume) {
                        if (meal.activity().phase() != ResidentMeal.Phase.CONSUME || !consume.lots().equals(meal.activity().portion().lotQuantities()))
                            throw new IllegalArgumentException("food consequence belongs to another retained portion");
                        var fed = before.nutrition().consumeNutritionAt(input.tick(), meal.activity().portion().nutritionUnits(), rules, metabolism);
                        next = new SettlementActivityState.Person(fed, starvation, Optional.of(meal.clearing(input.tick())), Math.incrementExact(before.mealsConsumed()), Optional.empty());
                    }
                }
                var release = new ResourceStockChange.Release(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE,
                        Math.incrementExact(use.access().operation().sequence())), use.access());
                return changed(state, actor, next, Optional.of(new SettlementActivityState.StockUse(actor, release)));
            }
            if (request instanceof ResourceStockChange.Borrow access && stock.accepted(access) && meal != null) {
                if (!input.authority().permitsActuation(access.activity().execution())
                        || input.actuation().filter(value -> value.execution().equals(access.activity().execution())).isEmpty() && input.coldActor().isEmpty())
                    return changed(state, actor, before, Optional.of(new SettlementActivityState.StockUse(actor, new ResourceStockChange.Release(stock.owner(),
                            new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access))));
                if (meal.activity().phase() == ResidentMeal.Phase.CONSUME && (!seatConfirmed(input, meal)
                        || input.tick() - meal.phaseAt() < rules.routines().eatingTicks()))
                    return changed(state, actor, before, Optional.of(new SettlementActivityState.StockUse(actor, new ResourceStockChange.Release(stock.owner(),
                            new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access))));
                if (!arrived(input, meal.station()))
                    return changed(state, actor, before.withMeal(Optional.of(reapproach(meal, input))), Optional.of(new SettlementActivityState.StockUse(actor,
                            new ResourceStockChange.Release(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access))));
                if (meal.activity().phase() == ResidentMeal.Phase.TAKE && input.transferUnavailable()) {
                    var cancelled = before.withMeal(Optional.of(meal.clearing(input.tick())));
                    return changed(state, actor, cancelled, Optional.of(new SettlementActivityState.StockUse(actor, new ResourceStockChange.Release(stock.owner(),
                            new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access))));
                }
                if (input.actuation().isEmpty()) {
                    var nativeSource=input.sourceAction().filter(value -> value.access().equals(access) && value.target().equals(stock.owner())
                            && meal.activity().phase()==ResidentMeal.Phase.TAKE && value.order().equals(meal.supply())).orElse(null);
                    if(nativeSource!=null)return changed(state,actor,before,Optional.of(new SettlementActivityState.StockUse(actor,nativeSource)));
                    var cold = input.coldAction().filter(value -> value.access().equals(access) && value.target().equals(stock.owner())).orElse(null);
                    if (cold != null) {
                        boolean expected = switch (cold) {
                            case ResourceStockColdChange.MobileTransfer ignored -> false; // The transport owner refills personal stock before an ordinary meal.
                            case ResourceStockColdChange.Transfer transfer -> meal.activity().phase() == ResidentMeal.Phase.TAKE && transfer.order().equals(meal.supply());
                            case ResourceStockColdChange.Consume consume -> meal.activity().phase() == ResidentMeal.Phase.CONSUME
                                    && input.tick() - meal.phaseAt() >= rules.routines().eatingTicks()
                                    && consume.expected().id().equals(meal.activity().actorAccountId()) && consume.lots().equals(meal.activity().portion().lotQuantities());
                        };
                        if (expected) return changed(state, actor, before, Optional.of(new SettlementActivityState.StockUse(actor, cold)));
                    }
                    // The current visit owns asynchronous source readiness. A
                    // missing physical request while FULL/loading is pending is
                    // a continuation, not a failed visit or permission to retry.
                    if (meal.stage() == SettlementActivityState.Stage.ACTIVE && meal.activity().phase() == ResidentMeal.Phase.TAKE
                            && nativeSourceVisit(stock, meal) && sourcePortionAvailable(stock.resources(), meal.supply())) return Optional.empty();
                    var release = new ResourceStockChange.Release(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE,
                            Math.incrementExact(access.operation().sequence())), access);
                    return changed(state, actor, before, Optional.of(new SettlementActivityState.StockUse(actor, release)));
                }
                ResourceStockChange.Prepared prepared;
                if (meal.activity().phase() == ResidentMeal.Phase.TAKE) {
                    if (input.transfer().isEmpty()) return Optional.empty();
                    var step = input.transfer().orElseThrow(); var order = meal.supply();
                    if (!step.observation().actuation().equals(input.actuation().orElseThrow())) return Optional.empty();
                    prepared = new ResourceStockChange.Transfer(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_TRANSFER,
                            stock.operationSequences().getOrDefault(new ResourceStockState.Requester(state.owner(), OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1),
                            access, input.actuation().orElseThrow(), order, step);
                } else if (meal.activity().phase() == ResidentMeal.Phase.CONSUME) {
                    var binding = stock.resources().bindings().values().stream().filter(value -> value.accountId().equals(meal.activity().actorAccountId())
                            && value.authorityEpoch() == input.actuation().orElseThrow().body().physicalEpoch()).findFirst().orElse(null);
                    if (binding == null) {
                        var person = carriesPortion(stock.resources(), meal.activity()) ? before : before.withMeal(Optional.of(meal.clearing(input.tick())));
                        return changed(state, actor, person, Optional.of(new SettlementActivityState.StockUse(actor, new ResourceStockChange.Release(stock.owner(),
                                new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access))));
                    }
                    prepared = new ResourceStockChange.Consume(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_CONSUME,
                            stock.operationSequences().getOrDefault(new ResourceStockState.Requester(state.owner(), OwnerOperationId.Kind.RESOURCE_CONSUME), 0L) + 1),
                            access, input.actuation().orElseThrow(), binding, meal.activity().portion().lotQuantities());
                } else throw new IllegalArgumentException("household borrowed stock while not interacting");
                return changed(state, actor, before, Optional.of(new SettlementActivityState.StockUse(actor, prepared)));
            }
            return Optional.empty();
        }
        if (meal == null) {
            if (!living) return Optional.empty();
            if (input.authority().alive() && nutrition.wantsFood(rules) && input.offer().isPresent()) {
                var offer = input.offer().orElseThrow(); offer.meal().portion().validate(rules.foods());
                if (!offer.admission().operation().producer().equals(state.owner()) || !offer.admission().target().equals(input.authority().owner())
                        || offer.admission().expectedGeneration() != input.authority().generation()
                        || !offer.returnTo().equals(input.body().body().location().supportingSurface())
                        || !(offer.meal().destination() instanceof MealDestination.Pending) && diningTaken(state, actor, offer.dining())
                        || !offer.admission().predecessor().equals(input.authority().current().map(ResidentAuthorityState.Grant::execution))
                        || offer.meal().portion().quantity() > rules.foods().require(offer.meal().portion().itemKind()).portionFor(nutrition.nutritionWanted(rules), 64))
                    return Optional.empty();
                if (offer.meal().source() instanceof ResidentFoodSource.Personal personal) {
                    var account = input.resources().resources().accounts().get(personal.accountId());
                    if (account == null || !account.claimQuantities().isEmpty() || !account.custody().equals(new ResourceCustody.Actor(actor)) || !account.actorPresentation().equals(Optional.of(personal.slot()))
                            || !FungibleResourceCustodySupport.canUseUnclaimed(input.resources().resources(), new FungibleResourceCustodySupport.LotSelection(account.id(), offer.meal().portion().lotQuantities())))
                        return Optional.empty();
                }
                if (offer.storageSupply().isPresent() && (!sourcePortionAvailable(input.resources().resources(), offer.supply())
                        || !portionUnpromised(input.resources().resources(), offer.supply(), pendingStoragePortions(state, input.resources().resources())))) return Optional.empty();
                var admitted = new SettlementActivityState.Meal(offer.admission(), offer.meal(), offer.storageSupply(), SettlementActivityState.Stage.ADMITTING, input.tick(), offer.dining(), offer.returnTo(), Optional.empty());
                return changed(state, actor, new SettlementActivityState.Person(nutrition, starvation, Optional.of(admitted), before.mealsConsumed(), Optional.empty()), state.stock());
            }
            // Nutrition sleeps until its next semantic threshold; no journal entry per tick/unit.
            if (input.tick() >= before.nutrition().nextThresholdTick(rules, metabolism))
                return changed(state, actor, new SettlementActivityState.Person(nutrition, starvation, Optional.empty(), before.mealsConsumed(), Optional.empty()), state.stock());
            return Optional.empty();
        }
        var successor = input.authority().resumptionSuccessor(state.owner(), meal.admission().successor());
        if (successor.isPresent() && meal.seatSettled()) {
            var grant = successor.orElseThrow();
            var resumed = new SettlementActivityState.Meal(grant.request(), meal.activity().resumed(grant.execution()), meal.storageSupply(),
                    meal.stage() == SettlementActivityState.Stage.RELEASING ? SettlementActivityState.Stage.CLEARING : meal.stage(), input.tick(), meal.dining(), meal.returnTo(), Optional.empty(),
                    meal.seat().map(seatUse -> seatUse.resumed(grant.execution())), Math.incrementExact(meal.routeRevision()));
            return changed(state, actor, before.withMeal(Optional.of(resumed)), state.stock());
        }
        if (meal.stage() == SettlementActivityState.Stage.RELEASING) {
            if (meal.release().filter(input.authority()::released).isPresent() || !input.authority().alive())
                return changed(state, actor, before.withMeal(Optional.empty()), state.stock());
            return Optional.empty();
        }
        if (!input.authority().alive()) return changed(state, actor, before.withMeal(Optional.empty()), state.stock());
        var grant = input.authority().current().filter(value -> value.execution().activityOwnerId().equals(meal.activity().claimId())
                && value.controller().equals(state.owner())).orElse(null);
        if (meal.stage() == SettlementActivityState.Stage.ADMITTING) {
            if (grant != null && input.authority().permitsActuation(grant.execution())) {
                if (input.body().travel().isPresent()) return Optional.empty();
                var active = meal.active(meal.activity(), input.tick());
                if (meal.activity().portable() && meal.activity().destination() instanceof MealDestination.Here)
                    active = active.atRest(input.body().body().location().supportingSurface(), input.tick());
                return changed(state, actor, before.withMeal(Optional.of(active)), state.stock());
            }
            if (!input.authority().alive() || input.authority().acceptedSequences().getOrDefault(state.owner(), 0L) > meal.admission().operation().sequence()
                    && input.authority().pending().isEmpty()) return changed(state, actor, before.withMeal(Optional.empty()), state.stock());
            return Optional.empty();
        }
        if (grant != null && meal.seat().isPresent() && !meal.seatSettled()
                && (input.authority().pending().isPresent() || input.coldActor().isPresent())) return Optional.empty();
        if (grant != null && input.authority().pending().isPresent()) return Optional.empty();
        if (grant == null || !input.authority().permitsActuation(grant.execution())) return Optional.empty();
        if (!grant.execution().equals(meal.activity().executionId())) {
            var resumed = new SettlementActivityState.Meal(grant.request(), meal.activity().resumed(grant.execution()), meal.storageSupply(), meal.stage(), input.tick(), meal.dining(), meal.returnTo(), Optional.empty(),
                    meal.seat().map(seatUse -> seatUse.resumed(grant.execution())), Math.incrementExact(meal.routeRevision()));
            return changed(state, actor, before.withMeal(Optional.of(resumed)), state.stock());
        }
        var phase = meal.activity().phase();
        if (meal.stage() == SettlementActivityState.Stage.ACTIVE && phase == ResidentMeal.Phase.MOVE_TO_DINING
                && meal.seat().isPresent() && meal.seatSettled() && input.coldActor().isPresent())
            return changed(state, actor, before.withMeal(Optional.of(meal.reconsiderDining(meal.activity().clearingSurface(), input.tick()))), state.stock());
        if (meal.stage() == SettlementActivityState.Stage.CLEARING && !meal.seatSettled()) return Optional.empty();
        if (meal.stage() == SettlementActivityState.Stage.ACTIVE && phase == ResidentMeal.Phase.CONSUME
                && meal.seat().isPresent() && meal.seatSettled())
            return changed(state, actor, before.withMeal(Optional.of(meal.reconsiderDining(meal.activity().clearingSurface(), input.tick()))), state.stock());
        if (meal.stage() == SettlementActivityState.Stage.CLEARING) {
            if (meal.activity().portable() && meal.activity().destination() instanceof MealDestination.Here
                    || input.publicClearance().filter(point -> arrived(input, point)).isPresent() || arrived(input, meal.returnTo()))
                return changed(state, actor, before.withMeal(Optional.of(meal.releasing(release(state, input, meal), input.tick()))), state.stock());
            if (input.body().travel().isEmpty() && input.dining().orElse(null) instanceof DiningUpdate.Clearance clearance
                    && clearance.from().equals(input.body().body().location().supportingSurface())
                    && clearance.previous().equals(meal.returnTo()) && !clearance.destination().equals(meal.returnTo()))
                return changed(state, actor, before.withMeal(Optional.of(meal.returning(clearance.destination(), input.tick()))), state.stock());
            return Optional.empty();
        }
        // Meal offers do not reserve food. Another actual diner/player may
        // consume the selected lots before arrival. With no retained effect,
        // stop this attempt and let the ordinary authority handoff resume work.
        boolean ownStockAccess = Optional.ofNullable(input.resources().access().get(state.owner())).filter(value -> value.activity().equals(grant)).isPresent();
        if ((phase == ResidentMeal.Phase.MOVE || phase == ResidentMeal.Phase.TAKE) && !ownStockAccess
                && meal.storageSupply().isPresent() && carriesPortion(input.resources().resources(), meal.activity())) {
            var acquired = phase == ResidentMeal.Phase.MOVE ? meal.activity().advance(ResidentMeal.Phase.TAKE) : meal.activity();
            return changed(state, actor, before.withMeal(Optional.of(meal.active(acquired.advance(ResidentMeal.Phase.CLEAR_ACCESS), input.tick()))), state.stock());
        }
        if (phase == ResidentMeal.Phase.MOVE && meal.storageSupply().isPresent() && input.body().travel().isEmpty() && !ownStockAccess) {
            var recovery = input.pickupRecovery().filter(value -> value.grant().equals(grant)
                    && value.order().equals(meal.pickupMovement())
                    && value.origin().equals(input.body().body().location().supportingSurface())
                    && !value.order().arrivedAt(value.origin())).orElse(null);
            if (recovery != null && !arrived(input, meal.supply().station())) {
                var next = recovery.alternative().filter(point -> !point.equals(meal.supply().station()))
                            .map(point -> meal.reapproachPickup(point, input.tick()))
                            .orElseGet(() -> meal.releasing(release(state, input, meal), input.tick()));
                return changed(state, actor, before.withMeal(Optional.of(next)), state.stock());
            }
        }
        if (supplyFailure(state, meal, input.resources().resources()).isPresent())
            return changed(state, actor, before.withMeal(Optional.of(meal.clearing(input.tick()))), state.stock());
        var safe = input.publicClearance().filter(point -> arrived(input, point));
        if (input.dining().orElse(null) instanceof DiningUpdate.Rejected rejected && phase == ResidentMeal.Phase.MOVE_TO_DINING
                && meal.seatSettled() && meal.storageSupply().isPresent() && meal.chosenDining().filter(rejected.station()::equals).isPresent()) {
            var next = safe.isPresent() && carriesPortion(input.resources().resources(), meal.activity())
                    ? meal.atRest(safe.orElseThrow(), input.tick()) : meal.reconsiderDining(meal.activity().clearingSurface(), input.tick());
            return changed(state, actor, before.withMeal(Optional.of(next)), state.stock());
        }
        if (phase == ResidentMeal.Phase.MOVE && arrived(input, meal.supply().station()))
            return changed(state, actor, before.withMeal(Optional.of(meal.active(meal.activity().advance(ResidentMeal.Phase.TAKE), input.tick()))), state.stock());
        if (phase == ResidentMeal.Phase.CLEAR_ACCESS) {
            if (input.coldActor().isPresent() && input.actuation().isEmpty()
                    && carriesPortion(input.resources().resources(), meal.activity())) {
                var point = input.body().body().location().supportingSurface();
                return changed(state, actor, before.withMeal(Optional.of(meal.atRest(point, input.tick()))), state.stock());
            }
            if (meal.chosenDining().isPresent() && arrived(input, meal.activity().clearingSurface()))
                return changed(state, actor, before.withMeal(Optional.of(meal.active(meal.activity().advance(ResidentMeal.Phase.MOVE_TO_DINING), input.tick()))), state.stock());
            if (safe.isPresent()) {
                var point = safe.orElseThrow();
                SettlementActivityState.Meal next;
                if (!carriesPortion(input.resources().resources(), meal.activity())) next = meal.clearing(input.tick());
                else if (nutrition.satietyUnits() > 0 && meal.activity().destination() instanceof MealDestination.Pending
                        && input.dining().orElse(null) instanceof DiningUpdate.Choice choice && choice.departure().equals(point)
                        && arrived(input, choice.departure()) && !diningTaken(state, actor, choice)) {
                    if (choice.seat().filter(place -> !authoredDining.contains(place) || !place.home().equals(state.owner().subject())).isPresent()) return Optional.empty();
                    next = choice.seat().map(place -> meal.chooseDining(place, input.tick()))
                            .orElseGet(() -> meal.chooseDining(choice.area(), choice.station(), input.tick()));
                }
                else next = meal.atRest(point, input.tick());
                return changed(state, actor, before.withMeal(Optional.of(next)), state.stock());
            }
            if (input.dining().orElse(null) instanceof DiningUpdate.Clearance clearance
                    && meal.activity().destination() instanceof MealDestination.Pending
                    && meal.activity().clearingSurface().equals(clearance.previous())
                    && !clearance.previous().equals(clearance.destination())
                    && input.body().travel().isEmpty() && input.body().body().location().supportingSurface().equals(clearance.from())
                    && carriesPortion(input.resources().resources(), meal.activity()))
                return changed(state, actor, before.withMeal(Optional.of(meal.reconsiderDining(clearance.destination(), input.tick()))), state.stock());
        }
        if (phase == ResidentMeal.Phase.MOVE_TO_DINING && meal.seat().isEmpty() && arrived(input, meal.dining()))
            return changed(state, actor, before.withMeal(Optional.of(meal.active(meal.activity().advance(ResidentMeal.Phase.CONSUME), input.tick()))), state.stock());
        if ((phase == ResidentMeal.Phase.TAKE || phase == ResidentMeal.Phase.CONSUME && meal.seatedContact().isEmpty()) && !arrived(input, meal.station()))
            return changed(state, actor, before.withMeal(Optional.of(reapproach(meal, input))), state.stock());
        if (phase == ResidentMeal.Phase.CONSUME) {
            if (!seatConfirmed(input, meal)) return Optional.empty();
            if (!carriesPortion(input.resources().resources(), meal.activity()))
                return changed(state, actor, before.withMeal(Optional.of(meal.clearing(input.tick()))), state.stock());
            if (input.coldActor().isEmpty() && (input.actuation().isEmpty() || input.resources().resources().bindingsAtAccount(meal.activity().actorAccountId()).stream()
                    .noneMatch(value -> value.authorityEpoch() == input.actuation().orElseThrow().body().physicalEpoch()))) return Optional.empty();
        }
        if ((phase == ResidentMeal.Phase.TAKE || phase == ResidentMeal.Phase.CONSUME && input.tick() - meal.phaseAt() >= rules.routines().eatingTicks())
                && (input.actuation().filter(value -> value.execution().equals(grant.execution())).isPresent()
                    || input.coldActor().isPresent() && (phase == ResidentMeal.Phase.CONSUME || input.resources().sources().cold(meal.activity().depotId()) || nativeSourceVisit(input.resources(), meal))) && state.stock().isEmpty()
                && !input.resources().access().containsKey(state.owner()) && !input.resources().pending().containsKey(state.owner())) {
            var access = new ResourceStockChange.Borrow(input.resources().owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_BORROW,
                    input.resources().accessSequences().getOrDefault(state.owner(), 0L) + 1), state.owner(), grant);
            return changed(state, actor, before, Optional.of(new SettlementActivityState.StockUse(actor, access)));
        }
        return Optional.empty();
    }
    public static Optional<SeatUse.Action> seatAction(SettlementActivityState.Meal meal, ResidentAuthorityState authority, boolean vacant) {
        if (meal.seat().isEmpty()) return Optional.empty();
        if (!meal.seatSettled() && (meal.stage() == SettlementActivityState.Stage.CLEARING || authority.pending().isPresent() || vacant))
            return Optional.of(SeatUse.Action.EXIT);
        return meal.stage() == SettlementActivityState.Stage.ACTIVE && meal.activity().phase() == ResidentMeal.Phase.MOVE_TO_DINING
                && authority.permitsActuation(meal.activity().executionId()) ? Optional.of(SeatUse.Action.ENTER) : Optional.empty();
    }
    private static boolean seatConfirmed(Input input, SettlementActivityState.Meal meal) {
        if (meal.seat().isEmpty()) return true;
        var seat = meal.seat().orElseThrow();
        return seat.phase() == SeatUse.Phase.SEATED && seat.pendingBody().isEmpty()
                && input.seatProgress().filter(progress -> progress.next().equals(seat) && progress.pose() == ResidentSeatProgress.Pose.SEATED
                    && progress.accepted(input.authority(), input.body(), input.coldActor().map(ResourceStockColdChange.Actor::vacancy),
                        new ResidentAuthorityState.Grant(meal.admission(), meal.activity().executionId()), seat, Optional.empty(), input.tick())).isPresent();
    }
    private static boolean nativeSourceVisit(ResourceStockState stock, SettlementActivityState.Meal meal) {
        if (meal.activity().phase() != ResidentMeal.Phase.TAKE) return false;
        var source = stock.sources().containers().get(meal.activity().depotId());
        return source != null && source.owner().equals(stock.owner())
                && (source.phase() == ResourceStockSource.Phase.HOT || source.phase() == ResourceStockSource.Phase.LOADING);
    }
    private static boolean diningTaken(SettlementActivityState state, SubjectId actor, DiningUpdate.Choice choice) {
        if (choice.seat().isEmpty()) return diningTaken(state, actor, choice.station());
        var id = choice.seat().orElseThrow().id();
        return state.people().entrySet().stream().filter(entry -> !entry.getKey().equals(actor))
                .flatMap(entry -> entry.getValue().meal().stream()).flatMap(meal -> meal.seat().stream()).anyMatch(use -> use.place().id().equals(id));
    }
    private static boolean diningTaken(SettlementActivityState state, SubjectId actor, SurfaceAnchor station) {
        return state.people().entrySet().stream().filter(entry -> !entry.getKey().equals(actor))
                .flatMap(entry -> entry.getValue().meal().stream())
                .anyMatch(value -> value.stage() != SettlementActivityState.Stage.CLEARING && value.stage() != SettlementActivityState.Stage.RELEASING
                        && value.chosenDining().filter(station::equals).isPresent());
    }
    private static boolean sourcePortionAvailable(FungibleResourceLedger resources, ActorContainerItemOrder order) {
        try { resources.requireActorOrderSource(order); return true; }
        catch (IllegalArgumentException unavailable) { return false; }
    }
    /** Same read-only cause used by the owner transition and activity tracing. */
    public static Optional<String> supplyFailure(SettlementActivityState state, SettlementActivityState.Meal meal, FungibleResourceLedger resources) {
        if (meal.stage() != SettlementActivityState.Stage.ACTIVE || meal.storageSupply().isEmpty()
                || meal.activity().phase() != ResidentMeal.Phase.MOVE && meal.activity().phase() != ResidentMeal.Phase.TAKE) return Optional.empty();
        try { resources.requireActorOrderSource(meal.supply()); }
        catch (IllegalArgumentException unavailable) { return Optional.of("RESOURCE_ORDER/" + unavailable.getMessage()); }
        var pending = pendingStoragePortions(state, resources, earlier -> earlier.activity().startedAtTick() < meal.activity().startedAtTick()
                || earlier.activity().startedAtTick() == meal.activity().startedAtTick()
                    && earlier.activity().residentId().compareTo(meal.activity().residentId()) < 0);
        return portionUnpromised(resources, meal.supply(), pending) ? Optional.empty() : Optional.of("EARLIER_MEAL_INTENTS");
    }
    /** Derived from current household intentions only; no reservation or physical stock mutation. */
    public static Map<SubjectId, Map<SubjectId, Integer>> pendingStoragePortions(SettlementActivityState state, FungibleResourceLedger resources) {
        return pendingStoragePortions(state, resources, ignored -> true);
    }
    private static Map<SubjectId, Map<SubjectId, Integer>> pendingStoragePortions(SettlementActivityState state, FungibleResourceLedger resources,
            java.util.function.Predicate<SettlementActivityState.Meal> include) {
        var totals = new HashMap<SubjectId, Map<SubjectId, Integer>>();
        // Stock publishes the atomic transfer before this owner receives its
        // acknowledgement. An already carried portion is no longer a promise
        // against the source, even while the meal still says TAKE.
        for (var person : state.people().values()) person.meal().filter(include).filter(meal -> !carriesPortion(resources, meal.activity())).filter(meal -> meal.storageSupply().isPresent()
                && (meal.stage() == SettlementActivityState.Stage.ADMITTING || meal.stage() == SettlementActivityState.Stage.ACTIVE)
                && (meal.activity().phase() == ResidentMeal.Phase.MOVE || meal.activity().phase() == ResidentMeal.Phase.TAKE)).ifPresent(meal -> {
            var portion = (ActorContainerItemOrder.Portion.Fungible) meal.supply().portion();
            var lots = totals.computeIfAbsent(portion.sourceAccountId(), ignored -> new HashMap<>());
            portion.lotQuantities().forEach((lot, count) -> lots.merge(lot, count, Math::addExact));
        });
        var result = new HashMap<SubjectId, Map<SubjectId, Integer>>(); totals.forEach((account, lots) -> result.put(account, Map.copyOf(lots)));
        return Map.copyOf(result);
    }
    public static boolean portionUnpromised(FungibleResourceLedger resources, ActorContainerItemOrder order,
            Map<SubjectId, Map<SubjectId, Integer>> pending) {
        var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
        return FungibleResourceCustodySupport.canUseUnclaimed(resources,
                new FungibleResourceCustodySupport.LotSelection(portion.sourceAccountId(), portion.lotQuantities()), pending.getOrDefault(portion.sourceAccountId(), Map.of()));
    }
    private static boolean arrived(Input input, SurfaceAnchor station) {
        if (!input.body().body().location().supportingSurface().equals(station) || input.body().travel().isPresent()) return false;
        if (input.body().body().recovery().current().containsKey(ActorBodyId.recoveryBindingId(input.authority().owner().subject())))
            return input.arrival().filter(value -> value.matches(input.body(), input.authority(), station)).isPresent();
        return input.coldActor().isPresent(); // Positive native vacancy plus the body owner's completed route checkpoint.
    }
    private static SettlementActivityState.Meal reapproach(SettlementActivityState.Meal meal, Input input) {
        if (meal.activity().portable() && meal.activity().destination() instanceof MealDestination.Here)
            return meal.atRest(input.body().body().location().supportingSurface(), input.tick());
        return meal.active(meal.activity().phase() == ResidentMeal.Phase.TAKE ? meal.activity().reapproach() : meal.activity().requireDining(), input.tick());
    }
    private static boolean carriesPortion(FungibleResourceLedger resources, ResidentMeal meal) {
        var account = resources.accounts().get(meal.actorAccountId());
        return account != null && account.claimQuantities().isEmpty() && account.custody().equals(new ResourceCustody.Actor(meal.residentId()))
                && account.actorPresentation().equals(Optional.of(meal.inventorySlot()))
                && meal.portion().lotQuantities().entrySet().stream().allMatch(entry -> account.lotQuantities().getOrDefault(entry.getKey(), 0) >= entry.getValue());
    }
    private static ResidentAuthorityChange.Release release(SettlementActivityState state, Input input, SettlementActivityState.Meal meal) {
        return new ResidentAuthorityChange.Release(input.authority().owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE,
                input.authority().acceptedSequences().getOrDefault(state.owner(), 0L) + 1), meal.activity().executionId().generation(), meal.activity().executionId());
    }
    private static Optional<SettlementActivityState.Changed> changed(SettlementActivityState state, SubjectId actor, SettlementActivityState.Person next, Optional<SettlementActivityState.StockUse> stock) {
        return Optional.of(new SettlementActivityState.Changed(state.revision(), actor, next, stock));
    }
}
