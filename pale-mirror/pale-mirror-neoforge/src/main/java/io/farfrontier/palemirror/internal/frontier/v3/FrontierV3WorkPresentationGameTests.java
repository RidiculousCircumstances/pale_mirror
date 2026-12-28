package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ActorKind;
import io.farfrontier.palemirror.internal.network.ResidentWorkGesture;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** What a player sees of an owned body, through its real entity turns. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3WorkPresentationGameTests {
    private FrontierV3WorkPresentationGameTests() { }

    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 200)
    public static void labourRepeatsItsGestureAndTheHeadThenReturnsLevel(GameTestHelper helper) {
        var level = helper.getLevel();
        for (int x = 2; x <= 6; x++) for (int z = 2; z <= 6; z++)
            level.setBlock(helper.absolutePos(new BlockPos(x, 28, z)), Blocks.STONE.defaultBlockState(), 3);
        var actor = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new Vec3(4.5, 29, 4.5));
        FrontierV3ActorCarrierComposition.stamp(actor, new FrontierV3ActorCarrierComposition.Declaration(new SubjectId("test:labour-body"),
                ActorKind.RESIDENT, FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, actor.getUUID(),
                FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0, 1));
        FrontierV3ControlledMobMotion.restoreOrdinaryPhysics(actor);
        var crop = actor.position().add(1, .5, 0);
        var turn = new AtomicInteger();
        long[] deadline = new long[1];
        helper.onEachTick(() -> {
            int now = turn.incrementAndGet();
            if (now == 5) {
                deadline[0] = level.getGameTime() + 40;
                FrontierV3WorkPresentation.work(actor, ResidentWorkGesture.CULTIVATE, crop, deadline[0]);
            }
            if (now == 24) {
                actor.setYRot(180);
                FrontierV3WorkPresentation.work(actor, ResidentWorkGesture.CULTIVATE, actor.position().add(.04, .5, .02), deadline[0]);
            }
            if (now > 10 && level.getGameTime() < deadline[0]) {
                helper.assertTrue(FrontierV3WorkPresentation.active(actor), "accepted labour stays visible until its deadline");
                helper.assertTrue(actor.getXRot() > 10 && actor.getXRot() <= actor.getMaxHeadXRot() + .01f, "a worker looks down at the crop: " + actor.getXRot());
                if (now > 25) helper.assertTrue(Math.abs(Mth.wrapDegrees(actor.getYRot() - 180)) < 1 && Math.abs(actor.getXRot() - actor.getMaxHeadXRot()) < 1,
                        "a crop underfoot keeps the heading and one steady look: " + actor.getYRot() + "/" + actor.getXRot());
            }
            if (now == 60) {
                helper.assertTrue(!FrontierV3WorkPresentation.active(actor), "finished labour retires its cue");
                long cues = FrontierV3WorkPresentation.sequence(actor);
                helper.assertTrue(cues >= 5 && cues <= 8, "forty ticks of labour repeat a six-tick gesture: " + cues);
                helper.assertTrue(actor.getXRot() == 0, "the head levels after work: " + actor.getXRot());
                // The state a walking step used to leave behind.
                actor.setYHeadRot(actor.getYRot() + 70); actor.setXRot(35);
            }
            if (now == 75) {
                float turned = Math.abs(Mth.wrapDegrees(actor.getYHeadRot() - actor.yBodyRot));
                helper.assertTrue(turned < 1 && actor.getXRot() == 0, "a forgotten head angle returns to the body: " + turned + "/" + actor.getXRot());
                // Leisure asks for a look; nobody carried it out before.
                var aside = actor.getEyePosition().add(Vec3.directionFromRotation(0, actor.yBodyRot + 40).scale(3));
                actor.getLookControl().setLookAt(aside.x, aside.y, aside.z);
            }
            if (now == 76) {
                float turned = Math.abs(Mth.wrapDegrees(actor.getYHeadRot() - actor.yBodyRot));
                helper.assertTrue(turned > 3, "a requested look turns the head: " + turned);
                actor.discard(); helper.succeed();
            }
        });
    }
}
