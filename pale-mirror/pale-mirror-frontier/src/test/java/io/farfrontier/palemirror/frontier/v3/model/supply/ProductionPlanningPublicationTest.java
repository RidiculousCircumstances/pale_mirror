package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductionPlanningPublicationTest {
    @Test void improvedSameStageResultsArriveBeforeCompletionWithoutReplayOrStageRegression() {
        var delivered = new ArrayList<Integer>();
        var scope = new ProductionPlanningContinuation(Integer.class, delivered::add);
        var finish = new AtomicBoolean();
        ProductionPlanningContinuation.Query<Boolean> query = () -> "later-comparison";
        var tail = new ProductionPlanningContinuation.Calculation<Boolean>() {
            public boolean advance() { return finish.get(); }
            public boolean complete() { return finish.get(); }
            public Boolean result() { return true; }
            public String nextPhase() { return "WAITING"; }
        };
        java.util.function.Supplier<Boolean> invocation = () -> {
            for (int candidate : List.of(2, 7, 7, 3))
                ProductionPlanningContinuation.publishStage(Integer.class, 0, candidate, (old, next) -> next > old);
            if (finish.get()) {
                ProductionPlanningContinuation.publishStage(Integer.class, 1, 4);
                ProductionPlanningContinuation.publishStage(Integer.class, 0, 9, (old, next) -> next > old);
            }
            return ProductionPlanningContinuation.evaluate(query, () -> tail);
        };
        assertTrue(scope.advance(invocation).isEmpty());
        assertEquals(List.of(2, 7), delivered, "the improved usable result must not wait for its parent");
        assertTrue(scope.advance(invocation).isEmpty());
        assertEquals(List.of(2, 7), delivered, "replaying the frozen invocation cannot regress or duplicate its result");
        finish.set(true);
        assertEquals(Optional.of(true), scope.advance(invocation));
        assertEquals(List.of(2, 7, 4), delivered, "a later stage supersedes the local stage, whose late improvement stays retired");
    }

    @Test void retiredCaptureCannotPublishAnImprovedManifest() {
        var accepted = new ArrayList<Integer>();
        var run = new ProductionPlanningContinuation(Integer.class, accepted::add);
        assertThrows(java.util.concurrent.CancellationException.class, () -> run.advance(() -> {
            ProductionPlanningContinuation.publishStage(Integer.class, 0, 2);
            run.cancel();
            ProductionPlanningContinuation.publishStage(Integer.class, 0, 5, (old, next) -> next > old);
            return true;
        }));
        assertEquals(List.of(2), accepted);
        var next = new ProductionPlanningContinuation(Integer.class, accepted::add);
        next.advance(() -> {
            ProductionPlanningContinuation.publishStage(Integer.class, 0, 1);
            return true;
        });
        assertEquals(List.of(2, 1), accepted);
    }

    @Test void uninterruptedCalculationGivesThePausedAnswerAndCountsItsVisits() {
        record Work(String label, int length) implements ProductionPlanningContinuation.Query<Integer> { }
        var walks = new java.util.concurrent.atomic.AtomicInteger();
        java.util.function.Supplier<Integer> invocation = () -> {
            walks.incrementAndGet();
            int sum = 0;
            for (var work : List.of(new Work("first", 3), new Work("second", 5))) sum += ProductionPlanningContinuation.evaluate(work,
                    () -> new ProductionPlanningContinuation.Calculation<Integer>() {
                        private int done;
                        public boolean advance() { return ++done == work.length(); }
                        public boolean complete() { return done == work.length(); }
                        public Integer result() { return done; }
                        public String nextPhase() { return "STEP"; }
                    });
            return sum;
        };
        var paused = new ProductionPlanningContinuation(); var answer = Optional.<Integer>empty(); int visits = 0;
        while (answer.isEmpty()) { answer = paused.advance(invocation); visits++; }
        assertEquals(8, visits); assertEquals(visits, walks.getAndSet(0));
        var whole = new ProductionPlanningContinuation();
        assertEquals(answer.orElseThrow(), whole.finish(invocation));
        assertEquals(1, walks.get(), "nothing already finished is walked again");
        assertEquals(paused.progress().visits(), whole.progress().visits(), "the caller can still charge the pauses");
        assertThrows(IllegalStateException.class, () -> whole.finish(invocation));
        walks.set(0);
        var shared = new ProductionPlanningContinuation(); answer = Optional.empty(); visits = 0;
        // Three steps a visit, also across the border between two finished results.
        while (answer.isEmpty()) { int[] left = {2}; answer = shared.advance(invocation, () -> left[0]-- > 0); visits++; }
        assertEquals(paused.progress().uniqueQueries(), shared.progress().uniqueQueries());
        assertEquals(8, answer.orElseThrow()); assertEquals(3, visits); assertEquals(3, walks.get());
    }

    @Test void anUnchangedCheckpointIsHandedOverOnceWithAndWithoutPauses() {
        record Work(String label) implements ProductionPlanningContinuation.Query<Integer> { }
        for (boolean paused : List.of(true, false)) {
            var handed = new ArrayList<Integer>(); var seen = new ArrayList<Boolean>();
            var scope = new ProductionPlanningContinuation(String.class, ignored -> { });
            java.util.function.Supplier<Integer> invocation = () -> {
                seen.add(ProductionPlanningContinuation.observes(String.class) && !ProductionPlanningContinuation.observes(Integer.class));
                return ProductionPlanningContinuation.evaluate(new Work("search"), () -> new ProductionPlanningContinuation.Calculation<Integer>() {
                    private final int[] best = {0, 1, 1, 1, 2, 2, 3};
                    private int at;
                    public boolean advance() { return ++at == best.length; }
                    public boolean complete() { return at == best.length; }
                    public Integer result() { return 3; }
                    public String nextPhase() { return "STEP"; }
                    public Optional<Integer> checkpoint() { return best[at] == 0 ? Optional.empty() : Optional.of(best[at]); }
                }, handed::add);
            };
            if (paused) while (scope.advance(invocation).isEmpty()) { } else scope.finish(invocation);
            assertEquals(List.of(1, 2, 3), handed);
            assertFalse(seen.contains(false));
        }
        assertFalse(ProductionPlanningContinuation.observes(String.class), "outside an invocation nobody listens");
    }
}
