package io.farfrontier.palemirror.frontier.v3.model.agriculture;

import java.util.Set;

/** One-block plants a farmer tears out while breaking new ground. They stand only on soil that was never tilled, block
 * nobody's way and yield nothing. Crops, bushes, two-block plants and everything a player builds are not cover. */
public final class GroundCover {
    private static final Set<String> KINDS = Set.of("minecraft:short_grass", "minecraft:fern", "minecraft:dandelion", "minecraft:poppy",
            "minecraft:blue_orchid", "minecraft:allium", "minecraft:azure_bluet", "minecraft:red_tulip", "minecraft:orange_tulip",
            "minecraft:white_tulip", "minecraft:pink_tulip", "minecraft:oxeye_daisy", "minecraft:cornflower", "minecraft:lily_of_the_valley",
            "minecraft:brown_mushroom", "minecraft:red_mushroom");
    public static boolean covers(String block) { return KINDS.contains(block); }
    private GroundCover() { }
}
