package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry;
import java.util.*;
import java.util.function.Supplier;

/** Owner-supplied birth inputs. The common controller alone places/inserts the private body.
 * Inventory initialization remains with its resource owners; it cannot admit a live body.
 * Geometry is evaluated only when same-column reconstruction actually needs it.
 */
record FrontierV3ActorBirthFacts(ActorBodyState body, Optional<SurfaceAnchor> firstGrowthSurface,
        Supplier<PedestrianRouteGeometry> reconstructionGeometry,
        Resources resources) {
    @FunctionalInterface interface Resources {
        FrontierV3NativeEffect.Admission prepare(net.minecraft.world.entity.Mob body);
    }
    FrontierV3ActorBirthFacts {
        Objects.requireNonNull(body); Objects.requireNonNull(firstGrowthSurface);
        Objects.requireNonNull(reconstructionGeometry); Objects.requireNonNull(resources);
        if (firstGrowthSurface.isPresent() && body.location().kind() != ActorKind.BIOFORM)
            throw new IllegalArgumentException("only a grown bioform can declare its first growth contact");
    }
}
