package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import java.util.Set;

/** Versioned initial site-content permission. It grants no runtime repair or resource yield. */
public enum InitialSitePreparation {
    NONE(1,Set.of()),
    VANILLA_FOLIAGE_V1(2,Set.of("minecraft:oak_leaves","minecraft:spruce_leaves","minecraft:birch_leaves",
            "minecraft:acacia_leaves","minecraft:dark_oak_leaves","minecraft:cherry_leaves","minecraft:jungle_leaves")),
    VANILLA_VEGETATION_V1(3,Set.of("minecraft:oak_leaves","minecraft:spruce_leaves","minecraft:birch_leaves",
            "minecraft:acacia_leaves","minecraft:dark_oak_leaves","minecraft:cherry_leaves","minecraft:jungle_leaves",
            "minecraft:oak_log","minecraft:spruce_log","minecraft:birch_log","minecraft:acacia_log",
            "minecraft:dark_oak_log","minecraft:cherry_log","minecraft:jungle_log"));
    private final int tag;
    private final Set<String> materials;
    InitialSitePreparation(int tag,Set<String> materials) {this.tag=tag;this.materials=materials;}
    public boolean mayRemove(NavigationCell observed) {
        return observed.dry() && observed.observedState().filter(state -> materials.contains(state.kind())).isPresent();
    }
    public int wireTag() {return tag;}
    public boolean removesWholeTrees() {return this==VANILLA_VEGETATION_V1;}
    public boolean naturalLog(NavigationCell observed) {
        return removesWholeTrees() && mayRemove(observed)
                && observed.observedState().orElseThrow().kind().endsWith("_log");
    }
    public static InitialSitePreparation require(int tag) {
        for(var policy:values())if(policy.tag==tag)return policy;
        throw new IllegalArgumentException("unknown initial site preparation policy");
    }
    public String canonicalText() {return tag+":"+materials.stream().sorted().toList()
            +(removesWholeTrees()?":connected26:logs512:radius32:canopy6x7:cells32768":"");}
}
