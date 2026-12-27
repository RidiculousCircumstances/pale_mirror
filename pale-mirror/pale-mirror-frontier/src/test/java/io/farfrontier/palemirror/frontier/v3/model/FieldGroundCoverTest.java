package io.farfrontier.palemirror.frontier.v3.model;

import static org.junit.jupiter.api.Assertions.*;

import io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockGeometry.Sample;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FieldGroundCoverTest {
    private static Sample<NavigationBlockState> block(String kind, Sample.Permission permission) {
        return new Sample<>(new NavigationBlockState(kind, Map.of()), 1, permission);
    }
    private static Sample<NavigationBlockState> block(String kind) { return block(kind, Sample.Permission.PUBLIC); }

    @Test void grassAndFlowersAreFieldLandOnlyWhenTheRulesLetFarmersClearThem() {
        var soil = block("minecraft:grass_block");
        assertTrue(FieldDevelopmentCell.suitable(soil, block("minecraft:air"), false));
        for (var cover : List.of("minecraft:short_grass", "minecraft:fern", "minecraft:poppy")) {
            assertTrue(FieldDevelopmentCell.suitable(soil, block(cover), true), cover);
            assertFalse(FieldDevelopmentCell.suitable(soil, block(cover), false), cover);
        }
    }
    @Test void nothingElseAboveTheSoilIsEverClearedForAField() {
        var soil = block("minecraft:grass_block");
        for (var kept : List.of("minecraft:tall_grass", "minecraft:large_fern", "minecraft:oak_sapling", "minecraft:sweet_berry_bush",
                "minecraft:wheat", "minecraft:oak_log", "minecraft:torch", "minecraft:stone", "minecraft:water"))
            assertFalse(FieldDevelopmentCell.suitable(soil, block(kept), true), kept);
        assertFalse(FieldDevelopmentCell.suitable(soil, block("minecraft:short_grass", Sample.Permission.PROTECTED), true));
        assertFalse(FieldDevelopmentCell.suitable(block("minecraft:stone"), block("minecraft:short_grass"), true));
    }
}
