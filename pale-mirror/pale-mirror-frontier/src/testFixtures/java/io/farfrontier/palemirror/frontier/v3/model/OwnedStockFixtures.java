package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.*;

/** Existing stock/effect fixtures explicitly start with available HOT containers. */
public final class OwnedStockFixtures {
    private OwnedStockFixtures() { }
    public static ResourceStockState fresh(CanonicalOwnerId owner, FungibleResourceLedger resources,
            Map<CanonicalOwnerId, Set<ActorActivityKind>> controllers) {
        var sources = resources.accounts().values().stream().map(CustodyAccount::custody)
                .filter(ResourceCustody.Container.class::isInstance).map(ResourceCustody.Container.class::cast)
                .map(ResourceCustody.Container::containerId).distinct()
                .map(id -> new ResourceStockSource(owner, id, 0, ResourceStockSource.Phase.HOT, List.of(), io.farfrontier.palemirror.frontier.v3.model.ownership.ContainerExactImage.empty(owner, id), Optional.empty(), 0, Optional.empty())).toList();
        return ResourceStockState.fresh(owner, resources, controllers, ResourceStockSources.fresh(sources));
    }
}
