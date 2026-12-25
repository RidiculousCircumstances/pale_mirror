package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.BodyPosition;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;

import java.util.Optional;

/** Entity-save witness of the same observation, bound to vanilla's exact serialized pose. */
public final class FrontierV3BodyObservationSave {
    static final String KEY = "pm_v3_body_observation";
    // Vanilla deserializes entity chunks off the server thread; join consumes
    // this witness on the server thread. Values never retain their weak key.
    private static final java.util.Map<Entity, LoadedPose> LOADED_POSES =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private FrontierV3BodyObservationSave() { }

    public static void beforeRemoval(Entity entity, Entity.RemovalReason reason) {
        FrontierV3BodyObservation.beforeRemoval(entity, reason);
    }

    public static void observe(Entity entity, CompoundTag saved) {
        if (!(entity instanceof Mob) || !(entity.level() instanceof ServerLevel)
                || !entity.getPersistentData().contains(FrontierV3ActorCarrierComposition.ACTOR_KEY, Tag.TAG_STRING)) return;
        var observation = FrontierV3BodyObservation.captureForDeparture(entity);
        saved.put(KEY, encode(observation, entity.getX(), entity.getY(), entity.getZ()));
        FrontierV3ActorPocketEvidence.observeSave(entity,saved);
    }

    /** Retain the existing save witness only for the exact loaded physical pose. */
    public static void observeLoad(Entity entity, CompoundTag saved) {
        LOADED_POSES.remove(entity);
        if (!(entity instanceof Mob) || !(entity.level() instanceof ServerLevel)) return;
        FrontierV3ActorPocketEvidence.observeLoad(entity,saved);
        read(saved, entity.getX(), entity.getY(), entity.getZ()).ifPresent(position ->
                LOADED_POSES.put(entity, new LoadedPose(entity.getX(), entity.getY(), entity.getZ(), position,
                        readDepartureContact(saved,entity.getX(),entity.getY(),entity.getZ()), saved.getCompound(KEY).copy())));
    }

    /** Historical return comparison only. Current health, identity and inventories remain freshly serialized. */
    static void preserveLoadedObservation(Entity entity, CompoundTag saved) {
        var loaded = LOADED_POSES.get(entity);
        if (loaded != null) loaded.preserve(saved, entity.getX(), entity.getY(), entity.getZ());
    }

    static BodyPosition returnedPosition(Entity entity) {
        var saved = LOADED_POSES.get(entity);
        if (saved != null && saved.matches(entity.getX(), entity.getY(), entity.getZ())) return saved.position();
        // A same-object live return has no deserialization witness. Observe its
        // current pose; neither path certifies current support or work arrival.
        LOADED_POSES.remove(entity);
        return FrontierV3BodyObservation.capture(entity).position();
    }

    static Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact> returnedDepartureContact(Entity entity) {
        var saved=LOADED_POSES.get(entity);
        if(saved!=null && saved.matches(entity.getX(),entity.getY(),entity.getZ()))return saved.departureContact();
        return FrontierV3BodyObservation.capture(entity).departureContact();
    }
    static Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose> returnedDeparturePose(Entity entity,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId id) {
        var saved=LOADED_POSES.get(entity);
        if(saved!=null&&saved.matches(entity.getX(),entity.getY(),entity.getZ())) {
            if(saved.observation().getInt("kind")==2)return Optional.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose.transit(id,
                    new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(entity.getX(),entity.getY(),entity.getZ())));
            return saved.departureContact().map(contact->new io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose(id,contact));
        }
        return FrontierV3BodyObservation.departurePose(entity,id,FrontierV3BodyObservation.capture(entity));
    }
    record LoadedPose(double x, double y, double z, BodyPosition position,
            Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact> departureContact, CompoundTag observation) {
        LoadedPose { observation = observation.copy(); }
        boolean matches(double currentX, double currentY, double currentZ) {
            return Double.compare(x, currentX) == 0 && Double.compare(y, currentY) == 0 && Double.compare(z, currentZ) == 0;
        }
        boolean preserve(CompoundTag saved, double currentX, double currentY, double currentZ) {
            if (!matches(currentX, currentY, currentZ)) return false;
            saved.put(KEY, observation.copy()); return true;
        }
    }

    static CompoundTag encode(FrontierV3BodyObservation.Observation observation, double x, double y, double z) {
        var tag = new CompoundTag();
        tag.putInt("version", 2);
        tag.putInt("kind", observation.support().isPresent() ? 1 : 2);
        tag.putInt("bodyX", observation.position().x());
        tag.putInt("bodyY", observation.position().y());
        tag.putInt("bodyZ", observation.position().z());
        tag.putDouble("poseX", x); tag.putDouble("poseY", y); tag.putDouble("poseZ", z);
        tag.putBoolean("hasDepartureContact",observation.departureContact().isPresent());
        observation.departureContact().ifPresent(point->{tag.putDouble("contactX",point.x());tag.putDouble("contactY",point.feetY());tag.putDouble("contactZ",point.z());});
        return tag;
    }

    static Optional<BodyPosition> read(CompoundTag saved, double x, double y, double z) {
        if (!saved.contains(KEY, Tag.TAG_COMPOUND)) return Optional.empty();
        var tag = saved.getCompound(KEY);
        if (!tag.contains("version", Tag.TAG_INT) || tag.getInt("version") != 2
                || !tag.contains("kind", Tag.TAG_INT) || (tag.getInt("kind") != 1 && tag.getInt("kind") != 2)
                || !tag.contains("bodyX", Tag.TAG_INT) || !tag.contains("bodyY", Tag.TAG_INT)
                || !tag.contains("bodyZ", Tag.TAG_INT) || !tag.contains("poseX", Tag.TAG_DOUBLE)
                || !tag.contains("poseY", Tag.TAG_DOUBLE) || !tag.contains("poseZ", Tag.TAG_DOUBLE)
                || Double.compare(tag.getDouble("poseX"), x) != 0
                || Double.compare(tag.getDouble("poseY"), y) != 0
                || Double.compare(tag.getDouble("poseZ"), z) != 0 || !tag.contains("hasDepartureContact",Tag.TAG_BYTE)) return Optional.empty();
        var position=new BodyPosition(tag.getInt("bodyX"), tag.getInt("bodyY"), tag.getInt("bodyZ"));
        if(tag.getBoolean("hasDepartureContact")) {
            if(tag.getInt("kind")!=1 || !tag.contains("contactX",Tag.TAG_DOUBLE) || !tag.contains("contactY",Tag.TAG_DOUBLE)
                    || !tag.contains("contactZ",Tag.TAG_DOUBLE) || Double.compare(tag.getDouble("contactX"),x)!=0
                    || Double.compare(tag.getDouble("contactY"),y)!=0 || Double.compare(tag.getDouble("contactZ"),z)!=0)return Optional.empty();
            try {new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(position.supportingSurface(),x,y,z);}
            catch(IllegalArgumentException invalid){return Optional.empty();}
        }
        return Optional.of(position);
    }
    static Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact> readDepartureContact(CompoundTag saved,double x,double y,double z) {
        return read(saved,x,y,z).filter(ignored->saved.getCompound(KEY).getBoolean("hasDepartureContact"))
                .map(position->new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(position.supportingSurface(),x,y,z));
    }

    static Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose> readDeparturePose(CompoundTag saved,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId body, double x, double y, double z) {
        if (read(saved, x, y, z).isEmpty()) return Optional.empty();
        if (saved.getCompound(KEY).getInt("kind") == 2)
            return Optional.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose.transit(body,
                    new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(x, y, z)));
        return readDepartureContact(saved, x, y, z).map(contact ->
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose(body, contact));
    }
}
