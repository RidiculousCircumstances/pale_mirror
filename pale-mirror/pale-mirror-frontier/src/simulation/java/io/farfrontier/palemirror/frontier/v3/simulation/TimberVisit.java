package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.ResidentAuthorityRules;
import java.util.*;

/** One retained forestry controller and a finite witnessed standing tree. */
final class TimberVisit extends DetachedWorkVisit {
    private final SettlementEconomyState economy;
    private final List<ProductionStationOwnerState> stations;
    private Optional<SurfaceAnchor> validatedStand = Optional.empty();

    ForestryOwnerState publication() { return forest; }

    QuarryShift.StationDispatch dispatch() {
        if (!forest.jobs().isEmpty() || item().reservation().isPresent()
                || item().item().custody() instanceof InventoryCustody.Actor)
            throw new IllegalStateException("axe or cargo has not been returned");
        return new QuarryShift.StationDispatch(economy, stock, stations, List.of());
    }
    private ForestryOwnerState forest;

    TimberVisit(WorkshopMap map, WorkshopHousehold household, QuarryShift.StationDispatch plan,
            Map<SubjectId, ResidentAuthorityState> people, Map<SubjectId, ActorBodyOwnerState> bodies,
            Map<SubjectId, ExactEquipmentState> tools, ResidentAuthorityRules policy,
            KnownPedestrianRouteKnowledge geometry, long now, ForestryOwnerState activeForest) {
        super(map, household, plan, people, bodies, tools, policy, geometry, now);
        stations = plan.stations();
        forest = activeForest;
        var capabilities = TimberProductionRequests.staffing(stock, forest, map.rules, map.living, List.copyOf(tools.values()), now);
        var role = ResidentWorkKind.FORESTRY;
        var rule = map.rules.labour().entries().get(role);
        var demand = new SettlementStaffingPort.Demand(role, HumanCapability.EXTRACTION, capabilities.positions(),
                capabilities.positions(), rule.priority(), Set.of(), Set.of(), Optional.of(capabilities.timeToOutput()));
        var available = people.values().stream().map(value -> new SettlementStaffingPolicy.Worker(value.profile().orElseThrow(),
                value.alive(), OrdinaryWorkReadiness.admission(map.rules, household.view(), value.profile().orElseThrow(), tick).permitted(),
                value.current().isEmpty(), false)).toList();
        var prior = plan.economy();
        var staffed = SettlementStaffingPolicy.allocate(map.home, prior.permissions(), available, List.of(demand));
        economy = new SettlementEconomyEvent.Staffed(prior.permissions(), prior.guardTarget(), prior.offerSequence(),
                staffed, prior.guardTarget()).apply(prior);
        worker = staffed.workers(role).stream().sorted().filter(capabilities.timeToOutput()::containsKey).findFirst()
                .orElseThrow(() -> new IllegalStateException("no productive forestry grant " + capabilities + " at " + tick));
        var quote = TimberProductionRequests.select(stock, forest);
        implement = tools.values().stream().filter(item -> item.reservation().isEmpty() && !item.nativePending())
                .filter(tool -> tool.currentItem().filter(item -> quote.maximumLogs(person().profile().orElseThrow(),
                        item, map.rules, source().tree()) > 0).isPresent())
                .sorted(Comparator.comparing(ExactEquipmentState::item, TreeFelling.toolPreference(map.rules)))
                .map(tool -> tool.owner().subject()).findFirst().orElseThrow();
    }

    private ForestryOwnerState.Source source() { return forest.sources().values().iterator().next(); }
    private ForestryJob job() { return forest.jobs().get(worker); }

    private ForestryJob offer() {
        var store = new EquipmentContainerMove.Storage(warehouse.container(), warehouse.surface(), warehouse.custody(),
                EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS);
        var endpoint = EquipmentSourceAccess.pickup(store, item().item(), map.world).orElseThrow();
        var where = body().body().location();
        var view = geometry.forProfile(where.navigationProfile());
        var pickups = EquipmentSourceAccess.pickupContacts(store, endpoint).stream().filter(view::clearStation).toList();
        var inbound = KnownPedestrianNavigation.plannedToAny(view.localPlaceRequest(map.home, where.supportingSurface(),
                pickups, PedestrianRouteExtent.COMPLETE));
        var owner = forest.owner();
        var admission = new ResidentAuthorityChange.Acquire(person().owner(), new OwnerOperationId(owner, OwnerOperationId.Kind.ACTIVITY_ACQUIRE,
                person().acceptedSequences().getOrDefault(owner, 0L) + 1), person().generation(), Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.FORESTRY, forest.jobId(forest.workSequence() + 1),
                        ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.FORESTRY).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var claim = new ExactEquipmentChange.Reserve(item().owner(), new OwnerOperationId(owner, OwnerOperationId.Kind.EQUIPMENT_RESERVE,
                item().acceptedSequences().getOrDefault(owner, 0L) + 1), item().revision(), item().item(), admission, endpoint.withStation(inbound.getLast()));
        var approved = TimberProductionRequests.select(stock, forest);
        var tree = source().tree();
        var workerProfile = person().profile().orElseThrow();
        int count = Math.min(TreeFelling.affordableLogs(tree, item().item(), map.rules),
                approved.maximumLogs(workerProfile, item().item(), map.rules, tree));
        var execution = admission.successor();
        var preliminary = TreeFelling.prepareKnown(tree, execution, inbound.getLast(), execution.activityOwnerId().value(), map.rules.forestry(), count);
        var contact = preliminary.batch().contact();
        var stations = view.interactionAccess(contact,
                io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN)
                .candidates().stream().filter(view::clearStation)
                .filter(anchor -> preliminary.batch().effects().stream().noneMatch(action -> anchor.support().equals(action.target()))).toList();
        var route = KnownPedestrianNavigation.plannedToAny(view.localPlaceRequest(map.home, inbound.getLast(),
                stations, PedestrianRouteExtent.COMPLETE));
        var treeStation = route.getLast();
        view.localPlaceBetween(map.home, treeStation, warehouse.container().storage().orElseThrow().endpoint().station());
        validatedStand = Optional.of(treeStation);
        var cutting = TreeFelling.prepareKnown(tree, execution, treeStation, execution.activityOwnerId().value(), map.rules.forestry(), count);
        long units = 0;
        for (var part : cutting.batch().effects()) units = Math.addExact(units,
                map.rules.workCatalog().require(part.definition().before().kind(), WorkOperation.EXTRACT).workUnits());
        var work = new ForestryJob.Work(cutting, 0, WorkProgress.pending(units, tick), Optional.empty(), Optional.empty());
        var slot = (InventoryCustody.ContainerSlot) item().item().custody();
        return new ForestryJob(admission, ForestryJob.Phase.ADMITTING, claim, endpoint, slot,
                Optional.empty(), Optional.of(work), Optional.empty(), Optional.empty(), where.supportingSurface(),
                Optional.empty(), 1, tick).withSourceUse(approved.forTree(workerProfile, item().item(), map.rules, tree).orElseThrow().use());
    }

    private Optional<ExactEquipmentChange> toolAction() {
        if (job() == null || job().toolRequest().isPresent() || body().travel().isPresent()) return Optional.empty();
        boolean take = job().phase() == ForestryJob.Phase.TAKE_TOOL;
        if (!take && job().phase() != ForestryJob.Phase.RETURN_TOOL) return Optional.empty();
        var slot = job().returnSlot();
        if (take ? !item().item().custody().equals(slot) : !item().item().custody().equals(new InventoryCustody.Actor(worker)))
            return Optional.empty();
        var endpoint = take ? job().toolClaim().source() : job().toolReturn();
        if (!body().body().location().supportingSurface().equals(endpoint.station())) return Optional.empty();
        var grant = job().activeGrant(person()).orElseThrow();
        var exact = inventory();
        var source = stock.sources().containers().get(endpoint.containerId());
        var loan = new ContainerColdLease.Claim(source,
                new OwnerOperationId(item().owner(), OwnerOperationId.Kind.CONTAINER_COLD_USE, item().revision() + 1),
                worker, item().item(), take ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE,
                slot.slot(), capacity(exact), exact, endpoint);
        var operation = new OwnerOperationId(grant.controller(), OwnerOperationId.Kind.EQUIPMENT_COLD_TRANSFER,
                item().acceptedSequences().getOrDefault(grant.controller(), 0L) + 1);
        var prepared = new ColdEquipmentUse.Prepared(item().owner(), operation, item().revision(), job().toolClaim().operation(),
                grant, body(), vacancy(), loan);
        prepared.source().requireCapacity(stock.resources());
        return Optional.of(prepared);
    }

    private Optional<ResourceStockColdChange.Transfer> transfer(ForestryJob active) {
        if (active.phase() != ForestryJob.Phase.DEPOSIT) return Optional.empty();
        var access = active.stock().filter(ResourceStockChange.Borrow.class::isInstance)
                .map(ForestryJob::access).filter(stock::accepted);
        return handoff(forest.owner(), active.delivery().orElseThrow(), access);
    }

    private ForestryWorkReview.Input capture() {
        var current = Optional.ofNullable(job());
        var detached = body().travel().isEmpty() ? Optional.of(new OwnedWorkEffect.ColdResult(body(), vacancy()))
                : Optional.<OwnedWorkEffect.ColdResult>empty();
        boolean permitted = OrdinaryWorkReadiness.admission(map.rules, household.view(), person().profile().orElseThrow(), tick).permitted();
        var prepared = Optional.<ForestryJob.Execution>empty();
        if (current.filter(active -> active.phase() == ForestryJob.Phase.WORK).isPresent() && detached.isPresent()) {
            var active = current.get();
            var work = active.work().orElseThrow();
            var accrued = work.progress().pause(tick);
            if (accrued.complete()) {
                var expected = active.transition(active.phase(), active.toolRequest(), Optional.of(work.labour(accrued)),
                        active.stock(), active.delivery(), active.release(), tick);
                prepared = OwnedForestryWork.cold(map.rules, forest, expected, active.activeGrant(person()).orElseThrow(),
                        item(), stock, detached.get());
            }
        }
        var deposit = current.filter(task -> task.phase() == ForestryJob.Phase.DRAIN)
                .flatMap(task -> targetStore(task.cargoAccount(), task.id(), task.admission().operation().sequence()));
        return new ForestryWorkReview.Input(worker, current, person(), body(), economy, item(), stock, Optional.empty(),
                detached, current.isEmpty() ? Optional.of(offer()) : Optional.empty(), toolAction(), prepared,
                deposit, Optional.empty(), current.flatMap(this::transfer), false, permitted, tick, Optional.empty(), false,
                Optional.empty(), Optional.empty(), false, current.flatMap(ForestryJob::work).filter(work -> validatedStand.equals(Optional.of(work.felling().batch().workStation()))).isPresent(), Optional.empty());
    }

    record Publication(long tick, long wake, String action, String phase, String resident, long treeRevision, int standing,
            int removed, int wear, long stockRevision, int heldLogs, int storedLogs, boolean reserved) { }

    private Publication report(long wake, String action) {
        var cargo = job() == null ? null : stock.resources().accounts().get(job().cargoAccount());
        int held = cargo == null ? 0 : cargo.lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
        var tree = source().tree();
        var kind = map.rules.forestry().harvests().stream().filter(rule -> rule.species().equals(tree.declaration().species()))
                .findFirst().orElseThrow().outputItem();
        int stored = OwnedStockAvailability.stored(stock, map.stores).getOrDefault(kind, 0);
        return new Publication(tick, wake, action, job() == null ? "RETIRED" : job().phase().name(), worker.value(),
                tree.revision(), tree.remaining(), tree.extractionOperations().size(), item().item().condition().damage(),
                stock.revision(), held, stored, item().reservation().isPresent());
    }

    Publication step(long now) {
        if (now < tick) throw new IllegalArgumentException("forest time reversed");
        tick = now;
        var active = job();
        if (body().travel().isPresent()) {
            var visit = body().travel().orElseThrow();
            var motion = (TimedKnownRoute) visit.journey();
            if (!motion.arrivedBy(now)) return report(motion.arrivalTick(), "TRAVELLING");
            move(new ActorBodyOwnerEvent.TravelCheckpointed(visit, now, motion.indexAt(now)));
            return report(now, "FOREST_CONTACT");
        }
        if (active != null && active.phase() == ForestryJob.Phase.ADMITTING && person().current().isEmpty()) {
            authorize(active.admission(), forest.owner(), false);
            return report(now, "FOREST_GRANT");
        }
        if (active != null && active.release().isPresent() && person().current().isPresent()) {
            authorize(active.release().orElseThrow(), forest.owner(), active.stock().isPresent());
            return report(now, "FOREST_RELEASE");
        }
        if (active != null && active.phase() == ForestryJob.Phase.EFFECT) {
            var complete = active.work().orElseThrow().completed().orElseThrow();
            if (!item().lastWork().equals(Optional.of(complete.tool()))) {
                tools.put(implement, item().apply(complete.tool()));
                return report(now, "AXE_WEAR");
            }
            if (!stock.accepted(complete.output().orElseThrow())) {
                stock = household.book.apply(stock, complete.output().orElseThrow(), tick);
                return report(now, "TIMBER_LOT");
            }
            if (!complete.result().observe(Optional.of(stock), Optional.of(item())).ready())
                throw new IllegalStateException("tree effect cannot settle before the physical owners");
            forest = new ForestryOwnerState.ChildApplied(active, now).apply(forest);
            return report(now, "LOG_REMOVED");
        }
        if (active != null && active.phase() == ForestryJob.Phase.ACKNOWLEDGE) {
            var next = active.work().orElseThrow().advance();
            var changed = active.transition(next.isPresent() ? ForestryJob.Phase.WORK : ForestryJob.Phase.DRAIN,
                    Optional.empty(), next, active.stock().flatMap(ForestryWorkReview::release),
                    Optional.empty(), Optional.empty(), now);
            forest = new ForestryOwnerState.JobChanged(worker, Optional.of(active), Optional.of(changed)).apply(forest);
            return report(now, "CUT_CONFIRMED");
        }
        if (active != null && active.stock().filter(operation -> !stock.accepted(operation)).isPresent()) {
            var order = active.stock().orElseThrow();
            stock = household.book.apply(stock, order, tick);
            if (!stock.accepted(order)) throw new IllegalStateException("forestry resource operation declined");
            return report(now, order.operation().kind().name());
        }
        var next = ForestryWorkReview.review(forest, map.rules, capture());
        if (next.isPresent()) {
            forest = next.orElseThrow().apply(forest);
            return report(now, "FORESTRY_REVIEW");
        }
        if (active == null) throw new IllegalStateException("forest offer refused");
        if (active.toolRequest().filter(this::deliver).isPresent()) return report(now, "FOREST_CUSTODY");
        if (active.goal().filter(goal -> !goal.equals(body().body().location().supportingSurface())).isPresent())
            return report(depart(active.activeGrant(person()).orElseThrow(), active.movementOrder().orElseThrow(), active.goal().orElseThrow()), "FOREST_DEPART");
        var clock = active.work().map(ForestryJob.Work::progress).filter(WorkProgress::running);
        if (clock.isPresent() && clock.get().activeUntilTick() > now)
            return report(clock.get().activeUntilTick(), "TIMBER_LABOUR");
        throw new IllegalStateException("blocked timber " + active.phase() + " at " + tick);
    }
}
