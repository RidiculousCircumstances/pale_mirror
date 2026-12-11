package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Native collision/gravity and controller handoff; model custody has separate lifecycle coverage. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3WaterNavigationGameTests {
    private FrontierV3WaterNavigationGameTests() { }

    @GameTest(batch="pm-frontier-v3-scene-local-navigation",templateNamespace="minecraft",
            template="bastion/treasure/big_air_full",timeoutTicks=240)
    public static void retainedSwimmingLeavesWaterOnAFullBlockBank(GameTestHelper helper){
        var level=helper.getLevel();
        for(int x=2;x<=13;x++)for(int z=2;z<=8;z++){
            var base=helper.absolutePos(new BlockPos(x,28,z));
            level.setBlock(base,Blocks.STONE.defaultBlockState(),3);
            boolean wet=x>=5&&x<=10;
            level.setBlock(base.above(),(wet?Blocks.WATER:Blocks.STONE).defaultBlockState(),3);
            level.setBlock(base.above(2),(wet?Blocks.WATER:Blocks.STONE).defaultBlockState(),3);
            for(int y=3;y<=5;y++)level.setBlock(base.above(y),Blocks.AIR.defaultBlockState(),3);
        }
        var actor=helper.spawnWithNoFreeWill(EntityType.VILLAGER,new Vec3(4.5,31,5.5));
        var subject=new SubjectId("test:water-body");
        var origin=helper.absolutePos(new BlockPos(4,30,5));
        var end=helper.absolutePos(new BlockPos(11,30,5));
        var entry=new NavigationContact(SurfaceAnchor.at(origin.getX(),origin.getY(),origin.getZ()),origin.getX()+.5,origin.getY()+1,origin.getZ()+.5);
        var exit=new NavigationContact(SurfaceAnchor.at(end.getX(),end.getY(),end.getZ()),end.getX()+.5,end.getY()+1,end.getZ()+.5);
        var profile=new UnitNavigationProfile(600000,1950000,1,1,Set.of(TraversalCapability.PEDESTRIAN,TraversalCapability.SWIMMING),true);
        var water=new ArrayList<BlockPosition>();
        for(int x=5;x<=10;x++){var at=helper.absolutePos(new BlockPos(x,30,5));water.add(new BlockPosition(at.getX(),at.getY(),at.getZ()));}
        var crossing=new WaterCrossing(entry,exit,profile,water,6);
        var order=new MovementOrder(new SubjectId("test:water-job"),subject,1,1,List.of(exit.support()),TraversalCapability.PEDESTRIAN,MovementOrder.ArrivalPolicy.EXACT_STATION);
        var entered=new AtomicBoolean();var started=new AtomicBoolean();var turns=new java.util.concurrent.atomic.AtomicInteger();
        helper.onEachTick(()->{
            if(started.compareAndSet(false,true)){
                // Retain a genuine old native provider before the water handoff.
                var oldGoal=new FrontierV3GoalNavigation.Goal(List.of(entry.support()),TraversalCapability.PEDESTRIAN,
                        new FrontierV3NavigationScope.Restricted(LocalNavigationEnvelope.around(entry.support().standingBody(),entry.support().standingBody())),Optional.empty(),List.of());
                FrontierV3GoalNavigation.pursue(level,actor,oldGoal);
                FrontierV3ActorCarrierComposition.stamp(actor,new FrontierV3ActorCarrierComposition.Declaration(subject,ActorKind.RESIDENT,
                        FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY,actor.getUUID(),FrontierV3ActorCarrierComposition.Representation.LIVE_BODY,0,1));
                FrontierV3ControlledMobMotion.swim(actor,new ActorBodyId(subject,1),WaterJourney.depart(order,crossing,level.getGameTime(),.2,1).pause(level.getGameTime()));
            }
            FrontierV3MobMotionLifecycle.advanceAtEntityBoundary(actor);
            if(actor.isInWater())entered.set(true);
            int turn=turns.incrementAndGet();
            if(turn%20==0)PaleMirrorMod.LOGGER.info("PMV3_WATER_NATIVE_TEST turn={} position={} velocity={} water={} cursor={} motion={}",turn,
                    actor.position(),actor.getDeltaMovement(),actor.isInWater(),FrontierV3ControlledMobMotion.readiness(actor),FrontierV3ControlledMobMotion.motionObservation(actor));
            helper.assertTrue(turn<230,"water traversal stalled: position="+actor.position()+" cursor="+FrontierV3ControlledMobMotion.readiness(actor)
                    +" motion="+FrontierV3ControlledMobMotion.motionObservation(actor));
            helper.assertTrue(actor.isAlive(),"native swimming must not drown or acquire synthetic fall damage");
            if(entered.get()&&FrontierV3BodyObservation.capture(actor).support().filter(exit.support()::equals).isPresent()
                    &&actor.position().distanceTo(new Vec3(exit.x(),exit.feetY(),exit.z()))<.08){
                FrontierV3ControlledMobMotion.stopSwimming(actor);actor.discard();helper.succeed();
            }
        });
    }
}
