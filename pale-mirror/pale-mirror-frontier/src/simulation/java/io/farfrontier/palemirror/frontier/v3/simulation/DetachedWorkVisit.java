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
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.ResidentAuthorityRules;
import java.util.*;

/** Single warehouse COLD work visit. The domain keeps the tool request, work, and
 * job. This adapter only moves a granted body or closes its published custody. */
abstract class DetachedWorkVisit {
    protected final WorkshopMap map;
    protected final WorkshopHousehold household;
    protected final Map<SubjectId, ResidentAuthorityState> people;
    protected final Map<SubjectId, ActorBodyOwnerState> bodies;
    protected final Map<SubjectId, ExactEquipmentState> tools;
    protected final ResidentAuthorityRules policy;
    protected final KnownPedestrianRouteKnowledge geometry;
    protected final ResourceStockGenesis.Source warehouse;
    protected SubjectId worker;
    protected SubjectId implement;
    protected ResourceStockState stock;
    protected long tick;

    DetachedWorkVisit(WorkshopMap map, WorkshopHousehold household, QuarryShift.StationDispatch plan, Map<SubjectId, ResidentAuthorityState> people,
            Map<SubjectId, ActorBodyOwnerState> bodies, Map<SubjectId, ExactEquipmentState> tools,
            ResidentAuthorityRules policy, KnownPedestrianRouteKnowledge geometry, long now) {
        this.map = map;
        this.household = household;
        this.people = people;
        this.bodies = bodies;
        this.tools = tools;
        this.policy = policy;
        this.geometry = geometry;
        tick = now;
        stock = plan.stock();
        warehouse = map.port(map.stores.getFirst());
    }

    protected ActorBodyOwnerState body() { return bodies.get(worker); }
    protected ResidentAuthorityState person() { return people.get(worker); }
    protected ExactEquipmentState item() { return tools.get(implement); }
    protected ActorBodyTravel.Vacancy vacancy() {
        return new ActorBodyTravel.Vacancy(body().body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
    }
    protected void move(ActorBodyOwnerEvent.Change command) {
        var initial = body();
        var operation = new ActorBodyOwnerEvent(initial.body().owner(), new UUID(4, initial.sequence() + 1), initial.sequence(), command);
        bodies.put(worker, initial.apply(operation, map.world.bounds()));
    }

    protected ContainerExactImage inventory() {
        var entries = new TreeMap<Integer, ContainerExactImage.Entry>();
        for (var state : tools.values()) {
            if (state.nativePending()) throw new IllegalStateException("container has an unpublished native effect");
            if (state.currentItem().map(ExactItemStack::custody).orElse(null) instanceof InventoryCustody.ContainerSlot port
                    && port.containerId().equals(map.warehouse) && entries.putIfAbsent(port.slot(), new ContainerExactImage.Entry(state.owner(), state.item())) != null)
                throw new IllegalStateException("duplicate exact custody");
        }
        return new ContainerExactImage(stock.owner(), map.warehouse, entries);
    }

    protected ColdContainerCapacity capacity(ContainerExactImage current) {
        return new ColdContainerCapacity(map.owner(CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, map.home),
                stock.sources().containers().get(map.warehouse), warehouse.container().compartmentLayout(), current.slots().keySet());
    }

    protected Optional<ActorContainerItemOrder> targetStore(SubjectId cargoAccount, SubjectId taskId, long requestSequence) {
        var cargo = stock.resources().accounts().get(cargoAccount);
        var store = stock.sources().containers().get(map.warehouse);
        if (cargo == null || cargo.lotQuantities().isEmpty() || !store.permitsCold()) return Optional.empty();
        var kind = stock.resources().lots().get(cargo.lotQuantities().keySet().iterator().next()).itemKind();
        var destination = new ResourceCustody.Container(map.warehouse);
        int quantity = cargo.lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
        if (!cargo.claimQuantities().isEmpty()
                || !ResourceStorageSelection.permits(warehouse.container(), map.home, kind, Set.of(ResourceStorageRole.WAREHOUSE))
                || capacity(inventory()).remaining(stock.resources(), destination, kind) < quantity) return Optional.empty();
        var station = warehouse.container().storage().orElseThrow().endpoint().station();
        geometry.localPlaceBetween(map.home, body().body().location().supportingSurface(), station);
        return Optional.of(new ActorContainerItemOrder(taskId, worker, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(cargo.id(), cargo.custody(), ContainerResourceAccounts.id(destination),
                        destination, Optional.empty(), kind, cargo.lotQuantities()),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(map.warehouse), station,
                cargo.actorPresentation().orElseThrow(), requestSequence, 1));
    }

    protected Optional<ResourceStockColdChange.Transfer> handoff(CanonicalOwnerId owner, ActorContainerItemOrder delivery,
            Optional<ResourceStockChange.Borrow> access) {
        if (body().travel().isPresent() || !body().body().location().supportingSurface().equals(delivery.station())
                || !stock.sources().containers().get(map.warehouse).permitsCold()) return Optional.empty();
        if (access.isEmpty()) return Optional.empty();
        var kind = OwnerOperationId.Kind.RESOURCE_TRANSFER;
        var sequence = stock.operationSequences().getOrDefault(new ResourceStockState.Requester(owner, kind), 0L) + 1;
        return Optional.of(new ResourceStockColdChange.Transfer(stock.owner(), new OwnerOperationId(owner, kind, sequence),
                access.orElseThrow(), new ResourceStockColdChange.Actor(body(), vacancy()), delivery,
                stock.sources().containers().get(map.warehouse), Optional.of(capacity(inventory()))));
    }

    protected long depart(ResidentAuthorityState.Grant grant, MovementOrder order, SurfaceAnchor target) {
        var here = body().body().location();
        var path = geometry.forProfile(here.navigationProfile()).localPlaceBetween(map.home, here.supportingSurface(), target);
        var pace = ResidentWalkingPace.read(map.rules, person().profile().orElseThrow(), LocomotionMode.WALK);
        var motion = new TimedKnownRoute(order, path, tick, Math.max(1L, (long) Math.ceil(1.0 / pace.blocksPerTick())), grant.execution().generation());
        move(new ActorBodyOwnerEvent.TravelStarted(new ActorBodyTravel(grant, motion, vacancy())));
        return motion.arrivalTick();
    }

    protected void authorize(ResidentAuthorityChange request, CanonicalOwnerId controller, boolean loanOpen) {
        if (!policy.admits(person(), request)) throw new IllegalStateException("work controller not admitted");
        var active = new ResidentAuthorityEvent.Opened(request).apply(person());
        if (request instanceof ResidentAuthorityChange.Release) {
            if (loanOpen || body().travel().isPresent() || item().reservation().isPresent()
                    || item().item().custody().equals(new InventoryCustody.Actor(worker)))
                throw new IllegalStateException("work release while visit has custody");
            vacancy().require(body().body());
            for (var ack : List.of(
                    new ResidentAuthorityChange.Checkpoint(request, ResidentAuthorityChange.Party.ACTIVITY, controller),
                    new ResidentAuthorityChange.Checkpoint(request, ResidentAuthorityChange.Party.PHYSICAL, body().body().owner()))) {
                if (!policy.admits(active, ack)) throw new IllegalStateException("foreign work checkpoint");
                active = new ResidentAuthorityEvent.Checkpointed(ack).apply(active);
            }
        }
        if (!policy.completes(active)) throw new IllegalStateException("work claim still waits for its predecessor");
        people.put(worker, new ResidentAuthorityEvent.Completed(request).apply(active));
    }

    protected boolean deliver(ExactEquipmentChange action) {
        var state = item();
        if (state.lastAccepted().equals(Optional.of(action)) || state.coldUse().accepted(action)) return false;
        tools.put(implement, state.apply(action));
        if (action instanceof ColdEquipmentUse.Prepared request) {
            var storage = request.source().source();
            var op = request.source().operation();
            stock = household.book.apply(stock, new ResourceStockSourceChange.ColdHeld(storage, op, request.source()), tick);
            var current = stock.sources().containers().get(storage.container());
            var loan = current.coldLease().orElseThrow();
            tools.put(implement, item().apply(new ColdEquipmentUse.Applied(request, loan)));
            var release = new OwnerOperationId(request.target(), OwnerOperationId.Kind.CONTAINER_COLD_RELEASE, op.sequence());
            stock = household.book.apply(stock, new ResourceStockSourceChange.ColdReleased(current, release, loan), tick);
            tools.put(implement, item().apply(new ColdEquipmentUse.Closed(request, true)));
        }
        return true;
    }
}
