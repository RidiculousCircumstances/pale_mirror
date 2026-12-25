package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngines;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FungibleResourceLedgerTest {
    private static io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Output grain() {
        return new io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Output("minecraft:wheat", 1);
    }
    private static final SubjectId OWNER = new SubjectId("settlement:one");
    private static final SubjectId LOT = new SubjectId("lot:bread-genesis");
    private static final SubjectId DEPOT = new SubjectId("container:depot");
    private static final SubjectId DEPOT_ACCOUNT = new SubjectId("custody:depot");

    @Test void genericExtractionAccruesAnExactNonGrainBatchInColdAndObservedPocketWithoutChangingOwnership() {
        var output = new io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Output("minecraft:cobblestone", 2);
        var actor = new SubjectId("resident:miner");
        var account = new SubjectId("custody:miner");
        var lot = new ResourceLot(new SubjectId("lot:stone"), OWNER, output.itemKind(), 2, "extraction:stone", List.of());
        var cold = FungibleResourceLedger.empty().accrueColdActorExtractionPart(output, lot, account, actor);
        assertEquals(4, cold.accrueColdActorExtractionPart(output, lot.withQuantity(4), account, actor).lots().get(lot.id()).quantity());
        assertThrows(IllegalArgumentException.class, () -> cold.accrueColdActorExtractionPart(output, lot.withQuantity(3), account, actor));
        var address = new PhysicalStackAddress.ActorPocket(actor, UUID.randomUUID(), 0);
        var hot = FungibleResourceLedger.empty().accrueObservedActorExtractionPart(output, lot, account, actor, 7,
                new FungiblePhysicalObservation.Stack(address, output.itemKind(), 2));
        var next = hot.accrueObservedActorExtractionPart(output, lot.withQuantity(4), account, actor, 7,
                new FungiblePhysicalObservation.Stack(address, output.itemKind(), 4));
        assertEquals(OWNER, next.lots().get(lot.id()).economicOwnerId());
        assertEquals(Map.of(lot.id(), 4), next.accounts().get(account).lotQuantities());
        assertThrows(IllegalArgumentException.class, () -> hot.accrueObservedActorExtractionPart(output, lot.withQuantity(4), account, actor, 8,
                new FungiblePhysicalObservation.Stack(address, output.itemKind(), 4)));
    }

    @Test
    void coldMaterialOrderRetainsClaimThroughSourceHandAndDeclaredInput() {
        SubjectId worker = new SubjectId("resident:baker");
        SubjectId job = new SubjectId("job:bakery-one");
        SubjectId actorAccount = new SubjectId("custody:bakery-worker");
        SubjectId station = new SubjectId("container:bakery-station");
        SubjectId stationAccount = new SubjectId("custody:bakery-station");
        ProductionStationSpec machine = new ProductionStationSpec(new SubjectId("station:bakery-one"),
                new SubjectId("structure:bakery-one"), station, ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING,
                new ProductionStationSpec.WorkplaceId("work"), SurfaceAnchor.at(2, 64, 2), SurfaceAnchor.at(3, 64, 2), FacilityFacing.WEST, 0, 1, 2);
        SubjectId wheatId = new SubjectId("lot:bakery-wheat");
        SubjectId claimId = new SubjectId("claim:bakery-wheat");
        SubjectId breadId = new SubjectId("lot:bakery-bread");
        ResourceLot wheat = new ResourceLot(wheatId, OWNER, "minecraft:wheat", 64, "harvest:one", List.of());
        FungibleResourceLedger reserved = FungibleResourceLedger.empty().issue(wheat,
                new CustodyAccount(DEPOT_ACCOUNT, new ResourceCustody.Container(DEPOT), Map.of(wheatId, 64), Map.of()))
                .reserve(new ClaimAllocation(claimId, job, OWNER, "minecraft:wheat", 64,
                        Map.of(wheatId, 64), ClaimPurpose.PRODUCTION_WORK), DEPOT_ACCOUNT);
        InventoryCustody.ContainerSlot slot = new InventoryCustody.ContainerSlot(DEPOT, 0);
        ActorContainerItemOrder take = new ActorContainerItemOrder(job, worker, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(DEPOT_ACCOUNT, new ResourceCustody.Container(DEPOT),
                        actorAccount, new ResourceCustody.Actor(worker), Optional.of(claimId), "minecraft:wheat",
                        Map.of(wheatId, 64)), new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(DEPOT),
                SurfaceAnchor.at(1, 64, 1), ActorContainerItemOrder.Hand.MAIN, 0, 1);
        FungibleResourceLedger carried = reserved.transferActorOrderCold(take);
        assertEquals(Map.of(wheatId, 64), carried.accounts().get(actorAccount).lotQuantities());
        assertEquals(Map.of(claimId, 64), carried.accounts().get(actorAccount).claimQuantities());
        assertEquals(false, carried.accounts().containsKey(DEPOT_ACCOUNT));
        ActorContainerItemOrder load = new ActorContainerItemOrder(job, worker, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(actorAccount, new ResourceCustody.Actor(worker),
                        stationAccount, machine.custody(ActorContainerItemOrder.StationPort.INPUT), Optional.of(claimId), "minecraft:wheat",
                        Map.of(wheatId, 64)), new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(machine, ActorContainerItemOrder.StationPort.INPUT),
                SurfaceAnchor.at(2, 64, 2), ActorContainerItemOrder.Hand.MAIN, 1, 1);
        FungibleResourceLedger loaded = carried.transferActorOrderCold(load);
        assertEquals(false, loaded.accounts().containsKey(actorAccount));
        assertEquals(Map.of(wheatId, 64), loaded.accounts().get(stationAccount).lotQuantities());
        assertThrows(IllegalArgumentException.class, () -> reserved.transferActorOrderCold(new ActorContainerItemOrder(
                new SubjectId("job:foreign"), worker, ActorContainerItemOrder.Direction.TAKE, take.portion(), take.containerEndpoint(),
                take.station(), take.actorSlot(), take.goalOrdinal(), take.goalRevision())));
        assertThrows(IllegalArgumentException.class, () -> loaded.transferActorOrderCold(load),
                "a settled material trip cannot spend the actor input twice");
    }

    @Test void observedMachineTransferPreservesOtherPortsButRejectsAWrongTransferPort() {
        var worker = new SubjectId("resident:port-carrier"); var job = new SubjectId("job:port-supply");
        var handAccount = new SubjectId("custody:port-hand"); var stationAccount = new SubjectId("custody:port-machine");
        var container = new SubjectId("container:port-machine");
        var machine = new ProductionStationSpec(new SubjectId("station:port-machine"), new SubjectId("structure:port-machine"),
                container, ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING,
                new ProductionStationSpec.WorkplaceId("work"), SurfaceAnchor.at(2, 64, 2), SurfaceAnchor.at(3, 64, 2), FacilityFacing.WEST, 0, 1, 2);
        var wheat = new ResourceLot(new SubjectId("lot:port-wheat"), OWNER, "minecraft:wheat", 3, "fixture:wheat", List.of());
        var coal = new ResourceLot(new SubjectId("lot:port-coal"), OWNER, "minecraft:coal", 3, "fixture:coal", List.of());
        var claim = new SubjectId("claim:port-wheat");
        var hand = new PhysicalStackAddress.ActorHand(worker, uuid(6), ActorContainerItemOrder.Hand.MAIN);
        var input = new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(container, machine.singleInputSlot()));
        var fuel = new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(container, machine.fuelSlot().orElseThrow()));
        var output = new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(container, machine.outputSlot()));
        var ledger = FungibleResourceLedger.empty()
                .issue(wheat, new CustodyAccount(stationAccount, machine.custody(ActorContainerItemOrder.StationPort.INPUT), Map.of(wheat.id(), 3), Map.of()))
                .issue(coal, new CustodyAccount(handAccount, new ResourceCustody.Actor(worker), Map.of(coal.id(), 3), Map.of()))
                .reserve(new ClaimAllocation(claim, job, OWNER, wheat.itemKind(), 3, Map.of(wheat.id(), 3),
                        ClaimPurpose.STATION_PROCESSING), stationAccount);
        ledger = ledger.rebind(stationAccount, 4, FungiblePhysicalObservation.bind(ledger, stationAccount, 4,
                List.of(new FungiblePhysicalObservation.Stack(input, wheat.itemKind(), 3))));
        ledger = ledger.rebind(handAccount, 7, FungiblePhysicalObservation.bind(ledger, handAccount, 7,
                List.of(new FungiblePhysicalObservation.Stack(hand, coal.itemKind(), 3))));
        var fuelAccount = ContainerResourceAccounts.id(machine.custody(ActorContainerItemOrder.StationPort.FUEL));
        var supply = new ActorContainerItemOrder(job, worker, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(handAccount, new ResourceCustody.Actor(worker), fuelAccount,
                        machine.custody(ActorContainerItemOrder.StationPort.FUEL), Optional.empty(), coal.itemKind(), Map.of(coal.id(), 3)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(machine, ActorContainerItemOrder.StationPort.FUEL),
                machine.workerStation(), ActorContainerItemOrder.Hand.MAIN, 0, 1);
        var before = ledger;
        var wheatStack = new FungiblePhysicalObservation.Stack(input, wheat.itemKind(), 3);
        assertThrows(IllegalArgumentException.class, () -> before.transferActorOrderObservedStacks(supply, 7, 4, List.of(),
                List.of(wheatStack, new FungiblePhysicalObservation.Stack(output, coal.itemKind(), 3))));
        assertThrows(IllegalArgumentException.class, () -> before.transferActorOrderObservedStacks(supply, 7, 4, List.of(),
                List.of(wheatStack, new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(
                        new InventoryCustody.ContainerSlot(container, 9)), coal.itemKind(), 3))));
        var supplied = ledger.transferActorOrderObservedStacks(supply, 7, 4, List.of(),
                List.of(new FungiblePhysicalObservation.Stack(fuel, coal.itemKind(), 3)));
        assertEquals(Map.of(wheat.id(), 3), supplied.accounts().get(stationAccount).lotQuantities());
        assertEquals(Map.of(claim, 3), supplied.accounts().get(stationAccount).claimQuantities());
        assertEquals(Map.of(coal.id(), 3), supplied.accounts().get(fuelAccount).lotQuantities());
        assertEquals(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(container, machine.singleInputSlot())),
                supplied.bindings().values().stream().filter(value -> value.accountId().equals(stationAccount)).findFirst().orElseThrow().address());
    }

    @Test
    void bakerObservedOrderFencesSourceAndHandEpochs() {
        SubjectId worker = new SubjectId("resident:hot-baker");
        SubjectId job = new SubjectId("job:hot-bakery");
        SubjectId actorAccount = new SubjectId("custody:hot-baker");
        SubjectId station = new SubjectId("container:hot-bakery-station");
        SubjectId stationAccount = new SubjectId("custody:hot-bakery-station");
        ProductionStationSpec machine = new ProductionStationSpec(new SubjectId("station:hot-bakery"),
                new SubjectId("structure:hot-bakery"), station, ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING,
                new ProductionStationSpec.WorkplaceId("work"), SurfaceAnchor.at(2, 64, 2), SurfaceAnchor.at(3, 64, 2), FacilityFacing.WEST, 0, 1, 2);
        SubjectId wheatId = new SubjectId("lot:hot-bakery-wheat");
        SubjectId claimId = new SubjectId("claim:hot-bakery-wheat");
        ResourceLot wheat = new ResourceLot(wheatId, OWNER, "minecraft:wheat", 64, "harvest:hot", List.of());
        FungibleResourceLedger cold = FungibleResourceLedger.empty().issue(wheat,
                new CustodyAccount(DEPOT_ACCOUNT, new ResourceCustody.Container(DEPOT), Map.of(wheatId, 64), Map.of()))
                .reserve(new ClaimAllocation(claimId, job, OWNER, "minecraft:wheat", 64,
                        Map.of(wheatId, 64), ClaimPurpose.PRODUCTION_WORK), DEPOT_ACCOUNT);
        InventoryCustody.ContainerSlot slot = new InventoryCustody.ContainerSlot(DEPOT, 0);
        FungibleResourceLedger hot = cold.rebind(DEPOT_ACCOUNT, 7,
                FungiblePhysicalObservation.bind(cold, DEPOT_ACCOUNT, 7, List.of(
                        new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(slot), "minecraft:wheat", 64))));
        ActorContainerItemOrder take = new ActorContainerItemOrder(job, worker, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(DEPOT_ACCOUNT, new ResourceCustody.Container(DEPOT),
                        actorAccount, new ResourceCustody.Actor(worker), Optional.of(claimId), "minecraft:wheat",
                        Map.of(wheatId, 64)), new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(DEPOT),
                SurfaceAnchor.at(1, 64, 1), ActorContainerItemOrder.Hand.MAIN, 0, 1);
        PhysicalStackAddress.ActorHand hand = new PhysicalStackAddress.ActorHand(worker, uuid(6), ActorContainerItemOrder.Hand.MAIN);
        PhysicalStackBinding handWheat = new PhysicalStackBinding(new SubjectId("binding:hot-baker-wheat"), actorAccount,
                hand, 3, "minecraft:wheat", Map.of(wheatId, 64), Map.of(claimId, 64));
        assertThrows(IllegalArgumentException.class, () -> hot.transferActorOrderObserved(take, 8, 3, List.of(), List.of(handWheat)));
        FungibleResourceLedger carried = hot.transferActorOrderObserved(take, 7, 3, List.of(), List.of(handWheat));
        assertEquals(hand, carried.bindings().get(handWheat.id()).address());
        assertEquals(false, carried.accounts().containsKey(DEPOT_ACCOUNT));
        assertThrows(IllegalArgumentException.class, () -> carried.transferActorOrderObserved(take, 7, 3,
                List.of(), List.of(handWheat)), "the same source may not be picked up twice");
        ActorContainerItemOrder load = new ActorContainerItemOrder(job, worker, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(actorAccount, new ResourceCustody.Actor(worker),
                        stationAccount, machine.custody(ActorContainerItemOrder.StationPort.INPUT), Optional.of(claimId), "minecraft:wheat",
                        Map.of(wheatId, 64)), new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(machine, ActorContainerItemOrder.StationPort.INPUT),
                SurfaceAnchor.at(2, 64, 2), ActorContainerItemOrder.Hand.MAIN, 1, 1);
        InventoryCustody.ContainerSlot stationSlot = new InventoryCustody.ContainerSlot(station, 0);
        PhysicalStackBinding stationWheat = new PhysicalStackBinding(new SubjectId("binding:station-wheat"), stationAccount,
                new PhysicalStackAddress.ContainerSlot(stationSlot), 4, "minecraft:wheat", Map.of(wheatId, 64), Map.of(claimId, 64));
        FungibleResourceLedger loaded = carried.transferActorOrderObserved(load, 3, 4, List.of(), List.of(stationWheat));
        assertEquals(false, loaded.accounts().containsKey(actorAccount));
        assertEquals(machine.custody(ActorContainerItemOrder.StationPort.INPUT), loaded.accounts().get(stationAccount).custody());
        assertEquals(Map.of(claimId, 64), loaded.accounts().get(stationAccount).claimQuantities());
        assertThrows(IllegalArgumentException.class, () -> carried.transferActorOrderObserved(load, 8, 4, List.of(), List.of(stationWheat)),
                "a stale actor-hand epoch cannot authorize the input deposit");
    }

    @Test
    void coldActorHarvestAccruesOneObservedUnitIntoOneRetainedPart() {
        SubjectId farmer = new SubjectId("resident:field-worker");
        SubjectId account = new SubjectId("custody:field-worker-harvest");
        ResourceLot first = new ResourceLot(new SubjectId("lot:field-part"), OWNER,
                "minecraft:wheat", 1, "field:one:epoch-1:part-0", List.of());
        FungibleResourceLedger one = FungibleResourceLedger.empty()
                .accrueColdActorExtractionPart(grain(), first, account, farmer);
        ResourceLot second = first.withQuantity(2);
        FungibleResourceLedger two = one.accrueColdActorExtractionPart(grain(), second, account, farmer);
        assertEquals(2, two.totalQuantity(OWNER, "minecraft:wheat"));
        assertEquals(Map.of(first.id(), 2), two.accounts().get(account).lotQuantities());
        assertThrows(IllegalArgumentException.class, () -> one.accrueColdActorExtractionPart(grain(), first, account, farmer),
                "replaying one cell cannot credit the same unit again");
        assertThrows(IllegalArgumentException.class, () -> one.accrueColdActorExtractionPart(grain(), first.withQuantity(3), account, farmer),
                "a missing cell receipt cannot jump the held amount");
        assertThrows(IllegalArgumentException.class, () -> one.accrueColdActorExtractionPart(grain(),
                new ResourceLot(first.id(), OWNER, first.itemKind(), 2, "field:forged-source", List.of()), account, farmer));
        assertThrows(IllegalArgumentException.class, () -> one.accrueColdActorExtractionPart(grain(), second, account,
                new SubjectId("resident:other-farmer")));
        var independent = one.accrueColdActorExtractionPart(grain(),
                new ResourceLot(new SubjectId("lot:another-field-part"), OWNER, "minecraft:wheat", 1,
                        "field:one:epoch-1:part-1", List.of()), new SubjectId("custody:second-harvest"), farmer);
        assertEquals(2, ActorCarriedResources.accounts(independent, farmer).size(),
                "custody is personal; exclusivity of a field job belongs to its work owner, not the whole inventory");
        var grown = independent.accrueColdActorExtractionPart(grain(), second, account, farmer);
        assertEquals(3, grown.totalQuantity(OWNER, "minecraft:wheat"));
        assertEquals(grown, new FungibleResourceLedger(grown.lots(), grown.claims(), grown.accounts(), grown.bindings()),
                "a local accrual must pass the complete ingress conservation audit with unrelated custody retained");
        assertEquals(2, independent.totalQuantity(OWNER, "minecraft:wheat"), "the predecessor remains unchanged");
        assertEquals(grown, ImmutableInvariantCheck.full(() -> independent.accrueColdActorExtractionPart(grain(), second, account, farmer)));
    }

    @Test
    void hotActorHarvestRequiresTheSameObservedHandAndAuthorityEpochForEveryUnit() {
        SubjectId farmer = new SubjectId("resident:hot-field-worker");
        SubjectId account = new SubjectId("custody:hot-field-worker-harvest");
        ResourceLot first = new ResourceLot(new SubjectId("lot:hot-field-part"), OWNER,
                "minecraft:wheat", 1, "field:hot:epoch-1:part-0", List.of());
        PhysicalStackAddress.ActorHand hand = new PhysicalStackAddress.ActorHand(farmer, uuid(7));
        FungiblePhysicalObservation.Stack observedOne = new FungiblePhysicalObservation.Stack(hand, "minecraft:wheat", 1);
        FungibleResourceLedger one = FungibleResourceLedger.empty().accrueObservedActorExtractionPart(grain(),
                first, account, farmer, 4L, observedOne);
        ResourceLot second = first.withQuantity(2);
        assertThrows(IllegalArgumentException.class, () -> one.accrueColdActorExtractionPart(grain(), second, account, farmer),
                "local COLD accounting cannot bypass a live physical hand binding");
        FungiblePhysicalObservation.Stack observedTwo = new FungiblePhysicalObservation.Stack(hand, "minecraft:wheat", 2);
        FungibleResourceLedger two = one.accrueObservedActorExtractionPart(grain(), second, account, farmer, 4L, observedTwo);
        assertEquals(2, two.totalQuantity(OWNER, "minecraft:wheat"));
        assertEquals(hand, two.bindings().values().iterator().next().address());
        assertThrows(IllegalArgumentException.class, () -> one.accrueObservedActorExtractionPart(grain(),
                first, account, farmer, 4L, observedOne), "one observed cell must not be credited twice");
        assertThrows(IllegalArgumentException.class, () -> one.accrueObservedActorExtractionPart(grain(),
                second, account, farmer, 5L, observedTwo), "a stale or invented authority epoch cannot add wheat");
        assertThrows(IllegalArgumentException.class, () -> one.accrueObservedActorExtractionPart(grain(),
                second, account, farmer, 4L, new FungiblePhysicalObservation.Stack(
                        new PhysicalStackAddress.ActorHand(farmer, uuid(8)), "minecraft:wheat", 2)),
                "a different body requires an explicit handoff, not a crop receipt");
        assertThrows(IllegalArgumentException.class, () -> one.accrueObservedActorExtractionPart(grain(),
                second, account, farmer, 4L, new FungiblePhysicalObservation.Stack(
                        new PhysicalStackAddress.PlayerSlot(uuid(7), 0), "minecraft:wheat", 2)));
    }

    @Test void observedHarvestRetainsItsPocketAfterPhysicalBindingIsReleased() {
        var farmer = new SubjectId("resident:pocket-worker"); var account = new SubjectId("custody:pocket-harvest");
        var first = new ResourceLot(new SubjectId("lot:pocket-harvest"), OWNER, "minecraft:wheat", 1, "field:pocket:part-0", List.of());
        var pocket = new ActorItemSlot.Pocket(0);
        var address = new PhysicalStackAddress.ActorPocket(farmer, uuid(9), pocket.index());
        var hot = FungibleResourceLedger.empty().accrueObservedActorExtractionPart(grain(), first, account, farmer, 4,
                new FungiblePhysicalObservation.Stack(address, "minecraft:wheat", 1));
        assertEquals(java.util.Optional.of(pocket), hot.accounts().get(account).actorPresentation());
        var detached = hot.releaseBindings(account, 4);
        var cold = detached.accrueColdActorExtractionPart(grain(), first.withQuantity(2), account, farmer, java.util.Optional.of(pocket));
        assertEquals(2, cold.totalQuantity(OWNER, "minecraft:wheat"));
        assertEquals(java.util.Optional.of(pocket), cold.accounts().get(account).actorPresentation());
        var third = first.withQuantity(3);
        assertTrue(cold.observedExtractionPredecessor(grain(), third, account, farmer, 5, address).isEmpty());
        var observed = new FungiblePhysicalObservation.Stack(address, "minecraft:wheat", 2);
        var rebound = cold.rebind(account, 5, FungiblePhysicalObservation.bind(cold, account, 5, List.of(observed)));
        assertTrue(rebound.observedExtractionPredecessor(grain(), third, account, farmer, 4, address).isEmpty());
        assertTrue(rebound.observedExtractionPredecessor(grain(), third, account, farmer, 5, address).isPresent());
        assertEquals(3, rebound.accrueObservedActorExtractionPart(grain(), third, account, farmer, 5,
                new FungiblePhysicalObservation.Stack(address, "minecraft:wheat", 3)).totalQuantity(OWNER, "minecraft:wheat"));
        assertThrows(IllegalArgumentException.class, () -> detached.accrueColdActorExtractionPart(grain(), first.withQuantity(2), account, farmer,
                java.util.Optional.of(new ActorItemSlot.Hand(ActorContainerItemOrder.Hand.MAIN))), "harvest must not replace the worker's tool in the main hand");
    }

    @Test
    void physicalAddressMustBelongToTheExactCustodyOwner() {
        FungibleResourceLedger depot = issue(10);
        assertThrows(IllegalArgumentException.class, () -> depot.rebind(DEPOT_ACCOUNT, 1L, List.of(
                binding("binding:foreign-depot", 1L, 10,
                        new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(
                                new SubjectId("container:other-depot"), 0))))));
        assertThrows(IllegalArgumentException.class, () -> depot.rebind(DEPOT_ACCOUNT, 1L, List.of(
                binding("binding:depot-as-player", 1L, 10, new PhysicalStackAddress.PlayerSlot(uuid(9), 0)))));

        SubjectId playerId = new SubjectId("custody:player-owner");
        CustodyAccount player = new CustodyAccount(playerId, new ResourceCustody.Player(uuid(4)),
                Map.of(LOT, 10), Map.of());
        FungibleResourceLedger held = depot.transferToNewAccount(DEPOT_ACCOUNT, player);
        assertThrows(IllegalArgumentException.class, () -> held.rebind(playerId, 1L, List.of(
                new PhysicalStackBinding(new SubjectId("binding:wrong-player"), playerId,
                        new PhysicalStackAddress.PlayerSlot(uuid(5), 0), 1L, "minecraft:bread",
                        Map.of(LOT, 10), Map.of()))));

        SubjectId carrierAccountId = new SubjectId("custody:world-owner");
        CustodyAccount carrier = new CustodyAccount(carrierAccountId, new ResourceCustody.WorldCarrier(uuid(7)),
                Map.of(LOT, 10), Map.of());
        FungibleResourceLedger worldHeld = depot.transferToNewAccount(DEPOT_ACCOUNT, carrier);
        assertEquals(1, worldHeld.rebind(carrierAccountId, 1L, List.of(new PhysicalStackBinding(
                new SubjectId("binding:world-owner"), carrierAccountId,
                new PhysicalStackAddress.WorldEntity(uuid(7)), 1L, "minecraft:bread",
                Map.of(LOT, 10), Map.of()))).bindings().size());
        assertThrows(IllegalArgumentException.class, () -> worldHeld.rebind(carrierAccountId, 1L, List.of(
                new PhysicalStackBinding(new SubjectId("binding:wrong-world-owner"), carrierAccountId,
                        new PhysicalStackAddress.WorldEntity(uuid(8)), 1L, "minecraft:bread",
                        Map.of(LOT, 10), Map.of()))));
    }

    @Test
    void splitPartialMoveAndMergePreserveOneExactFungibleTotalWithoutStackIdentity() {
        FungibleResourceLedger issued = issue(10);
        ResourceLot child = new ResourceLot(new SubjectId("lot:bread-child"), OWNER, "minecraft:bread", 4, "bootstrap", List.of(LOT));
        FungibleResourceLedger split = issued.split(DEPOT_ACCOUNT, LOT, child, 4);
        CustodyAccount player = new CustodyAccount(new SubjectId("custody:player"), new ResourceCustody.Player(uuid(2)),
                Map.of(child.id(), 4), Map.of());
        FungibleResourceLedger moved = split.transferToNewAccount(DEPOT_ACCOUNT, player);

        assertEquals(10, moved.totalQuantity(OWNER, "minecraft:bread"));
        assertEquals(6, moved.accounts().get(DEPOT_ACCOUNT).lotQuantities().get(LOT));
        assertEquals(4, moved.accounts().get(player.id()).lotQuantities().get(child.id()));

        ResourceLot merged = new ResourceLot(new SubjectId("lot:bread-merged"), OWNER, "minecraft:bread", 10, "bootstrap", List.of(LOT, child.id()));
        FungibleResourceLedger returned = moved.transfer(player.id(), DEPOT_ACCOUNT, Map.of(child.id(), 4), Map.of()).merge(DEPOT_ACCOUNT, LOT, child.id(), merged);
        assertEquals(10, returned.totalQuantity(OWNER, "minecraft:bread"));
        assertEquals(Map.of(merged.id(), 10), returned.accounts().get(DEPOT_ACCOUNT).lotQuantities());
    }

    @Test
    void reservedPortionMovesExactlyAndCannotBeDoubleAllocatedOrOverConsumed() {
        var source = issue(10);
        assertEquals(10, source.unclaimedQuantity(DEPOT_ACCOUNT, OWNER, "minecraft:bread"));
        var reclassified = new FungibleResourceLedger(Map.of(LOT, new ResourceLot(LOT, OWNER,
                "minecraft:wheat", 10, "test:reclassification", List.of())), source.claims(), source.accounts(), source.bindings());
        assertEquals(0, reclassified.unclaimedQuantity(DEPOT_ACCOUNT, OWNER, "minecraft:bread"));
        assertEquals(10, reclassified.unclaimedQuantity(DEPOT_ACCOUNT, OWNER, "minecraft:wheat"));
        assertEquals(10, source.unclaimedQuantity(DEPOT_ACCOUNT, OWNER, "minecraft:bread"),
                "unchanged custody rows cannot conceal changed lot metadata or corrupt an earlier image");
        FungibleResourceLedger reserved = source.reserve(new ClaimAllocation(new SubjectId("claim:provision"), new SubjectId("process:provision"), OWNER,
                "minecraft:bread", 4, Map.of(), ClaimPurpose.EXTERNAL_RESERVATION), DEPOT_ACCOUNT);
        assertEquals(6, reserved.unclaimedQuantity(DEPOT_ACCOUNT, OWNER, "minecraft:bread"));
        assertEquals(10, source.unclaimedQuantity(DEPOT_ACCOUNT, OWNER, "minecraft:bread"), "immutable predecessor remains exact");
        CustodyAccount player = new CustodyAccount(new SubjectId("custody:player"), new ResourceCustody.Player(uuid(3)), Map.of(LOT, 4),
                Map.of(new SubjectId("claim:provision"), 4));
        FungibleResourceLedger stolen = reserved.transferToNewAccount(DEPOT_ACCOUNT, player);
        assertEquals(6, stolen.unclaimedQuantity(DEPOT_ACCOUNT, OWNER, "minecraft:bread"));
        assertEquals(0, stolen.unclaimedQuantity(player.id(), OWNER, "minecraft:bread"), "claimed stock is never spare food");
        assertEquals(0, stolen.unclaimedQuantity(DEPOT_ACCOUNT, OWNER, "minecraft:wheat"));
        assertEquals(0, stolen.unclaimedQuantity(DEPOT_ACCOUNT, new SubjectId("settlement:foreign"), "minecraft:bread"));
        assertThrows(IllegalArgumentException.class, () ->
                stolen.unclaimedQuantity(new SubjectId("custody:missing"), OWNER, "minecraft:bread"));

        assertEquals(10, stolen.totalQuantity(OWNER, "minecraft:bread"));
        assertEquals(4, stolen.accounts().get(player.id()).claimQuantities().get(new SubjectId("claim:provision")));
        assertThrows(IllegalArgumentException.class, () -> reserved.reserve(new ClaimAllocation(new SubjectId("claim:duplicate"), new SubjectId("process:other"), OWNER,
                "minecraft:bread", 8, Map.of(), ClaimPurpose.EXTERNAL_RESERVATION), DEPOT_ACCOUNT));
        assertThrows(IllegalArgumentException.class, () -> stolen.destroy(player.id(), Map.of(LOT, 5), Map.of(new SubjectId("claim:provision"), 4)));
    }

    @Test
    void partialColdRecipeConsumesOnlyItsReservedInputPortionBeforeItCreatesOutput() {
        SubjectId claimId = new SubjectId("claim:bakery");
        FungibleResourceLedger reserved = issue(10).reserve(new ClaimAllocation(claimId, new SubjectId("process:bakery"), OWNER,
                "minecraft:bread", 4, Map.of(), ClaimPurpose.EXTERNAL_RESERVATION), DEPOT_ACCOUNT);
        ResourceLot output = new ResourceLot(new SubjectId("lot:toast"), OWNER, "minecraft:toast", 4, "recipe:toast", List.of(LOT));

        FungibleResourceLedger transformed = reserved.transformCold(DEPOT_ACCOUNT, Map.of(LOT, 4), Map.of(claimId, 4), output);

        assertEquals(Map.of(LOT, 6, output.id(), 4), transformed.accounts().get(DEPOT_ACCOUNT).lotQuantities());
        assertEquals(6, transformed.totalQuantity(OWNER, "minecraft:bread"));
        assertEquals(4, transformed.totalQuantity(OWNER, "minecraft:toast"));
        assertThrows(IllegalArgumentException.class, () -> reserved.transformCold(DEPOT_ACCOUNT, Map.of(LOT, 3), Map.of(claimId, 4), output));
        assertThrows(IllegalStateException.class, () -> issue(10).rebind(DEPOT_ACCOUNT, 3L, List.of(binding("binding:recipe", 3L, 10,
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 0))))).transformCold(DEPOT_ACCOUNT,
                Map.of(LOT, 4), Map.of(), output));
    }

    @Test
    void coldRecipeCanConsumeTwoDistinctProvenanceLotsUnderOneClaim() {
        SubjectId first = new SubjectId("lot:wheat-field-one");
        SubjectId second = new SubjectId("lot:wheat-field-two");
        SubjectId claimId = new SubjectId("claim:bread-from-two-fields");
        ResourceLot firstLot = new ResourceLot(first, OWNER, "minecraft:wheat", 32, "harvest:field-one", List.of());
        ResourceLot secondLot = new ResourceLot(second, OWNER, "minecraft:wheat", 32, "harvest:field-two", List.of());
        FungibleResourceLedger source = new FungibleResourceLedger(Map.of(first, firstLot, second, secondLot), Map.of(),
                Map.of(DEPOT_ACCOUNT, new CustodyAccount(DEPOT_ACCOUNT, new ResourceCustody.Container(DEPOT),
                        Map.of(first, 32, second, 32), Map.of())), Map.of());
        ClaimAllocation claim = new ClaimAllocation(claimId, new SubjectId("job:two-field-bread"), OWNER, "minecraft:wheat", 64,
                Map.of(), ClaimPurpose.EXTERNAL_RESERVATION);
        FungibleResourceLedger reserved = source.reserve(claim, DEPOT_ACCOUNT);
        ResourceLot output = new ResourceLot(new SubjectId("lot:two-field-bread"), OWNER, "minecraft:bread", 64,
                "recipe:bread", List.of(first, second));

        FungibleResourceLedger transformed = reserved.transformCold(DEPOT_ACCOUNT,
                Map.of(first, 32, second, 32), Map.of(claimId, 64), output);

        assertEquals(Map.of(output.id(), output), transformed.lots());
        assertEquals(Map.of(output.id(), 64), transformed.accounts().get(DEPOT_ACCOUNT).lotQuantities());
        assertEquals(Map.of(), transformed.claims());
        assertEquals(List.of(first, second), transformed.lots().get(output.id()).lineage());
        assertThrows(IllegalArgumentException.class, () -> reserved.transformCold(DEPOT_ACCOUNT,
                Map.of(first, 32), Map.of(claimId, 64), output));
    }

    @Test
    void pinnedRecipeClaimProtectsBothLotsFromAnotherConsumerAndBindsBothPhysicalStacks() {
        SubjectId first = new SubjectId("lot:two-source-first");
        SubjectId second = new SubjectId("lot:two-source-second");
        SubjectId pinId = new SubjectId("claim:two-source-recipe");
        Map<SubjectId, Integer> portions = Map.of(first, 32, second, 32);
        FungibleResourceLedger source = new FungibleResourceLedger(Map.of(
                first, new ResourceLot(first, OWNER, "minecraft:wheat", 32, "harvest:first", List.of()),
                second, new ResourceLot(second, OWNER, "minecraft:wheat", 32, "harvest:second", List.of())), Map.of(),
                Map.of(DEPOT_ACCOUNT, new CustodyAccount(DEPOT_ACCOUNT, new ResourceCustody.Container(DEPOT), portions, Map.of())), Map.of());
        ClaimAllocation pin = new ClaimAllocation(pinId, new SubjectId("job:two-source-recipe"), OWNER, "minecraft:wheat", 64,
                portions, ClaimPurpose.EXTERNAL_RESERVATION);
        var firstPin = new ClaimAllocation(new SubjectId("claim:first-pinned-half"), pin.claimantId(), OWNER,
                "minecraft:wheat", 32, Map.of(first, 32), ClaimPurpose.EXTERNAL_RESERVATION);
        var partial = source.reserve(firstPin, DEPOT_ACCOUNT);
        var fullyAudited = new FungibleResourceLedger(partial.lots(), partial.claims(), partial.accounts(), partial.bindings());
        assertEquals(fullyAudited, partial); assertEquals(fullyAudited.hashCode(), partial.hashCode());
        partial.validateComplete();
        assertThrows(IllegalArgumentException.class, () -> partial.reserve(new ClaimAllocation(new SubjectId("claim:overlap"),
                pin.claimantId(), OWNER, "minecraft:wheat", 1, Map.of(first, 1), ClaimPurpose.EXTERNAL_RESERVATION), DEPOT_ACCOUNT));
        assertThrows(IllegalArgumentException.class, () -> partial.reserve(firstPin, DEPOT_ACCOUNT));
        assertThrows(IllegalArgumentException.class, () -> source.reserve(new ClaimAllocation(new SubjectId("claim:foreign"),
                pin.claimantId(), new SubjectId("settlement:foreign"), "minecraft:wheat", 1,
                Map.of(first, 1), ClaimPurpose.EXTERNAL_RESERVATION), DEPOT_ACCOUNT));
        assertEquals(Map.of(), source.claims(), "reservation and failed successors leave the predecessor unchanged");
        FungibleResourceLedger cold = source.reserve(pin, DEPOT_ACCOUNT);
        assertEquals(portions, cold.claims().get(pinId).lotQuantities());
        assertThrows(IllegalArgumentException.class, () -> cold.destroy(DEPOT_ACCOUNT, Map.of(first, 1), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> cold.destroy(DEPOT_ACCOUNT, Map.of(first, 1), Map.of(pinId, 1)));
        assertThrows(IllegalArgumentException.class, () -> cold.reserve(new ClaimAllocation(new SubjectId("claim:other"),
                new SubjectId("work:other"), OWNER, "minecraft:wheat", 1, Map.of(), ClaimPurpose.EXTERNAL_RESERVATION), DEPOT_ACCOUNT));

        var stacks = List.of(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(
                        new InventoryCustody.ContainerSlot(DEPOT, 0)), "minecraft:wheat", 32),
                new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(
                        new InventoryCustody.ContainerSlot(DEPOT, 1)), "minecraft:wheat", 32));
        FungibleResourceLedger bound = source.rebind(DEPOT_ACCOUNT, 7L, FungiblePhysicalObservation.bind(source, DEPOT_ACCOUNT, 7L, stacks))
                .reserveBound(pin, DEPOT_ACCOUNT, 7L);
        assertEquals(2, bound.bindings().values().stream().filter(binding -> binding.claimQuantities().containsKey(pinId)).count());
        assertEquals(64, bound.bindings().values().stream().mapToInt(binding -> binding.claimQuantities().getOrDefault(pinId, 0)).sum());
        assertEquals(cold, bound.releaseBindings(DEPOT_ACCOUNT, 7L));
    }

    @Test
    void movingPinnedLotForfeitsItsClaimEvenWhenIndependentStackClaimColumnStayedBehind() {
        SubjectId unclaimed = new SubjectId("lot:a-unclaimed-wheat");
        SubjectId pinned = new SubjectId("lot:z-pinned-wheat");
        SubjectId claimId = new SubjectId("claim:pinned-work");
        var source = new FungibleResourceLedger(Map.of(
                unclaimed, new ResourceLot(unclaimed, OWNER, "minecraft:wheat", 32, "harvest:unclaimed", List.of()),
                pinned, new ResourceLot(pinned, OWNER, "minecraft:wheat", 32, "harvest:pinned", List.of())), Map.of(),
                Map.of(DEPOT_ACCOUNT, new CustodyAccount(DEPOT_ACCOUNT, new ResourceCustody.Container(DEPOT),
                        Map.of(unclaimed, 32, pinned, 32), Map.of())), Map.of());
        var claim = new ClaimAllocation(claimId, new SubjectId("job:pinned-work"), OWNER, "minecraft:wheat", 32,
                Map.of(pinned, 32), ClaimPurpose.EXTERNAL_RESERVATION);
        var reserved = source.reserve(claim, DEPOT_ACCOUNT);
        var binding = new PhysicalStackBinding(new SubjectId("binding:mixed-wheat"), DEPOT_ACCOUNT,
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 0)), 7L,
                "minecraft:wheat", Map.of(unclaimed, 32, pinned, 32), Map.of(claimId, 32));
        var hot = reserved.rebind(DEPOT_ACCOUNT, 7L, List.of(binding));
        UUID player = UUID.fromString("00000000-0000-0000-0000-000000000081");
        var observed = FungiblePhysicalHandoff.departToNew(hot, DEPOT_ACCOUNT, 7L, binding, 32,
                new SubjectId("custody:player-pinned-wheat"), new ResourceCustody.Player(player), 1L,
                new PhysicalStackAddress.PlayerSlot(player, 0));
        assertEquals(Map.of(pinned, 32), observed.lotQuantities());
        assertEquals(Map.of(), observed.claimQuantities(), "old independent claim split retained the column on the source stack");
        var forfeited = observed.forfeitAffectedClaims(hot);
        assertEquals(java.util.Set.of(claimId), forfeited.forfeitedClaimIds());
        var effective = forfeited.withoutForfeitedClaims();
        var released = hot.releaseClaims(forfeited.forfeitedClaimIds());
        var transferred = released.transferObservedToNewAccount(effective.sourceAccountId(), effective.destinationAccount(),
                effective.sourceEpoch(), effective.destinationEpoch(), effective.lotQuantities(), effective.claimQuantities(),
                effective.remainingSource(), effective.destinationBindings());
        assertEquals(32, transferred.accounts().get(effective.destinationAccount().id()).lotQuantities().get(pinned));
        assertEquals(Map.of(), transferred.claims());
    }

    @Test
    void observedLayoutAlignsPinnedClaimWithItsLotAndRepositionsOlderGenericClaim() {
        SubjectId first = new SubjectId("lot:a-field-wheat");
        SubjectId second = new SubjectId("lot:z-field-wheat");
        SubjectId genericId = new SubjectId("claim:a-generic-work");
        SubjectId pinnedId = new SubjectId("claim:z-pinned-work");
        var source = new FungibleResourceLedger(Map.of(
                first, new ResourceLot(first, OWNER, "minecraft:wheat", 32, "harvest:first", List.of()),
                second, new ResourceLot(second, OWNER, "minecraft:wheat", 32, "harvest:second", List.of())), Map.of(),
                Map.of(DEPOT_ACCOUNT, new CustodyAccount(DEPOT_ACCOUNT, new ResourceCustody.Container(DEPOT),
                        Map.of(first, 32, second, 32), Map.of())), Map.of());
        var stacks = List.of(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(
                        new InventoryCustody.ContainerSlot(DEPOT, 0)), "minecraft:wheat", 32),
                new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(
                        new InventoryCustody.ContainerSlot(DEPOT, 1)), "minecraft:wheat", 32));
        var generic = new ClaimAllocation(genericId, new SubjectId("work:generic"), OWNER, "minecraft:wheat", 32,
                Map.of(), ClaimPurpose.EXTERNAL_RESERVATION);
        var pinned = new ClaimAllocation(pinnedId, new SubjectId("work:pinned"), OWNER, "minecraft:wheat", 32,
                Map.of(first, 32), ClaimPurpose.EXTERNAL_RESERVATION);
        var hot = source.rebind(DEPOT_ACCOUNT, 7L, FungiblePhysicalObservation.bind(source, DEPOT_ACCOUNT, 7L, stacks))
                .reserveBound(generic, DEPOT_ACCOUNT, 7L).reserveBound(pinned, DEPOT_ACCOUNT, 7L);
        var firstStack = hot.bindings().values().stream().filter(binding -> binding.lotQuantities().containsKey(first)).findFirst().orElseThrow();
        var secondStack = hot.bindings().values().stream().filter(binding -> binding.lotQuantities().containsKey(second)).findFirst().orElseThrow();
        assertEquals(Map.of(pinnedId, 32), firstStack.claimQuantities());
        assertEquals(Map.of(genericId, 32), secondStack.claimQuantities());
        var rebound = hot.releaseBindings(DEPOT_ACCOUNT, 7L);
        var restored = rebound.rebind(DEPOT_ACCOUNT, 8L, FungiblePhysicalObservation.bind(rebound, DEPOT_ACCOUNT, 8L, stacks));
        assertEquals(Map.of(pinnedId, 32), restored.bindings().values().stream()
                .filter(binding -> binding.lotQuantities().containsKey(first)).findFirst().orElseThrow().claimQuantities());
    }

    @Test
    void transientPhysicalBindingsAcceptARealSplitButFenceStaleOrDuplicateStackEvidence() {
        FungibleResourceLedger issued = issue(10);
        PhysicalStackBinding first = binding("binding:one", 7L, 6, new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 0)));
        PhysicalStackBinding second = binding("binding:two", 7L, 4, new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 1)));
        FungibleResourceLedger split = issued.rebind(DEPOT_ACCOUNT, 7L, List.of(first, second));

        assertEquals(10, split.bindings().values().stream().mapToInt(PhysicalStackBinding::quantity).sum());
        assertThrows(IllegalStateException.class, () -> split.destroy(DEPOT_ACCOUNT, Map.of(LOT, 1), Map.of()),
                "an observer-free HOT hopper/container binding must fence concurrent COLD spending");
        assertThrows(IllegalArgumentException.class, () -> split.releaseBindings(DEPOT_ACCOUNT, 6L));
        FungibleResourceLedger released = split.releaseBindings(DEPOT_ACCOUNT, 7L);
        assertEquals(9, released.destroy(DEPOT_ACCOUNT, Map.of(LOT, 1), Map.of()).totalQuantity(OWNER, "minecraft:bread"));
        assertThrows(IllegalArgumentException.class, () -> split.rebind(DEPOT_ACCOUNT, 8L, List.of(first)));
        assertThrows(IllegalArgumentException.class, () -> issued.rebind(DEPOT_ACCOUNT, 7L, List.of(first,
                binding("binding:duplicate-address", 7L, 4, new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 0))))));
        assertThrows(IllegalArgumentException.class, () -> issued.rebind(DEPOT_ACCOUNT, 7L, List.of(binding("binding:over", 7L, 11,
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 0))))));
    }

    @Test
    void boundReservationExtendsTheCurrentLeaseLayoutWithoutOpeningColdCustody() {
        FungibleResourceLedger hot = issue(10).rebind(DEPOT_ACCOUNT, 7L, List.of(
                binding("binding:one", 7L, 6, new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 0))),
                binding("binding:two", 7L, 4, new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 1)))));
        ClaimAllocation claim = new ClaimAllocation(new SubjectId("claim:hot-production"), new SubjectId("job:production-hot"), OWNER,
                "minecraft:bread", 7, Map.of(), ClaimPurpose.EXTERNAL_RESERVATION);

        FungibleResourceLedger reserved = hot.reserveBound(claim, DEPOT_ACCOUNT, 7L);

        assertEquals(Map.of(claim.id(), 7), reserved.accounts().get(DEPOT_ACCOUNT).claimQuantities());
        assertEquals(7L, reserved.bindings().get(new SubjectId("binding:one")).authorityEpoch());
        assertEquals(Map.of(claim.id(), 6), reserved.bindings().get(new SubjectId("binding:one")).claimQuantities());
        assertEquals(Map.of(claim.id(), 1), reserved.bindings().get(new SubjectId("binding:two")).claimQuantities());
        assertThrows(IllegalStateException.class, () -> reserved.destroy(DEPOT_ACCOUNT, Map.of(LOT, 1), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> hot.reserveBound(claim, DEPOT_ACCOUNT, 6L));
        assertThrows(IllegalArgumentException.class, () -> hot.reserveBound(new ClaimAllocation(new SubjectId("claim:over-hot"),
                new SubjectId("job:over-hot"), OWNER, "minecraft:bread", 11, Map.of(), ClaimPurpose.EXTERNAL_RESERVATION), DEPOT_ACCOUNT, 7L));
    }

    @Test
    void boundReservationSkipsEarlierStacksOfAnotherKindOrEconomicOwner() {
        var wheat = new ResourceLot(new SubjectId("lot:wheat"), OWNER, "minecraft:wheat", 10, "bootstrap", List.of());
        var foreignBread = new ResourceLot(new SubjectId("lot:foreign-bread"), new SubjectId("settlement:other"), "minecraft:bread", 10, "bootstrap", List.of());
        var bread = new ResourceLot(LOT, OWNER, "minecraft:bread", 10, "bootstrap", List.of());
        var account = new CustodyAccount(DEPOT_ACCOUNT, new ResourceCustody.Container(DEPOT),
                Map.of(wheat.id(), 10, foreignBread.id(), 10, bread.id(), 10), Map.of());
        var cold = new FungibleResourceLedger(Map.of(wheat.id(), wheat, foreignBread.id(), foreignBread, bread.id(), bread),
                Map.of(), Map.of(account.id(), account), Map.of());
        var bindings = List.of(
                new PhysicalStackBinding(new SubjectId("binding:a-wheat"), account.id(), new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 0)),
                        7L, wheat.itemKind(), Map.of(wheat.id(), 10), Map.of(), ""),
                new PhysicalStackBinding(new SubjectId("binding:b-foreign"), account.id(), new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 1)),
                        7L, foreignBread.itemKind(), Map.of(foreignBread.id(), 10), Map.of(), ""),
                new PhysicalStackBinding(new SubjectId("binding:c-own"), account.id(), new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 2)),
                        7L, bread.itemKind(), Map.of(bread.id(), 10), Map.of(), ""));
        var hot = cold.rebind(account.id(), 7L, bindings);
        var claim = new ClaimAllocation(new SubjectId("claim:own-bread"), new SubjectId("job:own-bread"), OWNER, bread.itemKind(), 7,
                Map.of(), ClaimPurpose.EXTERNAL_RESERVATION);
        var reserved = hot.reserveBound(claim, account.id(), 7L);
        assertEquals(Map.of(), reserved.bindings().get(bindings.get(0).id()).claimQuantities());
        assertEquals(Map.of(), reserved.bindings().get(bindings.get(1).id()).claimQuantities());
        assertEquals(Map.of(claim.id(), 7), reserved.bindings().get(bindings.get(2).id()).claimQuantities());
        assertEquals(hot.lots(), reserved.lots());
    }

    @Test
    void hotVanillaSplitAndMergeRebindOneLotWithoutStackIdentityOrQuantityDrift() {
        FungibleResourceLedger issued = issue(10);
        List<FungiblePhysicalObservation.Stack> splitStacks = List.of(
                new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 0)), "minecraft:bread", 6),
                new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 1)), "minecraft:bread", 4));
        FungibleResourceLedger split = issued.rebind(DEPOT_ACCOUNT, 9L,
                FungiblePhysicalObservation.bind(issued, DEPOT_ACCOUNT, 9L, splitStacks));
        FungibleResourceLedger merged = split.rebind(DEPOT_ACCOUNT, 9L, FungiblePhysicalObservation.bind(split, DEPOT_ACCOUNT, 9L, List.of(
                new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 3)), "minecraft:bread", 10))));

        assertEquals(10, merged.totalQuantity(OWNER, "minecraft:bread"));
        assertEquals(1, merged.bindings().size());
        assertThrows(IllegalArgumentException.class, () -> FungiblePhysicalObservation.bind(issued, DEPOT_ACCOUNT, 9L, List.of(
                new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 0)), "minecraft:carrot", 10))));
    }

    @Test
    void observedPartialHandoffMovesOneBoundedPortionWithoutAnInterimColdSpendingWindow() {
        FungibleResourceLedger hot = issue(10).rebind(DEPOT_ACCOUNT, 4L, List.of(binding("binding:source", 4L, 10,
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 0)))));
        SubjectId playerAccountId = new SubjectId("custody:player-handoff");
        CustodyAccount player = new CustodyAccount(playerAccountId, new ResourceCustody.Player(uuid(4)), Map.of(LOT, 4), Map.of());
        PhysicalStackBinding remaining = binding("binding:source-remainder", 4L, 6,
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 0)));
        PhysicalStackBinding held = new PhysicalStackBinding(new SubjectId("binding:player-handoff"), playerAccountId,
                new PhysicalStackAddress.PlayerSlot(uuid(4), 0), 5L, "minecraft:bread", Map.of(LOT, 4), Map.of());

        FungibleResourceLedger moved = hot.transferObservedToNewAccount(DEPOT_ACCOUNT, player, 4L, 5L, Map.of(LOT, 4), Map.of(), List.of(remaining), List.of(held));
        assertEquals(Map.of(LOT, 6), moved.accounts().get(DEPOT_ACCOUNT).lotQuantities());
        assertEquals(Map.of(LOT, 4), moved.accounts().get(playerAccountId).lotQuantities());
        assertEquals(10, moved.totalQuantity(OWNER, "minecraft:bread"));
        assertThrows(IllegalArgumentException.class, () -> hot.transferObservedToNewAccount(DEPOT_ACCOUNT, player, 3L, 5L,
                Map.of(LOT, 4), Map.of(), List.of(remaining), List.of(held)));
    }

    @Test
    void observedHotDepartureCreatesColdCargoOnlyAfterItFencesTheSourceRemainder() {
        FungibleResourceLedger hot = issue(10).rebind(DEPOT_ACCOUNT, 4L, List.of(binding("binding:source", 4L, 10,
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 0)))));
        SubjectId cargoId = new SubjectId("cargo:hot-departure");
        SubjectId cargoAccountId = new SubjectId("custody:cargo-hot-departure");
        CustodyAccount cargo = new CustodyAccount(cargoAccountId, new ResourceCustody.Cargo(cargoId), Map.of(LOT, 4), Map.of());
        PhysicalStackBinding remainder = binding("binding:source-remainder", 4L, 6,
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 0)));

        FungibleResourceLedger moved = hot.transferObservedToColdNewAccount(DEPOT_ACCOUNT, cargo, 4L, Map.of(LOT, 4), Map.of(), List.of(remainder));

        assertEquals(Map.of(LOT, 6), moved.accounts().get(DEPOT_ACCOUNT).lotQuantities());
        assertEquals(Map.of(LOT, 4), moved.accounts().get(cargoAccountId).lotQuantities());
        assertEquals(10, moved.totalQuantity(OWNER, "minecraft:bread"));
        assertEquals(List.of(remainder), moved.bindings().values().stream().toList());
        assertThrows(IllegalArgumentException.class, () -> hot.transferObservedToColdNewAccount(DEPOT_ACCOUNT, cargo, 3L,
                Map.of(LOT, 4), Map.of(), List.of(remainder)));
    }

    @Test
    void observedHandoffIntoAnExistingContainerRetainsBothBalancesBehindOneFreshBinding() {
        SubjectId sourceLotId = new SubjectId("lot:player-bread");
        SubjectId destinationLotId = new SubjectId("lot:depot-bread");
        SubjectId sourceAccountId = new SubjectId("custody:player-source");
        SubjectId destinationAccountId = new SubjectId("custody:depot-existing");
        SubjectId destinationContainer = new SubjectId("container:depot-existing");
        CustodyAccount source = new CustodyAccount(sourceAccountId, new ResourceCustody.Player(uuid(5)), Map.of(sourceLotId, 4), Map.of());
        CustodyAccount destination = new CustodyAccount(destinationAccountId, new ResourceCustody.Container(destinationContainer), Map.of(destinationLotId, 6), Map.of());
        PhysicalStackBinding sourceBinding = new PhysicalStackBinding(new SubjectId("binding:player-source"), sourceAccountId,
                new PhysicalStackAddress.PlayerSlot(uuid(5), 0), 7L, "minecraft:bread", Map.of(sourceLotId, 4), Map.of());
        FungibleResourceLedger ledger = new FungibleResourceLedger(
                Map.of(sourceLotId, new ResourceLot(sourceLotId, OWNER, "minecraft:bread", 4, "player", List.of()),
                        destinationLotId, new ResourceLot(destinationLotId, OWNER, "minecraft:bread", 6, "depot", List.of())),
                Map.of(), Map.of(sourceAccountId, source, destinationAccountId, destination), Map.of(sourceBinding.id(), sourceBinding));
        PhysicalStackBinding destinationBinding = new PhysicalStackBinding(new SubjectId("binding:depot-existing"), destinationAccountId,
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(destinationContainer, 0)), 8L,
                "minecraft:bread", Map.of(sourceLotId, 4, destinationLotId, 6), Map.of());

        FungibleResourceLedger deposited = ledger.transferObservedToExistingAccount(sourceAccountId, destinationAccountId, 7L, 8L,
                Map.of(sourceLotId, 4), Map.of(), List.of(), List.of(destinationBinding));

        assertEquals(Map.of(destinationLotId, 6, sourceLotId, 4), deposited.accounts().get(destinationAccountId).lotQuantities());
        assertEquals(10, deposited.totalQuantity(OWNER, "minecraft:bread"));
        assertEquals(List.of(destinationBinding), deposited.bindings().values().stream().toList());
        assertThrows(IllegalArgumentException.class, () -> ledger.transferObservedToExistingAccount(sourceAccountId, destinationAccountId, 6L, 8L,
                Map.of(sourceLotId, 4), Map.of(), List.of(), List.of(destinationBinding)));
    }

    @Test
    void cargoDeliveryRetitlesOnlyAnIsolatedLotAndDischargesItsShipmentClaim() {
        SubjectId cargoId = new SubjectId("cargo:bread-shipment");
        SubjectId cargoAccountId = new SubjectId("custody:cargo-bread-shipment");
        SubjectId receiver = new SubjectId("container:hive-store");
        SubjectId hive = new SubjectId("hive:one");
        SubjectId claimId = new SubjectId("claim:bread-shipment");
        ResourceLot child = new ResourceLot(new SubjectId("lot:bread-shipment"), OWNER, "minecraft:bread", 4, "bootstrap", List.of(LOT));
        FungibleResourceLedger loaded = issue(10).split(DEPOT_ACCOUNT, LOT, child, 4).reserve(new ClaimAllocation(claimId,
                new SubjectId("contract:bread-shipment"), OWNER, "minecraft:bread", 4, Map.of(), ClaimPurpose.EXTERNAL_RESERVATION), DEPOT_ACCOUNT)
                .transferToNewAccount(DEPOT_ACCOUNT, new CustodyAccount(cargoAccountId, new ResourceCustody.Cargo(cargoId), Map.of(child.id(), 4), Map.of(claimId, 4)));
        CustodyAccount destination = new CustodyAccount(new SubjectId("custody:hive-store"), new ResourceCustody.Container(receiver), Map.of(child.id(), 4), Map.of());

        FungibleResourceLedger delivered = loaded.deliverCargoToContainer(cargoAccountId, destination, hive);
        assertEquals(4, delivered.unclaimedQuantity(destination.id(), hive, "minecraft:bread"));
        assertEquals(0, delivered.unclaimedQuantity(destination.id(), OWNER, "minecraft:bread"), "title changes invalidate availability");

        assertEquals(hive, delivered.lots().get(child.id()).economicOwnerId());
        assertEquals(Map.of(child.id(), 4), delivered.accounts().get(destination.id()).lotQuantities());
        assertEquals(6, delivered.totalQuantity(OWNER, "minecraft:bread"));
        assertEquals(4, delivered.totalQuantity(hive, "minecraft:bread"));
        assertEquals(Map.of(), delivered.claims());
        assertThrows(IllegalArgumentException.class, () -> issue(10).deliverCargoToContainer(DEPOT_ACCOUNT, destination, hive));
    }

    @Test
    void oneContainerAccountReconcilesSeveralResourceKindsWithoutCrossKindMerging() {
        SubjectId carrotId = new SubjectId("lot:carrot");
        ResourceLot carrot = new ResourceLot(carrotId, OWNER, "minecraft:carrot", 4, "bootstrap", List.of());
        CustodyAccount account = new CustodyAccount(DEPOT_ACCOUNT, new ResourceCustody.Container(DEPOT),
                Map.of(LOT, 10, carrotId, 4), Map.of());
        FungibleResourceLedger ledger = new FungibleResourceLedger(
                Map.of(LOT, new ResourceLot(LOT, OWNER, "minecraft:bread", 10, "bootstrap", List.of()), carrotId, carrot),
                Map.of(), Map.of(DEPOT_ACCOUNT, account), Map.of());
        List<PhysicalStackBinding> bindings = FungiblePhysicalObservation.bind(ledger, DEPOT_ACCOUNT, 2L, List.of(
                new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 0)), "minecraft:bread", 10),
                new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(DEPOT, 1)), "minecraft:carrot", 4)));

        assertEquals(2, bindings.size());
        assertEquals("minecraft:bread", bindings.getFirst().itemKind());
        assertEquals("minecraft:carrot", bindings.getLast().itemKind());
    }

    @Test
    void snapshotRoundTripPreservesLotsClaimsAccountsAndTransientBindingsExactly() {
        WorldId world = new WorldId("frontier:fungible-ledger-round-trip");
        FrontierWorldState baseline = new FrontierWorldStateCodec().decode(FrontierEngines
                .create(FrontierWorldRuntimeDefinition.configuration(world, 17L)).checkpoint().canonicalState());
        SubjectId containerId = new SubjectId("container:1-depot"); SubjectId owner = new SubjectId("settlement:1");
        SubjectId lotId = new SubjectId("lot:snapshot"); SubjectId accountId = new SubjectId("custody:snapshot");
        ResourceLot lot = new ResourceLot(lotId, owner, "minecraft:bread", 10, "snapshot", List.of());
        CustodyAccount account = new CustodyAccount(accountId, new ResourceCustody.Container(containerId), Map.of(lotId, 10), Map.of());
        PhysicalStackBinding binding = new PhysicalStackBinding(new SubjectId("binding:snapshot"), accountId,
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(containerId, baseline.inventory().availableSlots(containerId).getFirst())), 3L, "minecraft:bread",
                Map.of(lotId, 10), Map.of(new SubjectId("claim:snapshot"), 4));
        FungibleResourceLedger resources = FungibleResourceLedger.empty().issue(lot, account)
                .reserve(new ClaimAllocation(new SubjectId("claim:snapshot"), new SubjectId("process:snapshot"), owner, "minecraft:bread", 4,
                        Map.of(), ClaimPurpose.EXTERNAL_RESERVATION), accountId)
                .rebind(accountId, 3L, List.of(binding));
        FrontierWorldState retained = baseline.withInventory(baseline.inventory().withFungibleResources(resources));

        assertEquals(resources, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(retained)).inventory().fungibleResources());
    }

    @Test
    void observedExternalExitRetiresOnlyDepartedStockAndPreservesOtherClaims() {
        SubjectId reservedLot = new SubjectId("lot:reserved-bread");
        SubjectId reservedClaim = new SubjectId("claim:reserved-bread");
        ResourceLot free = new ResourceLot(LOT, OWNER, "minecraft:bread", 64, "bootstrap", List.of());
        ResourceLot reserved = new ResourceLot(reservedLot, OWNER, "minecraft:bread", 8, "bootstrap", List.of());
        FungibleResourceLedger cold = new FungibleResourceLedger(Map.of(LOT, free, reservedLot, reserved),
                Map.of(), Map.of(DEPOT_ACCOUNT, new CustodyAccount(DEPOT_ACCOUNT,
                        new ResourceCustody.Container(DEPOT), Map.of(LOT, 64, reservedLot, 8), Map.of())), Map.of());
        cold = cold.reserve(new ClaimAllocation(reservedClaim, new SubjectId("process:meal"), OWNER,
                "minecraft:bread", 8, Map.of(reservedLot, 8), ClaimPurpose.EXTERNAL_RESERVATION), DEPOT_ACCOUNT);
        List<FungiblePhysicalObservation.Stack> before = List.of(
                new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(
                        new InventoryCustody.ContainerSlot(DEPOT, 0)), "minecraft:bread", 64),
                new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(
                        new InventoryCustody.ContainerSlot(DEPOT, 1)), "minecraft:bread", 8));
        FungibleResourceLedger hot = cold.rebind(DEPOT_ACCOUNT, 4,
                FungiblePhysicalObservation.bind(cold, DEPOT_ACCOUNT, 4, before));
        List<FungiblePhysicalObservation.Stack> after = List.of(
                new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(
                        new InventoryCustody.ContainerSlot(DEPOT, 0)), "minecraft:bread", 32),
                before.get(1));

        FungibleResourceLedger departed = hot.departObserved(DEPOT_ACCOUNT, 4, Map.of(LOT, 32), after);

        assertEquals(32, departed.lots().get(LOT).quantity());
        assertEquals(8, departed.lots().get(reservedLot).quantity());
        assertEquals(Map.of(reservedClaim, 8), departed.accounts().get(DEPOT_ACCOUNT).claimQuantities());
        assertEquals(40, departed.totalQuantity(OWNER, "minecraft:bread"));
        assertThrows(IllegalArgumentException.class, () -> hot.departObserved(DEPOT_ACCOUNT, 5, Map.of(LOT, 32), after));
        assertThrows(IllegalArgumentException.class, () -> hot.departObserved(DEPOT_ACCOUNT, 4, Map.of(LOT, 31), after));
        assertThrows(IllegalArgumentException.class, () -> departed.departObserved(DEPOT_ACCOUNT, 4, Map.of(LOT, 32), after));
    }

    @Test
    void observedPlayerContributionIsFreshSettlementStockNotReturnedHistoricCustody() {
        SubjectId depot = FrontierWorldState.depotId(OWNER);
        SubjectId accountId = new SubjectId("custody:settlement-one-depot");
        ResourceLot existing = new ResourceLot(LOT, OWNER, "minecraft:bread", 32, "bootstrap", List.of());
        FungibleResourceLedger cold = FungibleResourceLedger.empty().issue(existing,
                new CustodyAccount(accountId, new ResourceCustody.Container(depot), Map.of(LOT, 32), Map.of()));
        List<FungiblePhysicalObservation.Stack> before = List.of(new FungiblePhysicalObservation.Stack(
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(depot, 0)), "minecraft:bread", 32));
        FungibleResourceLedger hot = cold.rebind(accountId, 7,
                FungiblePhysicalObservation.bind(cold, accountId, 7, before));
        ResourceLot gift = new ResourceLot(new SubjectId("lot:player-gift-one"), OWNER,
                "minecraft:bread", 16, "player-gift", List.of());
        List<FungiblePhysicalObservation.Stack> after = List.of(new FungiblePhysicalObservation.Stack(
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(depot, 0)), "minecraft:bread", 48));

        FungibleResourceLedger contributed = hot.contributeObserved(accountId, depot, 7, gift, after);

        assertEquals(48, contributed.totalQuantity(OWNER, "minecraft:bread"));
        assertEquals(Map.of(LOT, 32, gift.id(), 16), contributed.accounts().get(accountId).lotQuantities());
        assertThrows(IllegalArgumentException.class, () -> hot.contributeObserved(accountId, depot, 8, gift, after));
        assertThrows(IllegalArgumentException.class, () -> contributed.contributeObserved(accountId, depot, 7, gift, after));
    }

    private static FungibleResourceLedger issue(int quantity) {
        ResourceLot lot = new ResourceLot(LOT, OWNER, "minecraft:bread", quantity, "bootstrap", List.of());
        CustodyAccount account = new CustodyAccount(DEPOT_ACCOUNT, new ResourceCustody.Container(DEPOT), Map.of(LOT, quantity), Map.of());
        return FungibleResourceLedger.empty().issue(lot, account);
    }

    private static PhysicalStackBinding binding(String id, long epoch, int quantity, PhysicalStackAddress address) {
        return new PhysicalStackBinding(new SubjectId(id), DEPOT_ACCOUNT, address, epoch, "minecraft:bread", Map.of(LOT, quantity), Map.of());
    }

    private static UUID uuid(int tail) { return UUID.fromString("00000000-0000-0000-0000-00000000000" + tail); }
}
