package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;

/** Small-map dispatch, restricted to a single fungible request from one
 * declared warehouse. A blocked approach or a missing lot leaves demand open. */
final class CourierProposal {
    private CourierProposal() { }

    static Optional<LogisticsJob> material(WorkshopMap map, LogisticsOwnerState owner, ResourceStockState stock,
            CargoDeliveryNeed request, ResidentAuthorityState person, ActorBodyOwnerState body,
            KnownPedestrianRouteKnowledge geometry) {
        if (!(request.payload() instanceof CargoDeliveryNeed.Material material)
                || !(request.route() instanceof CargoDeliveryNeed.Supply leg)) return Optional.empty();
        var receiving = leg.receiving();
        if (!(receiving instanceof ShipmentEndpoint.ProductionPort port) || !person.alive() || person.current().isPresent()
                || person.pending().isPresent() || !person.continuations().isEmpty() || body.travel().isPresent()) return Optional.empty();
        var actor = person.owner().subject();
        if (ActorConsumables.freePocket(stock.resources(), actor).isEmpty() || owner.jobs().containsKey(actor)) return Optional.empty();
        var need = request.remainingAfter(owner.jobs().values(), stock.allocations());
        if (need.isEmpty()) return Optional.empty();
        var current = (CargoDeliveryNeed.Material) need.orElseThrow().payload();
        var source = OwnedStockAvailability.withdrawable(map.world, map.home, stock.resources(), map.stores, material.kind(), true);
        if (source.size() > 1) throw new UnsupportedOperationException("multi-source courier requires route competition");
        if (source.isEmpty()) return Optional.empty();
        var declared = source.getFirst();
        var pickup = declared.endpoint();
        var purpose = stock.allocations().purpose(request.requester(), receiving.custody(), material.kind());
        var allowed = stock.allocations().pickupLimit(pickup.custody(), material.kind(), purpose);
        var account = stock.resources().accounts().get(declared.accountId());
        var excluded = owner.unavailablePickupLots(account);
        int available = FungibleResourceCustodySupport.unclaimedQuantity(stock.resources(), account.id(), map.home, current.kind(), excluded);
        int limit = (int) Math.min(Math.min(current.quantity(), available), allowed);
        if (limit <= 0) return Optional.empty();
        var portion = FungibleResourceCustodySupport.selectAtAccount(stock.resources(), account.id(), map.home,
                current.kind(), limit, excluded);
        if (portion.isEmpty()) return Optional.empty();
        var location = body.body().location();
        var profile = location.navigationProfile();
        var known = geometry.forProfile(profile);
        var points = ProductionInteractionStations.potential(port.spec(), profile).stream().filter(known::clearStation).toList();
        if (!known.clearStation(pickup.station()) || points.isEmpty()) return Optional.empty();
        known.localPlaceBetween(map.home, location.supportingSurface(), pickup.station());
        var planned = KnownPedestrianNavigation.plannedToAny(known.localPlaceRequest(map.home, pickup.station(), points,
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteExtent.COMPLETE));
        return Optional.of(LogisticsJob.propose(owner.owner(), person, location, stock, request, need.get(), pickup,
                receiving, pickup.station(), planned.getLast(), portion, java.util.function.UnaryOperator.identity()));
    }
}
