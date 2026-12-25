package io.farfrontier.palemirror.frontier.v3.model.supply;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class EconomicSourcingTest {
    private static final SupplyPolicy POLICY = new SupplyPolicy(1000, 1, 64, 100, 500, false);
    private static SupplyPlanner.Stock stock(long held, long target) {
        return new SupplyPlanner.Stock(held, 0, 0, target, 0, 0, 100, POLICY);
    }
    private static SupplyPlanner.Process process(String id, String product, Map<String, Integer> inputs) {
        return new SupplyPlanner.Process(id, product, 1, inputs, 0, Map.of(), 0, 10, 1, 100, 10);
    }
    private static SourcingMarket.Offer offer(String id, String item, long count, long price) {
        return new SourcingMarket.Offer(id, item, count, price, price, 20, 0);
    }
    @Test void exhaustedEssentialStockCanRecoverFromFundedLateGoodsWithoutPhantomLocalBacking() {
        var essential = new SupplyPolicy(1000, 1, 64, 100, 500, true);
        var food = new SupplyPlanner.Stock(0, 0, 0, 4, 0, 1, 100, essential);
        var facts = Map.of("food", food, "input", stock(0, 0));
        var own = process("unbacked", "food", Map.of("input", 1));
        var quote = new SourcingMarket.Offer("late", "food", 3, 5, 5, 20, 3, 3);
        var plan = new SupplyPlanner().plan(facts, List.of(own), List.of(),
                new SourcingMarket(13, 100, Map.of("unbacked", 1L), List.of(quote)));
        assertEquals(2L, plan.preferredPurchaseQuantities().getOrDefault("food", 0L),
                "a cheap but unfunded local restart cannot forbid the sole real recovery supplier");
        assertEquals(13L, plan.preferredPurchaseSpending().get("food"), "fixed freight and the funded quantity share one budget");
        assertEquals(0, plan.require("food").production());
        assertEquals(0, plan.require("food").deadlineTicks(), "late advice cannot move the unmet deadline");
        assertEquals(0, food.incoming(), "a prospective recovery purchase is not incoming stock");
    }
    @Test void lateRecoveryAdviceCannotDisplaceTheQuantityBackedByTimelyLocalInputs() {
        var essential = new SupplyPolicy(1000, 1, 64, 100, 500, true);
        var facts = Map.of("food", new SupplyPlanner.Stock(1, 0, 0, 5, 0, 1, 100, essential),
                "input", stock(2, 0));
        var own = process("own", "food", Map.of("input", 1));
        var late = new SourcingMarket.Offer("late", "food", 4, 2, 2, 200, 0);
        var plan = new SupplyPlanner().plan(facts, List.of(own), List.of(),
                new SourcingMarket(20, 100, Map.of("own", 10L), List.of(late)));
        assertEquals(2L, plan.preferredPurchaseQuantities().getOrDefault("food", 0L));
        assertEquals(2, plan.require("food").production(), "late goods cannot replace the timely backed output");
        assertEquals(0, plan.require("food").recoveryProduction());
        assertEquals(2, plan.require("input").protectedInput());
        assertEquals(0, facts.get("food").incoming());
    }
    @Test void aRetainedLatePurchaseCannotDisplaceNewlyBackedLocalProduction() {
        var essential = new SupplyPolicy(1000, 1, 64, 100, 500, true);
        var facts = Map.of("food", new SupplyPlanner.Stock(1, 0, 0, 5, 0, 1, 100, essential),
                "input", stock(2, 0));
        var own = process("own", "food", Map.of("input", 1));
        var late = new SourcingMarket.Offer("late", "food", 4, 2, 2, 200, 0);
        var planner = new SupplyPlanner();
        var assessment = planner.assessScoped(facts, List.of(own), List.of(),
                new SourcingMarket(20, 100, Map.of("own", 10L), List.of(late)), Map.of(), Map.of());
        var line = new SourcingMarket.Selection("late", "food", 2, 4, 200,
                io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure.READY, Optional.empty());
        assertEquals(2L, assessment.plan().preferredPurchaseQuantities().get("food"));
        assertEquals(2, assessment.plan().require("food").production());
        var changed = Map.of("food", new SupplyPlanner.Stock(3, 0, 0, 5, 0, 4, 100, essential),
                "input", stock(2, 0));
        assertTrue(changed.get("food").deadline() < line.deliveryTicks());
        var undated = planner.reconcileScoped(changed, List.of(own), List.of(), assessment.plan(),
                Map.of("own", 10L), Map.of(), Map.of(), Map.of(), Map.of()).plan();
        assertEquals(0, undated.require("food").production());
        assertEquals(2L, undated.preferredPurchaseQuantities().get("food"));
        var current = planner.reconcileScoped(changed, List.of(own), List.of(), assessment.plan(),
                Map.of("own", 10L), Map.of(), Map.of(), Map.of(), Map.of(), List.of(line)).plan();
        assertEquals(2, current.require("food").production());
        assertEquals(0, current.preferredPurchaseQuantities().getOrDefault("food", 0L));
        var uncovered = planner.reconcileScoped(facts, List.of(own), List.of(), assessment.plan(),
                Map.of("own", 10L), Map.of(), Map.of(), Map.of(), Map.of(), List.of(line)).plan();
        assertEquals(2L, uncovered.preferredPurchaseQuantities().get("food"));
        assertEquals(2, uncovered.require("food").production());
        assertEquals(0, facts.get("food").incoming());
    }

    @Test void retainedDatesAndInvoicesShareOneBudgetAcrossPartialLotsAndRepeatedReviews() {
        var market = new SourcingMarket(20, 0, Map.of(), List.of(
                new SourcingMarket.Offer("near", "grain", 2, 2, 2, 10, 1, 1),
                new SourcingMarket.Offer("far", "grain", 3, 3, 3, 200, 2, 2)));
        var selected = market.allocate();
        assertEquals(2, selected.purchase("grain", 5, 100));
        assertEquals(3, selected.purchase("grain", 5, Long.MAX_VALUE));
        var demand = new SupplyPlanner.Plan(Map.of("grain", new SupplyPlanner.Demand(5, 0, 0, 100,
                Set.of(SupplyPlanner.Reason.STOCK_REPLENISHMENT), Optional.empty())), Map.of(),
                selected.spending(), selected.purchased(), Map.of(), Optional.empty());
        var retained = SourcingMarket.retained(demand, Map.of(), selected.selections());
        assertEquals(2, retained.purchase("grain", 5, 100));
        assertEquals(5L, retained.spending().get("grain"));
        assertEquals(0, retained.purchase("grain", 5, 100));
        assertEquals(1, retained.purchase("grain", 1, 200));
        assertEquals(16L, retained.spending().get("grain"));
        var fork = retained.fork();
        assertEquals(2, fork.purchase("grain", 5, 200));
        assertEquals(16L, fork.spending().get("grain"));
        assertEquals(0, fork.purchase("grain", 5, Long.MAX_VALUE));
        assertEquals(16L, retained.spending().get("grain"));
    }

    @Test void timelyDeliveryCoversThePartThatCheapLocalWorkCannotDeliverByTheDeadline() {
        var essential = new SupplyPolicy(1000, 1, 64, 100, 500, true);
        var facts = Map.of("food", new SupplyPlanner.Stock(1, 0, 0, 5, 0, 1, 100, essential));
        var slow = new SupplyPlanner.Process("own", "food", 1, Map.of(), 0, Map.of(), 0, 30, 60, 4, 10);
        var delivery = new SourcingMarket.Offer("supplier", "food", 4, 5, 5, 50, 1, 1);
        var plan = new SupplyPlanner().plan(facts, List.of(slow), List.of(),
                new SourcingMarket(30, 100, Map.of("own", 1L), List.of(delivery)));
        assertEquals(2, plan.preferredPurchaseQuantities().getOrDefault("food", 0L));
        assertEquals(2, plan.require("food").production());
        assertEquals(0, facts.get("food").incoming(), "an affordable offer does not record incoming cargo");
    }
    @Test void aRetainedIntermediateOrderAndItsConsumerShareOneRecoveryInput() {
        var facts = Map.of("meal", stock(0, 1), "meal_input", new SupplyPlanner.Stock(0, 0, 1, 0, 0, 0, 100, POLICY),
                "raw", stock(0, 1));
        var market = new SourcingMarket(20, 0, Map.of(), List.of(offer("raw-supplier", "raw", 2, 10)));
        var plan = new SupplyPlanner().assessScoped(facts,
                List.of(process("kitchen", "meal", Map.of("meal_input", 1)), process("mill", "meal_input", Map.of("raw", 1))),
                List.of(), market, Map.of(), Map.of("raw", 1L), Map.of("meal_input", 1L)).plan();
        assertEquals(Map.of("raw", 1L), plan.preferredPurchaseQuantities());
        assertEquals(0, plan.require("meal_input").recoveryProduction());
        assertEquals(1, plan.require("meal").recoveryProduction());
    }
    @Test void cheapPartialPurchaseAndOwnProductionShareOneDemandWithoutInventingIncomingGoods() {
        var facts = Map.of("food", stock(0, 10), "input", stock(10, 0));
        var own = process("station", "food", Map.of("input", 1));
        var market = new SourcingMarket(12, 100, Map.of("station", 10L), List.of(offer("seller", "food", 10, 2)));
        var plan = new SupplyPlanner().plan(facts, List.of(own), List.of(), market);
        assertEquals(6, plan.require("food").purchase());
        assertEquals(4, plan.require("food").production());
        assertEquals(4, plan.require("input").protectedInput());
        assertEquals(Map.of("food", 12L), plan.preferredPurchaseSpending());
        assertEquals(0, facts.get("food").incoming(), "quote advice is not a delivery promise");
        var expensive = new SourcingMarket(100, 100, Map.of("station", 10L), List.of(offer("seller", "food", 10, 12)));
        assertEquals(10, new SupplyPlanner().plan(facts, List.of(own), List.of(), expensive).require("food").production());
    }
    @Test void budgetIsSharedAcrossCommoditiesAndTripOverheadCountsForTheActuallyAffordableQuantity() {
        var processes = List.of(process("a", "a", Map.of()), process("b", "b", Map.of()));
        var market = new SourcingMarket(18, 100, Map.of("a", 10L, "b", 10L),
                List.of(offer("a-seller", "a", 5, 3), offer("b-seller", "b", 5, 3)));
        var plan = new SupplyPlanner().plan(Map.of("a", stock(0, 5), "b", stock(0, 5)), processes, List.of(), market);
        assertEquals(18, plan.preferredPurchaseSpending().values().stream().mapToLong(Long::longValue).sum());
        assertEquals(5, plan.require("a").purchase()); assertEquals(1, plan.require("b").purchase());
        assertEquals(4, plan.require("b").production());
        var small = new SourcingMarket(3, 0, Map.of("a", 10L),
                List.of(new SourcingMarket.Offer("trip", "a", 64, 3, 3, 20, 20)));
        assertEquals(0, new SupplyPlanner().plan(Map.of("a", stock(0, 5)), List.of(processes.getFirst()), List.of(), small)
                .require("a").purchase(), "one affordable unit cannot amortize a whole caravan over 64 unbought units");
    }
    @Test void unavailableCashLateOffersAndSmallPriceOscillationsDoNotDisplaceOwnWork() {
        var own = process("own", "food", Map.of());
        var food = new SupplyPolicy(1000, 1, 64, 100, 500, true);
        var facts = Map.of("food", new SupplyPlanner.Stock(1, 0, 0, 3, 0, 1, 100, food));
        for (var market : List.of(new SourcingMarket(0, 100, Map.of("own", 10L), List.of(offer("s", "food", 3, 1))),
                new SourcingMarket(100, 100, Map.of("own", 10L), List.of(offer("s", "food", 3, 9))),
                new SourcingMarket(100, 100, Map.of("own", 10L), List.of(new SourcingMarket.Offer("s", "food", 3, 1, 1, Long.MAX_VALUE, 0))))) {
            assertEquals(2, new SupplyPlanner().plan(facts, List.of(own), List.of(), market).require("food").production());
        }
    }
    @Test void biologicalWaitingIsNotLabourAndYieldChangesUnitCost() {
        var fertile = new SupplyPlanner.Process("fertile", "grain", 4, Map.of(), 0, Map.of(), 0, 10000, 100, 64, 40);
        var rocky = new SupplyPlanner.Process("rocky", "grain", 1, Map.of(), 0, Map.of(), 0, 20000, 100, 64, 40);
        var costs = SourcingValuation.processes(List.of(fertile, rocky), Map.of("grain", 100L), List.of(), 2);
        assertEquals(20, costs.get("fertile")); assertEquals(80, costs.get("rocky"));
        var bakery = process("bakery", "food", Map.of("grain", 3));
        assertEquals(80, SourcingValuation.processes(List.of(fertile, bakery), Map.of("grain", 100L, "food", 500L), List.of(), 2).get("bakery"));
    }
    @Test void historicalCheapInputIsNotAnAvailableSupplierButRealLocalProductionRemainsAnAlternative() {
        var bakery = process("bakery", "food", Map.of("grain", 3));
        var prices = Map.of("grain", 1L, "food", 100L);
        var offers = List.of(offer("dear", "grain", 64, 8), offer("actual", "grain", 64, 5));
        assertEquals(25, SourcingValuation.processes(List.of(bakery), prices, offers, 1).get("bakery"));
        var field = new SupplyPlanner.Process("field", "grain", 1, Map.of(), 0, Map.of(), 0, 1, 1, 64, 2);
        assertEquals(16, SourcingValuation.processes(List.of(bakery, field), prices, offers, 1).get("bakery"));
        assertEquals(16, SourcingValuation.processes(List.of(bakery, field), prices, List.of(), 1).get("bakery"),
                "a cheap historical receipt cannot displace the only currently available production alternative");
        assertEquals(13, SourcingValuation.processes(List.of(bakery), prices, List.of(), 1).get("bakery"),
                "missing market evidence retains an explicitly estimated reference, not a supply promise");
    }
    @Test void sharedWorkerCannotSupplyTwoWholeProductionCapacitiesAtOnce() {
        var first = new SupplyPlanner.Process("a", "a", 1, Map.of(), 0, Map.of(), 0, 1, 1, 100, 10, Map.of("worker", 50L));
        var second = new SupplyPlanner.Process("b", "b", 1, Map.of(), 0, Map.of(), 0, 1, 1, 100, 10, Map.of("worker", 50L));
        var plan = new SupplyPlanner().plan(Map.of("a", stock(0, 4), "b", stock(0, 4)), List.of(first, second));
        assertEquals(4, plan.require("a").production());
        assertEquals(1, plan.require("b").production());
        assertEquals(3, plan.require("b").purchase());
        var forged = new SupplyPlanner.Process("b", "b", 1, Map.of(), 0, Map.of(), 0, 1, 1, 100, 10, Map.of("worker", 100L));
        assertThrows(IllegalArgumentException.class, () -> new SupplyPlanner().plan(
                Map.of("a", stock(0, 4), "b", stock(0, 4)), List.of(first, forged)));
        var scoped = new SupplyPlanner(Map.of("b", new ProductionChainAllocation.ProcessStock("oven", Map.of(), Map.of(), 0)));
        var extended = scoped.plan(Map.of("a", stock(0, 4), "b", stock(0, 4)), List.of(first, forged));
        assertEquals(4, extended.require("a").production());
        assertEquals(4, extended.require("b").production(), "a scoped flexible station can use the extra time");
    }
    @Test void procurementBudgetPaysFixedFreightBeforeChoosingAnAffordableQuantity() {
        var offer = new SourcingMarket.Offer("trip", "grain", 64, 2, 2, 0, 6, 6);
        var allocation = new SourcingMarket(10, 0, Map.of(), List.of(offer)).allocate();
        assertEquals(2, allocation.preferPurchase("grain", 64, 100, Optional.empty()));
        assertEquals(10, allocation.spending().get("grain"));
        assertEquals(0, allocation.preferPurchase("grain", 64, 100, Optional.empty()));
        var insufficient = new SourcingMarket(7, 0, Map.of(), List.of(offer)).allocate();
        assertEquals(0, insufficient.preferPurchase("grain", 1, 100, Optional.empty()));
    }
}
