package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The native expedition failure: independent accounts share a compartment,
 * while unrelated warehouse/actor queries must continue to work. */
class SharedCompartmentReadTest {
    private static final SubjectId HOME = new SubjectId("test:home"), PACK = new SubjectId("test:pack"), STORE = new SubjectId("test:store"), ACTOR = new SubjectId("test:actor");
    private static FungibleResourceLedger ledger() {
        var a = new ResourceLot(new SubjectId("test:grain"), HOME, "minecraft:wheat", 80, "cargo", List.of());
        var b = new ResourceLot(new SubjectId("test:food"), HOME, "minecraft:bread", 2, "provisions", List.of());
        var c = new ResourceLot(new SubjectId("test:warehouse-food"), HOME, "minecraft:bread", 3, "warehouse", List.of());
        var one = new CustodyAccount(new SubjectId("test:first"), new ResourceCustody.Container(PACK), Map.of(a.id(), 80), Map.of());
        var two = new CustodyAccount(new SubjectId("test:second"), new ResourceCustody.Container(PACK), Map.of(b.id(), 2), Map.of());
        var warehouse = new CustodyAccount(new SubjectId("test:warehouse"), new ResourceCustody.Container(STORE), Map.of(c.id(), 3), Map.of());
        return new FungibleResourceLedger(Map.of(a.id(), a, b.id(), b, c.id(), c), Map.of(), Map.of(one.id(), one, two.id(), two, warehouse.id(), warehouse), Map.of());
    }
    @Test void aggregateReadsKeepSeparateAccountsWithoutContaminatingSingularOrForeignQueries() {
        var resources = ledger(); var stock = FungibleResourceReadIndex.stockAvailability(resources);
        assertEquals(2, FungibleResourceCustodySupport.accountsAt(resources, new ResourceCustody.Container(PACK)).size());
        assertEquals(2, FungibleResourceReadIndex.containerAccounts(resources, PACK).size());
        assertEquals(Map.of("minecraft:wheat", 80, "minecraft:bread", 2), stock.get(PACK).unclaimed().get(HOME));
        assertEquals(3, stock.get(STORE).unclaimed().get(HOME).get("minecraft:bread"));
        assertEquals(3, resources.unclaimedQuantity(FungibleResourceReadIndex.container(resources, STORE).orElseThrow().id(), HOME, "minecraft:bread"));
        assertTrue(FungibleResourceReadIndex.actorAccounts(resources, ACTOR).isEmpty()); assertTrue(FungibleResourceReadIndex.groundAccounts(resources, HOME).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> FungibleResourceReadIndex.container(resources, PACK), "a singular query cannot silently choose the first cargo account");
    }
    @Test void oneParcelDepartureUpdatesItsGroupAndRetainsForeignWarehouseAvailability() {
        var before = ledger(); var warehouse = FungibleResourceReadIndex.stockAvailability(before).get(STORE);
        var account = new SubjectId("test:first"); var lot = new SubjectId("test:grain");
        var after = before.destroy(account, Map.of(lot, 80), Map.of());
        assertEquals(Set.of(new ResourceCustody.Container(PACK)), FungibleResourceCustodySupport.changedContainerHolders(before, after));
        var balances = FungibleResourceReadIndex.stockAvailability(after);
        assertSame(warehouse, balances.get(STORE), "a changed mobile parcel cannot rebuild unrelated warehouse balances");
        assertEquals(Map.of("minecraft:bread", 2), balances.get(PACK).unclaimed().get(HOME));
        assertEquals(new SubjectId("test:second"), FungibleResourceReadIndex.container(after, PACK).orElseThrow().id());
    }
}
