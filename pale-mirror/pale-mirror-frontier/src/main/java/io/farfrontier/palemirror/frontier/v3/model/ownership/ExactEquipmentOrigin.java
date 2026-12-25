package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.*;

/** Immutable creation provenance, never a declaration of the item's current custody. */
public sealed interface ExactEquipmentOrigin permits ExactEquipmentGenesis, ProducedEquipmentOrigin, ObservedEquipmentOrigin {
    ExactItemStack item();
    ContainerRecord container();
    ContainerSurface surface();
    Optional<EquipmentContainerMove.Storage> warehouse();
    SurfaceAnchor serviceStation();
    default CanonicalOwnerId owner(WorldId world) {return new CanonicalOwnerId(world,CanonicalOwnerId.Kind.EXACT_CUSTODY,item().id());}
    default ExactEquipmentState initial(WorldId world) {
        return ExactEquipmentState.fresh(owner(world),item(),Map.of(new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,item().economicOwnerId()),Set.of(ActorActivityKind.GUARD),
                new CanonicalOwnerId(world,CanonicalOwnerId.Kind.CULTIVATION,item().economicOwnerId()),Set.of(ActorActivityKind.FIELD_HARVEST)));
    }
}
