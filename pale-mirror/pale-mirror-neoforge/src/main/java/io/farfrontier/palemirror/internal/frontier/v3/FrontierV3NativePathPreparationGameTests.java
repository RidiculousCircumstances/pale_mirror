package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.LocalNavigationEnvelope;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.LinkedHashSet;
import java.util.Optional;

/** Native geometry/collision evidence for discardable CPU continuations. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3NativePathPreparationGameTests {
    private FrontierV3NativePathPreparationGameTests() { }
    @GameTest(batch = "pm-frontier-v3-scene-native-continuations", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 180)
    public static void cooperativeNativeGraphDetoursAndRechecksAPlayerChangedEndpoint(GameTestHelper helper) {
        var level=helper.getLevel();var supports=new LinkedHashSet<BlockPosition>();
        for(int x=3;x<=16;x++)for(int z=3;z<=10;z++){
            var floor=helper.absolutePos(new BlockPos(x,30,z));level.setBlock(floor,Blocks.STONE.defaultBlockState(),3);
            for(int y=1;y<=4;y++)level.setBlock(floor.above(y),Blocks.AIR.defaultBlockState(),3);
            supports.add(new BlockPosition(floor.getX(),floor.getY(),floor.getZ()));
        }
        for(int z=3;z<=8;z++)for(int y=31;y<=33;y++)level.setBlock(helper.absolutePos(new BlockPos(8,y,z)),Blocks.STONE.defaultBlockState(),3);
        var landing=helper.absolutePos(new BlockPos(14,31,5));level.setBlock(landing,Blocks.STONE.defaultBlockState(),3);
        supports.add(new BlockPosition(landing.getX(),landing.getY(),landing.getZ()));
        var scope=new FrontierV3NavigationScope.Restricted(new LocalNavigationEnvelope(supports));
        var actor=helper.spawnWithNoFreeWill(EntityType.VILLAGER,new Vec3(4.5,31,5.5));actor.setNoGravity(true);
        var target=landing.above();var origin=actor.position();var phase=new java.util.concurrent.atomic.AtomicInteger();
        helper.onEachTick(()->{
            try {
                var query=FrontierV3PedestrianTraffic.progressQuery(level,actor,target,scope,Optional.of(
                        io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER),
                        io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianTraversalPolicy.ORDINARY);
                helper.assertTrue(actor.position().equals(origin),"a prepared path must never move its actor or claim arrival");
                if(phase.get()==0){
                    helper.assertTrue(FrontierV3PhysicalPathPolicy.reject(level,query.path(),scope).isEmpty() && query.clearanceVerified(),"native detour must complete: "+query);
                    boolean around=false;for(int i=0;i<query.path().getNodeCount();i++)if(query.path().getNode(i).z>=helper.absolutePos(new BlockPos(0,0,9)).getZ())around=true;
                    helper.assertTrue(around,"cooperative search must obey the real wall, not its straight-line heuristic");
                    helper.assertTrue(query.path().getEndNode().y==target.getY(),"the real native path must climb the one-block raised landing");
                    for(int i=0;i<query.path().getNodeCount();i++){
                        var n=query.path().getNode(i);
                        helper.assertTrue(scope.permits(new BlockPosition(n.x,n.y-1,n.z)),"headroom probing cannot authorize an off-scope standing contact");
                    }
                    level.setBlock(target,Blocks.STONE.defaultBlockState(),3);level.setBlock(target.above(),Blocks.STONE.defaultBlockState(),3);phase.incrementAndGet();
                }else{
                    helper.assertTrue(FrontierV3PhysicalPathPolicy.reject(level,query.path(),scope).isPresent() || !query.clearanceVerified(),"a changed solid endpoint cannot reuse earlier positive preparation");
                    FrontierV3PedestrianTraffic.forget(actor);actor.discard();helper.succeed();
                }
            }catch(FrontierV3ClearanceProbe.Pending waiting){ /* The next real native turn resumes the same read. */ }
        });
    }

    @GameTest(batch = "pm-frontier-v3-scene-native-continuations", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 180)
    public static void cooperativeNativeTrafficChecksTheCurrentPedestrianAfterPreparation(GameTestHelper helper) {
        var level=helper.getLevel();var supports=new LinkedHashSet<BlockPosition>();
        for(int x=3;x<=15;x++)for(int z=3;z<=8;z++){
            var floor=helper.absolutePos(new BlockPos(x,30,z));level.setBlock(floor,Blocks.STONE.defaultBlockState(),3);
            for(int y=1;y<=3;y++)level.setBlock(floor.above(y),Blocks.AIR.defaultBlockState(),3);
            supports.add(new BlockPosition(floor.getX(),floor.getY(),floor.getZ()));
        }
        var scope=new FrontierV3NavigationScope.Restricted(new LocalNavigationEnvelope(supports));
        var actor=helper.spawnWithNoFreeWill(EntityType.VILLAGER,new Vec3(4.5,31,5.5));actor.setNoGravity(true);
        var peer=helper.spawnWithNoFreeWill(EntityType.VILLAGER,new Vec3(14.5,31,5.5));peer.setNoGravity(true);
        var target=helper.absolutePos(new BlockPos(14,31,5));var origin=actor.position();var phase=new java.util.concurrent.atomic.AtomicInteger();
        var detourTurns=new java.util.concurrent.atomic.AtomicInteger();
        helper.onEachTick(()->{
            if(phase.get()==2 && detourTurns.getAndIncrement()==1){var p=helper.absolutePos(new BlockPos(10,31,5));peer.setPos(p.getX()+.5,p.getY(),p.getZ()+.5);}
            try{
                var requested=phase.get()==1?target.offset(-1,0,1):target;
                var query=FrontierV3PedestrianTraffic.progressQuery(level,actor,requested,scope,Optional.of(
                        io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER),
                        io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianTraversalPolicy.ORDINARY);
                helper.assertTrue(actor.position().equals(origin),"a native query cannot steer the requester");
                if(phase.get()==0) {
                    helper.assertTrue(query.path()==null && query.trafficBlocked(level,scope) && !query.budgetExhausted(),
                            "a currently occupied endpoint is a traffic refusal, never an admitted path or exhausted terrain budget");
                    helper.assertTrue(query.blockers().stream().anyMatch(body->body.id().equals(peer.getUUID())),"refusal retains the actual blocking body");
                    phase.incrementAndGet();return;
                }
                helper.assertTrue(FrontierV3PhysicalPathPolicy.reject(level,query.path(),scope).isEmpty() && query.clearanceVerified(),"the pedestrian has an open detour");
                for(int i=1;i<query.path().getNodeCount();i++){
                    var n=query.path().getNode(i);var box=actor.getBoundingBox().move(n.x+.5-actor.getX(),n.y-actor.getY(),n.z+.5-actor.getZ());
                    helper.assertTrue(!box.intersects(peer.getBoundingBox()),"completed advice cannot cross the peer's CURRENT body");
                }
                if(phase.get()==1) {
                    helper.assertTrue(query.path().getEndNode().asBlockPos().equals(requested),"the next free declared station remains reachable beside an occupied endpoint");
                    var p=helper.absolutePos(new BlockPos(7,31,5));peer.setPos(p.getX()+.5,p.getY(),p.getZ()+.5);phase.incrementAndGet();return;
                }
                FrontierV3PedestrianTraffic.forget(actor);actor.discard();peer.discard();helper.succeed();
            }catch(FrontierV3ClearanceProbe.Pending waiting){ }
        });
    }
}
