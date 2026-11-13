package io.farfrontier.palemirror.internal.frontier.v3.client;

import com.google.gson.JsonObject;
import io.farfrontier.palemirror.PaleMirrorMod;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** One ordinary door intervention, correlated to an observed native reload, never a synthetic shot. */
final class FrontierV3PilotRangedCover {
    private int phase;
    private long attempt, startedAt, receipt;
    private String body;
    private BlockPos door;
    private boolean placed;
    private FrontierV3PilotItemActions opening;

    boolean sample(Minecraft minecraft, JsonObject action) {
        String id = action.get("workerId").getAsString();
        var observed = FrontierV3TestPilotClient.diagnostics.get(new FrontierV3TestPilotClient.DiagnosticIdentity("actor", id));
        long now = System.nanoTime();
        if (now - FrontierV3TestPilotClient.diagnosticWaitRequestNanos >= 100_000_000L) {
            minecraft.player.connection.sendCommand("pale_mirror v3 inspect actor " + id);
            FrontierV3TestPilotClient.diagnosticWaitRequestNanos = now;
        }
        if (observed == null || !FrontierV3TestPilotClient.fresh(observed)) return false;
        var current = observed.value();
        if (phase == 0) {
            if (!current.has("combatRangedNativePreparation") || !current.get("combatRangedNativePreparation").isJsonObject()) return false;
            var preparation = current.getAsJsonObject("combatRangedNativePreparation");
            if (!preparation.get("clear").getAsBoolean() || !"READY".equals(current.get("combatRangedPhase").getAsString())) return false;
            if (!cost(current, 32, 0)) throw new IllegalStateException("cover input was already spent: " + current);
            attempt = preparation.get("attempt").getAsLong(); startedAt = preparation.get("startedAt").getAsLong(); receipt = observed.receiptSequence();
            body = current.getAsJsonObject("physicalAdmission").get("entityUuid").getAsString();
            Entity shooter = null;
            for (var entity : minecraft.level.entitiesForRendering()) if (entity.getUUID().toString().equals(body)) shooter = entity;
            if (shooter == null) throw new IllegalStateException("cover shooter is not received: " + body);
            var placement = placement(minecraft, shooter);
            if (placement == null) throw new IllegalStateException("cover preparation has no reachable supported door crossing the actual firing ray");
            door = placement.position(); minecraft.player.setYRot(placement.yaw());
            phase = 1; publish("BOUND", current);
            // Let vanilla send this real player rotation before the placement packet;
            // DoorBlock derives facing and hinge from that same placement context.
            return false;
        }
        if (!body.equals(current.getAsJsonObject("physicalAdmission").get("entityUuid").getAsString()))
            throw new IllegalStateException("cover subject body changed during the intervention: " + current);
        if (phase <= 2) {
            if (!samePreparation(current, attempt, startedAt) || !cost(current, 32, 0))
                throw new IllegalStateException("cover lost the bound unspent native reload: " + current);
            if (phase == 1) {
                var result = FrontierV3PilotItemActions.place(minecraft, door, ResourceLocation.parse("minecraft:oak_door"), placed);
                placed = result.attempted(); if (!result.complete()) return false;
                phase = 2;
            }
            if (observed.receiptSequence() <= receipt || current.getAsJsonObject("combatRangedNativePreparation").get("clear").getAsBoolean()) return false;
            publish("BLOCKED_UNSPENT", current);
            var use = new JsonObject(); use.addProperty("item", "minecraft:air"); use.addProperty("uses", 1);
            use.addProperty("observeProperty", "open"); use.addProperty("observeTicks", 2);
            var expected = new com.google.gson.JsonArray(); expected.add("false"); expected.add("true"); use.add("expectedValues", expected);
            opening = new FrontierV3PilotItemActions(use); phase = 3;
        }
        if (phase == 3) { if (!opening.use(minecraft, door)) return false; phase = 4; publish("OPEN_ACKNOWLEDGED", current); }
        if (phase == 4 && current.get("combatLastRangedAttempt").getAsLong() >= attempt) {
            if (current.get("combatLastRangedAttempt").getAsLong() != attempt || !"APPLIED".equals(current.get("combatLastRangedOutcome").getAsString())
                    || !cost(current, 31, 1)) throw new IllegalStateException("cover did not close the same shot with one cost: " + current);
            publish("APPLIED_ONCE", current); return true;
        }
        return false;
    }
    static boolean samePreparation(JsonObject current, long attempt, long start) {
        var value = current.get("combatRangedNativePreparation");
        return value != null && value.isJsonObject() && value.getAsJsonObject().get("attempt").getAsLong() == attempt
                && value.getAsJsonObject().get("startedAt").getAsLong() == start;
    }
    private static boolean cost(JsonObject current, int arrows, int damage) {
        return current.get("guardOwnedArrows").getAsInt() == arrows && current.get("guardNativeArrows").getAsInt() == arrows
                && current.get("guardWeaponDamage").getAsInt() == damage;
    }
    private record Placement(BlockPos position, float yaw) { }
    private static Placement placement(Minecraft minecraft, Entity shooter) {
        Vec3 from = shooter.getEyePosition(), to = minecraft.player.getBoundingBox().getCenter();
        float previousYaw = minecraft.player.getYRot();
        try {
            for (double distance = 1.25; distance <= 3; distance += .125) {
                var point = to.add(from.subtract(to).normalize().scale(distance));
                var pos = new BlockPos((int) Math.floor(point.x), minecraft.player.blockPosition().getY(), (int) Math.floor(point.z));
                if (!FrontierV3ClientChunkReadiness.received(minecraft.level, pos) || !minecraft.level.getBlockState(pos).isAir()
                        || !minecraft.level.getBlockState(pos.above()).isAir()
                        || !minecraft.level.getBlockState(pos.below()).isFaceSturdy(minecraft.level, pos.below(), Direction.UP)
                        || minecraft.player.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(pos).expandTowards(0, 1, 0))) continue;
                for (var facing : Direction.Plane.HORIZONTAL) {
                    minecraft.player.setYRot(facing.toYRot());
                    var context = new BlockPlaceContext(minecraft.player, InteractionHand.MAIN_HAND, new ItemStack(Blocks.OAK_DOOR),
                            new BlockHitResult(Vec3.atCenterOf(pos.below()).add(0, .5, 0), Direction.UP, pos.below(), false));
                    var closed = Blocks.OAK_DOOR.getStateForPlacement(context);
                    if (closed == null || closed.getValue(DoorBlock.OPEN)) continue;
                    var open = closed.setValue(DoorBlock.OPEN, true);
                    if ((closed.getCollisionShape(minecraft.level, pos).clip(from, to, pos) != null
                            || closed.getCollisionShape(minecraft.level, pos.above()).clip(from, to, pos.above()) != null)
                            && open.getCollisionShape(minecraft.level, pos).clip(from, to, pos) == null
                            && open.getCollisionShape(minecraft.level, pos.above()).clip(from, to, pos.above()) == null)
                        return new Placement(pos, facing.toYRot());
                }
            }
            return null;
        } finally { minecraft.player.setYRot(previousYaw); }
    }
    private void publish(String stage, JsonObject observed) {
        var value = new JsonObject(); value.addProperty("stage", stage); value.addProperty("attempt", attempt);
        value.addProperty("startedAt", startedAt); value.addProperty("body", body);
        var position = new JsonObject(); position.addProperty("x", door.getX()); position.addProperty("y", door.getY()); position.addProperty("z", door.getZ());
        value.add("door", position); value.add("observed", observed);
        PaleMirrorMod.LOGGER.info("PMV3_PILOT_RANGED_COVER {}", value);
    }
}
