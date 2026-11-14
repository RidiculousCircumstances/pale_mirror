package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorItems;
import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.clinical.*;
import io.farfrontier.palemirror.frontier.v3.model.rest.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Actual vanilla effects/pose serialization; domain scheduling and a player flow have separate checks. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3ClinicalGameTests {

    @GameTest(batch="pm-frontier-v3-scene-local-navigation",templateNamespace="minecraft",template="bastion/treasure/big_air_full",timeoutTicks=40)
    public static void actualNativeRecipeCraftsFourBandagesFromOneCloth(GameTestHelper h){
        var recipe=h.getLevel().getRecipeManager().byKey(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(PaleMirrorMod.MOD_ID,"bandages")).orElseThrow().value();
        var input=net.minecraft.world.item.crafting.CraftingInput.of(1,1,List.of(new ItemStack(PaleMirrorItems.CLOTH.get())));
        h.assertTrue(recipe instanceof net.minecraft.world.item.crafting.CraftingRecipe,"bandage production retains an actual native crafting recipe");
        var crafting=(net.minecraft.world.item.crafting.CraftingRecipe)recipe;
        var result=crafting.assemble(input,h.getLevel().registryAccess());
        h.assertTrue(crafting.matches(input,h.getLevel())&&result.is(PaleMirrorItems.BANDAGE.get())&&result.getCount()==4,"native recipe yields four bandages from one cloth without fuel");
        h.succeed();
    }
    @GameTest(batch="pm-frontier-v3-scene-local-navigation",templateNamespace="minecraft",template="bastion/treasure/big_air_full",timeoutTicks=40)
    public static void actualClinicalCatalogMatchesNativeRecipeAndFuelDefinitions(GameTestHelper h){
        try{FrontierV3NativeProductionDefinitions.validate(h.getLevel().getServer(),FrontierRulesets.installed("frontier-v3-clinical-care-r35").production());}
        catch(IllegalArgumentException mismatch){h.fail(mismatch.getMessage());return;}h.succeed();
    }

    private static Villager person(GameTestHelper h,int x){
        var floor=h.absolutePos(new BlockPos(x,1,3));h.getLevel().setBlock(floor,Blocks.STONE.defaultBlockState(),3);
        for(int y=1;y<=3;y++)h.getLevel().setBlock(floor.above(y),Blocks.AIR.defaultBlockState(),3);
        return h.spawnWithNoFreeWill(EntityType.VILLAGER,new net.minecraft.world.phys.Vec3(x+.5,2,3.5));
    }
    private static ClinicalTend tend(Villager medic,Villager patient){
        var actor=new SubjectId("resident:native-medic");var target=new SubjectId("resident:native-patient");var owner=new SubjectId("clinical:native-tend");
        var a=new ActorActuationId(new ActorBodyId(actor,1),new ActorExecutionId(actor,ActorActivityKind.CLINICAL_CARE,owner,1));
        var p=new ActorActuationId(new ActorBodyId(target,1),new ActorExecutionId(target,ActorActivityKind.CLINICAL_CARE,new SubjectId("clinical:native-patient"),1));
        var lot=new SubjectId("lot:native-bandage");var binding=new PhysicalStackBinding(new SubjectId("binding:native-bandage"),new SubjectId("custody:native-bandage"),
                new PhysicalStackAddress.ActorPocket(actor,medic.getUUID(),0),1,"pale_mirror:bandage",Map.of(lot,3),Map.of(),"");
        return new ClinicalTend(a,p,binding,lot,ClinicalWound.observed(target,FixedScalar.whole(10),FixedScalar.whole(20),0),700,4*FixedScalar.SCALE,1,0,100);
    }
    private FrontierV3ClinicalGameTests(){}
}
