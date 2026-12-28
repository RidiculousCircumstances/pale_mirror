package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3FieldSelections;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.FieldWorkRules;

/** The owner retains the field claim, work and operation receipts. One instance per grant. */
final class SettlementFieldJob extends SettlementWork {
    private final SettlementFields fields;
    private final TurnQueue.Delivery changed;
    private final SettlementTimber forest;
    private final SettlementMining mines;

    SettlementFieldJob(CultivationJob offer, TurnQueue queue, SettlementOpening opening,
            SettlementAdmission owners, SettlementFields fields, List<TurnQueue.Wake> turns,
            List<Map<String, Object>> audit, TurnQueue.Delivery changed, SettlementTimber forest, SettlementMining mines) {
        super(queue, opening, owners, turns, audit);
        this.fields = fields;
        this.changed = changed;
        this.forest = forest;
        this.mines = mines;
        actor = offer.actor();
        implement = offer.equipment().map(equipment -> equipment.claim().target().subject()).orElse(null);
    }

    private CultivationJob job() { return fields.state().jobs().get(actor); }
    @Override String scope() { return "cultivation"; }
    @Override CanonicalOwnerId controller() { return fields.state().owner(); }
    @Override Optional<SurfaceAnchor> goal() { return job().goal(); }
    @Override Optional<MovementOrder> movementOrder() { return job().movementOrder(); }
    @Override Optional<ShipmentEndpoint> toolSource() { return job().equipment().map(value -> value.claim().source()); }
    @Override List<KnownPedestrianRouteKnowledge.SettlementPassage> passages(FrontierWorldState geometry) {
        return gathererPassages(geometry, job().returnTo(), job().equipment().map(value -> value.returning().endpoint()), job().delivery());
    }
    @Override Optional<ResidentAuthorityState.Grant> grant() { return job().activeGrant(person()); }
    @Override boolean openStock() { return job().stock().isPresent(); }
    @Override void wake(String reason) {
        queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, reason, this::advance);
    }

    void start() {
        queue.post(queue.dispatch().tick(), TurnQueue.Lane.PUBLISH, "cultivation/grant", () -> {
            turns.add(queue.dispatch());
            var offer = job();
            if (admits(offer.admission())) approve(offer.admission());
            else fields.publish(new CultivationOwnerState.JobChanged(actor, Optional.of(offer), Optional.empty()));
            wake("cultivation/granted");
        });
    }

    private void advance() {
        turns.add(queue.dispatch());
        var at = queue.dispatch().tick();
        var current = job();
        if (current == null) {
            changed.run();
            return;
        }
        if (current.release().isPresent() && person().current().isPresent()) {
            approve(current.release().orElseThrow());
            wake("cultivation/released");
            return;
        }
        if (current.phase() == CultivationJob.Phase.EFFECT || current.phase() == CultivationJob.Phase.ACKNOWLEDGE) {
            applyEffect(current, at);
            wake("cultivation/cell");
            return;
        }
        if (current.stock().filter(use -> !owners.stock().accepted(use.request())).isPresent()) {
            var request = current.stock().orElseThrow().request();
            owners.transfer(request, at);
            audit.add(Map.of("tick", at, "actor", actor.value(), "command", request.operation().kind(), "revision", owners.stock().revision()));
            wake("cultivation/receipt");
            return;
        }
        if ((current.phase() == CultivationJob.Phase.SELECT_CELL || current.phase() == CultivationJob.Phase.TO_CELL)
                && current.stock().isEmpty() && current.toolRequest().isEmpty()
                && paused(() -> fields.publish(inspect(job(), at).orElseThrow()))) return;
        var proposed = inspect(current, at);
        if (proposed.isPresent()) {
            fields.publish(proposed.orElseThrow());
            audit.add(Map.of("tick", at, "actor", actor.value(), "from", current.phase(),
                    "to", job() == null ? "RETIRED" : job().phase().name(), "revision", fields.state().revision()));
            wake("cultivation/publication");
            return;
        }
        if (current.toolRequest().isPresent()) {
            var command = current.toolRequest().orElseThrow();
            queue.post(at, TurnQueue.Lane.PUBLISH, "equipment/cultivation", () -> {
                turns.add(queue.dispatch());
                deliver(command);
            });
            return;
        }
        if (goal().filter(station -> !station.equals(body().body().location().supportingSurface())).isPresent()) {
            travel();
            return;
        }
        var running = current.work().map(CultivationJob.CellWork::progress).filter(WorkProgress::running);
        if (running.isPresent() && running.orElseThrow().activeUntilTick() > at) {
            var due = running.orElseThrow().activeUntilTick();
            audit.add(Map.of("tick", at, "phase", current.phase(), "workDue", due));
            queue.post(due, TurnQueue.Lane.REVIEW, "cultivation/work-due", this::advance);
            return;
        }
        var rules = opening.state.world.ruleset();
        var admission = OrdinaryWorkReadiness.admission(rules, opening.population.view(), person().profile().orElseThrow(), at);
        if (!admission.permits(true)) {
            var due = SettlementDailySchedule.from(rules.residentLife()).nextWindowBoundaryAfter(at);
            audit.add(Map.of("tick", at, "phase", current.phase().name(), "wait", admission.reason().name(),
                    "readiness", admission.reason(), "next", due, "worker", actor.value(), "held", implement == null ? "NONE" : item().item().custody()));
            rest(due, "cultivation/work-window", this::advance);
            return;
        }
        audit.add(Map.of("tick", at, "actor", actor.value(), "firstWait", current.phase()));
        opening.waits.await(scope() + "/" + actor.value(), current, at, this::advance);
    }

    private void applyEffect(CultivationJob task, long now) {
        var work = task.work().orElseThrow();
        if (task.phase() == CultivationJob.Phase.ACKNOWLEDGE) {
            if (work.execution().orElseThrow().source().access() != CultivationJob.Source.Access.DETACHED)
                throw new IllegalStateException("foreign source cannot close offline");
            var release = task.stock().map(use -> new CultivationJob.Stock(new ResourceStockChange.Release(use.access().target(),
                    new OwnerOperationId(controller(), OwnerOperationId.Kind.RESOURCE_RELEASE, use.access().operation().sequence() + 1), use.access())));
            var next = task.transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), release,
                    Optional.empty(), Optional.empty(), task.changedAt());
            fields.publish(new CultivationOwnerState.JobChanged(actor, Optional.of(task), Optional.of(next)));
            return;
        }
        var result = work.completed().orElseThrow();
        if (result.tool().filter(request -> item().lastWork().filter(request::equals).isEmpty()).isPresent()) {
            exact(result.tool().orElseThrow());
            return;
        }
        if (result.output().filter(request -> !owners.stock().accepted(request)).isPresent()) {
            owners.transfer(result.output().orElseThrow(), now);
            changed.run();
            return;
        }
        var growth = CultivationGrowth.advance(opening.state.world, fields.state(), now, fields.surveys());
        if (growth.isPresent()) {
            fields.publish(growth.orElseThrow());
            return;
        }
        fields.publish(new CultivationOwnerState.CellApplied(task, now));
        audit.add(Map.of("tick", now, "cell", work.target().cellId().value(), "site", task.site().value(),
                "outcome", work.outcome().name(), "actor", actor.value()));
    }

    private Optional<ExactEquipmentChange> action(CultivationJob task) {
        if (task.equipment().isEmpty() || task.toolRequest().isPresent() || body().travel().isPresent()) return Optional.empty();
        boolean take = task.phase() == CultivationJob.Phase.TAKE_TOOL;
        if (!take && task.phase() != CultivationJob.Phase.RETURN_TOOL) return Optional.empty();
        return transferTool(take, take ? task.toolClaim().source() : task.toolReturn().endpoint(), task.toolClaim());
    }

    private Optional<CultivationJob.ToolReturn> returning(CultivationJob task) {
        if (task.equipment().isEmpty() || task.toolRequest().isPresent()
                || task.phase() != CultivationJob.Phase.TO_RETURN_TOOL && task.phase() != CultivationJob.Phase.RETURN_TOOL) return Optional.empty();
        return toolHome(task.toolReturn().endpoint())
                .map(endpoint -> new CultivationJob.ToolReturn(endpoint, new InventoryCustody.ContainerSlot(endpoint.containerId(), 0)));
    }

    private Optional<CultivationOwnerState.JobChanged> inspect(CultivationJob task, long at) {
        var farm = fields.state();
        var site = task.site();
        var stock = owners.stock();
        var cycle = farm.fields().cycle(site);
        var kind = farm.fields().declarations().get(site).kind();
        var world = opening.state.world;
        var rules = world.ruleset();
        var advice = CultivationWorkSelection.Advice.calculate(opening.production(owners.economy(), stock, forest.state(), farm, mines.state(), at));
        var batch = advice.batches().getOrDefault(kind, new OwnedCropDemand.DeliveryBatch(64, 64));
        var missing = CultivationProductionRequests.wanted(rules, farm, stock, actor, advice.missing().getOrDefault(kind, 0L));
        var dispatch = OwnedCropDemand.dispatch(farm, stock, opening.state.storage, kind, batch, actor);
        var tools = opening.equipment();
        var readiness = OrdinaryWorkReadiness.admission(rules, opening.population.view(), person().profile().orElseThrow(), at);
        var boundary = CultivationWorkReview.fieldBoundary(rules, farm, task, owners.economy(), item(),
                stock, readiness.permits(true), missing > 0, dispatch.quantity());
        if (boundary == CultivationWorkReview.FieldBoundary.DELIVER && task.phase() == CultivationJob.Phase.SELECT_CELL)
            audit.add(Map.of("tick", at, "resident", actor.value(), "carries", kind.name(), "load", dispatch.quantity(), "stored", dispatch.stored(),
                    "committed", dispatch.committed(), "minimum", batch.minimum(),
                    "ripe", CultivationProductionRequests.harvestAvailable(farm, stock, site), "missing", missing, "shift", readiness.permits(true)));
        var target = Optional.<ResourceFieldWorkTarget>empty();
        if (boundary == CultivationWorkReview.FieldBoundary.SELECT_CELL && readiness.permits(true)) {
            var admission = task.equipment().map(value -> CultivationProductionRequests.admission(stock, farm, site,
                    person().profile().orElseThrow(), item().item(), rules, tools));
            boolean accepted = missing > 0 && admission.flatMap(CultivationProductionRequests.Admission::use).isPresent();
            var limit = accepted ? admission.orElseThrow().cellIdLimit() : 0L;
            var lead = rules.goodsTrade().supplyPlanning().require(kind == ResourceSiteKind.WHEAT_FIELD
                    ? FoodCatalog.BREAD : kind.resourceKind()).leadTicks();
            var demand = FieldWorkRules.Demand.from(missing, advice.immediateMissing().getOrDefault(kind, 0L),
                    advice.deadlines().get(kind), lead, dispatch);
            target = choose(task, kind, cycle, demand, accepted, limit);
        }
        var cold = new OwnedWorkEffect.ColdResult(body(), vacancy());
        var effect = Optional.<CultivationJob.Execution>empty();
        if (task.phase() == CultivationJob.Phase.WORK) {
            var work = task.work().orElseThrow();
            var elapsed = work.progress().pause(at);
            if (elapsed.complete()) {
                var expected = task.transition(task.phase(), task.toolRequest(), Optional.of(work.labour(elapsed)), task.stock(),
                        task.delivery(), task.release(), at);
                effect = OwnedFieldColdWork.prepare(world, farm, expected, grant().orElseThrow(), item(), stock,
                        cold, CultivationJob.Source.Access.DETACHED, fields.surveys());
            }
        }
        var deposit = boundary == CultivationWorkReview.FieldBoundary.DELIVER
                ? destination(task.id(), task.cargoAccount(), task.admission().operation().sequence()) : Optional.<ActorContainerItemOrder>empty();
        var visit = task.delivery().filter(ignored -> task.phase() == CultivationJob.Phase.DEPOSIT)
                .flatMap(order -> transfer(order, task.stock().map(CultivationJob.Stock::access).filter(stock::accepted)));
        int yield = target.filter(value -> cycle.cell(value.cellId()).crop() == ResourceFieldCycle.Crop.MATURE)
                .map(value -> FieldAgronomy.yield(world, kind, cycle.layout().requireCell(value.cellId()).crop(), fields.surveys())).orElse(0);
        var input = new CultivationWorkReview.Input(actor, Optional.of(task), person(), body(), owners.economy(),
                Optional.ofNullable(item()), stock, Optional.empty(), Optional.of(cold), Optional.empty(), target, action(task),
                effect, deposit, Optional.empty(), visit, Optional.empty(),
                task.phase() == CultivationJob.Phase.DEPOSIT && task.delivery().filter(this::receiverFull).isPresent(), readiness.permits(true),
                missing > 0, dispatch.quantity(), at, returning(task), Optional.empty(), yield, tools).fit(OrdinaryWorkReadiness.fitnessPermille(rules, opening.population.view(), actor, at));
        return CultivationWorkReview.review(farm, rules, input);
    }

    private Optional<ResourceFieldWorkTarget> choose(CultivationJob task, ResourceSiteKind kind, ResourceFieldCycle cycle,
            FieldWorkRules.Demand demand, boolean harvest, long limit) {
        var origin = body().body().location().supportingSurface();
        var occupied = new HashSet<ResourceFieldLayout.CellId>();
        fields.state().jobs().values().stream().filter(peer -> !peer.actor().equals(actor) && peer.site().equals(task.site()))
                .flatMap(peer -> peer.work().stream()).map(work -> work.target().cellId()).forEach(occupied::add);
        var local = FrontierV3FieldSelections.localRenewal(cycle, origin, occupied)
                .filter(target -> task.equipment().isPresent() || CultivationStart.sowingAllowed(fields.state(), task.site(), target.cellId()));
        if (local.isPresent()) return local;
        var support = new CultivationToolSupport(fields.state(), owners.stock(), opening.state.world.ruleset(), opening.equipment());
        var excluded = new HashSet<ResourceFieldLayout.CellId>();
        var cache = new HashMap<List<Object>, Boolean>();
        for (var cell : cycle.layout().cells()) {
            if (task.equipment().isEmpty()) {
                if (!CultivationStart.sowingAllowed(fields.state(), task.site(), cell.id())) excluded.add(cell.id());
                continue;
            }
            if (!FieldWorkDemand.allowed(cycle, cell.id(), harvest)) continue;
            var outcome = cycle.expectedWorkOutcome(cell.id());
            var soil = cycle.cell(cell.id()).soil();
            int quantity = outcome == ResourceFieldCycle.WorkOutcome.HARVESTED
                    ? FieldAgronomy.yield(opening.state.world, kind, cell.crop(), fields.surveys()) : 0;
            if (!cache.computeIfAbsent(List.of(outcome, soil, quantity), key ->
                    support.allows(item().item().id(), kind, soil, outcome, quantity))) excluded.add(cell.id());
        }
        var request = new FrontierV3FieldSelections.Request(actor, cycle, origin, demand, occupied, harvest, excluded, limit);
        var choices = new ArrayList<FrontierV3FieldSelections.Choice>();
        try (var sessions = new FrontierV3FieldSelections.Sessions()) {
            var calculation = new FrontierV3FieldSelections(List.of(() -> request), sessions, choices::add);
            calculation.advance().orElseThrow();
        }
        return choices.getFirst().target();
    }
}
