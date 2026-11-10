package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.process.AmbientActorProcess;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.npc.Villager;
import net.neoforged.neoforge.gametest.*;
import java.util.Optional;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3AmbientActorGameTests.*;

/** External native displacement must not leave an active actor planning from an old checkpoint. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3AmbientObservationGameTests {
    @GameTest(batch="pm-frontier-v3-scene-body-lifetime", templateNamespace="minecraft",
            template="bastion/treasure/big_air_full", timeoutTicks=100)
    public static void hotIdleActorObservesRealKnockbackWithoutInventingActivityArrival(GameTestHelper helper) {
        var level=helper.getLevel();var actor=new SubjectId("resident:1-1");
        var config=configurationAt(helper,new WorldId("frontier:hot-displacement-observation"),91L,actor);
        var store=new EphemeralStore();var runtime=FrontierV3ServerRuntime.start(config,store,10_000);
        initializeAdmission(level,config,store);
        var feet=helper.absolutePos(new BlockPos(0,1,0));
        for(int x=0;x<=5;x++)for(int z=0;z<=2;z++)prepareFloor(level,feet.offset(x,0,z));
        var observer=helper.makeMockServerPlayerInLevel();observer.setPos(feet.getX()+3.5,feet.getY(),feet.getZ()+2.5);
        var lease=AmbientActorProcess.nextLease(state(runtime),actor,runtime.checkpointImage().orElseThrow().instant());
        FrontierV3CommandSubmission.submit(runtime,"observation-prepare",actor.value(),new AmbientLeasePrepared(lease));
        publishProjectionBeforeManagedJoin(helper,level,runtime);
        helper.assertValueEqual(FrontierV3BodyAdmissionGameTestFixture.ambient(level,state(runtime),actor,bodyAt(feet)),
                FrontierV3AmbientActorExecutor.Result.APPLIED,"fixture has an actual indexed managed body");
        helper.runAfterDelay(1,()->{
            var body=(Villager)level.getEntity(FrontierV3AmbientActorExecutor.entityId(state(runtime),actor));
            FrontierV3ActorBodyController.confirmPresent(level,runtime,body);
            FrontierV3CommandSubmission.submit(runtime,"observation-hot",actor.value(),new AmbientBodyConfirmed(actor,lease.revision(),
                    AmbientBodyConfirmed.Boundary.ADMISSION,lease.handoffBody(),lease.handoffBody(),ActorBodyAuthority.current(state(runtime),actor),Optional.empty()));
            FrontierV3AmbientActorExecutor.tick(level,runtime);
            var before=state(runtime);var execution=before.actorExecutions().actors().get(actor).current();
            helper.assertTrue(execution.isPresent()&&!before.actorMovements().containsKey(actor),"fixture actor is active without a task movement");
            FrontierV3ControlledMobMotion.restoreOrdinaryPhysics(body);body.setOnGround(true);body.knockback(.9,-1,0);
            for(int turn=0;turn<35;turn++){FrontierV3MobMotionLifecycle.advanceAtEntityBoundary(body);body.aiStep();}
            var actual=FrontierV3SupportedBodyCapture.observe(level,body).orElseThrow();
            helper.assertTrue(body.onGround()&&!actual.equals(before.actorLocations().get(actor).body()),"real native impulse moved and landed the actor");
            helper.startSequence().thenWaitUntil(()->{
                FrontierV3AmbientActorExecutor.tick(level,runtime);
                helper.assertValueEqual(state(runtime).actorLocations().get(actor).body(),actual,
                        "fair bounded HOT probes eventually retain the actual supported pose");
            }).thenExecute(()->{
                var after=state(runtime);
                helper.assertValueEqual(after.actorExecutions().actors().get(actor).current(),execution,"observation cannot finish or replace activity");
                helper.assertTrue(!after.actorMovements().containsKey(actor),"an inspection cannot manufacture a task or movement arrival");
                body.discard();observer.discard();FrontierV3AmbientActorExecutor.forget(runtime);runtime.shutdown();
            }).thenSucceed();
        });
    }
    private FrontierV3AmbientObservationGameTests() { }
}
