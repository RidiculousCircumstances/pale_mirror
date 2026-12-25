package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.FrontierCommand;
import io.farfrontier.palemirror.frontier.v3.api.FrontierEvent;
import io.farfrontier.palemirror.frontier.v3.kernel.CommandPlan;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;

import java.util.List;

/**
 * Closed executable owner for one finite Frontier process descriptor.
 *
 * <p>The catalog routes only after the kernel has resolved the descriptor's exact declared
 * payload owner. A module therefore owns its command admission and reducer policy together;
 * composition never rediscovers a domain by payload classpath scanning.</p>
 */
interface FrontierWorldProcessModule {
    /** Data-only family bootstrap timers, composed deterministically by the catalog. */
    default List<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction> initialSchedules(
            io.farfrontier.palemirror.frontier.v3.model.FrontierBootstrap bootstrap) { return List.of(); }
    /** Same registered event owner closes exact scheduled references removed by its reduction. */
    default List<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction> retiredSchedules(
            FrontierWorldState previous, FrontierWorldState next, FrontierEvent event,
            java.util.function.Supplier<List<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction>> pending) {
        return List.of();
    }

    /** Owner-authored follow-up reviews of the actual accepted transition.
     * This read-only hook never previews a successor or mutates another owner. */
    default List<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction> reconsideredSchedules(
            FrontierWorldState previous, FrontierWorldState next,
            io.farfrontier.palemirror.frontier.v3.api.SimInstant instant) { return List.of(); }

    /**
     * Family-owned physical lifecycle behavior.  The process catalog composes these declarations
     * without selecting a family from an intent kind.
     */
    default List<PhysicalIntentLifecycleCapability> physicalIntentLifecycleCapabilities() {
        return List.of();
    }

    default CommandPlan planCommand(FrontierWorldState state, FrontierCommand command) {
        throw new IllegalArgumentException("process does not admit command payload: " + command.payload().type());
    }

    default FrontierWorldState reduce(FrontierWorldState state, FrontierEvent event) {
        throw new IllegalArgumentException("process does not reduce event payload: " + event.payload().type());
    }
}
