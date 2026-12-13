package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Process-local identity of an actual admitted calculation. The scheduling
 * address may be reused; its result identity cannot. No business authority. */
public record OwnerCalculationDependency(String process, long sequence, ScheduledExecutionOwner executor,
        Optional<CommandId> command) implements OwnerDependency {
    public OwnerCalculationDependency {
        Objects.requireNonNull(process); Objects.requireNonNull(executor); Objects.requireNonNull(command);
        if (process.isBlank() || sequence <= 0) throw new IllegalArgumentException("invalid calculation identity");
    }
    @Override public Set<CanonicalOwnerId> producers() { return Set.of(); }
    public String resultKey() { return "calculation-result:" + process + "/" + sequence; }
}
