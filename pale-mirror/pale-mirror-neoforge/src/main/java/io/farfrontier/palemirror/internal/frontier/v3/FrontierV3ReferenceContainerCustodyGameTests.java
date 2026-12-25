package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration;
import io.farfrontier.palemirror.frontier.v3.kernel.TransactionRecord;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.persistence.AppendReceipt;
import io.farfrontier.palemirror.frontier.v3.persistence.CompactionReceipt;
import io.farfrontier.palemirror.frontier.v3.persistence.Durability;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierStore;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.RecoveryImage;
import io.farfrontier.palemirror.frontier.v3.persistence.SnapshotReceipt;
import io.farfrontier.palemirror.frontier.v3.persistence.SnapshotRecord;
import io.farfrontier.palemirror.frontier.v3.process.HiveNutrientTransferProcess;
import io.farfrontier.palemirror.frontier.v3.process.HiveGrowthProcess;
import io.farfrontier.palemirror.frontier.v3.process.PopulationBirthProcess;
import io.farfrontier.palemirror.frontier.v3.process.SettlementProvisionProcess;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Loaded-world negative evidence and bounded multi-scope scheduling for the F0.2B adapter. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3ReferenceContainerCustodyGameTests {
    private FrontierV3ReferenceContainerCustodyGameTests() { }

    @GameTest(batch = "pm-frontier-v3-reference-conflict-restart", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 20)
    public static void foreignAndMissingProvenanceRemainActualEvidence(GameTestHelper helper) {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:reference-observation"), 91L));
        SubjectId depot = FrontierWorldState.depotId(new SubjectId("settlement:1"));
        ServerLevel level = helper.getLevel(); BlockPos position = helper.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(position, Blocks.CHEST.defaultBlockState(), 3);
        ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(position);
        chest.getPersistentData().putString(FrontierV3CargoHandoffExecutor.CONTAINER_ID_KEY, "container:foreign-depot");
        chest.getPersistentData().putString(FrontierV3ReferenceContainerCustodyExecutor.REPLICA_PROVENANCE_KEY, "foreign:player");
        FrontierV3ReferenceContainerCustodyExecutor.Observed foreign = FrontierV3ReferenceContainerCustodyExecutor.observed(state, depot, chest);
        helper.assertTrue(foreign.provenance().contains("foreign:container-owner=container:foreign-depot") && foreign.provenance().contains("foreign:player"),
                "a wrong owner and its actual provenance must remain typed evidence, never canonical adoption");

        chest.getPersistentData().putString(FrontierV3CargoHandoffExecutor.CONTAINER_ID_KEY, depot.value());
        chest.getPersistentData().remove(FrontierV3ReferenceContainerCustodyExecutor.REPLICA_PROVENANCE_KEY);
        FrontierV3ReferenceContainerCustodyExecutor.Observed missingProvenance = FrontierV3ReferenceContainerCustodyExecutor.observed(state, depot, chest);
        helper.assertTrue(missingProvenance.provenance().equals("missing:replica-provenance:" + depot.value()),
                "a legacy owner marker alone cannot manufacture canonical replica provenance");
        helper.assertTrue(FrontierV3ReferenceContainerCustodyExecutor.observed(state, depot, null).provenance().equals("missing:" + depot.value()),
                "an absent chest remains missing evidence");
        helper.assertTrue(!FrontierV3ReferenceContainerCustodyExecutor.initialDeclarationReady(ContainerSurfaceStatus.PREPARED, chest)
                        && FrontierV3ReferenceContainerCustodyExecutor.initialDeclarationReady(ContainerSurfaceStatus.ACTIVE, chest),
                "a tagged chest cannot become a replica boundary until its surface transition is durably ACTIVE");
        helper.assertTrue(!FrontierV3ReferenceContainerCustodyExecutor.readyForReplicaObservation(ContainerSurfaceStatus.PREPARED)
                        && FrontierV3ReferenceContainerCustodyExecutor.readyForReplicaObservation(ContainerSurfaceStatus.ACTIVE),
                "a retained replica must not classify a generic socket's durable PREPARED recovery window as missing evidence");
        helper.succeed();
    }

    @GameTest(batch = "pm-frontier-v3-reference-depot-never-visited", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 20)
    public static void roundRobinAdvancesDepotAndHiveWhileAConflictIsLocal(GameTestHelper helper) {
        FrontierWorldState baseline = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:reference-fairness"), 91L));
        SubjectId depot = FrontierWorldState.depotId(new SubjectId("settlement:1"));
        SubjectId hiveStore = baseline.bootstrap().hive().organs().stream().flatMap(organ -> organ.containerId().stream()).findFirst().orElseThrow();
        List<ContainerSurface> loaded = List.of(baseline.inventory().surfaces().get(depot), baseline.inventory().surfaces().get(hiveStore));
        List<ContainerSurface> eligible = FrontierV3ReferenceContainerCustodyExecutor.eligibleReferenceSurfaces(baseline, loaded);
        helper.assertTrue(FrontierV3ReferenceContainerCustodyExecutor.selectRoundRobin(eligible, 0L).containerId()
                        != FrontierV3ReferenceContainerCustodyExecutor.selectRoundRobin(eligible, 1L).containerId(),
                "a stable first held scope cannot starve the next naturally loaded depot/store");

        PhysicalReplicaRecord expected = PhysicalReplicaRecord.expected(depot, ReferenceContainerCustody.semanticKind(baseline, depot), 1L,
                ReferenceContainerCustody.canonicalFingerprint(baseline, depot), ReferenceContainerCustody.provenance(depot));
        PhysicalReplicaCustodyState conflicted = PhysicalReplicaCustodyState.empty().declare(expected)
                .observe(depot, 1L, 1L, "sha256:foreign", "foreign:player", 1L);
        FrontierWorldState localConflict = baseline.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(conflicted));
        List<ContainerSurface> remaining = FrontierV3ReferenceContainerCustodyExecutor.eligibleReferenceSurfaces(localConflict, loaded);
        helper.assertTrue(remaining.size() == 1 && remaining.getFirst().containerId().equals(hiveStore),
                "one conflicted depot is excluded locally while the hive store continues");
        helper.succeed();
    }

    /** A formerly visited unloaded depot remains cold until fresh matching evidence exists. */
    @GameTest(batch = "pm-frontier-v3-reference-depot-visited-unloaded", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 20)
    public static void releasedDepotDoesNotReemitBeforeRetainedEvidenceMatches(GameTestHelper helper) {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:reference-released"), 91L));
        SubjectId depot = FrontierWorldState.depotId(new SubjectId("settlement:1"));
        PhysicalReplicaRecord expected = PhysicalReplicaRecord.expected(depot, ReferenceContainerCustody.semanticKind(state, depot), 7L,
                ReferenceContainerCustody.canonicalFingerprint(state, depot), ReferenceContainerCustody.provenance(depot));
        PhysicalReplicaCustodyState retained = PhysicalReplicaCustodyState.empty().declare(expected)
                .observe(depot, 7L, 1L, expected.fingerprint(), expected.provenance(), 7L)
                .acquire(new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(depot), depot, ReferenceContainerCustody.PROVIDER_ID,
                        1L, 7L, 2L, PhysicalCustodyLeaseStatus.ACQUIRED, null))
                .checkpoint(ReferenceContainerCustody.scopeId(depot), 1L, 7L, 2L)
                .release(ReferenceContainerCustody.scopeId(depot), 1L, 7L, 2L);
        helper.assertTrue(!ReferenceContainerCustody.hasLiveCustody(state.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(retained)), depot),
                "a released unloaded visit has no write authority before a fresh matching observation");
        helper.succeed();
    }

    /** A naturally loaded world with no player still schedules the independent hive store. */
    @GameTest(batch = "pm-frontier-v3-reference-hive-zero-player", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 20)
    public static void zeroPlayerHiveStoreIsAReferenceScopeWithoutDepotAuthority(GameTestHelper helper) {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:reference-hive"), 91L));
        SubjectId depot = FrontierWorldState.depotId(new SubjectId("settlement:1"));
        SubjectId hiveStore = state.bootstrap().hive().organs().stream().flatMap(organ -> organ.containerId().stream()).findFirst().orElseThrow();
        helper.assertTrue(ReferenceContainerCustody.isReferenceContainer(state, hiveStore) && !ReferenceContainerCustody.hasLiveCustody(state, depot),
                "the zero-player hive store is independent from an unheld settlement depot");
        helper.succeed();
    }

    @GameTest(batch = "pm-frontier-v3-reference-conflict-restart", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 20)
    public static void confirmedMutationClosesItsReplicaBoundaryBeforeImmediateRestart(GameTestHelper helper) {
        WorldId world = new WorldId("frontier:reference-same-turn-boundary");
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> base = FrontierWorldRuntimeDefinition.configuration(world, 91L);
        FrontierWorldState before = base.initialState();
        SubjectId store = new SubjectId("container:hive-east-store");
        ExactItemStack biomass = exactHiveBiomass(before, store);
        before = before.withInventory(before.inventory().withFungibleResources(FungibleResourceLedger.empty()).store(biomass));
        PhysicalReplicaRecord replica = PhysicalReplicaRecord.expected(store, ReferenceContainerCustody.semanticKind(before, store), 0L,
                ReferenceContainerCustody.canonicalFingerprint(before, store), ReferenceContainerCustody.provenance(store));
        PhysicalReplicaCustodyState custody = PhysicalReplicaCustodyState.empty().declare(replica)
                .observe(store, 0L, 1L, replica.fingerprint(), replica.provenance(), 0L)
                .acquire(new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(store), store, ReferenceContainerCustody.PROVIDER_ID,
                        1L, 0L, 2L, PhysicalCustodyLeaseStatus.ACQUIRED, null));
        FrontierWorldState confirmed = before.withInventory(before.inventory().consume(biomass.id(), biomass.count()))
                .withChanges(FrontierWorldStateUpdate.begin().replicaCustody(custody));
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> configuration = new FrontierEngineConfiguration<>(base.worldId(), confirmed,
                base.initialInstant(), base.commandPlanner(), base.scheduledPlanner(), base.reducer(), base.stateCodec(), base.projectionMapper(), base.limits(),
                List.of(), base.transactionCommitter(), base.stateValidator(), base.executionMetrics());
        FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime = FrontierV3ServerRuntime.start(configuration, new EphemeralStore(), 10_000);

        BlockPos position = helper.absolutePos(new BlockPos(10, 8, 0)); ServerLevel level = helper.getLevel();
        level.setBlock(position.below(), Blocks.STONE.defaultBlockState(), 3); level.setBlock(position, Blocks.CHEST.defaultBlockState(), 3);
        ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(position);
        chest.getPersistentData().putString(FrontierV3CargoHandoffExecutor.CONTAINER_ID_KEY, store.value());
        chest.getPersistentData().putString(FrontierV3ReferenceContainerCustodyExecutor.REPLICA_PROVENANCE_KEY, ReferenceContainerCustody.provenance(store));
        helper.assertTrue(FrontierV3ReferenceContainerCustodyExecutor.checkpointConfirmedMutation(runtime, store, chest),
                "a confirmed exact mutation must checkpoint, release, and emit before another tick can unload its chest");
        FrontierWorldState fenced = runtime.decodedState().orElseThrow();
        PhysicalReplicaRecord emitted = fenced.replicaCustody().replicas().get(store);
        helper.assertTrue(emitted.state() == PhysicalReplicaState.EXPECTED && emitted.fingerprint().equals(ReferenceContainerCustody.canonicalFingerprint(fenced, store))
                        && !ReferenceContainerCustody.hasLiveCustody(fenced, store),
                "the same turn leaves a new serialized replica boundary rather than stale live custody");
        helper.assertValueEqual(fenced, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(fenced)),
                "an immediate restart preserves the emitted custody/replica boundary without classifying the owned empty chest as foreign drift");
        runtime.shutdown(); helper.succeed();
    }

    @GameTest(batch = "pm-frontier-v3-reference-conflict-restart", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 20)
    public static void exactConsumptionExecutorClosesAndRecoversItsOwnReferenceBoundary(GameTestHelper helper) {
        WorldId world = new WorldId("frontier:reference-exact-consumption-boundary");
        SubjectId depot = new SubjectId("container:1-depot");
        FrontierWorldState state = activated(FrontierWorldState.initial(FrontierBootstrapper.create(world, 91L)), depot);
        BlockPos position = position(state, depot);
        SubjectId settlement = new SubjectId("settlement:1"); SubjectId bread = new SubjectId("item:reference-exact-bread");
        state = state.withInventory(state.inventory().store(new ExactItemStack(bread, settlement, PopulationBirthProcess.BREAD, 1,
                new InventoryCustody.ContainerSlot(depot, 1))));
        var planned = PopulationBirthProcess.planReview(state, PopulationBirthProcess.review(settlement, 1, 100L));
        ResidentBirthStarted started = planned.stream().map(event -> event.payload()).filter(ResidentBirthStarted.class::isInstance)
                .map(ResidentBirthStarted.class::cast).findFirst().orElseThrow();
        PhysicalIntentPrepared prepared = planned.stream().map(event -> event.payload()).filter(PhysicalIntentPrepared.class::isInstance)
                .map(PhysicalIntentPrepared.class::cast).findFirst().orElseThrow();
        state = PopulationBirthProcess.reducePrepared(PopulationBirthProcess.reduceStarted(state, settlement, started), settlement, prepared.intent());
        state = held(state, depot);

        ChestBlockEntity chest = chest(helper, position, depot);
        FrontierV3ContainerSurfaceExecutor.replaceCanonicalSlots(chest, state, depot);
        FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime = runtime(world, state);
        FrontierV3ExactItemConsumptionExecutor.tick(helper.getLevel(), runtime);
        FrontierWorldState confirmed = runtime.decodedState().orElseThrow();
        helper.assertTrue(confirmed.physicalIntents().get(prepared.intent().id()).status() == io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus.CONFIRMED
                        && emittedAndReleased(confirmed, depot),
                "the exact-consumption executor itself confirms, checkpoints, releases, and emits before unload");
        FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> recovered = recovered(world, runtime.checkpointImage().orElseThrow());
        helper.assertTrue(emittedAndReleased(recovered.decodedState().orElseThrow(), depot),
                "the executor-established exact-consumption boundary survives persisted recovery");
        recovered.shutdown(); runtime.shutdown(); helper.succeed();
    }

    @GameTest(batch = "pm-frontier-v3-reference-conflict-restart", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 20)
    public static void nutrientEndpointExecutorClosesAndRecoversItsOwnReferenceBoundary(GameTestHelper helper) {
        WorldId world = new WorldId("frontier:reference-nutrient-endpoint-boundary");
        SubjectId east = new SubjectId("container:hive-east-store");
        FrontierWorldState state = activated(FrontierWorldState.initial(FrontierBootstrapper.create(world, 91L)), east);
        BlockPos position = position(state, east);
        SubjectId hive = state.bootstrap().hive().id();
        StrategicObjective objective = new StrategicObjective(new SubjectId("objective:reference-nutrient"), hive,
                StrategicObjectiveKind.HIVE_GROW_ORGANISM, Optional.empty(), 2, StrategicObjectiveStatus.ACTIVE);
        StrategicTask task = new StrategicTask(new SubjectId("task:reference-nutrient"), objective.id(), hive,
                StrategicTaskKind.GROW_HIVE_ORGANISM, Optional.empty(), List.of(StrategicTaskRequirement.EXACT_HIVE_BIOMASS), List.of(), StrategicTaskStatus.PENDING);
        state = state.withStrategicPlans(StrategicPlanState.empty().addObjective(objective).addTask(task));
        state = held(state, east);
        ExactItemStack biomass = exactHiveBiomass(state, east);
        state = state.withInventory(state.inventory().withFungibleResources(FungibleResourceLedger.empty()).store(biomass));
        HiveNutrientTransfer transfer = HiveNutrientTransferProcess.create(state, task, biomass, new SubjectId("container:hive-west-store"), 0);
        state = HiveNutrientTransferProcess.reduceStarted(state, hive, transfer);
        var departure = HiveNutrientTransferStateSupport.departureIntent(state, transfer);
        state = state.preparePhysicalIntent(departure);

        ChestBlockEntity chest = chest(helper, position, east);
        FrontierV3ContainerSurfaceExecutor.replaceCanonicalSlots(chest, state, east);
        FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime = runtime(world, state);
        FrontierV3HiveNutrientEndpointExecutor.tick(helper.getLevel(), runtime);
        FrontierWorldState confirmed = runtime.decodedState().orElseThrow();
        helper.assertTrue(confirmed.physicalIntents().get(departure.id()).status() == io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus.CONFIRMED
                        && confirmed.inventory().items().get(biomass.id()).custody().equals(new InventoryCustody.Cargo(transfer.cargoId()))
                        && emittedAndReleased(confirmed, east),
                "the nutrient endpoint executor itself records exact cargo and its next released replica boundary");
        FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> recovered = recovered(world, runtime.checkpointImage().orElseThrow());
        helper.assertTrue(emittedAndReleased(recovered.decodedState().orElseThrow(), east),
                "the executor-established nutrient boundary survives persisted recovery");
        recovered.shutdown(); runtime.shutdown(); helper.succeed();
    }

    /** A HOT hive source becomes COLD cargo only after its named physical stack is removed. */
    @GameTest(batch = "pm-frontier-v3-reference-conflict-restart", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 20)
    public static void fungibleNutrientEndpointTransfersOneHotSourceToColdCargo(GameTestHelper helper) {
        WorldId world = new WorldId("frontier:reference-fungible-nutrient-boundary");
        SubjectId east = new SubjectId("container:hive-east-store"), west = new SubjectId("container:hive-west-store");
        FrontierWorldState state = activated(FrontierWorldState.initial(FrontierBootstrapper.create(world, 91L)), east);
        SubjectId hive = state.bootstrap().hive().id(), lotId = new SubjectId("lot:reference-hive-biomass");
        SubjectId accountId = new SubjectId("custody:reference-hive-biomass");
        ResourceLot biomass = new ResourceLot(lotId, hive, "minecraft:rotten_flesh", 64, "reference", List.of());
        CustodyAccount account = new CustodyAccount(accountId, new ResourceCustody.Container(east), Map.of(lotId, 64), Map.of());
        FungibleResourceLedger cold = FungibleResourceLedger.empty().issue(biomass, account);
        FungiblePhysicalObservation.Stack stack = new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(
                new InventoryCustody.ContainerSlot(east, 0)), biomass.itemKind(), 64);
        FungibleResourceLedger hot = cold.rebind(accountId, 1L, FungiblePhysicalObservation.bind(cold, accountId, 1L, List.of(stack)));
        StrategicObjective objective = new StrategicObjective(new SubjectId("objective:reference-fungible-nutrient"), hive,
                StrategicObjectiveKind.HIVE_GROW_ORGANISM, Optional.empty(), 2, StrategicObjectiveStatus.ACTIVE);
        StrategicTask task = new StrategicTask(new SubjectId("task:reference-fungible-nutrient"), objective.id(), hive,
                StrategicTaskKind.GROW_HIVE_ORGANISM, Optional.empty(), List.of(StrategicTaskRequirement.EXACT_HIVE_BIOMASS),
                List.of(), StrategicTaskStatus.PENDING);
        state = held(state.withInventory(state.inventory().withFungibleResources(hot))
                .withStrategicPlans(StrategicPlanState.empty().addObjective(objective).addTask(task)), east);
        HiveNutrientTransfer transfer = HiveNutrientTransferProcess.create(state, task,
                new FungibleResourceCustodySupport.LotAtContainer(accountId, biomass, 64), west, 0);
        state = HiveNutrientTransferProcess.reduceStarted(state, hive, transfer);
        var departure = HiveNutrientTransferStateSupport.departureIntent(state, transfer);
        state = state.preparePhysicalIntent(departure);

        ChestBlockEntity chest = chest(helper, position(state, east), east);
        chest.setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ROTTEN_FLESH, 64)); chest.setChanged();
        FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime = runtime(world, state);
        FrontierV3HiveNutrientEndpointExecutor.tick(helper.getLevel(), runtime);
        FrontierWorldState confirmed = runtime.decodedState().orElseThrow();
        helper.assertTrue(chest.getItem(0).isEmpty() && confirmed.physicalIntents().get(departure.id()).status()
                        == io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus.CONFIRMED,
                "the endpoint removes one verified HOT source only after its RUNNING record is durable");
        helper.assertTrue(confirmed.inventory().fungibleResources().accounts().values().stream().anyMatch(value -> value.custody()
                        instanceof ResourceCustody.Cargo cargo && cargo.cargoId().equals(transfer.cargoId())
                        && value.lotQuantities().equals(Map.of(lotId, 64)))
                        && !confirmed.inventory().fungibleResources().accounts().containsKey(accountId)
                        && confirmed.inventory().fungibleResources().bindings().isEmpty(),
                "the exact removed portion has one COLD cargo owner and no surviving source binding");
        FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> recovered = recovered(world, runtime.checkpointImage().orElseThrow());
        helper.assertValueEqual(confirmed, recovered.decodedState().orElseThrow(),
                "the confirmed fungible source departure survives immediate replay without duplicate cargo");
        recovered.shutdown(); runtime.shutdown(); helper.succeed();
    }

    /** A player taking part of a reserved HOT hive input retires only that claimed growth work. */
    @GameTest(batch = "pm-frontier-v3-reference-conflict-restart", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 20)
    public static void reservedFungibleHiveWithdrawalForfeitsItsOneOwningGrowthJob(GameTestHelper helper) {
        WorldId world = new WorldId("frontier:reference-fungible-claim-withdrawal");
        SubjectId east = new SubjectId("container:hive-west-store"), hive;
        FrontierWorldState state = activated(FrontierWorldState.initial(FrontierBootstrapper.create(world, 91L)), east);
        hive = state.bootstrap().hive().id(); SubjectId lotId = new SubjectId("lot:reference-hive-claim");
        SubjectId accountId = new SubjectId("custody:reference-hive-claim");
        ResourceLot biomass = new ResourceLot(lotId, hive, "minecraft:rotten_flesh", 64, "reference", List.of());
        CustodyAccount account = new CustodyAccount(accountId, new ResourceCustody.Container(east), Map.of(lotId, 64), Map.of());
        FungibleResourceLedger cold = FungibleResourceLedger.empty().issue(biomass, account);
        FungiblePhysicalObservation.Stack stack = new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(
                new InventoryCustody.ContainerSlot(east, 0)), biomass.itemKind(), 64);
        FungibleResourceLedger hot = cold.rebind(accountId, 1L, FungiblePhysicalObservation.bind(cold, accountId, 1L, List.of(stack)));
        StrategicObjective objective = new StrategicObjective(new SubjectId("objective:reference-fungible-claim"), hive,
                StrategicObjectiveKind.HIVE_GROW_ORGANISM, Optional.empty(), 2, StrategicObjectiveStatus.ACTIVE);
        StrategicTask task = new StrategicTask(new SubjectId("task:reference-fungible-claim"), objective.id(), hive,
                StrategicTaskKind.GROW_HIVE_ORGANISM, Optional.empty(), List.of(StrategicTaskRequirement.EXACT_HIVE_BIOMASS),
                List.of(), StrategicTaskStatus.PENDING);
        state = held(state.withInventory(state.inventory().withFungibleResources(hot))
                .withStrategicPlans(StrategicPlanState.empty().addObjective(objective).addTask(task)), east);
        List<io.farfrontier.palemirror.frontier.v3.api.ProposedEvent> start = HiveGrowthProcess.planStart(state, HiveGrowthProcess.start(task, 100L));
        HiveGrowthStarted started = start.stream().map(io.farfrontier.palemirror.frontier.v3.api.ProposedEvent::payload)
                .filter(HiveGrowthStarted.class::isInstance).map(HiveGrowthStarted.class::cast).findFirst().orElseThrow();
        PhysicalIntentPrepared prepared = start.stream().map(io.farfrontier.palemirror.frontier.v3.api.ProposedEvent::payload)
                .filter(PhysicalIntentPrepared.class::isInstance).map(PhysicalIntentPrepared.class::cast).findFirst().orElseThrow();
        state = state.withStrategicPlans(state.strategicPlans().transitionTask(task.id(), StrategicTaskStatus.ACTIVE));
        state = HiveGrowthProcess.reduceStarted(state, hive, started).preparePhysicalIntent(prepared.intent());

        ChestBlockEntity chest = chest(helper, position(state, east), east);
        chest.setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ROTTEN_FLESH, 32)); chest.setChanged();
        var player = helper.makeMockServerPlayerInLevel();
        player.getInventory().setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ROTTEN_FLESH, 32));
        helper.assertTrue(helper.getLevel().players().stream().flatMap(value -> java.util.stream.IntStream.range(0,
                        value.getInventory().getContainerSize()).mapToObj(value.getInventory()::getItem))
                        .filter(value -> !value.isEmpty() && value.getItem() == net.minecraft.world.item.Items.ROTTEN_FLESH
                        && value.getCount() == 32).count() == 1,
                "the observed departure must have exactly one unambiguous matching player stack");
        FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime = runtime(world, state);
        helper.assertTrue(!FrontierV3FungibleResourceObservationExecutor.observe(helper.getLevel(), runtime,
                        runtime.decodedState().orElseThrow(), account, chest, 1L),
                "a committed handoff consumes this adapter turn rather than treating the old layout as current");
        FrontierWorldState forfeited = runtime.decodedState().orElseThrow();
        SubjectId claimId = ((HiveGrowthInputHold.FungibleCold) started.job().inputHold()).claimId();
        helper.assertTrue(!forfeited.hiveColony().growthJobs().containsKey(started.job().id())
                        && forfeited.strategicPlans().tasks().get(task.id()).status() == StrategicTaskStatus.BLOCKED
                        && !forfeited.physicalIntents().containsKey(prepared.intent().id())
                        && !forfeited.inventory().fungibleResources().claims().containsKey(claimId),
                "the exact owning growth job is retired atomically and no reserved allocation survives the physical loss");
        helper.assertTrue(forfeited.inventory().fungibleResources().accounts().values().stream().anyMatch(value -> value.custody()
                        .equals(new ResourceCustody.Player(player.getUUID())) && value.lotQuantities().equals(Map.of(lotId, 32))
                        && value.claimQuantities().isEmpty())
                        && forfeited.inventory().fungibleResources().totalQuantity(hive, "minecraft:rotten_flesh") == 64,
                "the observed player portion remains one unclaimed HOT custody account with the conserved total");
        runtime.shutdown(); helper.succeed();
    }

    /**
     * One normal player visit carries a real household permit through exact food, HOT care,
     * deterministic newborn observation and a persisted restart.  The fixture supplies only
     * the owned depot slot and intact home; it never inserts a child, lease, or food receipt.
     */
    @GameTest(batch = "pm-frontier-v3-scene-household-birth-life", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 450)
    public static void householdBirthKeepsItsExactFamilyThroughFoodCareAndRestart(GameTestHelper helper) {
        WorldId world = new WorldId("frontier:household-birth-life"); SubjectId settlement = new SubjectId("settlement:1");
        SubjectId depot = FrontierWorldState.depotId(settlement), food = new SubjectId("item:household-birth-life-bread");
        FrontierBootstrap source = FrontierBootstrapper.create(world, 91L);
        BlockPosition sourceAnchor = source.settlements().getFirst().anchor(); BlockPos localAnchor = helper.absolutePos(new BlockPos(4, 8, 4));
        FrontierWorldState state = activated(FrontierWorldState.initial(translatedBootstrap(source, localAnchor.getX() - sourceAnchor.x(),
                localAnchor.getY() - sourceAnchor.y(), localAnchor.getZ() - sourceAnchor.z())), depot);
        state = state.withInventory(state.inventory().store(new ExactItemStack(food, settlement, PopulationBirthProcess.BREAD, 1,
                new InventoryCustody.ContainerSlot(depot, 1))));
        var planned = PopulationBirthProcess.planReview(state, PopulationBirthProcess.review(settlement, 1, 100L));
        ResidentBirthStarted started = planned.stream().map(io.farfrontier.palemirror.frontier.v3.api.ProposedEvent::payload)
                .filter(ResidentBirthStarted.class::isInstance).map(ResidentBirthStarted.class::cast).findFirst()
                .orElseThrow(() -> new IllegalStateException("birth review did not start its resident job"));
        PhysicalIntentPrepared prepared = planned.stream().map(io.farfrontier.palemirror.frontier.v3.api.ProposedEvent::payload)
                .filter(PhysicalIntentPrepared.class::isInstance).map(PhysicalIntentPrepared.class::cast).findFirst()
                .orElseThrow(() -> new IllegalStateException("birth review did not prepare its exact-food intent"));
        state = PopulationBirthProcess.reducePrepared(PopulationBirthProcess.reduceStarted(state, settlement, started), settlement, prepared.intent());
        // The test fixture declares the durable pre-existing command boundary.  In production
        // PhysicalIntentLifecycleCapabilities attaches this exact recovery fence while reducing
        // PhysicalIntentPrepared, before either scene executor can inspect the food.
        state = state.withChanges(FrontierWorldStateUpdate.begin().fencedRecovery(
                FencedRecoveryPhysicalIntentSupport.prepared(state.fencedRecovery(), prepared.intent(), FencedRecoveryAsset.EFFECT)));
        state = held(state, depot);
        ResidentBirthJob job = state.humanPopulation().birthJobs().get(started.job().id());
        ChestBlockEntity chest = chest(helper, position(state, depot), depot);
        FrontierV3ContainerSurfaceExecutor.replaceCanonicalSlots(chest, state, depot);
        ServerLevel level = helper.getLevel();
        prepareBirthFloors(level, job, state);
        var observer = helper.makeMockServerPlayerInLevel(); observer.setPos(job.position().x() + 3.5D, job.position().y() + 1.0D, job.position().z() + 3.5D);
        FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime = runtime(world, state);
        java.util.UUID[] newborn = new java.util.UUID[1];
        for (int tick = 1; tick <= 425; tick++) {
            int turn = tick;
            helper.runAtTickTime(tick, () -> {
                FrontierV3HouseholdBirthSceneExecutor.tick(level, runtime);
                FrontierV3ExactItemConsumptionExecutor.tick(level, runtime);
                // This is the production EFFECT composition boundary: exact food makes the
                // retained permit DUE, then the following executor admits precisely one child.
                FrontierV3HouseholdBirthObservationExecutor.tick(level, runtime);
                FrontierWorldState current = runtime.decodedState().orElseThrow(() -> new IllegalStateException(
                        "birth runtime lost decoded state at tick " + turn + ": " + runtime.status()));
                current.sceneLeases().values().stream().filter(FrontierSceneBehaviors::isHouseholdBirth)
                        .flatMap(lease -> lease.members().stream()).map(member -> level.getEntity(member.entityId()))
                        .filter(net.minecraft.world.entity.Mob.class::isInstance).map(net.minecraft.world.entity.Mob.class::cast)
                        .forEach(FrontierV3ControlledMobMotion::advance);
                if (turn == 425) {
                    ResidentBirthJob completed = current.humanPopulation().birthJobs().get(job.id());
                    newborn[0] = SceneLease.deterministicEntityId(world, job.resident().id());
                    String lifecycle = "stage=" + (completed == null ? "missing" : completed.stage())
                            + ", child=" + (level.getEntity(newborn[0]) != null)
                            + ", leases=" + current.sceneLeases().values().stream().filter(FrontierSceneBehaviors::isHouseholdBirth)
                            .map(lease -> lease.status().name()).toList() + ", bodies=" + current.sceneLeases().values().stream()
                            .filter(FrontierSceneBehaviors::isHouseholdBirth).flatMap(lease -> lease.members().stream())
                            .map(member -> member.actorId().value() + "@" + level.getEntity(member.entityId()).position()).toList()
                            + ", care=" + job.position() + ", gameTime=" + level.getGameTime();
                    helper.assertTrue(completed.stage() == HouseholdBirthStage.COMPLETED
                                    && current.humanPopulation().residents().containsKey(job.resident().id())
                                    && level.getEntity(newborn[0]) != null,
                            "one exact household must consume its named bread, retain its care roster, and observe one deterministic living child: " + lifecycle);
                    helper.assertTrue(current.inventory().items().get(food) == null
                                    && job.participantIds().stream().allMatch(participant -> current.actorLocations().containsKey(participant)
                                    && current.actorLocations().get(participant).condition().status() == ActorLifeStatus.ALIVE),
                            "the completed observation must not replace the retained parents or replay the one exact food item");
                    FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> recovered = recovered(current,
                            runtime.checkpointImage().orElseThrow(() -> new IllegalStateException("birth runtime did not checkpoint its completed child")));
                    helper.assertValueEqual(current, recovered.decodedState().orElseThrow(() -> new IllegalStateException("birth restart did not decode its checkpoint")),
                            "restart preserves the same completed child identity and does not manufacture another household result");
                    recovered.shutdown(); runtime.shutdown(); observer.connection.disconnect(net.minecraft.network.chat.Component.literal("household fixture complete")); helper.succeed();
                }
            });
        }
    }

    /**
     * One demanded serving station owns an exact eight-person batch from source withdrawal to
     * recipient nutrition.  The fixture retains its depot and hunger only; it does not prefill
     * an issued batch, scene, body, meal receipt, or restart result.
     */
    @GameTest(batch = "pm-frontier-v3-scene-provision-serving-life", templateNamespace = "minecraft", template = "bastion/mobs/empty", timeoutTicks = 1_200)
    public static void provisionServingFeedsItsExactRecipientsAndReleasesAfterRestart(GameTestHelper helper) {
        WorldId world = new WorldId("frontier:provision-serving-life"); SubjectId settlement = new SubjectId("settlement:1");
        SubjectId depot = FrontierWorldState.depotId(settlement), food = new SubjectId("item:provision-serving-life-bread");
        FrontierBootstrap source = FrontierBootstrapper.create(world, 91L); BlockPosition sourceAnchor = source.settlements().getFirst().anchor();
        BlockPos localAnchor = helper.absolutePos(new BlockPos(4, 8, 4));
        FrontierWorldState state = activated(FrontierWorldState.initial(translatedBootstrap(source, localAnchor.getX() - sourceAnchor.x(),
                localAnchor.getY() - sourceAnchor.y(), localAnchor.getZ() - sourceAnchor.z())), depot);
        Settlement home = state.bootstrap().settlements().getFirst(); SettlementStructure hall = home.structures().stream()
                .filter(structure -> structure.kind() == StructureKind.HALL).findFirst().orElseThrow();
        List<SubjectId> recipients = state.humanPopulation().residents().values().stream().filter(resident -> resident.settlementId().equals(settlement))
                .map(ResidentProfile::id).sorted().limit(8).toList();
        SettlementRationAllocation allocation = SettlementRationAllocation.exact(new SubjectId("allocation:provision-serving-life"), food, recipients);
        SettlementProvision provision = SettlementProvision.started(settlement, 2, 0L, recipients.size(), recipients, List.of(allocation),
                new ProvisionServingStation(hall.id(), hall.anchor(), ProvisionServingStation.MAX_BATCH_LIMIT));
        HumanPopulation population = state.humanPopulation();
        for (SubjectId recipient : recipients) population = population.resolveNutrition(recipient, 1, false);
        io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent issue = new io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent(
                new io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId("intent:provision-serving-life-source"),
                io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind.PROVISION_SOURCE_ISSUE,
                io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus.PREPARED, settlement,
                io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding.provisionSourceIssue(settlement, allocation.allocationId(), food, allocation.batchBearerId()),
                new io.farfrontier.palemirror.frontier.v3.api.FixedPosition(io.farfrontier.palemirror.frontier.v3.api.FixedScalar.whole(state.inventory().surfaces().get(depot).position().x()),
                        io.farfrontier.palemirror.frontier.v3.api.FixedScalar.whole(state.inventory().surfaces().get(depot).position().y()),
                        io.farfrontier.palemirror.frontier.v3.api.FixedScalar.whole(state.inventory().surfaces().get(depot).position().z())),
                0, io.farfrontier.palemirror.frontier.v3.api.PhysicalPostcondition.PROVISION_SOURCE_ISSUED_OBSERVED,
                io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentLifecycleOwner.SETTLEMENT_PROVISION);
        state = state.withInventory(state.inventory().store(new ExactItemStack(food, settlement, SettlementProvisionProcess.BREAD, recipients.size(),
                        new InventoryCustody.ContainerSlot(depot, 1))))
                .withHumanPopulation(population.withProvision(provision.beginPhysical(issue.id())))
                .preparePhysicalIntent(issue).withChanges(FrontierWorldStateUpdate.begin().fencedRecovery(
                        FencedRecoveryPhysicalIntentSupport.prepared(state.fencedRecovery(), issue, FencedRecoveryAsset.EFFECT)));
        state = held(state, depot); ChestBlockEntity chest = chest(helper, position(state, depot), depot);
        FrontierV3ContainerSurfaceExecutor.replaceCanonicalSlots(chest, state, depot);
        ServerLevel level = helper.getLevel(); prepareProvisionFloors(level, state, provision);
        var observer = helper.makeMockServerPlayerInLevel(); observer.setPos(hall.anchor().x() + 2.5D, hall.anchor().y() + 1.0D, hall.anchor().z() + 2.5D);
        FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime = runtime(world, state);
        for (int tick = 1; tick <= 1_100; tick++) {
            int turn = tick;
            helper.runAtTickTime(tick, () -> {
                FrontierV3ProvisionSourceIssueExecutor.tick(level, runtime);
                FrontierV3ProvisionServingSceneExecutor.tick(level, runtime);
                FrontierWorldState current = runtime.decodedState().orElseThrow(() -> new IllegalStateException("serving runtime lost state at tick " + turn + ": " + runtime.status()));
                current.sceneLeases().values().stream().filter(FrontierSceneBehaviors::isProvisionServing).flatMap(lease -> lease.members().stream())
                        .map(member -> level.getEntity(member.entityId())).filter(net.minecraft.world.entity.Mob.class::isInstance)
                        .map(net.minecraft.world.entity.Mob.class::cast).forEach(FrontierV3ControlledMobMotion::advance);
                if (turn == 1_100) {
                    SettlementProvision completed = current.humanPopulation().provision(settlement);
                    helper.assertTrue(completed.status() == SettlementProvisionStatus.SECURE
                                    && recipients.stream().allMatch(recipient -> current.humanPopulation().nutrition(recipient).status() == ResidentNutritionStatus.NOURISHED)
                                    && current.inventory().items().get(food) == null,
                                    "one named source batch must feed only its retained recipients once before its terminal serving receipt: status=" + completed.status()
                                    + ", fulfilled=" + completed.fulfilledRations() + ", food=" + current.inventory().items().get(food)
                                    + ", intent=" + current.physicalIntents().get(issue.id()).status() + ", leases=" + current.sceneLeases().values().stream()
                                    .filter(FrontierSceneBehaviors::isProvisionServing).map(lease -> lease.status().name()).toList()
                                    + ", bodies=" + current.sceneLeases().values().stream().filter(FrontierSceneBehaviors::isProvisionServing)
                                    .flatMap(lease -> lease.members().stream()).map(member -> {
                                        net.minecraft.world.entity.Entity body = level.getEntity(member.entityId());
                                        return member.actorId().value() + "@" + (body == null ? "absent" : body.position());
                                    }).toList() + ", hall=" + hall.anchor());
                    helper.assertTrue(current.sceneLeases().values().stream().filter(FrontierSceneBehaviors::isProvisionServing)
                                    .allMatch(lease -> lease.status() == SceneLeaseStatus.CLOSED)
                                    && recipients.stream().allMatch(current.actorLocations()::containsKey),
                            "the exact carrier roster must release from the closed meal lease without replacement or unowned disappearance");
                    FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> recovered = recovered(current, runtime.checkpointImage().orElseThrow());
                    helper.assertValueEqual(current, recovered.decodedState().orElseThrow(),
                            "restart retains the terminal exact recipient meal without replaying food or a serving body");
                    recovered.shutdown(); runtime.shutdown(); observer.connection.disconnect(net.minecraft.network.chat.Component.literal("provision fixture complete")); helper.succeed();
                }
            });
        }
    }

    private static void prepareProvisionFloors(ServerLevel level, FrontierWorldState state, SettlementProvision provision) {
        List<BlockPosition> stops = java.util.stream.Stream.concat(java.util.stream.Stream.of(provision.servingStation().orElseThrow().position()),
                provision.recipientIds().stream().map(recipient -> state.actorLocations().get(recipient).supportingSurface().support())).distinct().toList();
        int minX = stops.stream().mapToInt(BlockPosition::x).min().orElseThrow() - 1;
        int maxX = stops.stream().mapToInt(BlockPosition::x).max().orElseThrow() + 1;
        int minZ = stops.stream().mapToInt(BlockPosition::z).min().orElseThrow() - 1;
        int maxZ = stops.stream().mapToInt(BlockPosition::z).max().orElseThrow() + 1;
        int supportY = provision.servingStation().orElseThrow().position().y();
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
            BlockPos floor = new BlockPos(x, supportY, z);
            level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3); level.setBlock(floor.above(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(floor.above(2), Blocks.AIR.defaultBlockState(), 3);
        }
    }

    private static void prepareBirthFloors(ServerLevel level, ResidentBirthJob job, FrontierWorldState state) {
        List<BlockPosition> stops = java.util.stream.Stream.concat(java.util.stream.Stream.of(job.position()), job.participantIds().stream()
                        .map(participant -> state.actorLocations().get(participant).supportingSurface().support()))
                .distinct().toList();
        int minX = stops.stream().mapToInt(BlockPosition::x).min().orElseThrow() - 1;
        int maxX = stops.stream().mapToInt(BlockPosition::x).max().orElseThrow() + 1;
        int minZ = stops.stream().mapToInt(BlockPosition::z).min().orElseThrow() - 1;
        int maxZ = stops.stream().mapToInt(BlockPosition::z).max().orElseThrow() + 1;
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
            BlockPos floor = new BlockPos(x, job.position().y(), z);
            level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(floor.above(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(floor.above(2), Blocks.AIR.defaultBlockState(), 3);
        }
    }

    /** Keeps the complete production topology while putting the one loaded care scene in this test cell. */
    private static FrontierBootstrap translatedBootstrap(FrontierBootstrap source, int dx, int dy, int dz) {
        java.util.function.Function<BlockPosition, BlockPosition> translate = position -> new BlockPosition(position.x() + dx, position.y() + dy, position.z() + dz);
        List<Settlement> settlements = source.settlements().stream().map(settlement -> new Settlement(settlement.id(), settlement.displayName(), translate.apply(settlement.anchor()),
                settlement.residents().stream().map(resident -> new Resident(resident.id(), resident.settlementId(), resident.role(), translate.apply(resident.home()))).toList(),
                settlement.structures().stream().map(structure -> new SettlementStructure(structure.id(), structure.settlementId(), structure.kind(), translate.apply(structure.anchor()), structure.facing())).toList())).toList();
        List<HiveNest> nests = source.hive().seedNests().stream().map(nest -> new HiveNest(nest.id(), nest.hiveId(), translate.apply(nest.anchor()))).toList();
        List<HiveOrgan> organs = source.hive().organs().stream().map(organ -> new HiveOrgan(organ.id(), organ.hiveId(), organ.nestId(), organ.kind(), translate.apply(organ.anchor()), organ.containerId())).toList();
        List<Bioform> bioforms = source.hive().bioforms().stream().map(bioform -> new Bioform(bioform.id(), bioform.hiveId(), bioform.nestId(), bioform.chassis(), bioform.mutations(), bioform.assignment(), translate.apply(bioform.position()))).toList();
        Map<TerrainColumn, Integer> surveyed = new LinkedHashMap<>();
        source.terrain().surveyedSupportY().forEach((column, supportY) -> surveyed.put(new TerrainColumn(column.x() + dx, column.z() + dz), supportY + dy));
        return new FrontierBootstrap(source.worldId(), source.seed(), new WorldBounds(source.bounds().minX() + dx, source.bounds().minZ() + dz, source.bounds().width(), source.bounds().depth()),
                settlements, new Hive(source.hive().id(), nests, organs, bioforms), source.ruleset(), new TerrainSurfacePlan(source.terrain().baselineSupportY() + dy, surveyed));
    }

    private static FrontierWorldState activated(FrontierWorldState state, SubjectId containerId) {
        java.util.Map<SubjectId, ContainerSurface> surfaces = new LinkedHashMap<>(state.inventory().surfaces());
        surfaces.put(containerId, new ContainerSurface(containerId, surfaces.get(containerId).position(), ContainerSurfaceStatus.ACTIVE));
        ExactInventory inventory = new ExactInventory(state.inventory().containers(), state.inventory().items(), state.inventory().cargo(),
                state.inventory().playerItems(), state.inventory().worldCarrierItems(), state.inventory().conflicts(), surfaces, state.inventory().economics());
        return state.withInventory(inventory);
    }

    private static BlockPos position(FrontierWorldState state, SubjectId containerId) {
        BlockPosition value = state.inventory().surfaces().get(containerId).position();
        return new BlockPos(value.x(), value.y(), value.z());
    }

    private static ExactItemStack exactHiveBiomass(FrontierWorldState state, SubjectId store) {
        return new ExactItemStack(new SubjectId("item:bootstrap-hive-biomass"), state.bootstrap().hive().id(), "minecraft:rotten_flesh", 64,
                new InventoryCustody.ContainerSlot(store, 0));
    }

    private static FrontierWorldState held(FrontierWorldState state, SubjectId containerId) {
        PhysicalReplicaRecord expected = PhysicalReplicaRecord.expected(containerId, ReferenceContainerCustody.semanticKind(state, containerId), 0L,
                ReferenceContainerCustody.canonicalFingerprint(state, containerId), ReferenceContainerCustody.provenance(containerId));
        PhysicalReplicaCustodyState custody = PhysicalReplicaCustodyState.empty().declare(expected)
                .observe(containerId, 0L, 1L, expected.fingerprint(), expected.provenance(), 0L)
                .acquire(new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(containerId), containerId, ReferenceContainerCustody.PROVIDER_ID,
                        1L, 0L, 2L, PhysicalCustodyLeaseStatus.ACQUIRED, null));
        return state.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(custody));
    }

    private static ChestBlockEntity chest(GameTestHelper helper, BlockPos position, SubjectId containerId) {
        ServerLevel level = helper.getLevel(); level.setBlock(position, Blocks.CHEST.defaultBlockState(), 3);
        ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(position);
        chest.getPersistentData().putString(FrontierV3CargoHandoffExecutor.CONTAINER_ID_KEY, containerId.value());
        chest.getPersistentData().putString(FrontierV3ReferenceContainerCustodyExecutor.REPLICA_PROVENANCE_KEY, ReferenceContainerCustody.provenance(containerId));
        return chest;
    }

    private static FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime(WorldId world, FrontierWorldState state) {
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> base = FrontierWorldRuntimeDefinition.configuration(world, 91L);
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> configuration = new FrontierEngineConfiguration<>(base.worldId(), state,
                base.initialInstant(), base.commandPlanner(), base.scheduledPlanner(), base.reducer(), new FrontierWorldStateCodec(state.bootstrap()), base.projectionMapper(), base.limits(),
                List.of(), base.transactionCommitter(), base.stateValidator(), base.executionMetrics());
        return FrontierV3ServerRuntime.start(configuration, new EphemeralStore(), 10_000);
    }

    private static FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> recovered(FrontierWorldState state,
                                                                                                     io.farfrontier.palemirror.frontier.v3.api.CheckpointImage checkpoint) {
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> base = FrontierWorldRuntimeDefinition.configuration(state.bootstrap().worldId(), 91L);
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> configuration = new FrontierEngineConfiguration<>(base.worldId(), state,
                base.initialInstant(), base.commandPlanner(), base.scheduledPlanner(), base.reducer(), new FrontierWorldStateCodec(state.bootstrap()), base.projectionMapper(),
                base.limits(), List.of(), base.transactionCommitter(), base.stateValidator(), base.executionMetrics());
        return FrontierV3ServerRuntime.start(configuration, new SnapshotStore(state.bootstrap().worldId(), checkpoint), 10_000);
    }

    private static FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> recovered(WorldId world,
                                                                                                     io.farfrontier.palemirror.frontier.v3.api.CheckpointImage checkpoint) {
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> configuration = FrontierWorldRuntimeDefinition.configuration(world, 91L);
        return FrontierV3ServerRuntime.start(configuration, new SnapshotStore(world, checkpoint), 10_000);
    }

    private static boolean emittedAndReleased(FrontierWorldState state, SubjectId containerId) {
        PhysicalReplicaRecord replica = state.replicaCustody().replicas().get(containerId);
        return replica != null && replica.state() == PhysicalReplicaState.EXPECTED && !ReferenceContainerCustody.hasLiveCustody(state, containerId)
                && replica.fingerprint().equals(ReferenceContainerCustody.canonicalFingerprint(state, containerId));
    }

    private static final class EphemeralStore implements FrontierStore {
        @Override public RecoveryImage recover(WorldId worldId) { return new RecoveryImage(worldId, Optional.empty(), List.of()); }
        @Override public AppendReceipt append(TransactionRecord transaction, Durability durability) {
            return new AppendReceipt(transaction.id(), transaction.revision(), durability, transaction.revision().value());
        }
        @Override public SnapshotReceipt installSnapshot(SnapshotRecord snapshot) { throw new UnsupportedOperationException("GameTest does not checkpoint"); }
        @Override public CompactionReceipt compact(WorldId worldId, io.farfrontier.palemirror.frontier.v3.api.Revision coveredRevision) {
            throw new UnsupportedOperationException("GameTest does not compact");
        }
    }

    private record SnapshotStore(WorldId world, io.farfrontier.palemirror.frontier.v3.api.CheckpointImage checkpoint) implements FrontierStore {
        @Override public RecoveryImage recover(WorldId worldId) {
            if (!world.equals(worldId)) throw new IllegalArgumentException("recovery world mismatch");
            return new RecoveryImage(world, Optional.of(new SnapshotRecord(checkpoint, checkpoint.revision().value())), List.of());
        }
        @Override public AppendReceipt append(TransactionRecord transaction, Durability durability) { throw new UnsupportedOperationException("recovered GameTest store is read-only"); }
        @Override public SnapshotReceipt installSnapshot(SnapshotRecord snapshot) { throw new UnsupportedOperationException("recovered GameTest store is read-only"); }
        @Override public CompactionReceipt compact(WorldId worldId, io.farfrontier.palemirror.frontier.v3.api.Revision coveredRevision) { throw new UnsupportedOperationException("recovered GameTest store is read-only"); }
    }
}
