package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import java.util.List;
import java.util.Optional;

/** Physical placement provider: no queue, work phase, custody or semantic arrival authority. */
final class FrontierV3BodyPlacement {
    enum Reason { OUTSIDE_SCOPE, CHUNK_UNLOADED, ENTITY_STORAGE_PENDING, NO_EXACT_SUPPORT, SPACE_OCCUPIED, NO_CONNECTED_PATH, OWNER_REJECTED }
    /** An owner grant carries its already planned origin-to-candidate route.
     * An exact grant cannot authorize an alternative; native evidence grants no ownership. */
    record Permission(boolean allowed, List<SurfaceAnchor> connection) {
        Permission { connection = List.copyOf(connection); }
        static Permission exact(boolean allowed) { return new Permission(allowed, List.of()); }
        static Permission connected(List<SurfaceAnchor> route) { return new Permission(true, route); }
    }
    record Rejection(SurfaceAnchor surface, Reason reason) { }
    record Selection(Optional<SurfaceAnchor> surface, List<Rejection> rejections) {
        Selection { rejections = List.copyOf(rejections); }
    }
    private FrontierV3BodyPlacement() { }
    /** Reconstruct only the observed point. A blocked retained point never selects another side. */
    static Selection assessRetained(ServerLevel level, Mob candidate,
            io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact contact,
            io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile profile,
            FrontierV3NavigationScope scope, java.util.function.Function<SurfaceAnchor, Permission> permission) {
        if (candidate.isRemoved() || candidate.level() != level || level.getEntity(candidate.getUUID()) != null)
            throw new IllegalArgumentException("retained placement requires an unpublished live body prototype");
        var surface = contact.support(); var support = new BlockPos(surface.x(), surface.y(), surface.z());
        Reason failure = !scope.permits(surface.support()) ? Reason.OUTSIDE_SCOPE
                : !FrontierV3LoadedWorld.ready(level, support) ? Reason.CHUNK_UNLOADED
                : !level.areEntitiesLoaded(ChunkPos.asLong(support)) ? Reason.ENTITY_STORAGE_PENDING
                : !FrontierV3StandingPosition.supportsContact(level, contact, profile) ? Reason.NO_EXACT_SUPPORT
                : !permission.apply(surface).allowed() ? Reason.OWNER_REJECTED : null;
        if (failure != null) return new Selection(Optional.empty(), List.of(new Rejection(surface, failure)));
        var previous = candidate.position(); boolean onGround = candidate.onGround();
        try {
            candidate.setPos(contact.x(), contact.feetY(), contact.z());
            return available(level, candidate, candidate.getBoundingBox())
                    ? new Selection(Optional.of(surface), List.of())
                    : new Selection(Optional.empty(), List.of(new Rejection(surface, Reason.SPACE_OCCUPIED)));
        } finally {
            candidate.setPos(previous.x, previous.y, previous.z); candidate.setOnGround(onGround);
        }
    }
    static Optional<SurfaceAnchor> select(ServerLevel level, Mob candidate, List<SurfaceAnchor> surfaces,
                                          FrontierV3NavigationScope scope,
                                          java.util.function.BiFunction<ServerLevel, BlockPos, BlockPos> standing) {
        return assess(level, candidate, surfaces, scope, standing).surface();
    }
    static Optional<SurfaceAnchor> select(ServerLevel level, Mob candidate, List<SurfaceAnchor> surfaces,
                                          FrontierV3NavigationScope scope,
                                          java.util.function.BiFunction<ServerLevel, BlockPos, BlockPos> standing,
                                          java.util.function.Function<SurfaceAnchor, Permission> placementPermission) {
        return assess(level, candidate, surfaces, scope, standing, placementPermission).surface();
    }
    static Selection assess(ServerLevel level, Mob candidate, List<SurfaceAnchor> surfaces,
                             FrontierV3NavigationScope scope,
                             java.util.function.BiFunction<ServerLevel, BlockPos, BlockPos> standing) {
        return assess(level, candidate, surfaces, scope, standing, surface -> Permission.exact(true));
    }
    static Selection assess(ServerLevel level, Mob candidate, List<SurfaceAnchor> surfaces,
                             FrontierV3NavigationScope scope,
                             java.util.function.BiFunction<ServerLevel, BlockPos, BlockPos> standing,
                             java.util.function.Function<SurfaceAnchor, Permission> placementPermission) {
        if (candidate.isRemoved() || candidate.level() != level || level.getEntity(candidate.getUUID()) != null)
            throw new IllegalArgumentException("placement selection requires an unpublished live body prototype");
        var previous = candidate.position();
        boolean previousOnGround = candidate.onGround();
        try {
            return probe(level, candidate, surfaces, scope, standing, placementPermission);
        } finally {
            candidate.setPos(previous.x, previous.y, previous.z);
            candidate.setOnGround(previousOnGround);
        }
    }
    /** Probe only an unpublished prototype. Selection never installs a live body's position. */
    private static Selection probe(ServerLevel level, Mob candidate, List<SurfaceAnchor> surfaces,
                             FrontierV3NavigationScope scope,
                             java.util.function.BiFunction<ServerLevel, BlockPos, BlockPos> standing,
                             java.util.function.Function<SurfaceAnchor, Permission> placementPermission) {
        if (surfaces.isEmpty()) throw new IllegalArgumentException("body placement needs an explicit zone");
        List<Rejection> rejected = new java.util.ArrayList<>();
        SurfaceAnchor origin = surfaces.getFirst();
        for (SurfaceAnchor surface : surfaces) {
            BlockPos support = new BlockPos(surface.x(), surface.y(), surface.z());
            if (!scope.permits(surface.support())) { rejected.add(new Rejection(surface, Reason.OUTSIDE_SCOPE)); continue; }
            if (!FrontierV3LoadedWorld.ready(level, support)) { rejected.add(new Rejection(surface, Reason.CHUNK_UNLOADED)); continue; }
            if (!level.areEntitiesLoaded(ChunkPos.asLong(support))) { rejected.add(new Rejection(surface, Reason.ENTITY_STORAGE_PENDING)); continue; }
            BlockPos feet = standing.apply(level, support);
            if (feet == null || !feet.equals(support.above())) { rejected.add(new Rejection(surface, Reason.NO_EXACT_SUPPORT)); continue; }
            var point = FrontierV3SemanticMovement.point(level, surface, candidate.getBbWidth());
            candidate.setPos(point.x, point.y, point.z);
            if (!available(level, candidate, candidate.getBoundingBox())) { rejected.add(new Rejection(surface, Reason.SPACE_OCCUPIED)); continue; }
            // Resolve the current owner's declared dependency before any native proof.
            // PLANNING propagates to that producer; it cannot trigger another main-thread search.
            Permission permission = placementPermission.apply(surface);
            if (!permission.allowed()) { rejected.add(new Rejection(surface, Reason.OWNER_REJECTED)); continue; }
            if (!surface.equals(origin)) {
                BlockPos target = new BlockPos(origin.x(), origin.y() + 1, origin.z());
                if (!FrontierV3LoadedWorld.ready(level, target)) { rejected.add(new Rejection(surface, Reason.CHUNK_UNLOADED)); continue; }
                FrontierV3BodyObservation.refreshGroundContact(level, candidate);
                var route = permission.connection();
                if (route.isEmpty() || !route.getFirst().equals(origin) || !route.getLast().equals(surface)) {
                    rejected.add(new Rejection(surface, Reason.NO_CONNECTED_PATH)); continue;
                }
                var path = FrontierV3PedestrianTraffic.placementPath(level, candidate, target, scope, route);
                if (FrontierV3PhysicalPathPolicy.reject(level, path, scope).isPresent()) { rejected.add(new Rejection(surface, Reason.NO_CONNECTED_PATH)); continue; }
            }
            return new Selection(Optional.of(surface), rejected);
        }
        return new Selection(Optional.empty(), rejected);
    }
    static boolean available(ServerLevel level, Mob candidate, AABB volume) {
        return level.noCollision(candidate, volume) && level.getEntities(candidate, volume.inflate(0.001D),
                entity -> entity instanceof LivingEntity living && living.isAlive() && !living.isSpectator()).isEmpty();
    }
    /** Cheap candidate preference only. Final unpublished-body admission repeats every proof. */
    static boolean available(ServerLevel level, net.minecraft.world.entity.EntityType<?> type, SurfaceAnchor surface) {
        AABB volume = type.getDimensions().makeBoundingBox(FrontierV3SemanticMovement.point(level, surface, type.getDimensions().width()));
        return level.noCollision((net.minecraft.world.entity.Entity) null, volume) && !occupied(level, type, surface);
    }
    static boolean occupied(ServerLevel level, net.minecraft.world.entity.EntityType<?> type, SurfaceAnchor surface) {
        AABB volume = type.getDimensions().makeBoundingBox(FrontierV3SemanticMovement.point(level, surface, type.getDimensions().width()));
        return !level.getEntities((net.minecraft.world.entity.Entity) null, volume.inflate(0.001D),
                entity -> entity instanceof LivingEntity living && living.isAlive() && !living.isSpectator()).isEmpty();
    }
}
