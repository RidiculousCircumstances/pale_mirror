package com.vibecraft.client;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/** Client-thread-only adapter: external decisions become ordinary local-player input. */
final class CombatControl {
    private static final long INPUT_LEASE_NANOS = 300_000_000L;
    private static Session active;
    private static String stopped = "not_started";

    private CombatControl() { }

    static JsonObject observe(JsonObject request) {
        Minecraft mc = requireWorld();
        UUID targetId = UUID.fromString(request.get("target_uuid").getAsString());
        JsonObject result = new JsonObject();
        result.addProperty("tick", mc.player.tickCount);
        result.addProperty("dimension", mc.level.dimension().location().toString());
        result.addProperty("game_mode", mc.gameMode.getPlayerMode().getName());
        result.add("player", describe(mc.player));
        LivingEntity target = find(mc, targetId);
        result.add("target", target == null ? JsonNull.INSTANCE : describe(target));
        result.addProperty("line_of_sight", target != null && mc.player.hasLineOfSight(target));
        result.addProperty("cooldown", mc.player.getAttackStrengthScale(0));
        result.addProperty("active", active != null);
        result.addProperty("stop_reason", stopped);
        if (active != null) {
            result.addProperty("session", active.id.toString());
            result.addProperty("attack_packets", active.attacks);
        }
        return result;
    }

    static JsonObject begin(Object owner, JsonObject request) {
        Minecraft mc = requireWorld();
        if (active != null) throw new IllegalStateException("A combat session is already active");
        if (!mc.player.getUUID().toString().equals(request.get("player_uuid").getAsString())
                || !mc.level.dimension().location().toString().equals(request.get("dimension").getAsString()))
            throw new IllegalArgumentException("Player or dimension changed");
        if (!"survival".equals(mc.gameMode.getPlayerMode().getName()))
            throw new IllegalStateException("Combat requires the disposable survival player");
        UUID targetId = UUID.fromString(request.get("target_uuid").getAsString());
        LivingEntity target = find(mc, targetId);
        if (target == null || target == mc.player || !target.isAlive())
            throw new IllegalArgumentException("Selected living target is not received within 16 blocks");
        int duration = request.get("duration_ms").getAsInt();
        if (duration < 1000 || duration > 30000) throw new IllegalArgumentException("Duration must be 1000..30000 ms");
        active = new Session(owner, UUID.randomUUID(), mc.player.getUUID(), targetId,
                mc.getConnection(), mc.level, System.nanoTime() + duration * 1_000_000L);
        stopped = "";
        JsonObject result = new JsonObject();
        result.addProperty("session", active.id.toString());
        result.addProperty("lease_ms", INPUT_LEASE_NANOS / 1_000_000L);
        return result;
    }

    static JsonObject input(Object owner, JsonObject request) {
        tick();
        Minecraft mc = requireWorld();
        Session s = active;
        if (s == null || s.owner != owner || !s.id.toString().equals(request.get("session").getAsString()))
            throw new IllegalArgumentException("Unknown combat session");
        long sequence = request.get("sequence").getAsLong();
        long observed = request.get("observed_tick").getAsLong();
        if (sequence <= s.sequence || observed < 0 || observed > mc.player.tickCount)
            throw new IllegalArgumentException("Invalid combat sequence or future tick");
        if (observed < (long) mc.player.tickCount - 2L)
            throw new IllegalArgumentException("Expired combat observation");
        LivingEntity target = find(mc, s.target);
        if (target == null) throw new IllegalStateException("Target lost");
        s.sequence = sequence;
        s.inputUntil = System.nanoTime() + INPUT_LEASE_NANOS;
        boolean look = request.has("look") && request.get("look").getAsBoolean();
        if (look || request.get("forward").getAsBoolean()) {
            Vec3 delta = target.getEyePosition().subtract(mc.player.getEyePosition());
            mc.player.setYRot((float) (Mth.atan2(-delta.x, delta.z) * Mth.RAD_TO_DEG));
            mc.player.setXRot((float) (-Mth.atan2(delta.y, Math.hypot(delta.x, delta.z)) * Mth.RAD_TO_DEG));
        }
        mc.options.keyUp.setDown(request.get("forward").getAsBoolean());
        // The external controller cannot grant reach, attack through walls or bypass cooldown.
        boolean attacked = false;
        double reach = mc.player.entityInteractionRange();
        if (request.get("attack").getAsBoolean() && look && mc.player.getAttackStrengthScale(0) >= 0.95F
                && mc.player.hasLineOfSight(target)
                && target.getBoundingBox().distanceToSqr(mc.player.getEyePosition()) <= reach * reach) {
            mc.gameMode.attack(mc.player, target);
            mc.player.swing(InteractionHand.MAIN_HAND);
            s.attacks++;
            attacked = true;
        }
        JsonObject result = new JsonObject();
        result.addProperty("attacked", attacked);
        result.addProperty("attack_packets", s.attacks);
        return result;
    }

    static JsonObject stop(Object owner, JsonObject request) {
        if (active != null && (active.owner != owner
                || !active.id.toString().equals(request.get("session").getAsString())))
            throw new IllegalArgumentException("Unknown combat session");
        release(owner, "controller_stopped");
        JsonObject result = new JsonObject(); result.addProperty("stopped", true); return result;
    }

    static void release(Object owner, String reason) {
        if (active == null || owner != null && active.owner != owner) return;
        Minecraft.getInstance().options.keyUp.setDown(false);
        active = null;
        stopped = reason;
    }

    static void tick() {
        Session s = active;
        if (s == null) return;
        Minecraft mc = Minecraft.getInstance();
        VibeCraftClientConfig config = VibeCraftClientMod.getConfig();
        String reason = null;
        long now = System.nanoTime();
        if (!config.enabled || !config.allowAiControl || !config.allowCombatControl) reason = "disabled";
        else if (mc.player == null || mc.level != s.level || mc.getConnection() != s.connection
                || !mc.player.getUUID().equals(s.player)) reason = "connection_changed";
        else if (now >= s.deadline) reason = "duration_complete";
        else if (!mc.player.isAlive() || mc.player.getHealth() <= 6) reason = "player_health_floor";
        else if (!"survival".equals(mc.gameMode.getPlayerMode().getName()) || mc.screen != null) reason = "player_unavailable";
        else {
            LivingEntity target = find(mc, s.target);
            if (target == null || !target.isAlive()) reason = "target_lost";
            else if (target.getHealth() <= 7) reason = "target_health_floor";
        }
        if (reason != null) { release(null, reason); return; }
        // An expired input is retired, not resumed by a later stale decision.
        if (now >= s.inputUntil) release(null, "input_lease_expired");
    }

    private static Minecraft requireWorld() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.gameMode == null || mc.getConnection() == null)
            throw new IllegalStateException("Not connected to a world");
        return mc;
    }

    private static LivingEntity find(Minecraft mc, UUID id) {
        for (var entity : mc.level.entitiesForRendering()) {
            if (entity instanceof LivingEntity living && entity.getUUID().equals(id)
                    && !entity.isRemoved() && entity.distanceToSqr(mc.player) <= 16 * 16) return living;
        }
        return null;
    }

    private static JsonObject describe(LivingEntity entity) {
        JsonObject result = new JsonObject();
        result.addProperty("uuid", entity.getUUID().toString());
        result.addProperty("id", entity.getId());
        result.addProperty("type", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
        result.addProperty("name", entity.getName().getString());
        result.addProperty("x", entity.getX()); result.addProperty("y", entity.getY()); result.addProperty("z", entity.getZ());
        result.addProperty("height", entity.getBbHeight());
        result.addProperty("health", entity.getHealth());
        result.addProperty("hurt_time", entity.hurtTime);
        result.addProperty("alive", entity.isAlive());
        if (entity instanceof net.minecraft.client.player.LocalPlayer player)
            result.addProperty("held_item", BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()).toString());
        return result;
    }

    private static final class Session {
        final Object owner, connection, level;
        final UUID id, player, target;
        final long deadline;
        long sequence = -1;
        long inputUntil = System.nanoTime() + INPUT_LEASE_NANOS;
        int attacks;
        Session(Object owner, UUID id, UUID player, UUID target, Object connection, Object level, long deadline) {
            this.owner = owner; this.id = id; this.player = player; this.target = target;
            this.connection = connection; this.level = level; this.deadline = deadline;
        }
    }
}
