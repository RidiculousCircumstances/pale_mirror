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

    /** Adoption needs physical support, not arrival at the centre of a future work station. */
    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft", template = "bastion/treasure/big_air_full")
    public static void productionHandoffRequiresCurrentObservedSupport(GameTestHelper helper) {
        BlockPos support = helper.absolutePos(new BlockPos(4, 0, 4));
        helper.getLevel().setBlock(support, Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(support.above(), Blocks.AIR.defaultBlockState(), 3);
        helper.getLevel().setBlock(support.above(2), Blocks.AIR.defaultBlockState(), 3);
        Villager worker = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(4.5D, 1.0D, 4.5D));
        BodyPosition observed = new BodyPosition(support.getX(), support.getY() + 1, support.getZ());
        helper.assertTrue(FrontierV3ProductionWorkSceneExecutor.observedHandoffSurfaceIsCurrent(helper.getLevel(), worker, observed),
                "a body standing at its inferred support may transfer its exact production custody");
        worker.setPos(support.getX() + .2994225586649D, worker.getY(), support.getZ() + .7423973076949D);
        Vec3 offCentre = worker.position();
        helper.assertFalse(FrontierV3SemanticMovement.arrived(helper.getLevel(), worker, observed.supportingSurface()),
                "adopting a supported body must not weaken final work-station arrival");
        helper.assertTrue(FrontierV3ProductionWorkSceneExecutor.observedHandoffSurfaceIsCurrent(helper.getLevel(), worker, observed),
                "an off-centre supported body must transfer without first moving or teleporting");
        helper.assertValueEqual(worker.position(), offCentre, "adoption observation never corrects the physical pose");
        worker.setPos(worker.getX(), worker.getY() + .90D, worker.getZ());
        helper.assertFalse(FrontierV3ProductionWorkSceneExecutor.observedHandoffSurfaceIsCurrent(helper.getLevel(), worker, observed),
                "the same rounded body cell while vertically in-flight must defer the transfer rather than invent a floor");
        worker.setPos(offCentre);
        helper.getLevel().setBlock(support.above(), Blocks.STONE.defaultBlockState(), 3);
        helper.assertFalse(FrontierV3ProductionWorkSceneExecutor.observedHandoffSurfaceIsCurrent(helper.getLevel(), worker, observed),
                "real block intersection still prevents adoption");
        helper.getLevel().setBlock(support.above(),Blocks.AIR.defaultBlockState(),2);
        helper.getLevel().setBlock(support,Blocks.IRON_TRAPDOOR.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HALF,net.minecraft.world.level.block.state.properties.Half.TOP)
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED,true),2);
        worker.setPos(worker.getX(),support.getY()+1.0D,worker.getZ());
        helper.assertValueEqual(FrontierV3SupportedBodyCapture.observe(helper.getLevel(),worker),java.util.Optional.of(observed),
                "the recorded pursuit stop stood above the water inside a closed top trapdoor");
        helper.getLevel().setBlock(support,Blocks.STONE_SLAB.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED,true),2);
        worker.setPos(worker.getX(),support.getY()+.5D,worker.getZ());
        helper.assertTrue(FrontierV3SupportedBodyCapture.observe(helper.getLevel(),worker).isEmpty(),
                "a waterlogged lower slab does not provide a dry body below the fluid plane");
        helper.getLevel().setBlock(support,Blocks.STONE_SLAB.defaultBlockState(),2);
        helper.succeed();
    }

    @GameTest(batch = "pm-frontier-v3-scene-harvest-support", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 20)
    public static void farmerReleaseCapturesRealCollisionSupportButNotAnAirborneBody(GameTestHelper helper) {
        BlockPos support = helper.absolutePos(new BlockPos(2, 8, 2));
        helper.getLevel().setBlock(support, Blocks.FARMLAND.defaultBlockState(), 3);
        helper.getLevel().setBlock(support.above(), Blocks.AIR.defaultBlockState(), 3);
        helper.getLevel().setBlock(support.above(2), Blocks.AIR.defaultBlockState(), 3);
        Villager worker = helper.spawnWithNoFreeWill(EntityType.VILLAGER,
                new Vec3(2.5D, 8.9375D, 2.5D));
        helper.runAtTickTime(2, () -> {
            helper.assertValueEqual(FrontierV3SupportedBodyCapture.observe(helper.getLevel(), worker),
                    java.util.Optional.of(new BodyPosition(support.getX(), support.getY() + 1, support.getZ())),
                    "the release body follows the real farmland collision top, not the transient onGround flag");
            BodyPosition expected = new BodyPosition(support.getX(), support.getY() + 1, support.getZ());
            helper.assertValueEqual(FrontierV3BodyObservation.capture(worker,
                    helper.getLevel().getChunkSource().getChunkNow(support.getX() >> 4, support.getZ() >> 4),
                    support.below()).supportedBody(), java.util.Optional.of(expected),
                    "a stale native support hint cannot round fractional farmland feet down into stone");
            helper.assertValueEqual(FrontierV3AmbientActorExecutor.observedBody(worker), expected,
                    "ambient WORK release must agree with harvest on fractional farmland feet");
            helper.assertValueEqual(FrontierV3SurfaceObservation.observedBody(worker), expected,
                    "navigation observations share the same body conversion");
            helper.assertTrue(FrontierV3SemanticMovement.arrived(helper.getLevel(), worker, expected.supportingSurface()),
                    "supported farmland feet satisfy the common semantic arrival contract");
            Villager neighbour = helper.spawnWithNoFreeWill(EntityType.VILLAGER,
                    new Vec3(2.5D, 8.9375D, 2.5D));
            helper.assertTrue(!FrontierV3SemanticMovement.targetIsNavigable(helper.getLevel(), worker, expected.supportingSurface()),
                    "another living body still blocks prospective admission to the station");
            helper.assertTrue(FrontierV3SemanticMovement.arrived(helper.getLevel(), worker, expected.supportingSurface()),
                    "a neighbour cannot revoke the current worker's observed support or prepared effect station");
            neighbour.discard();
            helper.getLevel().setBlock(support.above(), Blocks.STONE.defaultBlockState(), 3);
            helper.assertTrue(!FrontierV3SemanticMovement.arrived(helper.getLevel(), worker, expected.supportingSurface()),
                    "real block intrusion still invalidates actual station clearance");
            helper.getLevel().setBlock(support.above(), Blocks.AIR.defaultBlockState(), 3);
            helper.assertValueEqual(FrontierV3SupportedBodyCapture.observeDeparting(helper.getLevel(), worker),
                    java.util.Optional.of(expected), "departure uses the same supported body");
            FrontierV3ActorCarrierComposition.stamp(worker, new FrontierV3ActorCarrierComposition.Declaration(
                    new io.farfrontier.palemirror.frontier.v3.api.SubjectId("resident:body-observation"),
                    io.farfrontier.palemirror.frontier.v3.model.ActorKind.RESIDENT,
                    FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, worker.getUUID(),
                    FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0L, 1L));
            var saved = worker.saveWithoutId(new net.minecraft.nbt.CompoundTag());
            helper.assertValueEqual(FrontierV3BodyObservationSave.read(saved, worker.getX(), worker.getY(), worker.getZ()),
                    java.util.Optional.of(expected), "vanilla save carries the exact support-normalized observation");
            helper.getLevel().setBlock(support, Blocks.STONE_SLAB.defaultBlockState(), 3);
            worker.setPos(worker.getX(), support.getY() + 0.5D, worker.getZ());
            helper.assertValueEqual(FrontierV3AmbientActorExecutor.observedBody(worker), expected,
                    "partial slab support also preserves nominal feet height");
            worker.setPos(worker.getX(), worker.getY() + 1.0D, worker.getZ());
            helper.assertTrue(FrontierV3SupportedBodyCapture.observe(helper.getLevel(), worker).isEmpty(),
                    "an airborne body must not be labelled as supported by stale getOnPos data");
            helper.assertTrue(FrontierV3BodyObservation.capture(worker).support().isEmpty(),
                    "the common observation explicitly classifies an unsupported pose");
            helper.assertTrue(!FrontierV3SemanticMovement.arrived(helper.getLevel(), worker, expected.supportingSurface()),
                    "stale Minecraft support cannot confirm an airborne semantic arrival");
            worker.discard(); helper.succeed();
        });
    }
}
