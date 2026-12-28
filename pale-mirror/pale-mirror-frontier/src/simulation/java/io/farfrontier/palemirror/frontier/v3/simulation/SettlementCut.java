package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** One woodcutter from admission to retirement. The forest keeps the job; one instance per grant. */
final class SettlementCut extends SettlementWork {
    private final SettlementTimber forest;
    private TimberWorkSelection.ExitPreparation exit;
    private boolean exitReady;
    private boolean exitRefused;
    private TimberContinuation continuation;
    private Optional<ForestryJob.Work> nextTree = Optional.empty();
    /** Work places without a route in or out, until the next working window, as on the server. */
    private final Map<TimberWorkSelection.TreeContact, Long> rejected;
    private final TurnQueue.Delivery changed;
    /** Runs once the tool is reserved or the offer is gone: only then may another worker choose a tool. */
    private TurnQueue.Delivery answered;

    private void proveDeparture() {
        var here = body().body();
        if (exit == null) {
            var facts = ActorActuationFacts.owned(here.owner(), here.location(), Optional.empty(), person());
            exit = new TimberWorkSelection.ExitPreparation(job().work().orElseThrow().felling(), person().profile().orElseThrow(), facts);
        }
        var status = exit.advance(opening.state.geography());
        if (status.isEmpty()) {
            queue.resume("forestry/egress", this::advance);
            return;
        }
        exitReady = status.orElseThrow().isPresent();
        if (!exitReady) reject(job().goal().orElseThrow());
        audit.add(Map.of("tick", queue.dispatch().tick(), "egress", exit.reason(), "route", exit.routeStatus(), "current", exit.current(opening.state.geography())));
        wake("forestry/egress-checked");
    }

    private void reject(SurfaceAnchor station) {
        exitRefused = true;
        rejected.put(new TimberWorkSelection.TreeContact(job().work().orElseThrow().felling().tree().id(), station),
                SettlementDailySchedule.from(opening.state.world.ruleset().residentLife()).nextWindowBoundaryAfter(queue.dispatch().tick()));
    }

    /** The shared review drains the job with its axe; the next choice leaves this contact out. */
    @Override protected boolean refused(SurfaceAnchor station) {
        if (job().phase() == ForestryJob.Phase.TO_GROVE) {
            exitRefused = true;
            var until = SettlementDailySchedule.from(opening.state.world.ruleset().residentLife()).nextWindowBoundaryAfter(queue.dispatch().tick());
            job().planting().orElseThrow().trees().forEach(tree -> rejected.put(new TimberWorkSelection.TreeContact(tree, station), until));
            wake("forestry/grove-unreachable");
            return true;
        }
        if (job().phase() != ForestryJob.Phase.TO_TREE || job().stock().isPresent() || job().toolRequest().isPresent()) return false;
        reject(station);
        wake("forestry/unreachable");
        return true;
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
        var output = completion.output().orElse(null);
        if (output != null && !owners.stock().accepted(output)) {
            owners.transfer(output, now);
            audit.add(Map.of("tick", now, "quantity", output.output().quantity(), "product", output.output().itemKind(),
                    "credit", output.account().value(), "revision", owners.stock().revision()));
            wake("forestry/extraction");
            return;
        }
        if (!completion.result().observe(Optional.of(owners.stock()), Optional.of(item())).ready())
            throw new IllegalStateException("missing published wear or timber receipt");
        forest.publish(ForestryOwnerState.ChildApplied.settle(opening.state.world.ruleset().forestry(), io.farfrontier.palemirror.frontier.v3.model.forestry.HusbandryGround.of(opening.state.world), forest.state(), actual, now));
        var settled = job();
        var prior = settled.work().orElseThrow();
        audit.add(Map.of("tick", now, "applied", prior.applied(), "tree", prior.felling().tree().id().toString(), "clearing", prior.felling().clearing(),
                "revision", forest.state().revision()));
        var remaining = prior.advance();
        var changed = settled.transition(remaining.isPresent() ? ForestryJob.Phase.WORK : ForestryJob.Phase.DRAIN,
                Optional.empty(), remaining, settled.stock().flatMap(ForestryWorkReview::release), Optional.empty(), Optional.empty(), now);
        forest.publish(new ForestryOwnerState.JobChanged(actor, Optional.of(settled), Optional.of(changed)));
        wake("forestry/receipt");
    }

    @Override String scope() { return "forestry"; }
    @Override CanonicalOwnerId controller() { return forest.state().owner(); }
    @Override Optional<SurfaceAnchor> goal() { return job().goal(); }
    @Override Optional<MovementOrder> movementOrder() { return job().movementOrder(); }
    @Override Optional<ShipmentEndpoint> toolSource() { return Optional.of(job().toolClaim().source()); }
    @Override List<KnownPedestrianRouteKnowledge.SettlementPassage> passages(FrontierWorldState geometry) {
        return gathererPassages(geometry, job().returnTo(), Optional.of(job().toolReturn()), job().delivery());
    }
    @Override Optional<ResidentAuthorityState.Grant> grant() { return job().activeGrant(person()); }
    @Override boolean openStock() { return job().stock().isPresent(); }

    private ForestryJob job() { return forest.state().jobs().get(actor); }
    @Override void wake(String why) {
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
            continuation = null;
            exitReady = exitRefused = false;
            changed.run();
            return;
        }
        if (exitRefused && current.phase() != ForestryJob.Phase.TO_TREE && current.phase() != ForestryJob.Phase.TO_GROVE) {
            exit = null;
            exitRefused = false;
        }
        if (current.work().isEmpty()) {
            // The next tree needs its own proof of a way out.
            exit = null;
            exitReady = false;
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
        if ((current.phase() == ForestryJob.Phase.TO_TREE && !exitReady || current.phase() == ForestryJob.Phase.TO_STORE
                || current.phase() == ForestryJob.Phase.DRAIN) && current.stock().isEmpty() && current.toolRequest().isEmpty()
                && paused(() -> forest.publish(inspect(Optional.empty()).orElseThrow()))) return;
        if (!seekTree(current)) return;
        var proposed = inspect(Optional.empty());
        nextTree = Optional.empty();
        if (proposed.isPresent()) {
            forest.publish(proposed.orElseThrow());
            // A colleague may be waiting for the one store access of this trade.
            opening.waits.published(queue);
            audit.add(Map.of("tick", at, "worker", actor.value(), "old", current.phase(), "phase", job() == null ? "RETIRED" : job().phase().name(), "jobRevision", forest.state().revision()));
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
        var running = current.planting().map(ForestryJob.Planting::progress).or(() -> current.work().map(ForestryJob.Work::progress)).filter(WorkProgress::running);
        if (running.isPresent() && running.orElseThrow().activeUntilTick() > at) {
            var due = running.orElseThrow().activeUntilTick();
            audit.add(Map.of("tick", at, "phase", current.phase(), "workDue", due));
            queue.post(due, TurnQueue.Lane.REVIEW, "forestry/work-due", this::advance);
            return;
        }
        var rules = opening.state.world.ruleset();
        var admission = OrdinaryWorkReadiness.admission(rules, opening.population.view(), person().profile().orElseThrow(), at);
        if (current.phase() == ForestryJob.Phase.DRAIN && !admission.permits(true)) {
            var due = SettlementDailySchedule.from(rules.residentLife()).nextWindowBoundaryAfter(at);
            audit.add(Map.of("tick", at, "phase", current.phase().name(), "wait", admission.reason().name(),
                    "readiness", admission.reason(), "next", due, "worker", actor.value(), "held", item().item().custody()));
            rest(due, "forestry/work-window", this::advance);
            return;
        }
        audit.add(Map.of("tick", at, "phase", current.phase().name(), "firstWait", "NO_CHANGE"));
        opening.waits.await(scope() + "/" + actor.value(), current, at, this::advance);
    }

    /** False while the search for another tree of this visit still runs. */
    private boolean seekTree(ForestryJob current) {
        if (current.phase() != ForestryJob.Phase.DRAIN || current.work().isPresent() || grant().isEmpty() || body().travel().isPresent()
                || item().retired() || !OrdinaryWorkReadiness.admission(opening.state.world.ruleset(), opening.population.view(),
                    person().profile().orElseThrow(), queue.dispatch().tick()).permits(true)
                || !owners.economy().permissions().permits(ResidentWorkKind.FORESTRY, actor)
                || StationSupplyPlanning.maintenanceBacked(owners.stock(), implement)
                || TimberProductionRequests.select(owners.stock(), forest.state()).availableItems().isEmpty()) {
            continuation = null;
            return true;
        }
        long tick = queue.dispatch().tick();
        if (continuation == null) {
            rejected.values().removeIf(until -> until <= tick);
            var load = TimberContinuation.load(owners.stock(), current);
            continuation = new TimberContinuation(forest.state(), current, grant().orElseThrow(), person(), opening.facts(actor), item(),
                    opening.state.geography(), body().body().location().supportingSurface(), Optional.empty(), Set.copyOf(rejected.keySet()),
                    Set.of(), owners.stock(), opening.state.storage, false, tick, load);
        }
        var search = continuation;
        var answer = FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(() -> PedestrianRoutePlanning.prepareCursor(
                PedestrianRoutePlanning.readView(), PedestrianCalculationMemory.empty(), () -> search.advance(opening.state.geography())).observation().result()));
        if (answer.isEmpty()) {
            queue.resume("forestry/next-tree", this::advance);
            return false;
        }
        nextTree = answer.orElseThrow().flatMap(TimberContinuation.Next::work);
        var load = TimberContinuation.load(owners.stock(), current);
        var here = body().body().location().supportingSurface().support();
        long near = forest.state().sources().values().stream().filter(source -> TimberContinuation.fits(opening.state.world.ruleset(), load, source.tree())
                && here.manhattanDistance(source.tree().declaration().origin()) <= 48).count();
        audit.add(Map.of("tick", tick, "near", near, "wanted", TimberProductionRequests.select(owners.stock(), forest.state()).quotedTrees().size(), "nextTree", nextTree.map(work -> work.felling().tree().id().toString()).orElse("NONE"),
                "candidates", search.candidateCount(), "carried", load.map(TimberContinuation.Load::quantity).orElse(0)));
        continuation = null;
        return true;
    }

    private Optional<ActorContainerItemOrder> destination(ForestryJob task) {
        if (task.phase() != ForestryJob.Phase.DRAIN) return Optional.empty();
        return destination(task.id(), task.cargoAccount(), task.admission().operation().sequence());
    }

    private Optional<ResourceStockColdChange.Transfer> transfer(ForestryJob task) {
        if (task.phase() != ForestryJob.Phase.DEPOSIT) return Optional.empty();
        var loan = task.stock().filter(ResourceStockChange.Borrow.class::isInstance)
                .map(ForestryJob::access).filter(owners.stock()::accepted);
        return transfer(task.delivery().orElseThrow(), loan);
    }

    private Optional<ExactEquipmentChange> transferIntent() {
        var active = job();
        if (active == null || active.toolRequest().isPresent() || body().travel().isPresent()) return Optional.empty();
        boolean take = active.phase() == ForestryJob.Phase.TAKE_TOOL;
        if (!take && active.phase() != ForestryJob.Phase.RETURN_TOOL) return Optional.empty();
        return transferTool(take, take ? active.toolClaim().source() : active.toolReturn(), active.toolClaim());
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
        var captured = new ForestryWorkReview.Input(actor, current, a, b, owners.economy(), opening.tools.get(implement), owners.stock(),
                Optional.empty(), Optional.of(physical), offer, transferIntent(), effect,
                current.flatMap(this::destination), Optional.empty(), current.flatMap(this::transfer),
                current.filter(task -> task.phase() == ForestryJob.Phase.DEPOSIT).flatMap(ForestryJob::delivery).filter(this::receiverFull).isPresent(), admission.permits(current.isPresent()), turn.tick(), current.flatMap(this::returning),
                exitRefused, nextTree, Optional.empty(), false, exitReady,
                current.filter(task -> task.phase() == ForestryJob.Phase.DRAIN && task.work().isEmpty()).flatMap(task -> GrovePlanting.next(opening.state.world, forest.state(),
                        b.body().location().supportingSurface(), rejected.keySet(), turn.tick())))
                .fit(OrdinaryWorkReadiness.fitnessPermille(rules, opening.population.view(), actor, turn.tick()));
        return ForestryWorkReview.review(forest.state(), rules, captured);
    }

    private Optional<ShipmentEndpoint> returning(ForestryJob task) {
        return task.toolRequest().isEmpty() && (task.phase() == ForestryJob.Phase.TO_RETURN_TOOL || task.phase() == ForestryJob.Phase.RETURN_TOOL)
                ? toolHome(task.toolReturn()) : Optional.empty();
    }

    private void authorize() {
        turns.add(queue.dispatch());
        var offer = job();
        if (!admits(offer.admission())) {
            forest.publish(new ForestryOwnerState.JobChanged(actor, Optional.of(offer), Optional.empty()));
            wake("forestry/refused");
            answered.run();
            return;
        }
        approve(offer.admission());
        queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, "forestry/reservation", () -> {
            turns.add(queue.dispatch());
            forest.publish(inspect(Optional.empty()).orElseThrow());
            var requestTool = forest.state().jobs().get(actor).toolRequest().orElseThrow();
            queue.post(queue.dispatch().tick(), TurnQueue.Lane.PUBLISH, "equipment/reserve", () -> {
                turns.add(queue.dispatch());
                var actual = opening.tools.get(implement).apply(requestTool);
                opening.tools.put(implement, actual);
                audit.add(Map.of("tick", queue.dispatch().tick(), "exact", implement.value(),
                        "equipmentRevision", actual.revision(), "custody", actual.item().custody(),
                        "reserved", actual.reservation().isPresent()));
                wake("forestry/tool-reserved");
                answered.run();
            });
        });
    }

    SettlementCut(ForestryJob offer, TurnQueue queue, SettlementOpening opening, SettlementAdmission owners, SettlementTimber forest,
            List<TurnQueue.Wake> turns, List<Map<String, Object>> audit, Map<TimberWorkSelection.TreeContact, Long> rejected,
            TurnQueue.Delivery changed) {
        super(queue, opening, owners, turns, audit);
        this.forest = forest;
        this.rejected = rejected;
        this.changed = changed;
        actor = offer.actor();
        implement = offer.toolClaim().target().subject();
    }

    /** False when the current owners decline the offer. */
    boolean start(ForestryJob offer, TurnQueue.Delivery answered) {
        this.answered = answered;
        var selection = inspect(Optional.of(offer));
        if (selection.isEmpty()) return false;
        forest.publish(selection.orElseThrow());
        queue.post(queue.dispatch().tick() + 1, TurnQueue.Lane.INPUT, "resident/admit", this::authorize);
        return true;
    }
}
