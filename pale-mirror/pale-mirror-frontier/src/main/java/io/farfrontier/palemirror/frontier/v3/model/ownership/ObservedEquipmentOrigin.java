package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** An existing native item observed in declared settlement storage, never a manufactured output. */
public record ObservedEquipmentOrigin(WorldRegistration registration, ExactEquipmentGenesis source) implements ExactEquipmentOrigin {
    public ObservedEquipmentOrigin {
        Objects.requireNonNull(registration); Objects.requireNonNull(source);
        if (!source.item().condition().usable()) throw new IllegalArgumentException("observed equipment must retain usable native durability");
    }
    @Override public ExactItemStack item() { return source.item(); }
    @Override public ContainerRecord container() { return source.container(); }
    @Override public ContainerSurface surface() { return source.surface(); }
    @Override public Optional<EquipmentContainerMove.Storage> warehouse() { return source.warehouse(); }
    @Override public SurfaceAnchor serviceStation() { return source.serviceStation(); }
    @Override public ExactEquipmentState initial(io.farfrontier.palemirror.frontier.v3.api.WorldId world) {
        if (!registration.owner().world().equals(world)) throw new IllegalArgumentException("observed equipment has another world");
        return source.initial(world);
    }
}
