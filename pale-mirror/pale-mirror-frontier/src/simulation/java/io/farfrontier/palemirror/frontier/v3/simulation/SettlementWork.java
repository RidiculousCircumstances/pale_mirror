package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** Shared COLD publication protocol, with routes and custody determined by the active owner job. */
abstract class SettlementWork {
    protected final TurnQueue queue;
    protected final SettlementOpening opening;
    protected final SettlementAdmission owners;
    protected final List<TurnQueue.Wake> turns;
    protected final List<Map<String, Object>> audit;
    protected SubjectId actor;
    protected SubjectId implement;

    SettlementWork(TurnQueue queue, SettlementOpening opening, SettlementAdmission owners, List<TurnQueue.Wake> turns,
            List<Map<String, Object>> audit) {
        this.queue = queue;
        this.opening = opening;
        this.owners = owners;
        this.turns = turns;
        this.audit = audit;
    }

    abstract String scope();
    abstract CanonicalOwnerId controller();
    abstract Optional<SurfaceAnchor> goal();
    abstract Optional<MovementOrder> movementOrder();
    abstract Optional<ShipmentEndpoint> toolSource();
    abstract Optional<ResidentAuthorityState.Grant> grant();
    abstract boolean openStock();
    abstract void wake(String reason);
    /** Private service passages of the retained job, beyond its tool source. */
    List<KnownPedestrianRouteKnowledge.SettlementPassage> passages(FrontierWorldState geometry) { return List.of(); }
    /** The doors a gatherer may use, as on the server: its place of return, where the tool goes back, and the store that takes its load. */
    protected final List<KnownPedestrianRouteKnowledge.SettlementPassage> gathererPassages(FrontierWorldState geometry, SurfaceAnchor returnTo,
            Optional<ShipmentEndpoint> toolReturn, Optional<ActorContainerItemOrder> delivery) {
        var known = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, opening.state.home, returnTo));
        toolReturn.ifPresent(place -> known.addAll(ShipmentEndpointComposition.passages(geometry, place)));
        delivery.flatMap(order -> opening.port(order.containerEndpoint().containerId()).container().storage())
                .ifPresent(store -> known.addAll(ShipmentEndpointComposition.passages(geometry, store.endpoint())));
        return known;
    }

    protected final ResidentAuthorityState person() { return opening.person(actor).authority(); }
    protected final ActorBodyOwnerState body() { return opening.person(actor).body(); }
    /** Null when the approved job needs no tool, for example sowing prepared soil by hand. */
    protected final ExactEquipmentState item() { return implement == null ? null : opening.tools.get(implement); }
    protected final ActorBodyTravel.Vacancy vacancy() {
        var warrant = new ActorBodyTravel.Vacancy(body().body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        warrant.require(body().body());
        return warrant;
    }

    protected final void move(ActorBodyOwnerEvent.Change effect) {
        var old = body();
        var command = new ActorBodyOwnerEvent(old.body().owner(), new UUID(4, old.sequence() + 1), old.sequence(), effect);
        var result = old.apply(command, opening.state.world.bounds());
        opening.bodies.put(actor, result);
        audit.add(Map.of("tick", queue.dispatch().tick(), "actor", actor.value(), "bodyRevision", result.sequence(),
                "position", result.body().location().supportingSurface(), "event", effect.getClass().getSimpleName()));
    }

    /** Gives up a target that has no route. False when this job cannot: the run then stops. */
    protected boolean refused(SurfaceAnchor station) { return false; }

    protected final void travel() {
        var origin = body().body().location();
        var at = queue.dispatch().tick();
        var input = opening.state;
        var station = goal().orElseThrow();
        var departure = input.geography();
        var resident = person().profile().orElseThrow();
        var known = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(input.geography(),
                input.home, origin.supportingSurface()));
        toolSource().ifPresent(source -> known.addAll(ShipmentEndpointComposition.passages(departure, source)));
        known.addAll(passages(departure));
        var physical = body().body();
        var facts = ActorActuationFacts.owned(physical.owner(), physical.location(), Optional.empty(), person());
        var geometry = PedestrianLocalDeparture.forOwnedResident(input.geography(), resident, facts, known);
        var pace = ResidentWalkingPace.read(input.world.ruleset(), resident, LocomotionMode.WALK);
        var grant = grant().orElseThrow();
        BodyWalk walk;
        try {
            walk = BodyWalk.toward(geometry.forProfile(origin.navigationProfile()).localPlaceRequest(input.home, origin.supportingSurface(),
                    List.of(station), PedestrianRouteExtent.COMPLETE), origin, movementOrder().orElseThrow(), at,
                    Math.max(1L, (long) Math.ceil(1.0 / pace.blocksPerTick())), grant.execution().generation(), vacancy());
        } catch (KnownPedestrianNavigation.RouteUnavailable missing) {
            audit.add(Map.of("tick", at, "actor", actor.value(), "event", "NO_ROUTE", "from", origin.supportingSurface(), "to", station,
                    "status", missing.status().name(), "detail", String.valueOf(missing.getMessage())));
            // Nobody surveys new ground during a run, so waiting for it would never end.
            boolean settled = !missing.awaitable() || missing.status() == PedestrianRouteResult.Status.UNKNOWN_GEOMETRY;
            if (settled && refused(station)) return;
            throw new IllegalStateException("no route for " + scope() + " from " + origin.supportingSurface() + " to " + station + " at " + at
                    + ": " + missing.status() + " " + missing.getMessage(), missing);
        }
        walk.settling().ifPresent(this::move);
        var movement = walk.journey();
        move(new ActorBodyOwnerEvent.TravelStarted(new ActorBodyTravel(grant, movement, vacancy())));
        audit.add(Map.of("tick", at, "from", origin.supportingSurface(), "to", station, "arrivalDue", movement.arrivalTick(),
                "mode", movement instanceof WaterJourney ? "SWIM" : "WALK"));
        queue.post(movement.arrivalTick(), TurnQueue.Lane.INPUT, "body/" + scope() + "-arrival", () -> {
            turns.add(queue.dispatch());
            var current = body().travel().orElseThrow();
            if (!movement.equals(current.journey()) || !current.grant().equals(grant) || grant().filter(grant::equals).isEmpty())
                throw new IllegalStateException("work predecessor lost during movement");
            long tick = queue.dispatch().tick();
            if (movement instanceof WaterJourney water) {
                var bank = KnownPedestrianRouteKnowledge.forFrontier(input.geography()).forProfile(origin.navigationProfile()).geometry();
                move(BodyWalk.landing(current, water, bank, tick));
                wake(scope() + "/landfall");
                return;
            }
            var route = (TimedKnownRoute) movement;
            // Same rule as the live body host: ground already walked may change behind
            // the traveller. Only a known barrier ends the walk early, then the job replans.
            int barrier = ActorMovementProjection.firstKnownBarrier(input.geography(), route);
            int reached = barrier < 0 ? route.indexAt(tick) : Math.min(route.indexAt(tick), Math.max(0, barrier - 1));
            if (departure != input.geography()) audit.add(Map.of("tick", tick, "resident", actor.value(), "geometryCheck", scope(),
                    "plannedOn", departure.navigationGeometry().revision(), "arrivedOn", input.geography().navigationGeometry().revision(), "barrier", barrier));
            move(new ActorBodyOwnerEvent.TravelCheckpointed(current, tick, reached));
            if (body().travel().isPresent() || !body().body().location().supportingSurface().equals(route.route().get(reached)))
                throw new IllegalStateException("published journey lost its physical endpoint");
            wake(scope() + "/arrival");
        });
    }

    /** A station replaces a repaired tool over several turns. Like the server, only visitors of that container wait. */
    protected final boolean settling(SubjectId container) {
        return opening.tools.values().stream().filter(ExactEquipmentState::nativePending).anyMatch(tool ->
                !(tool.lastItem().custody() instanceof InventoryCustody.ContainerSlot slot) || slot.containerId().equals(container));
    }

    protected final ContainerExactImage image(SubjectId id) {
        var slots = new TreeMap<Integer, ContainerExactImage.Entry>();
        if (settling(id)) throw new IllegalStateException("exact custody observation awaits owner publication");
        for (var tool : opening.tools.values()) {
            if (tool.currentItem().map(ExactItemStack::custody).orElse(null) instanceof InventoryCustody.ContainerSlot slot
                    && slot.containerId().equals(id)
                    && slots.putIfAbsent(slot.slot(), new ContainerExactImage.Entry(tool.owner(), tool.item())) != null)
                throw new IllegalStateException("two tools claim one slot");
        }
        return new ContainerExactImage(owners.stock().owner(), id, slots);
    }

    protected final ColdContainerCapacity capacity(SubjectId id, ContainerExactImage inventory) {
        var store = opening.state.storage.stream().filter(value -> value.id().equals(id)).findFirst().orElseThrow();
        var controller = opening.state.owner(CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, opening.state.home);
        return new ColdContainerCapacity(controller, owners.stock().sources().containers().get(id), store.compartmentLayout(), inventory.slots().keySet());
    }

    /** A claim that lost the tool to another activity changes nothing; the job's own review then gives the tool up. */
    protected final void exact(ExactEquipmentChange event) {
        if (item().claimLost(event)) {
            audit.add(Map.of("tick", queue.dispatch().tick(), "event", "TOOL_CLAIM_LOST", "actor", actor.value(), "implement", implement.value()));
            return;
        }
        var effect = item().apply(event);
        opening.tools.put(implement, effect);
        audit.add(Map.of("tick", queue.dispatch().tick(), "event", event.getClass().getSimpleName(), "implement", implement.value(),
                "revision", effect.revision(), "heldBy", effect.item().custody(), "reserved", effect.reservation().isPresent()));
    }

    protected final void deliver(ExactEquipmentChange request) {
        var now = queue.dispatch().tick();
        exact(request);
        if (request instanceof ColdEquipmentUse.Prepared prepared) {
            var source = prepared.source().source();
            var operation = prepared.source().operation();
            if (!source.equals(owners.stock().sources().containers().get(source.container()))) {
                // Another visitor used this container after the request was prepared. The stock owner refuses
                // the stale source, nothing moves and the next review prepares a new request.
                exact(new ColdEquipmentUse.Closed(prepared, false));
                wake(scope() + "/equipment-refused");
                return;
            }
            owners.transfer(new ResourceStockSourceChange.ColdHeld(source, operation, prepared.source()), now);
            var current = owners.stock().sources().containers().get(source.container());
            var lease = current.coldLease().orElseThrow();
            exact(new ColdEquipmentUse.Applied(prepared, lease));
            var released = new OwnerOperationId(prepared.target(), OwnerOperationId.Kind.CONTAINER_COLD_RELEASE, operation.sequence());
            owners.transfer(new ResourceStockSourceChange.ColdReleased(current, released, lease), now);
            exact(new ColdEquipmentUse.Closed(prepared, true));
        }
        wake(scope() + "/equipment-result");
    }

    /** The resident's own authority may have accepted another activity after this offer was published.
     * A refused admission retires the offer, as every work owner does on the server. */
    protected final boolean admits(ResidentAuthorityChange request) {
        try (var policy = new io.farfrontier.palemirror.internal.frontier.v3.ownership.ResidentAuthorityRules(1)) {
            boolean accepted = policy.admits(person(), request);
            if (!accepted) audit.add(Map.of("tick", queue.dispatch().tick(), "authority", actor.value(), "admission", "REFUSED", "scope", scope()));
            return accepted;
        }
    }

    protected final void approve(ResidentAuthorityChange request) {
        var person = opening.person(actor);
        try (var policy = new io.farfrontier.palemirror.internal.frontier.v3.ownership.ResidentAuthorityRules(1)) {
            if (!policy.admits(person.authority(), request)) throw new IllegalStateException("resident refused submitted work admission");
            var pending = new ResidentAuthorityEvent.Opened(request).apply(person.authority());
            if (request instanceof ResidentAuthorityChange.Release) {
                if (openStock() || body().travel().isPresent() || implement != null && (item().reservation()
                        // Another resident may have taken the tool this one came for.
                        .filter(claim -> claim.activity().successor().actorId().equals(actor)).isPresent()
                        || item().item().custody().equals(new InventoryCustody.Actor(actor))))
                    throw new IllegalStateException("resident cannot leave before custody settles");
            }
            // Whoever holds the resident now has settled: the caller asks only at such a boundary.
            var leaving = person.authority().current().map(ResidentAuthorityState.Grant::controller);
            if (leaving.isPresent()) {
                vacancy();
                for (var ack : List.of(
                        new ResidentAuthorityChange.Checkpoint(request, ResidentAuthorityChange.Party.ACTIVITY, leaving.orElseThrow()),
                        new ResidentAuthorityChange.Checkpoint(request, ResidentAuthorityChange.Party.PHYSICAL, body().body().owner()))) {
                    if (!policy.admits(pending, ack)) throw new IllegalStateException("foreign work acknowledgement");
                    pending = new ResidentAuthorityEvent.Checkpointed(ack).apply(pending);
                }
            }
            if (!policy.completes(pending)) throw new IllegalStateException("work admission awaits predecessor");
            var granted = new ResidentAuthorityEvent.Completed(request).apply(pending);
            opening.authorities.put(actor, granted);
            audit.add(Map.of("tick", queue.dispatch().tick(), "authority", actor.value(), "generation", granted.generation()));
            if (request instanceof ResidentAuthorityChange.Release) {
                opening.vacated.accept(actor);
                opening.released.run();
            }
        }
    }

    /** Long work gives way to a meal or to sleep between two of its steps and later continues the same job.
     * The caller has settled its stock, tool and labour. */
    protected final boolean paused(TurnQueue.Delivery adopt) {
        if (body().travel().isPresent()) return false;
        if (person().current().isPresent()) {
            if (!opening.table.interrupts(actor, () -> wake(scope() + "/pause-closed"))) return false;
            audit.add(Map.of("tick", queue.dispatch().tick(), "actor", actor.value(), "event", "PAUSED"));
            return true;
        }
        if (person().continuations().isEmpty()) return false;
        var household = opening.population.view().people().get(actor);
        if (household.meal().isPresent() || household.rest().filter(HouseholdRest::occupies).isPresent()) return true;
        var request = person().resumption(controller(), person().continuations().getFirst().execution()).orElseThrow(
                () -> new IllegalStateException("paused work cannot continue " + actor.value()));
        try (var policy = new io.farfrontier.palemirror.internal.frontier.v3.ownership.ResidentAuthorityRules(1)) {
            if (!policy.admits(person(), request)) throw new IllegalStateException("resident refused to continue paused work");
            var pending = new ResidentAuthorityEvent.Opened(request).apply(person());
            opening.authorities.put(actor, pending);
            // The job adopts its new grant before the resident may act on it.
            adopt.run();
            var ack = new ResidentAuthorityChange.Checkpoint(request, ResidentAuthorityChange.Party.RESUMING_ACTIVITY, controller());
            if (!policy.admits(pending, ack)) throw new IllegalStateException("foreign continuation acknowledgement");
            pending = new ResidentAuthorityEvent.Checkpointed(ack).apply(pending);
            if (!policy.completes(pending)) throw new IllegalStateException("continuation awaits another owner");
            opening.authorities.put(actor, new ResidentAuthorityEvent.Completed(request).apply(pending));
        }
        audit.add(Map.of("tick", queue.dispatch().tick(), "actor", actor.value(), "event", "CONTINUED"));
        wake(scope() + "/continued");
        return true;
    }

    private long rest;
    /** Reviews the job at a later hour, or earlier when its resident becomes hungry. */
    protected final void rest(long due, String reason, TurnQueue.Delivery review) {
        long ticket = ++rest;
        TurnQueue.Delivery once = () -> {
            if (ticket != rest) return;
            rest++;
            opening.resting.remove(actor);
            review.run();
        };
        opening.resting.put(actor, once);
        queue.post(due, TurnQueue.Lane.REVIEW, reason, once);
    }

    protected final Optional<ActorContainerItemOrder> destination(SubjectId jobId, SubjectId account, long sequence) {
        var stock = owners.stock();
        var cargo = stock.resources().accounts().get(account);
        if (cargo == null || cargo.lotQuantities().isEmpty() || !cargo.claimQuantities().isEmpty()) return Optional.empty();
        var product = stock.resources().lots().get(cargo.lotQuantities().keySet().iterator().next()).itemKind();
        int count = cargo.lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
        var home = opening.state.home;
        var origin = body().body().location();
        var context = opening.state.geography();
        var facts = ActorActuationFacts.owned(body().body().owner(), origin, Optional.empty(), person());
        var map = PedestrianLocalDeparture.forOwnedResident(context, person().profile().orElseThrow(), facts,
                PedestrianLocalDeparture.interiorPassages(context, home, origin.supportingSurface()));
        for (var store : SettlementManufacturing.storageCandidates(home, opening.state.storage, product).stream()
                .sorted(ResourceStorageSelection.receivingOrder(origin.supportingSurface().support())).toList()) {
            var id = store.id();
            var container = stock.sources().containers().get(id);
            var target = new ResourceCustody.Container(id);
            if (container == null || !container.permitsCold()
                    || capacity(id, image(id)).remaining(stock.resources(), target, product) < count) continue;
            var station = store.storage().orElseThrow().endpoint().station();
            try {
                KnownPedestrianNavigation.approach(map.localPlaceRequest(home, origin.supportingSurface(), List.of(station), PedestrianRouteExtent.COMPLETE));
            } catch (KnownPedestrianNavigation.RouteUnavailable missing) {
                if (missing.awaitable()) throw missing;
                continue;
            }
            return Optional.of(new ActorContainerItemOrder(jobId, actor, ActorContainerItemOrder.Direction.PLACE,
                    new ActorContainerItemOrder.Portion.Fungible(cargo.id(), cargo.custody(), ContainerResourceAccounts.id(target),
                            target, Optional.empty(), product, cargo.lotQuantities()),
                    new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(id), station,
                    cargo.actorPresentation().orElseThrow(), sequence, 1));
        }
        return Optional.empty();
    }

    /** Another carrier took the last room on the way: the load goes to the next store instead. */
    protected final boolean receiverFull(ActorContainerItemOrder delivery) {
        var id = delivery.containerEndpoint().containerId();
        return delivery.direction() == ActorContainerItemOrder.Direction.PLACE && body().travel().isEmpty()
                && body().body().location().supportingSurface().equals(delivery.station())
                && owners.stock().sources().containers().get(id).permitsCold()
                && !capacity(id, image(id)).accepts(owners.stock().resources(), delivery);
    }

    protected final Optional<ResourceStockColdChange.Transfer> transfer(ActorContainerItemOrder delivery, Optional<ResourceStockChange.Borrow> access) {
        if (body().travel().isPresent()) return Optional.empty();
        var stock = owners.stock();
        if (access.isEmpty() || !body().body().location().supportingSurface().equals(delivery.station())) return Optional.empty();
        var container = delivery.containerEndpoint().containerId();
        var context = stock.sources().containers().get(container);
        if (!context.permitsCold()) return Optional.empty();
        if (receiverFull(delivery)) return Optional.empty();
        var issuer = controller();
        var kind = OwnerOperationId.Kind.RESOURCE_TRANSFER;
        var sequence = stock.operationSequences().getOrDefault(new ResourceStockState.Requester(issuer, kind), 0L) + 1;
        return Optional.of(new ResourceStockColdChange.Transfer(stock.owner(), new OwnerOperationId(issuer, kind, sequence),
                access.orElseThrow(), new ResourceStockColdChange.Actor(body(), vacancy()), delivery,
                context, delivery.direction() == ActorContainerItemOrder.Direction.PLACE
                        ? Optional.of(capacity(container, image(container))) : Optional.empty()));
    }

    /** A return selects a currently free compartment, as the server does. The slot the tool was
     * issued from is only a preference made before other residents used the same container. */
    protected final Optional<ExactEquipmentChange> transferTool(boolean take, ShipmentEndpoint endpoint,
            ExactEquipmentChange.Reserve claim) {
        var custody = item().item().custody();
        if (take ? !(custody instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(endpoint.containerId()))
                : !custody.equals(new InventoryCustody.Actor(actor))) return Optional.empty();
        if (!body().body().location().supportingSurface().equals(endpoint.station())) return Optional.empty();
        var exact = image(endpoint.containerId());
        var action = ColdEquipmentUse.plan(owners.stock(), item(), claim, grant().orElseThrow(), endpoint, take, body(), vacancy(),
                opening.port(endpoint.containerId()).container(), capacity(endpoint.containerId(), exact), exact);
        if (action.isEmpty() && take) throw new UnsupportedOperationException("tool source " + endpoint.containerId().value()
                + " cannot issue " + item().owner().subject().value());
        return action;
    }

    /** Where a finished worker leaves the tool: the store at hand, else another one when its own is full. */
    protected final Optional<ShipmentEndpoint> toolHome(ShipmentEndpoint current) {
        if (body().travel().isPresent() || item().nativePending()
                || !(item().item().custody() instanceof InventoryCustody.Actor carrier)) return Optional.empty();
        var here = EquipmentReceivingSearch.here(opening.state.world.ruleset(), body().body().location().supportingSurface(), current, item(),
                opening.sources().values(), endpoint -> receives(carrier, opening.port(endpoint.containerId()), endpoint));
        return here.isPresent() ? here : toolReceiver(current);
    }

    /** Another warehouse for a carried tool whose own receiver has no space. Empty keeps the current return. */
    protected final Optional<ShipmentEndpoint> toolReceiver(ShipmentEndpoint current) {
        if (body().travel().isPresent() || item().nativePending()
                || !(item().item().custody() instanceof InventoryCustody.Actor carrier) || toolFits(current))
            return Optional.empty();
        var origin = body().body().location().supportingSurface();
        var stores = opening.sources().values().stream().filter(store -> store.container().storage().isPresent()
                        && EquipmentReceivingSearch.permits(store.container(), item())
                        && receives(carrier, store, store.container().storage().orElseThrow().endpoint()))
                .sorted(EquipmentReceivingSearch.nearest(origin)).toList();
        if (stores.isEmpty()) return Optional.empty();
        var search = new EquipmentReceivingSearch(new EquipmentReceivingSearch.Input(opening.state.geography(), controller().subject(),
                person().profile().orElseThrow(), opening.facts(actor), item(), stores, Set.of(), Set.of()));
        for (int slice = 0; slice < 4096; slice++) {
            var chosen = FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(() -> PedestrianRoutePlanning.prepareCursor(
                    PedestrianRoutePlanning.readView(), PedestrianCalculationMemory.empty(), search::advance).observation().result()));
            if (chosen.isPresent()) {
                audit.add(Map.of("tick", queue.dispatch().tick(), "actor", actor.value(), "tool", item().owner().subject().value(),
                        "fullReceiver", current.containerId().value(), "receiver", chosen.orElseThrow().containerId().value()));
                return chosen;
            }
            if (search.exhausted()) return Optional.empty();
        }
        throw new IllegalStateException("tool receiver search did not finish for " + actor.value());
    }

    /** False only for a carried tool that this store has no room for now. */
    protected final boolean toolFits(ShipmentEndpoint store) {
        return !(item().item().custody() instanceof InventoryCustody.Actor carrier) || receives(carrier, opening.port(store.containerId()), store);
    }

    private boolean receives(InventoryCustody.Actor carrier, ResourceStockGenesis.Source store, ShipmentEndpoint endpoint) {
        var id = store.container().id();
        var source = owners.stock().sources().containers().get(id);
        if (source == null || !source.permitsCold()) return false;
        var exact = image(id);
        var space = capacity(id, exact);
        return ColdEquipmentUse.receives(owners.stock(), item(), carrier, endpoint,
                ColdEquipmentUse.freeCompartments(item(), endpoint, store.container(), space, exact), space, exact);
    }
}
