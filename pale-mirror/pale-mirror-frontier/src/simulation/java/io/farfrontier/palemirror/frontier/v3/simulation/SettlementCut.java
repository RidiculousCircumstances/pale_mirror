package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** Opening COLD owner facts for the shared forestry admission calculation. */
final class SettlementCut {
    private final TurnQueue queue;
    private final SettlementOpening opening;
    private final SettlementAdmission owners;
    private final SettlementTimber forest;
    private final List<TurnQueue.Wake> turns;
    private final List<Map<String, Object>> audit = new ArrayList<>();
    private TimberWorkSelection.Preparation preparation;
    private SubjectId actor;
    private SubjectId axe;
    private TimberWorkSelection.ExitPreparation exit;
    private boolean exitReady;
    private boolean exitRefused;

    private void proveDeparture() {
        var here = body().body();
        if (exit == null) {
            var facts = ActorActuationFacts.owned(here.owner(), here.location(), Optional.empty(), person());
            exit = new TimberWorkSelection.ExitPreparation(job().work().orElseThrow().felling(), person().profile().orElseThrow(), facts);
        }
        var status = exit.advance(opening.state.geography);
        if (status.isEmpty()) {
            queue.post(queue.dispatch().tick() + 1, TurnQueue.Lane.CONTINUATION, "forestry/egress", this::advance);
            return;
        }
        exitReady = status.orElseThrow().isPresent();
        exitRefused = !exitReady;
        audit.add(Map.of("tick", queue.dispatch().tick(), "egress", exit.reason(), "route", exit.routeStatus(), "current", exit.current(opening.state.geography)));
        wake("forestry/egress-checked");
    }

    private void applyEffect() {
        var now = queue.dispatch().tick();
        var actual = job();
        var completion = actual.work().orElseThrow().completed().orElseThrow();
        if (!item().lastWork().equals(Optional.of(completion.tool()))) {
            exact(completion.tool());
            wake("forestry/wear");
            return;
        }
        if (!owners.stock().accepted(completion.output())) {
            owners.transfer(completion.output(), now);
            audit.add(Map.of("tick", now, "quantity", completion.output().output().quantity(), "product", completion.output().output().itemKind(),
                    "credit", completion.output().account().value(), "revision", owners.stock().revision()));
            wake("forestry/extraction");
            return;
        }
        if (!completion.result().observe(Optional.of(owners.stock()), Optional.of(item())).ready())
            throw new IllegalStateException("missing published wear or timber receipt");
        forest.publish(new ForestryOwnerState.ChildApplied(actual, now));
        var settled = job();
        var prior = settled.work().orElseThrow();
        audit.add(Map.of("tick", now, "applied", prior.applied(), "tree", prior.felling().tree().id().toString(),
                "revision", forest.state().revision()));
        var remaining = prior.advance();
        var changed = settled.transition(remaining.isPresent() ? ForestryJob.Phase.WORK : ForestryJob.Phase.DRAIN,
                Optional.empty(), remaining, settled.stock().flatMap(ForestryWorkReview::release), Optional.empty(), Optional.empty(), now);
        forest.publish(new ForestryOwnerState.JobChanged(actor, Optional.of(settled), Optional.of(changed)));
        wake("forestry/receipt");
    }

    private ForestryJob job() { return forest.state().jobs().get(actor); }
    private ResidentAuthorityState person() { return opening.person(actor).authority(); }
    private ActorBodyOwnerState body() { return opening.person(actor).body(); }
    private ExactEquipmentState item() { return opening.tools.get(axe); }
    private ActorBodyTravel.Vacancy vacancy() {
        var warrant = new ActorBodyTravel.Vacancy(body().body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        warrant.require(body().body());
        return warrant;
    }

    private void move(ActorBodyOwnerEvent.Change effect) {
        var old = body();
        var command = new ActorBodyOwnerEvent(old.body().owner(), new UUID(4, old.sequence() + 1), old.sequence(), effect);
        var result = old.apply(command, opening.state.world.bounds());
        opening.bodies.put(actor, result);
        audit.add(Map.of("tick", queue.dispatch().tick(), "actor", actor.value(), "bodyRevision", result.sequence(),
                "position", result.body().location().supportingSurface(), "event", effect.getClass().getSimpleName()));
    }

    private void travel() {
        var origin = body().body().location();
        var at = queue.dispatch().tick();
        var input = opening.state;
        var station = job().goal().orElseThrow();
        var resident = person().profile().orElseThrow();
        var known = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(input.geography,
                input.home, origin.supportingSurface()));
        known.addAll(ShipmentEndpointComposition.passages(input.geography, job().toolClaim().source()));
        var physical = body().body();
        var facts = ActorActuationFacts.owned(physical.owner(), physical.location(), Optional.empty(), person());
        var geometry = PedestrianLocalDeparture.forOwnedResident(input.geography, resident, facts, known);
        var path = geometry.forProfile(origin.navigationProfile()).localPlaceBetween(input.home, origin.supportingSurface(), station);
        var pace = ResidentWalkingPace.read(input.world.ruleset(), resident, LocomotionMode.WALK);
        var grant = job().activeGrant(person()).orElseThrow();
        var movement = new TimedKnownRoute(job().movementOrder().orElseThrow(), path, at,
                Math.max(1L, (long) Math.ceil(1.0 / pace.blocksPerTick())), grant.execution().generation());
        move(new ActorBodyOwnerEvent.TravelStarted(new ActorBodyTravel(grant, movement, vacancy())));
        audit.add(Map.of("tick", at, "from", origin.supportingSurface(), "to", station, "arrivalDue", movement.arrivalTick()));
        queue.post(movement.arrivalTick(), TurnQueue.Lane.INPUT, "body/forestry-arrival", () -> {
            turns.add(queue.dispatch());
            var current = body().travel().orElseThrow();
            if (!movement.equals(current.journey()) || !current.grant().equals(grant) || job().activeGrant(person()).filter(grant::equals).isEmpty())
                throw new IllegalStateException("forestry predecessor lost during movement");
            long tick = queue.dispatch().tick();
            move(new ActorBodyOwnerEvent.TravelCheckpointed(current, tick, movement.indexAt(tick)));
            if (body().travel().isPresent() || !body().body().location().supportingSurface().equals(station))
                throw new IllegalStateException("published journey lost its physical endpoint");
            wake("forestry/arrival");
        });
    }

    private void wake(String why) {
        queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, why, this::advance);
    }

    private void advance() {
        turns.add(queue.dispatch());
        var at = queue.dispatch().tick();
        var current = job();
        if (current == null) {
            audit.add(Map.of("tick", at, "retired", actor.value(), "slot", item().item().custody(),
                    "permissionFree", person().current().isEmpty()));
            exit = null;
            exitReady = exitRefused = false;
            return;
        }
        if (current.release().isPresent() && person().current().isPresent()) {
            approve(current.release().orElseThrow());
            wake("forestry/released");
            return;
        }
        if (current.phase() == ForestryJob.Phase.EFFECT) {
            applyEffect();
            return;
        }
        if (current.phase() == ForestryJob.Phase.TO_TREE && !exitReady && !exitRefused
                && current.goal().filter(station -> station.equals(body().body().location().supportingSurface())).isPresent()) {
            proveDeparture();
            return;
        }
        if (current.stock().filter(change -> !owners.stock().accepted(change)).isPresent()) {
            var operation = current.stock().orElseThrow();
            owners.transfer(operation, at);
            audit.add(Map.of("tick", at, "command", operation.operation().kind().name(), "stockRevision", owners.stock().revision()));
            wake("forestry/borrow-receipt");
            return;
        }
        var proposed = inspect(Optional.empty());
        if (proposed.isPresent()) {
            forest.publish(proposed.orElseThrow());
            audit.add(Map.of("tick", at, "old", current.phase(), "phase", job() == null ? "RETIRED" : job().phase().name(), "jobRevision", forest.state().revision()));
            wake("forestry/publication");
            return;
        }
        if (current.toolRequest().isPresent()) {
            var command = current.toolRequest().orElseThrow();
            queue.post(at, TurnQueue.Lane.PUBLISH, "equipment/forestry", () -> {
                turns.add(queue.dispatch());
                deliver(command);
            });
            return;
        }
        if (current.goal().filter(station -> !station.equals(body().body().location().supportingSurface())).isPresent()) {
            travel();
            return;
        }
        var running = current.work().map(ForestryJob.Work::progress).filter(WorkProgress::running);
        if (running.isPresent() && running.orElseThrow().activeUntilTick() > at) {
            var due = running.orElseThrow().activeUntilTick();
            audit.add(Map.of("tick", at, "phase", current.phase(), "workDue", due));
            queue.post(due, TurnQueue.Lane.REVIEW, "forestry/work-due", this::advance);
            return;
        }
        var rules = opening.state.world.ruleset();
        var admission = OrdinaryWorkReadiness.admission(rules, opening.population.view(), person().profile().orElseThrow(), at);
        if (current.phase() == ForestryJob.Phase.DRAIN && !admission.permitted()) {
            var due = SettlementDailySchedule.from(rules.residentLife()).nextWindowBoundaryAfter(at);
            audit.add(Map.of("tick", at, "phase", current.phase().name(), "wait", admission.reason().name(),
                    "dayPart", admission.window(), "next", due, "worker", actor.value(), "held", item().item().custody()));
            queue.post(due, TurnQueue.Lane.REVIEW, "forestry/work-window", this::advance);
            return;
        }
        audit.add(Map.of("tick", at, "phase", current.phase().name(), "firstWait", "NO_CHANGE"));
    }

    private ContainerExactImage image(SubjectId id) {
        var slots = new TreeMap<Integer, ContainerExactImage.Entry>();
        for (var tool : opening.tools.values()) {
            if (tool.nativePending()) throw new IllegalStateException("exact custody observation awaits owner publication");
            if (tool.currentItem().map(ExactItemStack::custody).orElse(null) instanceof InventoryCustody.ContainerSlot slot
                    && slot.containerId().equals(id)
                    && slots.putIfAbsent(slot.slot(), new ContainerExactImage.Entry(tool.owner(), tool.item())) != null)
                throw new IllegalStateException("two tools claim one slot");
        }
        return new ContainerExactImage(owners.stock().owner(), id, slots);
    }

    private ColdContainerCapacity capacity(SubjectId id, ContainerExactImage inventory) {
        var store = opening.state.storage.stream().filter(value -> value.id().equals(id)).findFirst().orElseThrow();
        var controller = opening.state.owner(CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, opening.state.home);
        return new ColdContainerCapacity(controller, owners.stock().sources().containers().get(id), store.compartmentLayout(), inventory.slots().keySet());
    }

    private Optional<ActorContainerItemOrder> destination(ForestryJob task) {
        if (task.phase() != ForestryJob.Phase.DRAIN) return Optional.empty();
        var stock = owners.stock();
        var cargo = stock.resources().accounts().get(task.cargoAccount());
        if (cargo == null || cargo.lotQuantities().isEmpty() || !cargo.claimQuantities().isEmpty()) return Optional.empty();
        var product = stock.resources().lots().get(cargo.lotQuantities().keySet().iterator().next()).itemKind();
        int count = cargo.lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
        var home = opening.state.home;
        var origin = body().body().location();
        var context = opening.state.geography;
        var facts = ActorActuationFacts.owned(body().body().owner(), origin, Optional.empty(), person());
        var map = PedestrianLocalDeparture.forOwnedResident(context, person().profile().orElseThrow(), facts,
                PedestrianLocalDeparture.interiorPassages(context, home, origin.supportingSurface()));
        for (var store : SettlementManufacturing.storageCandidates(home, opening.state.storage, product)) {
            var id = store.id();
            var container = stock.sources().containers().get(id);
            var target = new ResourceCustody.Container(id);
            if (container == null || !container.permitsCold()
                    || capacity(id, image(id)).remaining(stock.resources(), target, product) < count) continue;
            var station = store.storage().orElseThrow().endpoint().station();
            try {
                map.localPlaceBetween(home, origin.supportingSurface(), station);
            } catch (KnownPedestrianNavigation.RouteUnavailable missing) {
                if (missing.awaitable()) throw missing;
                continue;
            }
            return Optional.of(new ActorContainerItemOrder(task.id(), actor, ActorContainerItemOrder.Direction.PLACE,
                    new ActorContainerItemOrder.Portion.Fungible(cargo.id(), cargo.custody(), ContainerResourceAccounts.id(target),
                            target, Optional.empty(), product, cargo.lotQuantities()),
                    new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(id), station,
                    cargo.actorPresentation().orElseThrow(), task.admission().operation().sequence(), 1));
        }
        return Optional.empty();
    }

    private Optional<ResourceStockColdChange.Transfer> transfer(ForestryJob task) {
        if (task.phase() != ForestryJob.Phase.DEPOSIT || body().travel().isPresent()) return Optional.empty();
        var stock = owners.stock();
        var access = task.stock().filter(ResourceStockChange.Borrow.class::isInstance)
                .map(ForestryJob::access).filter(stock::accepted);
        var delivery = task.delivery().orElseThrow();
        if (access.isEmpty() || !body().body().location().supportingSurface().equals(delivery.station())) return Optional.empty();
        var container = delivery.containerEndpoint().containerId();
        var context = stock.sources().containers().get(container);
        if (!context.permitsCold()) return Optional.empty();
        var issuer = forest.state().owner();
        var kind = OwnerOperationId.Kind.RESOURCE_TRANSFER;
        var sequence = stock.operationSequences().getOrDefault(new ResourceStockState.Requester(issuer, kind), 0L) + 1;
        return Optional.of(new ResourceStockColdChange.Transfer(stock.owner(), new OwnerOperationId(issuer, kind, sequence),
                access.orElseThrow(), new ResourceStockColdChange.Actor(body(), vacancy()), delivery,
                context, Optional.of(capacity(container, image(container)))));
    }

    private Optional<ExactEquipmentChange> transferIntent() {
        var active = job();
        if (active == null || active.toolRequest().isPresent() || body().travel().isPresent()) return Optional.empty();
        boolean take = active.phase() == ForestryJob.Phase.TAKE_TOOL;
        if (!take && active.phase() != ForestryJob.Phase.RETURN_TOOL) return Optional.empty();
        var slot = active.returnSlot();
        var custody = item().item().custody();
        if (take ? !custody.equals(slot) : !custody.equals(new InventoryCustody.Actor(actor))) return Optional.empty();
        var endpoint = take ? active.toolClaim().source() : active.toolReturn();
        if (!body().body().location().supportingSurface().equals(endpoint.station())) return Optional.empty();
        var grant = active.activeGrant(person()).orElseThrow();
        var stock = owners.stock();
        var source = stock.sources().containers().get(endpoint.containerId());
        var exact = image(endpoint.containerId());
        var capacity = capacity(endpoint.containerId(), exact);
        var loan = new ContainerColdLease.Claim(source,
                new OwnerOperationId(item().owner(), OwnerOperationId.Kind.CONTAINER_COLD_USE, item().revision() + 1),
                actor, item().item(), take ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE,
                slot.slot(), capacity, exact, endpoint);
        var operation = new OwnerOperationId(grant.controller(), OwnerOperationId.Kind.EQUIPMENT_COLD_TRANSFER,
                item().acceptedSequences().getOrDefault(grant.controller(), 0L) + 1);
        var prepared = new ColdEquipmentUse.Prepared(item().owner(), operation, item().revision(), active.toolClaim().operation(),
                grant, body(), vacancy(), loan);
        prepared.source().requireCapacity(stock.resources());
        return Optional.of(prepared);
    }

    private void exact(ExactEquipmentChange event) {
        var effect = item().apply(event);
        opening.tools.put(axe, effect);
        audit.add(Map.of("tick", queue.dispatch().tick(), "event", event.getClass().getSimpleName(), "axe", axe.value(),
                "revision", effect.revision(), "heldBy", effect.item().custody(), "reserved", effect.reservation().isPresent()));
    }

    private void deliver(ExactEquipmentChange request) {
        var now = queue.dispatch().tick();
        exact(request);
        if (request instanceof ColdEquipmentUse.Prepared prepared) {
            var source = prepared.source().source();
            var operation = prepared.source().operation();
            owners.transfer(new ResourceStockSourceChange.ColdHeld(source, operation, prepared.source()), now);
            var current = owners.stock().sources().containers().get(source.container());
            var lease = current.coldLease().orElseThrow();
            exact(new ColdEquipmentUse.Applied(prepared, lease));
            var released = new OwnerOperationId(prepared.target(), OwnerOperationId.Kind.CONTAINER_COLD_RELEASE, operation.sequence());
            owners.transfer(new ResourceStockSourceChange.ColdReleased(current, released, lease), now);
            exact(new ColdEquipmentUse.Closed(prepared, true));
        }
        wake("forestry/equipment-result");
    }

    private Optional<ForestryOwnerState.JobChanged> inspect(Optional<ForestryJob> offer) {
        var turn = queue.dispatch();
        var state = opening.person(actor);
        var b = state.body();
        var a = state.authority();
        var current = Optional.ofNullable(forest.state().jobs().get(actor));
        var vacancy = new ActorBodyTravel.Vacancy(b.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        vacancy.require(b.body());
        var rules = opening.state.world.ruleset();
        var admission = OrdinaryWorkReadiness.admission(rules, opening.population.view(), a.profile().orElseThrow(), turn.tick());
        var physical = new OwnedWorkEffect.ColdResult(b, vacancy);
        var effect = current.filter(work -> work.phase() == ForestryJob.Phase.WORK)
                .filter(work -> work.stock().filter(owners.stock()::accepted).isPresent())
                .filter(work -> work.work().orElseThrow().progress().complete() && exitReady)
                .flatMap(work -> OwnedForestryWork.cold(rules, forest.state(), work, work.activeGrant(a).orElseThrow(),
                        item(), owners.stock(), physical));
        var captured = new ForestryWorkReview.Input(actor, current, a, b, owners.economy(), opening.tools.get(axe), owners.stock(),
                Optional.empty(), Optional.of(physical), offer, transferIntent(), effect,
                current.flatMap(this::destination), Optional.empty(), current.flatMap(this::transfer), false, admission.permitted(), turn.tick(), Optional.empty(),
                exitRefused, Optional.empty(), Optional.empty(), false, exitReady);
        return ForestryWorkReview.review(forest.state(), rules, captured);
    }

    private void approve(ResidentAuthorityChange request) {
        var person = opening.person(actor);
        try (var policy = new io.farfrontier.palemirror.internal.frontier.v3.ownership.ResidentAuthorityRules(1)) {
            if (!policy.admits(person.authority(), request)) throw new IllegalStateException("resident refused submitted forestry admission");
            var pending = new ResidentAuthorityEvent.Opened(request).apply(person.authority());
            if (request instanceof ResidentAuthorityChange.Release) {
                var current = job();
                if (current.stock().isPresent() || body().travel().isPresent() || item().reservation().isPresent()
                        || item().item().custody().equals(new InventoryCustody.Actor(actor)))
                    throw new IllegalStateException("resident cannot leave before custody settles");
                vacancy();
                for (var ack : List.of(
                        new ResidentAuthorityChange.Checkpoint(request, ResidentAuthorityChange.Party.ACTIVITY, forest.state().owner()),
                        new ResidentAuthorityChange.Checkpoint(request, ResidentAuthorityChange.Party.PHYSICAL, body().body().owner()))) {
                    if (!policy.admits(pending, ack)) throw new IllegalStateException("foreign forestry acknowledgement");
                    pending = new ResidentAuthorityEvent.Checkpointed(ack).apply(pending);
                }
            }
            if (!policy.completes(pending)) throw new IllegalStateException("work admission awaits predecessor");
            var granted = new ResidentAuthorityEvent.Completed(request).apply(pending);
            opening.authorities.put(actor, granted);
            audit.add(Map.of("tick", queue.dispatch().tick(), "authority", actor.value(), "generation", granted.generation()));
        }
    }

    private void authorize() {
        turns.add(queue.dispatch());
        approve(job().admission());
        queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, "forestry/reservation", () -> {
            turns.add(queue.dispatch());
            forest.publish(inspect(Optional.empty()).orElseThrow());
            var requestTool = forest.state().jobs().get(actor).toolRequest().orElseThrow();
            queue.post(queue.dispatch().tick(), TurnQueue.Lane.PUBLISH, "equipment/reserve", () -> {
                turns.add(queue.dispatch());
                var actual = opening.tools.get(axe).apply(requestTool);
                opening.tools.put(axe, actual);
                audit.add(Map.of("tick", queue.dispatch().tick(), "exact", axe.value(),
                        "equipmentRevision", actual.revision(), "custody", actual.item().custody(),
                        "reserved", actual.reservation().isPresent()));
                wake("forestry/tool-reserved");
            });
        });
    }

    SettlementCut(TurnQueue queue, SettlementOpening opening, SettlementAdmission owners, SettlementTimber forest,
            List<TurnQueue.Wake> turns) {
        this.queue = queue;
        this.opening = opening;
        this.owners = owners;
        this.forest = forest;
        this.turns = turns;
    }

    List<Map<String, Object>> audit() { return List.copyOf(audit); }

    private TimberWorkSelection.Input capture(long tick) {
        var people = new ArrayList<TimberWorkSelection.Person>();
        for (var resident : opening.residents()) {
            var body = resident.body();
            var authority = resident.authority();
            var physical = body.body();
            var unavailable = new ActorBodyTravel.Vacancy(physical.owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
            unavailable.require(physical);
            var facts = ActorActuationFacts.owned(physical.owner(), physical.location(),
                    Optional.ofNullable(physical.recovery().current().get(ActorBodyId.recoveryBindingId(authority.owner().subject()))), authority);
            people.add(new TimberWorkSelection.Person(authority, body, facts, false, Optional.of(new OwnedWorkEffect.ColdResult(body, unavailable))));
        }
        var sources = new TreeMap<SubjectId, EquipmentContainerMove.Source>();
        var stock = owners.stock();
        for (var source : opening.state.ports) {
            var container = source.container();
            if (container.storage().isPresent()) {
                sources.put(container.id(), new EquipmentContainerMove.Storage(container, source.surface(), source.custody(),
                        EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS));
            } else if (container.productionStation().isPresent()) {
                sources.put(container.id(), new EquipmentContainerMove.StationOutput(container, source.surface(), source.custody()));
            }
        }
        var tools = new ArrayList<TimberWorkSelection.Tool>();
        for (var value : opening.equipment()) {
            if (!(value.lastItem().custody() instanceof InventoryCustody.ContainerSlot slot)) continue;
            var source = sources.get(slot.containerId());
            var receiver = EquipmentSourceAccess.returning(sources, value.lastItem());
            if (source == null || receiver.isEmpty()) continue;
            boolean cold = Optional.ofNullable(stock.sources().containers().get(slot.containerId())).filter(ResourceStockSource::permitsCold).isPresent();
            tools.add(new TimberWorkSelection.Tool(value, source, receiver.orElseThrow(), false, cold));
        }
        return new TimberWorkSelection.Input(opening.state.geography, forest.state(), owners.economy(), List.copyOf(people), List.copyOf(tools),
                opening.population.view(), stock, opening.state.storage, Set.of(), Set.of(), tick);
    }

    void begin() {
        turns.add(queue.dispatch());
        if (preparation != null || !forest.state().jobs().isEmpty()
                || TimberProductionRequests.read(owners.stock(), forest.state()).isEmpty()) return;
        preparation = new TimberWorkSelection.Preparation(capture(queue.dispatch().tick()));
        next();
    }

    private void next() {
        queue.post(queue.dispatch().tick() + 1, TurnQueue.Lane.CONTINUATION, "forestry/job", () -> {
            turns.add(queue.dispatch());
            var answer = FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(preparation::advance));
            if (answer.isEmpty()) {
                next();
                return;
            }
            var predecessor = preparation.input();
            var auditRow = new TreeMap<>(preparation.diagnosticFacts(answer));
            auditRow.put("tick", queue.dispatch().tick());
            auditRow.put("reason", preparation.status());
            auditRow.put("staffPublication", predecessor.economy().revision());
            audit.add(auditRow);
            preparation = null;
            var choice = answer.orElseThrow();
            choice.job().ifPresent(job -> queue.post(queue.dispatch().tick(), TurnQueue.Lane.PUBLISH, "forestry/job-admit", () -> {
                turns.add(queue.dispatch());
                if (!TimberProductionRequests.sameSelection(TimberProductionRequests.read(predecessor.stock(), predecessor.forest()),
                        TimberProductionRequests.read(owners.stock(), forest.state()))) {
                    auditRow.put("retry", "SOURCE_USE_CHANGED");
                    begin();
                    return;
                }
                actor = job.actor();
                axe = job.toolClaim().target().subject();
                var selection = inspect(Optional.of(job));
                if (selection.isEmpty()) {
                    auditRow.put("retry", "DECLINED_ON_PUBLICATION");
                    return;
                }
                forest.publish(selection.orElseThrow());
                queue.post(queue.dispatch().tick() + 1, TurnQueue.Lane.INPUT, "resident/admit", this::authorize);
                auditRow.put("actor", job.actor().value());
                auditRow.put("admitted", forest.state().revision());
            }));
        });
    }
}
