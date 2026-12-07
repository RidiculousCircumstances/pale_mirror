package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementEconomy;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3EconomicAssessmentTest {
    @Test void earlyFoodDoesNotWaitForOrWithdrawOtherCapacityAndLateAdviceCannotReplaceItsSuccessor() {
        var handle = new FrontierV3SecurityOwners.EconomyHandle(HOME, null);
        var initial = new IndependentFoodSupply(Map.of(FoodCatalog.BREAD, 6L), Map.of());
        assertTrue(handle.forecast(new ProductionForecast(0, 100, initial, Map.of("ore", 4), Optional.empty(), Set.of()), 0));
        var food = new IndependentFoodSupply(Map.of(FoodCatalog.BREAD, 3L), Map.of());
        assertTrue(handle.foodCapacity(new ProductionForecast.FoodCapacity(10, 110, food), 10));
        assertSame(food, handle.independentFoodSupply(10));
        assertEquals(Map.of("ore", 4), handle.sourceCapacity(10), "pending probes do not withdraw an unrelated current proof");
        assertEquals(0, handle.forecast(10).orElseThrow().asOfTick(), "a food checkpoint does not invent a completed portfolio");
        var refined = new IndependentFoodSupply(Map.of(FoodCatalog.BREAD, 2L), Map.of());
        assertTrue(handle.foodCapacity(new ProductionForecast.FoodCapacity(10, 110, refined), 10));
        assertSame(refined, handle.independentFoodSupply(10));
        assertFalse(handle.foodCapacity(new ProductionForecast.FoodCapacity(0, 100, initial), 10));
        assertTrue(handle.forecast(new ProductionForecast(10, 110, food, Map.of(), Optional.empty(), Set.of()), 10));
        assertSame(food, handle.independentFoodSupply(10), "the full result supersedes checkpoints of the same capture");
        assertFalse(handle.foodCapacity(new ProductionForecast.FoodCapacity(10, 110, refined), 10));
        assertTrue(handle.state().isEmpty(), "an advisory checkpoint has no canonical plan or resource effects");
        assertEquals(IndependentFoodSupply.EMPTY, handle.independentFoodSupply(110), "adoption never extends the captured validity window");
    }
    private static final CanonicalOwnerId HOME = new CanonicalOwnerId(new WorldId("test:assessment"),
            CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, new SubjectId("test:town"));
    private static SettlementProductionPlan plan(long sequence, OwnedProductionDemand.Result facts) {
        return new SettlementProductionPlan(HOME, sequence, Set.of(), Set.of("minecraft:wheat"), List.of(),
                facts.rawShortfalls(), facts.chain(), facts.supply(), facts.targets(), List.of());
    }
    private static OwnedProductionDemand.Result demand(long wheat) {
        return new OwnedProductionDemand.Result(List.of(), Map.of("minecraft:wheat", wheat), Map.of(), List.of(),
                new SupplyPlanner.Plan(Map.of()), new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()), List.of(), Map.of());
    }
    @Test void acceptedDirectoryPublicationAlreadyContainsItsRegisteredAdviceBeforeTheNativeReceiptIsHandled() {
        var handle = new FrontierV3SecurityOwners.EconomyHandle(HOME, null);
        var first = demand(10); var a = plan(1, first);
        var state = SettlementEconomyState.fresh(HOME, ResidentWorkPermissions.none());
        handle.published(new PersistentSettlementEconomy.Projection(0, state));
        handle.prepared(a, first);
        assertTrue(handle.currentProductionAssessment().isEmpty(), "preparation is not owner acceptance");
        state = new SettlementEconomyEvent.ProductionPlanned(0, a).apply(state);
        handle.published(new PersistentSettlementEconomy.Projection(state.revision(), state));
        assertSame(first, handle.currentProductionAssessment().orElseThrow(), "the directory may arrive before the ask receipt");
        handle.discardPrepared(a);
        assertSame(first, handle.productionAssessment(a).orElseThrow(), "receipt cleanup cannot erase activated advice");
        state = new SettlementEconomyEvent.ProductionAdmitted(1).apply(state);
        handle.published(new PersistentSettlementEconomy.Projection(state.revision(), state));
        assertSame(first, handle.currentProductionAssessment().orElseThrow(), "admission retains the same source plan");
        var second = demand(20); var b = plan(2, second); handle.prepared(b, second);
        assertSame(first, handle.currentProductionAssessment().orElseThrow());
        state = new SettlementEconomyEvent.ProductionPlanned(1, b).apply(state);
        handle.published(new PersistentSettlementEconomy.Projection(state.revision(), state));
        assertSame(second, handle.currentProductionAssessment().orElseThrow());
        assertTrue(handle.productionAssessment(a).isEmpty());
        assertFalse(handle.assessed(a, first));
    }
    @Test void rejectedOrMismatchedPendingAdviceCannotBeAttachedBySequenceAlone() {
        for (boolean withdrawn : new boolean[]{false, true}) {
            var handle = new FrontierV3SecurityOwners.EconomyHandle(HOME, null);
            var facts = demand(10); var expected = plan(1, facts);
            handle.prepared(expected, facts);
            if (withdrawn) handle.discardPrepared(expected);
            var accepted = withdrawn ? expected : plan(1, demand(20));
            var state = new SettlementEconomyEvent.ProductionPlanned(0, accepted)
                    .apply(SettlementEconomyState.fresh(HOME, ResidentWorkPermissions.none()));
            handle.published(new PersistentSettlementEconomy.Projection(state.revision(), state));
            assertTrue(handle.currentProductionAssessment().isEmpty(), "same sequence is not enough to activate pending advice");
            var recovered = new FrontierV3SecurityOwners.EconomyHandle(HOME, null);
            recovered.published(new PersistentSettlementEconomy.Projection(state.revision(), state));
            assertTrue(recovered.currentProductionAssessment().isEmpty(), "pending advice is not persisted or borrowed on recovery");
        }
    }
    @Test void newerPlanAndRestartCannotExposeAnOlderAssessmentOrBeOverwrittenByItsLateReceipt() {
        // Only publication methods are exercised; the actor command port is unused.
        var handle = new FrontierV3SecurityOwners.EconomyHandle(HOME, null);
        var first = demand(10).withIndependentFoodSupply(new IndependentFoodSupply(Map.of(FoodCatalog.BREAD, 6L), Map.of())); var a = plan(1, first);
        var state = new SettlementEconomyEvent.ProductionPlanned(0, a)
                .apply(SettlementEconomyState.fresh(HOME, ResidentWorkPermissions.none()));
        handle.published(new PersistentSettlementEconomy.Projection(state.revision(), state));
        assertTrue(handle.productionAssessment(a).isEmpty(), "restored decisions await their owner's derived publication");
        assertTrue(handle.assessed(a, first));
        assertTrue(handle.independentFoodSupply(0).capacity().isEmpty(), "execution advice cannot silently become a capacity publication");
        assertTrue(handle.forecast(ProductionForecast.read(0, 100, first), 0));
        assertSame(first, handle.productionAssessment(a).orElseThrow());

        var second = demand(20).withIndependentFoodSupply(new IndependentFoodSupply(Map.of(FoodCatalog.BREAD, 3L), Map.of())); var b = plan(2, second);
        state = new SettlementEconomyEvent.ProductionPlanned(1, b)
                .apply(new SettlementEconomyEvent.ProductionAdmitted(1).apply(state));
        var publication = new PersistentSettlementEconomy.Projection(state.revision(), state);
        handle.published(publication);
        assertTrue(handle.productionAssessment(b).isEmpty(), "a new plan cannot borrow the former plan's assessment");
        assertEquals(Map.of(FoodCatalog.BREAD, 6L), handle.independentFoodSupply(10).capacity(),
                "an independent owner fact does not disappear in the plan/assessment handoff");
        assertTrue(handle.assessed(b, second));
        assertFalse(handle.assessed(a, first), "an accepted old reply may arrive after a newer publication");
        assertSame(second, handle.productionAssessment(b).orElseThrow());
        assertEquals(Map.of(FoodCatalog.BREAD, 6L), handle.independentFoodSupply(10).capacity(),
                "new execution advice cannot overwrite the independent forecast");
        assertTrue(handle.forecast(ProductionForecast.read(10, 100, second), 10));
        assertFalse(handle.forecast(ProductionForecast.read(0, 100, first), 10), "a late forecast cannot replace a newer one");
        assertEquals(Map.of(FoodCatalog.BREAD, 3L), handle.independentFoodSupply(10).capacity());
        assertTrue(handle.independentFoodSupply(110).capacity().isEmpty(), "expired outlook is not current capacity");
        assertThrows(IllegalArgumentException.class, () -> ProductionForecast.read(10, 100,
                second.withPendingAssessment("PORTFOLIO_OUTLOOK")));
        assertTrue(handle.productionAssessment(a).isEmpty());

        var recovered = new FrontierV3SecurityOwners.EconomyHandle(HOME, null);
        recovered.published(publication);
        assertTrue(recovered.productionAssessment(b).isEmpty());
        assertTrue(recovered.independentFoodSupply(10).capacity().isEmpty(), "recovery needs a fresh capacity publication");
        assertTrue(recovered.assessed(b, second));
        assertSame(second, recovered.productionAssessment(b).orElseThrow());
    }
}
