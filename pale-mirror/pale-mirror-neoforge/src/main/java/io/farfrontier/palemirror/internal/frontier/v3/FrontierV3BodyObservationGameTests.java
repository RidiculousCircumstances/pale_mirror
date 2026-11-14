package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.model.BodyPosition;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Physical regression for the common body capture, including its vanilla save hook. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3BodyObservationGameTests {
    private FrontierV3BodyObservationGameTests() { }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft", template = "bastion/treasure/big_air_full")
    public static void fenceSideDepartureSurvivesSaveAndExactReconstruction(GameTestHelper helper) {
        var level = helper.getLevel(); var support = helper.absolutePos(new BlockPos(4, 0, 4));
        for (int x = -1; x <= 2; x++) for (int z = -1; z <= 1; z++) {
            level.setBlock(support.offset(x, 0, z), Blocks.STONE.defaultBlockState(), 3);
            for (int y = 1; y <= 3; y++) level.setBlock(support.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
        }
        level.setBlock(support.above(), Blocks.SPRUCE_FENCE.defaultBlockState()
                .setValue(net.minecraft.world.level.block.FenceBlock.NORTH, true)
                .setValue(net.minecraft.world.level.block.FenceBlock.SOUTH, true), 3);
        var worker = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(4.925000011921D, 1, 4.5D));
        FrontierV3BodyObservation.refreshGroundContact(level, worker);
        var observed = FrontierV3BodyObservation.capture(worker);
        helper.assertTrue(observed.departureContact().isPresent(), "supported east-side pose must not be rounded into the fence");
        var contact = observed.departureContact().orElseThrow();
        helper.assertTrue(FrontierV3StandingPosition.supportsContact(level, contact,
                io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER), "current native shape proves actual support");
        var tag = new net.minecraft.nbt.CompoundTag();
        tag.put(FrontierV3BodyObservationSave.KEY, FrontierV3BodyObservationSave.encode(observed, worker.getX(), worker.getY(), worker.getZ()));
        helper.assertValueEqual(FrontierV3BodyObservationSave.readDepartureContact(tag, worker.getX(), worker.getY(), worker.getZ()),
                java.util.Optional.of(contact), "save retains the same component and exact physical point");
        worker.discard();
        var prototype = EntityType.VILLAGER.create(level);
        var surface = contact.support(); var surfaces = java.util.List.of(surface);
        var scope = new FrontierV3NavigationScope.Restricted(
                io.farfrontier.palemirror.frontier.v3.model.LocalNavigationEnvelope.along(surfaces, surfaces));
        helper.assertTrue(FrontierV3BodyPlacement.assess(level, prototype, surfaces, scope,
                (world, position) -> FrontierV3StandingPosition.aboveExactFloor(world, position,
                        io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER)).surface().isEmpty(),
                "centred reconstruction is physically blocked");
        helper.assertTrue(FrontierV3BodyPlacement.assessRetained(level, prototype, contact,
                io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER,
                scope, ignored -> FrontierV3BodyPlacement.Permission.exact(true)).surface().isPresent(), "retained actual point is reconstructible");
        helper.assertTrue(FrontierV3BodyPlacement.assessRetained(level, prototype, contact,
                io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER,
                scope, ignored -> FrontierV3BodyPlacement.Permission.exact(false)).surface().isEmpty(), "physical evidence grants no owner permission");
        level.setBlock(support.east().above(), Blocks.STONE.defaultBlockState(), 3);
        helper.assertTrue(FrontierV3BodyPlacement.assessRetained(level, prototype, contact,
                io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER,
                scope, ignored -> FrontierV3BodyPlacement.Permission.exact(true)).surface().isEmpty(), "new intrusion invalidates the retained pose");
        prototype.discard(); helper.succeed();
    }

}
