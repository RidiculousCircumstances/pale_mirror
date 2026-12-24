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

    static Optional<LogisticsJob> proposal(WorkshopMap map, LogisticsOwnerState owner, ResourceStockState stock,
            CargoDeliveryNeed need, ResidentAuthorityState person, ActorBodyOwnerState body,
            KnownPedestrianRouteKnowledge geometry, Map<SubjectId, ExactEquipmentState> equipment) {
        if (need.payload() instanceof CargoDeliveryNeed.Material)
            return material(map, owner, stock, need, person, body, geometry);
        if (!(need.payload() instanceof CargoDeliveryNeed.Equipment requested)) return Optional.empty();
        var item = equipment.get(requested.item().subject());
        if (item == null || item.nativePending() || item.reservation().isPresent() || item.retired()
                || !item.owner().equals(requested.item()) || person.current().isPresent() || person.pending().isPresent()
                || !person.continuations().isEmpty() || !person.alive() || body.travel().isPresent()
                || owner.jobs().containsKey(person.owner().subject()) || need.remainingAfter(owner.jobs().values(), stock.allocations()).isEmpty())
            return Optional.empty();
        ShipmentEndpoint origin;
        ShipmentEndpoint receiver;
        if (need.route() instanceof CargoDeliveryNeed.Relocate route) {
            origin = route.pickup();
            receiver = route.receiving();
        } else if (need.route() instanceof CargoDeliveryNeed.Collect collection) {
            origin = collection.pickup();
            var warehouse = map.port(map.stores.getFirst());
            var provider = new EquipmentContainerMove.Storage(warehouse.container(), warehouse.surface(), warehouse.custody(),
                    EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS);
            var destination = EquipmentSourceAccess.returning(List.of(provider), item.item());
            if (destination.isEmpty()) return Optional.empty();
            receiver = destination.orElseThrow().container().storage().orElseThrow().endpoint();
        } else return Optional.empty();
        if (!(item.item().custody() instanceof InventoryCustody.ContainerSlot slot) ||
                !slot.containerId().equals(origin.containerId())) return Optional.empty();
        var at = body.body().location();
        var known = geometry.forProfile(at.navigationProfile());
        if (!known.clearStation(origin.station()) || !known.clearStation(receiver.station())) return Optional.empty();
        known.localPlaceBetween(map.home, at.supportingSurface(), origin.station());
        known.localPlaceBetween(map.home, origin.station(), receiver.station());
        return Optional.of(LogisticsJob.propose(owner.owner(), person, at, stock, need, need, origin, receiver,
                origin.station(), receiver.station(), Optional.empty(), java.util.function.UnaryOperator.identity()));
    }

    private static Optional<LogisticsJob> material(WorkshopMap map, LogisticsOwnerState owner, ResourceStockState stock,
            CargoDeliveryNeed request, ResidentAuthorityState person, ActorBodyOwnerState body,
            KnownPedestrianRouteKnowledge geometry) {
        if (request.route() instanceof CargoDeliveryNeed.Collect collect)
            return collect(map, owner, stock, request, collect, person, body, geometry);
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

    private static Optional<LogisticsJob> collect(WorkshopMap map, LogisticsOwnerState owner, ResourceStockState stock,
            CargoDeliveryNeed request, CargoDeliveryNeed.Collect route, ResidentAuthorityState person,
            ActorBodyOwnerState body, KnownPedestrianRouteKnowledge geometry) {
        var actor = person.owner().subject();
        if (!(route.pickup() instanceof ShipmentEndpoint.ProductionPort port) || !person.alive()
                || person.current().isPresent() || person.pending().isPresent() || !person.continuations().isEmpty()
                || body.travel().isPresent() || ActorConsumables.freePocket(stock.resources(), actor).isEmpty()
                || owner.jobs().containsKey(actor)) return Optional.empty();
        var left = request.remainingAfter(owner.jobs().values(), stock.allocations());
        if (left.isEmpty()) return Optional.empty();
        var demand = (CargoDeliveryNeed.Material) left.get().payload();
        var store = map.stores.getFirst();
        if (!ResourceStorageSelection.permits(store, map.home, demand.kind(), Set.of(ResourceStorageRole.WAREHOUSE)))
            return Optional.empty();
        var drop = store.storage().orElseThrow().endpoint();
        var stockKey = ContainerResourceAccounts.id(port.custody());
        var account = stock.resources().accounts().get(stockKey);
        if (account == null) return Optional.empty();
        var excluded = owner.unavailablePickupLots(account);
        long accessible = stock.allocations().pickupLimit(port.custody(), demand.kind(), Optional.empty());
        int free = FungibleResourceCustodySupport.unclaimedQuantity(stock.resources(), account.id(), map.home, demand.kind(), excluded);
        int quantity = Math.toIntExact(Math.min(accessible, Math.min(free, demand.quantity())));
        if (quantity == 0) return Optional.empty();
        var load = FungibleResourceCustodySupport.selectAtAccount(stock.resources(), account.id(), map.home,
                demand.kind(), quantity, excluded);
        if (load.isEmpty()) return Optional.empty();
        var location = body.body().location();
        var known = geometry.forProfile(location.navigationProfile());
        var possible = ProductionInteractionStations.potential(port.spec(), location.navigationProfile()).stream()
                .filter(known::clearStation).toList();
        if (!known.clearStation(drop.station()) || possible.isEmpty()) return Optional.empty();
        var routeToPickup = KnownPedestrianNavigation.plannedToAny(known.localPlaceRequest(map.home,
                location.supportingSurface(), possible, io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteExtent.COMPLETE));
        known.localPlaceBetween(map.home, routeToPickup.getLast(), drop.station());
        return Optional.of(LogisticsJob.propose(owner.owner(), person, location, stock, request, left.orElseThrow(),
                port, drop, routeToPickup.getLast(), drop.station(), load, java.util.function.UnaryOperator.identity()));
    }}
