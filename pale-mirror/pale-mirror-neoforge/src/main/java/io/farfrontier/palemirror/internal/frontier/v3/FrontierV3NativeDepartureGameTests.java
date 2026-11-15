package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Actual partial support, low ceiling and a changed obstruction; no task or arrival is fabricated. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3NativeDepartureGameTests {
    @GameTest(batch="pm-frontier-v3-scene-local-navigation", templateNamespace="minecraft", template="bastion/treasure/big_air_full", timeoutTicks=180)
    public static void fractionalStairDepartureUsesActualBodyAndStillRefusesASealedExit(GameTestHelper helper) {
        var level = helper.getLevel(); var root = helper.absolutePos(new BlockPos(4, 30, 4));
        for (int x=2; x<=5; x++) for (int z=3; z<=5; z++) {
            var floor = helper.absolutePos(new BlockPos(x,29,z)); level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
            for (int y=1; y<=4; y++) level.setBlock(floor.above(y), Blocks.AIR.defaultBlockState(), 3);
        }
        level.setBlock(root, Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST), 3);
        level.setBlock(root.above(2), Blocks.STONE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP), 3);
        var actor = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(4.0,30.5,4.5));
        FrontierV3ControlledMobMotion.restoreOrdinaryPhysics(actor); FrontierV3BodyObservation.refreshGroundContact(level, actor);
        var target = SurfaceAnchor.at(root.getX()-2, root.getY()-1, root.getZ());
        var scope = new FrontierV3NavigationScope.ObservedWorld(new WorldBounds(root.getX()-2, root.getZ(), 3, 1));
        helper.assertTrue(level.noCollision(actor), "fixture's actual supported body must fit below the ceiling");
        helper.assertTrue(!FrontierV3PathClearance.move(level, actor, actor.position(), new Vec3(root.getX()+.5, root.getY()+1, root.getZ()+.5)),
                "moving to the nominal start centre really is obstructed");
        helper.assertTrue(FrontierV3GoalNavigation.canReach(level, actor, FrontierV3GoalNavigation.Goal.station(target,scope)),
                "the actual edge contact has a clear westward departure");
        level.setBlock(root.west(), Blocks.STONE.defaultBlockState(), 3); level.setBlock(root.west().above(), Blocks.STONE.defaultBlockState(), 3);
        helper.assertTrue(!FrontierV3GoalNavigation.canReach(level, actor, FrontierV3GoalNavigation.Goal.station(target,scope)),
                "observed departure must not bypass a fresh sealed exit or leave its scope");
        level.setBlock(root.west(), Blocks.AIR.defaultBlockState(), 3); level.setBlock(root.west().above(), Blocks.AIR.defaultBlockState(), 3);
        helper.onEachTick(() -> {
            if (!actor.isRemoved()) {
                var result = FrontierV3GoalNavigation.pursue(level, actor, FrontierV3GoalNavigation.Goal.station(target,scope));
                helper.assertTrue(result.status() != FrontierV3GoalNavigation.Status.BLOCKED,
                        "the unsealed native departure must remain usable: " + result + "; body=" + actor.position());
                // Same explicit native actor driver as the existing local-navigation fixtures.
                // This fixture asserts collision and actual arrival, not ordinary-server tick cadence.
                FrontierV3MobMotionLifecycle.advanceAtEntityBoundary(actor); actor.aiStep();
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(FrontierV3SemanticMovement.arrived(level,actor,target), "actual native movement must leave the edge and arrive: "+actor.position()+"; navigation="+FrontierV3MinecraftGoalNavigation.observation(actor));
            FrontierV3GoalNavigation.stop(actor); actor.discard();
        });
    }
    private FrontierV3NativeDepartureGameTests() { }
}
