package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductionGroupedPreparationTest {
    private record Context(List<String> facts) implements ProductionPlanningContinuation.GroupKey<Integer, Integer> {
        Context { facts = List.copyOf(facts); }
        @Override public int hashCode() { return facts.size(); }
    }
    private record Value(int id) implements ProductionPlanningContinuation.ValueKey<Integer> { }

    @Test void oneContextLookupRetainsThirtyFiveIndependentBranchesAndDistinguishesCollisions() {
        var scope = new ProductionPlanningContinuation();
        var source = new ArrayList<>(List.of("grain", "heat"));
        var context = new Context(source);
        var builds = new AtomicInteger();
        assertEquals(Optional.of(true), scope.advance(() -> {
            var first = ProductionPlanningContinuation.preparedGroup(context);
            for (int branch = 0; branch < 35; branch++) assertEquals(branch, first.prepared(branch, builds::getAndIncrement));
            // Equal contents from an independently reconstructed context reuse every branch.
            var replay = ProductionPlanningContinuation.preparedGroup(new Context(new ArrayList<>(source)));
            for (int branch = 0; branch < 35; branch++) assertEquals(branch, replay.prepared(branch, () -> fail("replayed branch")));
            Collections.reverse(source);  // same size and hash; different ordered contents
            var changed = ProductionPlanningContinuation.preparedGroup(new Context(source));
            assertEquals(100, changed.prepared(0, () -> 100));
            assertEquals(0, first.prepared(0, () -> fail("old immutable context changed")));
            return true;
        }));
        assertEquals(35, builds.get());
        assertEquals(3, scope.progress().groupLookups());
        assertEquals(1, scope.progress().groupHits());
        assertEquals(2, scope.progress().groupBuilds());
        assertEquals(36, scope.progress().groupBranchBuilds());
        assertEquals(36, scope.progress().groupBranchHits());
    }

    @Test void retainedBranchesSurviveYieldButCancelledAndIndependentInvocationsDoNotShareThem() {
        var scope = new ProductionPlanningContinuation();
        var builds = new AtomicInteger();
        var turns = new AtomicInteger();
        var context = new Context(List.of("first"));
        record Query(String label) implements ProductionPlanningContinuation.Query<Integer> { }
        var query = new Query("tail");
        java.util.function.Supplier<Integer> work = () -> {
            var group = ProductionPlanningContinuation.preparedGroup(context);
            assertEquals(1, group.prepared(1, builds::incrementAndGet));
            return group.prepared(2, () -> ProductionPlanningContinuation.evaluate(query, () -> new ProductionPlanningContinuation.Calculation<Integer>() {
                public boolean advance() { return turns.incrementAndGet() >= 2; }
                public boolean complete() { return turns.get() >= 2; }
                public Integer result() { return 2; }
                public String nextPhase() { return "tail"; }
            }));
        };
        assertTrue(scope.advance(work).isEmpty());
        assertEquals(1, scope.progress().groupBranchBuilds());
        assertEquals(Optional.of(2), scope.advance(work));
        assertEquals(1, builds.get());
        assertEquals(2, scope.progress().groupBranchBuilds());
        var retired = new ProductionPlanningContinuation();
        turns.set(0); builds.set(0);
        assertTrue(retired.advance(work).isEmpty());
        retired.cancel();
        assertThrows(java.util.concurrent.CancellationException.class, () -> retired.advance(work));
        assertEquals("CANCELLED", retired.progress().phase());
        var separate = new ProductionPlanningContinuation();
        assertEquals(Optional.of(99), separate.advance(() -> ProductionPlanningContinuation.preparedGroup(context).prepared(1, () -> 99)));
        assertEquals(1, separate.progress().groupBranchBuilds());
    }

    /** A review of thirty residents outgrew 4096 quotations on its eighth day and was refused altogether. */
    @Test void quotationsPastTheirBoundAreRecalculatedAndNeverRefuseTheReview() {
        var scope = new ProductionPlanningContinuation();
        var context = new Context(List.of("ready"));
        var identity = (ProductionPlanningContinuation.Preparation<Integer>) () -> 73;
        var repeated = new AtomicInteger();
        assertEquals(Optional.of(true), scope.advance(() -> {
            var group = ProductionPlanningContinuation.preparedGroup(context);
            for (int branch = 0; branch < ProductionPlanningContinuation.MAX_BRANCHES; branch++) group.prepared(branch, () -> 1);
            assertEquals(1, group.prepared(0, () -> fail("a full index keeps prior results")));
            for (int again = 0; again < 2; again++)
                assertEquals(5, group.prepared(-1, () -> { repeated.incrementAndGet(); return 5; }));
            var missing = ProductionPlanningContinuation.preparedGroup(new Context(List.of("nested")));
            assertEquals(3, missing.prepared(1, () -> group.prepared(-2, () -> 2) + 1));
            assertEquals(73, ProductionPlanningContinuation.prepared(identity), "quotations do not displace prepared inputs");
            return true;
        }));
        assertEquals(2, repeated.get());
        assertEquals(1, scope.progress().groupBuilds());
        assertEquals(ProductionPlanningContinuation.MAX_BRANCHES, scope.progress().groupBranchBuilds());
    }
    @Test void preparedInputsKeepTheirOwnHardBound() {
        var scope = new ProductionPlanningContinuation();
        assertEquals(Optional.of(true), scope.advance(() -> {
            for (int value = 0; value < 4096; value++) ProductionPlanningContinuation.prepared(new Value(value), () -> 9);
            assertEquals(9, ProductionPlanningContinuation.prepared(new Value(1), () -> fail("full cache hit")));
            assertThrows(ProductionPlanningIncomplete.class, () -> ProductionPlanningContinuation.prepared(new Value(4096), () -> fail("refused before compute")));
            return true;
        }));
    }

    @Test void firstBranchMustFinishBeforeTheGroupIsPublished() {
        var scope = new ProductionPlanningContinuation();
        var context = new Context(List.of("first"));
        var turns = new AtomicInteger();
        record Query(String label) implements ProductionPlanningContinuation.Query<Integer> { }
        var query = new Query("first");
        java.util.function.Supplier<Integer> work = () -> ProductionPlanningContinuation.preparedGroup(context).prepared(1,
                () -> ProductionPlanningContinuation.evaluate(query, () -> new ProductionPlanningContinuation.Calculation<Integer>() {
                    public boolean advance() { return turns.incrementAndGet() >= 2; }
                    public boolean complete() { return turns.get() >= 2; }
                    public Integer result() { return 7; }
                    public String nextPhase() { return "first"; }
                }));
        assertTrue(scope.advance(work).isEmpty());
        assertEquals(0, scope.progress().groupBuilds());
        assertEquals(Optional.of(7), scope.advance(work));
        assertEquals(1, scope.progress().groupBuilds());
        var uncached = ProductionPlanningContinuation.preparedGroup(context);
        assertEquals(8, uncached.prepared(1, () -> 8));
        assertEquals(9, uncached.prepared(1, () -> 9));
    }

    @Test void exceptionBeforeFirstBranchDoesNotPublishAGroupAndNestedSameGroupKeepsBothValues() {
        var scope = new ProductionPlanningContinuation();
        var context = new Context(List.of("shared"));
        assertEquals(Optional.of(true), scope.advance(() -> {
            var initial = ProductionPlanningContinuation.preparedGroup(context);
            var delayed = ProductionPlanningContinuation.preparedGroup(context);
            assertThrows(IllegalArgumentException.class, () -> initial.prepared(1, () -> { throw new IllegalArgumentException("failed"); }));
            assertEquals(0, scope.progress().groupBuilds());
            assertEquals(10, initial.prepared(1, () -> {
                var nested = ProductionPlanningContinuation.preparedGroup(new Context(List.of("shared")));
                assertEquals(20, nested.prepared(2, () -> 20));
                return 10;
            }));
            assertEquals(20, delayed.prepared(2, () -> fail("a newly published group must already be visible")));
            var read = ProductionPlanningContinuation.preparedGroup(context);
            assertEquals(10, read.prepared(1, () -> fail("missing outer branch")));
            assertEquals(20, read.prepared(2, () -> fail("missing inner branch")));
            return true;
        }));
        assertEquals(1, scope.progress().groupBuilds());
        assertEquals(2, scope.progress().groupBranchBuilds());
    }
}
