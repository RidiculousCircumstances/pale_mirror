package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** One candidate pipeline, with retained jobs under extraction authority. */
final class SettlementDig extends SettlementWork {
    private final SettlementMining mines;
    private final TurnQueue.Delivery changed;
    private MiningWorkSelection.Preparation preparation;

    SettlementDig(TurnQueue queue, SettlementOpening opening, SettlementAdmission owners,
            SettlementMining mines, List<TurnQueue.Wake> turns, TurnQueue.Delivery changed) {
        super(queue, opening, owners, turns, new ArrayList<>());
        this.mines = mines;
        this.changed = changed;
    }

    List<Map<String, Object>> audit() { return List.copyOf(audit); }

    private MiningWorkSelection.Input capture(long tick) {
        var stock = owners.stock();
        var workers = opening.workers(stock);
        var people = workers.people().stream().map(worker -> new MiningWorkSelection.Person(worker.authority(),
                worker.body(), worker.facts(), worker.hot(), worker.cold())).toList();
        var tools = workers.tools().stream().map(source -> new MiningWorkSelection.Tool(source.state(),
                source.storage(), source.returning(), source.hot(), source.cold())).toList();
        return new MiningWorkSelection.Input(opening.state.geography(), mines.state(), owners.economy(), people, tools,
                stock, opening.state.storage, opening.population.view(), Set.of(), tick);
    }

    @Override String scope() { return "extraction"; }
    @Override CanonicalOwnerId controller() { return mines.state().owner(); }
    @Override Optional<SurfaceAnchor> goal() { return job().goal(); }
    @Override Optional<MovementOrder> movementOrder() { return job().movementOrder(); }
    @Override Optional<ShipmentEndpoint> toolSource() { return Optional.of(job().toolClaim().source()); }
    @Override Optional<ResidentAuthorityState.Grant> grant() { return job().activeGrant(person()); }
    @Override boolean openStock() { return job().stock().isPresent(); }

    private MiningJob job() { return mines.state().jobs().get(actor); }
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
            changed.run();
            return;
        }
        if (current.release().isPresent() && person().current().isPresent()) {
            approve(current.release().orElseThrow());
            wake("extraction/released");
            return;
        }
        if (current.phase() == MiningJob.Phase.EFFECT || current.phase() == MiningJob.Phase.ACKNOWLEDGE) {
            applyEffect(current, at);
            wake("extraction/effect");
            return;
        }
        if (current.stock().filter(change -> !owners.stock().accepted(change)).isPresent()) {
            var operation = current.stock().orElseThrow();
            owners.transfer(operation, at);
            audit.add(Map.of("tick", at, "command", operation.operation().kind().name(), "stockRevision", owners.stock().revision()));
            wake("extraction/borrow-receipt");
            return;
        }
        if ((current.phase() == MiningJob.Phase.TO_FACE || current.phase() == MiningJob.Phase.TO_STORE
                || current.phase() == MiningJob.Phase.DRAIN) && current.stock().isEmpty() && current.toolRequest().isEmpty()
                && pausedForMeal(() -> mines.publish(inspect(Optional.empty()).orElseThrow()))) return;
        var proposed = inspect(Optional.empty());
        if (proposed.isPresent()) {
            mines.publish(proposed.orElseThrow());
            audit.add(Map.of("tick", at, "old", current.phase(), "phase", job() == null ? "RETIRED" : job().phase().name(), "jobRevision", mines.state().revision()));
            wake("extraction/publication");
            return;
        }
        if (current.toolRequest().isPresent()) {
            var command = current.toolRequest().orElseThrow();
            queue.post(at, TurnQueue.Lane.PUBLISH, "equipment/extraction", () -> {
                turns.add(queue.dispatch());
                deliver(command);
            });
            return;
        }
        if (current.goal().filter(station -> !station.equals(body().body().location().supportingSurface())).isPresent()) {
            travel();
            return;
        }
        if (current.phase() == MiningJob.Phase.TAKE_TOOL || current.phase() == MiningJob.Phase.RETURN_TOOL) {
            var request = inspect(Optional.empty(), toolTransfer());
            if (request.isPresent()) {
                mines.publish(request.orElseThrow());
                wake("extraction/equipment-loan");
                return;
            }
        }
        var running = current.work().map(MiningJob.Work::progress).filter(WorkProgress::running);
        if (running.isPresent() && running.orElseThrow().activeUntilTick() > at) {
            var due = running.orElseThrow().activeUntilTick();
            audit.add(Map.of("tick", at, "phase", current.phase(), "workDue", due));
            queue.post(due, TurnQueue.Lane.REVIEW, "extraction/work-due", this::advance);
            return;
        }
        var rules = opening.state.world.ruleset();
        var admission = OrdinaryWorkReadiness.admission(rules, opening.population.view(), person().profile().orElseThrow(), at);
        if (current.phase() == MiningJob.Phase.DRAIN && !admission.permitted()) {
            var due = SettlementDailySchedule.from(rules.residentLife()).nextWindowBoundaryAfter(at);
            audit.add(Map.of("tick", at, "phase", current.phase().name(), "wait", admission.reason().name(),
                    "dayPart", admission.window(), "next", due, "worker", actor.value(), "held", item().item().custody()));
            rest(due, "extraction/work-window", this::advance);
            return;
        }
        audit.add(Map.of("tick", at, "phase", current.phase().name(), "firstWait", "NO_CHANGE"));
        opening.waits.await(scope() + "/" + actor.value(), current, at, this::advance);
    }

    private Optional<ActorContainerItemOrder> destination(MiningJob task) {
        if (task.phase() != MiningJob.Phase.DRAIN) return Optional.empty();
        return task.loadedCargo(owners.stock().resources())
                .flatMap(account -> destination(task.id(), account, task.admission().operation().sequence()));
    }

    private Optional<ResourceStockColdChange.Transfer> transfer(MiningJob task) {
        if (task.phase() != MiningJob.Phase.DEPOSIT) return Optional.empty();
        var loan = task.stock().filter(ResourceStockChange.Borrow.class::isInstance)
                .map(MiningJob::access).filter(owners.stock()::accepted);
        return transfer(task.delivery().orElseThrow(), loan);
    }

    private Optional<ExactEquipmentChange> toolTransfer() {
        var source = job().phase() == MiningJob.Phase.TAKE_TOOL ? job().toolClaim().source() : job().toolReturn();
        var snapshot = image(source.containerId());
        return OwnedMiningWork.coldTool(job(), grant().orElseThrow(), item(), new OwnedWorkEffect.ColdResult(body(), vacancy()),
                owners.stock(), capacity(source.containerId(), snapshot), snapshot).map(value -> value);
    }

    private Optional<ExtractionOwnerState.JobChanged> inspect(Optional<MiningJob> offer) {
        return inspect(offer, Optional.empty());
    }

    private Optional<ExtractionOwnerState.JobChanged> inspect(Optional<MiningJob> offer, Optional<ExactEquipmentChange> toolAction) {
        var current = Optional.ofNullable(job());
        var rules = opening.state.world.ruleset();
        var at = queue.dispatch().tick();
        var readiness = OrdinaryWorkReadiness.admission(rules, opening.population.view(), person().profile().orElseThrow(), at);
        var cold = new OwnedWorkEffect.ColdResult(body(), vacancy());
        var effect = current.filter(work -> work.phase() == MiningJob.Phase.WORK)
                .filter(work -> work.work().orElseThrow().progress().complete() && work.stock().filter(owners.stock()::accepted).isPresent())
                .flatMap(work -> OwnedMiningWork.cold(rules, mines.state(), work, grant().orElseThrow(), item(), owners.stock(), cold));
        var captured = new MiningWorkReview.Input(actor, current, person(), body(), owners.economy(), item(), owners.stock(),
                Optional.empty(), Optional.of(cold), offer, toolAction, effect, current.flatMap(this::destination), Optional.empty(),
                current.flatMap(this::transfer),
                current.filter(task -> task.phase() == MiningJob.Phase.DEPOSIT).flatMap(MiningJob::delivery).filter(this::receiverFull).isPresent(), readiness.permitted(), at, current.flatMap(this::returning));
        return MiningWorkReview.review(mines.state(), rules, captured);
    }

    private void applyEffect(MiningJob active, long at) {
        if (active.phase() == MiningJob.Phase.ACKNOWLEDGE) {
            var next = OwnedMiningWork.acknowledged(opening.state.world.ruleset(), mines.state(), active, item(), owners.stock(),
                    person().profile(), opening.equipment(), at);
            mines.publish(new ExtractionOwnerState.JobChanged(actor, Optional.of(active), Optional.of(next)));
            return;
        }
        var work = active.work().orElseThrow();
        var outcome = work.completed().orElseThrow();
        if (outcome.output().filter(message -> !owners.stock().accepted(message)).isPresent()) {
            owners.transfer(outcome.output().orElseThrow(), at);
            return;
        }
        if (!item().lastWork().equals(Optional.of(outcome.tool()))) {
            exact(outcome.tool());
            return;
        }
        mines.publish(new ExtractionOwnerState.ChildApplied(active, at));
        audit.add(Map.of("tick", at, "actor", actor.value(), "site", work.site().value(), "cell", work.cell(),
                "output", outcome.output().map(value -> value.output().quantity()).orElse(0), "ownerRevision", mines.state().revision()));
        changed.run();
    }

    private Optional<ShipmentEndpoint> returning(MiningJob task) {
        return task.toolRequest().isEmpty() && (task.phase() == MiningJob.Phase.TO_RETURN_TOOL || task.phase() == MiningJob.Phase.RETURN_TOOL)
                ? toolReceiver(task.toolReturn()) : Optional.empty();
    }

    private void authorize() {
        turns.add(queue.dispatch());
        var offer = job();
        if (!admits(offer.admission())) {
            mines.publish(new ExtractionOwnerState.JobChanged(actor, Optional.of(offer), Optional.empty()));
            wake("extraction/refused");
            return;
        }
        approve(offer.admission());
        queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, "extraction/reservation", () -> {
            turns.add(queue.dispatch());
            mines.publish(inspect(Optional.empty()).orElseThrow());
            var requestTool = mines.state().jobs().get(actor).toolRequest().orElseThrow();
            queue.post(queue.dispatch().tick(), TurnQueue.Lane.PUBLISH, "equipment/reserve", () -> {
                turns.add(queue.dispatch());
                var actual = opening.tools.get(implement).apply(requestTool);
                opening.tools.put(implement, actual);
                audit.add(Map.of("tick", queue.dispatch().tick(), "exact", implement.value(),
                        "equipmentRevision", actual.revision(), "custody", actual.item().custody(),
                        "reserved", actual.reservation().isPresent()));
                wake("extraction/tool-reserved");
            });
        });
    }

    void begin() {
        turns.add(queue.dispatch());
        if (SettlementDailySchedule.from(opening.state.world.ruleset().residentLife()).windowAt(queue.dispatch().tick())
                != SettlementDailySchedule.Window.WORK) return;
        if (preparation != null || !mines.state().jobs().isEmpty()
                || MiningProductionRequests.read(owners.stock(), mines.state()).isEmpty()) return;
        preparation = new MiningWorkSelection.Preparation(capture(queue.dispatch().tick()));
        next();
    }

    private void next() {
        queue.resume("extraction/job", () -> {
            turns.add(queue.dispatch());
            var answer = FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(preparation::advance));
            if (answer.isEmpty()) {
                next();
                return;
            }
            var predecessor = preparation.capture();
            var auditRow = new TreeMap<>(Map.<String, Object>of());
            auditRow.put("tick", queue.dispatch().tick());
            auditRow.put("reason", preparation.reason());
            auditRow.put("staffPublication", predecessor.economy().revision());
            audit.add(auditRow);
            preparation = null;
            var choice = answer.orElseThrow();
            choice.job().ifPresent(job -> queue.post(queue.dispatch().tick(), TurnQueue.Lane.PUBLISH, "extraction/job-admit", () -> {
                turns.add(queue.dispatch());
                if (!MiningProductionRequests.sameSelection(MiningProductionRequests.read(predecessor.stock(), predecessor.mines()),
                        MiningProductionRequests.read(owners.stock(), mines.state()))) {
                    auditRow.put("retry", "SOURCE_USE_CHANGED");
                    begin();
                    return;
                }
                actor = job.actor();
                implement = job.toolClaim().target().subject();
                var selection = inspect(Optional.of(job));
                if (selection.isEmpty()) {
                    auditRow.put("retry", "DECLINED_ON_PUBLICATION");
                    return;
                }
                mines.publish(selection.orElseThrow());
                queue.post(queue.dispatch().tick() + 1, TurnQueue.Lane.INPUT, "resident/admit", this::authorize);
                auditRow.put("actor", job.actor().value());
                auditRow.put("admitted", mines.state().revision());
            }));
        });
    }
}
