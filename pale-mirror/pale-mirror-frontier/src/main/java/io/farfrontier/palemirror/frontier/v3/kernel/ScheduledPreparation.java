package io.farfrontier.palemirror.frontier.v3.kernel;

import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import java.util.List;
import java.util.function.Supplier;

/** Explicit capability: prepare reads only an immutable snapshot, without host services.
 * Its returned completion executes only on the owning server thread against that exact snapshot. */
@FunctionalInterface
public interface ScheduledPreparation {
    Supplier<List<ProposedEvent>> prepare();

    /** Already computed by an independent owner and checked against the current
     * publication predecessor. Only short owner completion remains; never submit
     * this capability to a worker and wait for it on the global exact lane. */
    record Ready(Supplier<List<ProposedEvent>> completion) implements ScheduledPreparation {
        public Ready { java.util.Objects.requireNonNull(completion, "ready publication"); }
        @Override public Supplier<List<ProposedEvent>> prepare() { return completion; }
    }

    /** Decorators must preserve readiness while wrapping both execution stages. */
    default ScheduledPreparation within(java.util.function.UnaryOperator<Supplier<Supplier<List<ProposedEvent>>>> prepareScope,
            java.util.function.UnaryOperator<Supplier<List<ProposedEvent>>> completionScope) {
        java.util.Objects.requireNonNull(prepareScope); java.util.Objects.requireNonNull(completionScope);
        if (this instanceof Ready ready) return new Ready(completionScope.apply(ready.completion()));
        return () -> completionScope.apply(prepareScope.apply(this::prepare).get());
    }
}
