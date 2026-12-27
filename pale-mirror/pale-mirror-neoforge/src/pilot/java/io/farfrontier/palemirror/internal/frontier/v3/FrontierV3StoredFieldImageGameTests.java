package io.farfrontier.palemirror.internal.frontier.v3;

import com.mojang.serialization.Codec;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CultivationSurface;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Native codec boundary only; this does not establish a working COLD farm. */
@GameTestHolder(io.farfrontier.palemirror.PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3StoredFieldImageGameTests {
    private FrontierV3StoredFieldImageGameTests() { }
    private static Codec<PalettedContainer<BlockState>> codec() {
        return PalettedContainer.codecRW(Block.BLOCK_STATE_REGISTRY, BlockState.CODEC, PalettedContainer.Strategy.SECTION_STATES, Blocks.AIR.defaultBlockState());
    }
    private static CompoundTag section(int y, Map<BlockPosition, BlockState> values) {
        var palette = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
        values.forEach((at, value) -> palette.getAndSetUnchecked(at.x() & 15, at.y() & 15, at.z() & 15, value));
        var result = new CompoundTag(); result.putByte("Y", (byte) y); result.put("block_states", codec().encodeStart(NbtOps.INSTANCE, palette).result().orElseThrow());
        result.putByteArray("SkyLight", new byte[2048]); return result;
    }
    private static BlockState block(CompoundTag raw, BlockPosition at) {
        for (var entry : raw.getList("sections", Tag.TAG_COMPOUND)) {
            var tag = (CompoundTag) entry;
            if (tag.getByte("Y") == Math.floorDiv(at.y(), 16)) return codec().parse(NbtOps.INSTANCE, tag.getCompound("block_states")).result().orElseThrow().get(at.x() & 15, at.y() & 15, at.z() & 15);
        }
        throw new AssertionError("missing native test section");
    }
    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 30)
    public static void projectsAcrossSectionBoundaryPreservesForeignCellMoistureAndUnrelatedNativeData(GameTestHelper helper) {
        var a = new ResourceFieldLayout.CellId(1); var b = new ResourceFieldLayout.CellId(2); var soilA = new SurfaceAnchor(new BlockPosition(-1, 63, -1)); var soilB = new SurfaceAnchor(new BlockPosition(-2, 65, -1));
        var layout = new ResourceFieldLayout(1, 3, List.of(new ResourceFieldLayout.Cell(a, soilA.support().offset(0, 1, 0), soilA, soilA),
                new ResourceFieldLayout.Cell(b, soilB.support().offset(0, 1, 0), soilB, soilB)), List.of());
        var bare = new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false);
        var initial = ResourceFieldCycle.restore(new SubjectId("site:native-palette"), layout, 1, Map.of(a, bare, b, bare)).tilled(a).planted(a).tilled(b).planted(b);
        var current = initial.advanceGrowth(a).advanceGrowth(b); var column = new ResourceFieldLayout.ChunkColumn(-1, -1);
        var source = new CultivationSurface(1, layout.revision(), Map.of(a, ResourceFieldPhysicalSurface.Condition.of(initial.cell(a)), b, ResourceFieldPhysicalSurface.Condition.of(initial.cell(b))), Set.of(column),Map.of(column,new
            CultivationSurface.Column(1,CultivationSurface.Residence.DETACHED)),initial.generations());
        var raw = new CompoundTag(); raw.putInt("xPos", -1); raw.putInt("zPos", -1); raw.putString("Status", "minecraft:full"); raw.putString("foreign_attachment", "preserve"); raw.putBoolean("isLightOn", true);
        var heights = new CompoundTag(); heights.putLongArray("WORLD_SURFACE", new long[]{123}); raw.put("Heightmaps", heights);
        var sections = new ListTag(); var moist = Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7);
        sections.add(section(3, Map.of(soilA.support(), moist)));
        var unrelated = new BlockPosition(-4, 68, -3);
        sections.add(section(4, Map.of(layout.requireCell(a).crop(), Blocks.WHEAT.defaultBlockState(), soilB.support(), moist,
                layout.requireCell(b).crop(), Blocks.STONE.defaultBlockState(), unrelated, Blocks.GLASS.defaultBlockState()))); raw.put("sections", sections);
        var original = raw.copy(); var result = new FrontierV3StoredFieldImage(raw, column).project(ResourceSiteKind.WHEAT_FIELD, current, source.beginLoad(initial, column));
        helper.assertTrue(result.conflicts().equals(Set.of(b)) && result.presented().keySet().equals(Set.of(a)), "projection isolates only the foreign cell");
        helper.assertTrue(block(result.raw(), layout.requireCell(a).crop()).getValue(CropBlock.AGE) == 1, "known plant grows across section boundary");
        helper.assertTrue(block(result.raw(), layout.requireCell(b).crop()).equals(Blocks.STONE.defaultBlockState()), "foreign stone is preserved");
        helper.assertTrue(block(result.raw(), soilA.support()).equals(moist), "native soil moisture survives crop projection");
        helper.assertTrue(block(result.raw(), unrelated).equals(Blocks.GLASS.defaultBlockState()), "unrelated native block survives palette rewrite");
        helper.assertTrue(result.raw().getString("foreign_attachment").equals("preserve"), "unrelated native attachment survives");
        helper.assertTrue(!result.raw().contains("Heightmaps") && !result.raw().getBoolean("isLightOn") && result.raw().getBoolean("shouldSave"), "projected blocks request heightmaps, relighting and native save");
        helper.assertTrue(original.equals(raw), "a refused owner continuation retains its original saved image");
        var unchanged = new CultivationSurface(source.generation(),source.layoutRevision(),source.saved(),Set.of(),Map.of(column,new CultivationSurface.Column(source.generation(),CultivationSurface.Residence.NATIVE)),source.savedGenerations());
        var nativeGrowth = new FrontierV3StoredFieldImage(result.raw(), column).project(ResourceSiteKind.WHEAT_FIELD, initial, unchanged.beginLoad(initial, column));
        helper.assertTrue(nativeGrowth.presented().get(a).growthStage() == 1 && !nativeGrowth.conflicts().contains(a), "saved native growth after observation is imported without rolling its age back");
        var virtualGrowth = new FrontierV3StoredFieldImage(result.raw(), column).project(ResourceSiteKind.WHEAT_FIELD, current.advanceGrowth(a), source.beginLoad(initial, column));
        helper.assertTrue(virtualGrowth.conflicts().contains(a) && block(virtualGrowth.raw(), layout.requireCell(a).crop()).getValue(CropBlock.AGE) == 1,
                "an unprojected virtual consequence still rejects a changed saved preimage");
        boolean rejected = false;
        try { new FrontierV3StoredFieldImage(raw, new ResourceFieldLayout.ChunkColumn(0, 0)); } catch (IllegalArgumentException foreign) { rejected = true; }
        helper.assertTrue(rejected, "foreign native column address is rejected before decoding");
        helper.succeed();
    }
    @GameTest(batch = "pm-frontier-v3-field-turns", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 30)
    public static void groundTilledWhileUnloadedLosesItsWildGrassAndUntouchedGroundKeepsIt(GameTestHelper helper) {
        var a = new ResourceFieldLayout.CellId(1); var b = new ResourceFieldLayout.CellId(2);
        var soilA = new SurfaceAnchor(new BlockPosition(-1, 63, -1)); var soilB = new SurfaceAnchor(new BlockPosition(-3, 63, -1));
        var layout = new ResourceFieldLayout(1, 3, List.of(new ResourceFieldLayout.Cell(a, soilA.support().offset(0, 1, 0), soilA, soilA),
                new ResourceFieldLayout.Cell(b, soilB.support().offset(0, 1, 0), soilB, soilB)), List.of());
        var wild = new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.fromBlock("minecraft:grass_block"), ResourceFieldCycle.Crop.ABSENT, 0, false, false);
        var initial = ResourceFieldCycle.restore(new SubjectId("site:wild-grass"), layout, 1, Map.of(a, wild, b, wild));
        var column = new ResourceFieldLayout.ChunkColumn(-1, -1);
        var source = new CultivationSurface(1, layout.revision(), Map.of(a, ResourceFieldPhysicalSurface.Condition.of(wild), b, ResourceFieldPhysicalSurface.Condition.of(wild)),
                Set.of(column), Map.of(column, new CultivationSurface.Column(1, CultivationSurface.Residence.DETACHED)), initial.generations());
        var raw = new CompoundTag(); raw.putInt("xPos", -1); raw.putInt("zPos", -1); raw.putString("Status", "minecraft:full");
        var sections = new ListTag(); var ground = Blocks.GRASS_BLOCK.defaultBlockState(); var cover = Blocks.SHORT_GRASS.defaultBlockState();
        var tall = Blocks.TALL_GRASS.defaultBlockState(); var upper = tall.setValue(DoublePlantBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER);
        sections.add(section(3, Map.of(soilA.support(), ground, soilB.support(), ground)));
        sections.add(section(4, Map.of(layout.requireCell(a).crop(), tall, layout.requireCell(a).crop().offset(0, 1, 0), upper, layout.requireCell(b).crop(), cover))); raw.put("sections", sections);
        var result = new FrontierV3StoredFieldImage(raw, column).project(ResourceSiteKind.WHEAT_FIELD, initial.tilled(a), source.beginLoad(initial, column));
        helper.assertTrue(result.conflicts().isEmpty(), "wild grass is not a foreign change");
        helper.assertTrue(block(result.raw(), soilA.support()).is(Blocks.FARMLAND) && block(result.raw(), layout.requireCell(a).crop()).isAir()
                && block(result.raw(), layout.requireCell(a).crop().offset(0, 1, 0)).isAir(), "tilling removes the grass above");
        helper.assertTrue(block(result.raw(), soilB.support()).equals(ground) && block(result.raw(), layout.requireCell(b).crop()).equals(cover), "untouched ground keeps its grass");
        helper.succeed();
    }
}
