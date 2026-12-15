package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ContainerReservationTest {
    @Test void observedPlayerToolDisplacesProspectiveHarvestCapacityButNeverExistingStock() {
        var state = ResourceSiteHarvestProcessTest.coldHarvestAfterSteps(125L, 0).state();
        var harvest = state.resourceSites().site(new SubjectId("site:1-wheat-field")).harvestJobs().values().iterator().next();
        var slot = harvest.outputSlot();
        state = state.withInventory(state.inventory().withSurfaceStatus(slot.containerId(), ContainerSurfaceStatus.PREPARED)
                .withSurfaceStatus(slot.containerId(), ContainerSurfaceStatus.ACTIVE));
        assertFalse(state.containerSlotAvailable(slot), "another producer cannot steal the reserved destination");
        assertTrue(state.inventory().slotVacant(slot), "the observed player action used a physically empty address");
        var item = new ExactItemStack(new SubjectId("item:player-sword"), state.inventory().containers().get(slot.containerId()).ownerId(),
                "minecraft:iron_sword", 1, slot, new ItemCondition(250, 0));
        var payload = new ResourceDeposited(item);
        var commandId = new io.farfrontier.palemirror.frontier.v3.api.CommandId("test:observed-sword");
        var command = new io.farfrontier.palemirror.frontier.v3.api.FrontierCommand(1, commandId, state.bootstrap().worldId(),
                new io.farfrontier.palemirror.frontier.v3.api.Revision(10), new io.farfrontier.palemirror.frontier.v3.api.SimInstant(22_100),
                FrontierExecutionSubjects.PHYSICAL_EXECUTOR, io.farfrontier.palemirror.frontier.v3.api.CauseChain.root(commandId), payload);
        var plan = assertInstanceOf(io.farfrontier.palemirror.frontier.v3.kernel.CommandPlan.Accepted.class,
                io.farfrontier.palemirror.frontier.v3.process.FrontierWorldCommandPlanner.plan(state, command,
                    io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.processRegistry(), FrontierExecutionSubjects.PHYSICAL_EXECUTOR));
        var fact = plan.events().getFirst();
        var event = new io.farfrontier.palemirror.frontier.v3.api.FrontierEvent(1,
                new io.farfrontier.palemirror.frontier.v3.api.EventId("test:observed-sword"),
                new io.farfrontier.palemirror.frontier.v3.api.TransactionId("test:observed-sword"), state.bootstrap().worldId(),
                new io.farfrontier.palemirror.frontier.v3.api.Revision(11), command.submittedAt(), fact.subject(), command.causes(), fact.payload());
        var result = io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.reduce(state, event);
        assertEquals(item, result.inventory().itemAt(slot.containerId(), slot.slot()).orElseThrow());
        var recovered = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(result));
        assertEquals(item, recovered.inventory().items().get(item.id()));
        assertInstanceOf(io.farfrontier.palemirror.frontier.v3.kernel.CommandPlan.Rejected.class,
                io.farfrontier.palemirror.frontier.v3.process.FrontierWorldCommandPlanner.plan(recovered, command,
                    io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.processRegistry(), FrontierExecutionSubjects.PHYSICAL_EXECUTOR));
    }
    @Test void indexedInboundKeepsHolderSectionRepresentationAndCompletionProofIsolated() {
        var a = new SubjectId("container:index-a"); var b = new SubjectId("container:index-b");
        var first = new SubjectId("job:index-first"); var other = new SubjectId("job:index-other");
        var section = new ContainerSectionId("input");
        var rows = new java.util.ArrayList<>(List.of(
                new ContainerInboundCapacity.Demand(first, a, "minecraft:bread", 64),
                new ContainerInboundCapacity.Demand(other, a, "minecraft:bread", 3),
                new ContainerInboundCapacity.Demand(other, a, "minecraft:iron_pickaxe", 2, ContainerInboundCapacity.Representation.INDIVIDUAL),
                new ContainerInboundCapacity.Demand(first, a, "minecraft:coal", 4, ContainerInboundCapacity.Representation.FUNGIBLE, section),
                new ContainerInboundCapacity.Demand(first, b, "minecraft:bread", 5)));
        var index = ContainerInboundCapacity.index(rows);
        var stock = index.incoming(a, ContainerSectionId.STOCK, java.util.Optional.empty());
        assertEquals(Map.of("minecraft:bread", 67L), stock.fungible());
        assertEquals(Map.of("minecraft:iron_pickaxe", 2L), stock.individual());
        assertEquals(Map.of("minecraft:bread", 3L), index.incoming(a, ContainerSectionId.STOCK, java.util.Optional.of(first)).fungible());
        assertEquals(ContainerIncomingStock.empty(), index.incoming(a, section, java.util.Optional.of(first)));
        assertThrows(IllegalArgumentException.class, () -> index.requireCompletion(b, section, java.util.Optional.of(first)));
        assertEquals(stock, index.incomingExceptOwner(a, ContainerSectionId.STOCK, java.util.Optional.of(new SubjectId("job:slot-backed"))),
                "uncovered stock need not contain a completion already proved by declared slot-backed demand");
        rows.removeFirst();
        assertEquals(stock, index.incoming(a, ContainerSectionId.STOCK, java.util.Optional.empty()), "captured commitments remain immutable");
        assertEquals(Map.of("minecraft:bread", 3L), ContainerInboundCapacity.incoming(rows, a, java.util.Optional.empty()).fungible(),
                "the list facade observes current mutable caller data rather than reusing an identity cache");
        rows.add(rows.getFirst());
        assertThrows(IllegalArgumentException.class, () -> ContainerInboundCapacity.index(rows));
    }
    @Test void individualOutputsReserveOneSlotEachAndCannotMergeWithFungibleStock() {
        assertThrows(IllegalArgumentException.class, () -> new ContainerIncomingStock(Map.of("minecraft:bread", -1L), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new ContainerIncomingStock(Map.of(), Map.of("minecraft:iron_pickaxe", -1L)));
        assertThrows(ArithmeticException.class, () -> new ContainerIncomingStock(Map.of(),
                Map.of("minecraft:iron_pickaxe", Long.MAX_VALUE, "minecraft:iron_hoe", 1L)).individualSlots());
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(
                new io.farfrontier.palemirror.frontier.v3.api.WorldId("frontier:individual-capacity"), 41));
        var home = state.bootstrap().settlements().getFirst().id(); var depot = FrontierWorldState.depotId(home);
        var inventory = state.inventory();
        while (inventory.containerCapacity(depot, java.util.Set.of()).freeCapacitySlots() > 2) {
            int slot = inventory.firstFreeSlot(depot).orElseThrow();
            inventory = inventory.store(new ExactItemStack(new SubjectId("item:capacity-fill-" + slot), home,
                    "minecraft:stone", 1, new InventoryCustody.ContainerSlot(depot, slot)));
        }
        var demands = List.of(new ContainerInboundCapacity.Demand(new SubjectId("job:tool-one"), depot, "minecraft:iron_pickaxe", 1,
                    ContainerInboundCapacity.Representation.INDIVIDUAL),
                new ContainerInboundCapacity.Demand(new SubjectId("job:tool-two"), depot, "minecraft:iron_pickaxe", 1,
                    ContainerInboundCapacity.Representation.INDIVIDUAL));
        var incoming = ContainerInboundCapacity.incoming(demands, depot, java.util.Optional.empty());
        assertTrue(inventory.availableSlots(depot, java.util.Set.of(), incoming).isEmpty());
        assertFalse(inventory.canReceiveFungible(depot, "minecraft:coal", 1, java.util.Set.of(), incoming));
        var completing = ContainerInboundCapacity.incoming(demands, depot, java.util.Optional.of(demands.getFirst().owner()));
        assertFalse(inventory.availableSlots(depot, java.util.Set.of(), completing).isEmpty());
    }
    @Test
    void inputPickupProtectsItsFreedCapacityUntilExactOutputDeliveryAcrossRecovery() {
        var state = ProductionProcessFixture.productionTask(FrontierWorldState.initial(FrontierBootstrapper.create(
                new io.farfrontier.palemirror.frontier.v3.api.WorldId("frontier:inbound-capacity"), 41L)), StrategicTaskStatus.PENDING);
        var task = state.strategicPlans().tasks().values().iterator().next();
        var depot = FrontierWorldState.depotId(task.ownerId());
        state = mixedWarehouse(state, depot);
        var inventory = state.inventory();
        while (inventory.firstFreeSlot(depot).isPresent()) {
            int slot = inventory.firstFreeSlot(depot).orElseThrow();
            inventory = inventory.store(new ExactItemStack(new SubjectId("item:inbound-block-" + slot),
                    task.ownerId(), "minecraft:stone", 1, new InventoryCustody.ContainerSlot(depot, slot)));
        }
        state = state.withInventory(inventory);
        assertTrue(ProductionOutputCapacity.canAdmitBreadBatch(state, task.ownerId()));
        var started = io.farfrontier.palemirror.frontier.v3.process.ProductionProcess.planStart(state,
                io.farfrontier.palemirror.frontier.v3.process.ProductionProcess.start(task, 200L)).stream()
                .map(io.farfrontier.palemirror.frontier.v3.api.ProposedEvent::payload)
                .filter(ProductionStarted.class::isInstance).map(ProductionStarted.class::cast).findFirst().orElseThrow();
        state = io.farfrontier.palemirror.frontier.v3.process.StrategicObjectiveProcess.reduceTaskTransition(state,
                task.ownerId(), new StrategicTaskTransition(task.id(), StrategicTaskStatus.ACTIVE));
        state = io.farfrontier.palemirror.frontier.v3.process.ProductionProcess.reduceStarted(state, task.ownerId(), started);
        long due = 300L;
        while (state.productionJobs().get(started.job().id()).stationWork().orElseThrow().phase()
                == StationWorkState.Phase.DEPOT_PICKUP && due < 10_000L) {
            var job = state.productionJobs().get(started.job().id());
            state = BakeryTestClock.arrive(state, job, due);
            var step = io.farfrontier.palemirror.frontier.v3.process.ProductionProcess.planCompletion(state,
                    io.farfrontier.palemirror.frontier.v3.process.ProductionProcess.complete(job, due)).stream()
                    .map(io.farfrontier.palemirror.frontier.v3.api.ProposedEvent::payload)
                    .filter(BakeryColdStep.class::isInstance).map(BakeryColdStep.class::cast).findFirst().orElseThrow();
            state = io.farfrontier.palemirror.frontier.v3.process.ProductionProcess.reduceBakeryColdStep(state, task.ownerId(), step);
            due += 20L;
        }
        assertEquals(StationWorkState.Phase.STATION_LOAD, state.productionJobs().get(started.job().id()).stationWork().orElseThrow().phase());
        assertTrue(state.inventory().firstFreeSlot(depot).isPresent(), "input really left storage");
        assertTrue(state.firstFreeContainerSlot(depot).isEmpty(), "new output reservations cannot steal that space");
        assertTrue(state.firstFreeContainerSlotForOutput(depot, started.job().id()).isPresent(), "the owner may deliver into its own space");
        assertThrows(IllegalArgumentException.class, () -> ContainerInboundCapacity.incoming(
                List.of(new ContainerInboundCapacity.Demand(started.job().id(), depot, "minecraft:bread", 64)),
                depot, java.util.Optional.of(new SubjectId("job:foreign-output"))));
        var recovered = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state));
        assertEquals(Map.of("minecraft:bread", 64L), recovered.pendingContainerInbound(depot).quantities());
        var foreignDepot = FrontierWorldState.depotId(state.bootstrap().settlements().stream()
                .filter(home -> !home.id().equals(task.ownerId())).findFirst().orElseThrow().id());
        assertEquals(ContainerIncomingStock.empty(), recovered.pendingContainerInbound(foreignDepot));
        assertThrows(IllegalArgumentException.class, () -> ContainerStorageAdmission.inbound(recovered, foreignDepot,
                java.util.Optional.of(started.job().id())), "another receiver cannot complete this output");
        assertEquals(Map.of("minecraft:bread", 64L), recovered.pendingContainerInbound(depot).quantities());
        assertTrue(recovered.firstFreeContainerSlot(depot).isEmpty());
        assertTrue(recovered.firstFreeContainerSlotForOutput(depot, started.job().id()).isPresent());
    }
    @Test
    void activeHarvestReservationConsumesRealCapacityForOtherProducers() {
        FrontierWorldState state = ResourceSiteHarvestProcessTest.coldHarvestAfterSteps(125L, 0).state();
        ResourceSiteHarvestJob harvest = (ResourceSiteHarvestJob) state.resourceSites()
                .site(new SubjectId("site:1-wheat-field")).harvestJobs().values().stream().reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow();
        SubjectId depot = harvest.outputSlot().containerId();
        state = mixedWarehouse(state, depot);
        var available = state;
        assertTrue(available.canReceiveFungible(depot, "minecraft:bread", 64));
        int added = 0;
        while (state.firstFreeContainerSlot(depot).isPresent()) {
            int slot = state.firstFreeContainerSlot(depot).orElseThrow();
            state = state.withInventory(state.inventory().store(new ExactItemStack(
                    new SubjectId("item:reservation-capacity-" + added++), harvestOwner(state, depot),
                    "minecraft:stone", 1, new InventoryCustody.ContainerSlot(depot, slot))));
        }
        assertFalse(state.canReceiveFungible(depot, "minecraft:bread", 64));
        assertTrue(available.canReceiveFungible(depot, "minecraft:bread", 64), "a rejected draft must not poison earlier immutable advice");
        assertFalse(state.canReceiveFungible(depot, "minecraft:bread", 64), "returning to a full draft must not reuse another draft's admission");
        assertTrue(state.inventory().canReceiveFungible(depot, "minecraft:bread", 64),
                "the unreserved inventory alone still sees the last slot; the world must fence it");
        assertTrue(ReferenceContainerCustody.expectedFungibleSlot(state, depot, harvest.outputSlot().slot()).isEmpty());
    }

    @Test
    void bakeryStockUsesAnotherSlotWithoutStealingActiveHarvestOutput() {
        // Establish the grain warehouse before the ordinary harvest reserves its output slot.
        FrontierWorldState state = ResourceSiteHarvestProcessTest.coldHarvestAfterSteps(125L, 0, initial ->
                mixedWarehouse(initial, FrontierWorldState.depotId(initial.bootstrap().settlements().getFirst().id()))).state();
        ResourceSiteHarvestJob harvest = (ResourceSiteHarvestJob) state.resourceSites()
                .site(new SubjectId("site:1-wheat-field")).harvestJobs().values().stream().reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow();
        SubjectId depot = harvest.outputSlot().containerId();
        assertEquals(FrontierWorldState.depotId(state.bootstrap().settlements().getFirst().id()), depot);
        SubjectId accountId = ReferenceContainerCustody.scopeId(depot);
        SubjectId wheat = new SubjectId("lot:bootstrap-1-wheat");
        SubjectId firstBread = new SubjectId("lot:reservation-first-bread");
        SubjectId bakeryBread = new SubjectId("lot:reservation-bakery-bread");

        FungibleResourceLedger first = state.inventory().fungibleResources().transformCold(accountId,
                Map.of(wheat, 64), Map.of(), new ResourceLot(firstBread, harvestOwner(state, depot),
                        "minecraft:bread", 64, "test:prior-batch", List.of(wheat)));
        state = state.withInventory(state.inventory().withFungibleResources(first));
        assertTrue(state.canReceiveFungible(depot, "minecraft:bread", 64));

        // A second completed batch needs a second bread stack. The old packing algorithm
        // could occupy the field reservation despite ample free space.
        Map<SubjectId, ResourceLot> lots = new HashMap<>(first.lots());
        lots.put(bakeryBread, new ResourceLot(bakeryBread, harvestOwner(state, depot),
                "minecraft:bread", 64, "test:bakery-output", List.of()));
        Map<SubjectId, CustodyAccount> accounts = new HashMap<>(first.accounts());
        CustodyAccount prior = accounts.get(accountId);
        accounts.put(accountId, new CustodyAccount(accountId, prior.custody(),
                Map.of(firstBread, 64, bakeryBread, 64), prior.claimQuantities()));
        FrontierWorldState completed = state.withInventory(state.inventory().withFungibleResources(
                new FungibleResourceLedger(lots, first.claims(), accounts, first.bindings())));
        assertTrue(ReferenceContainerCustody.expectedFungibleSlot(completed, depot, harvest.outputSlot().slot()).isEmpty());
        assertEquals(128, java.util.stream.IntStream.range(0, completed.inventory().containers().get(depot).slotCount())
                .mapToObj(slot -> ReferenceContainerCustody.expectedFungibleSlot(completed, depot, slot))
                .flatMap(java.util.Optional::stream).filter(stack -> stack.itemKind().equals("minecraft:bread"))
                .mapToInt(ReferenceContainerCustody.ProjectedFungibleSlot::quantity).sum());
        assertFalse(completed.containerSlotAvailable(harvest.outputSlot()));
        assertThrows(IllegalArgumentException.class, () -> ReferenceContainerCustody.expectedFungibleSlot(completed, depot, -1));
        FrontierWorldState recovered = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(completed));
        assertEquals(ReferenceContainerCustody.canonicalFingerprint(completed, depot),
                ReferenceContainerCustody.canonicalFingerprint(recovered, depot));
    }

    private static SubjectId harvestOwner(FrontierWorldState state, SubjectId depot) {
        return state.inventory().containers().get(depot).ownerId();
    }
    /** A deliberate mixed-output capacity case, independent of default food placement. */
    private static FrontierWorldState mixedWarehouse(FrontierWorldState state, SubjectId container) {
        var record = state.inventory().containers().get(container);
        var prior = record.storage().orElseThrow();
        return new ResourceStoragePolicyChanged(container, prior, new ResourceStoragePolicy(
                prior.endpoint(), ResourceStorageFilter.all(), 101, prior.role())).apply(state, record.ownerId());
    }

}
