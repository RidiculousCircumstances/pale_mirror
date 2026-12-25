package io.farfrontier.palemirror.internal.frontier.v3.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.levelgen.Heightmap;

/** Bounded client-only observation. Never requests chunks, changes the camera or marks meshes dirty. */
final class FrontierV3PilotClientChunks {
    private FrontierV3PilotClientChunks() { }

    static JsonObject snapshot(Minecraft minecraft, JsonObject action) {
        int radius = action.get("radius").getAsInt();
        if (radius < 0 || radius > 7) throw new IllegalArgumentException("client chunk radius outside 0..7");
        JsonObject result = new JsonObject();
        result.addProperty("kind", "client_chunks");
        result.addProperty("id", action.get("id").getAsString());
        var player = minecraft.player;
        var level = minecraft.level;
        result.addProperty("dimension", level.dimension().location().toString());
        result.addProperty("gameTime", level.getGameTime());
        result.addProperty("x", player.getX()); result.addProperty("y", player.getY()); result.addProperty("z", player.getZ());
        result.addProperty("eyeY", player.getEyeY());
        result.addProperty("yaw", player.getYRot()); result.addProperty("pitch", player.getXRot());
        result.addProperty("renderDistance", minecraft.options.getEffectiveRenderDistance());
        result.addProperty("fogStart", RenderSystem.getShaderFogStart());
        result.addProperty("fogEnd", RenderSystem.getShaderFogEnd());
        result.addProperty("sectionStatistics", minecraft.levelRenderer.getSectionStatistics());
        JsonArray chunks = new JsonArray();
        var center = player.chunkPosition();
        for (int z = center.z - radius; z <= center.z + radius; z++) {
            for (int x = center.x - radius; x <= center.x + radius; x++) {
                JsonObject row = new JsonObject();
                row.addProperty("x", x); row.addProperty("z", z);
                boolean received = level.getChunkSource().hasChunk(x, z);
                row.addProperty("received", received);
                if (received) {
                    var chunk = level.getChunkSource().getChunk(x, z, false);
                    JsonArray sections = new JsonArray();
                    for (int i = 0; i < chunk.getSections().length; i++) {
                        var section = chunk.getSections()[i];
                        if (section.hasOnlyAir()) continue;
                        int sectionY = level.getSectionYFromSectionIndex(i);
                        JsonObject entry = new JsonObject();
                        entry.addProperty("y", sectionY);
                        entry.addProperty("compiled", minecraft.levelRenderer.isSectionCompiled(new BlockPos(x * 16 + 8, sectionY * 16 + 8, z * 16 + 8)));
                        sections.add(entry);
                    }
                    row.add("nonEmptySections", sections);
                    JsonArray surface = new JsonArray();
                    for (int[] offset : new int[][]{{0,0},{8,8},{15,15},{0,15},{15,0}}) {
                        int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, offset[0], offset[1]);
                        JsonObject sample = new JsonObject();
                        sample.addProperty("dx", offset[0]); sample.addProperty("dz", offset[1]); sample.addProperty("y", y);
                        sample.addProperty("block", BuiltInRegistries.BLOCK.getKey(chunk.getBlockState(new BlockPos(x * 16 + offset[0], y, z * 16 + offset[1])).getBlock()).toString());
                        surface.add(sample);
                    }
                    row.add("surface", surface);
                }
                chunks.add(row);
            }
        }
        result.add("chunks", chunks);
        return result;
    }
}
