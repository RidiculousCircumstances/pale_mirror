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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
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

    private FrontierV3ClinicalGameTests(){}
}
