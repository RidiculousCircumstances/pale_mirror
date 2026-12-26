package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.model.ImmutablePlanningScope;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningIncomplete;
import java.util.Optional;
import java.util.function.Supplier;

/** A server pauses a plan after every search step, and its answer arrives as many slices later. The inputs are
 * captured, so the simulator works the answer out at once and still hands it over on the slice where it was due. */
final class PlanningSlices<T> {
    private final ProductionPlanningContinuation continuation = new ProductionPlanningContinuation();
    private T answer;
    private ProductionPlanningIncomplete refusal;
    private int remaining = -1;

    Optional<T> advance(Supplier<T> calculation) {
        if (remaining < 0) {
            try {
                answer = FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(() -> continuation.finish(calculation)));
            } catch (ProductionPlanningIncomplete refused) { refusal = refused; }
            remaining = continuation.progress().visits();
        }
        if (--remaining > 0) return Optional.empty();
        if (refusal != null) throw refusal;
        return Optional.of(answer);
    }

    ProductionPlanningContinuation.Progress progress() { return continuation.progress(); }
}
