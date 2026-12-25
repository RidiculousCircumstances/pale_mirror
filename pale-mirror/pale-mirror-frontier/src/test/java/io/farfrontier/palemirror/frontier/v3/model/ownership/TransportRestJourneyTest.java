package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.TransportJourneyTest.*;
import static org.junit.jupiter.api.Assertions.*;

/** Connected paused group and two positively vacant bodies. No native movement,
 * economic demand selection or new nutrition outcome is manufactured here. */
class TransportRestJourneyTest {
    private static final SubjectId FOOD = new SubjectId("test:shared-bread"), LOT = new SubjectId("test:shared-bread-lot"), PERSONAL = new SubjectId("test:replenished-personal");
    private static ResourceStockState stock(TransportJob job, boolean reserved) {
        var asset = job.asset().orElseThrow().release(MISSION);
        var resources = new FungibleResourceLedger(Map.of(LOT, new ResourceLot(LOT, HOME, FoodCatalog.BREAD, 2, "finite common provisions", List.of())), Map.of(),
                Map.of(FOOD, new CustodyAccount(FOOD, new ResourceCustody.Container(asset.containerId()), Map.of(LOT, 2), Map.of())), Map.of());
        if (reserved) resources = resources.reserve(new ClaimAllocation(new SubjectId("test:reserved-food"), MISSION, HOME, FoodCatalog.BREAD, 1, Map.of(LOT, 1), ClaimPurpose.EXPEDITION_SUPPLY), FOOD);
        return ResourceStockState.fresh(owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME), resources, Map.of(OWNER, Set.of(ActorActivityKind.GROUP_MEMBER)),
                ResourceStockSources.fresh(List.of()), Map.of(asset.containerId(), asset));
    }
    private static TransportRest demand() { return new TransportRest(GUIDE, PACK, FOOD, PERSONAL, FoodCatalog.BREAD, Map.of(LOT, 2), Optional.empty()); }
    private static TransportReview.Input input(Fixture f, ResourceStockState stock, TransportReview.Inventory inventory, Optional<TransportRest> rest) {
        var original = f.input(Map.of(PACK, ZERO, GUIDE, END), Optional.empty()); var stocks = new HashMap<>(original.stocks()); stocks.put(stock.owner(), stock);
        return new TransportReview.Input(original.members(), stocks, Optional.empty(), inventory, Optional.empty(), 100, Optional.empty(), Optional.empty(), rest, false);
    }
    private static TransportOwnerState step(TransportOwnerState state, TransportReview.Input input) {
        var changed = TransportReview.review(state, input); if (changed.isPresent()) state = TransportOwnerCodec.event(TransportOwnerCodec.event(changed.orElseThrow())).apply(state);
        return TransportOwnerCodec.snapshot(TransportOwnerCodec.snapshot(state));
    }
    private static TransportOwnerState travelling(Fixture f) {
        var journey = new UnitGroup.Journey(END, List.of(ZERO, STEP, END), 2, Map.of(PACK, END, GUIDE, STEP));
        return f.state.working(f.offer.phase(TransportJob.Phase.TO_DESTINATION).journey(f.offer.group().start(1, journey)), Optional.empty());
    }
    @Test void sharedFoodMovesOnceToPersonalCustodyAndOriginalJourneyCanContinueAfterRest() {
        var f = new Fixture(); var state = travelling(f); var stock = stock(f.offer, false); var grants = state.job().orElseThrow().admissions();
        state = step(state, input(f, stock, TransportReview.Inventory.waiting(), Optional.of(demand())));
        assertTrue(state.job().orElseThrow().rest().isPresent()); assertTrue(state.job().orElseThrow().group().journey().isEmpty());
        assertEquals(2, stock.resources().accounts().get(FOOD).lotQuantities().get(LOT));
        var rest = demand().contact(new ActorContainerItemOrder(MISSION, GUIDE, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(FOOD, new ResourceCustody.Container(f.offer.asset().orElseThrow().containerId()), PERSONAL, new ResourceCustody.Actor(GUIDE),
                    Optional.empty(), FoodCatalog.BREAD, Map.of(LOT, 2)), new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(f.offer.asset().orElseThrow().containerId()),
                END, new ActorItemSlot.Pocket(0), state.job().orElseThrow().transition(), 1));
        state = step(state, input(f, stock, TransportReview.Inventory.waiting(), Optional.of(rest)));
        boolean transferred = false;
        for (int i = 0; i < 10 && (state.job().orElseThrow().rest().isPresent() || state.resource().isPresent()); i++) {
            var read = input(f, stock, TransportReview.Inventory.waiting(), Optional.empty()); var inventory = TransportReview.Inventory.waiting();
            if (state.resource().orElse(null) instanceof ResourceStockChange.Borrow access && stock.accepted(access)) {
                var transfer = new ResourceStockColdChange.MobileTransfer(stock.owner(), new OwnerOperationId(OWNER, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1), access,
                        read.members().get(GUIDE).cold().orElseThrow(), read.members().get(PACK).cold().orElseThrow(), f.offer.asset().orElseThrow().release(MISSION), f.offer.grant(PACK), rest.contact().orElseThrow());
                inventory = new TransportReview.Inventory(Optional.empty(), Optional.empty(), Optional.of(transfer), false);
            }
            state = step(state, input(f, stock, inventory, Optional.empty()));
            if (state.resource().isPresent()) {
                var request = state.resource().orElseThrow(); stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(ResourceStockCodec.event(ResourceStockCodec.event(request)))));
                assertSame(stock, stock.apply(request)); transferred |= request instanceof ResourceStockColdChange.MobileTransfer;
            }
        }
        assertTrue(transferred); assertTrue(state.resource().isEmpty()); assertTrue(stock.access().isEmpty()); assertTrue(state.job().orElseThrow().rest().isEmpty());
        assertEquals(grants, state.job().orElseThrow().admissions()); assertEquals(TransportJob.Phase.TO_DESTINATION, state.job().orElseThrow().phase());
        assertEquals(2, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD)); assertFalse(stock.resources().accounts().containsKey(FOOD));
        assertEquals(new ResourceCustody.Actor(GUIDE), stock.resources().accounts().get(PERSONAL).custody());
        var read = input(f, stock, TransportReview.Inventory.waiting(), Optional.empty());
        var journey = new UnitGroup.Journey(END, List.of(ZERO, STEP, END), 2, Map.of(PACK, END, GUIDE, STEP));
        state = step(state, new TransportReview.Input(read.members(), read.stocks(), Optional.of(journey), read.inventory(), read.refused(), read.tick()));
        assertEquals(journey, state.job().orElseThrow().group().journey().orElseThrow()); assertEquals(2, state.job().orElseThrow().group().goalOrdinal());
    }
    @Test void reservedSharedStockCannotPauseTheJourneyOrBeBorrowedAsPersonalProvisions() {
        var f = new Fixture(); var before = travelling(f); var stock = stock(f.offer, true);
        assertEquals(before, step(before, input(f, stock, TransportReview.Inventory.waiting(), Optional.of(demand()))));
        assertEquals(2, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD)); assertTrue(stock.access().isEmpty());
    }
}
