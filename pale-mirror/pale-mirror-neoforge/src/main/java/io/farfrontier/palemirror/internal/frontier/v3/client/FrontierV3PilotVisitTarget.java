package io.farfrontier.palemirror.internal.frontier.v3.client;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;
import java.util.Optional;

/**
 * The pilot's explicit bridge between a canonical body cell and a client observation.
 * A resource-site crop slot is the canonical standing body cell; its support is the crop cell
 * below.  The pilot may normalize Minecraft's reported block position only against that same
 * independently typed support observation.  It never changes the semantic body target.
 */
record FrontierV3PilotVisitTarget(BlockPos teleportAnchor, BlockPos expectedClientFeet, Optional<Vec3> exactPosition) {
    FrontierV3PilotVisitTarget {
        Objects.requireNonNull(teleportAnchor, "teleport anchor");
        Objects.requireNonNull(expectedClientFeet, "expected client feet");
        Objects.requireNonNull(exactPosition, "native point declaration");
        if(exactPosition.isPresent() && !BlockPos.containing(exactPosition.orElseThrow()).equals(teleportAnchor))
            throw new IllegalArgumentException("native point lost its containing cell");
    }

    static FrontierV3PilotVisitTarget fromSemanticBody(BlockPos body) {
        BlockPos semanticBody = Objects.requireNonNull(body, "semantic body");
        return new FrontierV3PilotVisitTarget(semanticBody, semanticBody, Optional.empty());
    }

    static FrontierV3PilotVisitTarget fromClientFeet(BlockPos clientFeet) {
        BlockPos feet = Objects.requireNonNull(clientFeet, "client feet");
        return new FrontierV3PilotVisitTarget(feet, feet, Optional.empty());
    }
    static FrontierV3PilotVisitTarget fromNativePoint(Vec3 point) {
        if(!Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z))
            throw new IllegalArgumentException("nonfinite native visit point");
        var cell=BlockPos.containing(point);
        return new FrontierV3PilotVisitTarget(cell,cell,Optional.of(point));
    }
    FrontierV3PilotVisitTarget offset(int x,int y,int z) {
        return new FrontierV3PilotVisitTarget(teleportAnchor.offset(x,y,z),expectedClientFeet.offset(x,y,z),
                exactPosition.map(point->point.add(x,y,z)));
    }
    boolean exactPointReached(Vec3 observed) {
        return exactPosition.map(point->point.distanceToSqr(observed)<=1.0e-12).orElse(true);
    }

    /**
     * Converts only a client observation, never the declared semantic target.  The one-cell
     * reported-position quirk is admissible solely when the independently queried supporting
     * surface still proves the canonical body's support.  A player actually one cell low has a
     * different support and is rejected rather than silently shifted into success.
     */
    BlockPos normalizeObservation(BlockPos reportedBody, BlockPos observedSupport) {
        BlockPos reported = Objects.requireNonNull(reportedBody, "reported client body");
        BlockPos support = Objects.requireNonNull(observedSupport, "observed client support");
        if (reported.equals(expectedClientFeet) && support.equals(expectedClientFeet.below())) return expectedClientFeet;
        if (reported.equals(expectedClientFeet.below()) && support.equals(expectedClientFeet.below())) return expectedClientFeet;
        return reported;
    }
}
