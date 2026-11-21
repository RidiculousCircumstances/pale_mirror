package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionProvisioning;
import java.util.*;
import org.junit.jupiter.api.Test;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.TransportJourneyTest.*;
import static org.junit.jupiter.api.Assertions.*;

class TransportSavedProvisionTest {
    @Test void detachingTheStoreDoesNotEraseCurrentFoodButACompetingClaimStillDoes() {
        var basis = new Fixture().offer;
        var box = new SubjectId("test:food-box"); var lot = new SubjectId("test:food-lot");
        var sourceAccount = new SubjectId("test:stored-food"); var carried = new SubjectId("test:carried-food");
        var endpoint = new ShipmentEndpoint.Storage(HOME, box, END, Optional.empty(), END);
        var stockOwner = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
        var from = (ResourceCustody.Container) endpoint.custody();
        var order = new ActorContainerItemOrder(MISSION, GUIDE, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(sourceAccount, from, carried, new ResourceCustody.Actor(GUIDE), Optional.empty(), FoodCatalog.BREAD, Map.of(lot, 1)),
                endpoint.pickupPort(), END, new ActorItemSlot.Pocket(0), 0, 1);
        var plan = new ExpeditionProvisioning.Plan(FoodCatalog.BREAD, 100, Map.of(GUIDE, new ExpeditionProvisioning.PersonalSupply(GUIDE, 1, 1)),
                0, 1, ExpeditionProvisioning.Transport.PACK_ANIMAL, ExpeditionProvisioning.Refusal.NONE);
        var job = new TransportJob(basis.id(), basis.requester(), basis.requestId(), basis.itinerary(), basis.group(), basis.admissions(), basis.releases(),
                basis.asset(), basis.home(), basis.source(), basis.destination(), plan, List.of(order), basis.cargo(), basis.cargoSlots(), TransportJob.Phase.PROVISIONING, 0, 1);
        var source = new ResourceStockSource(stockOwner, box, 1, ResourceStockSource.Phase.DETACHED, List.of(), ContainerExactImage.empty(stockOwner, box), Optional.empty(), 0, Optional.empty());
        var ledger = new FungibleResourceLedger(Map.of(lot, new ResourceLot(lot, HOME, FoodCatalog.BREAD, 1, "provisions", List.of())), Map.of(),
                Map.of(sourceAccount, new CustodyAccount(sourceAccount, from, Map.of(lot, 1), Map.of())), Map.of());
        var stock = ResourceStockState.fresh(stockOwner, ledger, Map.of(OWNER, Set.of(ActorActivityKind.GROUP_MEMBER)), ResourceStockSources.fresh(List.of(source)));
        assertTrue(TransportReview.currentProvision(job, stock, order), "saved food remains a valid manifest; transfer still needs its own COLD/HOT witness");
        var reserved = ledger.reserve(new ClaimAllocation(new SubjectId("test:other-claim"), new SubjectId("test:other-job"), HOME, FoodCatalog.BREAD, 1, Map.of(lot, 1), ClaimPurpose.EXPEDITION_SUPPLY), sourceAccount);
        var unavailable = ResourceStockState.fresh(stockOwner, reserved, stock.controllers(), stock.sources());
        assertFalse(TransportReview.currentProvision(job, unavailable, order), "a real competing allocation invalidates the same manifest");
    }
}
