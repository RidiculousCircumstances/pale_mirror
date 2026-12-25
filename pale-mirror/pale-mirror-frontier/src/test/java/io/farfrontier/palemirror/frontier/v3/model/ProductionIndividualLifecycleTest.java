package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Actual station clock and accounting transitions; physical Minecraft effects have separate native coverage. */
class ProductionIndividualLifecycleTest {
    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000228");
    private static final SubjectId MATERIAL = new SubjectId("lot:forge-test-ingots"), FUEL = new SubjectId("lot:forge-test-coal"),
            TOOL = new SubjectId("item:forge-test-target");
    record Fixture(FrontierWorldState state, ProductionStationSpec station, ProductionRecipe.Id recipe) { }
    private static Fixture fixture(boolean repair) { return fixture(repair, "minecraft:iron_pickaxe"); }
    private static Fixture fixture(boolean repair, String kind) {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:forge-test"), 41, FrontierRulesets.installed("frontier-v3-forestry-graybox-r28")));
        var record = state.inventory().containers().values().stream().filter(value -> value.productionStation()
                .filter(spec -> spec.capability() == ProductionStationSpec.Capability.FABRICATION).isPresent())
                .sorted(Comparator.comparing(ContainerRecord::id)).findFirst().orElseThrow();
        var station = record.productionStation().orElseThrow();
        var account = ContainerResourceAccounts.id(station.custody(ActorContainerItemOrder.StationPort.INPUT));
        var fuel = ContainerResourceAccounts.id(station.custody(ActorContainerItemOrder.StationPort.FUEL));
        var ledger = state.inventory().fungibleResources().issue(new ResourceLot(FUEL, record.ownerId(), "minecraft:coal", 2, "fixture:coal", List.of()),
                new CustodyAccount(fuel, station.custody(ActorContainerItemOrder.StationPort.FUEL), Map.of(FUEL, 2), Map.of()));
        ledger = ledger.issue(new ResourceLot(MATERIAL, record.ownerId(), "minecraft:iron_ingot", 5, "fixture:metal", List.of()),
                new CustodyAccount(account, station.custody(ActorContainerItemOrder.StationPort.INPUT), Map.of(MATERIAL, 5), Map.of()));
        ledger = ledger.rebind(account, 1, FungiblePhysicalObservation.bind(ledger, account, 1, List.of(
                ProductionStationOperatorTest.stack(station, station.inputSlots().getFirst(), "minecraft:iron_ingot", 5))));
        ledger = ledger.rebind(fuel, 1, FungiblePhysicalObservation.bind(ledger, fuel, 1, List.of(
                ProductionStationOperatorTest.stack(station, station.fuelSlot().orElseThrow(), "minecraft:coal", 2))));
        var inventory = state.inventory().withFungibleResources(ledger);
        if (repair) inventory = inventory.store(new ExactItemStack(TOOL, record.ownerId(), kind, 1,
                new InventoryCustody.ContainerSlot(record.id(), station.maintenanceSlot().orElseThrow()), new ItemCondition(250, 200)));
        state = ReferenceContainerCustodyFixtures.observedAndHeld(state.withInventory(inventory), record.id());
        return new Fixture(state, station, new ProductionRecipe.Id("pale_mirror:" + (repair ? "repair_" : "make_") + kind.substring("minecraft:".length())));
    }
    private static FrontierWorldState attend(FrontierWorldState state, Fixture fixture, ProductionStationOperatorChanged.Stage stage, long tick) {
        var next = ProductionStationOperator.apply(state, fixture.station().id(), new ProductionStationOperatorChanged(fixture.station().id(),
                state.productionStations().require(fixture.station().id()).revision(), PLAYER, fixture.recipe(), stage, tick));
        return stage == ProductionStationOperatorChanged.Stage.PAUSE ? next : ProductionCombustionFixtures.igniteHotIfNeeded(next, fixture.station().id(), tick);
    }
    private static FrontierWorldState finishWork(Fixture fixture) {
        var state = attend(fixture.state(), fixture, ProductionStationOperatorChanged.Stage.START, 200);
        for (long tick = 220; tick <= 360; tick += 20)
            state = attend(state, fixture, ProductionStationOperatorChanged.Stage.ATTEND, tick);
        assertTrue(state.productionStations().require(fixture.station().id()).operation().orElseThrow().complete());
        return state;
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"minecraft:iron_pickaxe", "minecraft:iron_axe"})
    void repairConsumesMaterialAndHeatKeepsIdentityAcrossPreparedRecoveryAndRejectsWrongOrRepeatedReceipt(String kind) {
        var f = fixture(true, kind); var state = finishWork(f); var codec = new FrontierWorldStateCodec();
        var boundary = ProductionStationTransformation.next(state, f.station().id()).orElseThrow();
        assertEquals(TOOL, boundary.exactAfter().orElseThrow().id());
        assertEquals(75, boundary.exactAfter().orElseThrow().condition().damage());
        var prepared = new ProductionStationRecipeChanged(ProductionStationRecipeChanged.Stage.HOT_PREPARED, boundary, List.of());
        var payloads = FrontierWorldPayloadCodecs.create(); assertEquals(prepared, payloads.decode(prepared.type(), payloads.encode(prepared)));
        state = ProductionStationTransformation.apply(state, f.station().id(), prepared, ProductionOperationCompletionComposition::completed);
        var pending = codec.decode(codec.encode(state));
        assertEquals(200, pending.inventory().items().get(TOOL).condition().damage());
        assertThrows(IllegalArgumentException.class, () -> ProductionStationTransformation.apply(pending, f.station().id(),
                new ProductionStationRecipeChanged(ProductionStationRecipeChanged.Stage.HOT_COMPLETED, boundary, boundary.after(), boundary.exactBefore()),
                ProductionOperationCompletionComposition::completed));
        var completed = new ProductionStationRecipeChanged(ProductionStationRecipeChanged.Stage.HOT_COMPLETED, boundary, boundary.after(), boundary.exactAfter());
        var finished = ProductionStationTransformation.apply(pending, f.station().id(), completed, ProductionOperationCompletionComposition::completed);
        assertEquals(boundary.exactAfter().orElseThrow(), finished.inventory().items().get(TOOL));
        assertEquals(4, finished.inventory().fungibleResources().lots().get(MATERIAL).quantity());
        assertTrue(finished.productionStations().require(f.station().id()).combustion().isPresent());
        assertTrue(finished.productionStations().require(f.station().id()).operation().isEmpty());
        assertEquals(finished, codec.decode(codec.encode(finished)));
        assertThrows(IllegalArgumentException.class, () -> ProductionStationTransformation.apply(finished, f.station().id(), completed,
                ProductionOperationCompletionComposition::completed));
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"minecraft:iron_pickaxe", "minecraft:iron_axe"})
    void manufactureCompletesAfterHotToColdWithOneNewUsableItemAndNoFungibleToolLot(String kind) {
        var f = fixture(false, kind); var state = finishWork(f); var account = ReferenceContainerCustody.scopeId(f.station().containerId());
        var lease = state.replicaCustody().custodyByScope().get(account);
        var ledger = state.inventory().fungibleResources();
        for (var id : ledger.accounts().values().stream().filter(value -> value.custody() instanceof ResourceCustody.Container holder
                && holder.containerId().equals(f.station().containerId())).map(CustodyAccount::id).toList()) ledger = ledger.releaseBindings(id, 1);
        state = state.withChanges(FrontierWorldStateUpdate.begin().inventory(state.inventory().withFungibleResources(ledger))
                .replicaCustody(state.replicaCustody().release(account, 1, lease.expectedCanonicalRevision(), lease.expectedReplicaRevision())));
        var boundary = ProductionStationTransformation.next(state, f.station().id()).orElseThrow();
        assertEquals(0, boundary.authorityEpoch());
        var finished = ProductionStationTransformation.apply(state, f.station().id(), new ProductionStationRecipeChanged(
                ProductionStationRecipeChanged.Stage.COLD_COMPLETED, boundary, List.of()), ProductionOperationCompletionComposition::completed);
        var item = finished.inventory().items().get(boundary.exactAfter().orElseThrow().id());
        assertEquals(kind, item.itemKind());
        assertEquals(new ItemCondition(250, 0), item.condition());
        assertEquals(new InventoryCustody.ContainerSlot(f.station().containerId(), f.station().outputSlot()), item.custody());
        assertEquals(2, finished.inventory().fungibleResources().lots().get(MATERIAL).quantity());
        assertFalse(finished.inventory().fungibleResources().lots().containsKey(item.id()));
        assertTrue(finished.productionStations().require(f.station().id()).combustion().isPresent());
    }
    @Test void takingMaintenanceTargetCancelsOnlyThatOperationWithoutRefundOrToolReplacement() {
        var f = fixture(true); var state = attend(f.state(), f, ProductionStationOperatorChanged.Stage.START, 200);
        var tool = state.inventory().items().get(TOOL);
        var after = state.inventory().moveObservedItem(TOOL, tool.custody(), new InventoryCustody.Player(PLAYER));
        var interrupted = StationExactItemDeparture.observe(state, TOOL, tool.custody(), after);
        assertTrue(interrupted.productionStations().require(f.station().id()).operation().isEmpty());
        assertEquals(5, interrupted.inventory().fungibleResources().lots().get(MATERIAL).quantity());
        assertTrue(interrupted.productionStations().require(f.station().id()).combustion().isPresent());
        assertEquals(tool.withCustody(new InventoryCustody.Player(PLAYER)), interrupted.inventory().items().get(TOOL));
        var codec = new FrontierWorldStateCodec(); assertEquals(interrupted, codec.decode(codec.encode(interrupted)));
    }
    @Test void independentManufactureRetainsOneBirthAcrossProducerAndResourceRecoveryWithoutLegacyItemCopy() {
        var f=fixture(false);var bootstrap=f.state().bootstrap();
        var registration=new io.farfrontier.palemirror.frontier.v3.model.ownership.WorldRegistration(
                new io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId(bootstrap.worldId(),
                    io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId.Kind.WORLD_REGISTRATION,new SubjectId("world:root")),
                UUID.randomUUID(),bootstrap.seed(),bootstrap.canonicalSha256());
        // The shared fixture acquires a lease only. A real HOT birth additionally requires its installed surface.
        var installed=f.state().withInventory(f.state().inventory().withSurfaceStatus(f.station().containerId(),ContainerSurfaceStatus.PREPARED)
                .withSurfaceStatus(f.station().containerId(),ContainerSurfaceStatus.ACTIVE));
        var assigned=installed.withChanges(FrontierWorldStateUpdate.begin().productionStations(installed.productionStations().assignIndependentOutputs(registration)));
        var state=finishWork(new Fixture(assigned,f.station(),f.recipe()));var codec=new FrontierWorldStateCodec();
        var boundary=ProductionStationTransformation.next(state,f.station().id()).orElseThrow();
        state=ProductionStationTransformation.apply(state,f.station().id(),new ProductionStationRecipeChanged(
                ProductionStationRecipeChanged.Stage.HOT_PREPARED,boundary,List.of()),ProductionOperationCompletionComposition::completed);
        state=codec.decode(codec.encode(state));
        var completed=new ProductionStationRecipeChanged(ProductionStationRecipeChanged.Stage.HOT_COMPLETED,boundary,boundary.after(),boundary.exactAfter());
        state=ProductionStationTransformation.apply(state,f.station().id(),completed,ProductionOperationCompletionComposition::completed);
        var saved=codec.decode(codec.encode(state));var machine=saved.productionStations().require(f.station().id());
        var retained=machine.outputAdmission().orElseThrow();var image=boundary.exactAfter().orElseThrow();
        assertFalse(saved.inventory().items().containsKey(image.id()));assertEquals(2,saved.inventory().fungibleResources().lots().get(MATERIAL).quantity());
        assertFalse(saved.inventory().slotVacant((InventoryCustody.ContainerSlot)image.custody()));
        var grant=IndependentContainerSlot.manufactured(retained.request());
        assertEquals(grant,saved.inventory().containers().get(f.station().containerId()).independentSlots().get(f.station().outputSlot()));
        assertSame(saved.inventory(),saved.inventory().delegateSlot(grant));
        assertThrows(IllegalArgumentException.class,()->saved.inventory().store(image),"the old item ledger cannot occupy delegated capacity");
        assertFalse(saved.inventory().canReserveSlots(f.station().containerId(),Set.of(f.station().outputSlot())));
        var forged=new IndependentContainerSlot(grant.slot(),grant.economicOwner(),new io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId(
                bootstrap.worldId(),io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId.Kind.EXACT_CUSTODY,new SubjectId("item:other-receiver")),grant.cause());
        assertThrows(IllegalArgumentException.class,()->saved.inventory().releaseSlot(forged));
        var projected=ReferenceContainerCustody.expectedFungibleSlots(saved,f.station().containerId());
        var observed=new ArrayList<ReferenceContainerCustody.ObservedSlot>();
        for(int slot=0;slot<retained.request().container().slotCount();slot++) {
            var stack=projected.get(slot);
            observed.add(slot==f.station().outputSlot()?new ReferenceContainerCustody.ObservedSlot(slot,image.id().value(),image.itemKind(),1)
                    :stack==null?ReferenceContainerCustody.ObservedSlot.empty(slot):new ReferenceContainerCustody.ObservedSlot(slot,"",stack.itemKind(),stack.quantity(),true));
        }
        assertEquals(ReferenceContainerCustody.canonicalFingerprint(saved,f.station().containerId()),
                ReferenceContainerCustody.observedFingerprint(saved,f.station().containerId(),observed));
        assertFalse(ProductionStationRecipe.portVacant(saved,f.station(),ActorContainerItemOrder.StationPort.OUTPUT),"old inventory vacancy is not permission to overwrite the handed-off slot");
        assertFalse(retained.acknowledged());assertTrue(machine.operation().isEmpty());
        var definition=new io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentOwnerRecord.Initialized(registration,retained.request(),retained.request().initial(bootstrap.worldId()));
        var decoded=ExactEquipmentOwnerCodec.event(ExactEquipmentOwnerCodec.event(definition));assertEquals(definition,decoded);
        var resource=io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentOwnerRecord.State.empty().apply(decoded);
        assertEquals(image,ExactEquipmentOwnerCodec.snapshot(ExactEquipmentOwnerCodec.snapshot(resource)).equipment().orElseThrow().item());
        var ack=new ProductionOutputHandoffChanged(retained.request(),ProductionOutputHandoffChanged.Stage.ACKNOWLEDGED,retained.target(),0);
        var payloads=FrontierWorldPayloadCodecs.create();assertEquals(ack,payloads.decode(ack.type(),payloads.encode(ack)));
        var acknowledged=ack.apply(saved,f.station().id());assertSame(acknowledged,ack.apply(acknowledged,f.station().id()));
        var restored=codec.decode(codec.encode(acknowledged));assertTrue(restored.productionStations().require(f.station().id()).outputAdmission().orElseThrow().acknowledged());
        assertFalse(ProductionStationRecipe.portVacant(restored,f.station(),ActorContainerItemOrder.StationPort.OUTPUT));
        assertThrows(IllegalArgumentException.class,()->ProductionStationTransformation.apply(saved,f.station().id(),completed,ProductionOperationCompletionComposition::completed));
        assertThrows(IllegalArgumentException.class,()->new ProductionOutputHandoffChanged(retained.request(),ProductionOutputHandoffChanged.Stage.DEPARTED,retained.target(),0).apply(restored,f.station().id()));
        var departed=new ProductionOutputHandoffChanged(retained.request(),ProductionOutputHandoffChanged.Stage.DEPARTED,retained.target(),1).apply(restored,f.station().id());
        assertTrue(ProductionStationRecipe.portVacant(departed,f.station(),ActorContainerItemOrder.StationPort.OUTPUT));
        assertTrue(departed.inventory().slotVacant(grant.slot()));
        assertTrue(departed.inventory().containers().get(f.station().containerId()).independentSlots().isEmpty());
        assertEquals(2,departed.inventory().fungibleResources().lots().get(MATERIAL).quantity());
        assertThrows(IllegalArgumentException.class,()->resource.apply(definition),"redelivery cannot create another resource state");
    }

}
