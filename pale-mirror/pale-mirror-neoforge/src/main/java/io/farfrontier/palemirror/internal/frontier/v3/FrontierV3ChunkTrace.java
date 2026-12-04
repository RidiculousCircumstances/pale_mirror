package io.farfrontier.palemirror.internal.frontier.v3;

import jdk.jfr.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/** Opt-in JFR observations, including C2ME workers. No retained chunks or tickets. */
public final class FrontierV3ChunkTrace {
    private static final EventType TYPE = EventType.getEventType(Point.class);
    private FrontierV3ChunkTrace() { }
    static boolean enabled() { return TYPE.isEnabled(); }

    @Name("pale_mirror.ChunkIo") @Label("Native chunk lifecycle")
    @Category("Pale Mirror") @StackTrace(true) @Enabled(false)
    static final class Point extends Event {
        String dimension, phase, owner, operation;
        int x, z, structureCells, blockEntities, sourceDeclarations;
    }

    public static void record(ServerLevel level, ChunkPos column, String phase, CompoundTag image) {
        record(level, column, phase, image, "", "");
    }

    static void record(ServerLevel level, ChunkPos column, String phase, CompoundTag image, String owner, String operation) {
        record(level, column, phase, image, owner, operation, -1);
    }

    static void declarations(ServerLevel level, ChunkPos column, String phase, int count) {
        record(level, column, phase, null, "", "", count);
    }

    private static void record(ServerLevel level, ChunkPos column, String phase, CompoundTag image, String owner, String operation, int declarations) {
        if (!TYPE.isEnabled()) return;
        var event = new Point();
        event.dimension = level.dimension().location().toString();
        event.phase = phase; event.owner = owner; event.operation = operation;
        event.x = column.x; event.z = column.z;
        event.sourceDeclarations = declarations;
        if (image != null) {
            event.blockEntities = image.getList("block_entities", Tag.TAG_COMPOUND).size();
            event.structureCells = image.getCompound("neoforge:attachments")
                    .getCompound("pale_mirror:generated_structures").getCompound("baseline")
                    .getList("cells", Tag.TAG_COMPOUND).size();
        }
        event.commit();
    }
}
