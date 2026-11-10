package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Native contact evidence, independent of the activity's canonical outcome. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3SeatContactGameTests {
    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 40)
    public static void savedPassengerAndFinalUnloadKeepTheSamePreDismountObservation(GameTestHelper helper) {
        var level = helper.getLevel();
        var chair = helper.absolutePos(new BlockPos(6, 31, 6));
        for (int x = 4; x <= 8; x++) for (int z = 4; z <= 8; z++) {
            var floor = helper.absolutePos(new BlockPos(x, 30, z));
            level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
            for (int y = 1; y <= 4; y++) level.setBlock(floor.above(y), Blocks.AIR.defaultBlockState(), 3);
        }
        level.setBlock(chair, net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                net.minecraft.resources.ResourceLocation.parse("handcrafted:spruce_chair")).defaultBlockState(), 3);
        var actor = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new BlockPos(5, 31, 6));
        var id = new SubjectId("resident:seat-unload-native");
        var execution = new ActorExecutionId(id, ActorActivityKind.MEAL, new SubjectId("claim:seat-unload-native"), 1);
        var authority = new ActorActuationId(new ActorBodyId(id, 7), execution);
        var approach = SurfaceAnchor.at(chair.getX()-1, chair.getY()-1, chair.getZ());
        var place = new SeatPlace(new SeatPlace.Id(new SubjectId("structure:seat-unload-native"), "dining"),
                new SubjectId("settlement:1"), io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSeat.Kind.HANDCRAFTED_CHAIR,
                "handcrafted:spruce_chair", new BlockPosition(chair.getX(), chair.getY(), chair.getZ()),
                Optional.empty(), approach, approach, FacilityFacing.NORTH);
        FrontierV3ActorCarrierComposition.stamp(actor, new FrontierV3ActorCarrierComposition.Declaration(id, ActorKind.RESIDENT,
                FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, actor.getUUID(),
                FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0, 7));
        var seat = FrontierV3SeatEntity.create(level, new io.farfrontier.palemirror.frontier.v3.api.WorldId("frontier:seat-unload-native"),
                authority, actor.getUUID(), place, 1);
        helper.assertTrue(level.addFreshEntity(seat) && actor.startRiding(seat), "actual managed Handcrafted passenger must mount");
        seat.positionRider(actor);
        var expected = place.contact().standingBody();
        helper.assertValueEqual(FrontierV3BodyObservation.position(actor), expected, "mounted contact is the chair support");
        helper.assertValueEqual(FrontierV3BodyObservation.capture(actor,
                level.getChunkSource().getChunkNow(chair.getX() >> 4, chair.getZ() >> 4), chair.below()).position(), expected,
                "the terrain-unload path must resolve the same carrier contact despite a lower getOnPos hint");
        var saved = seat.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        var savedActor = saved.getList("Passengers", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
        var pose = savedActor.getList("Pos", net.minecraft.nbt.Tag.TAG_DOUBLE);
        helper.assertValueEqual(FrontierV3BodyObservationSave.read(savedActor, pose.getDouble(0), pose.getDouble(1), pose.getDouble(2)),
                Optional.of(expected), "passenger save carries its exact contact before vanilla detaches it");
        // Same order as PersistentEntitySectionManager: serialize tree, remove root, remove passenger.
        seat.setRemoved(net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_TO_CHUNK);
        helper.assertFalse(actor.isPassenger(), "root removal must exercise vanilla's automatic dismount");
        helper.assertFalse(FrontierV3BodyObservation.position(actor).equals(expected), "the post-dismount pose must differ in this regression");
        actor.setRemoved(net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_TO_CHUNK);
        helper.assertValueEqual(FrontierV3BodyObservation.captureForDeparture(actor).position(), expected,
                "final unload must agree with the serialized passenger, not the cleanup dismount");
        FrontierV3BodyObservation.forgetDeparture(actor);
        helper.assertFalse(FrontierV3BodyObservation.captureForDeparture(actor).position().equals(expected),
                "forgetting an old lifetime must remove its pre-dismount evidence");
        helper.succeed();
    }
    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 40)
    public static void savedApplicationObservationSurvivesDisplacementWithoutReplayingThePose(GameTestHelper helper) {
        var level = helper.getLevel();
        for (int x = 3; x <= 9; x++) for (int z = 3; z <= 9; z++) {
            var floor = helper.absolutePos(new BlockPos(x, 30, z));
            level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
            for (int y = 1; y <= 4; y++) level.setBlock(floor.above(y), Blocks.AIR.defaultBlockState(), 3);
        }
        var chair = helper.absolutePos(new BlockPos(6, 31, 6));
        var actor = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new BlockPos(5, 31, 6));
        var id = new SubjectId("resident:seat-contact-native");
        var execution = new ActorExecutionId(id, ActorActivityKind.MEAL, new SubjectId("claim:seat-contact-native"), 1);
        var authority = new ActorActuationId(new ActorBodyId(id, 7), execution);
        var approach = SurfaceAnchor.at(chair.getX()-1, chair.getY()-1, chair.getZ());
        var place = new SeatPlace(new SeatPlace.Id(new SubjectId("structure:seat-contact-native"), "dining"),
                new SubjectId("settlement:1"), io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSeat.Kind.HANDCRAFTED_CHAIR,
                "handcrafted:spruce_chair", "handcrafted:spruce_table",
                new BlockPosition(chair.getX(), chair.getY(), chair.getZ()),
                new BlockPosition(chair.getX(), chair.getY(), chair.getZ()+1), approach, approach, FacilityFacing.SOUTH);
        var use = SeatUse.reserve(execution, place, 0).prepared(authority, SeatUse.Action.ENTER, SeatUse.ExecutionMode.LOCAL);
        var mutations = new AtomicInteger();
        var contact = new FrontierV3SeatProvider.Contact(() -> true, () -> {
            mutations.incrementAndGet();
            actor.setPos(chair.getX()+.5, chair.getY(), chair.getZ()+.5);
            FrontierV3BodyObservation.refreshGroundContact(level, actor);
            return FrontierV3NativeEffect.Outcome.APPLIED;
        });
        helper.runAfterDelay(1, () -> {
            helper.assertTrue(FrontierV3SeatExecutor.changePose(actor, use, authority, contact)
                    == FrontierV3NativeEffect.Outcome.APPLIED, "native application must capture actual support");
            var observed = FrontierV3SupportedBodyCapture.observe(level, actor).orElseThrow();
            var saved = actor.getPersistentData().copy();
            actor.setPos(chair.getX()-1+.5, chair.getY(), chair.getZ()+.5);
            FrontierV3BodyObservation.refreshGroundContact(level, actor);
            var displaced = actor.position();
            actor.getPersistentData().merge(saved); // Reload the independently saved actor participant evidence.
            helper.assertTrue(FrontierV3SeatExecutor.applicationObservation(actor, authority, use).equals(Optional.of(observed)),
                    "saved fact must survive a later physical pose");
            helper.assertTrue(FrontierV3SeatExecutor.applicationObservation(actor,
                    new ActorActuationId(new ActorBodyId(id, 8), execution), use).isEmpty(), "another body epoch cannot use this fact");
            for (var dimension : java.util.List.of("actor", "activityKind", "owner", "generation", "physicalEpoch", "revision", "mode", "action", "observedX")) {
                actor.getPersistentData().getCompound("pm_v3_seat_operation").remove(dimension);
                helper.assertTrue(FrontierV3SeatExecutor.applicationObservation(actor, authority, use).isEmpty(),
                        "missing native observation dimension must fail closed: " + dimension);
                actor.getPersistentData().merge(saved);
            }
            helper.assertTrue(FrontierV3SeatExecutor.changePose(actor, use, authority, contact)
                    == FrontierV3NativeEffect.Outcome.APPLIED && mutations.get()==1 && actor.position().equals(displaced),
                    "an applied attempt can be acknowledged without replaying an old body pose");
            actor.discard(); helper.succeed();
        });
    }
}
