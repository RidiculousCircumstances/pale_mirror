package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;

import io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestSceneReconciliation;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class ResourceSiteHarvestSceneReconciliationTest {
    @Test void receiptValidationUsesDeclaredReplacementAccountAndRejectsForeignOrOldDepotAddresses() {
        var fixture = ResourceSiteHarvestProcessTest.coldHarvestWithCargo(125L);
        var state = fixture.state(); var job = fixture.job();
        var target = new io.farfrontier.palemirror.frontier.v3.api.SubjectId("container:selected-harvest-storage");
        var selected = job.retargetStorage(new InventoryCustody.ContainerSlot(target, 1),
                new io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId("intent:site-harvest-storage-receipt-boundary"));
        var old = state.physicalIntents().get(job.intentId());
        var intent = new io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent(selected.intentId(), old.kind(), old.status(),
                old.causeSubjectId(), io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding.siteHarvest(
                    selected.siteId(), selected.id(), selected.workerId(), selected.actorAccountId(), selected.depotAccountId()),
                old.origin(), old.radiusBlocks(), old.postcondition(), old.lifecycleOwner());
        var observed = new ResourceSiteHarvestDeliveryObservation(
                new io.farfrontier.palemirror.frontier.v3.api.PhysicalObservationId("observation:selected-harvest-storage"),
                selected.intentId(), selected.siteId(), selected.id(), selected.workerId(), selected.actorAccountId(),
                selected.depotAccountId(), new io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId("lease:selected-storage"),
                SceneLease.deterministicEntityId(state.bootstrap().worldId(), selected.workerId()), 1L, 1, 1L,
                java.util.List.of(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(
                        selected.outputSlot()), "minecraft:wheat", 1)), "sha256:" + "0".repeat(64), 3L, "witness:selected-storage");
        ResourceSitePhysicalIntentStateSupport.validateHarvestDeliveryReceipt(state.resourceSites(), intent, observed);
        var deferred = new ResourceSiteHarvestDeferredObservation(observed.id(), selected.intentId(), selected.siteId(),
                selected.id(), target, 1L, 1L, 3L, 1L, observed.depotFingerprint(), ReferenceContainerCustody.provenance(target));
        ResourceSitePhysicalIntentStateSupport.validateDeferredHarvestReceipt(state.resourceSites(), intent, deferred);
        var wrong = new ResourceSiteHarvestDeliveryObservation(observed.id(), observed.intentId(), observed.siteId(),
                observed.jobId(), observed.workerId(), observed.actorAccountId(), observed.depotAccountId(), observed.leaseId(),
                observed.entityId(), 1L, 1, 1L, java.util.List.of(new FungiblePhysicalObservation.Stack(
                    new PhysicalStackAddress.ContainerSlot(job.outputSlot()), "minecraft:wheat", 1)),
                observed.depotFingerprint(), 3L, observed.witnessId());
        assertThrows(IllegalArgumentException.class, () -> ResourceSitePhysicalIntentStateSupport
                .validateHarvestDeliveryReceipt(state.resourceSites(), intent, wrong));
        var wrongDeferred = new ResourceSiteHarvestDeferredObservation(deferred.id(), deferred.intentId(), deferred.siteId(),
                deferred.jobId(), job.outputSlot().containerId(), 1L, 1L, 3L, 1L, deferred.depotFingerprint(),
                ReferenceContainerCustody.provenance(job.outputSlot().containerId()));
        assertThrows(IllegalArgumentException.class, () -> ResourceSitePhysicalIntentStateSupport
                .validateDeferredHarvestReceipt(state.resourceSites(), intent, wrongDeferred));
    }
    @ParameterizedTest @ValueSource(ints = {0, 1})
    void alreadyAppliedIsolatedCropAndHandSettleOnceThroughRegisteredCommandAndWal(int preceding) {
        var hot = ResourceSiteHarvestProcessTest.hotHarvestAfterColdSteps(0);
        var state = preceding == 0 ? hot.state() : oneObservedCrop(hot);
        var job = state.resourceSites().site(hot.site()).harvestJobs().values().stream()
                .reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow();
        long resourceEpoch = preceding == 0 ? hot.lease().revision() : 37L;
        if (preceding > 0) {
            var resources = state.inventory().fungibleResources().releaseBindings(job.actorAccountId(), hot.lease().revision());
            resources = resources.rebind(job.actorAccountId(), resourceEpoch, FungiblePhysicalObservation.bind(resources,
                    job.actorAccountId(), resourceEpoch, java.util.List.of(new FungiblePhysicalObservation.Stack(
                            new PhysicalStackAddress.ActorHand(job.workerId(), hot.lease().members().getFirst().entityId()),
                            "minecraft:wheat", preceding))));
            state = state.withInventory(state.inventory().withFungibleResources(resources));
        }
        state = HarvestObservationFixture.inspectGoal(state, hot.site(), job, hot.lease().id());
        state = ResourceSiteHarvestProcessTest.completeLabourHot(state, hot.site(), hot.lease().id());
        job = state.resourceSites().site(hot.site()).harvestJob(job.id()).orElseThrow();
        state = io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestProcess.reduceCropPrepared(state, hot.site(),
                new ResourceSiteHarvestCropPrepared(job.id(), job.progress().nextCropSlotIndex(), job.target().generation()));
        state = state.transitionSceneLease(hot.lease().id(), SceneLeaseStatus.CONFLICT);
        var lease = state.sceneLeases().get(hot.lease().id());
        var field = state.resourceSites().cycle(hot.site());
        var address = new PhysicalStackAddress.ActorHand(job.workerId(), lease.members().getFirst().entityId());
        var hand = new FungiblePhysicalObservation.Stack(address, "minecraft:wheat", preceding + 1);
        long epoch = ActorBodyAuthority.current(state, job.workerId()).physicalEpoch();
        long now = job.progress().work().orElseThrow().evaluatedAtTick() + 1;
        var due = io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestProcess.coldProgress(job, now);
        var receipt = new ResourceSiteHarvestEffectReconciled(new ResourceSiteHarvestSceneReconciled(hot.site(), job.id(),
                lease.id(), lease.revision(), epoch, state.actorLocations().get(job.workerId()).body(), hand),
                new ResourceSiteHarvestProgressed(hot.site(), field.epoch(), job.id(), job.progress().completedCropSlots() + 1,
                        field.layout().revision(), job.target().cellId(), job.target().generation(),
                        ResourceFieldCycle.WorkOutcome.HARVESTED, due.id(), due.dueAt().ticks(), java.util.Optional.of(
                        new ResourceSiteHarvestProgressed.HandObservation(address, resourceEpoch, preceding + 1))));
        var codecs = FrontierWorldRuntimeDefinition.payloadCodecs();
        assertEquals(receipt, codecs.decode(receipt.type(), codecs.encode(receipt)));
        var isolated = state;
        var staleEpoch = new ResourceSiteHarvestSceneReconciled(hot.site(), job.id(), lease.id(), lease.revision(), epoch + 1,
                receipt.recovery().observedBody(), hand);
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteHarvestSceneReconciliation.reduceApplied(isolated,
                hot.site(), new ResourceSiteHarvestEffectReconciled(staleEpoch, receipt.applied())));
        var wrongResource = new ResourceSiteHarvestProgressed(hot.site(), field.epoch(), job.id(),
                receipt.applied().completedCropSlots(), field.layout().revision(), job.target().cellId(), job.target().generation(),
                ResourceFieldCycle.WorkOutcome.HARVESTED, due.id(), due.dueAt().ticks(), java.util.Optional.of(
                        new ResourceSiteHarvestProgressed.HandObservation(address, resourceEpoch + 1, preceding + 1)));
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteHarvestSceneReconciliation.reduceApplied(isolated,
                hot.site(), new ResourceSiteHarvestEffectReconciled(receipt.recovery(), wrongResource)));
        var wrongGeneration = new ResourceSiteHarvestProgressed(hot.site(), field.epoch(), job.id(),
                receipt.applied().completedCropSlots(), field.layout().revision(), job.target().cellId(), job.target().generation() + 1,
                ResourceFieldCycle.WorkOutcome.HARVESTED, due.id(), due.dueAt().ticks(), receipt.applied().observedHand());
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteHarvestSceneReconciliation.reduceApplied(isolated,
                hot.site(), new ResourceSiteHarvestEffectReconciled(receipt.recovery(), wrongGeneration)));
        var base = FrontierWorldRuntimeDefinition.configuration(state.bootstrap());
        var journal = new java.util.ArrayList<io.farfrontier.palemirror.frontier.v3.kernel.TransactionRecord>();
        var config = new io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration<>(base.worldId(), state,
                new io.farfrontier.palemirror.frontier.v3.api.SimInstant(now), base.commandPlanner(), base.scheduledPlanner(),
                base.reducer(), base.stateCodec(), base.projectionMapper(), base.limits(), java.util.List.of(due),
                (io.farfrontier.palemirror.frontier.v3.kernel.TransactionCommitter) (tx, durability) -> journal.add(tx), base.stateValidator());
        var engine = io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngines.createCanonicalStateAccess(config);
        var initial = engine.checkpoint();
        var id = new io.farfrontier.palemirror.frontier.v3.api.CommandId("test:effect-recovery");
        var command = new io.farfrontier.palemirror.frontier.v3.api.FrontierCommand(2, id, initial.worldId(), initial.revision(),
                initial.instant(), FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,
                io.farfrontier.palemirror.frontier.v3.api.CauseChain.root(id), receipt,
                java.util.Optional.of(new io.farfrontier.palemirror.frontier.v3.api.EngineScheduleBinding(initial.revision(), due)));
        assertInstanceOf(io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted.class, engine.submit(command));
        var after = engine.canonicalState().state();
        var recovered = io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngines.recoverCanonicalStateAccess(config,
                new io.farfrontier.palemirror.frontier.v3.persistence.RecoveryImage(base.worldId(), java.util.Optional.of(
                        new io.farfrontier.palemirror.frontier.v3.persistence.SnapshotRecord(initial, 0)), journal));
        assertEquals(after, recovered.canonicalState().state());
        assertEquals(engine.checkpoint().schedules(), recovered.checkpoint().schedules());
        assertEquals(preceding + 1, ResourceSiteHarvestCargo.quantity(after,
                after.resourceSites().site(hot.site()).harvestJob(job.id()).orElseThrow()));
        assertEquals(state.actorLocations(), after.actorLocations());
        assertTrue(after.resourceSites().site(hot.site()).harvestJob(job.id()).orElseThrow().progress().acceptance().isPresent());
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteHarvestSceneReconciliation.reduceApplied(after, hot.site(), receipt));
    }
    @Test void hotFullPartAtCapacitySettlesExactlyOnceAndRetainsTerminalRecoveryWithoutReplayingCells() {
        var fixture = ResourceSiteHarvestProcessTest.fullBatchAtDepotWithoutFutureCapacity();
        var job = fixture.job();
        var approaching = fixture.state().withActorBody(job.workerId(), fixture.state().resourceSites().cycle(job.siteId())
                .layout().cells().get(job.progress().lastCompletedCropSlotIndex()).workstation().standingBody());
        var candidate = FrontierResourceSiteHarvestSceneSupport.candidate(approaching, job).orElseThrow();
        var lease = SceneLease.forCause(new io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId("lease:capacity-delivery"),
                approaching.bootstrap().worldId(), new ResourceSiteHarvestSceneCause(job.siteId(), job.id()), candidate.cropSlot(),
                new io.farfrontier.palemirror.frontier.v3.api.SimInstant(27_000L), 1L, SceneLeaseStatus.PREPARED,
                java.util.List.of(new SceneMember(job.workerId(), SceneLease.deterministicEntityId(approaching.bootstrap().worldId(), job.workerId()))),
                java.util.Set.of(job.workerId()), java.util.Optional.empty());
        var state = ResourceSiteHarvestProcessTest.confirmedPhysicalParticipants(approaching.prepareSceneLease(lease), lease)
                .transitionSceneLease(lease.id(), SceneLeaseStatus.HOT);
        state = HarvestObservationFixture.inspectGoal(state, job.siteId(), job, lease.id());
        var hand = new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ActorHand(job.workerId(),
                lease.members().getFirst().entityId()), "minecraft:wheat", 64);
        state = io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestProcess.reduceHandProjected(state, fixture.site(),
                new ResourceSiteHarvestHandProjected(fixture.site(), job.id(), job.actorAccountId(), lease.id(), lease.revision(), hand));
        state = state.transitionPhysicalIntent(job.intentId(), io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus.RUNNING,
                java.util.Optional.empty());
        var depot = job.outputSlot().containerId();
        var stacks = new java.util.ArrayList<FungiblePhysicalObservation.Stack>();
        ReferenceContainerCustody.expectedFungibleSlots(state, depot).forEach((slot, stack) -> stacks.add(
                new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(
                        new InventoryCustody.ContainerSlot(depot, slot)), stack.itemKind(), stack.quantity())));
        var resources = state.inventory().fungibleResources();
        resources = resources.releaseBindings(job.actorAccountId(), lease.revision());
        resources = resources.rebind(job.actorAccountId(), 37L,
                FungiblePhysicalObservation.bind(resources, job.actorAccountId(), 37L, java.util.List.of(hand)));
        resources = resources.rebind(job.depotAccountId(), 1L,
                FungiblePhysicalObservation.bind(resources, job.depotAccountId(), 1L, stacks));
        state = state.withInventory(state.inventory().withFungibleResources(resources));
        var replica = PhysicalReplicaRecord.expected(depot, ReferenceContainerCustody.semanticKind(state, depot), 7L,
                ReferenceContainerCustody.canonicalFingerprint(state, depot), ReferenceContainerCustody.provenance(depot));
        state = state.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(state.replicaCustody().declare(replica)
                .observe(depot, 7L, 1L, replica.fingerprint(), replica.provenance(), 7L)
                .acquire(new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(depot), depot, ReferenceContainerCustody.PROVIDER_ID,
                        1L, 7L, 2L, PhysicalCustodyLeaseStatus.ACQUIRED, null))));
        stacks.add(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(job.outputSlot()), "minecraft:wheat", 64));
        var deliveredResources = ResourceSiteHarvestCargo.deliverObserved(state, job,
                lease.members().getFirst().entityId(), 37L, 1L, stacks);
        var field = state.resourceSites().cycle(job.siteId());
        var expected = state.withChanges(FrontierWorldStateUpdate.begin()
                .inventory(state.inventory().withFungibleResources(deliveredResources))
                .resourceSites(state.resourceSites().replace(state.resourceSites().site(job.siteId()).deliverFullHarvestBatch(job,
                        java.util.Optional.empty(), java.util.Optional.empty(), field,
                        state.actorLocations().get(job.workerId()).supportingSurface()))));
        var receipt = new ResourceSiteHarvestDeliveryObservation(ResourceSiteHarvestBatchDelivered.observationId(job.id(), 0),
                job.intentId(), job.siteId(), job.id(), job.workerId(), job.actorAccountId(), job.depotAccountId(), lease.id(),
                lease.members().getFirst().entityId(), 37L, 64, 1L, stacks,
                ReferenceContainerCustody.canonicalFingerprint(expected, depot), 8L, "witness:capacity-delivery");
        var batch = new ResourceSiteHarvestBatchDelivered(receipt, 0);
        assertRetiredDelivery(state, job, receipt);
        var after = ResourceSitePhysicalIntentStateSupport.deliverHarvestBatch(state, batch);
        assertEquals(field, after.resourceSites().cycle(job.siteId()));
        assertEquals(state.actorLocations(), after.actorLocations(), "resource settlement never moves the resident");
        assertEquals(64, after.resourceSites().site(job.siteId()).harvestJob(job.id()).orElseThrow().deliveredYieldQuantity());
        assertFalse(after.harvestOutputReserves(job.outputSlot()));
        assertFalse(after.inventory().fungibleResources().accounts().containsKey(job.actorAccountId()));
        var recovered = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(after));
        assertEquals(after, recovered);
        assertThrows(IllegalArgumentException.class, () -> ResourceSitePhysicalIntentStateSupport.deliverHarvestBatch(recovered, batch));
        var before = state;
        var stale = new ResourceSiteHarvestDeliveryObservation(receipt.id(), receipt.intentId(), receipt.siteId(), receipt.jobId(),
                receipt.workerId(), receipt.actorAccountId(), receipt.depotAccountId(), receipt.leaseId(), receipt.entityId(),
                receipt.actorEpoch() + 1, 64, receipt.depotEpoch(), receipt.depotStacks(), receipt.depotFingerprint(),
                receipt.emittedCanonicalRevision(), receipt.witnessId());
        assertThrows(IllegalArgumentException.class, () -> ResourceSitePhysicalIntentStateSupport.deliverHarvestBatch(before,
                new ResourceSiteHarvestBatchDelivered(stale, 0)));
    }

    private static void assertRetiredDelivery(FrontierWorldState before, ResourceSiteHarvestJob job,
            ResourceSiteHarvestDeliveryObservation receipt) {
        var identity = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId(
                ActorBodyAuthority.current(before, job.workerId()), HarvestDeathResources.execution(before, job.workerId()).orElseThrow());
        var dead = ActorBodyAuthority.died(before, ModeledActorBodyFacts.death(before, job.workerId(),
                before.actorLocations().get(job.workerId()).body(), "fixture:delivery-death"), FrontierActorDeathConsequences.INSTANCE, 27_001);
        var cancelled = new HarvestRetiredDeliveryObserved(identity, job.siteId(), job.deliveredYieldQuantity(),
                receipt.harvestedQuantity(), java.util.Optional.empty());
        assertEquals(dead, applyRetiredDelivery(dead, cancelled), "positive cancellation retains stock for its owner's drop");
        var applied = new HarvestRetiredDeliveryObserved(identity, job.siteId(), job.deliveredYieldQuantity(),
                receipt.harvestedQuantity(), java.util.Optional.of(receipt));
        assertThrows(IllegalArgumentException.class, () -> applyRetiredDelivery(before, applied));
        var delivered = applyRetiredDelivery(dead, applied);
        var retained = delivered.resourceSites().site(job.siteId()).harvestJob(job.id()).orElseThrow();
        assertEquals(0, retained.undeliveredYieldQuantity());
        assertFalse(HarvestDeathResources.ready(delivered, retained), "delivery cannot erase the tool still on the dead actor");
        var dropped = dropTool(delivered, job);
        var settled = HarvestDeathResources.settle(dropped, job.siteId(), new HarvestDeathSettled(job.siteId(), identity,
                retained.progress().completedCropSlots(), retained.harvestedYieldQuantity(), retained.deliveredYieldQuantity(),
                0, java.util.Optional.empty()));
        assertFalse(settled.inventory().fungibleResources().accounts().containsKey(job.actorAccountId()));
        assertTrue(settled.resourceSites().site(job.siteId()).harvestJob(job.id()).isEmpty());
        assertTrue(HarvestDeathResources.execution(settled, job.workerId()).isEmpty());
        assertEquals(dead.resourceSites().cycle(job.siteId()), settled.resourceSites().cycle(job.siteId()));
        assertEquals(dead.actorLocations(), settled.actorLocations(), "settlement never repositions or resurrects the farmer");
        assertEquals(dead.inventory().fungibleResources().lots(), settled.inventory().fungibleResources().lots());
        assertEquals(receipt.depotFingerprint(), ReferenceContainerCustody.canonicalFingerprint(settled, job.outputSlot().containerId()));
        assertFalse(settled.physicalIntents().containsKey(job.intentId()));
        assertEquals(settled, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(settled)));
        assertThrows(IllegalArgumentException.class, () -> applyRetiredDelivery(settled, applied));
        assertThrows(IllegalArgumentException.class, () -> applyRetiredDelivery(dead, new HarvestRetiredDeliveryObserved(
                identity, job.siteId(), job.deliveredYieldQuantity() + 1, receipt.harvestedQuantity(), java.util.Optional.of(receipt))));
    }

    private static FrontierWorldState dropTool(FrontierWorldState state, ResourceSiteHarvestJob job) {
        var item = state.inventory().items().get(job.equipment().itemId());
        var result = applyRetiredDelivery(state, new ExactItemCustodyChanged(item.id(), item.custody(),
                new InventoryCustody.WorldCarrier(java.util.UUID.randomUUID())));
        assertEquals(item.condition(), result.inventory().items().get(item.id()).condition());
        return result;
    }

    private static FrontierWorldState applyRetiredDelivery(FrontierWorldState state, io.farfrontier.palemirror.frontier.v3.api.FrontierPayload receipt) {
        var codecs = FrontierWorldRuntimeDefinition.payloadCodecs();
        assertEquals(receipt, codecs.decode(receipt.type(), codecs.encode(receipt)));
        var id = new io.farfrontier.palemirror.frontier.v3.api.CommandId("command:retired-delivery-test");
        var command = new io.farfrontier.palemirror.frontier.v3.api.FrontierCommand(
                io.farfrontier.palemirror.frontier.v3.api.FrontierCommand.SCHEMA_VERSION, id, state.bootstrap().worldId(),
                new io.farfrontier.palemirror.frontier.v3.api.Revision(100), new io.farfrontier.palemirror.frontier.v3.api.SimInstant(27_001),
                FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR, io.farfrontier.palemirror.frontier.v3.api.CauseChain.root(id), receipt);
        var plan = FrontierWorldRuntimeDefinition.planCommand(state, command);
        if (!(plan instanceof io.farfrontier.palemirror.frontier.v3.kernel.CommandPlan.Accepted accepted))
            throw new IllegalArgumentException("retired delivery rejected: " + plan);
        return GoodsTradeTest.applyEvents(state, accepted.events(), 27_001, "resource-sites");
    }

    @Test void retainedUnboundCargoIsBoundAndResumedAtomicallyWithoutReissuingYield() {
        var hot = ResourceSiteHarvestProcessTest.hotHarvestAfterColdSteps(0);
        var accepted = oneObservedCrop(hot);
        var job = accepted.resourceSites().site(hot.site()).harvestJobs().values().stream()
                .reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow();
        var resources = accepted.inventory().fungibleResources().releaseBindings(job.actorAccountId(), hot.lease().revision());
        var state = accepted.withInventory(accepted.inventory().withFungibleResources(resources))
                .transitionSceneLease(hot.lease().id(), SceneLeaseStatus.CONFLICT);
        var lease = state.sceneLeases().get(hot.lease().id());
        long epoch = state.fencedRecovery().current().get(
                ActorBodyId.recoveryBindingId(job.workerId())).authorityEpoch();
        var hand = new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ActorHand(job.workerId(),
                lease.members().getFirst().entityId()), "minecraft:wheat", 1);
        var receipt = new ResourceSiteHarvestSceneReconciled(hot.site(), job.id(), lease.id(), lease.revision(), epoch,
                state.actorLocations().get(job.workerId()).body(), hand);
        var restored = ResourceSiteHarvestSceneReconciliation.reduce(state, hot.site(), receipt);
        var after = restored.inventory().fungibleResources();
        assertEquals(resources.accounts(), after.accounts());
        assertEquals(resources.lots(), after.lots());
        assertEquals(resources.claims(), after.claims());
        assertEquals(state.resourceSites(), restored.resourceSites());
        assertEquals(SceneLeaseStatus.HOT, restored.sceneLeases().get(lease.id()).status());
        assertEquals(1, after.bindings().values().stream().filter(b -> b.accountId().equals(job.actorAccountId())).count());
        assertEquals(restored, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(restored)));
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteHarvestSceneReconciliation.reduce(restored, hot.site(), receipt));
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteHarvestSceneReconciliation.reduce(state, hot.site(),
                new ResourceSiteHarvestSceneReconciled(hot.site(), job.id(), lease.id(), lease.revision(), epoch,
                        receipt.observedBody(), new FungiblePhysicalObservation.Stack(hand.address(), "minecraft:wheat", 2))));
    }

    @Test void savedHandAcknowledgementSurvivesRestartWithoutResumingWorkOrIssuingYield() {
        var hot = ResourceSiteHarvestProcessTest.hotHarvestAfterColdSteps(0);
        var accepted = oneObservedCrop(hot);
        var job = accepted.resourceSites().site(hot.site()).harvestJob(hot.job().id()).orElseThrow();
        var resources = accepted.inventory().fungibleResources().releaseBindings(job.actorAccountId(), hot.lease().revision());
        var before = accepted.withInventory(accepted.inventory().withFungibleResources(resources))
                .transitionSceneLease(hot.lease().id(), SceneLeaseStatus.UNKNOWN_AFTER_RESTART);
        var projected = new ResourceSiteHarvestHandProjected(job.siteId(), job.id(), job.actorAccountId(), hot.lease().id(),
                hot.lease().revision(), new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ActorHand(
                    job.workerId(), hot.lease().members().getFirst().entityId()), "minecraft:wheat", 1));
        var codec = new FrontierWorldStateCodec();
        var restored = codec.decode(codec.encode(before));
        var after = io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestProcess
                .reduceHandProjected(restored, job.siteId(), projected);
        assertEquals(SceneLeaseStatus.UNKNOWN_AFTER_RESTART, after.sceneLeases().get(hot.lease().id()).status());
        assertEquals(before.resourceSites(), after.resourceSites());
        assertEquals(before.actorLocations(), after.actorLocations());
        assertEquals(resources.accounts(), after.inventory().fungibleResources().accounts());
        assertEquals(resources.lots(), after.inventory().fungibleResources().lots());
        assertEquals(1, after.inventory().fungibleResources().bindings().values().stream()
                .filter(binding -> binding.accountId().equals(job.actorAccountId())).count());
        assertThrows(IllegalArgumentException.class, () -> io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestProcess
                .reduceHandProjected(after, job.siteId(), projected));
        assertThrows(IllegalArgumentException.class, () -> io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestProcess
                .reduceHandProjected(restored, job.siteId(), new ResourceSiteHarvestHandProjected(job.siteId(), job.id(),
                    job.actorAccountId(), projected.leaseId(), projected.actorEpoch() + 1, projected.hand())));
    }

    @Test void retiredProjectionBindsOnlyExistingYieldAndAllowsItsTerminalDropWithoutResumingWork() {
        var hot = ResourceSiteHarvestProcessTest.hotHarvestAfterColdSteps(0);
        var accepted = oneObservedCrop(hot);
        var job = accepted.resourceSites().site(hot.site()).harvestJob(hot.job().id()).orElseThrow();
        var resources = accepted.inventory().fungibleResources().releaseBindings(job.actorAccountId(), hot.lease().revision());
        var before = accepted.withInventory(accepted.inventory().withFungibleResources(resources));
        var identity = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId(
                ActorBodyAuthority.current(before, job.workerId()), HarvestDeathResources.execution(before, job.workerId()).orElseThrow());
        var projection = new ResourceSiteHarvestHandProjected(job.siteId(), job.id(), job.actorAccountId(), hot.lease().id(),
                hot.lease().revision(), new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ActorHand(
                    job.workerId(), hot.lease().members().getFirst().entityId()), "minecraft:wheat", 1));
        var receipt = new HarvestRetiredHandObserved(identity, job.siteId(), job.actorAccountId(),
                projection.actorEpoch(), projection.hand(), job.progress().completedCropSlots());
        var dead = ActorBodyAuthority.died(before, ModeledActorBodyFacts.death(before, job.workerId(),
                before.actorLocations().get(job.workerId()).body(), "fixture:hand-death"), FrontierActorDeathConsequences.INSTANCE, 27_001);
        assertThrows(IllegalArgumentException.class, () -> applyRetiredDelivery(before, receipt));
        var bound = applyRetiredDelivery(dead, receipt);
        assertEquals(resources.accounts(), bound.inventory().fungibleResources().accounts());
        assertEquals(resources.lots(), bound.inventory().fungibleResources().lots());
        assertEquals(dead.resourceSites(), bound.resourceSites());
        assertEquals(dead.actorLocations(), bound.actorLocations());
        assertEquals(bound, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(bound)));
        assertThrows(IllegalArgumentException.class, () -> applyRetiredDelivery(bound, receipt));
        assertThrows(IllegalArgumentException.class, () -> applyRetiredDelivery(dead,
                new HarvestRetiredHandObserved(identity, job.siteId(), job.actorAccountId(),
                    projection.actorEpoch(), projection.hand(), receipt.completedCells() + 1)));
        var leases = new java.util.LinkedHashMap<>(dead.sceneLeases());
        leases.put(hot.lease().id(), leases.get(hot.lease().id()).withStatus(SceneLeaseStatus.CLOSED));
        var withoutScene = dead.withChanges(FrontierWorldStateUpdate.begin().sceneLeases(leases));
        assertEquals(bound.inventory(), applyRetiredDelivery(withoutScene, receipt).inventory(),
                "retained carried stock does not reacquire the former work scene");
        var ground = new ResourceCustody.Ground(java.util.UUID.randomUUID(), new BlockPosition(1, 64, 1));
        var settled = HarvestDeathResources.settle(dropTool(bound, job), job.siteId(), new HarvestDeathSettled(job.siteId(), identity,
                job.progress().completedCropSlots(), job.harvestedYieldQuantity(), job.deliveredYieldQuantity(),
                projection.actorEpoch(), java.util.Optional.of(ground)));
        assertTrue(HarvestDeathResources.work(settled, job.workerId()).isEmpty());
        assertEquals(resources.lots(), settled.inventory().fungibleResources().lots());
        assertTrue(settled.inventory().fungibleResources().accounts().values().stream().anyMatch(value -> value.custody().equals(ground)));
    }

    @Test void inspectedUntouchedPreparedCropResumesWithoutCreditingOrReplayingYield() {
        var hot = ResourceSiteHarvestProcessTest.hotHarvestAfterColdSteps(0);
        var state = oneObservedCrop(hot);
        var job = (ResourceSiteHarvestJob) state.resourceSites().site(hot.site()).harvestJobs().values().stream().reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow();
        var goal = ResourceSiteHarvestGoal.current(state, job);
        state = HarvestObservationFixture.inspectGoal(state, hot.site(), job, hot.lease().id());
        state = ResourceSiteHarvestProcessTest.completeLabourHot(state, hot.site(), hot.lease().id());
        state = io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestProcess.reduceCropPrepared(state, hot.site(),
                new ResourceSiteHarvestCropPrepared(job.id(), goal.nextWorkSlot(), job.target().generation()));
        state = state.transitionSceneLease(hot.lease().id(), SceneLeaseStatus.CONFLICT);
        var lease = state.sceneLeases().get(hot.lease().id());
        long epoch = state.fencedRecovery().current().get(
                ActorBodyId.recoveryBindingId(job.workerId())).authorityEpoch();
        var hand = new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ActorHand(job.workerId(),
                lease.members().getFirst().entityId()), "minecraft:wheat", 1);
        var receipt = new ResourceSiteHarvestSceneReconciled(hot.site(), job.id(), lease.id(), lease.revision(), epoch,
                goal.representative().standingBody(), hand);
        var restored = ResourceSiteHarvestSceneReconciliation.reduce(state, hot.site(), receipt);
        assertEquals(SceneLeaseStatus.HOT, restored.sceneLeases().get(lease.id()).status());
        assertEquals(state.resourceSites(), restored.resourceSites());
        assertEquals(state.inventory(), restored.inventory());
        assertTrue(((ResourceSiteHarvestJob) restored.resourceSites().site(hot.site()).harvestJobs().values().stream().reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow())
                .progress().hasPendingCrop());
        var isolated = state;
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteHarvestSceneReconciliation.reduce(isolated, hot.site(),
                new ResourceSiteHarvestSceneReconciled(hot.site(), job.id(), lease.id(), lease.revision(), epoch,
                        goal.representative().standingBody(), new FungiblePhysicalObservation.Stack(hand.address(), "minecraft:wheat", 2))));
        var body = goal.representative().standingBody();
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteHarvestSceneReconciliation.reduce(isolated, hot.site(),
                new ResourceSiteHarvestSceneReconciled(hot.site(), job.id(), lease.id(), lease.revision(), epoch,
                        new BodyPosition(body.x() + 1, body.y(), body.z()), hand)));
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void exactInspectedBatchResumesSameWorkerAndEpochWithoutReplayingHarvest(boolean terminal) {
        var hot = ResourceSiteHarvestProcessTest.hotHarvestAfterColdSteps(0);
        var complete = terminal
                ? ResourceSiteHarvestProcessTest.completeHarvestWorkHot(hot.state(), hot.site(), hot.job(), hot.lease().id())
                : oneObservedCrop(hot);
        var isolatedState = complete.transitionSceneLease(hot.lease().id(), SceneLeaseStatus.CONFLICT);
        var isolatedJob = isolatedState.resourceSites().site(hot.site()).harvestJobs().values().stream()
                .reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow();
        var reboundResources = isolatedState.inventory().fungibleResources().releaseBindings(isolatedJob.actorAccountId(), hot.lease().revision());
        reboundResources = reboundResources.rebind(isolatedJob.actorAccountId(), 37L,
                FungiblePhysicalObservation.bind(reboundResources, isolatedJob.actorAccountId(), 37L,
                        java.util.List.of(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ActorHand(
                                isolatedJob.workerId(), hot.lease().members().getFirst().entityId()), "minecraft:wheat", terminal ? 64 : 1))));
        var state = isolatedState.withInventory(isolatedState.inventory().withFungibleResources(reboundResources));
        var job = (ResourceSiteHarvestJob) state.resourceSites().site(hot.site()).harvestJobs().values().stream().reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow();
        var lease = state.sceneLeases().get(hot.lease().id());
        var bindingId = ActorBodyId.recoveryBindingId(job.workerId());
        long epoch = state.fencedRecovery().current().get(bindingId).authorityEpoch();
        var original = state.actorLocations().get(job.workerId()).body();
        var displaced = new BodyPosition(original.x() + 1, original.y(), original.z());
        var hand = new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ActorHand(job.workerId(),
                lease.members().getFirst().entityId()), "minecraft:wheat", terminal ? 64 : 1);
        var receipt = new ResourceSiteHarvestSceneReconciled(hot.site(), job.id(), lease.id(), lease.revision(), epoch, displaced, hand);
        var codecs = FrontierWorldRuntimeDefinition.payloadCodecs();
        assertEquals(receipt, codecs.decode(receipt.type(), codecs.encode(receipt)));
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteHarvestSceneReconciliation.reduce(state, hot.site(), receipt),
                "a field receipt cannot manufacture common body permission or change its position");
        var inspected = ActorBodyAuthority.inspected(state,
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected(
                        ActorBodyAuthority.current(state, job.workerId()),
                        io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected.Source.INDEXED_LIVING, original,
                        state.actorLocations().get(job.workerId()).condition().health(), displaced,
                        state.actorLocations().get(job.workerId()).condition().health(),
                        state.actorExecutions().actors().get(job.workerId()).current(), java.util.Optional.empty(), java.util.Optional.empty()));
        var restored = ResourceSiteHarvestSceneReconciliation.reduce(inspected, hot.site(), receipt);
        assertEquals(SceneLeaseStatus.HOT, restored.sceneLeases().get(lease.id()).status());
        assertEquals(displaced, restored.actorLocations().get(job.workerId()).body());
        assertEquals(epoch, restored.fencedRecovery().current().get(bindingId).authorityEpoch());
        assertEquals(FencedRecoveryPhase.RUNNING, restored.fencedRecovery().current().get(bindingId).phase());
        assertEquals(state.inventory(), restored.inventory());
        assertEquals(state.resourceSites(), restored.resourceSites());
        assertEquals(restored, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(restored)));
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteHarvestSceneReconciliation.reduce(restored, hot.site(), receipt));
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteHarvestSceneReconciliation.reduce(state, hot.site(),
                new ResourceSiteHarvestSceneReconciled(hot.site(), job.id(), lease.id(), lease.revision(), epoch + 1, displaced, hand)));
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteHarvestSceneReconciliation.reduce(state, hot.site(),
                new ResourceSiteHarvestSceneReconciled(hot.site(), job.id(), lease.id(), lease.revision() + 1, epoch, displaced, hand)));
        assertThrows(IllegalArgumentException.class, () -> ResourceSiteHarvestSceneReconciliation.reduce(state, hot.site(),
                new ResourceSiteHarvestSceneReconciled(hot.site(), job.id(), lease.id(), lease.revision(), epoch, displaced,
                    new FungiblePhysicalObservation.Stack(hand.address(), "minecraft:wheat", 63))));
    }

    private static FrontierWorldState oneObservedCrop(ResourceSiteHarvestProcessTest.HotHarvest hot) {
        var job = hot.job();
        var state = hot.state();
        var goal = ResourceSiteHarvestGoal.current(state, job);
        if (!ResourceSiteHarvestGoal.actorAtWorkCell(state, job))
            state = HarvestObservationFixture.inspectGoal(state, hot.site(), job, hot.lease().id());
        state = ResourceSiteHarvestProcessTest.completeLabourHot(state, hot.site(), hot.lease().id());
        state = io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestProcess.reduceCropPrepared(state, hot.site(),
                new ResourceSiteHarvestCropPrepared(job.id(), job.progress().nextCropSlotIndex(), job.target().generation()));
        var cycle = state.resourceSites().cycle(hot.site());
        var cell = cycle.layout().cells().get(job.progress().nextCropSlotIndex()).id();
        var due = io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestProcess.coldProgress(job, 22_301L);
        state = io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestProcess.reduceProgressed(state, hot.site(),
                new ResourceSiteHarvestProgressed(hot.site(), cycle.epoch(), job.id(), 1, cycle.layout().revision(), cell, job.target().generation(),
                        ResourceFieldCycle.WorkOutcome.HARVESTED, due.id(), due.dueAt().ticks(), java.util.Optional.of(
                        new ResourceSiteHarvestProgressed.HandObservation(new PhysicalStackAddress.ActorHand(job.workerId(),
                                hot.lease().members().getFirst().entityId()), hot.lease().revision(), 1))));
        var acceptance = state.resourceSites().site(hot.site()).harvestJob(job.id()).orElseThrow().progress().acceptance().orElseThrow();
        return io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestAcceptanceProcess.acknowledge(
                state, hot.site(), new ResourceSiteHarvestWorkAcknowledged(acceptance));
    }
}
