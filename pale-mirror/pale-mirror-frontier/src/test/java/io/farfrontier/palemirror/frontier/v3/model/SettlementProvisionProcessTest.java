package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;

import io.farfrontier.palemirror.frontier.v3.api.CauseChain;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.api.EngineStatus;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCommand;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalObservationId;
import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngines;
import io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget;
import io.farfrontier.palemirror.frontier.v3.persistence.RecoveryImage;
import io.farfrontier.palemirror.frontier.v3.persistence.SnapshotRecord;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettlementProvisionProcessTest {
    @Test
    void issuedServingRosterHasOneUnambiguousPreLeaseAdmission() {
        WorldId world = new WorldId("frontier:provision-pre-lease");
        var engine = FrontierEngines.create(FrontierV3FixtureCatalog.settlementProvisionConfiguration(world, 41L));
        FrontierWorldState prepared = state(engine);
        Settlement settlement = prepared.bootstrap().settlements().getFirst();
        SettlementProvision provision = prepared.humanPopulation().provision(settlement.id());
        PhysicalIntent intent = prepared.physicalIntents().get(provision.activeIntentId().orElseThrow());
        SettlementRationAllocation allocation = provision.currentOrActiveAllocation();
        assertInstanceOf(CommandResult.Accepted.class, submit(engine, world, "pre-lease-running",
                new PhysicalIntentTransition(intent.id(), PhysicalIntentStatus.RUNNING, Optional.empty())));
        ProvisionSourceIssueObservation receipt = new ProvisionSourceIssueObservation(new PhysicalObservationId("observation:provision-pre-lease"),
                intent.id(), settlement.id(), allocation.allocationId(), allocation.itemId(), allocation.issuedItemId(), allocation.batchBearerId(),
                (InventoryCustody.ContainerSlot) prepared.inventory().items().get(allocation.itemId()).custody(), 64, 64 - allocation.count());
        assertInstanceOf(CommandResult.Accepted.class, submit(engine, world, "pre-lease-confirmed",
                new PhysicalIntentTransition(intent.id(), PhysicalIntentStatus.CONFIRMED, Optional.of(receipt))));

        FrontierWorldState issued = state(engine);
        assertDoesNotThrow(() -> FrontierSceneAdmission.genericAmbientAdmission(issued),
                "one issued finite serving roster must compose with other pending scene families instead of making ambient admission throw");
        assertTrue(allocation.recipientIds().stream().allMatch(recipient ->
                        FrontierSceneAdmission.permitsPreLeaseAmbientHandoff(issued, recipient)),
                "an exact issued batch retains every same-recipient ambient carrier until its serving scene adopts it");
    }

    @Test
    void servingBatchesKeepDistinctAllocationIdentityWhileSharingOneExactSourceStack() {
        SubjectId settlement = new SubjectId("settlement:serving-batches");
        SubjectId bread = new SubjectId("item:serving-batches-bread");
        List<SubjectId> recipients = java.util.stream.IntStream.range(0, 16)
                .mapToObj(index -> new SubjectId("resident:serving-" + index)).toList();
        ProvisionServingStation station = new ProvisionServingStation(new SubjectId("structure:serving-hall"), new BlockPosition(4, 65, 4), 8);
        SettlementProvision provision = SettlementProvision.started(settlement, 1, 10L, recipients.size(), recipients, List.of(
                SettlementRationAllocation.exact(new SubjectId("allocation:serving-0"), bread, recipients.subList(0, 8)),
                SettlementRationAllocation.exact(new SubjectId("allocation:serving-1"), bread, recipients.subList(8, 16))), station);

        assertEquals(List.of(new SubjectId("allocation:serving-0"), new SubjectId("allocation:serving-1")),
                provision.allocations().stream().map(SettlementRationAllocation::identity).toList());
        assertEquals(1, provision.allocations().stream().map(SettlementRationAllocation::itemId).distinct().count(),
                "source identity remains explicit and cannot be replaced by a batch identity");
        assertEquals(new SubjectId("item:provision-issued-serving-0"), provision.allocations().getFirst().issuedItemId());
        assertEquals(recipients.getFirst(), provision.allocations().getFirst().batchBearerId(),
                "the batch bearer is an exact named person, not an aggregate serving actor");
        assertEquals(station, provision.servingStation().orElseThrow());
    }

    @Test
    void provisionSourceIssueReceiptSurvivesTheWalEnvelopeWithoutReusingTheDepotStackIdentity() {
        ProvisionSourceIssueObservation receipt = new ProvisionSourceIssueObservation(
                new io.farfrontier.palemirror.frontier.v3.api.PhysicalObservationId("observation:provision-source-issue"),
                new PhysicalIntentId("intent:provision-source-issue"), new SubjectId("settlement:serving"),
                new SubjectId("allocation:serving-0"), new SubjectId("item:serving-source"), new SubjectId("item:provision-issued-serving-0"),
                new SubjectId("resident:serving-0"), new InventoryCustody.ContainerSlot(new SubjectId("container:serving-depot"), 2), 16, 8);
        PhysicalIntentTransition transition = new PhysicalIntentTransition(receipt.intentId(), PhysicalIntentStatus.CONFIRMED, Optional.of(receipt));

        assertEquals(transition, FrontierWorldRuntimeDefinition.payloadCodecs().decode(transition.type(),
                FrontierWorldRuntimeDefinition.payloadCodecs().encode(transition)));
    }

    @Test
    void provisionRejectsAnUnboundedExactRecipientLedger() {
        SubjectId settlement = new SubjectId("settlement:bounded-provision");
        List<SubjectId> recipients = java.util.stream.IntStream.rangeClosed(1, HumanPopulation.MAX_RESIDENTS + 1)
                .mapToObj(index -> new SubjectId("resident:bounded-" + index)).toList();

        assertThrows(IllegalArgumentException.class, () -> new SettlementProvision(settlement, 1, 0L,
                HumanPopulation.MAX_RESIDENTS + 1, 0, recipients, List.of(), 0,
                SettlementProvisionStatus.IN_PROGRESS, Optional.empty()));
    }

    @Test
    void coldFoodCycleConsumesOnlyNamedBreadAndEndsSecure() {
        WorldId world = new WorldId("frontier:provision-cold"); FrontierWorldState initial = withBread(base(world).initialState(), false);
        var engine = FrontierEngines.create(configuration(world, initial)); advance(engine, 110L);

        FrontierWorldState settled = state(engine); Settlement settlement = settled.bootstrap().settlements().getFirst();
        SettlementProvision provision = settled.humanPopulation().provision(settlement.id());
        assertEquals(SettlementProvisionStatus.SECURE, provision.status()); assertEquals(settlement.residents().size(), provision.requiredRations());
        assertEquals(settlement.residents().size(), provision.fulfilledRations());
        assertTrue(provision.recipientStages().values().stream().allMatch(stage -> stage == ProvisionRecipientStage.CONSUMED),
                "the terminal cycle retains the exact people who consumed instead of only a nutrition aggregate");
        assertEquals(64 - settlement.residents().size(), settled.inventory().items().get(new SubjectId("item:provision-bread")).count());
        assertTrue(settled.humanPopulation().residents().values().stream().filter(resident -> resident.settlementId().equals(settlement.id()))
                .allMatch(resident -> settled.humanPopulation().nutrition(resident.id()).status() == ResidentNutritionStatus.NOURISHED));
        assertEquals(provision, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(settled)).humanPopulation().provision(settlement.id()));
    }

    @Test
    void coldFungibleFoodCycleClaimsAndConsumesOneLotWithoutInventingAStackIdentity() {
        WorldId world = new WorldId("frontier:provision-fungible-cold");
        FrontierWorldState initial = withFungibleBread(base(world).initialState());
        var engine = FrontierEngines.create(configuration(world, initial)); advance(engine, 110L);

        FrontierWorldState settled = state(engine); Settlement settlement = settled.bootstrap().settlements().getFirst();
        SettlementProvision provision = settled.humanPopulation().provision(settlement.id());
        SubjectId breadLot = new SubjectId("lot:provision-fungible-bread");
        assertEquals(SettlementProvisionStatus.SECURE, provision.status());
        assertEquals(64 - settlement.residents().size(), settled.inventory().fungibleResources().lots().get(breadLot).quantity());
        assertTrue(settled.inventory().fungibleResources().claims().isEmpty(), "the consumed allocation releases its transient claim");
        assertTrue(settled.inventory().items().values().stream().noneMatch(item -> item.itemKind().equals(SettlementProvisionProcess.BREAD)),
                "ordinary food never needs a permanent exact stack identity");
        assertEquals(settled, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(settled)));
    }

    @Test
    void missingFoodBecomesVisibleShortageWithoutCreatingAHiddenReserve() {
        WorldId world = new WorldId("frontier:provision-shortage"); var engine = FrontierEngines.create(configuration(world, base(world).initialState()));
        advance(engine, 101L);

        Settlement settlement = state(engine).bootstrap().settlements().getFirst(); SettlementProvision provision = state(engine).humanPopulation().provision(settlement.id());
        assertEquals(SettlementProvisionStatus.SHORTAGE, provision.status()); assertEquals(0, provision.fulfilledRations());
        assertTrue(state(engine).inventory().items().values().stream().noneMatch(item -> SettlementProvisionProcess.BREAD.equals(item.itemKind())));
        assertTrue(state(engine).humanPopulation().residents().values().stream().filter(resident -> resident.settlementId().equals(settlement.id()))
                .allMatch(resident -> state(engine).humanPopulation().nutrition(resident.id()).status() == ResidentNutritionStatus.HUNGRY));
    }

    @Test
    void partialExactStackFeedsNamedResidentsAndMarksEveryOtherRecipientHungry() {
        WorldId world = new WorldId("frontier:provision-individual-rations"); FrontierWorldState initial = withBreadCount(base(world).initialState(), false, 3);
        var engine = FrontierEngines.create(configuration(world, initial)); advance(engine, 102L);

        FrontierWorldState settled = state(engine); Settlement settlement = settled.bootstrap().settlements().getFirst();
        assertEquals(SettlementProvisionStatus.RATIONED, settled.humanPopulation().provision(settlement.id()).status());
        long fed = settled.humanPopulation().residents().values().stream().filter(resident -> resident.settlementId().equals(settlement.id()))
                .filter(resident -> settled.humanPopulation().nutrition(resident.id()).status() == ResidentNutritionStatus.NOURISHED).count();
        long hungry = settled.humanPopulation().residents().values().stream().filter(resident -> resident.settlementId().equals(settlement.id()))
                .filter(resident -> settled.humanPopulation().nutrition(resident.id()).status() == ResidentNutritionStatus.HUNGRY).count();
        assertEquals(3, fed); assertEquals(settlement.residents().size() - 3L, hungry);
    }

    @Test
    void activeDepotRequiresConfirmedPhysicalRemainderAndUnknownEffectStaysConflict() {
        WorldId world = new WorldId("frontier:provision-active"); FrontierWorldState initial = withBread(base(world).initialState(), true);
        var engine = FrontierEngines.create(configuration(world, initial)); advance(engine, 101L);
        FrontierWorldState prepared = state(engine); Settlement settlement = prepared.bootstrap().settlements().getFirst();
        SettlementProvision provision = prepared.humanPopulation().provision(settlement.id());
        var intent = prepared.physicalIntents().get(provision.activeIntentId().orElseThrow());
        assertEquals(PhysicalIntentStatus.PREPARED, intent.status());
        assertEquals(prepared, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(prepared)));

        CommandResult running = submit(engine, world, "running", new PhysicalIntentTransition(intent.id(), PhysicalIntentStatus.RUNNING, java.util.Optional.empty()));
        assertInstanceOf(CommandResult.Accepted.class, running, running.toString());
        CommandResult unknown = submit(engine, world, "unknown", new PhysicalIntentTransition(intent.id(), PhysicalIntentStatus.UNKNOWN_AFTER_RESTART, java.util.Optional.empty())
                .withRecoveryDiagnostic(PhysicalIntentRecoveryDiagnosticProducer.SETTLEMENT_PROVISION.stamp(intent)));
        assertInstanceOf(CommandResult.Accepted.class, unknown, unknown.toString());
        FrontierWorldState conflicted = state(engine);
        assertEquals(SettlementProvisionStatus.CONFLICT, conflicted.humanPopulation().provision(settlement.id()).status());
        assertEquals(64, conflicted.inventory().items().get(new SubjectId("item:provision-bread")).count());
        FencedRecoveryBinding recovery = conflicted.fencedRecovery().current().get(FencedRecoveryPhysicalIntentSupport.bindingId(intent));
        assertEquals(FencedRecoveryAsset.EFFECT, recovery.asset());
        assertEquals(FencedRecoveryPhase.AMBIGUOUS, recovery.phase());
        assertEquals(FencedRecoveryDisposition.INSPECT, recovery.nextAction());
        assertEquals(EngineStatus.Kind.ACTIVE, engine.status().kind(),
                "an uninspected player-facing effect is fenced locally rather than globally quarantining the world");
    }

    @Test
    void releasedReferenceDepotUsesColdProvisionUntilItsNextExactCustodyEpoch() {
        WorldId world = new WorldId("frontier:provision-released-reference");
        FrontierWorldState held = withBread(base(world).initialState(), true);
        SubjectId depot = FrontierWorldState.depotId(held.bootstrap().settlements().getFirst().id());
        PhysicalCustodyLease lease = held.replicaCustody().custodyByScope().get(ReferenceContainerCustody.scopeId(depot));
        PhysicalReplicaCustodyState releasedCustody = held.replicaCustody()
                .checkpoint(lease.scopeId(), lease.authorityEpoch(), lease.expectedCanonicalRevision(), lease.expectedReplicaRevision())
                .release(lease.scopeId(), lease.authorityEpoch(), lease.expectedCanonicalRevision(), lease.expectedReplicaRevision());
        FrontierWorldState released = held.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(releasedCustody));

        var engine = FrontierEngines.create(configuration(world, released)); advance(engine, 110L);
        FrontierWorldState settled = state(engine); Settlement settlement = settled.bootstrap().settlements().getFirst();
        assertEquals(SettlementProvisionStatus.SECURE, settled.humanPopulation().provision(settlement.id()).status());
        assertTrue(settled.physicalIntents().isEmpty(), "released replica evidence must not manufacture a physical provision intent");
        assertEquals(64 - settlement.residents().size(), settled.inventory().items().get(new SubjectId("item:provision-bread")).count());
    }

    @Test
    void conflictedDepotFencesOnlyItsOwnProvisionStockWhileOtherReferenceScopesRemainUsable() {
        WorldId world = new WorldId("frontier:provision-conflicted-reference");
        FrontierWorldState stocked = withBread(base(world).initialState(), false);
        SubjectId depot = FrontierWorldState.depotId(stocked.bootstrap().settlements().getFirst().id());
        PhysicalReplicaRecord expected = PhysicalReplicaRecord.expected(depot, ReferenceContainerCustody.semanticKind(stocked, depot), 0L,
                ReferenceContainerCustody.canonicalFingerprint(stocked, depot), ReferenceContainerCustody.provenance(depot));
        PhysicalReplicaCustodyState conflicted = PhysicalReplicaCustodyState.empty().declare(expected)
                .observe(depot, 0L, 1L, "sha256:changed-by-player", "foreign:player", 0L);
        FrontierWorldState localConflict = stocked.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(conflicted));

        assertEquals(0, SettlementProvisionProcess.availableFood(localConflict, stocked.bootstrap().settlements().getFirst().id()),
                "a conflicted depot cannot contribute canonical provision stock");
        SubjectId hiveStore = stocked.bootstrap().hive().organs().stream().flatMap(organ -> organ.containerId().stream()).findFirst().orElseThrow();
        assertTrue(!ReferenceContainerCustody.blocksCanonicalUse(localConflict, hiveStore),
                "the changed depot must not stall an unrelated hive store");
        List<io.farfrontier.palemirror.frontier.v3.api.ProposedEvent> planned = SettlementProvisionProcess.planReview(localConflict,
                SettlementProvisionProcess.review(stocked.bootstrap().settlements().getFirst().id(), 1, 100L));
        SettlementProvisionStarted started = (SettlementProvisionStarted) planned.get(1).payload();
        assertEquals(SettlementProvisionStatus.SHORTAGE, started.provision().status(),
                "conflicted evidence produces a local visible shortage instead of consuming the retained bread");
    }

    @Test
    void activeDepotIssuesThenServesOneObservedExactBatchWithoutTreatingTheDepotAsConsumption() {
        WorldId world = new WorldId("frontier:provision-confirmed"); FrontierWorldState initial = withBread(base(world).initialState(), true);
        var engine = FrontierEngines.create(configuration(world, initial)); advance(engine, 101L);
        FrontierWorldState prepared = state(engine); Settlement settlement = prepared.bootstrap().settlements().getFirst();
        var intent = prepared.physicalIntents().get(prepared.humanPopulation().provision(settlement.id()).activeIntentId().orElseThrow());
        SettlementRationAllocation allocation = prepared.humanPopulation().provision(settlement.id()).currentOrActiveAllocation(); int expected = allocation.count();
        ResidentNutritionStatus nutritionBeforeIssue = prepared.humanPopulation().nutrition(allocation.batchBearerId()).status();
        CommandResult running = submit(engine, world, "running", new PhysicalIntentTransition(intent.id(), PhysicalIntentStatus.RUNNING, java.util.Optional.empty()));
        assertInstanceOf(CommandResult.Accepted.class, running, running.toString());
        ProvisionSourceIssueObservation receipt = new ProvisionSourceIssueObservation(new PhysicalObservationId("observation:provision-confirmed"), intent.id(), settlement.id(),
                allocation.allocationId(), allocation.itemId(), allocation.issuedItemId(), allocation.batchBearerId(),
                (InventoryCustody.ContainerSlot) prepared.inventory().items().get(allocation.itemId()).custody(), 64, 64 - expected);
        CommandResult confirmed = submit(engine, world, "confirmed", new PhysicalIntentTransition(intent.id(), PhysicalIntentStatus.CONFIRMED, java.util.Optional.of(receipt)));
        assertInstanceOf(CommandResult.Accepted.class, confirmed, confirmed.toString());

        FrontierWorldState issued = state(engine);
        assertEquals(SettlementProvisionStatus.IN_PROGRESS, issued.humanPopulation().provision(settlement.id()).status());
        assertEquals(nutritionBeforeIssue, issued.humanPopulation().nutrition(allocation.batchBearerId()).status(),
                "source issue alone is custody movement, not recipient consumption");
        assertEquals(new InventoryCustody.Actor(allocation.batchBearerId()), issued.inventory().items().get(allocation.issuedItemId()).custody());
        heatServing(engine, world, "confirmed-serving");
        FrontierWorldState hot = state(engine);
        assertEquals(hot, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(hot)),
                "the current-schema snapshot retains the exact HOT serving lease and issued custody");
        CommandResult consumedResult = submitPayload(engine, world, "confirmed-consumed",
                new SettlementProvisionConsumed(settlement.id(), allocation.issuedItemId(), expected));
        assertInstanceOf(CommandResult.Accepted.class, consumedResult, consumedResult.toString());

        FrontierWorldState settled = state(engine); assertEquals(SettlementProvisionStatus.IN_PROGRESS, settled.humanPopulation().provision(settlement.id()).status());
        FencedRecoveryTombstone tombstone = settled.fencedRecovery().tombstones().get(FencedRecoveryPhysicalIntentSupport.bindingId(intent));
        assertEquals(FencedRecoveryDisposition.REJECT_STALE,
                settled.fencedRecovery().lateLoad(tombstone.bindingId(), FencedRecoveryAsset.EFFECT, intent.causeSubjectId(), tombstone.retiredEpoch()),
                "a confirmed effect leaves an exact tombstone; a late projection may not replay the consumed ration");
        ExactItemStack remaining = settled.inventory().items().get(new SubjectId("item:provision-bread"));
        assertEquals(64 - expected, remaining.count()); assertEquals(settlement.id(), remaining.economicOwnerId());
        assertEquals(null, settled.inventory().items().get(allocation.issuedItemId()), "the distinct issued batch is consumed by its separately retained recipient receipt");
        assertEquals(ResidentNutritionStatus.NOURISHED, settled.humanPopulation().nutrition(allocation.batchBearerId()).status());
        assertTrue(allocation.recipientIds().stream().allMatch(recipient -> settled.humanPopulation().nutrition(recipient).status() == ResidentNutritionStatus.NOURISHED),
                "the exact retained recipients, rather than the depot or an aggregate, receive the batch nutrition");
    }

    @Test
    void activeDepotCreditsOnlyPhysicallyConfirmedRationRecipientsWhenALaterAllocationFails() {
        WorldId world = new WorldId("frontier:provision-active-partial");
        FrontierWorldState initial = hungryAtCycleOne(withBreadParts(base(world).initialState(), true, 20, 17));
        var engine = FrontierEngines.create(configuration(world, initial, 2)); advance(engine, 101L);
        Settlement settlement = state(engine).bootstrap().settlements().getFirst();
        PhysicalIntent first = state(engine).physicalIntents().get(state(engine).humanPopulation().provision(settlement.id()).activeIntentId().orElseThrow());
        assertInstanceOf(CommandResult.Accepted.class, submit(engine, world, "partial-running-1",
                new PhysicalIntentTransition(first.id(), PhysicalIntentStatus.RUNNING, Optional.empty())));
        SettlementRationAllocation firstAllocation = state(engine).humanPopulation().provision(settlement.id()).currentOrActiveAllocation();
        assertInstanceOf(CommandResult.Accepted.class, submit(engine, world, "partial-confirmed-1", new PhysicalIntentTransition(first.id(), PhysicalIntentStatus.CONFIRMED,
                Optional.of(new ProvisionSourceIssueObservation(new PhysicalObservationId("observation:provision-partial-1"), first.id(), settlement.id(),
                        firstAllocation.allocationId(), firstAllocation.itemId(), firstAllocation.issuedItemId(), firstAllocation.batchBearerId(),
                        (InventoryCustody.ContainerSlot) state(engine).inventory().items().get(firstAllocation.itemId()).custody(), 20, 12)))));
        heatServing(engine, world, "partial-serving-1");
        CommandResult partialConsumed = submitPayload(engine, world, "partial-consumed-1",
                new SettlementProvisionConsumed(settlement.id(), firstAllocation.issuedItemId(), firstAllocation.count()));
        assertInstanceOf(CommandResult.Accepted.class, partialConsumed, partialConsumed.toString());
        var nextTick = engine.advanceTo(new SimInstant(102L), new WorkBudget(32, 128));
        assertEquals(EngineStatus.Kind.ACTIVE, nextTick.status().kind(), nextTick.status().failureDetail().orElse("frontier provision engine quarantined"));

        PhysicalIntent second = state(engine).physicalIntents().get(state(engine).humanPopulation().provision(settlement.id()).activeIntentId().orElseThrow());
        assertInstanceOf(CommandResult.Accepted.class, submit(engine, world, "partial-running-2",
                new PhysicalIntentTransition(second.id(), PhysicalIntentStatus.RUNNING, Optional.empty())));
        assertInstanceOf(CommandResult.Accepted.class, submit(engine, world, "partial-unknown-2",
                new PhysicalIntentTransition(second.id(), PhysicalIntentStatus.UNKNOWN_AFTER_RESTART, Optional.empty())
                        .withRecoveryDiagnostic(PhysicalIntentRecoveryDiagnosticProducer.SETTLEMENT_PROVISION.stamp(second))));

        FrontierWorldState resolved = state(engine);
        long nourished = resolved.humanPopulation().residents().values().stream().filter(resident -> resident.settlementId().equals(settlement.id()))
                .filter(resident -> resolved.humanPopulation().nutrition(resident.id()).status() == ResidentNutritionStatus.NOURISHED).count();
        long hungry = resolved.humanPopulation().residents().values().stream().filter(resident -> resident.settlementId().equals(settlement.id()))
                .filter(resident -> resolved.humanPopulation().nutrition(resident.id()).status() == ResidentNutritionStatus.HUNGRY).count();
        assertEquals(SettlementProvisionStatus.CONFLICT, resolved.humanPopulation().provision(settlement.id()).status());
        assertEquals(8, nourished, "only the first observed serving may feed its named residents");
        assertEquals(settlement.residents().size() - 8L, hungry,
                "an unresolved later physical effect preserves its residents' prior hunger instead of inventing food");
    }

    @Test
    void restartRetainsOnePreparedRationIntentAndConfirmsOnlyItsExactPhysicalRemainder() {
        WorldId world = new WorldId("frontier:provision-restart"); FrontierWorldState initial = withBread(base(world).initialState(), true);
        var uninterrupted = FrontierEngines.create(configuration(world, initial)); advance(uninterrupted, 101L);
        FrontierWorldState beforeRestart = state(uninterrupted); Settlement settlement = beforeRestart.bootstrap().settlements().getFirst();
        PhysicalIntentId intentId = beforeRestart.humanPopulation().provision(settlement.id()).activeIntentId().orElseThrow();
        var recovered = FrontierEngines.recover(configuration(world, initial), new RecoveryImage(world,
                Optional.of(new SnapshotRecord(uninterrupted.checkpoint(), uninterrupted.checkpoint().revision().value())), List.of()));
        assertEquals(beforeRestart, state(recovered)); assertEquals(uninterrupted.checkpoint().schedules(), recovered.checkpoint().schedules());

        PhysicalIntent intent = state(recovered).physicalIntents().get(intentId);
        assertInstanceOf(CommandResult.Accepted.class, submit(recovered, world, "restart-running",
                new PhysicalIntentTransition(intentId, PhysicalIntentStatus.RUNNING, Optional.empty())));
        SettlementRationAllocation allocation = state(recovered).humanPopulation().provision(settlement.id()).currentOrActiveAllocation();
        int rationCount = allocation.count(); ProvisionSourceIssueObservation receipt = new ProvisionSourceIssueObservation(
                new PhysicalObservationId("observation:provision-restart-confirmed"), intentId, settlement.id(), allocation.allocationId(), allocation.itemId(),
                allocation.issuedItemId(), allocation.batchBearerId(), (InventoryCustody.ContainerSlot) state(recovered).inventory().items().get(allocation.itemId()).custody(),
                64, 64 - rationCount);
        assertInstanceOf(CommandResult.Accepted.class, submit(recovered, world, "restart-confirmed",
                new PhysicalIntentTransition(intentId, PhysicalIntentStatus.CONFIRMED, Optional.of(receipt))));

        FrontierWorldState settled = state(recovered);
        assertEquals(SettlementProvisionStatus.IN_PROGRESS, settled.humanPopulation().provision(settlement.id()).status());
        assertEquals(64 - rationCount, settled.inventory().items().get(new SubjectId("item:provision-bread")).count());
        assertEquals(PhysicalIntentStatus.CONFIRMED, settled.physicalIntents().get(intent.id()).status());
        assertEquals(new InventoryCustody.Actor(allocation.batchBearerId()), settled.inventory().items().get(allocation.issuedItemId()).custody(),
                "restart retains the unconsumed issued batch instead of replaying a meal");
    }

    @Test
    void nativeProvisionFixtureStartsWithOneNamedPendingPhysicalRation() {
        var configuration = FrontierV3FixtureCatalog.settlementProvisionConfiguration(new WorldId("frontier:provision-fixture"), 41L);
        FrontierWorldState state = configuration.initialState(); Settlement settlement = state.bootstrap().settlements().getFirst();
        SettlementProvision provision = state.humanPopulation().provision(settlement.id());
        PhysicalIntent intent = state.physicalIntents().get(provision.activeIntentId().orElseThrow());

        assertEquals(37, settlement.residents().size()); assertEquals(2, provision.cycleOrdinal()); assertEquals(SettlementProvisionStatus.IN_PROGRESS, provision.status());
        assertEquals(64, state.inventory().items().get(new SubjectId("item:provision-fixture-bread")).count());
        assertEquals(PhysicalIntentStatus.PREPARED, intent.status()); assertEquals(PhysicalIntentKind.PROVISION_SOURCE_ISSUE, intent.kind());
        assertTrue(state.humanPopulation().residents().values().stream().filter(resident -> resident.settlementId().equals(settlement.id()))
                .allMatch(resident -> state.humanPopulation().nutrition(resident.id()).status() == ResidentNutritionStatus.HUNGRY));
        assertEquals(ContainerSurfaceStatus.UNMATERIALIZED, state.inventory().surfaces().get(FrontierWorldState.depotId(settlement.id())).status());
    }

    @Test
    void householdLifePilotFixtureDeclaresOnlyIndependentExactFoodPreconditions() {
        var configuration = FrontierV3FixtureCatalog.settlementHouseholdLifeConfiguration(new WorldId("frontier:household-life-fixture"), 41L);
        FrontierWorldState state = configuration.initialState(); Settlement settlement = state.bootstrap().settlements().getFirst();
        SettlementProvision provision = state.humanPopulation().provision(settlement.id());
        ResidentBirthJob birth = state.humanPopulation().birthJobs().values().stream().filter(job -> job.settlementId().equals(settlement.id())).findFirst().orElseThrow();

        assertEquals(SettlementProvisionStatus.IN_PROGRESS, provision.status());
        assertEquals(HouseholdBirthStage.CARE, birth.stage());
        assertEquals(new SubjectId("item:household-life-bread"), birth.foodItemId());
        assertTrue(state.sceneLeases().isEmpty(), "the declarative fixture cannot manufacture either HOT scene");
        assertFalse(state.humanPopulation().residents().containsKey(birth.resident().id()), "the fixture cannot prefill the child");
        assertEquals(PhysicalIntentStatus.PREPARED, state.physicalIntents().get(birth.consumptionIntentId()).status());
    }

    @Test
    void retainedCountOnlyProvisionStartUpgradesToExactCurrentRecipientIdsBeforeReduction() {
        FrontierWorldState state = base(new WorldId("frontier:legacy-provision")).initialState(); Settlement settlement = state.bootstrap().settlements().getFirst();
        int required = settlement.residents().size(); LegacySettlementProvisionStarted legacy = new LegacySettlementProvisionStarted(settlement.id(), 2, 100L, required, 0,
                List.of(new LegacySettlementProvisionStarted.LegacyAllocation(new SubjectId("item:legacy-provision-bread"), required)), 0,
                SettlementProvisionStatus.IN_PROGRESS);

        assertEquals(legacy, FrontierWorldRuntimeDefinition.payloadCodecs().decode(legacy.type(), FrontierWorldRuntimeDefinition.payloadCodecs().encode(legacy)));
        FrontierWorldState upgraded = SettlementProvisionProcess.reduceLegacyStarted(state, settlement.id(), legacy);
        SettlementProvision provision = upgraded.humanPopulation().provision(settlement.id());
        assertEquals(required, provision.recipientIds().size()); assertEquals(required, provision.currentAllocation().recipientIds().size());
        assertTrue(provision.recipientIds().stream().allMatch(id -> upgraded.humanPopulation().resident(id).settlementId().equals(settlement.id())));
    }

    private static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> base(WorldId world) {
        return FrontierWorldRuntimeDefinition.configuration(world, 91L);
    }

    private static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> configuration(WorldId world, FrontierWorldState initial) {
        return configuration(world, initial, 1);
    }

    private static FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> configuration(WorldId world, FrontierWorldState initial, int cycle) {
        var base = base(world); SubjectId settlement = initial.bootstrap().settlements().getFirst().id();
        return new FrontierEngineConfiguration<>(world, initial, base.initialInstant(), base.commandPlanner(), base.scheduledPlanner(), base.reducer(),
                base.stateCodec(), base.projectionMapper(), base.limits(), List.of(SettlementProvisionProcess.review(settlement, cycle, 100L)), base.transactionCommitter());
    }

    private static FrontierWorldState withBread(FrontierWorldState state, boolean active) {
        return withBreadCount(state, active, 64);
    }

    private static FrontierWorldState withFungibleBread(FrontierWorldState state) {
        SubjectId settlement = state.bootstrap().settlements().getFirst().id(); SubjectId wheat = new SubjectId("lot:bootstrap-1-wheat");
        SubjectId account = new SubjectId("custody:container-1-depot"); SubjectId bread = new SubjectId("lot:provision-fungible-bread");
        FungibleResourceLedger resources = state.inventory().fungibleResources().transformCold(account, Map.of(wheat, 64), Map.of(),
                new ResourceLot(bread, settlement, SettlementProvisionProcess.BREAD, 64, "test-provision", List.of(wheat)));
        return state.withInventory(state.inventory().withFungibleResources(resources));
    }

    private static FrontierWorldState withBreadCount(FrontierWorldState state, boolean active, int count) {
        return withBreadParts(state, active, count);
    }

    private static FrontierWorldState withBreadParts(FrontierWorldState state, boolean active, int... counts) {
        SubjectId settlement = state.bootstrap().settlements().getFirst().id(); SubjectId depot = FrontierWorldState.depotId(settlement);
        ExactInventory inventory = state.inventory();
        if (active) inventory = inventory.withSurfaceStatus(depot, ContainerSurfaceStatus.PREPARED).withSurfaceStatus(depot, ContainerSurfaceStatus.ACTIVE);
        for (int index = 0; index < counts.length; index++) {
            String suffix = counts.length == 1 ? "" : "-" + index;
            inventory = inventory.store(new ExactItemStack(new SubjectId("item:provision-bread" + suffix), settlement, SettlementProvisionProcess.BREAD, counts[index],
                    new InventoryCustody.ContainerSlot(depot, index + 1)));
        }
        FrontierWorldState stocked = state.withInventory(inventory);
        return active ? ReferenceContainerCustodyFixtures.observedAndHeld(stocked, depot) : stocked;
    }

    private static FrontierWorldState hungryAtCycleOne(FrontierWorldState state) {
        HumanPopulation population = state.humanPopulation();
        for (SubjectId residentId : population.residents().keySet()) population = population.resolveNutrition(residentId, 1, false);
        return state.withHumanPopulation(population);
    }

    private static CommandResult submit(io.farfrontier.palemirror.frontier.v3.api.FrontierEngine<FrontierWorldProjection> engine, WorldId world,
                                        String suffix, PhysicalIntentTransition transition) {
        return submitPayload(engine, world, suffix, transition);
    }

    private static CommandResult submitPayload(io.farfrontier.palemirror.frontier.v3.api.FrontierEngine<FrontierWorldProjection> engine, WorldId world,
                                               String suffix, io.farfrontier.palemirror.frontier.v3.api.FrontierPayload payload) {
        var checkpoint = engine.checkpoint(); CommandId id = new CommandId("command:provision-" + suffix);
        return engine.submit(new FrontierCommand(1, id, world, checkpoint.revision(), checkpoint.instant(), FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,
                CauseChain.root(id), payload));
    }

    private static void heatServing(io.farfrontier.palemirror.frontier.v3.api.FrontierEngine<FrontierWorldProjection> engine, WorldId world, String suffix) {
        FrontierWorldState current = state(engine);
        FrontierProvisionServingSceneSupport.Candidate candidate = FrontierProvisionServingSceneSupport.candidate(current,
                current.humanPopulation().provision(current.bootstrap().settlements().getFirst().id())).orElseThrow();
        SceneLeaseId leaseId = new SceneLeaseId("lease:provision-" + suffix);
        SceneLease lease = SceneLease.forCause(leaseId, world,
                new ProvisionServingSceneCause(candidate.provision().settlementId(), candidate.allocation().allocationId()),
                candidate.provision().servingStation().orElseThrow().position(), engine.checkpoint().instant(), engine.checkpoint().revision().value(),
                SceneLeaseStatus.PREPARED, candidate.memberPositions().keySet().stream().sorted()
                        .map(actor -> new SceneMember(actor, SceneLease.deterministicEntityId(world, actor))).toList(),
                SceneLease.bodiesAboveSupportCells(candidate.memberPositions()), java.util.Set.of(), Optional.empty());
        assertInstanceOf(CommandResult.Accepted.class, submitPayload(engine, world, suffix + "-prepare", new ProvisionServingSceneLeasePrepared(lease)));
        assertInstanceOf(CommandResult.Accepted.class, submitPayload(engine, world, suffix + "-hot", new SceneLeaseTransition(leaseId, SceneLeaseStatus.HOT)));
    }

    private static FrontierWorldState state(io.farfrontier.palemirror.frontier.v3.api.FrontierEngine<FrontierWorldProjection> engine) {
        return new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
    }

    private static void advance(io.farfrontier.palemirror.frontier.v3.api.FrontierEngine<FrontierWorldProjection> engine, long through) {
        for (long tick = 1L; tick <= through; tick++) {
            var result = engine.advanceTo(new SimInstant(tick), new WorkBudget(32, 128));
            assertEquals(EngineStatus.Kind.ACTIVE, result.status().kind(), result.status().failureDetail().orElse("frontier provision engine quarantined"));
        }
    }
}
