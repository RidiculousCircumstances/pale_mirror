package io.farfrontier.palemirror.frontier.v3.model.expedition;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExpeditionSupplyAllocationTest {
    private static final SubjectId HOME=new SubjectId("settlement:food"), MISSION=new SubjectId("transport:split-food"),
            FIRST=new SubjectId("resident:first"), SECOND=new SubjectId("resident:second");
    private record Stock(FungibleResourceLedger ledger,List<ResourceStorageSelection.Source> sources) { }
    private static Stock splitStock() {
        var lots=new LinkedHashMap<SubjectId,ResourceLot>();var accounts=new LinkedHashMap<SubjectId,CustodyAccount>();var sources=new ArrayList<ResourceStorageSelection.Source>();
        for(int index=0;index<2;index++) {
            var box=new SubjectId("container:food-"+index);var account=new SubjectId("custody:food-"+index);var lot=new SubjectId("lot:food-"+index);
            var point=SurfaceAnchor.at(index,64,0);var endpoint=new ShipmentEndpoint.Storage(HOME,box,point,Optional.empty(),point);
            lots.put(lot,new ResourceLot(lot,HOME,FoodCatalog.BREAD,2,"real stock",List.of()));
            accounts.put(account,new CustodyAccount(account,endpoint.custody(),Map.of(lot,2),Map.of()));
            sources.add(new ResourceStorageSelection.Source(endpoint,account,2));
        }
        return new Stock(new FungibleResourceLedger(lots,Map.of(),accounts,Map.of()),sources);
    }
    private static Optional<ExpeditionSupplyPlanning.Loads> allocate(Stock stock,List<ExpeditionSupplyPlanning.LoadNeed> needs) {
        return ExpeditionSupplyPlanning.allocateLoads(MISSION,HOME,FoodCatalog.BREAD,stock.ledger(),needs,(need,current) -> stock.sources().stream()
                .map(source -> new AbstractMap.SimpleImmutableEntry<>(source,current.unclaimedQuantity(source.accountId(),HOME,FoodCatalog.BREAD)))
                .filter(source -> source.getValue()>0).map(source -> new ResourceStorageSelection.Source(source.getKey().endpoint(),source.getKey().accountId(),source.getValue())).findFirst());
    }
    @Test void splitWarehousesSupplyOneOrSeveralPeopleWithoutPromisingTheirFoodAsMerchandise() {
        var stock=splitStock();
        for(var needs:List.of(
                List.of(new ExpeditionSupplyPlanning.LoadNeed(FIRST,4,List.of(new ActorItemSlot.Pocket(0),new ActorItemSlot.Pocket(1)))),
                List.of(new ExpeditionSupplyPlanning.LoadNeed(FIRST,2,List.of(new ActorItemSlot.Pocket(0))),new ExpeditionSupplyPlanning.LoadNeed(SECOND,2,List.of(new ActorItemSlot.Pocket(0)))))) {
            var plan=allocate(stock,needs).orElseThrow();
            assertEquals(4,plan.orders().stream().mapToInt(order -> order.portion().quantity()).sum());
            assertEquals(2,plan.orders().stream().map(order -> ((ActorContainerItemOrder.Portion.Fungible)order.portion()).sourceAccountId()).distinct().count());
            for(var source:stock.sources()) {
                assertEquals(0,plan.remaining().unclaimedQuantity(source.accountId(),HOME,FoodCatalog.BREAD),"crew food cannot also back a sale from the same warehouse");
                assertEquals(2,stock.ledger().unclaimedQuantity(source.accountId(),HOME,FoodCatalog.BREAD),"preparation leaves published stock untouched");
            }
        }
    }
    @Test void fragmentedFoodUsesRealPocketsAndAttachedStackCapacity() {
        var stock=splitStock();
        assertTrue(allocate(stock,List.of(new ExpeditionSupplyPlanning.LoadNeed(FIRST,4,List.of(new ActorItemSlot.Pocket(0))))).isEmpty(),
                "two destination accounts cannot occupy one personal pocket");
        var bag=new ActorItemSlot.AttachedStorage(new SubjectId("container:pack"));
        assertTrue(allocate(stock,List.of(new ExpeditionSupplyPlanning.LoadNeed(FIRST,4,List.of(bag)))).isEmpty());
        var packed=allocate(stock,List.of(new ExpeditionSupplyPlanning.LoadNeed(FIRST,4,List.of(bag,bag)))).orElseThrow();
        assertEquals(2,ExpeditionSupplyPlanning.stackSlots(packed.orders(),FIRST),"aggregate quantity4 is two actual provision accounts, not one ideal stack");
        assertEquals(4,stock.ledger().accounts().values().stream().mapToInt(account -> stock.ledger().unclaimedQuantity(account.id(),HOME,FoodCatalog.BREAD)).sum(),
                "a refused partial proposal cannot consume or reserve the actual food");
    }
}
