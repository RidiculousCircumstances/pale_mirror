package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.BodyPosition;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.util.Objects;
import java.util.Optional;

/** One conversion boundary for physical pedestrian poses, never a goal-arrival oracle. */
final class FrontierV3BodyObservation {
    /** Exact physical evidence only; neither a historical canonical pose nor a body owner. */
    private static final java.util.Map<Entity, DepartingContact> DEPARTING_CONTACTS = new java.util.WeakHashMap<>();
    private static final java.util.Map<Entity, Observation> UNLOADING_CONTACTS = new java.util.WeakHashMap<>();
    private FrontierV3BodyObservation() { }

    static Observation capture(Entity body) {
        Objects.requireNonNull(body, "physical body");
        var support = body.getOnPos();
        if (body.getVehicle() instanceof FrontierV3SeatCarrier) support = body.getVehicle().blockPosition();
        if (body.level() instanceof ServerLevel level) {
            // hasChunkAt tests the ticket level, not the physical presence of the full
            // chunk. A hidden body's final save may precede the actual terrain unload.
            // Observe the available object without requesting a ticket or generation.
            var chunk = level.getChunkSource().getChunkNow(body.getBlockX() >> 4, body.getBlockZ() >> 4);
            if (chunk != null) {
                var observation = capture(body, chunk, support);
                if (observation.support().isPresent()) { remember(body, observation); return observation; }
            }
            var hinted = level.getChunkSource().getChunkNow(support.getX() >> 4, support.getZ() >> 4);
            if (hinted != null && hinted != chunk) {
                var observation = capture(body, hinted, support);
                if (observation.support().isPresent()) remember(body, observation);
                return observation;
            }
        }
        return unsupported(body);
    }

    static Observation capture(Entity body, net.minecraft.world.level.BlockGetter geometry,
                                       net.minecraft.core.BlockPos support) {
        // Terrain-unload callers also carry getOnPos, which points below a seated
        // passenger's lowered feet. Its verified carrier owns the contact hint.
        if (body.getVehicle() instanceof FrontierV3SeatCarrier) support = body.getVehicle().blockPosition();
        if (body.getVehicle() instanceof FrontierV3SeatCarrier || body.getPose() == net.minecraft.world.entity.Pose.SLEEPING)
            return contact(body, geometry, support);
        // Minecraft's cached getOnPos is a hint, not a second coordinate authority.
        // A moved body may still name its previous support. Resolve its actual
        // centre column against collision, including fractional/protruding tops.
        int feet = (int) Math.floor(body.getBoundingBox().minY);
        for (int y = feet; y >= feet - 2; y--) {
            var candidate = new net.minecraft.core.BlockPos(body.getBlockX(), y, body.getBlockZ());
            if (geometry instanceof net.minecraft.world.level.chunk.LevelChunk chunk
                    && !chunk.getPos().equals(new net.minecraft.world.level.ChunkPos(candidate))) continue;
            var result = contact(body, geometry, candidate);
            if (result.support().isPresent()) return result;
        }
        // A real footprint may overhang its centre cell. Keep the native hint
        // only when the current centre column has no supported contact.
        return contact(body, geometry, support);
    }

    private static Observation contact(Entity body, net.minecraft.world.level.BlockGetter geometry,
                                       net.minecraft.core.BlockPos support) {
        if (geometry instanceof net.minecraft.world.level.chunk.LevelChunk chunk
                && !chunk.getPos().equals(new net.minecraft.world.level.ChunkPos(support))) return unsupported(body);
        if(FrontierV3RestingPose.at(body,geometry,support)
                || body.getVehicle() instanceof FrontierV3SeatCarrier seat && seat.contactEvidence(body,geometry,support)){
            var surface=SurfaceAnchor.at(support.getX(),support.getY(),support.getZ());
            return new Observation(surface.standingBody(),Optional.of(surface));
        }
        var collision = geometry.getBlockState(support).getCollisionShape(geometry, support);
        var bounds = body.getBoundingBox();
        var contactTop = collision.toAabbs().stream()
                .filter(box -> bounds.maxX > support.getX() + box.minX && bounds.minX < support.getX() + box.maxX
                        && bounds.maxZ > support.getZ() + box.minZ && bounds.minZ < support.getZ() + box.maxZ)
                .mapToDouble(box -> support.getY() + box.maxY).max();
        // Fluid inside a supporting block is not immersion above its top.
        // Keep the whole fluid cell excluded below that plane, matching the
        // retained navigation medium; a submerged lower slab grants no dry pose.
        boolean dryFeet=geometry.getFluidState(support).isEmpty() || bounds.minY>=support.getY()+1.0D-1e-7;
        if (!collision.isEmpty() && dryFeet
                && geometry.getFluidState(support.above()).isEmpty()
                && contactTop.isPresent() && Math.abs(bounds.minY - contactTop.orElseThrow()) <= 0.1D) {
            var surface = SurfaceAnchor.at(support.getX(), support.getY(), support.getZ());
            return new Observation(surface.standingBody(), Optional.of(surface), departureContact(body,geometry,surface));
        }
        return unsupported(body);
    }

    /** Keep a real sub-cell pose only when a centred representation is insufficient.
     * Reads the supplied collision snapshot; a chunk border is unknown, never a load. */
    private static Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact> departureContact(
            Entity body,net.minecraft.world.level.BlockGetter geometry,SurfaceAnchor support) {
        if(body.isPassenger())return Optional.empty();
        var point=new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(support,body.getX(),body.getY(),body.getZ());
        // contact() already proved current footprint support. At a descending
        // edge the centre can enter another column before leaving that support.
        // Recentring would erase the actual native residency boundary crossing.
        if(body.getX()<support.x() || body.getX()>support.x()+1
                || body.getZ()<support.z() || body.getZ()>support.z()+1)return Optional.of(point);
        if(body.getX()==support.x()+.5 && body.getZ()==support.z()+.5)return Optional.empty();
        var floor=new net.minecraft.core.BlockPos(support.x(),support.y(),support.z());
        boolean centreSupported=geometry.getBlockState(floor).getCollisionShape(geometry,floor).toAabbs().stream().anyMatch(box->
                box.minX<=.5 && box.maxX>=.5 && box.minZ<=.5 && box.maxZ>=.5
                        && Math.abs(support.y()+box.maxY-body.getY())<=1e-7);
        if(!centreSupported)return Optional.of(point);
        var centered=body.getBoundingBox().move(support.x()+.5-body.getX(),0,support.z()+.5-body.getZ());
        for(int x=(int)Math.floor(centered.minX)-1;x<=(int)Math.floor(centered.maxX-1e-7)+1;x++)
            for(int z=(int)Math.floor(centered.minZ)-1;z<=(int)Math.floor(centered.maxZ-1e-7)+1;z++)
                for(int y=(int)Math.floor(centered.minY)-1;y<=(int)Math.floor(centered.maxY-1e-7)+1;y++) {
                    var pos=new net.minecraft.core.BlockPos(x,y,z);
                    if(geometry instanceof net.minecraft.world.level.chunk.LevelChunk chunk
                            && !chunk.getPos().equals(new net.minecraft.world.level.ChunkPos(pos)))return Optional.of(point);
                    for(var box:geometry.getBlockState(pos).getCollisionShape(geometry,pos).toAabbs())
                        if(box.move(x,y,z).intersects(centered))return Optional.of(point);
                }
        return Optional.empty();
    }

    private static void remember(Entity body, Observation observation) {
        DEPARTING_CONTACTS.put(body, new DepartingContact(body.getX(), body.getY(), body.getZ(), observation));
    }

    private static Observation unsupported(Entity body) {
        // A falling/swimming pose is a spatial cell, not evidence of a supporting block.
        return new Observation(new BodyPosition(body.getBlockX(), body.getBlockY(), body.getBlockZ()), Optional.empty());
    }
    static Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose> departurePose(
            Entity body,io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId id,Observation observation) {
        if(observation.support().isEmpty())return Optional.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose.transit(id,
                new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(body.getX(),body.getY(),body.getZ())));
        return observation.departureContact().map(contact->new io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose(id,contact));
    }

    /** ChunkMap supplies the final actual terrain before saving/unloading its geometry.
     * Entity sections may already be HIDDEN: global UUID lookup cannot enumerate them.
     * Keep only a primitive, object-bound contact; never retain a chunk or load one.
     */
    static void observeTerrainDeparture(Entity body, net.minecraft.world.level.chunk.LevelChunk chunk) {
        var support = body.getOnPos();
        if (body.level() != chunk.getLevel() || !new net.minecraft.world.level.ChunkPos(support).equals(chunk.getPos())) return;
        var observation = capture(body, chunk, support);
        if (observation.support().isPresent()) {
            remember(body, observation);
        } else DEPARTING_CONTACTS.remove(body);
    }

    /** Storage and final removal share the same pre-detachment observation.
     * A loaded column is always observed afresh: cached contact cannot hide changed terrain.
     * Motion after the terrain callback invalidates the witness, rather than rounding feet Y.
     * Once native removal starts, its frozen tree observation excludes cleanup dismounts.
     */
    static Observation captureForDeparture(Entity body) {
        if (body.getRemovalReason() == Entity.RemovalReason.UNLOADED_TO_CHUNK) {
            var unloading = UNLOADING_CONTACTS.get(body);
            if (unloading != null) return unloading;
        }
        var support = body.getOnPos();
        var current = capture(body);
        if (current.support().isPresent()) return current;
        if (!(body.level() instanceof ServerLevel level)
                || level.getChunkSource().getChunkNow(support.getX() >> 4, support.getZ() >> 4) != null) return current;
        var chunks = level.getChunkSource().chunkMap;
        long column = net.minecraft.world.level.ChunkPos.asLong(support);
        var holder = chunks.getVisibleChunkIfPresent(column);
        if (holder == null) holder = ((io.farfrontier.palemirror.internal.frontier.v3.mixin.FrontierV3UnloadingTerrainAccessor)
                chunks).frontierV3$getPendingUnloads().get(column);
        // A status downgrade hides FULL from getChunkNow, but the actual ready full
        // object remains vanilla's save source. This read never joins a future or loads.
        if (holder != null && holder.getLatestChunk() instanceof net.minecraft.world.level.chunk.LevelChunk unloading)
            return capture(body, unloading, support);
        var retained = DEPARTING_CONTACTS.get(body);
        return retained != null && retained.matches(body.getX(), body.getY(), body.getZ())
                ? retained.observation() : unsupported(body);
    }

    /** Vanilla saves a vehicle tree before removing its root. Root removal then
     * dismounts and relocates living passengers before their own removal callback.
     * Freeze that exact pre-detachment observation for this native unload only.
     */
    static void beforeRemoval(Entity root, Entity.RemovalReason reason) {
        if (reason != Entity.RemovalReason.UNLOADED_TO_CHUNK || !(root.level() instanceof ServerLevel)) return;
        root.getPassengersAndSelf().filter(entity -> entity instanceof net.minecraft.world.entity.Mob
                && entity.getPersistentData().contains(FrontierV3ActorCarrierComposition.ACTOR_KEY, 8))
                .forEach(entity -> {
                    if (!UNLOADING_CONTACTS.containsKey(entity)) UNLOADING_CONTACTS.put(entity, captureForDeparture(entity));
                });
    }

    static void forgetDeparture(Entity body) { DEPARTING_CONTACTS.remove(body); UNLOADING_CONTACTS.remove(body); }

    record DepartingContact(double x, double y, double z, Observation observation) {
        DepartingContact {
            Objects.requireNonNull(observation);
            if (observation.support().isEmpty()) throw new IllegalArgumentException("departure contact requires observed support");
        }
        boolean matches(double actualX, double actualY, double actualZ) {
            return Double.compare(x, actualX) == 0 && Double.compare(y, actualY) == 0 && Double.compare(z, actualZ) == 0;
        }
    }

    static BodyPosition position(Entity body) { return capture(body).position(); }

    /** GroundPathNavigation requires current contact even for a newly created NoAI body. */
    static void refreshGroundContact(ServerLevel level, net.minecraft.world.entity.Mob body) {
        body.setOnGround(hasDryContact(level, body.getBoundingBox()));
    }

    /** Physical support belongs to the footprint, not necessarily its centre column.
     * Reads already loaded terrain only; side walls and blocks below a gap are not contact. */
    static boolean hasDryContact(ServerLevel level, net.minecraft.world.phys.AABB bounds) {
        int y = (int) Math.floor(bounds.minY - 0.000001D);
        boolean contact = false;
        for (int x = (int) Math.floor(bounds.minX + 0.000001D); x <= (int) Math.floor(bounds.maxX - 0.000001D); x++)
            for (int z = (int) Math.floor(bounds.minZ + 0.000001D); z <= (int) Math.floor(bounds.maxZ - 0.000001D); z++) {
                var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null) return false;
                var support = new net.minecraft.core.BlockPos(x, y, z);
                if (!chunk.getFluidState(support).isEmpty() || !chunk.getFluidState(support.above()).isEmpty()) return false;
                for (var box : chunk.getBlockState(support).getCollisionShape(chunk, support).toAabbs())
                    if (bounds.maxX > x + box.minX && bounds.minX < x + box.maxX
                            && bounds.maxZ > z + box.minZ && bounds.minZ < z + box.maxZ
                            && Math.abs(bounds.minY - (y + box.maxY)) <= 0.01D) contact = true;
            }
        return contact;
    }

    record Observation(BodyPosition position, Optional<SurfaceAnchor> support,
            Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact> departureContact) {
        Observation(BodyPosition position,Optional<SurfaceAnchor> support){this(position,support,Optional.empty());}
        Observation {
            Objects.requireNonNull(position, "observed body position");
            Objects.requireNonNull(support, "observed support");
            Objects.requireNonNull(departureContact,"observed sub-cell contact");
            if(departureContact.filter(point->!support.equals(Optional.of(point.support()))).isPresent())
                throw new IllegalArgumentException("departure contact has foreign support");
            if (support.isPresent() && !support.orElseThrow().standingBody().equals(position))
                throw new IllegalArgumentException("observed body disagrees with collision support");
        }

        Optional<BodyPosition> supportedBody() { return support.map(SurfaceAnchor::standingBody); }
    }
}
