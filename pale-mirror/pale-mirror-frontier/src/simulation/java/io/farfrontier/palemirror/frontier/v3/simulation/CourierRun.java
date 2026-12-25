package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.ResidentAuthorityRules;
import java.util.*;

/** Detached local COLD courier. The receiver can observe stock only through
 * its settlement's custody owner, including after a repeated owner request. */
final class CourierRun {
    private final WorkshopMap map;
    private final WorkshopHousehold household;
    private final CargoDeliveryNeed need;
    private final SettlementEconomyState economy;
    private final SubjectId actor;
    private final Map<SubjectId, ResidentAuthorityState> people;
    private final Map<SubjectId, ActorBodyOwnerState> bodies;
    private final Map<SubjectId, ExactEquipmentState> equipment;
    private final ResidentAuthorityRules rules;
    private final KnownPedestrianRouteKnowledge navigation;
    private final Map<SubjectId, ContainerRecord> endpoints = new TreeMap<>();
    private LogisticsOwnerState jobs;
    private ResourceStockState stock;

    CourierRun(WorkshopMap map, QuarryShift.StationDispatch published, QuarryShift.CourierOffer offer,
            Map<SubjectId, ResidentAuthorityState> people, Map<SubjectId, ActorBodyOwnerState> bodies,
            Map<SubjectId, ExactEquipmentState> equipment, ResidentAuthorityRules rules, KnownPedestrianRouteKnowledge geometry, WorkshopHousehold household) {
        this.household = household;
        this.map = map;
        this.people = people;
        this.bodies = bodies;
        this.equipment = equipment;
        this.rules = rules;
        this.navigation = geometry;
        this.need = offer.need();
        this.economy = offer.economy();
        this.jobs = offer.logistics();
        this.actor = jobs.jobs().keySet().iterator().next();
        this.stock = published.stock();
        for (var port : map.ports) endpoints.put(port.container().id(), port.container());
    }

    LogisticsJob job() { return jobs.jobs().get(actor); }
    ResourceStockState stock() { return stock; }
    SettlementEconomyState economy() { return economy; }
    boolean settled() { return jobs.jobs().isEmpty() && jobs.stock().isEmpty() && person().current().isEmpty(); }
    ActorBodyOwnerState body() { return bodies.get(actor); }
    ResidentAuthorityState person() { return people.get(actor); }

    private ActorBodyTravel.Vacancy vacancy() {
        return new ActorBodyTravel.Vacancy(body().body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
    }

    private void travel(ActorBodyOwnerEvent.Change change) {
        var before = body();
        var event = new ActorBodyOwnerEvent(before.body().owner(), new UUID(2, before.sequence() + 1), before.sequence(), change);
        bodies.put(actor, before.apply(event, map.world.bounds()));
    }

    private long depart(long now) {
        var location = body().body().location();
        var path = navigation.forProfile(location.navigationProfile()).localPlaceBetween(map.home, location.supportingSurface(), job().target());
        var order = new MovementOrder(job().id(), actor, job().phase().tag(), job().transition(),
                List.of(job().target()), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        var pace = ResidentWalkingPace.read(map.rules, person().profile().orElseThrow(), LocomotionMode.WALK);
        long edge = Math.max(1, (long) Math.ceil(1.0 / pace.blocksPerTick()));
        var grant = person().current().filter(active -> person().permitsActuation(active.execution())
                && active.execution().equals(job().admission().successor())).orElseThrow();
        var clock = new TimedKnownRoute(order, path, now, edge, grant.execution().generation());
        travel(new ActorBodyOwnerEvent.TravelStarted(new ActorBodyTravel(grant, clock, vacancy())));
        return clock.arrivalTick();
    }

    private ContainerExactImage snapshot(ResourceStockSource source) {
        var exact = new TreeMap<Integer, ContainerExactImage.Entry>();
        for (var state : equipment.values()) {
            if (state.nativePending()) throw new IllegalStateException("unpublished exact operation");
            state.currentItem().ifPresent(item -> {
                if (item.custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(source.container())
                        && exact.putIfAbsent(slot.slot(), new ContainerExactImage.Entry(state.owner(), item)) != null)
                    throw new IllegalStateException("duplicate custody");
            });
        }
        return new ContainerExactImage(stock.owner(), source.container(), exact);
    }

    private ColdContainerCapacity capacity(ResourceStockSource source) {
        var occupied = snapshot(source).slots().keySet();
        var publisher = map.owner(CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, map.home);
        return new ColdContainerCapacity(publisher, source, endpoints.get(source.container()).compartmentLayout(), occupied);
    }

    private Optional<ResourceStockColdChange.Transfer> interaction(ResourceStockColdChange.Actor witness) {
        var access = jobs.stock().filter(ResourceStockChange.Borrow.class::isInstance).filter(stock::accepted)
                .map(ResourceStockChange.Borrow.class::cast);
        if (access.isEmpty() || job().phase() != LogisticsJob.Phase.TAKE && job().phase() != LogisticsJob.Phase.PLACE
                || !body().body().location().supportingSurface().equals(job().target())) return Optional.empty();
        if (!(job().cargo() instanceof LogisticsJob.Materials)) return Optional.empty();
        var order = job().interaction();
        var source = stock.sources().containers().get(order.containerEndpoint().containerId());
        if (source == null || !source.permitsCold()) return Optional.empty();
        var limit = order.direction() == ActorContainerItemOrder.Direction.PLACE ? Optional.of(capacity(source))
                : Optional.<ColdContainerCapacity>empty();
        var kind = OwnerOperationId.Kind.RESOURCE_TRANSFER;
        long sequence = stock.operationSequences().getOrDefault(new ResourceStockState.Requester(jobs.owner(), kind), 0L) + 1;
        return Optional.of(new ResourceStockColdChange.Transfer(stock.owner(), new OwnerOperationId(jobs.owner(), kind, sequence),
                access.get(), witness, order, source, limit));
    }

    private Optional<ExactEquipmentChange> exactVisit(LogisticsJob.Equipment cargo) {
        var item = equipment.get(cargo.item().subject());
        if (cargo.pending().isPresent() || cargo.reservation().isEmpty() || item.nativePending()
                || body().travel().isPresent() || !body().body().location().supportingSurface().equals(job().target())
                || job().phase() != LogisticsJob.Phase.TAKE && job().phase() != LogisticsJob.Phase.PLACE) return Optional.empty();
        var grant = person().current().filter(w -> person().permitsActuation(w.execution()));
        boolean taking = job().phase() == LogisticsJob.Phase.TAKE;
        var endpoint = taking ? cargo.pickup() : cargo.receiving();
        var source = stock.sources().containers().get(endpoint.containerId());
        if (grant.isEmpty() || source == null || !source.permitsCold()) return Optional.empty();
        return ColdEquipmentUse.plan(stock, item, cargo.reservation().get(), grant.get(), endpoint, taking, body(),
                vacancy(), endpoints.get(source.container()), capacity(source), snapshot(source));
    }

    private boolean deliverExact(LogisticsJob.Equipment cargo, long now) {
        var item = equipment.get(cargo.item().subject());
        var command = cargo.pending().orElse(null);
        if (command == null || item.lastAccepted().equals(Optional.of(command)) || item.coldUse().accepted(command)) return false;
        var changed = item.apply(command);
        equipment.put(cargo.item().subject(), changed);
        if (command instanceof ColdEquipmentUse.Prepared proposal) {
            var claim = proposal.source();
            var container = claim.source().container();
            stock = household.book.apply(stock, new ResourceStockSourceChange.ColdHeld(claim.source(), claim.operation(), claim), now);
            var held = stock.sources().containers().get(container);
            var lease = held.coldLease().orElseThrow();
            var executed = changed.apply(new ColdEquipmentUse.Applied(proposal, lease));
            equipment.put(cargo.item().subject(), executed);
            var release = new OwnerOperationId(item.owner(), OwnerOperationId.Kind.CONTAINER_COLD_RELEASE, claim.operation().sequence());
            stock = household.book.apply(stock, new ResourceStockSourceChange.ColdReleased(held, release, lease), now);
            equipment.put(cargo.item().subject(), executed.apply(new ColdEquipmentUse.Closed(proposal, true)));
        }
        return true;
    }

    private void authority(ResidentAuthorityChange request) {
        var state = person();
        if (!rules.admits(state, request)) throw new IllegalStateException("declined courier grant");
        state = new ResidentAuthorityEvent.Opened(request).apply(state);
        if (request instanceof ResidentAuthorityChange.Release) {
            if (jobs.stock().isPresent() || body().travel().isPresent())
                throw new IllegalStateException("outstanding stock or movement at release");
            vacancy().require(body().body());
            for (var ack : List.of(
                    new ResidentAuthorityChange.Checkpoint(request, ResidentAuthorityChange.Party.ACTIVITY, jobs.owner()),
                    new ResidentAuthorityChange.Checkpoint(request, ResidentAuthorityChange.Party.PHYSICAL, body().body().owner()))) {
                if (!rules.admits(state, ack)) throw new IllegalStateException("foreign release");
                state = new ResidentAuthorityEvent.Checkpointed(ack).apply(state);
            }
        }
        if (!rules.completes(state)) throw new IllegalStateException("authority is waiting for its predecessor");
        people.put(actor, new ResidentAuthorityEvent.Completed(request).apply(state));
    }

    record Result(long tick, long wake, String action, String phase, long revision, long custodyRevision,
            long locationRevision, String actor, int carrying, int atPort) { }

    private Result transition(long at, long wake, String action) {
        if (need.payload() instanceof CargoDeliveryNeed.Equipment exact) {
            var custody = equipment.get(exact.item().subject()).item().custody();
            boolean held = custody.equals(new InventoryCustody.Actor(actor));
            var destination = need.route() instanceof CargoDeliveryNeed.Relocate delivery
                    ? delivery.receiving().containerId() : map.warehouse;
            boolean placed = custody instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(destination);
            return new Result(at, wake, action, job() == null ? "RELEASED" : job().phase().name(), jobs.revision(), stock.revision(),
                    body().sequence(), actor.value(), held ? 1 : 0, placed ? 1 : 0);
        }
        var request = (CargoDeliveryNeed.Material) need.payload();
        ResourceCustody destination = need.materialDestination().<ResourceCustody>map(value -> value)
                .orElseGet(() -> new ResourceCustody.Container(map.warehouse));
        return new Result(at, wake, action, job() == null ? "RELEASED" : job().phase().name(), jobs.revision(), stock.revision(),
                body().sequence(), actor.value(), quantity(new ResourceCustody.Actor(actor), request.kind()), quantity(destination, request.kind()));
    }

    private int quantity(ResourceCustody custody, String item) {
        return stock.resources().accounts().values().stream().filter(account -> account.custody().equals(custody))
                .flatMap(account -> account.lotQuantities().entrySet().stream())
                .filter(entry -> stock.resources().lots().get(entry.getKey()).itemKind().equals(item))
                .mapToInt(Map.Entry::getValue).sum();
    }

    Result advance(long now) {
        if (body().travel().isPresent()) {
            var expected = body().travel().orElseThrow();
            var route = (TimedKnownRoute) expected.journey();
            if (!route.arrivedBy(now)) return transition(now, route.arrivalTick(), "IN_TRANSIT");
            travel(new ActorBodyOwnerEvent.TravelCheckpointed(expected, now, route.indexAt(now)));
            return transition(now, now, "ARRIVED");
        }
        if (jobs.stock().filter(op -> !stock.accepted(op)).isPresent()) {
            var command = jobs.stock().orElseThrow();
            stock = household.book.apply(stock, command, now);
            return transition(now, now, command.operation().kind().name());
        }
        if (job().phase() == LogisticsJob.Phase.ADMITTING && person().current().isEmpty()) {
            authority(job().admission());
            return transition(now, now, "GRANT");
        }
        if (job().release().isPresent() && person().current().isPresent()) {
            authority(job().release().orElseThrow());
            return transition(now, now, "RELEASE");
        }
        var cargo = Optional.of(job().cargo()).filter(LogisticsJob.Equipment.class::isInstance).map(LogisticsJob.Equipment.class::cast);
        if (cargo.isPresent() && deliverExact(cargo.orElseThrow(), now)) return transition(now, now, "EXACT_CUSTODY");
        var witness = new ResourceStockColdChange.Actor(body(), vacancy());
        var input = new LogisticsReview.Input(person(), body(), stock, economy, Optional.empty(), Optional.empty(),
                Optional.of(witness), interaction(witness), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), cargo.map(unit -> equipment.get(unit.item().subject())), cargo.flatMap(this::exactVisit),
                Optional.empty(), Optional.empty(), false, cargo.isEmpty() && need.materialDestination().isPresent() ? Optional.of(need) : Optional.empty(),
                now, LogisticsReview.Receiving.READY, Optional.empty(), true);
        var result = LogisticsReview.review(jobs, input);
        if (result.change().isPresent()) {
            jobs = result.change().orElseThrow().apply(jobs);
            return transition(now, now, "DELIVERY_REVIEW");
        }
        if (result.dependency().filter(wait -> wait.reason() == LogisticsReview.WaitReason.MOVEMENT).isPresent())
            return transition(now, depart(now), "DEPART");
        throw new IllegalStateException("blocked courier " + result);
    }
}
