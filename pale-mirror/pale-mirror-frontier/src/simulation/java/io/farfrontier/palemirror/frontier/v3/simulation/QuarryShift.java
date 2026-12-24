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
import java.util.*;

/** One offline mining round. Position and item are read again at each owner review. */
final class QuarryShift {
    private final WorkshopMap map;
    private final SettlementEconomyState economy;
    private final KnownPedestrianRouteKnowledge navigation;
    private final EquipmentContainerMove.Storage source;
    private final Map<SubjectId, ResidentAuthorityState> people = new TreeMap<>();
    private final Map<SubjectId, ActorBodyOwnerState> bodies = new TreeMap<>();
    private final Map<SubjectId, ExactEquipmentState> items = new TreeMap<>();
    private ResourceStockState stock;
    private ExtractionOwnerState extraction;
    private long tick;

    QuarryShift(WorkshopMap map, WorkshopReview review) {
        this.map = map;
        this.stock = review.stock();
        this.economy = review.economy();
        this.extraction = map.mine;
        var geometry = FrontierWorldState.initial(map.world);
        navigation = KnownPedestrianRouteKnowledge.forPublicJourney(geometry, map.home, List.of());
        map.tools.forEach(item -> items.put(item.owner().subject(), item));
        int offset = 0;
        for (var profile : map.living) {
            var id = profile.id();
            var owner = map.owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, id);
            people.put(id, ResidentAuthorityState.vacant(owner, Map.of(extraction.owner(), Set.of(ActorActivityKind.EXTRACTION)))
                    .withInitialProfile(profile));
            var physical = map.owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, id);
            var start = map.floor.offset(-8, 0, offset++);
            if (!navigation.clearStation(start)) throw new IllegalArgumentException("blocked start " + start);
            var location = ActorLocation.standingOn(start, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER);
            bodies.put(id, new ActorBodyOwnerState(new ActorBodyState(physical, location, FencedRecoveryState.empty()), Optional.empty()));
        }
        var provider = new SubjectId("provider:offline-cold");
        var custody = new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(map.warehouse), map.warehouse, provider,
                1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
        var surface = new ContainerSurface(map.warehouse, map.floor.support().offset(0, 1, -1), ContainerSurfaceStatus.ACTIVE);
        source = new EquipmentContainerMove.Storage(map.stores.getFirst(), surface, custody,
                EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS);
        tick = SettlementDailySchedule.from(map.rules.residentLife()).segments().stream()
                .filter(segment -> segment.window() == SettlementDailySchedule.Window.WORK)
                .findFirst().orElseThrow().startInclusive();
    }

    ExtractionOwnerState state() { return extraction; }

    boolean offer() {
        var selection = new MiningProductionRequests.Selection(stock, extraction);
        var cuts = selection.advance().orElseThrow();
        for (var person : people.values()) {
            var id = person.owner().subject();
            var body = bodies.get(id);
            if (!OwnedMiningWork.eligible(map.rules, extraction, economy, map.activity, person, body != null, tick)) continue;
            var from = body.body().location().supportingSurface();
            var knowledge = navigation.forProfile(UnitNavigationProfile.VILLAGER);
            for (var cut : cuts) {
                if (cut.source().surface().filter(view -> view.permitsCold(cut.source().deposit())).isEmpty()) continue;
                for (var key : selection.quotedTools(cut)) {
                    var tool = items.get(key);
                    if (tool == null || tool.retired() || tool.nativePending() || tool.reservation().isPresent()) continue;
                    var use = selection.bind(person.profile().orElseThrow(), tool.item(), map.rules,
                            cut.source().deposit().site().id(), cut.cell().id(), cut.targetCell());
                    var endpoint = EquipmentSourceAccess.pickup(source, tool.item(), map.world);
                    if (use.isEmpty() || endpoint.isEmpty()) continue;
                    var destination = source.container().storage().orElseThrow().endpoint();
                    var stations = EquipmentSourceAccess.pickupContacts(source, endpoint.get()).stream().filter(knowledge::clearStation).toList();
                    if (stations.isEmpty()) continue;
                    try {
                        var path = KnownPedestrianNavigation.plannedToAny(knowledge.localPlaceRequest(map.home, from, stations, PedestrianRouteExtent.COMPLETE));
                        var pickup = endpoint.get().withStation(path.getLast());
                        var station = cut.cell().workstation();
                        knowledge.localPlaceBetween(map.home, pickup.station(), station);
                        knowledge.withTaskExclusions(Set.of(new SurfaceAnchor(cut.cell().source())))
                                .localPlaceBetween(map.home, station, destination.station());
                        var slot = (InventoryCustody.ContainerSlot) tool.item().custody();
                        var offer = OwnedMiningWork.proposal(map.rules, extraction, person, tool, cut, use.get(), pickup,
                                destination, slot, from, tick);
                        if (review(offer, person, body, tool)) return true;
                    } catch (KnownPedestrianNavigation.RouteUnavailable blocked) {
                        if (blocked.awaitable()) throw blocked;
                    }
                }
            }
        }
        return false;
    }

    private boolean review(MiningJob offer, ResidentAuthorityState person, ActorBodyOwnerState body, ExactEquipmentState tool) {
        return review(offer, person, body, tool, Optional.empty());
    }

    private boolean review(MiningJob offer, ResidentAuthorityState person, ActorBodyOwnerState body, ExactEquipmentState tool,
            Optional<ExactEquipmentChange> toolAction) {
        var id = person.owner().subject();
        var vacancy = new ActorBodyTravel.Vacancy(body.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        var witness = body.travel().isEmpty() ? Optional.of(new OwnedWorkEffect.ColdResult(body, vacancy))
                : Optional.<OwnedWorkEffect.ColdResult>empty();
        var current = extraction.jobs().get(id);
        var effect = Optional.<MiningJob.Execution>empty();
        if (current != null && current.phase() == MiningJob.Phase.WORK && current.work().orElseThrow().progress().complete()
                && current.stock().filter(stock::accepted).isPresent() && witness.isPresent()) {
            effect = OwnedMiningWork.cold(map.rules, extraction, current, grant(), tool, stock, witness.orElseThrow());
        }
        var order = current != null && current.phase() == MiningJob.Phase.DRAIN && current.stock().isEmpty()
                ? destination() : Optional.<ActorContainerItemOrder>empty();
        var deposit = Optional.<ResourceStockColdChange.Transfer>empty();
        if (current != null && current.phase() == MiningJob.Phase.DEPOSIT && witness.isPresent()
                && current.stock().filter(ResourceStockChange.Borrow.class::isInstance).filter(stock::accepted).isPresent()) {
            var delivery = current.delivery().orElseThrow();
            if (body.body().location().supportingSurface().equals(delivery.station()) && warehouse().permitsCold()) {
                var op = OwnerOperationId.Kind.RESOURCE_TRANSFER;
                var key = new ResourceStockState.Requester(extraction.owner(), op);
                deposit = Optional.of(new ResourceStockColdChange.Transfer(stock.owner(),
                        new OwnerOperationId(extraction.owner(), op, stock.operationSequences().getOrDefault(key, 0L) + 1),
                        MiningJob.access(current.stock().orElseThrow()), new ResourceStockColdChange.Actor(body, vacancy),
                        delivery, warehouse(), Optional.of(capacity(image()))));
            }
        }
        var input = new MiningWorkReview.Input(id, Optional.ofNullable(extraction.jobs().get(id)), person, body, economy, tool,
                stock, Optional.empty(), witness, Optional.ofNullable(offer), toolAction, effect,
                order, Optional.empty(), deposit, false,
                OrdinaryWorkReadiness.admission(map.rules, map.activity, person.profile().orElseThrow(), tick).permitted(), tick, Optional.empty());
        var event = MiningWorkReview.review(extraction, map.rules, input);
        event.ifPresent(change -> extraction = change.apply(extraction));
        return event.isPresent();
    }

    MiningJob job() { return extraction.jobs().values().iterator().next(); }
    long now() { return tick; }
    ActorBodyOwnerState body() { return bodies.get(job().actor()); }
    ExactEquipmentState tool() { return items.get(job().toolClaim().target().subject()); }
    ResidentAuthorityState authority() { return people.get(job().actor()); }
    ResidentAuthorityState.Grant grant() { return job().activeGrant(authority()).orElseThrow(); }

    private ActorBodyTravel.Vacancy vacancy() {
        return new ActorBodyTravel.Vacancy(body().body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
    }

    private void move(ActorBodyOwnerEvent.Change effect) {
        var current = body();
        var operation = new UUID(1, current.sequence() + 1);
        var event = new ActorBodyOwnerEvent(current.body().owner(), operation, current.sequence(), effect);
        bodies.put(job().actor(), current.apply(event, map.world.bounds()));
    }

    private long depart() {
        var from = body().body().location().supportingSurface();
        var order = job().movementOrder().orElseThrow();
        var destination = job().goal().orElseThrow();
        var path = navigation.forProfile(body().body().location().navigationProfile()).localPlaceBetween(map.home, from, destination);
        var pace = ResidentWalkingPace.read(map.rules, authority().profile().orElseThrow(), LocomotionMode.WALK);
        long edge = Math.max(1, (long) Math.ceil(1.0 / pace.blocksPerTick()));
        var clock = new TimedKnownRoute(order, path, tick, edge, grant().execution().generation());
        move(new ActorBodyOwnerEvent.TravelStarted(new ActorBodyTravel(grant(), clock, vacancy())));
        return clock.arrivalTick();
    }

    boolean update() { return review(null, authority(), body(), tool()); }

    void admit() {
        var actor = job().actor();
        var acquire = job().admission();
        var opened = new ResidentAuthorityEvent.Opened(acquire).apply(authority());
        people.put(actor, opened);
        if (opened.pending().orElseThrow().ready()) people.put(actor, new ResidentAuthorityEvent.Completed(acquire).apply(opened));
        if (!update()) throw new IllegalStateException("admission is waiting for grant");
        var claim = job().toolRequest().orElseThrow();
        items.put(claim.target().subject(), tool().apply(claim));
        if (!update()) throw new IllegalStateException("reservation is awaiting response");
    }

    long startJourney() {
        if (body().travel().isPresent()) throw new IllegalStateException("physical owner already moving");
        return depart();
    }

    void through(long atTick) {
        if (atTick < tick) throw new IllegalArgumentException("time regression");
        tick = atTick;
        body().travel().ifPresent(travel -> {
            var path = (TimedKnownRoute) travel.journey();
            if (path.arrivedBy(tick)) move(new ActorBodyOwnerEvent.TravelCheckpointed(travel, tick, path.indexAt(tick)));
        });
    }

    private ResourceStockSource warehouse() { return stock.sources().containers().get(map.warehouse); }

    private ContainerExactImage image() {
        var entries = new TreeMap<Integer, ContainerExactImage.Entry>();
        for (var state : items.values()) {
            if (state.nativePending()) throw new IllegalStateException("equipment owner still holds a native transfer");
            state.currentItem().ifPresent(item -> {
                if (item.custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(map.warehouse)
                        && entries.putIfAbsent(slot.slot(), new ContainerExactImage.Entry(state.owner(), item)) != null)
                    throw new IllegalStateException("duplicate exact custody");
            });
        }
        return new ContainerExactImage(stock.owner(), map.warehouse, entries);
    }

    private ColdContainerCapacity capacity(ContainerExactImage exact) {
        return new ColdContainerCapacity(map.owner(CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, map.home),
                warehouse(), ContainerCompartmentLayout.stock(source.container().slotCount()), exact.slots().keySet());
    }

    ColdEquipmentUse.Prepared requestTool() {
        var snapshot = image();
        var actor = new OwnedWorkEffect.ColdResult(body(), vacancy());
        var message = OwnedMiningWork.coldTool(job(), grant(), tool(), actor, stock, capacity(snapshot), snapshot).orElseThrow();
        if (!review(null, authority(), body(), tool(), Optional.of(message)))
            throw new IllegalStateException("mining owner declined equipment visit");
        return message;
    }

    private void toolChange(ExactEquipmentChange command) {
        items.put(command.target().subject(), tool().apply(command));
    }

    void transferTool(ColdEquipmentUse.Prepared request) {
        if (!job().toolRequest().equals(Optional.of(request))) throw new IllegalStateException("stale tool visit");
        if (tool().coldUse().accepted(request)) return;
        var operation = request.source().operation();
        toolChange(request);
        stock = stock.apply(new ResourceStockSourceChange.ColdHeld(warehouse(), operation, request.source()));
        var lease = warehouse().coldLease().orElseThrow();
        toolChange(new ColdEquipmentUse.Applied(request, lease));
        var release = new OwnerOperationId(operation.producer(), OwnerOperationId.Kind.CONTAINER_COLD_RELEASE, operation.sequence());
        stock = stock.apply(new ResourceStockSourceChange.ColdReleased(warehouse(), release, lease));
        toolChange(new ColdEquipmentUse.Closed(request, true));
    }

    ResourceStockState ledger() { return stock; }

    void respondStock() {
        var request = job().stock().orElseThrow();
        if (!stock.accepted(request)) stock = stock.apply(request);
    }

    void confirmCut() {
        var result = job().work().orElseThrow().completed().orElseThrow();
        if (result.output().filter(value -> !stock.accepted(value)).isPresent() ||
                !tool().lastWork().equals(Optional.of(result.tool()))) return;
        extraction = new ExtractionOwnerState.ChildApplied(job(), tick).apply(extraction);
    }

    void confirmTool() {
        var result = job().work().orElseThrow().completed().orElseThrow();
        toolChange(result.tool());
    }

    void confirmStock() {
        var result = job().work().orElseThrow().completed().orElseThrow();
        result.output().filter(request -> !stock.accepted(request)).ifPresent(request -> stock = stock.apply(request));
    }

    void acknowledgeCut() {
        var active = job();
        if (active.phase() != MiningJob.Phase.ACKNOWLEDGE || active.work().orElseThrow().execution().orElseThrow().cold().isEmpty())
            throw new IllegalStateException("expected a completed cold operation");
        var next = OwnedMiningWork.acknowledged(map.rules, extraction, active, tool(), stock, authority().profile(),
                List.copyOf(items.values()), tick);
        extraction = new ExtractionOwnerState.JobChanged(active.actor(), Optional.of(active), Optional.of(next)).apply(extraction);
    }

    private Optional<ActorContainerItemOrder> destination() {
        var cargo = stock.resources().accounts().get(job().cargoAccount());
        if (cargo == null || cargo.lotQuantities().isEmpty() || !warehouse().permitsCold()) return Optional.empty();
        var first = cargo.lotQuantities().keySet().iterator().next();
        var kind = stock.resources().lots().get(first).itemKind();
        var destination = new ResourceCustody.Container(map.warehouse);
        var count = cargo.lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
        if (!ResourceStorageSelection.permits(source.container(), map.home, kind, Set.of(ResourceStorageRole.WAREHOUSE))
                || capacity(image()).remaining(stock.resources(), destination, kind) < count) return Optional.empty();
        var station = source.container().storage().orElseThrow().endpoint().station();
        var from = body().body().location().supportingSurface();
        navigation.localPlaceBetween(map.home, from, station);
        var order = new ActorContainerItemOrder(job().id(), job().actor(), ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(cargo.id(), cargo.custody(), ContainerResourceAccounts.id(destination),
                        destination, Optional.empty(), kind, cargo.lotQuantities()),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(map.warehouse), station,
                cargo.actorPresentation().orElseThrow(), job().admission().operation().sequence(), 1);
        return Optional.of(order);
    }

    void respondTool() {
        toolChange(job().toolRequest().orElseThrow());
    }
}
