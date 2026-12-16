package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import static io.farfrontier.palemirror.frontier.v3.process.AcceptedEconomyFixture.publish;
import org.junit.jupiter.api.Test;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.process.FrontierWorldProcessCatalog;
import io.farfrontier.palemirror.frontier.v3.kernel.DeterministicProcessRegistry;
import static org.junit.jupiter.api.Assertions.*;

class AutomaticStationProductionTest {
    static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:smelting"), 125,
                FrontierRulesets.smeltingGraybox()));
    }
    static ContainerRecord station(FrontierWorldState state) {
        return state.inventory().containers().values().stream().filter(record -> record.productionStation()
                .filter(spec -> spec.capability() == ProductionStationSpec.Capability.SMELTING).isPresent())
                .sorted(Comparator.comparing(ContainerRecord::id)).findFirst().orElseThrow();
    }
    private static ContainerRecord metalStorage(FrontierWorldState state,SettlementStructure facility) {
        // Imported buildings retain their actual inventory ports rather than the retired
        // synthetic metal-storage ID/offset. Keep filter and navigation obligations intact.
        return state.inventory().containers().values().stream()
                .filter(record -> record.ownerId().equals(facility.settlementId()))
                .filter(record -> record.storage().filter(storage -> storage.endpoint() instanceof ShipmentEndpoint.Storage endpoint
                        && endpoint.facilityId().filter(facility.id()::equals).isPresent()
                        && storage.filter().accepts("minecraft:raw_iron") && storage.filter().accepts("minecraft:iron_ingot")).isPresent())
                .sorted(Comparator.comparing(ContainerRecord::id)).findFirst().orElseThrow();
    }
    static FrontierWorldState supply(FrontierWorldState state, ContainerRecord record, String kind, int count, String suffix) {
        return supply(state, record, ContainerSectionId.STOCK, kind, count, suffix);
    }
    static FrontierWorldState supply(FrontierWorldState state, ContainerRecord record, ContainerSectionId section, String kind, int count, String suffix) {
        var account = FungibleResourceCustodySupport.accountAtContainer(state, record.id(), section);
        var staging = new SubjectId("custody:smelting-" + suffix); var lot = new SubjectId("lot:smelting-" + suffix);
        var ledger = state.inventory().fungibleResources().issue(new ResourceLot(lot, record.ownerId(), kind, count, "fixture", List.of()),
                new CustodyAccount(staging, new ResourceCustody.Container(record.id(), section), Map.of(lot, count), Map.of()));
        if (account.isPresent()) ledger = ledger.transfer(staging, account.orElseThrow().id(), Map.of(lot, count), Map.of());
        return publish(state.withInventory(state.inventory().withFungibleResources(ledger)), record.ownerId(), 1);
    }
}
