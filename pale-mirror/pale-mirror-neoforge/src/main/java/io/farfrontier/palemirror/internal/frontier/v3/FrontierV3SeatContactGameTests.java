package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import java.util.Optional;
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
        var fixture = seated(helper); var level = helper.getLevel();
        var actor = fixture.actor(); var place = fixture.place(); var seat = fixture.seat(); var chair = fixture.chair();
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
            template = "bastion/treasure/big_air_full", timeoutTicks = 100)
    public static void dyingPassengerKeepsItsChairPhysicallyUnavailableUntilVanillaReleasesIt(GameTestHelper helper) {
        var fixture = seated(helper); var level = helper.getLevel();
        var visitor = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new BlockPos(4, 31, 6));
        var provider = new FrontierV3HandcraftedSeating();
        helper.assertValueEqual(provider.available(level, fixture.place(), visitor), Optional.of(false), "occupied chair excludes another resident");
        fixture.actor().hurt(level.damageSources().genericKill(), Float.MAX_VALUE);
        helper.assertFalse(fixture.actor().isAlive(), "the actual native body must die");
        helper.assertTrue(fixture.actor().isPassenger(), "death does not immediately detach the retained physical passenger");
        helper.assertValueEqual(provider.available(level, fixture.place(), visitor), Optional.of(false), "a dead passenger still excludes a new seat entry");
        helper.succeedWhen(() -> {
            helper.assertFalse(fixture.actor().isPassenger(), "vanilla death completion must release the physical passenger");
            helper.assertValueEqual(provider.available(level, fixture.place(), visitor), Optional.of(true), "physical release makes the intact chair available");
        });
    }

    private record Seated(net.minecraft.world.entity.npc.Villager actor, SeatPlace place, FrontierV3SeatEntity seat, BlockPos chair) {}
    private static Seated seated(GameTestHelper helper) {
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
        return new Seated(actor, place, seat, chair);
    }

}
