package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.*;
import net.neoforged.neoforge.gametest.*;
import java.util.concurrent.CancellationException;

/** Native generator-column parity, not economic or natural-settlement acceptance. No chunk requests. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3TerrainSearchGameTests {
    @GameTest(batch="pm-natural-terrain-search",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=200)
    public static void columnsAgreeWithNativeAtNegativeNonAlignedAndRevisitedCells(GameTestHelper helper) {
        var level=helper.getLevel();var registry=level.registryAccess();
        var settings=registry.registryOrThrow(Registries.NOISE_SETTINGS).getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var biome=registry.registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS);
        var generator=new NoiseBasedChunkGenerator(new FixedBiomeSource(biome),settings);
        for(long seed:new long[]{139L,140L}) {
            var random=RandomState.create(settings.value(),registry.lookupOrThrow(Registries.NOISE),seed);
            var sampler=new FrontierV3NoiseColumnSampler(generator,random,level,()->false);
            for(int z:new int[]{-17,0,7,18,-17})for(int x:new int[]{-1027,-1,0,19,1027}) {
                int expected=generator.getBaseHeight(x,z,Heightmap.Types.OCEAN_FLOOR_WG,level,random);
                helper.assertTrue(expected==sampler.firstAir(x,z),"native column mismatch seed="+seed+" x="+x+" z="+z);
            }
            // Full-pack search found an aquifer barrier at this non-aligned column.
            for(int x:new int[]{1044,1045,1046}) {
                int expected=generator.getBaseHeight(x,5073,Heightmap.Types.OCEAN_FLOOR_WG,level,random);
                helper.assertTrue(expected==sampler.firstAir(x,5073),"aquifer column mismatch at "+x+",5073");
            }
            try {
                new FrontierV3NoiseColumnSampler(generator,random,level,()->true).firstAir(0,0);
                helper.fail("cancelled sampler computed a column");return;
            } catch(CancellationException expected) { }
        }
        helper.succeed();
    }
    private FrontierV3TerrainSearchGameTests() { }
}
