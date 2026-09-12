package io.farfrontier.palemirror.internal.frontier.v3.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.internal.frontier.v3.mixin.FrontierV3LevelRendererAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Bounded read-only local pose series for a named client-rendered body. */
final class FrontierV3PilotMotionObserver {
    private static long actionStartedTick = Long.MIN_VALUE;
    private static int entityRuntimeId = -1;
    private static List<Pose> samples = List.of();
    private static Set<Long> sampledTicks = Set.of();

    private FrontierV3PilotMotionObserver() { }

    static boolean observe(Minecraft minecraft, JsonObject action, long startedTick, int actionStep, String milestone) {
        if (actionStartedTick != startedTick) { reset(); actionStartedTick = startedTick; }
        ResourceLocation expectedType = ResourceLocation.parse(action.get("entityType").getAsString());
        String expectedName = action.has("nameContains") ? action.get("nameContains").getAsString() : "";
        double maximum = action.has("maxDistance") ? action.get("maxDistance").getAsDouble() : 64.0D;
        Vec3 anchor = action.has("anchor") ? position(action.getAsJsonObject("anchor")) : null;
        Entity body = entityRuntimeId < 0
                ? (anchor != null ? FrontierV3TestPilotPresentation.nearestVisibleEntityAt(minecraft, expectedType, anchor, maximum)
                : expectedName.isBlank() ? FrontierV3TestPilotPresentation.nearestVisibleEntity(minecraft, expectedType, maximum)
                : FrontierV3TestPilotPresentation.nearestVisibleNamedEntity(minecraft, expectedType, expectedName, maximum))
                : minecraft.level.getEntity(entityRuntimeId);
        if (!matches(body, expectedType, expectedName)) {
            if ((minecraft.level.getGameTime() - startedTick) * 50L >= action.get("timeoutMs").getAsLong()) {
                throw new IllegalStateException("local named motion body was unavailable: " + expectedType + " " + expectedName);
            }
            return false;
        }
        if (entityRuntimeId < 0) { entityRuntimeId = body.getId(); samples = new ArrayList<>(); sampledTicks = new HashSet<>(); }
        long elapsed = minecraft.level.getGameTime() - startedTick;
        int interval = action.get("sampleEveryTicks").getAsInt();
        long gameTime = minecraft.level.getGameTime();
        if (elapsed % interval == 0L && samples.size() < 256 && sampledTicks.add(gameTime)) {
            // This is a presentation observation, not a new process phase: it records whether
            // the exact retained body is visibly using its normal work animation while held at a
            // station.  The carrier must not relabel an unanimated stationary pose as travel.
            boolean workAnimation = body instanceof LivingEntity living && living.getAttackAnim(1.0F) > 0.0F;
            // The worker's natural work pose looks down at its exact crop while the server's
            // vanilla break overlay is active.  Record the client-visible pose rather than a
            // server phase so a silent stationary actor cannot be relabelled as working.
            boolean workFacingStation = body instanceof LivingEntity && body.getXRot() >= 35.0F;
            // The exact vanilla packet used by the server-owned station action is retained in
            // LevelRenderer by the same entity runtime id.  This only observes client-visible
            // state; it neither reconstructs nor creates a work cue.
            boolean workBreakOverlay = ((FrontierV3LevelRendererAccessor) minecraft.levelRenderer)
                    .frontierV3$destroyingBlocks().containsKey(body.getId());
            samples.add(new Pose(gameTime, body.getX(), body.getY(), body.getZ(), workAnimation, workFacingStation, workBreakOverlay));
        }
        if (elapsed < action.get("durationTicks").getAsLong()) return false;
        emit(action, expectedType, interval, actionStep, milestone); return true;
    }

    static void reset() { actionStartedTick = Long.MIN_VALUE; entityRuntimeId = -1; samples = List.of(); sampledTicks = Set.of(); }

    private static boolean matches(Entity body, ResourceLocation expectedType, String expectedName) {
        return body != null && !body.isRemoved() && BuiltInRegistries.ENTITY_TYPE.getKey(body.getType()).equals(expectedType)
                && (expectedName.isBlank() || body.getCustomName() != null && body.getCustomName().getString().contains(expectedName));
    }

    private static Vec3 position(JsonObject value) {
        return new Vec3(value.get("x").getAsDouble(), value.get("y").getAsDouble(), value.get("z").getAsDouble());
    }

    private static void emit(JsonObject action, ResourceLocation type, int interval, int actionStep, String milestone) {
        JsonObject value = new JsonObject(); value.addProperty("kind", "pilot_motion"); value.addProperty("id", action.get("id").getAsString());
        value.addProperty("status", "ok"); value.addProperty("entityType", type.toString()); value.addProperty("sampleEveryTicks", interval);
        value.addProperty("durationTicks", action.get("durationTicks").getAsLong()); value.addProperty("entityRuntimeId", entityRuntimeId);
        JsonArray values = new JsonArray(); for (Pose pose : samples) { JsonObject sample = new JsonObject(); sample.addProperty("tick", pose.tick());
            sample.addProperty("x", pose.x()); sample.addProperty("y", pose.y()); sample.addProperty("z", pose.z());
            sample.addProperty("workAnimation", pose.workAnimation()); sample.addProperty("workFacingStation", pose.workFacingStation());
            sample.addProperty("workBreakOverlay", pose.workBreakOverlay()); values.add(sample); }
        value.add("samples", values); FrontierV3PilotSessionControl.stampDiagnostic(value, actionStep, milestone);
        PaleMirrorMod.LOGGER.info("PMV3_PILOT_DIAGNOSTIC {}", value);
    }

    private record Pose(long tick, double x, double y, double z, boolean workAnimation, boolean workFacingStation,
                        boolean workBreakOverlay) { }
}
