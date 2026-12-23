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
    @Test void conflictingWitnessAtTheSameSequenceAndANewerPlanCannotConfirmTheOldIntention() {
        var expected = plan(1, demand(10)); var initial = SettlementEconomyState.fresh(HOME, ResidentWorkPermissions.none());
        var initialPublication = new PersistentSettlementEconomy.Projection(0, initial);
        var conflict = new SettlementEconomyEvent.ProductionPlanned(0, plan(1, demand(20))).apply(initial);
        var delivery = new FrontierV3ProductionPlanDelivery(expected, 0,
                command -> java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("reply lost")),
                () -> java.util.concurrent.CompletableFuture.completedFuture(new PersistentSettlementEconomy.Receipt(true, conflict)), () -> {});
        assertTrue(delivery.advance(Optional.of(initialPublication), false).isEmpty());
        assertTrue(delivery.advance(Optional.of(initialPublication), false).isEmpty());
        assertTrue(delivery.observation().uncertain()); assertEquals("PLAN_IDENTITY_CONFLICT", delivery.observation().failure());
        var newer = new SettlementEconomyEvent.ProductionPlanned(1, plan(2, demand(30)))
                .apply(new SettlementEconomyEvent.ProductionAdmitted(1).apply(conflict));
        assertEquals(FrontierV3ProductionPlanDelivery.Disposition.SUPERSEDED, delivery.advance(Optional.of(new PersistentSettlementEconomy.Projection(newer.revision(), newer)), false).orElseThrow().disposition());
    }
    @Test void persistedPlanWithLostReplyIsConfirmedByExactOwnerReadWithoutLosingItsPreparedAdvice() {
        var demand = demand(10); var plan = plan(1, demand);
        var initial = SettlementEconomyState.fresh(HOME, ResidentWorkPermissions.none());
        var initialPublication = new PersistentSettlementEconomy.Projection(0, initial);
        var handle = new FrontierV3SecurityOwners.EconomyHandle(HOME, null);
        handle.published(initialPublication); handle.prepared(plan, demand);
        var replies = new java.util.concurrent.CompletableFuture<PersistentSettlementEconomy.Receipt>();
        var read = new java.util.concurrent.CompletableFuture<PersistentSettlementEconomy.Receipt>();
        var sent = new ArrayList<SettlementEconomyEvent.ProductionPlanned>();
        var delivery = new FrontierV3ProductionPlanDelivery(plan, 10, command -> { sent.add(command); return replies; }, () -> read, () -> {});
        var persisted = sent.getFirst().apply(initial);
        replies.completeExceptionally(new IllegalStateException("reply channel lost after persistence"));
        assertTrue(delivery.advance(handle.ownerPublication(), false).isEmpty());
        assertTrue(handle.currentProductionAssessment().isEmpty());
        read.complete(new PersistentSettlementEconomy.Receipt(true, persisted));
        var result = delivery.advance(handle.ownerPublication(), false).orElseThrow();
        assertEquals(FrontierV3ProductionPlanDelivery.Disposition.CONFIRMED, result.disposition());
        handle.published(new PersistentSettlementEconomy.Projection(result.state().revision(), result.state()));
        assertSame(demand, handle.currentProductionAssessment().orElseThrow(), "the held assessment survives an unknown acknowledgement");
        assertEquals(1, sent.size()); assertEquals(1, persisted.revision());
        assertSame(result, delivery.advance(handle.ownerPublication(), false).orElseThrow());
    }
    @Test void successfulReadOfOlderStateIsNotPlanAcceptanceAndOnlyTheSameIntentionIsReplayed() {
        var plan = plan(1, demand(10)); var initial = SettlementEconomyState.fresh(HOME, ResidentWorkPermissions.none());
        var initialPublication = new PersistentSettlementEconomy.Projection(0, initial);
        var replies = new ArrayList<java.util.concurrent.CompletableFuture<PersistentSettlementEconomy.Receipt>>();
        var sent = new ArrayList<SettlementEconomyEvent.ProductionPlanned>();
        var delivery = new FrontierV3ProductionPlanDelivery(plan, 0, command -> {
            sent.add(command); var reply = new java.util.concurrent.CompletableFuture<PersistentSettlementEconomy.Receipt>(); replies.add(reply); return reply;
        }, () -> java.util.concurrent.CompletableFuture.completedFuture(new PersistentSettlementEconomy.Receipt(true, initial)), () -> {});
        replies.getFirst().completeExceptionally(new IllegalStateException("reply unavailable"));
        assertTrue(delivery.advance(Optional.of(initialPublication), false).isEmpty());
        assertTrue(delivery.advance(Optional.of(initialPublication), false).isEmpty(), "Read.accepted certifies the read, not this plan");
        assertEquals(2, sent.size()); assertSame(plan, sent.getLast().plan()); assertEquals(sent.getFirst(), sent.getLast());
        replies.getLast().complete(new PersistentSettlementEconomy.Receipt(true, sent.getLast().apply(initial)));
        assertEquals(FrontierV3ProductionPlanDelivery.Disposition.CONFIRMED, delivery.advance(Optional.of(initialPublication), false).orElseThrow().disposition());
    }
    @Test void unavailableReconciliationRetainsUnknownIntentionAndResumesFromSameRevisionRecoveryPublication() {
        var plan = plan(1, demand(10)); var initial = SettlementEconomyState.fresh(HOME, ResidentWorkPermissions.none());
        var handle = new FrontierV3SecurityOwners.EconomyHandle(HOME, null);
        handle.published(new PersistentSettlementEconomy.Projection(0, initial));
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        var delivery = new FrontierV3ProductionPlanDelivery(plan, 0,
                command -> { throw new IllegalStateException("plan peer unavailable before returning a future"); },
                () -> { reads.incrementAndGet(); return java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("read peer unavailable")); }, () -> {});
        assertTrue(delivery.advance(handle.ownerPublication(), false).isEmpty());
        assertTrue(delivery.advance(handle.ownerPublication(), false).isEmpty());
        assertTrue(delivery.advance(handle.ownerPublication(), false).isEmpty());
        assertEquals(1, reads.get()); assertTrue(delivery.observation().uncertain());
        handle.published(new PersistentSettlementEconomy.Projection(0, initial));
        assertTrue(delivery.advance(handle.ownerPublication(), false).isEmpty()); assertEquals(2, reads.get());
        var persisted = new SettlementEconomyEvent.ProductionPlanned(0, plan).apply(initial);
        handle.published(new PersistentSettlementEconomy.Projection(persisted.revision(), persisted));
        assertEquals(FrontierV3ProductionPlanDelivery.Disposition.CONFIRMED, delivery.advance(handle.ownerPublication(), true).orElseThrow().disposition(),
                "exact publication is sufficient even when the reply peer is unavailable");
    }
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
    @Test void organizerMembershipIsPublishedTogetherWithTheFullCompetingBuyerChoices() {
        var handle = new FrontierV3SecurityOwners.EconomyHandle(HOME, null);
        var peer = new SubjectId("test:peer"); var rival = new SubjectId("test:rival");
        var first = new io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Selection("trade:first", "minecraft:wheat", 2, 8, 10,
                io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure.DEFERRED, Optional.of(peer));
        var second = new io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Selection("trade:second", "minecraft:wheat", 1, 4, 10,
                io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure.READY, Optional.of(rival));
        var advice = demand(10).withSources(List.of(first, second)); var plan = plan(1, advice);
        var state = SettlementEconomyState.fresh(HOME, ResidentWorkPermissions.none());
        handle.published(new PersistentSettlementEconomy.Projection(0, state)); handle.prepared(plan, advice);
        assertTrue(handle.productionAssessmentForOrganizer(peer).isEmpty());
        state = new SettlementEconomyEvent.ProductionPlanned(0, plan).apply(state);
        var published = new PersistentSettlementEconomy.Projection(state.revision(), state);
        handle.published(published);
        assertSame(advice, handle.productionAssessmentForOrganizer(peer).orElseThrow());
        assertSame(advice, handle.productionAssessmentForOrganizer(rival).orElseThrow());
        assertEquals(List.of(first, second), handle.productionAssessmentForOrganizer(peer).orElseThrow().sourcingSelections(), "other choices still compete for committed cash");
        assertTrue(handle.productionAssessmentForOrganizer(new SubjectId("test:unrelated")).isEmpty());
        var changed = advice.withSources(List.of(second)); assertTrue(handle.assessed(plan, changed));
        assertTrue(handle.productionAssessmentForOrganizer(peer).isEmpty());
        assertSame(changed, handle.productionAssessmentForOrganizer(rival).orElseThrow());
        var recovered = new FrontierV3SecurityOwners.EconomyHandle(HOME, null); recovered.published(published);
        assertTrue(recovered.productionAssessmentForOrganizer(rival).isEmpty());
        assertTrue(recovered.assessed(plan, advice));
        assertSame(advice, recovered.productionAssessmentForOrganizer(peer).orElseThrow());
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
