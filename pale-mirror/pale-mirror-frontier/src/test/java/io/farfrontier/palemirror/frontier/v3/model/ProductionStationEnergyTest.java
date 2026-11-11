package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import io.farfrontier.palemirror.frontier.v3.process.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ProductionStationEnergyTest {
    @Test void stationGeometryReusesOnlyUnchangedTerrainEndpointAndPopulation() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:station-geometry-reuse"), 41,
                FrontierRulesets.fuelledQuarryGraybox()));
        var station = state.inventory().containers().values().stream().flatMap(record -> record.productionStation().stream()).findFirst().orElseThrow();
        var provider = new ProductionServiceBoundaries();
        var declaration = ServiceBoundaryComposition.declaration(state, station.containerId());
        var original = provider.geometry(state, declaration);
        assertSame(original, provider.geometry(state, declaration));
        var stocked = fuel(state, station);
        assertSame(original, provider.geometry(stocked, declaration), "stock does not rebuild immutable access terrain");
        var changed = state.recordPhysicalDelta(new PhysicalDelta(station.workerStation().support().offset(0, 1, 0),
                PhysicalDeltaKind.UNKNOWN_SCAR, Optional.empty(), Optional.empty(), "test:station-geometry-edit"));
        assertNotSame(original, provider.geometry(changed, declaration), "physical edits invalidate access geometry");
    }
    @Test void selectedFuelRejectsSpentStockForgedPreimageAndDuplicateAfterRecovery() {
        var state = AutomaticStationProductionTest.initial();
        var record = AutomaticStationProductionTest.station(state); var station = record.productionStation().orElseThrow();
        state = AutomaticStationProductionTest.supply(state, record, ContainerSectionId.FUEL, "minecraft:coal", 1, "exact-fuel");
        state = AutomaticStationProductionTest.supply(state, record, ContainerSectionId.INPUT, "minecraft:raw_iron", 3, "exact-input");
        var offer = AutomaticStationProduction.offer(state, station.id(), 1).orElseThrow();
        state = AutomaticStationProduction.start(state, station.id(), new ProductionStationAutomaticStarted(station.id(),
                state.productionStations().require(station.id()).revision(), offer.operation().recipeId(), 1));
        var burn = ProductionStationEnergy.next(state, station.id(), 20).orElseThrow();
        var before = state;
        var wrongDuration = new ProductionStationFuelBurn(burn.stationId(), burn.containerId(), burn.accountId(), burn.machineRevision(),
                burn.authorityEpoch(), burn.itemKind(), burn.lots(), burn.durationTicks() + 1, burn.source(), burn.requestedAtTick());
        var wrongAccount = new ProductionStationFuelBurn(burn.stationId(), burn.containerId(), new SubjectId("account:foreign-fuel"),
                burn.machineRevision(), burn.authorityEpoch(), burn.itemKind(), burn.lots(), burn.durationTicks(), burn.source(), burn.requestedAtTick());
        for (var forged : List.of(wrongDuration, wrongAccount))
            assertThrows(IllegalArgumentException.class, () -> ProductionStationEnergy.apply(before, station.id(),
                    new ProductionStationFuelChanged(ProductionStationFuelChanged.Stage.COLD_CONSUMED, forged, List.of(), 20)));
        var event = new ProductionStationFuelChanged(ProductionStationFuelChanged.Stage.COLD_CONSUMED, burn, List.of(), 20);
        var withdrawn = before.withInventory(before.inventory().withFungibleResources(
                before.inventory().fungibleResources().destroy(burn.accountId(), burn.lots(), Map.of())));
        assertThrows(IllegalArgumentException.class, () -> ProductionStationEnergy.apply(withdrawn, station.id(), event),
                "a formerly selected item cannot be burned after another operation spends it");
        var consumed = ProductionStationEnergy.apply(before, station.id(), event);
        var codec = new FrontierWorldStateCodec(); var recovered = codec.decode(codec.encode(consumed));
        assertThrows(IllegalArgumentException.class, () -> ProductionStationEnergy.apply(recovered, station.id(), event),
                "recovery must retain the machine revision which fences a duplicate burn");
        assertEquals(0, FungibleResourceCustodySupport.accountAtContainer(recovered, record.id(), ContainerSectionId.FUEL)
                .map(account -> recovered.inventory().fungibleResources().unclaimedQuantity(account.id(), record.ownerId(), burn.itemKind())).orElse(0));
    }
    private static final SubjectId FUEL = new SubjectId("lot:station-test-fuel");
    private static FrontierWorldState fuel(FrontierWorldState state, ProductionStationSpec station) {
        var owner = state.inventory().containers().get(station.containerId()).ownerId();
        var holder = station.custody(ActorContainerItemOrder.StationPort.FUEL);
        var account = ContainerResourceAccounts.id(holder);
        var ledger = state.inventory().fungibleResources().issue(new ResourceLot(FUEL, owner, "minecraft:coal", 4,
                "fixture:finite-fuel", List.of()), new CustodyAccount(account, holder, Map.of(FUEL, 4), Map.of()));
        return state.withInventory(state.inventory().withFungibleResources(ledger));
    }
}
