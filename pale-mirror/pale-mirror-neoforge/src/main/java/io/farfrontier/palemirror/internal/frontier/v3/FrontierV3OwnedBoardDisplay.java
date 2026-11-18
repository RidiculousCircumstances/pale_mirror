package io.farfrontier.palemirror.internal.frontier.v3;

import com.mojang.math.Transformation;
import io.farfrontier.palemirror.frontier.v3.model.FrontierObjectBoard;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.nio.charset.StandardCharsets;
import java.util.UUID;


/** Native-only publication; text comes from the independent owners read model. */
final class FrontierV3OwnedBoardDisplay {
    static final String OWNER_KEY = "pale_mirror.frontier_v3.board_owner";
    enum ProjectionResult { APPLIED, CURRENT, UPDATED, CONFLICT, DEFERRED }
    private FrontierV3OwnedBoardDisplay() { }
    static boolean ready(ServerLevel level, BlockPos position) {
        return FrontierV3LoadedWorld.ready(level, position) && level.areEntitiesLoaded(new net.minecraft.world.level.ChunkPos(position).toLong());
    }
    static ProjectionResult project(ServerLevel level, FrontierV3ObjectBoardLedger ledger, FrontierObjectBoard board) {
        BlockPos position = position(board);
        // A loaded block column is not evidence that its saved display entities
        // have arrived. Neither declare disappearance nor create a duplicate
        // before the shared entity-storage boundary is ready.
        if (!ready(level, position)) return ProjectionResult.DEFERRED;
        String owner = board.ownerId().value(); UUID uuid = uuid(owner); FrontierV3ObjectBoardLedger.Claim claim = ledger.claim(owner);
        if (claim != null && (claim.position() != position.asLong() || !claim.uuid().equals(uuid.toString()))) return ProjectionResult.CONFLICT;
        Display.TextDisplay display = level.getEntity(uuid) instanceof Display.TextDisplay known ? known : null;
        if (claim != null && display == null) { ledger.conflict(owner); return ProjectionResult.CONFLICT; }
        if (display != null && (!owner.equals(display.getPersistentData().getString(OWNER_KEY)) || !display.blockPosition().equals(position))) {
            if (claim != null) ledger.conflict(owner);
            return ProjectionResult.CONFLICT;
        }
        if (display == null) {
            display = new Display.TextDisplay(EntityType.TEXT_DISPLAY, level); display.setUUID(uuid); configure(display, board); display.setPos(Vec3.atBottomCenterOf(position));
            // Claim before adding the presentation entity. A crash or failed admission therefore
            // becomes an inspectable missing-board conflict rather than authority to retry over
            // an unknown world entity.
            ledger.applied(owner, position.asLong(), uuid.toString());
            return level.addFreshEntity(display) ? ProjectionResult.APPLIED : ProjectionResult.DEFERRED;
        }
        if (claim != null) ledger.observeExactReturn(owner, position.asLong(), uuid.toString());
        String expected = board.text();
        if (expected.equals(display.getCustomName() == null ? null : display.getCustomName().getString())) return ProjectionResult.CURRENT;
        configure(display, board); return ProjectionResult.UPDATED;
    }

    static boolean isCurrentOwnedBoard(ServerLevel level, Entity entity, FrontierObjectBoard board) {
        if (!(entity instanceof Display.TextDisplay display) || !FrontierV3LoadedWorld.ready(level, display.blockPosition())) return false;
        String owner = board.ownerId().value();
        FrontierV3ObjectBoardLedger.Claim claim = FrontierV3ObjectBoardLedger.get(level).claim(owner);
        return claim != null && !claim.conflicted() && claim.position() == position(board).asLong()
                && claim.uuid().equals(uuid(owner).toString()) && display.getUUID().equals(uuid(owner))
                && display.blockPosition().equals(position(board))
                && owner.equals(display.getPersistentData().getString(OWNER_KEY));
    }

    private static BlockPos position(FrontierObjectBoard board) { return new BlockPos(board.position().x(), board.position().y(), board.position().z()); }
    private static UUID uuid(String owner) { return UUID.nameUUIDFromBytes(("pale-mirror-frontier-v3-board:" + owner).getBytes(StandardCharsets.UTF_8)); }
    private static void configure(Display.TextDisplay display, FrontierObjectBoard board) {
        CompoundTag data = display.saveWithoutId(new CompoundTag());
        Component text = Component.literal(board.text()).withStyle(colour(board.tone()), ChatFormatting.BOLD);
        data.putString(Display.TextDisplay.TAG_TEXT, Component.Serializer.toJson(text, display.registryAccess()));
        BoardRenderProfile profile = BoardRenderProfile.forScope(board.scope());
        data.putInt("line_width", profile.lineWidth()); data.putByte("text_opacity", (byte) 0xFF); data.putInt("background", 0xB0000000);
        // Object boards belong to an object in physical space. Rendering through its building
        // makes remote local facts overlap and falsely look like a global HUD.
        data.putBoolean("shadow", true); data.putBoolean("see_through", false); data.putString("alignment", "center"); data.putFloat("view_range", profile.viewRange());
        data.putFloat("width", profile.width()); data.putFloat("height", profile.height()); data.putInt("glow_color_override", glow(board.tone())); data.putBoolean("Glowing", true);
        Transformation.EXTENDED_CODEC.encodeStart(NbtOps.INSTANCE, new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(profile.scale()), new Quaternionf()))
                .ifSuccess(value -> data.put("transformation", value));
        Display.BillboardConstraints.CODEC.encodeStart(NbtOps.INSTANCE, Display.BillboardConstraints.CENTER).ifSuccess(value -> data.put("billboard", value));
        Brightness.CODEC.encodeStart(NbtOps.INSTANCE, Brightness.FULL_BRIGHT).ifSuccess(value -> data.put("brightness", value));
        display.load(data); display.setNoGravity(true); display.setCustomName(Component.literal(board.text())); display.setCustomNameVisible(false);
        display.getPersistentData().putString(OWNER_KEY, board.ownerId().value());
    }
    private static ChatFormatting colour(FrontierObjectBoard.Tone tone) {
        return switch (tone) { case SETTLEMENT -> ChatFormatting.GOLD; case HIVE -> ChatFormatting.LIGHT_PURPLE; case WARNING -> ChatFormatting.RED; };
    }
    private static int glow(FrontierObjectBoard.Tone tone) {
        return switch (tone) { case SETTLEMENT -> 0xFFAA00; case HIVE -> 0xD77CFF; case WARNING -> 0xFF5555; };
    }
    /** Compact physical board grammar.  Display view range is expressed in 64-block units. */
    private record BoardRenderProfile(int lineWidth, float viewRange, float width, float height, float scale) {
        static BoardRenderProfile forScope(FrontierObjectBoard.Scope scope) {
            return switch (scope) {
                case LANDMARK -> new BoardRenderProfile(176, 1.50F, 8.0F, 3.0F, 0.95F);
                case LOCAL -> new BoardRenderProfile(144, 0.70F, 6.0F, 2.5F, 0.70F);
            };
        }
    }
}
