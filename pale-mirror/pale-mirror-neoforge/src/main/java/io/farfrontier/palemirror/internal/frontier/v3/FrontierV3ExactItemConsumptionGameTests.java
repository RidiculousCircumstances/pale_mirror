package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.ExactItemStack;
import io.farfrontier.palemirror.frontier.v3.model.CommunalDiningPlan;
import io.farfrontier.palemirror.frontier.v3.model.FrontierBootstrapper;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.model.InventoryCustody;
import io.farfrontier.palemirror.frontier.v3.model.ResidentBirthStarted;
import io.farfrontier.palemirror.frontier.v3.process.PopulationBirthProcess;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Loaded-world evidence for the non-replayable exact-count consumption boundary. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3ExactItemConsumptionGameTests {
    private FrontierV3ExactItemConsumptionGameTests() { }

    @GameTest(batch = "pm-frontier-v3-exact-consumption", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 20)
    public static void birthFoodCommitsOneCanonicalRationWithoutAPlayerMaterializationPermit(GameTestHelper helper) {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:birth-consumption-game-test"), 91L));
        var settlement = state.bootstrap().settlements().getFirst(); SubjectId depot = CommunalDiningPlan.initialFoodStorage(state.bootstrap(), settlement.id());
        SubjectId food = new SubjectId("item:birth-consumption-game-test");
        state = state.withInventory(state.inventory()
                .store(new ExactItemStack(food, settlement.id(), "minecraft:bread", 64,
                        new InventoryCustody.ContainerSlot(depot, state.inventory().availableSlots(depot).get(0))))
                .store(new ExactItemStack(new SubjectId("item:birth-consumption-reserve"), settlement.id(),
                        "minecraft:bread", 64, new InventoryCustody.ContainerSlot(depot, state.inventory().availableSlots(depot).get(1)))));
        ResidentBirthStarted started = PopulationBirthProcess.planReview(state, PopulationBirthProcess.review(settlement.id(), 1, 100L)).stream()
                .map(event -> event.payload()).filter(ResidentBirthStarted.class::isInstance).map(ResidentBirthStarted.class::cast).findFirst().orElseThrow();
        FrontierWorldState committed = PopulationBirthProcess.reduceStarted(state, settlement.id(), started, 100L);
        helper.assertTrue(committed.inventory().items().get(food).count() == 63 && committed.physicalIntents().isEmpty(),
                "birth removes one canonical ration without creating a player-materialization permit or fencing the remaining food");
        helper.succeed();
    }
}
