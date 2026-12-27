package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.model.LocalNavigationEnvelope;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import java.util.List;

/** Physical placement coverage separate from locomotion and activity ownership. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3BodyPlacementGameTests {
    private FrontierV3BodyPlacementGameTests() { }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void exactPlacementPreferenceRejectsCurrentObstaclesAndLivingOccupants(GameTestHelper helper) {
        var level = helper.getLevel(); var floor = helper.absolutePos(new BlockPos(4, 0, 2));
        level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(floor.above(), Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(floor.above(2), Blocks.AIR.defaultBlockState(), 3);
        var surface = SurfaceAnchor.at(floor.getX(), floor.getY(), floor.getZ());
        helper.assertTrue(FrontierV3BodyPlacement.available(level, EntityType.VILLAGER, surface), "free exact pose needs no alternative search");
        level.setBlock(floor.above(2), Blocks.STONE.defaultBlockState(), 3);
        helper.assertTrue(!FrontierV3BodyPlacement.available(level, EntityType.VILLAGER, surface), "head collision must retain alternative discovery");
        level.setBlock(floor.above(2), Blocks.AIR.defaultBlockState(), 3);
        var occupant = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(4.5D, 1.0D, 2.5D));
        helper.assertTrue(!FrontierV3BodyPlacement.available(level, EntityType.VILLAGER, surface), "another body cannot be overlapped");
        occupant.discard();
        helper.assertTrue(FrontierV3BodyPlacement.available(level, EntityType.VILLAGER, surface), "clearing the physical obstruction reopens the exact candidate");
        helper.succeed();
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void retainedDoorwayUsesTheDeclaredBodyVolumeWithoutOpeningOrClimbing(GameTestHelper helper) {
        var level=helper.getLevel();var floor=helper.absolutePos(new BlockPos(4,0,2));
        var profile=io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER;
        for(int x=-1;x<=1;x++) {
            level.setBlock(floor.offset(x,0,0),Blocks.STONE.defaultBlockState(),3);
            for(int y=1;y<=2;y++)level.setBlock(floor.offset(x,y,0),x==0?Blocks.AIR.defaultBlockState():Blocks.STONE.defaultBlockState(),3);
        }
        var candidate=EntityType.VILLAGER.create(level);
        candidate.setPos(floor.getX()+.5,floor.getY()+1,floor.getZ()+.5);
        var door=Blocks.SPRUCE_DOOR.defaultBlockState().setValue(net.minecraft.world.level.block.DoorBlock.OPEN,true);
        for(var direction:net.minecraft.core.Direction.Plane.HORIZONTAL) {
            var lower=door.setValue(net.minecraft.world.level.block.DoorBlock.FACING,direction);
            level.setBlock(floor.above(),lower,2);
            level.setBlock(floor.above(2),lower.setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                    net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER),2);
            helper.assertTrue(level.noCollision(candidate,candidate.getBoundingBox()),"native body actually fits the current open panel");
            helper.assertValueEqual(FrontierV3StandingPosition.aboveExactFloor(level,floor,profile),floor.above(),
                    "the exact declared body can resume inside every open doorway orientation");
            helper.assertTrue(FrontierV3StandingPosition.aboveExactFloor(level,floor,
                    io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.DONKEY)==null,
                    "a narrow-body receipt cannot admit a wider unit through the walls");
            helper.assertTrue(level.getBlockState(floor.above()).getValue(net.minecraft.world.level.block.DoorBlock.OPEN),
                    "standing admission does not operate the passage");
        }
        level.setBlock(floor.above(2),Blocks.AIR.defaultBlockState(),2);
        for(var obstacle:List.of(Blocks.STONE,Blocks.WATER,Blocks.LAVA,Blocks.POWDER_SNOW)) {
            level.setBlock(floor.above(),obstacle.defaultBlockState(),2);
            helper.assertTrue(FrontierV3StandingPosition.aboveExactFloor(level,floor,profile)==null,
                    "shape or hazard blocks the actual body; no vertical escape: "+obstacle);
        }
        helper.succeed();
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void cropsProvideSafeStandingSupportWithoutActivityHandoff(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos target = helper.absolutePos(new BlockPos(4, 0, 2));
        level.setBlock(target, Blocks.FARMLAND.defaultBlockState(), 3);
        level.setBlock(target.above(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(target.above(2), Blocks.AIR.defaultBlockState(), 3);
        helper.assertTrue(villagerFloor(level, target) == null,
                "a real obstruction blocks a placement candidate");
        level.setBlock(target.above(), Blocks.WHEAT.defaultBlockState(), 3);
        helper.assertValueEqual(villagerFloor(level, target), target.above(),
                "a collision-free crop is valid standing geometry for every body owner");
        level.setBlock(target.above(), Blocks.DANDELION.defaultBlockState(), 2);
        level.setBlock(target.above(2), Blocks.WALL_TORCH.defaultBlockState(), 2);
        helper.assertValueEqual(villagerFloor(level, target), target.above(),
                "safe collision-free decoration at feet/head does not reject a retained native floor");
        level.setBlock(target, Blocks.NETHERRACK.defaultBlockState(), 2);
        for (var hazard : List.of(Blocks.FIRE, Blocks.WATER, Blocks.LAVA, Blocks.POWDER_SNOW, Blocks.STONE)) {
            level.setBlock(target.above(), hazard.defaultBlockState(), 2);
            helper.assertTrue(level.getBlockState(target.above()).is(hazard),
                    "the native hazard fixture must remain present: " + hazard);
            helper.assertTrue(villagerFloor(level, target) == null,
                    "an empty, fluid, dynamic or solid unsafe cell cannot become standing clearance: " + hazard);
        }
        level.setBlock(target.above(), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(target.above(2), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(target, Blocks.CACTUS.defaultBlockState(), 2);
        helper.assertTrue(villagerFloor(level, target) == null,
                "a damaging collision shape cannot supply safe physical support");
        helper.succeed();
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void admissionUsesConnectedFreePlacementWithoutPublishingOrOverlappingBodies(GameTestHelper helper) {
        var level = helper.getLevel();
        for (int x = 1; x <= 5; x++) for (int z = 1; z <= 5; z++) {
            BlockPos support = helper.absolutePos(new BlockPos(x, 0, z));
            level.setBlock(support, Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(support.above(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(support.above(2), Blocks.AIR.defaultBlockState(), 3);
        }
        BlockPos original = helper.absolutePos(new BlockPos(2, 0, 2));
        BlockPos alternative = original.east(2);
        Villager occupant = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(2.5D, 1.0D, 2.5D));
        Villager candidate = EntityType.VILLAGER.create(level);
        var initialPose = candidate.position();
        SurfaceAnchor exact = SurfaceAnchor.at(original.getX(), original.getY(), original.getZ());
        SurfaceAnchor side = SurfaceAnchor.at(alternative.getX(), alternative.getY(), alternative.getZ());
        var scope = new FrontierV3NavigationScope.Restricted(LocalNavigationEnvelope.along(List.of(exact, side), List.of(exact, side)));
        SurfaceAnchor middle = SurfaceAnchor.at(original.getX() + 1, original.getY(), original.getZ());
        java.util.function.Function<SurfaceAnchor, FrontierV3BodyPlacement.Permission> permission = surface -> surface.equals(exact)
                ? FrontierV3BodyPlacement.Permission.exact(true)
                : FrontierV3BodyPlacement.Permission.connected(List.of(exact, middle, side));
        var selected = FrontierV3BodyPlacement.assess(level, candidate, List.of(exact, side), scope,
                FrontierV3BodyPlacementGameTests::villagerFloor, permission);
        helper.assertTrue(selected.surface().filter(side::equals).isPresent(), "an occupied exact placement selects a connected free candidate: " + selected.rejections());
        helper.assertValueEqual(candidate.position(), initialPose, "successful selection is evidence, not relocation");
        helper.assertTrue(level.getEntity(candidate.getUUID()) == null, "selection cannot publish a physical body or acquire custody");
        var permissions = new java.util.ArrayList<SurfaceAnchor>();
        try {
            FrontierV3BodyPlacement.assess(level, candidate, List.of(exact, side), scope,
                    FrontierV3BodyPlacementGameTests::villagerFloor, surface -> {
                        permissions.add(surface);
                        throw new io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable(
                                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.PLANNING,
                                "placement dependency");
                    });
            throw new AssertionError("pending permission cannot admit a body");
        } catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable pending) {
            helper.assertValueEqual(pending.status(),
                    io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.PLANNING,
                    "pending owner proof retains its exact typed wait");
        }
        helper.assertValueEqual(permissions, List.of(side), "proof is requested only for the physically usable candidate");
        helper.assertValueEqual(candidate.position(), initialPose, "a pending proof restores the unpublished prototype");
        helper.assertTrue(level.getEntity(candidate.getUUID()) == null, "pending proof cannot insert a body");
        for (int z = 1; z <= 5; z++) for (int y = 1; y <= 2; y++)
            level.setBlock(helper.absolutePos(new BlockPos(3, y, z)), Blocks.STONE.defaultBlockState(), 3);
        var disconnected = FrontierV3BodyPlacement.assess(level, candidate, List.of(exact, side), scope, FrontierV3BodyPlacementGameTests::villagerFloor, permission);
        helper.assertTrue(disconnected.surface().isEmpty()
                && disconnected.rejections().stream().anyMatch(rejection -> rejection.reason() == FrontierV3BodyPlacement.Reason.NO_CONNECTED_PATH),
                "a free but physically disconnected alternative is not an admissible placement");
        for (int z = 1; z <= 5; z++) for (int y = 1; y <= 2; y++)
            level.setBlock(helper.absolutePos(new BlockPos(3, y, z)), Blocks.AIR.defaultBlockState(), 3);
        for (var invalid : List.of(List.<SurfaceAnchor>of(), List.of(exact, side), List.of(side, middle, exact),
                java.util.Collections.nCopies(FrontierV3PhysicalPathPolicy.MAX_PATH_NODES + 1, exact))) {
            helper.assertTrue(FrontierV3BodyPlacement.assess(level, candidate, List.of(exact, side), scope,
                    FrontierV3BodyPlacementGameTests::villagerFloor,
                    surface -> FrontierV3BodyPlacement.Permission.connected(invalid)).surface().isEmpty(),
                    "missing, gapped, reversed or oversized advice cannot grant native connectivity: " + invalid.size());
        }
        var narrow = new FrontierV3NavigationScope.Restricted(new LocalNavigationEnvelope(java.util.Set.of(exact.support(), side.support())));
        helper.assertTrue(FrontierV3BodyPlacement.assess(level, candidate, List.of(exact, side), narrow,
                FrontierV3BodyPlacementGameTests::villagerFloor, permission).surface().isEmpty(),
                "an owner route cannot cross a forbidden intermediate support");
        helper.assertTrue(FrontierV3BodyPlacement.assess(level, candidate, List.of(exact, side), scope,
                FrontierV3BodyPlacementGameTests::villagerFloor,
                surface -> FrontierV3BodyPlacement.Permission.exact(false)).surface().isEmpty(),
                "native clearance cannot replace a denied owner grant");
        helper.assertTrue(FrontierV3BodyPlacement.assess(level, candidate, List.of(exact, side), scope,
                FrontierV3BodyPlacementGameTests::villagerFloor, permission).surface().filter(side::equals).isPresent(),
                "removing the obstruction is observed afresh without a stale rejection cache");
        Villager second = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(4.5D, 1.0D, 2.5D));
        helper.assertTrue(FrontierV3BodyPlacement.select(level, candidate, List.of(exact, side), scope,
                FrontierV3BodyPlacementGameTests::villagerFloor).isEmpty(), "a fully occupied declared zone defers, never invents a remote spawn");
        var retainedPose = candidate.position();
        helper.assertTrue(FrontierV3BodyPlacement.select(level, candidate, List.of(exact, side), scope,
                FrontierV3BodyPlacementGameTests::villagerFloor).isEmpty(), "selection defers when every declared candidate is occupied");
        helper.assertValueEqual(candidate.position(), retainedPose, "failed probes cannot move a retained body");
        occupant.discard(); second.discard();
        helper.assertTrue(FrontierV3BodyPlacement.select(level, candidate, List.of(exact, side), scope,
                FrontierV3BodyPlacementGameTests::villagerFloor).filter(exact::equals).isPresent(), "the exact placement remains preferred once free");
        permissions.clear();
        helper.assertTrue(FrontierV3BodyPlacement.assess(level, candidate, List.of(exact, side), scope,
                FrontierV3BodyPlacementGameTests::villagerFloor, surface -> {
                    permissions.add(surface);
                    if (!surface.equals(exact)) throw new AssertionError("a safe exact body cannot plan an unused alternative");
                    return FrontierV3BodyPlacement.Permission.exact(true);
                }).surface().filter(exact::equals).isPresent(), "safe exact placement is independent of alternative planning");
        helper.assertValueEqual(permissions, List.of(exact), "only the chosen exact permission is consulted");
        helper.assertValueEqual(candidate.position(), retainedPose, "even successful selection cannot place or teleport a body");
        candidate.discard(); helper.succeed();
    }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 30)
    public static void poseBesideAnOpenPanelCanBeTakenAgainAfterGoingCold(GameTestHelper helper) {
        var level = helper.getLevel(); var step = helper.absolutePos(new BlockPos(4, 1, 2));
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            level.setBlock(step.offset(x, -1, z), Blocks.STONE.defaultBlockState(), 3);
            for (int y = 0; y <= 3; y++) level.setBlock(step.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
        }
        level.setBlock(step, Blocks.STONE_BRICK_STAIRS.defaultBlockState()
                .setValue(net.minecraft.world.level.block.StairBlock.FACING, net.minecraft.core.Direction.EAST), 3);
        level.setBlock(step.above(), Blocks.SPRUCE_TRAPDOOR.defaultBlockState()
                .setValue(net.minecraft.world.level.block.TrapDoorBlock.FACING, net.minecraft.core.Direction.WEST)
                .setValue(net.minecraft.world.level.block.TrapDoorBlock.OPEN, true), 2);
        var body = EntityType.VILLAGER.create(level); body.setPos(step.getX() + .5, step.getY() + 1, step.getZ() + .5);
        helper.assertTrue(level.noCollision(body, body.getBoundingBox()), "the native body fits beside the open panel");
        var surface = SurfaceAnchor.at(step.getX(), step.getY(), step.getZ()); var surfaces = List.of(surface);
        helper.assertValueEqual(FrontierV3BodyObservation.capture(body, level, step).support(), java.util.Optional.of(surface), "departure records this support");
        var scope = new FrontierV3NavigationScope.Restricted(io.farfrontier.palemirror.frontier.v3.model.LocalNavigationEnvelope.along(surfaces, surfaces));
        helper.assertValueEqual(FrontierV3BodyPlacement.assess(level, EntityType.VILLAGER.create(level), surfaces, scope,
                FrontierV3BodyPlacementGameTests::villagerFloor).surface(), java.util.Optional.of(surface), "the recorded pose admits the returning body");
        helper.succeed();
    }

    private static BlockPos villagerFloor(net.minecraft.server.level.ServerLevel level, BlockPos floor) {
        return FrontierV3StandingPosition.aboveExactFloor(level, floor, io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER);
    }
}
