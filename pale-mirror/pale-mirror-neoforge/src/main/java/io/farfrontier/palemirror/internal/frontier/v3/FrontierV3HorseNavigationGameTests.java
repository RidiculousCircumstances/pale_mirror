package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.LocalNavigationEnvelope;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.TraversalCapability;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Native animal behavior must respect the shared movement owner's lifetime. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3HorseNavigationGameTests {
    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 60)
    public static void ownedHorseTravelSuppressesGrazingAndReleaseRestoresIt(GameTestHelper helper) {
        var level = helper.getLevel();
        List<SurfaceAnchor> supports = new ArrayList<>();
        for (int x = 4; x <= 9; x++) for (int z = 3; z <= 6; z++) {
            var support = helper.absolutePos(new BlockPos(x, 30, z));
            level.setBlock(support, Blocks.GRASS_BLOCK.defaultBlockState(), 3);
            level.setBlock(support.above(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(support.above(2), Blocks.AIR.defaultBlockState(), 3);
            supports.add(SurfaceAnchor.at(support.getX(), support.getY(), support.getZ()));
        }
        var destination = helper.absolutePos(new BlockPos(8, 30, 4));
        var target = SurfaceAnchor.at(destination.getX(), destination.getY(), destination.getZ());
        var goal = new FrontierV3GoalNavigation.Goal(List.of(target), TraversalCapability.PEDESTRIAN,
                new FrontierV3NavigationScope.Restricted(LocalNavigationEnvelope.along(supports, List.of(target))), Optional.empty(), List.of());
        var donkey = helper.spawnWithNoFreeWill(EntityType.DONKEY, new Vec3(4.5, 31.0, 4.5));
        helper.runAfterDelay(1, () -> {
            donkey.setEating(true);
            helper.assertTrue(donkey.canEatGrass() && donkey.isImmobile(), "an unowned grazing donkey retains native behavior");
            var result = FrontierV3GoalNavigation.pursue(level, donkey, goal);
            helper.assertTrue(result.status() == FrontierV3GoalNavigation.Status.IN_PROGRESS
                    && FrontierV3GoalNavigation.controls(donkey), "a real accepted path must own travel: " + result);
            donkey.aiStep();
            helper.assertTrue(!donkey.canEatGrass() && !donkey.isEating() && !donkey.isImmobile(),
                    "active travel releases existing grazing and prevents a competing fifty-tick stop");
            FrontierV3GoalNavigation.stop(donkey);
            donkey.setEating(true);
            donkey.aiStep();
            helper.assertTrue(donkey.canEatGrass() && donkey.isEating() && donkey.isImmobile(),
                    "release restores vanilla grazing; NoAI alone must not suppress it");
            donkey.discard(); helper.succeed();
        });
    }

    private FrontierV3HorseNavigationGameTests() { }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 60)
    public static void preparedNativeTrajectoryRechecksTrafficAndExpiredSteering(GameTestHelper helper) {
        var level = helper.getLevel();
        var supports = new ArrayList<SurfaceAnchor>();
        for (int x = 3; x <= 19; x++) for (int z = 3; z <= 13; z++) {
            var support = helper.absolutePos(new BlockPos(x,30,z));
            level.setBlock(support,Blocks.STONE.defaultBlockState(),3);
            level.setBlock(support.above(),Blocks.AIR.defaultBlockState(),3);
            level.setBlock(support.above(2),Blocks.AIR.defaultBlockState(),3);
            supports.add(SurfaceAnchor.at(support.getX(),support.getY(),support.getZ()));
        }
        var target = helper.absolutePos(new BlockPos(17,31,10));
        var station = SurfaceAnchor.at(target.getX(),target.getY()-1,target.getZ());
        var scope = new FrontierV3NavigationScope.Restricted(LocalNavigationEnvelope.along(supports,List.of(station)));
        var profile = Optional.of(io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.DONKEY);
        var policy = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianTraversalPolicy.ORDINARY;
        var donkey = helper.spawnWithNoFreeWill(EntityType.DONKEY,new Vec3(4.5,31,4.5));
        helper.runAfterDelay(1, () -> {
            var searched = FrontierV3PedestrianTraffic.query(level,donkey,target,scope,profile,policy);
            helper.assertTrue(searched.clearanceVerified() && searched.path() != null,"fixture must have a real native path");
            var ready = FrontierV3NativePathFrontier.boundedPrefix(searched.path());
            var accepted = FrontierV3PedestrianTraffic.progressPreparedQuery(level,donkey,ready,scope,profile,policy);
            helper.assertTrue(accepted.clearanceVerified() && accepted.path() == ready,"ready trajectory must survive admission without another terrain search");

            var endpoint = ready.getEndNode().asBlockPos();
            var passage = List.of(new BlockPosition(endpoint.getX(),endpoint.getY()-1,endpoint.getZ()));
            var footprint = FrontierV3PedestrianTraffic.passageFootprint(donkey,passage);
            var neighbour = SurfaceAnchor.at(endpoint.getX()+1,endpoint.getY()-1,endpoint.getZ());
            var humanBox = new net.minecraft.world.phys.AABB(-.3,0,-.3,.3,1.95,.3);
            helper.assertTrue(!passage.contains(neighbour.support()) && footprint.intersects(humanBox.move(FrontierV3SemanticMovement.point(neighbour))),
                    "off-node parking can still block the actual wide native trajectory");
            helper.assertTrue(!footprint.intersects(humanBox.move(FrontierV3SemanticMovement.point(neighbour.offset(2,0,0)))),
                    "a genuinely clear adjacent parking position stays available");

            var blocker = helper.spawnWithNoFreeWill(EntityType.VILLAGER,new Vec3(17.5,31,10.5));
            blocker.moveTo(ready.getEntityPosAtNode(donkey,ready.getNodeCount()-1));
            var occupied = FrontierV3PedestrianTraffic.progressPreparedQuery(level,donkey,ready,scope,profile,policy);
            helper.assertTrue(!occupied.clearanceVerified() && !occupied.blockers().isEmpty(),"a newly occupied endpoint cannot use yesterday's terrain proof");
            blocker.discard();
            helper.assertTrue(FrontierV3PedestrianTraffic.progressPreparedQuery(level,donkey,ready,scope,profile,policy).path() == ready,
                    "clearing traffic must retain the prepared trajectory");

            var obstruction = ready.getNode(Math.min(2,ready.getNodeCount()-1)).asBlockPos();
            level.setBlock(obstruction,Blocks.STONE.defaultBlockState(),3);
            helper.assertTrue(!FrontierV3PedestrianTraffic.progressPreparedQuery(level,donkey,ready,scope,profile,policy).clearanceVerified(),
                    "a real block edit invalidates a prepared path");

            var impulse = new Vec3(.23,.12,-.11);
            donkey.setDeltaMovement(impulse); donkey.setXxa(1); donkey.setYya(1); donkey.setZza(1); donkey.getJumpControl().jump();
            FrontierV3MobMotionLifecycle.suppressUnownedSteering(donkey);
            helper.assertTrue(donkey.xxa == 0 && donkey.yya == 0 && donkey.zza == 0,"waiting without an admitted path cannot retain walking inputs");
            helper.assertTrue(donkey.getDeltaMovement().equals(impulse),"expired steering cannot erase a physical impulse");
            donkey.discard(); helper.succeed();
        });
    }
}
