package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3MealContactGameTests {
    private FrontierV3MealContactGameTests() { }
    @GameTest(batch = "pm-frontier-v3-scene-local-navigation", templateNamespace = "minecraft",
            template = "bastion/treasure/big_air_full", timeoutTicks = 20)
    public static void portableMealUsesActualSupportWithoutInventingStationArrival(GameTestHelper helper) {
        var level = helper.getLevel();
        for (int x=3;x<=7;x++) for (int z=3;z<=7;z++) {
            var floor=helper.absolutePos(new BlockPos(x,30,z));level.setBlock(floor,Blocks.STONE.defaultBlockState(),3);
            for(int y=1;y<=4;y++)level.setBlock(floor.above(y),Blocks.AIR.defaultBlockState(),3);
        }
        var floor=helper.absolutePos(new BlockPos(4,30,5));
        var station=SurfaceAnchor.at(floor.getX(),floor.getY(),floor.getZ());
        var actor=helper.spawnWithNoFreeWill(EntityType.VILLAGER,new Vec3(4.401588,31,5.259837));actor.setNoGravity(true);
        var here=meal(station,new MealDestination.Here(station));
        helper.assertTrue(!FrontierV3SemanticMovement.arrived(level,actor,station),"fixture must retain the observed off-centre pose");
        helper.assertTrue(FrontierV3MealContact.standingAt(level,actor,here,station),"personal consumption here must accept the real dry supported pose");
        helper.assertTrue(!FrontierV3MealContact.standingAt(level,actor,meal(station,new MealDestination.DiningArea(new SubjectId("facility:test"),"dining")),station),"assigned dining still needs exact station arrival");
        helper.assertTrue(!FrontierV3MealContact.standingAt(level,actor,here,station.offset(1,0,0)),"a neighbouring support is not the retained resting contact");
        level.setBlock(floor.above(),Blocks.STONE.defaultBlockState(),3);
        helper.assertTrue(!FrontierV3MealContact.standingAt(level,actor,here,station),"a colliding body cannot consume through the resting-contact gate");
        level.setBlock(floor.above(),Blocks.AIR.defaultBlockState(),3);level.setBlock(floor,Blocks.AIR.defaultBlockState(),3);
        helper.assertTrue(!FrontierV3MealContact.standingAt(level,actor,here,station),"missing actual support must refuse the same meal");
        actor.discard();helper.succeed();
    }
    private static ResidentMeal meal(SurfaceAnchor station, MealDestination destination) {
        var actor=new SubjectId("resident:meal-contact");var claim=new SubjectId("claim:meal-contact");var account=new SubjectId("custody:meal-contact");
        return new ResidentMeal(actor,new SubjectId("settlement:test"),new ResidentFoodSource.Personal(actor,account,new ActorItemSlot.Pocket(0)),station,destination,account,
                new FoodPortion("minecraft:bread",100,Map.of(new SubjectId("lot:meal-contact"),1)),claim,Optional.empty(),ResidentMeal.Phase.CONSUME,0,
                Optional.empty(),Optional.empty(),Optional.empty(),new ActorExecutionId(actor,ActorActivityKind.MEAL,claim,1));
    }
}
