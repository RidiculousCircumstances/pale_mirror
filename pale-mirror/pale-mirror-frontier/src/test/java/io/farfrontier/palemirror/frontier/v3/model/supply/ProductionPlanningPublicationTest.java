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
}
