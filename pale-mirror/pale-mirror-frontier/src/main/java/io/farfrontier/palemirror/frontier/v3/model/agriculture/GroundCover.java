package io.farfrontier.palemirror.frontier.v3.model.agriculture;

import java.util.Set;

/** Wild plants a farmer tears out while breaking new ground. They stand only on soil that was never tilled, block
 * nobody's way and yield nothing. Crops, berry bushes, saplings and everything a player builds are not cover. */
public final class GroundCover {
    private static final Set<String> KINDS = Set.of("minecraft:short_grass", "minecraft:fern", "minecraft:dandelion", "minecraft:poppy",
            "minecraft:blue_orchid", "minecraft:allium", "minecraft:azure_bluet", "minecraft:red_tulip", "minecraft:orange_tulip",
            "minecraft:white_tulip", "minecraft:pink_tulip", "minecraft:oxeye_daisy", "minecraft:cornflower", "minecraft:lily_of_the_valley",
            "minecraft:brown_mushroom", "minecraft:red_mushroom");
    /** Plants two blocks high; both halves are removed together. */
    private static final Set<String> TALL = Set.of("minecraft:tall_grass", "minecraft:large_fern", "minecraft:sunflower", "minecraft:lilac",
            "minecraft:rose_bush", "minecraft:peony");
    public static boolean covers(String block) { return KINDS.contains(block) || TALL.contains(block); }
    public static boolean tall(String block) { return TALL.contains(block); }
    private GroundCover() { }
}
