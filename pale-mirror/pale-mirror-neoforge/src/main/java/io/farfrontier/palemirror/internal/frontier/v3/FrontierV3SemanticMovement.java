package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.SemanticTraversalArrival;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.TraversalCapability;
import io.farfrontier.palemirror.frontier.v3.model.LocalNavigationEnvelope;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Objects;
import java.util.Set;

/**
 * Minecraft provider for {@link SemanticTraversalArrival}.  It reports only exact collision
 * facts for a named retained support.  Local navigation remains an actuator concern and has no
 * arrival or cursor authority.
 */
final class FrontierV3SemanticMovement {
    private FrontierV3SemanticMovement() { }

    static SemanticTraversalArrival.Contract pedestrian(SurfaceAnchor surface) {
        return new SemanticTraversalArrival.Contract(surface, Set.of(TraversalCapability.PEDESTRIAN), 2);
    }

    static SemanticTraversalArrival.Disposition at(ServerLevel level, Mob worker, SurfaceAnchor surface) {
        return SemanticTraversalArrival.evaluate(observe(level, worker, surface), pedestrian(surface));
    }

    static SemanticTraversalArrival.Disposition target(ServerLevel level, Mob worker, SurfaceAnchor surface) {
        return SemanticTraversalArrival.target(targetObservation(level, worker, surface), pedestrian(surface));
    }

    static boolean arrived(ServerLevel level, Mob worker, SurfaceAnchor surface) {
        if (at(level, worker, surface) != SemanticTraversalArrival.Disposition.ARRIVED) return false;
        // A supported feet cell is not proof of final centering. Small pedestrians
        // must clear the preceding column; wider bodies cannot fit a one-block
        // column at all. Require their centre near the station instead, retaining
        // the exact observed support and collision proof above. Occupied physical
        // volumes remain the shared traffic provider's responsibility.
        AABB footprint = worker.getBoundingBox();
        double xTolerance = Math.max(0.125D, (1.0D - footprint.getXsize()) / 2.0D);
        double zTolerance = Math.max(0.125D, (1.0D - footprint.getZsize()) / 2.0D);
        return Math.abs(worker.getX() - (surface.x() + .5D)) <= xTolerance
                && Math.abs(worker.getZ() - (surface.z() + .5D)) <= zTolerance;
    }

    static boolean targetIsNavigable(ServerLevel level, Mob worker, SurfaceAnchor surface) {
        return target(level, worker, surface) == SemanticTraversalArrival.Disposition.IN_PROGRESS;
    }

    /** Goal selection keeps pedestrians soft; shared traffic still forbids entering their bodies. */
    static boolean targetGeometryIsNavigable(ServerLevel level, Mob worker, SurfaceAnchor surface) {
        BlockPos support = block(surface);
        AABB body = worker.getBoundingBox().move(point(level, surface, worker.getBbWidth()).subtract(worker.position()));
        var border = level.getWorldBorder();
        boolean clear = level.noBlockCollision(worker, body) && (!border.isInsideCloseToBorder(worker, body)
                || !net.minecraft.world.phys.shapes.Shapes.joinIsNotEmpty(border.getCollisionShape(),
                    net.minecraft.world.phys.shapes.Shapes.create(body), net.minecraft.world.phys.shapes.BooleanOp.AND));
        return SemanticTraversalArrival.target(new SemanticTraversalArrival.Observation(surface,
                medium(level, support.above()), hasSupport(level, support, worker.getBbWidth()), clear),
                pedestrian(surface)) == SemanticTraversalArrival.Disposition.IN_PROGRESS;
    }

    /**
     * Reports a physical body that is still inside the explicit HOT latitude of one retained
     * edge.  This is deliberately separate from arrival: only {@link #arrived} can advance a
     * canonical cursor.  The observed support comes from Minecraft collision, while the
     * permitted set is derived solely from the immutable current/next canonical bodies.
     */
    static boolean withinRetainedEdgeEnvelope(ServerLevel level, Mob worker, SurfaceAnchor current, SurfaceAnchor next) {
        BlockPos observed = worker.getOnPos();
        return withinRetainedEdgeEnvelope(observed, current, next)
                && level.getFluidState(observed.above()).isEmpty();
    }

    /** Pure retained-support predicate used by the field-edge recurrence guard. */
    static boolean withinRetainedEdgeEnvelope(BlockPos observed, SurfaceAnchor current, SurfaceAnchor next) {
        LocalNavigationEnvelope envelope = LocalNavigationEnvelope.around(current.standingBody(), next.standingBody());
        return envelope.contains(new BlockPosition(observed.getX(), observed.getY(), observed.getZ()));
    }

    static String detail(SemanticTraversalArrival.Disposition disposition) {
        return switch (Objects.requireNonNull(disposition, "arrival disposition")) {
            case ARRIVED -> "arrived";
            case IN_PROGRESS -> "in-progress";
            case BLOCKED_SUPPORT -> "blocked-support";
            case BLOCKED_CLEARANCE -> "blocked-clearance";
            case BLOCKED_MEDIUM -> "blocked-undeclared-medium";
            case OFF_CONTRACT -> "off-contract";
        };
    }

    private static SemanticTraversalArrival.Observation observe(ServerLevel level, Mob worker, SurfaceAnchor expected) {
        var observed = FrontierV3BodyObservation.capture(worker);
        SurfaceAnchor actual = observed.position().supportingSurface();
        boolean exactSupport = observed.support().filter(expected::equals).isPresent();
        // `getOnPos` is Minecraft's collision-authoritative named support.  The volatile
        // onGround flag is reset during ordinary entity/restart hand-off ordering, so treating
        // that flag as a second arrival datum would reject an already exact support fact.
        // Arrival is an observation of this already-supported body, not admission of
        // a hypothetical body at the centre of the block. A passing neighbour cannot
        // undo arrival or turn a prepared station effect into a new movement order.
        // Actual displacement still fails exactSupport; real block/fluid changes still
        // fail clearance. Prospective target occupancy remains checked separately below.
        boolean actualClearance = exactSupport
                && level.getFluidState(block(expected).above()).isEmpty()
                && !level.getBlockCollisions(worker, worker.getBoundingBox()).iterator().hasNext();
        return new SemanticTraversalArrival.Observation(actual, medium(level, worker.blockPosition()),
                exactSupport, actualClearance);
    }

    private static SemanticTraversalArrival.Observation targetObservation(ServerLevel level, Mob worker, SurfaceAnchor surface) {
        BlockPos support = block(surface);
        return new SemanticTraversalArrival.Observation(surface, medium(level, support.above()),
                hasSupport(level, support, worker.getBbWidth()), clear(level, worker, surface));
    }

    private static boolean hasSupport(ServerLevel level, BlockPos support, double width) {
        return FrontierV3NavigationShapes.capture(level, new BlockPosition(support.getX(), support.getY(), support.getZ()))
                .cell().filter(cell -> cell.dry() && io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyGeometry
                        .supportTop(cell.shape(), .5, .5, width).isPresent()).isPresent();
    }

    /** Uses the exact target body volume, so slabs and carpets are valid only when they really support this body. */
    private static boolean clear(ServerLevel level, Mob worker, SurfaceAnchor surface) {
        if (!clearGeometry(level, worker, surface)) return false;
        AABB target = worker.getBoundingBox().move(point(level, surface, worker.getBbWidth()).subtract(worker.position()));
        return level.getEntities(worker, target.inflate(0.001D),
                entity -> entity instanceof LivingEntity living && living.isAlive() && !living.isSpectator()).isEmpty();
    }

    private static boolean clearGeometry(ServerLevel level, Mob worker, SurfaceAnchor surface) {
        BlockPos support = block(surface);
        if (!hasSupport(level, support, worker.getBbWidth()) || !level.getFluidState(support.above()).isEmpty()) return false;
        Vec3 point = point(level, surface, worker.getBbWidth());
        AABB target = worker.getBoundingBox().move(point.subtract(worker.position()));
        // Terrain and hard collision remain mandatory even when a semantic goal is
        // occupied by a pedestrian that the shared traffic owner may ask to yield.
        return level.noCollision(worker, target);
    }

    private static SemanticTraversalArrival.Medium medium(ServerLevel level, BlockPos position) {
        if (level.getFluidState(position).isEmpty()) return SemanticTraversalArrival.Medium.AIR;
        if (level.getFluidState(position).is(net.minecraft.tags.FluidTags.WATER)) return SemanticTraversalArrival.Medium.WATER;
        if (level.getFluidState(position).is(net.minecraft.tags.FluidTags.LAVA)) return SemanticTraversalArrival.Medium.LAVA;
        return SemanticTraversalArrival.Medium.OTHER;
    }

    static Vec3 point(SurfaceAnchor surface) {
        return new Vec3(surface.x() + .5D, surface.y() + 1.0D, surface.z() + .5D);
    }

    /**
     * Returns the physical feet point for one exact semantic support.  The semantic anchor is
     * deliberately still the block coordinate; its physical top is a fact supplied by the
     * shared support provider, not a movement-side Y tolerance.  This matters for farmland,
     * slabs and other legitimate non-full collision shapes: a body standing on their real top
     * must be allowed to take the next retained horizontal edge instead of endlessly trying to
     * lift to the integer cell above the anchor.
     */
    static Vec3 point(ServerLevel level, SurfaceAnchor surface, double width) {
        var cell = FrontierV3NavigationShapes.capture(level, surface.support()).cell();
        var top = cell.isPresent() ? io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyGeometry
                .supportTop(cell.orElseThrow().shape(), .5, .5, width) : java.util.OptionalDouble.empty();
        // The nominal point is only a request coordinate; target admission above
        // rejects missing support. It must never grant an observed arrival.
        return top.isPresent() ? new Vec3(surface.x() + .5D, surface.y() + top.orElseThrow(), surface.z() + .5D)
                : point(surface);
    }

    private static BlockPos block(SurfaceAnchor surface) { return new BlockPos(surface.x(), surface.y(), surface.z()); }
}
