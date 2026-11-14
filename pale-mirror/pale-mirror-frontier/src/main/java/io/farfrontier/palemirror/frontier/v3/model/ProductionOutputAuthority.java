package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.Objects;

/** Explicit installation assignment. A resident count or an item ID never chooses its writer. */
public sealed interface ProductionOutputAuthority permits ProductionOutputAuthority.KernelInventory,ProductionOutputAuthority.Independent {
    record KernelInventory() implements ProductionOutputAuthority { }
    record Independent(WorldRegistration world,CanonicalOwnerId producer) implements ProductionOutputAuthority {
        public Independent {
            Objects.requireNonNull(world);Objects.requireNonNull(producer);
            if(producer.kind()!=CanonicalOwnerId.Kind.PRODUCTION_STATION || !producer.world().equals(world.owner().world()))
                throw new IllegalArgumentException("station output publisher lacks its complete registered production owner");
        }
    }
}
