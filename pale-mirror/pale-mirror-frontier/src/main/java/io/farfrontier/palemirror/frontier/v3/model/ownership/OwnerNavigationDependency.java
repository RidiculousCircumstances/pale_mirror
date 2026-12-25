package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPreparationWaitIndex;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Exact retained read subscription of a calculation which has yielded to
 * navigation. These requests also guard delivery under a reusable wait key. */
public record OwnerNavigationDependency(OwnerCalculationDependency calculation,
        PedestrianPreparationWaitIndex.Key consumer, List<PedestrianRouteRequest> requests) implements OwnerDependency {
    public OwnerNavigationDependency {
        Objects.requireNonNull(calculation); Objects.requireNonNull(consumer); requests = List.copyOf(requests);
        if (requests.isEmpty() || !consumer.owner().equals(calculation.executor())
                || !calculation.command().equals(java.util.Optional.of(consumer.command())))
            throw new IllegalArgumentException("navigation subscription does not match its calculation");
    }
    @Override public Set<CanonicalOwnerId> producers() { return Set.of(); }
}
