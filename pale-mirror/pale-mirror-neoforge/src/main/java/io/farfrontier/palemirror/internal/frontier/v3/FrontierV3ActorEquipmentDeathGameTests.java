package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration;
import io.farfrontier.palemirror.frontier.v3.kernel.TransactionRecord;
import io.farfrontier.palemirror.frontier.v3.model.ExactItemStack;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.model.InventoryCustody;
import io.farfrontier.palemirror.frontier.v3.persistence.AppendReceipt;
import io.farfrontier.palemirror.frontier.v3.persistence.CompactionReceipt;
import io.farfrontier.palemirror.frontier.v3.persistence.Durability;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierStore;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.RecoveryImage;
import io.farfrontier.palemirror.frontier.v3.persistence.SnapshotReceipt;
import io.farfrontier.palemirror.frontier.v3.persistence.SnapshotRecord;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Optional;

/** Exact weapon fate at an ordinary managed body death: drop when seen, loss when not. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3ActorEquipmentDeathGameTests {
    private FrontierV3ActorEquipmentDeathGameTests() { }

    @GameTest(batch = "pm-frontier-v3-equipment-death", templateNamespace = "minecraft", template = "bastion/treasure/big_air_full", timeoutTicks = 20)
    public static void emptyHandDuringAnUnconfirmedReturnIsNotEvidenceOfWeaponDestruction(GameTestHelper helper) {
        var runtime = fixtureRuntime("frontier:equipment-death-pending-return", true);
        try {
            var state = state(runtime); var item = exactWeapon(runtime);
            var actor = ((InventoryCustody.Actor) item.custody()).actorId();
            helper.setBlock(new BlockPos(5, 30, 6), Blocks.STONE);
            var resident = body(helper.getLevel(), state, actor, helper.absolutePos(new BlockPos(5, 31, 6)));
            helper.getLevel().addFreshEntity(resident);
            try {
                helper.assertTrue(!FrontierV3ActorEquipmentDeathExecutor.resolve(helper.getLevel(), runtime, resident, actor),
                        "pending return must settle its exact outcome before empty-hand loss classification");
                helper.assertValueEqual(exactWeapon(runtime), item, "the still-unconfirmed exact stack must not be destroyed");
                helper.assertFalse(FrontierV3ActorEquipmentDeathExecutor.settled(state,
                        new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(actor, 1)),
                        "fatality cannot close while the exact transfer remains unresolved");
            } finally { resident.discard(); }
        } finally { runtime.shutdown(); }
        helper.succeed();
    }

    @GameTest(batch = "pm-frontier-v3-equipment-death", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 20)
    public static void refusedNativeDropKeepsTheExactHandAndCannotConfirmSuccessfulCustody(GameTestHelper helper) {
        var level = helper.getLevel(); var runtime = fixtureRuntime("frontier:exact-death-drop-refusal");
        var item = exactWeapon(runtime); var actor = ((InventoryCustody.Actor) item.custody()).actorId();
        helper.setBlock(new BlockPos(0, 0, 0), Blocks.STONE.defaultBlockState());
        var body = body(level, state(runtime), actor, helper.absolutePos(new BlockPos(0, 1, 0)));
        var original = FrontierV3ExactItemPresentation.materializedStack(item);
        body.setItemSlot(EquipmentSlot.MAINHAND, original.copy()); level.addFreshEntity(body);
        java.util.function.Consumer<net.neoforged.neoforge.event.entity.EntityJoinLevelEvent> refusal = event -> {
            if (event.getLevel() == level && event.getEntity() instanceof ItemEntity drop
                    && FrontierV3ExactItemPresentation.exactMatch(drop.getItem(), item)) event.setCanceled(true);
        };
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(refusal);
        try {
            boolean rejected = false;
            try { FrontierV3ActorEquipmentDeathExecutor.resolve(level, runtime, body, actor); }
            catch (IllegalStateException failure) { rejected = failure.getMessage().startsWith("resource drop did not complete: NOT_APPLIED"); }
            helper.assertTrue(rejected, "real cancelled native birth must fail visibly, not declare fictional destruction");
            helper.assertTrue(net.minecraft.world.item.ItemStack.matches(original, body.getMainHandItem()),
                    "positive native refusal must leave the original source, including custody tags, untouched");
            helper.assertValueEqual(state(runtime).inventory().items().get(item.id()), item, "no successful custody or loss was committed");
            var transaction = FrontierV3ResourceHandoffLedger.get(level).entityDrops().stream()
                    .filter(t -> t.source().identity().equals(body.getUUID().toString())).findFirst().orElseThrow();
            helper.assertTrue(FrontierV3OperationLedger.get(level).require(transaction.id()).cancelled(),
                    "refusal is durable positive cancellation, not an inferred absent entity");
            helper.assertTrue(FrontierV3EntityResourceDropOperation.reconcile(level, runtime, transaction),
                    "cancelled outbox can retire without applying its successful-transfer consequence");
            helper.assertValueEqual(state(runtime).inventory().items().get(item.id()), item, "retirement leaves original custody unchanged");
        } finally {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(refusal);
            body.discard(); runtime.shutdown();
        }
        helper.succeed();
    }

    @GameTest(batch = "pm-frontier-v3-equipment-death", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 20)
    public static void deathDropsTheSameSeenStackAndDestroysOnlyAChangedHandClaim(GameTestHelper helper) {
        ServerLevel level = helper.getLevel(); FrontierV3ServerRuntime<FrontierWorldState, io.farfrontier.palemirror.frontier.v3.model.FrontierWorldProjection> runtime =
                fixtureRuntime("frontier:actor-equipment-death-game-test");
        ExactItemStack first = exactWeapon(runtime); SubjectId firstActor = ((InventoryCustody.Actor) first.custody()).actorId();
        helper.setBlock(new BlockPos(0, 0, 0), Blocks.STONE.defaultBlockState());
        Villager firstBody = body(level, state(runtime), firstActor, helper.absolutePos(new BlockPos(0, 1, 0)));
        firstBody.setItemSlot(EquipmentSlot.MAINHAND, FrontierV3ExactItemPresentation.materializedStack(first)); level.addFreshEntity(firstBody);
        helper.assertTrue(FrontierV3ActorEquipmentDeathExecutor.resolve(level, runtime, firstBody, firstActor), "the exact actor-held stack must be accounted before the managed body dies");
        ExactItemStack released = state(runtime).inventory().items().get(first.id());
        helper.assertTrue(released.custody() instanceof InventoryCustody.WorldCarrier, "the same canonical stack must become one world carrier");
        helper.assertTrue(firstBody.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty(), "the durable release clears the physical hand before vanilla death");
        InventoryCustody.WorldCarrier firstCarrier = (InventoryCustody.WorldCarrier) released.custody();
        helper.assertValueEqual(state(runtime), new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state(runtime))),
                "the released world-carrier custody survives snapshot hydration without a second stack");
        // GameTest batches may delay the global UUID index even after the nearby entity is live.
        // The physical postcondition is the one local, UUID-bound exact stack, not index timing.
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class, firstBody.getBoundingBox().inflate(2.0D),
                            drop -> firstCarrier.carrierId().equals(drop.getUUID()) && FrontierV3ExactItemPresentation.exactMatch(drop.getItem(), first)).size() == 1,
                    "one tagged physical drop proves the matching hand was released instead of recreated");
            runtime.shutdown();
            FrontierV3ServerRuntime<FrontierWorldState, io.farfrontier.palemirror.frontier.v3.model.FrontierWorldProjection> changedRuntime =
                    fixtureRuntime("frontier:actor-equipment-death-changed-hand-game-test");
            ExactItemStack second = exactWeapon(changedRuntime); SubjectId secondActor = ((InventoryCustody.Actor) second.custody()).actorId();
            level.getEntitiesOfClass(ItemEntity.class, firstBody.getBoundingBox().inflate(2.0D),
                    drop -> firstCarrier.carrierId().equals(drop.getUUID())).forEach(ItemEntity::discard);
            firstBody.discard();
            Villager secondBody = body(level, state(changedRuntime), secondActor, helper.absolutePos(new BlockPos(0, 1, 0)));
            secondBody.setItemSlot(EquipmentSlot.MAINHAND, Items.STICK.getDefaultInstance()); level.addFreshEntity(secondBody);
            helper.assertTrue(FrontierV3ActorEquipmentDeathExecutor.resolve(level, changedRuntime, secondBody, secondActor), "a changed physical hand is still an accounted equipment outcome");
            helper.assertTrue(!state(changedRuntime).inventory().items().containsKey(second.id()), "a missing exact hand is destroyed rather than replaced or dropped");
            helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class, secondBody.getBoundingBox().inflate(2.0D), drop -> FrontierV3ExactItemPresentation.exactMatch(drop.getItem(), second)).isEmpty(),
                    "a changed hand cannot manufacture an exact physical drop");
            secondBody.discard(); changedRuntime.shutdown(); helper.succeed();
        });
    }

    private static FrontierV3ServerRuntime<FrontierWorldState, io.farfrontier.palemirror.frontier.v3.model.FrontierWorldProjection> fixtureRuntime(String world) {
        return fixtureRuntime(world, false);
    }
    private static FrontierV3ServerRuntime<FrontierWorldState, io.farfrontier.palemirror.frontier.v3.model.FrontierWorldProjection> fixtureRuntime(String world, boolean pendingReturn) {
        FrontierEngineConfiguration<FrontierWorldState, io.farfrontier.palemirror.frontier.v3.model.FrontierWorldProjection> base =
                FrontierWorldRuntimeDefinition.configuration(new WorldId(world), 91L, pendingReturn
                        ? io.farfrontier.palemirror.frontier.v3.model.FrontierRulesets.installed("frontier-v3-clinical-care-r35")
                        : io.farfrontier.palemirror.frontier.v3.model.FrontierRulesets.production());
        FrontierWorldState initial = base.initialState(); SubjectId actor = new SubjectId("resident:1-1");
        SubjectId depot = FrontierWorldState.depotId(initial.humanPopulation().residents().get(actor).settlementId());
        ExactItemStack sword = new ExactItemStack(new SubjectId("item:actor-death-sword"), initial.humanPopulation().residents().get(actor).settlementId(),
                "minecraft:iron_sword", 1, new InventoryCustody.ContainerSlot(depot, initial.inventory().firstFreeSlot(depot).orElseThrow()),
                pendingReturn ? new io.farfrontier.palemirror.frontier.v3.model.ItemCondition(250, 0)
                        : io.farfrontier.palemirror.frontier.v3.model.ItemCondition.NONE);
        FrontierWorldState state = initial.withInventory(initial.inventory().store(sword)
                .moveObservedItem(sword.id(), sword.custody(), new InventoryCustody.Actor(actor)));
        if (pendingReturn) {
            var dutyId = new SubjectId("guard-duty:death-pending-return");
            var execution = state.actorExecutions().next(actor, io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.GUARD, dutyId);
            var endpoint = io.farfrontier.palemirror.frontier.v3.model.ResourceStorageAccess.at(state, depot).endpoint();
            var duty = new io.farfrontier.palemirror.frontier.v3.model.GuardDuty(dutyId, sword.economicOwnerId(), execution,
                    sword.id(), endpoint, io.farfrontier.palemirror.frontier.v3.model.GuardDuty.Phase.RETURNING, 1,
                    io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod.MELEE);
            state = state.withChanges(io.farfrontier.palemirror.frontier.v3.model.FrontierWorldStateUpdate.begin()
                    .actorExecutions(state.actorExecutions().begin(execution, state.actorExecutions().generation(actor)))
                    .strategicPlans(state.strategicPlans().withGuard(duty))
                    .actorLocations(io.farfrontier.palemirror.frontier.v3.model.ImmutableLookupMap.withEntry(state.actorLocations(), actor,
                        state.actorLocations().get(actor).withObserved(endpoint.station().standingBody(), state.actorLocations().get(actor).condition()))));
            state = state.preparePhysicalIntent(io.farfrontier.palemirror.frontier.v3.model.GuardEquipmentStateSupport.returned(state, duty, 0));
        }
        FrontierEngineConfiguration<FrontierWorldState, io.farfrontier.palemirror.frontier.v3.model.FrontierWorldProjection> configured = new FrontierEngineConfiguration<>(
                base.worldId(), state, base.initialInstant(), base.commandPlanner(), base.scheduledPlanner(), base.reducer(),
                new FrontierWorldStateCodec(state.bootstrap()), base.projectionMapper(), base.limits(), base.initialSchedules(),
                base.transactionCommitter(), base.stateValidator(), base.executionMetrics());
        return FrontierV3ServerRuntime.start(configured, new EphemeralStore(), 10_000);
    }

    private static ExactItemStack exactWeapon(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        return state(runtime).inventory().items().get(new SubjectId("item:actor-death-sword"));
    }

    private static Villager body(ServerLevel level, FrontierWorldState state, SubjectId actorId, BlockPos position) {
        Villager body = EntityType.VILLAGER.create(level); if (body == null) throw new IllegalStateException("GameTest could not create Villager");
        body.setUUID(FrontierV3AmbientActorExecutor.entityId(state, actorId)); body.setPos(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D);
        // This fixture proves custody, not ambient behaviour. Keep the witnessed hand and its
        // physical drop at the declared fixture location while the postcondition is observed.
        body.setNoAi(true);
        body.getPersistentData().putString(FrontierV3AmbientActorExecutor.ACTOR_KEY, actorId.value()); body.getPersistentData().putString(FrontierV3AmbientActorExecutor.KIND_KEY, "RESIDENT");
        // Isolated equipment-custody fixture, not a claim of body insertion/admission.
        FrontierV3ActorCarrierComposition.stamp(body, FrontierV3ActorCarrierComposition.fromCanonical(state, actorId,
                io.farfrontier.palemirror.frontier.v3.model.ActorKind.RESIDENT, FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY,
                body.getUUID(), FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0L, 1L));
        return body;
    }

    private static FrontierWorldState state(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        return new FrontierWorldStateCodec().decode(runtime.checkpointImage().orElseThrow().canonicalState());
    }

    private static final class EphemeralStore implements FrontierStore {
        @Override public RecoveryImage recover(WorldId worldId) { return new RecoveryImage(worldId, Optional.empty(), List.of()); }
        @Override public AppendReceipt append(TransactionRecord transaction, Durability durability) { return new AppendReceipt(transaction.id(), transaction.revision(), durability, transaction.revision().value()); }
        @Override public SnapshotReceipt installSnapshot(SnapshotRecord snapshot) { throw new UnsupportedOperationException("GameTest does not checkpoint"); }
        @Override public CompactionReceipt compact(WorldId worldId, io.farfrontier.palemirror.frontier.v3.api.Revision coveredRevision) { throw new UnsupportedOperationException("GameTest does not compact"); }
    }
}
