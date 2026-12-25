package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementManufacturing;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.market.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionProvisioning;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3DeferredTradeCrewTest {
    @Test void wholeRoundTripSelectsAnAffordableCrewWhenDepartureMinimumWouldChooseTheOther() {
        var f = new Fixture();
        var life = f.boot.ruleset().residentLife();
        var high = withMetabolism(f, f.original, 1250,
                ResidentNutrition.nourishedAtTick(0, life));
        var low = withMetabolism(f, f.replacement, 750,
                new ResidentNutrition(ResidentNutritionStatus.STARVING, 0, 0, 0));
        var input = f.input(List.of(high, low), f.homeStock);
        var home = input.homes().getFirst();
        long duration = 240000;
        assertEquals(high, FrontierV3OwnedGroupTradePlanning.rankedCrew(input, home, 500).getFirst());
        assertEquals(low, FrontierV3OwnedGroupTradePlanning.rankedCrew(input, home, duration).getFirst());
        var food = life.foods().foods().values().stream().min(Comparator.comparing(FoodCatalog.Food::itemKind)).orElseThrow();
        int highFood = ExpeditionProvisioning.foodToCollect(duration, high.nutrition().orElseThrow().satietyUnits(), 1250, food, life, 0);
        int lowFood = ExpeditionProvisioning.foodToCollect(duration, 0, 750, food, life, 0);
        assertTrue(lowFood < highFood, "a stock of the lower quantity can provision the selected crew only");
    }

    private static FrontierV3OwnedGroupTradePlanning.Participant withMetabolism(Fixture fixture,
            FrontierV3OwnedGroupTradePlanning.Participant person, int metabolism, ResidentNutrition nutrition) {
        var profile = person.authority().profile().orElseThrow();
        var authority = ResidentAuthorityState.vacant(person.authority().owner(), Map.of(fixture.transport, Set.of(ActorActivityKind.TRADE_TRANSPORT)))
                .withInitialProfile(profile.withCharacteristics(profile.characteristics().withBaseMetabolism(metabolism)));
        return new FrontierV3OwnedGroupTradePlanning.Participant(authority, person.body(), Optional.of(nutrition));
    }
    @Test void provisionedSupplierDeliveryGetsPreparationBeforeTheStarvingBuyersPickupWithoutDiscardingEither() throws Exception {
        var f = new Fixture(); var base = f.priceInput(100, 0);
        var controller = new CanonicalOwnerId(f.boot.worldId(), CanonicalOwnerId.Kind.TRANSPORT, f.neighbour.id());
        var id = f.neighbour.residents().getFirst().id();
        var authority = ResidentAuthorityState.vacant(new CanonicalOwnerId(f.boot.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, id),
                Map.of(controller, Set.of(ActorActivityKind.GROUP_MEMBER))).withInitialProfile(OwnedActorDeclaration.of(f.boot).get(id).profile().orElseThrow());
        var person = new FrontierV3OwnedGroupTradePlanning.Participant(authority,
                new ActorActuationFacts(f.boot.worldId(), id, ActorLocation.standingOn(new SurfaceAnchor(f.neighbour.anchor()), ActorKind.RESIDENT,
                        UnitNavigationProfile.VILLAGER), Optional.empty(), Optional.empty(), false),
                Optional.of(new ResidentNutrition(ResidentNutritionStatus.STARVING, 0, 0, 0)));
        var bread = new SubjectId("test:supplier-ready-bread");
        var ledger = f.sellerStock.resources().issue(new ResourceLot(bread, f.neighbour.id(), FoodCatalog.BREAD, 64, "actual ready provisions", List.of()),
                new CustodyAccount(new SubjectId("test:supplier-food-account"), new ResourceCustody.Container(f.pickup), Map.of(bread, 64), Map.of()));
        var stock = new ResourceStockGenesis(f.neighbour.id(), ledger, f.sellerSeed.sources(), f.sellerSeed.mobile(), f.sellerSeed.personal()).initial(f.boot.worldId());
        var home = new FrontierV3OwnedGroupTradePlanning.Home(TransportOwnerState.fresh(controller, Set.of(id), Map.of()),
                SettlementEconomyState.fresh(new CanonicalOwnerId(f.boot.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, f.neighbour.id()), ResidentWorkPermissions.none()),
                stock, f.sources, List.of(person), Map.of(), true, FixedScalar.whole(4), IndependentFoodSupply.EMPTY);
        var input = new FrontierV3OwnedGroupTradePlanning.Input(base.geometry(), f.buyer, base.destination(), base.stores(), base.finance(),
                base.manufacturing(), List.of(new FrontierV3OwnedTrade.Seller(f.seller, stock, f.sources, Map.of(), List.of())),
                0, List.of(base.homes().getFirst(), home), 0, List.of());
        var group = new FrontierV3OwnedGroupTradePlanning(() -> {}, ignored -> {}); group.reconcile(input);
        var tasks = (List<?>) field(group, "tasks");
        var first = ((List<?>) field(tasks.getFirst(), "candidates")).getFirst();
        assertEquals(controller, ((FrontierV3OwnedGroupTradePlanning.Home) field(first, "home")).transport().owner(),
                "an unprovisioned pickup must not occupy the offer's first preparation turn ahead of a provisioned delivery");
        assertEquals(2, tasks.size(), "both independent organizers retain a candidate; no deferred option is pruned");
    }
    @Test void aReducedOfferKeepsItsFeasibleLotButCannotAuthorizeTheOriginalCeiling() {
        var f = new Fixture(); var before = f.input(List.of(f.original), f.homeStock);
        var reducedStock = new ResourceStockGenesis(f.neighbour.id(), f.sellerStock.resources().destroy(f.account,
                Map.of(f.lot, 5), Map.of()), f.sellerSeed.sources(), f.sellerSeed.mobile(), f.sellerSeed.personal()).initial(f.boot.worldId());
        var reducedSeller = f.seller.quoted(f.seller.participant(), List.of(new GoodsParticipantPolicy.Intent("minecraft:wheat",
                GoodsTradeOrder.Side.SELL, 19, f.ask.limit())), 1000);
        var current = new FrontierV3OwnedGroupTradePlanning.Input(before.geometry(), before.buyer(), before.destination(), before.stores(),
                before.finance(), before.manufacturing(), List.of(new FrontierV3OwnedTrade.Seller(reducedSeller, reducedStock, f.sources, Map.of(), List.of())),
                0, before.homes(), 0, List.of());
        var quote = f.quote(ProcurementSelection.Departure.READY);
        assertEquals(15, quote.qualified(current, 0).orElseThrow().quantity());
        assertFalse(quote.qualified(current, 0).orElseThrow().organizerApproved(), "a partial remainder needs its own finite-lot decision");
        assertFalse(quote.current(current, 0), "the original twenty-unit dispatch is no longer backed");
        var repriced = reducedSeller.quoted(reducedSeller.participant(), List.of(new GoodsParticipantPolicy.Intent("minecraft:wheat",
                GoodsTradeOrder.Side.SELL, 19, FixedScalar.whole(2))), 1000);
        var changedTerms = new FrontierV3OwnedGroupTradePlanning.Input(current.geometry(), current.buyer(), current.destination(), current.stores(),
                current.finance(), current.manufacturing(), List.of(new FrontierV3OwnedTrade.Seller(repriced, reducedStock, f.sources, Map.of(), List.of())),
                0, current.homes(), 0, List.of());
        assertTrue(quote.qualified(changedTerms, 0).isEmpty(), "capacity refinement cannot retain a changed goods price");
        var cheaperSeller = reducedSeller.quoted(reducedSeller.participant(), List.of(new GoodsParticipantPolicy.Intent("minecraft:wheat",
                GoodsTradeOrder.Side.SELL, 19, new FixedScalar(f.ask.limit().raw() / 2))), 1000);
        var cheaperInput = new FrontierV3OwnedGroupTradePlanning.Input(current.geometry(), current.buyer(), current.destination(), current.stores(),
                current.finance(), current.manufacturing(), List.of(new FrontierV3OwnedTrade.Seller(cheaperSeller, reducedStock, f.sources, Map.of(), List.of())),
                0, current.homes(), 0, List.of());
        assertEquals(15, quote.qualified(cheaperInput, 0).orElseThrow().quantity(),
                "a lower current ask does not withdraw an otherwise backed collection before refreshed publication");
        var refreshed = quote.refreshGoodsPrice(changedTerms);
        var lot = refreshed.qualified(changedTerms, 0).orElseThrow();
        assertEquals(FixedScalar.whole(2), lot.goods(), "current seller terms must be visible without another route slice");
        assertEquals(15, lot.quantity(), "repricing cannot invent capacity");
        assertEquals(quote.offer().expires(), lot.expires(), "repricing cannot extend the captured physical/cost lease");
        assertEquals(quote.offer().delivery(), lot.delivery());
        assertEquals(quote.offer().requirements(), lot.requirements());
        assertFalse(lot.organizerApproved(), "a new price must not inherit an old economic approval");
        assertSame(refreshed, refreshed.refreshGoodsPrice(changedTerms), "unchanged terms must not republish every tick");
    }
    @Test void theSingleOverflowInspectionPreservesNewUrgentSupplyAndTheFairTurn() throws Exception {
        var f = new Fixture(); var base = f.priceInput(100, 0);
        var group = new FrontierV3OwnedGroupTradePlanning(() -> {}, ignored -> {}); group.reconcile(base);
        var oldTask = ((List<?>) field(group, "tasks")).getFirst();
        var economy = base.manufacturing().economy();
        var supply = new SupplyPlanner.Plan(Map.of("minecraft:bread", new SupplyPlanner.Demand(20, 0, 0, 1,
                Set.of(SupplyPlanner.Reason.CONSUMPTION_DEADLINE), Optional.empty())));
        var plan = new SettlementProductionPlan(economy.owner(), 1, Set.of(), Set.of("minecraft:bread"), List.of(), Map.of(), List.of(),
                supply, Map.of("minecraft:bread", 20L), List.of());
        economy = new SettlementEconomyEvent.ProductionPlanned(0, plan).apply(economy);
        var manufacturing = new SettlementManufacturing.Input(f.boot, f.town.id(), base.destination(), List.of(), List.of(), null,
                List.of(), List.of(), null, economy, null, Optional.empty(), Optional.empty(), Optional.empty(), 0, Map.of());
        var bids = new ArrayList<>(base.buyer().intents()); bids.add(new GoodsParticipantPolicy.Intent("minecraft:bread", GoodsTradeOrder.Side.BUY, 20, FixedScalar.whole(20)));
        var seller = base.sellers().getFirst(); var asks = new ArrayList<>(seller.trade().intents());
        asks.add(new GoodsParticipantPolicy.Intent("minecraft:bread", GoodsTradeOrder.Side.SELL, 20, FixedScalar.whole(1)));
        var current = new FrontierV3OwnedGroupTradePlanning.Input(base.geometry(), base.buyer().quoted(base.buyer().participant(), bids, 1000),
                base.destination(), base.stores(), base.finance(), manufacturing,
                List.of(new FrontierV3OwnedTrade.Seller(seller.trade().quoted(seller.trade().participant(), asks, 1000), seller.stock(), seller.sources(), Map.of(), List.of())),
                0, base.homes(), 0, List.of());
        var options = group.reconcile(current);
        var tasks = (List<?>) field(group, "tasks"); assertSame(oldTask, tasks.getFirst(), "an admitted old cursor stays retained");
        var select = group.getClass().getDeclaredMethod("inspectionTaskIndex", FrontierV3OwnedGroupTradePlanning.Input.class, List.class); select.setAccessible(true);
        int urgent = (int) select.invoke(group, current, options);
        assertNotSame(oldTask, tasks.get(urgent), "a full route window must still inspect newly urgent supply before the retained backlog");
        set(group, "preferInspectionSupply", false); // The existing overflow grant has been consumed.
        assertSame(oldTask, tasks.get((int) select.invoke(group, current, options)), "ordinary work retains its fair inspection turn");
    }
    @Test void acceptedAgreementResumesWithFullRouteWindowAndBusyInspectionButCannotBorrowANewRouteSlot() throws Exception {
        var f = new Fixture(); var priced = f.priceInput(100, 0);
        var before = new FrontierV3OwnedGroupTradePlanning.Input(priced.geometry(), priced.buyer(), priced.destination(), priced.stores(),
                priced.finance(), priced.manufacturing(), List.of(new FrontierV3OwnedTrade.Seller(f.seller, f.sellerStock, f.sources, Map.of(), List.of())),
                0, priced.homes(), 0, List.of());
        var group = new FrontierV3OwnedGroupTradePlanning(() -> {}, ignored -> {}); group.reconcile(before);
        var seed = ((List<?>) field(group, "tasks")).getFirst();
        var choice = ((List<?>) field(seed, "candidates")).getFirst();
        var constructor = seed.getClass().getDeclaredConstructors()[0]; constructor.setAccessible(true);
        var tasks = new ArrayList<Object>();
        for (int i = 0; i < 6; i++) tasks.add(constructor.newInstance(before, choice, i, null));
        for (int i = 0; i < 5; i++) set(tasks.get(i), "future", new java.util.concurrent.CompletableFuture<>());
        var inspection = tasks.get(4); set(inspection, "inspecting", true);
        var retained = tasks.get(5);
        var pathType = Arrays.stream(group.getClass().getDeclaredClasses()).filter(type -> type.getSimpleName().equals("SelectedPath")).findFirst().orElseThrow();
        var path = pathType.getDeclaredConstructors()[0]; path.setAccessible(true);
        set(retained, "selectedPath", path.newInstance(choice, f.sources.get(f.pickup).container().storage().orElseThrow().endpoint(),
                f.stores.get(f.receiver).container().storage().orElseThrow().endpoint(), new SurfaceAnchor(f.town.anchor()), List.of(), List.of()));
        set(retained, "candidate", ((List<?>) field(retained, "candidates")).size());
        var quote = f.quote(ProcurementSelection.Departure.READY);
        set(retained, "advice", quote);
        var waitType = Arrays.stream(group.getClass().getDeclaredClasses()).filter(type -> type.getSimpleName().equals("CommercialWait")).findFirst().orElseThrow();
        var captured = waitType.getDeclaredMethod("captured", FrontierV3OwnedGroupTradePlanning.Priced.class, FrontierV3OwnedGroupTradePlanning.Input.class);
        captured.setAccessible(true); set(retained, "commercialWait", captured.invoke(null, quote, before));
        set(group, "tasks", List.copyOf(tasks));
        var select = group.getClass().getDeclaredMethod("finalizationTaskIndex", FrontierV3OwnedGroupTradePlanning.Input.class, List.class); select.setAccessible(true);
        var choices = seed.getClass().getDeclaredMethod("choices", FrontierV3OwnedGroupTradePlanning.Input.class); choices.setAccessible(true);
        var options = (List<?>) choices.invoke(null, before);
        assertEquals(-1, select.invoke(group, before, options), "an unchanged agreement wait must stay asleep");
        var h = before.homes().getFirst();
        var approvedHome = new FrontierV3OwnedGroupTradePlanning.Home(h.transport(), h.economy(), h.stock(), h.sources(), h.people(),
                h.assets(), h.minimumProspectiveRation(), h.rationReplacement(), h.independentFoodSupply(), Optional.of(quote.offer()), h.replacementBasis());
        var supplierApproved = new FrontierV3OwnedGroupTradePlanning.Input(before.geometry(), before.buyer(), before.destination(), before.stores(),
                before.finance(), before.manufacturing(), before.sellers(), 0, List.of(approvedHome), 0, List.of());
        assertEquals(5, select.invoke(group, supplierApproved, choices.invoke(null, supplierApproved)),
                "organizer approval must wake the retained quotation even before the buyer promotes its deferred intent to ready");
        var selected = new SourcingMarket.Selection(quote.offer().reference().value(), quote.offer().item(), 20,
                quote.offer().invoice(20), quote.offer().deliveryTicks(), ProcurementSelection.Departure.READY, Optional.of(f.town.id()));
        var current = new FrontierV3OwnedGroupTradePlanning.Input(before.geometry(), before.buyer(), before.destination(), before.stores(),
                before.finance(), before.manufacturing(), before.sellers(), 0, before.homes(), 0, List.of(selected));
        assertEquals(5, select.invoke(group, current, options), "accepted agreement must wake despite four unrelated routes and a running inspection");
        assertFalse(((java.util.concurrent.CompletableFuture<?>) field(inspection, "future")).isDone(), "the existing inspection must remain admitted");
        var slots = group.getClass().getDeclaredMethod("routeSlots", seed.getClass(), Set.class); slots.setAccessible(true);
        set(retained, "future", new java.util.concurrent.CompletableFuture<>()); set(retained, "retainedFinalization", true);
        assertEquals(4, slots.invoke(group, null, Set.of()), "finalizing a retained route acquires no new navigation grant");
        assertEquals(-1, select.invoke(group, current, options), "only one extra retained finalization may run at once");
        set(retained, "future", null); set(retained, "retainedFinalization", false); set(retained, "routeSlotRequired", true);
        assertEquals(-1, select.invoke(group, current, options), "a newly discovered route dependency must return to ordinary route admission");
    }
    @Test void computedRouteRequestsWaitForEnoughCapacityWithoutLosingTheAcceptedTurnOrStarvingDiscovery() throws Exception {
        var f = new Fixture(); var input = f.priceInput(100, 0);
        var group = new FrontierV3OwnedGroupTradePlanning(() -> {}, ignored -> {}); group.reconcile(input);
        var seed = ((List<?>) field(group, "tasks")).getFirst(); var choice = ((List<?>) field(seed, "candidates")).getFirst();
        var constructor = seed.getClass().getDeclaredConstructors()[0]; constructor.setAccessible(true);
        var tasks = new ArrayList<Object>(); for (int i = 0; i < 6; i++) tasks.add(constructor.newInstance(input, choice, i, null));
        for (int i = 0; i < 3; i++) set(tasks.get(i), "future", new java.util.concurrent.CompletableFuture<>());
        var ground = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 16, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor at) { return false; }
        };
        var from = SurfaceAnchor.at(1, 63, 1);
        var first = PedestrianRouteRequest.of(ground, from, SurfaceAnchor.at(2, 63, 1));
        var second = PedestrianRouteRequest.of(ground, from, SurfaceAnchor.at(3, 63, 1));
        var ordinary = new PedestrianRoutePlanning.Prepared<>(new PedestrianRoutePlanning.Observation<>(Optional.empty(), List.of(first)), Map.of());
        var accepted = new PedestrianRoutePlanning.Prepared<>(new PedestrianRoutePlanning.Observation<>(Optional.empty(), List.of(first, second)), Map.of());
        set(tasks.get(4), "pendingRouteAdmission", ordinary); set(tasks.get(5), "pendingRouteAdmission", accepted);
        set(group, "tasks", List.copyOf(tasks));
        var key = (PedestrianPreparationWaitIndex.Key) field(tasks.get(5), "key");
        var selected = new SourcingMarket.Selection(key.command().value(), "minecraft:wheat", 20, 20_000_000L, 100,
                ProcurementSelection.Departure.READY, Optional.of(f.town.id()));
        var current = new FrontierV3OwnedGroupTradePlanning.Input(input.geometry(), input.buyer(), input.destination(), input.stores(),
                input.finance(), input.manufacturing(), input.sellers(), 0, input.homes(), 0, List.of(selected));
        var next = group.getClass().getDeclaredMethod("pendingRouteIndex", FrontierV3OwnedGroupTradePlanning.Input.class); next.setAccessible(true);
        assertEquals(-1, next.invoke(group, current), "one freed slot must accumulate toward the accepted two-request bundle");
        var reserved = group.getClass().getDeclaredMethod("reservedRouteDemands"); reserved.setAccessible(true);
        assertEquals(2, ((Set<?>) reserved.invoke(group)).size(), "ordinary work cannot refill each single opening ahead of the queued bundle");
        assertSame(accepted, field(tasks.get(5), "pendingRouteAdmission"), "denied admission must retain the computed request envelope");
        set(tasks.get(0), "future", null);
        assertEquals(5, next.invoke(group, current), "the accepted order gets the next sufficient opening");
        var acknowledged = group.getClass().getDeclaredMethod("completePendingRoute", seed.getClass()); acknowledged.setAccessible(true);
        acknowledged.invoke(group, tasks.get(5));
        assertEquals(4, next.invoke(group, current), "ordinary discovery keeps the turn after the accepted bundle is handed off");
        assertSame(ordinary, field(tasks.get(4), "pendingRouteAdmission"));
        group.clear();
        assertNull(field(tasks.get(5), "pendingRouteAdmission"), "retirement releases the captured request without acquiring it");
    }
    @Test void unownedProvisionPlanningDoesNotSpendSatietyThatCanDisappearDuringApproval() throws Exception {
        var f = new Fixture(); var base = f.priceInput(100, 0); var h = base.homes().getFirst();
        var foodLot = new SubjectId("test:ready-journey-food");
        var ledger = h.stock().resources().issue(new ResourceLot(foodLot, f.town.id(), FoodCatalog.BREAD, 128, "actual ready food", List.of()),
                new CustodyAccount(new SubjectId("test:journey-food-store"), new ResourceCustody.Container(f.receiver), Map.of(foodLot, 128), Map.of()));
        var stock = new ResourceStockGenesis(f.town.id(), ledger, f.homeSeed.sources(), f.homeSeed.mobile(), f.homeSeed.personal()).initial(f.boot.worldId());
        var fedHome = new FrontierV3OwnedGroupTradePlanning.Home(h.transport(), h.economy(), stock, h.sources(), List.of(f.original), h.assets(),
                h.minimumProspectiveRation(), h.rationReplacement(), h.independentFoodSupply(), h.acceptedOperation(), h.replacementBasis());
        var fed = new FrontierV3OwnedGroupTradePlanning.Input(base.geometry(), base.buyer(), base.destination(), base.stores(), base.finance(),
                base.manufacturing(), base.sellers(), 0, List.of(fedHome), 0, List.of());
        var starving = new FrontierV3OwnedGroupTradePlanning.Participant(f.original.authority(), f.original.body(),
                Optional.of(new ResidentNutrition(ResidentNutritionStatus.STARVING, 0, 0, 0)));
        var hungryHome = new FrontierV3OwnedGroupTradePlanning.Home(h.transport(), h.economy(), stock, h.sources(), List.of(starving), h.assets(),
                h.minimumProspectiveRation(), h.rationReplacement(), h.independentFoodSupply(), h.acceptedOperation(), h.replacementBasis());
        var hungry = new FrontierV3OwnedGroupTradePlanning.Input(fed.geometry(), fed.buyer(), fed.destination(), fed.stores(), fed.finance(),
                fed.manufacturing(), fed.sellers(), 0, List.of(hungryHome), 0, List.of());
        var group = new FrontierV3OwnedGroupTradePlanning(() -> {}, ignored -> {}); group.reconcile(fed);
        var task = ((List<?>) field(group, "tasks")).getFirst();
        var choices = task.getClass().getDeclaredMethod("choices", FrontierV3OwnedGroupTradePlanning.Input.class); choices.setAccessible(true);
        var first = ((List<?>) choices.invoke(null, fed)).getFirst();
        var facts = task.getClass().getDeclaredMethod("provisioning", first.getClass()); facts.setAccessible(true);
        var before = facts.invoke(task, first); set(task, "input", hungry);
        var after = facts.invoke(task, ((List<?>) choices.invoke(null, hungry)).getFirst());
        @SuppressWarnings("unchecked") var firstCrew = (List<ExpeditionProvisioning.Member>) field(before, "roster");
        @SuppressWarnings("unchecked") var nextCrew = (List<ExpeditionProvisioning.Member>) field(after, "roster");
        var life = f.boot.ruleset().residentLife(); var food = life.foods().require(FoodCatalog.BREAD); var policy = f.boot.ruleset().expedition();
        var planned = ExpeditionProvisioning.plan(firstCrew, 1500, 1500, 0, 128, false, food, life, policy);
        var resumed = ExpeditionProvisioning.plan(nextCrew, 1500, 1500, 0, 128, false, food, life, policy);
        assertEquals(resumed.foodToLoad(), planned.foodToLoad(), "approval wait cannot change a dated shipment's food/transport budget merely by draining unowned satiety");
        assertEquals(resumed.transport(), planned.transport());
        assertTrue(f.original.nutrition().orElseThrow().satietyUnits() > starving.nutrition().orElseThrow().satietyUnits(),
                "the forecast must not alter actual nutrition to make the comparison pass");
    }
    @Test void readyAdviceIsWithdrawnWhenTheSameCrewNeedsMoreProvisions() throws Exception {
        var f = new Fixture(); var fed = f.input(List.of(f.original), f.homeStock);
        var starving = new FrontierV3OwnedGroupTradePlanning.Participant(f.original.authority(), f.original.body(),
                Optional.of(new ResidentNutrition(ResidentNutritionStatus.STARVING, 0, 0, 0)));
        var hungry = f.input(List.of(starving), f.homeStock); var quote = f.quote(ProcurementSelection.Departure.READY);
        assertTrue(quote.current(fed, 0));
        assertFalse(quote.current(hungry, 0), "historical READY with no food cannot authorize a now-hungry crew");
        var notified = new HashSet<SubjectId>(); var group = new FrontierV3OwnedGroupTradePlanning(() -> {}, notified::add);
        set(group, "currentInput", fed);
        var publish = group.getClass().getDeclaredMethod("price", FrontierV3OwnedGroupTradePlanning.Priced.class,
                FrontierV3OwnedGroupTradePlanning.Input.class, long.class); publish.setAccessible(true);
        publish.invoke(group, quote, fed, 0L);
        assertEquals(1, group.productionPublications(0).purchases().size()); notified.clear();
        publish.invoke(group, quote, hungry, 0L);
        assertTrue(group.productionPublications(0).purchases().isEmpty(), "failed replacement must revoke the old published ready offer");
        assertTrue(notified.contains(f.town.id()), "withdrawal must wake the consumer choosing another route/organizer");
    }
    @Test void publicationTermsReuseExpiresAndQualificationsReadTheCapturedInput() throws Exception {
        var f = new Fixture(); var fed = f.input(List.of(f.original), f.homeStock);
        var starving = new FrontierV3OwnedGroupTradePlanning.Participant(f.original.authority(), f.original.body(),
                Optional.of(new ResidentNutrition(ResidentNutritionStatus.STARVING, 0, 0, 0)));
        var hungry = f.input(List.of(starving), f.homeStock);
        var quote = f.quote(ProcurementSelection.Departure.READY);
        var group = new FrontierV3OwnedGroupTradePlanning(() -> {}, ignored -> {});
        set(group, "currentInput", fed);
        var publish = group.getClass().getDeclaredMethod("price", FrontierV3OwnedGroupTradePlanning.Priced.class,
                FrontierV3OwnedGroupTradePlanning.Input.class, long.class); publish.setAccessible(true);
        publish.invoke(group, quote, fed, 0L);
        var first = group.productionPublications(0); var repeat = group.productionPublications(0);
        assertEquals(1, group.publicationBuilds()); assertEquals(1, group.publicationReuses());
        assertEquals(first.purchases(), repeat.purchases());
        assertEquals(1, first.purchases().size());
        var key = new SettlementManufacturing.Market.QuoteKey(quote.offer().reference(), false);
        assertNotSame(first.qualifications().orElseThrow().get(key), repeat.qualifications().orElseThrow().get(key), "each read has its own captured qualification");
        assertTrue(first.qualifications().orElseThrow().get(key).get().quantity() > 0);
        assertTrue(group.productionPriceRevision(quote.offer().buyer(), 0) > 0);
        assertEquals(0, group.productionPriceRevision(new SubjectId("test:unrelated"), 0));
        set(group, "currentInput", hungry);
        var changed = group.productionPublications(0);
        assertEquals(first.purchases(), changed.purchases(), "advisory prices can survive while the crew changes");
        assertEquals(0, changed.qualifications().orElseThrow().get(key).get().quantity());
        assertTrue(first.qualifications().orElseThrow().get(key).get().quantity() > 0, "a retained reader still sees its own immutable snapshot");
        long expiry = quote.offer().expires();
        assertTrue(group.productionPublications(expiry).purchases().isEmpty(), "expiry without a price update must invalidate terms");
        assertEquals(0, group.productionPriceRevision(quote.offer().buyer(), expiry));
        assertTrue(group.productionPublications(expiry).qualifications().orElseThrow().containsKey(key), "old qualification keys last until the price entry is really removed");
        publish.invoke(group, quote, hungry, 0L);
        assertTrue(group.productionPublications(0).purchases().isEmpty());
        assertTrue(group.productionPublications(0).qualifications().orElseThrow().isEmpty());
        assertEquals(1, first.purchases().size(), "a previous reader is immutable");
        group.clearPricing();
        assertTrue(group.productionPublications(0).purchases().isEmpty());
        assertTrue(new FrontierV3OwnedGroupTradePlanning(() -> {}, ignored -> {}).productionPublications(0).purchases().isEmpty());
    }
    @Test void futurePurchaseSurvivesCrewReplacementButReadyDepartureCannotBorrowThatReplacement() {
        var f = new Fixture();
        var deferred = f.quote(ProcurementSelection.Departure.DEFERRED);
        assertTrue(deferred.current(f.input(List.of(f.original), f.homeStock), 0));
        assertTrue(deferred.current(f.input(List.of(f.replacement), f.homeStock), 0),
                "future provisioning belongs to a feasible trip, not its historical worker");
        assertFalse(deferred.current(f.input(List.of(), f.homeStock), 0));
        var ready = f.quote(ProcurementSelection.Departure.READY);
        assertTrue(ready.current(f.input(List.of(f.original), f.homeStock), 0));
        assertFalse(ready.current(f.input(List.of(f.replacement), f.homeStock), 0),
                "actual supplies and departure still require the exact prepared participants");
    }
    @Test void replacementMustHaveRoomForBothProvisionsAndCargo() {
        var f = new Fixture();
        var ledger = f.homeStock.resources();
        for (int slot = 0; slot < 7; slot++) {
            var lot = new SubjectId("test:occupied-lot-" + slot); var account = new SubjectId("test:occupied-account-" + slot);
            ledger = ledger.issue(new ResourceLot(lot, f.town.id(), "minecraft:stone", 1,
                    "test:carried", List.of()), new CustodyAccount(account, new ResourceCustody.Actor(f.replacement.authority().owner().subject()),
                    Map.of(lot, 1), Map.of(), Optional.of(new ActorItemSlot.Pocket(slot))));
        }
        var full = new ResourceStockGenesis(f.town.id(), ledger, f.homeSeed.sources(), f.homeSeed.mobile(), f.homeSeed.personal()).initial(f.boot.worldId());
        var hungry = new FrontierV3OwnedGroupTradePlanning.Participant(f.replacement.authority(), f.replacement.body(),
                Optional.of(new ResidentNutrition(ResidentNutritionStatus.STARVING, 0, 0, 0)));
        var quote = f.quote(ProcurementSelection.Departure.DEFERRED);
        assertTrue(quote.current(f.input(List.of(hungry), f.homeStock), 0));
        assertFalse(quote.current(f.input(List.of(hungry), full), 0), "the last pocket is for food, not cargo");
    }
    @Test void changedBodyEnvelopeRequiresAnotherRouteBeforeTheQuoteCanBeReused() {
        var f = new Fixture(); var old = f.replacement;
        var wide = new UnitNavigationProfile(1_000_000, 1_950_000, 1, 1, Set.of(TraversalCapability.PEDESTRIAN), true);
        var replacement = new FrontierV3OwnedGroupTradePlanning.Participant(old.authority(),
                new ActorActuationFacts(f.boot.worldId(), old.authority().owner().subject(),
                        ActorLocation.standingOn(new SurfaceAnchor(f.town.anchor()), ActorKind.RESIDENT, wide),
                        Optional.empty(), Optional.empty(), false), old.nutrition());
        assertFalse(f.quote(ProcurementSelection.Departure.DEFERRED).current(f.input(List.of(replacement), f.homeStock), 0));
        var ranked = f.input(List.of(replacement, f.original), f.homeStock); var h = ranked.homes().getFirst();
        var oldQuote = f.quote(ProcurementSelection.Departure.DEFERRED);
        var accepted = oldQuote.offer().requiring(new TradeMarketPricing.Requirements(Optional.empty(),
                Map.of(f.original.authority().owner().subject(), 100L)));
        var home = new FrontierV3OwnedGroupTradePlanning.Home(h.transport(), h.economy(), h.stock(), h.sources(), h.people(),
                h.assets(), h.minimumProspectiveRation(), h.rationReplacement(), h.independentFoodSupply(), Optional.of(accepted), h.replacementBasis());
        var current = new FrontierV3OwnedGroupTradePlanning.Input(ranked.geometry(), ranked.buyer(), ranked.destination(), ranked.stores(),
                ranked.finance(), ranked.manufacturing(), ranked.sellers(), 0, List.of(home), 0, List.of());
        assertTrue(oldQuote.current(current, 0), "a different first-ranked worker cannot hide the still-available approved crew");
    }
    @Test void physicalPriceAdviceDoesNotWaitForACounterfactualOrAuthorizeItsOwnPurchase() throws Exception {
        for (int scenario = 0; scenario < 5; scenario++) {
            boolean expensive = scenario == 1 || scenario == 2, hungry = scenario == 2 || scenario == 3;
            boolean foodShortage = hungry || scenario == 4;
            var f = new Fixture();
            var stock = foodShortage ? new ResourceStockGenesis(f.town.id(), FungibleResourceLedger.empty(),
                    f.homeSeed.sources(), f.homeSeed.mobile(), f.homeSeed.personal()).initial(f.boot.worldId()) : f.homeStock;
            var worker = hungry ? new FrontierV3OwnedGroupTradePlanning.Participant(f.original.authority(), f.original.body(),
                    Optional.of(new ResidentNutrition(ResidentNutritionStatus.STARVING, 0, 0, 0))) : f.original;
            var initial = f.input(scenario == 4 ? List.of(worker, f.replacement) : List.of(worker), stock);
            var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(f.boot.worldId(),
                    CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, f.town.id()), ResidentWorkPermissions.none());
            var manufacturing = new SettlementManufacturing.Input(f.boot, f.town.id(), stock,
                    List.of(), List.of(), null, List.of(), List.of(), null, economy, null,
                    Optional.empty(), Optional.empty(), Optional.empty(), 0, Map.of());
            var finance = new FinanceOwnerState(new CanonicalOwnerId(f.boot.worldId(), CanonicalOwnerId.Kind.FINANCE,
                    new SubjectId("world:finance")), 0, EconomicLedger.bootstrap(f.boot), Map.of());
            var price = expensive ? finance.ledger().availableToReserve(f.town.id()).plus(FixedScalar.whole(1)) : f.ask.limit();
            var seller = f.seller.quoted(f.seller.participant(), List.of(new GoodsParticipantPolicy.Intent(
                    "minecraft:wheat", GoodsTradeOrder.Side.SELL, 20, price)), 1000);
            var input = new FrontierV3OwnedGroupTradePlanning.Input(f.geometry, f.buyer, stock, f.stores,
                    finance, manufacturing, List.of(new FrontierV3OwnedTrade.Seller(seller, f.sellerStock, f.sources, Map.of(), List.of())),
                    0, initial.homes(), 0, List.of());
            var group = new FrontierV3OwnedGroupTradePlanning(() -> {}, ignored -> {});
            group.reconcile(input);
            var task = ((List<?>) field(group, "tasks")).getFirst();
            var choice = ((List<?>) field(task, "candidates")).getFirst();
            var pickup = f.sources.get(f.pickup).container().storage().orElseThrow().endpoint();
            var receiver = f.stores.get(f.receiver).container().storage().orElseThrow().endpoint();
            set(task, "pickup", pickup); set(task, "sourceAccount", f.account);
            var prepare = Arrays.stream(task.getClass().getDeclaredMethods()).filter(m -> m.getName().equals("prepare")).findFirst().orElseThrow();
            prepare.setAccessible(true);
            // Road/contact preparation already succeeded. This boundary must publish
            // the real merchandise even while the buyer has no production assessment.
            // Long enough to need carried food even with today's full satiety.
            long leg = scenario == 4 ? 2_000L : 0L;
            var job = (Optional<?>) prepare.invoke(task, choice, new SurfaceAnchor(f.town.anchor()), receiver, leg, leg);
            var advice = (FrontierV3OwnedGroupTradePlanning.Priced) field(task, "advice");
            assertNotNull(advice);
            assertEquals(foodShortage ? ProcurementSelection.Departure.DEFERRED : ProcurementSelection.Departure.READY, advice.offer().departure());
            assertTrue(advice.offer().preparation().isEmpty(), "unfunded advice cannot authorize spending on rations");
            assertEquals(20, advice.offer().quantity());
            assertTrue(advice.current(input, 0));
            assertTrue(job.isEmpty(), "a physical quote cannot choose its own purchase or reserve money");
            assertEquals(foodShortage ? "PROVISIONING_FOOD_STOCK" : expensive ? "NO_FUNDED_CARGO_LOT" : "WAITING_PRODUCTION_PORTFOLIO", field(task, "lastRefusal"));
            assertEquals(false, ((Map<?, ?>) field(task, "valuation")).get("counterfactualRequired"));
            if (scenario == 4) {
                assertEquals("UNOWNED_DEPARTURE_ENVELOPE", ((Map<?, ?>) field(task, "provisionObservation")).get("basis"));
                var starving = new FrontierV3OwnedGroupTradePlanning.Participant(f.replacement.authority(), f.replacement.body(),
                        Optional.of(new ResidentNutrition(ResidentNutritionStatus.STARVING, 0, 0, 0)));
                var laterHome = new FrontierV3OwnedGroupTradePlanning.Home(initial.homes().getFirst().transport(), economy, stock, f.stores,
                        List.of(starving), Map.of(), false, FixedScalar.whole(4), IndependentFoodSupply.EMPTY);
                var later = new FrontierV3OwnedGroupTradePlanning.Input(input.geometry(), input.buyer(), stock, input.stores(), input.finance(),
                        input.manufacturing(), input.sellers(), 0, List.of(laterHome), 0, List.of());
                assertTrue(advice.current(later, 0), "food prepared for an unfunded departure must still cover a hungry replacement from the captured pool");
                assertTrue(advice.offer().requirements().consumption().orElseThrow().quantity() > 0);
            }
            if (scenario == 0) {
                var h = input.homes().getFirst();
                var approvedHome = new FrontierV3OwnedGroupTradePlanning.Home(h.transport(), h.economy(), h.stock(), h.sources(), h.people(),
                        h.assets(), h.minimumProspectiveRation(), h.rationReplacement(), h.independentFoodSupply(), Optional.of(advice.offer()), h.replacementBasis());
                for (long nextPrice : List.of(FixedScalar.whole(2).raw(), advice.offer().goods().raw() / 2)) {
                    var repricedSeller = seller.quoted(seller.participant(), List.of(new GoodsParticipantPolicy.Intent("minecraft:wheat",
                            GoodsTradeOrder.Side.SELL, 20, new FixedScalar(nextPrice))), 1000);
                    var repricedInput = new FrontierV3OwnedGroupTradePlanning.Input(input.geometry(), input.buyer(), input.destination(), input.stores(),
                            input.finance(), input.manufacturing(), List.of(new FrontierV3OwnedTrade.Seller(repricedSeller, f.sellerStock, f.sources, Map.of(), List.of())),
                            0, List.of(approvedHome), 0, List.of());
                    var choices = task.getClass().getDeclaredMethod("choices", FrontierV3OwnedGroupTradePlanning.Input.class); choices.setAccessible(true);
                    var freshChoice = ((List<?>) choices.invoke(null, repricedInput)).getFirst();
                    set(task, "input", repricedInput);
                    prepare.invoke(task, freshChoice, new SurfaceAnchor(f.town.anchor()), receiver, 0L, 0L);
                    var refreshed = (FrontierV3OwnedGroupTradePlanning.Priced) field(task, "advice");
                    assertEquals(new FixedScalar(nextPrice), refreshed.offer().goods());
                    assertEquals(nextPrice < advice.offer().goods().raw(), refreshed.offer().organizerApproved(),
                            "only a cheaper own collection retains the previously approved physical and labour terms");
                }
            }
        }
    }

    @Test void finitePriceCompletesWhileIngredientsAndPublishedPricesChangeWithoutAuthorizingDeparture() throws Exception {
        var f=new Fixture();var input=f.priceInput(100,0);
        var group=new FrontierV3OwnedGroupTradePlanning(()->{},ignored->{});group.reconcile(input);
        var task=((List<?>)field(group,"tasks")).getFirst();
        var pickup=f.sources.get(f.pickup).container().storage().orElseThrow().endpoint();
        var receiver=f.stores.get(f.receiver).container().storage().orElseThrow().endpoint();
        set(task,"pickup",pickup);set(task,"sourceAccount",f.account);
        var prepare=Arrays.stream(task.getClass().getDeclaredMethods()).filter(m->m.getName().equals("prepare")).findFirst().orElseThrow();prepare.setAccessible(true);
        var choices=task.getClass().getDeclaredMethod("choices",FrontierV3OwnedGroupTradePlanning.Input.class);choices.setAccessible(true);
        FrontierV3OwnedGroupTradePlanning.Priced advice=null;
        for(int visit=0;visit<100 && advice==null;visit++) {
            input=f.priceInput(100+visit,visit);set(task,"input",input);
            var choice=((List<?>)choices.invoke(null,input)).getFirst();
            try { prepare.invoke(task,choice,new SurfaceAnchor(f.town.anchor()),receiver,0L,0L); }
            catch(java.lang.reflect.InvocationTargetException failure) {
                if(!failure.getCause().getClass().getSimpleName().equals("EconomicYield")) throw failure;
            }
            advice=(FrontierV3OwnedGroupTradePlanning.Priced)field(task,"advice");
        }
        assertNotNull(advice,"ordinary ingredient changes must not restart a finite price forever");
        var quote=advice.rationQuote().orElseThrow();
        assertTrue(quote.quote().quantity()>0);assertEquals(3L*quote.quote().quantity(),advice.offer().delivery().resourceExpense().raw());
        assertEquals(0,quote.asOfTick());assertEquals(1000,quote.validUntilTick());
        assertTrue(advice.offer().atTick()>=quote.asOfTick());assertEquals(quote.validUntilTick(),advice.offer().expires());
        assertTrue(advice.current(f.priceInput(500,20),20),"a dated finite price does not depend on the scalar fallback changing");
        assertFalse(advice.current(f.priceInput(500,1000),1000),"renewed party quotes cannot extend this captured price");
        assertEquals(ProcurementSelection.Departure.DEFERRED,advice.offer().departure());
        assertTrue(advice.offer().preparation().isEmpty(),"a price cannot commission its own provisions");
        var oldQuantity=quote.quote().quantity();
        var life=f.boot.ruleset().residentLife();var policy=f.boot.ruleset().expedition();
        var member=new ExpeditionProvisioning.Member(f.original.authority().owner().subject(),0,
                f.original.authority().profile().orElseThrow().characteristics().effectiveMetabolismPermille(22),0,0);
        long changedEdges=1;
        while(ExpeditionProvisioning.plan(List.of(member),changedEdges,0,0,Integer.MAX_VALUE,false,
                life.foods().require(FoodCatalog.BREAD),life,policy).foodItems()<=oldQuantity)
            changedEdges=Math.multiplyExact(changedEdges,2);
        assertTrue(ExpeditionProvisioning.plan(List.of(member),changedEdges,0,0,Integer.MAX_VALUE,false,
                life.foods().require(FoodCatalog.BREAD),life,policy).feasible(),"the changed trip must fit the real walking carrier");
        advice=null;
        for(int visit=0;visit<100 && advice==null;visit++) {
            input=f.priceInput(500+visit,22+visit);set(task,"input",input);set(task,"advice",null);
            var choice=((List<?>)choices.invoke(null,input)).getFirst();
            try { prepare.invoke(task,choice,new SurfaceAnchor(f.town.anchor()),receiver,changedEdges,0L); }
            catch(java.lang.reflect.InvocationTargetException failure) {
                if(!failure.getCause().getClass().getSimpleName().equals("EconomicYield")) throw failure;
            }
            advice=(FrontierV3OwnedGroupTradePlanning.Priced)field(task,"advice");
        }
        assertNotNull(advice,String.valueOf(field(task,"lastRefusal")));
        var changed=advice.rationQuote().orElseThrow();
        assertTrue(changed.quote().quantity()>oldQuantity,"a longer trip cannot reuse the smaller priced ration lot");
        assertEquals(3L*changed.quote().quantity(),advice.offer().delivery().resourceExpense().raw());
        assertEquals(22,changed.asOfTick());
    }

    @Test void anAcceptedDatedQuoteSurvivesAWorkCalendarBoundaryWithoutChangingItsCrewOrSupplies() throws Exception {
        var f = new Fixture(); long firstTick = f.boot.ruleset().residentLife().workTicks() - 1L;
        var input = f.priceInput(100, firstTick);
        var group = new FrontierV3OwnedGroupTradePlanning(() -> {}, ignored -> {}); group.reconcile(input);
        var task = ((List<?>) field(group, "tasks")).getFirst();
        var receiver = f.stores.get(f.receiver).container().storage().orElseThrow().endpoint();
        set(task, "pickup", f.sources.get(f.pickup).container().storage().orElseThrow().endpoint()); set(task, "sourceAccount", f.account);
        var prepare = Arrays.stream(task.getClass().getDeclaredMethods()).filter(m -> m.getName().equals("prepare")).findFirst().orElseThrow(); prepare.setAccessible(true);
        var choices = task.getClass().getDeclaredMethod("choices", FrontierV3OwnedGroupTradePlanning.Input.class); choices.setAccessible(true);
        var choice = ((List<?>) choices.invoke(null, input)).getFirst();
        for (int visit = 0; visit < 100 && field(task, "advice") == null; visit++) {
            try { prepare.invoke(task, choice, new SurfaceAnchor(f.town.anchor()), receiver, 0L, 0L); }
            catch (java.lang.reflect.InvocationTargetException failure) {
                if (!failure.getCause().getClass().getSimpleName().equals("EconomicYield")) throw failure;
            }
        }
        var first = (FrontierV3OwnedGroupTradePlanning.Priced) field(task, "advice"); assertNotNull(first);
        var h = input.homes().getFirst();
        var approved = new FrontierV3OwnedGroupTradePlanning.Home(h.transport(), h.economy(), h.stock(), h.sources(), h.people(),
                h.assets(), h.minimumProspectiveRation(), h.rationReplacement(), h.independentFoodSupply(), Optional.of(first.offer()), h.replacementBasis());
        var later = new FrontierV3OwnedGroupTradePlanning.Input(input.geometry(), input.buyer(), input.destination(), input.stores(), input.finance(),
                input.manufacturing(), input.sellers(), firstTick + 1, List.of(approved), input.expectedProceeds(), input.selections());
        set(task, "input", later);
        prepare.invoke(task, ((List<?>) choices.invoke(null, later)).getFirst(), new SurfaceAnchor(f.town.anchor()), receiver, 0L, 0L);
        var refreshed = (FrontierV3OwnedGroupTradePlanning.Priced) field(task, "advice");
        assertEquals(first.offer().requirements(), refreshed.offer().requirements());
        assertEquals(first.offer().delivery(), refreshed.offer().delivery(), "one dated quote cannot acquire a different labour price during owner handoff");
        assertTrue(refreshed.offer().organizerApproved(), "a pure clock change cannot revoke the unchanged accepted quotation");
        assertEquals(first.offer().expires(), refreshed.offer().expires(), "calendar stability cannot renew its lease");
        var a = first.offer();
        var otherItem = new TradeMarketPricing.Offer(a.reference(), a.buyer(), a.seller(), a.organizer(), "minecraft:coal", a.quantity(),
                a.goods(), a.delivery(), a.collection(), a.deliveryTicks(), a.atTick(), a.expires(), a.departure(), a.preparation(), a.requirements(), true);
        var wrongScope = new FrontierV3OwnedGroupTradePlanning.Home(h.transport(), h.economy(), h.stock(), h.sources(), h.people(),
                h.assets(), h.minimumProspectiveRation(), h.rationReplacement(), h.independentFoodSupply(), Optional.of(otherItem), h.replacementBasis());
        var changed = new FrontierV3OwnedGroupTradePlanning.Input(later.geometry(), later.buyer(), later.destination(), later.stores(), later.finance(),
                later.manufacturing(), later.sellers(), later.tick(), List.of(wrongScope), 0, List.of());
        set(task, "input", changed);
        prepare.invoke(task, ((List<?>) choices.invoke(null, changed)).getFirst(), new SurfaceAnchor(f.town.anchor()), receiver, 0L, 0L);
        assertFalse(((FrontierV3OwnedGroupTradePlanning.Priced) field(task, "advice")).offer().organizerApproved(),
                "a reused candidate address cannot approve another commodity with otherwise identical terms");
    }

    @Test void aFallingPublicAskCannotWithdrawAnUnexpiredSupplierApprovedShipment() {
        var f = new Fixture(); var base = f.quote(ProcurementSelection.Departure.READY).offer();
        var approved = new TradeMarketPricing.Offer(base.reference(), base.buyer(), base.seller(), base.seller(), base.item(),
                20, FixedScalar.whole(10), base.delivery(), false, 100, 0, 500);
        var current = new TradeMarketPricing.Offer(approved.reference(), approved.buyer(), approved.seller(), approved.organizer(), approved.item(),
                20, FixedScalar.whole(8), approved.delivery(), false, 100, 20, 1000);
        var firm = FrontierV3OwnedGroupTradePlanning.honorAcceptedGoodsPrice(Optional.of(approved), current, 20);
        assertEquals(approved.invoice(20), firm.invoice(20), "the buyer must compare and fund the supplier's actual accepted invoice");
        assertFalse(FrontierV3OwnedGroupTradePlanning.honorAcceptedGoodsPrice(Optional.of(approved), current.lot(7).organizationApproved(false), 20).organizerApproved(),
                "a smaller shipment cannot borrow the economics of the approved twenty-unit trip");
        assertEquals(500, firm.expires(), "republication cannot extend the supplier consent");
        assertTrue(firm.organizerApproved());
        assertEquals(7, FrontierV3OwnedGroupTradePlanning.honorAcceptedGoodsPrice(Optional.of(approved.lot(7)), current, 20).quantity(),
                "a refreshed physical ceiling cannot exceed the supplier-approved finite lot");
        assertEquals(current, FrontierV3OwnedGroupTradePlanning.honorAcceptedGoodsPrice(Optional.of(approved), current, 500),
                "expired consent cannot hold an old price");
        var raised = new TradeMarketPricing.Offer(current.reference(), current.buyer(), current.seller(), current.organizer(), current.item(),
                20, FixedScalar.whole(11), current.delivery(), false, 100, 20, 1000);
        assertEquals(raised, FrontierV3OwnedGroupTradePlanning.honorAcceptedGoodsPrice(Optional.of(approved), raised, 20));
        var costly = new TradeMarketPricing.Offer(current.reference(), current.buyer(), current.seller(), current.organizer(), current.item(),
                20, current.goods(), new DeliveryCost(FixedScalar.whole(1), 101), false, 100, 20, 1000);
        assertEquals(costly, FrontierV3OwnedGroupTradePlanning.honorAcceptedGoodsPrice(Optional.of(approved), costly, 20),
                "a changed trip expense still requires economic reassessment");
    }
    @Test void stockAdmissionAndRevocationWakeTheSameWaitingProvisionedOperation() throws Exception {
        var f = new Fixture(); var before = f.priceInput(100, 0); var h = before.homes().getFirst();
        var quote = f.quote(ProcurementSelection.Departure.READY);
        var use = new ResourceConsumptionCommitment(new SubjectId("test:trip"), quote.offer().reference(), h.transport().owner(),
                FoodCatalog.BREAD, 4, Set.of(new ResourceCustody.Container(f.receiver)), ClaimPurpose.GOODS_TRADE);
        var offer = quote.offer().requiring(new TradeMarketPricing.Requirements(Optional.of(use), Map.of()));
        var priced = new FrontierV3OwnedGroupTradePlanning.Priced(offer, before.sellers().getFirst().trade().intents().getFirst(), quote.bid(), quote.crew(), quote.asset(), quote.account(),
                quote.receiver(), quote.supplies(), quote.buyerSequence(), quote.prospective(), quote.pickup(), quote.potentialPreparation(),
                quote.profile(), quote.outbound(), quote.returning(), quote.requiredByTick(), quote.rationReplacement(), quote.rationQuote());
        var group = new FrontierV3OwnedGroupTradePlanning(() -> {}, ignored -> {}); group.reconcile(before);
        var task = ((List<?>) field(group, "tasks")).getFirst(); var option = ((List<?>) field(task, "candidates")).getFirst();
        var waitType = Arrays.stream(group.getClass().getDeclaredClasses()).filter(t -> t.getSimpleName().equals("CommercialWait")).findFirst().orElseThrow();
        var captured = waitType.getDeclaredMethod("captured", FrontierV3OwnedGroupTradePlanning.Priced.class, FrontierV3OwnedGroupTradePlanning.Input.class);
        captured.setAccessible(true);
        var waiting = waitType.getDeclaredMethod("stillWaiting", option.getClass(), FrontierV3OwnedGroupTradePlanning.Input.class); waiting.setAccessible(true);
        var sleep = captured.invoke(null, priced, before);
        assertEquals(true, waiting.invoke(sleep, option, before));
        var owner = before.manufacturing().economy().owner();
        var plan = new SettlementProductionPlan(owner, 1, Set.of(), Set.of(), List.of(), Map.of(), List.of(),
                new SupplyPlanner.Plan(Map.of()), Map.of(), List.of(), List.of(use), List.of());
        var admitted = h.stock().apply(new ResourceAllocationChanged(h.stock().owner(),
                new OwnerOperationId(owner, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan));
        var changedHome = new FrontierV3OwnedGroupTradePlanning.Home(h.transport(), h.economy(), admitted, h.sources(), h.people(), h.assets(),
                h.minimumProspectiveRation(), h.rationReplacement(), h.independentFoodSupply(), h.acceptedOperation(), h.replacementBasis());
        var after = new FrontierV3OwnedGroupTradePlanning.Input(before.geometry(), before.buyer(), before.destination(), before.stores(), before.finance(),
                before.manufacturing(), before.sellers(), 0, List.of(changedHome), 0, before.selections());
        var choices = task.getClass().getDeclaredMethod("choices", FrontierV3OwnedGroupTradePlanning.Input.class); choices.setAccessible(true);
        var changedOption = ((List<?>) choices.invoke(null, after)).getFirst();
        assertEquals(false, waiting.invoke(sleep, changedOption, after), "stock owner's admission must wake without any price or buyer change");
        var fundedSleep = captured.invoke(null, priced, after);
        assertEquals(true, waiting.invoke(fundedSleep, changedOption, after));
        assertEquals(false, waiting.invoke(fundedSleep, option, before), "revocation must also invalidate the retained wait");
    }

    private static Object field(Object target, String name) throws Exception {
        var field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target);
    }
    private static void set(Object target, String name, Object value) throws Exception {
        var field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    private static final class Fixture {
        final FrontierBootstrap boot = FrontierBootstrapper.create(new WorldId("test:deferred-crew"), 140,
                FrontierRulesets.installed("frontier-v3-clinical-care-r35"));
        final FrontierWorldState geometry = FrontierWorldState.initial(boot);
        final Settlement town = boot.settlements().getFirst();
        final Settlement neighbour = boot.settlements().get(1);
        final CanonicalOwnerId transport = new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRANSPORT, town.id());
        final ResourceStockGenesis homeSeed = FrontierV3InitialResources.from(boot, geometry.inventory()).stock().stream().filter(v -> v.settlement().equals(town.id())).findFirst().orElseThrow();
        final ResourceStockGenesis sellerSeed = FrontierV3InitialResources.from(boot, geometry.inventory()).stock().stream().filter(v -> v.settlement().equals(neighbour.id())).findFirst().orElseThrow();
        final ResourceStockState homeStock = homeSeed.initial(boot.worldId());
        final Map<SubjectId, ResourceStockGenesis.Source> stores = index(homeSeed), sources = index(sellerSeed);
        final SubjectId account = new SubjectId("test:merchandise"), lot = new SubjectId("test:grain");
        final SubjectId receiver = stores.values().stream().filter(v->ResourceStorageSelection.permits(v.container(),town.id(),"minecraft:wheat",
                Set.of(ResourceStorageRole.WAREHOUSE,ResourceStorageRole.LOCAL_BUFFER))).map(v->v.container().id()).sorted().findFirst().orElseThrow();
        final SubjectId pickup = sellerSeed.sources().stream().filter(v->ResourceStorageSelection.permitsWithdrawal(v.container(),neighbour.id(),
                Set.of(ResourceStorageRole.WAREHOUSE,ResourceStorageRole.LOCAL_BUFFER))).map(v->v.container().id()).sorted().findFirst().orElseThrow();
        final ResourceStockState sellerStock = new ResourceStockGenesis(neighbour.id(), sellerSeed.resources().issue(
                new ResourceLot(lot, neighbour.id(), "minecraft:wheat", 20, "test:merchandise", List.of()),
                new CustodyAccount(account, new ResourceCustody.Container(pickup), Map.of(lot, 20), Map.of())),
                sellerSeed.sources(), sellerSeed.mobile(), sellerSeed.personal()).initial(boot.worldId());
        final GoodsParticipantPolicy.Intent bid = new GoodsParticipantPolicy.Intent("minecraft:wheat", GoodsTradeOrder.Side.BUY, 20, FixedScalar.whole(10));
        final GoodsParticipantPolicy.Intent ask = new GoodsParticipantPolicy.Intent("minecraft:wheat", GoodsTradeOrder.Side.SELL, 20, FixedScalar.whole(1));
        final Map<SubjectId, GoodsParticipant> participants = GoodsParticipantDeclarations.initial(boot).participants();
        final TradeOwnerState buyer = TradeOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, town.id()), Set.of(town.residents().getFirst().id()),
            participants.get(town.id())).quoted(participants.get(town.id()), List.of(bid), 1000);
        final TradeOwnerState seller = TradeOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, neighbour.id()), Set.of(neighbour.residents().getFirst().id()),
            participants.get(neighbour.id())).quoted(participants.get(neighbour.id()), List.of(ask), 1000);
        final FrontierV3OwnedGroupTradePlanning.Participant original = person(town.residents().getFirst().id()), replacement = person(town.residents().get(1).id());
        FrontierV3OwnedGroupTradePlanning.Participant person(SubjectId id) {
            var authority = ResidentAuthorityState.vacant(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, id), Map.of(transport, Set.of(ActorActivityKind.TRADE_TRANSPORT)))
                    .withInitialProfile(OwnedActorDeclaration.of(boot).get(id).profile().orElseThrow());
            return new FrontierV3OwnedGroupTradePlanning.Participant(authority,
                    new ActorActuationFacts(boot.worldId(), id, ActorLocation.standingOn(new SurfaceAnchor(town.anchor()), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), Optional.empty(), Optional.empty(), false),
                        Optional.of(ResidentNutrition.nourishedAtTick(0)));
        }
        FrontierV3OwnedGroupTradePlanning.Input input(List<FrontierV3OwnedGroupTradePlanning.Participant> people, ResourceStockState stock) {
            var home = new FrontierV3OwnedGroupTradePlanning.Home(TransportOwnerState.fresh(transport, Set.of(original.authority().owner().subject(), replacement.authority().owner().subject()), Map.of()), null, stock, stores,
                people, Map.of(), false, FixedScalar.whole(4), IndependentFoodSupply.EMPTY);
            return new FrontierV3OwnedGroupTradePlanning.Input(geometry, buyer, stock, stores, null, null, List.of(new FrontierV3OwnedTrade.Seller(seller, sellerStock, sources, Map.of(), List.of())), 0, List.of(home), 0, List.of());
        }
        FrontierV3OwnedGroupTradePlanning.Input priceInput(long grain,long tick) {
            var stock=new ResourceStockGenesis(town.id(),FungibleResourceLedger.empty(),homeSeed.sources(),homeSeed.mobile(),homeSeed.personal()).initial(boot.worldId());
            var economy=SettlementEconomyState.fresh(new CanonicalOwnerId(boot.worldId(),CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY,town.id()),ResidentWorkPermissions.none());
            var manufacturing=new SettlementManufacturing.Input(boot,town.id(),stock,List.of(),List.of(),null,List.of(),List.of(),null,economy,null,Optional.empty(),Optional.empty(),Optional.empty(),tick,Map.of());
            var finance=new FinanceOwnerState(new CanonicalOwnerId(boot.worldId(),CanonicalOwnerId.Kind.FINANCE,new SubjectId("world:finance")),0,EconomicLedger.bootstrap(boot),Map.of());
            var hungry=new FrontierV3OwnedGroupTradePlanning.Participant(original.authority(),original.body(),Optional.of(new ResidentNutrition(ResidentNutritionStatus.STARVING,0,0,0)));
            var bake=new SupplyPlanner.Process("bake","minecraft:bread",1,Map.of("minecraft:wheat",1),0,Map.of(),0,1,1,100,1,Map.of("worker",1000L));
            var basis=new ProductionBatchValuation.Basis(List.of(bake),Map.of("minecraft:wheat",grain,"minecraft:bread",0L),Map.of("minecraft:wheat",2L,"minecraft:bread",100L),Map.of("worker",1000L),1000,new
                ProductionChainAllocation.Costing(1,Map.of()));
            var home=new FrontierV3OwnedGroupTradePlanning.Home(TransportOwnerState.fresh(transport,Set.of(original.authority().owner().subject()),Map.of()),economy,stock,stores,List.of(hungry),Map.of(),false,
                FixedScalar.whole(4+tick),IndependentFoodSupply.EMPTY,Optional.empty(),grain%2==0?Optional.of(basis):Optional.empty());
            var expensive=seller.quoted(seller.participant(),List.of(new GoodsParticipantPolicy.Intent("minecraft:wheat",GoodsTradeOrder.Side.SELL,20,FixedScalar.whole(101))),1000+tick);
            var currentBuyer=buyer.quoted(buyer.participant(),buyer.intents(),1000+tick);
            return new FrontierV3OwnedGroupTradePlanning.Input(geometry,currentBuyer,stock,stores,finance,manufacturing,List.of(new FrontierV3OwnedTrade.Seller(expensive,sellerStock,sources,Map.of(),List.of())),tick,List.of(home),0,List.of());
        }
        FrontierV3OwnedGroupTradePlanning.Priced quote(ProcurementSelection.Departure departure) {
            var offer = new TradeMarketPricing.Offer(new SubjectId("test:quote"), town.id(), neighbour.id(), town.id(), "minecraft:wheat", 20, ask.limit(), new DeliveryCost(FixedScalar.ZERO, 100), true, 100, 0, 1000, departure);
            return new FrontierV3OwnedGroupTradePlanning.Priced(offer, ask, bid, List.of(original.authority().owner().subject()), Optional.empty(), account, receiver, List.of(), buyer.sequence(), false, pickup, Optional.empty(),
                UnitNavigationProfile.VILLAGER, 100, 100, Long.MAX_VALUE, FixedScalar.whole(4),Optional.empty());
        }
        static Map<SubjectId, ResourceStockGenesis.Source> index(ResourceStockGenesis seed) {
            var out = new HashMap<SubjectId, ResourceStockGenesis.Source>(); for (var source : seed.sources()) out.put(source.container().id(), source); return Map.copyOf(out);
        }
    }
}
