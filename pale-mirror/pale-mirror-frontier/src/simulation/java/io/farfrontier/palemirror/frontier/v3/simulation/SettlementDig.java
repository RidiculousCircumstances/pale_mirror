package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** One miner from admission to retirement. The mines keep the job; one instance per grant. */
final class SettlementDig extends SettlementWork {
    private final SettlementMining mines;
    private final TurnQueue.Delivery changed;
    /** Runs once the tool is reserved or the offer is gone: only then may another worker choose a tool. */
    private TurnQueue.Delivery answered;
    /** Faces and tools without a way to them, until the next work window. The choice of work leaves them out. */
    private final Map<MiningWorkSelection.Contact, Long> rejected;
    private Optional<ActivityRouteRefusal> refusal = Optional.empty();

    SettlementDig(MiningJob offer, TurnQueue queue, SettlementOpening opening, SettlementAdmission owners,
            SettlementMining mines, List<TurnQueue.Wake> turns, List<Map<String, Object>> audit,
            Map<MiningWorkSelection.Contact, Long> rejected, TurnQueue.Delivery changed) {
        super(queue, opening, owners, turns, audit);
        this.mines = mines;
        this.rejected = rejected;
        this.changed = changed;
        actor = offer.actor();
        implement = offer.toolClaim().target().subject();
    }

    /** False when the current owners decline the offer. */
    boolean start(MiningJob offer, TurnQueue.Delivery answered) {
        this.answered = answered;
        var selection = inspect(Optional.of(offer));
        if (selection.isEmpty()) return false;
        mines.publish(selection.orElseThrow());
        queue.post(queue.dispatch().tick() + 1, TurnQueue.Lane.INPUT, "resident/admit", this::authorize);
        return true;
    }

    @Override String scope() { return "extraction"; }
    @Override CanonicalOwnerId controller() { return mines.state().owner(); }
    @Override Optional<SurfaceAnchor> goal() { return job().goal(); }
    @Override Optional<MovementOrder> movementOrder() { return job().movementOrder(); }
    @Override Optional<ShipmentEndpoint> toolSource() { return Optional.of(job().toolClaim().source()); }
    @Override List<KnownPedestrianRouteKnowledge.SettlementPassage> passages(FrontierWorldState geometry) {
        return gathererPassages(geometry, job().returnTo(), Optional.of(job().toolReturn()), job().delivery());
    }
    @Override Optional<ResidentAuthorityState.Grant> grant() { return job().activeGrant(person()); }
    @Override boolean openStock() { return job().stock().isPresent(); }

    private MiningJob job() { return mines.state().jobs().get(actor); }
    @Override void wake(String why) {
        queue.post(queue.dispatch().tick(), TurnQueue.Lane.REVIEW, why, this::advance);
    }

    /** The shared review gives the job up and brings the tool back, as it does for the server. */
    @Override protected boolean refused(SurfaceAnchor station) {
        var phase = job().phase();
        if (phase != MiningJob.Phase.TO_FACE && phase != MiningJob.Phase.TO_TOOL
                || job().stock().isPresent() || job().toolRequest().isPresent() || refusal.isPresent()) return false;
        var origin = body().body().location().supportingSurface();
        refusal = Optional.of(new ActivityRouteRefusal(grant().orElseThrow(), movementOrder().orElseThrow(), origin,
                PedestrianRouteResult.Status.NO_PATH));
        rejected.put(new MiningWorkSelection.Contact(actor, origin, station),
                SettlementDailySchedule.from(opening.state.world.ruleset().residentLife()).nextWindowBoundaryAfter(queue.dispatch().tick()));
        wake("extraction/unreachable");
        return true;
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
                && paused(() -> mines.publish(inspect(Optional.empty()).orElseThrow()))) return;
        var proposed = inspect(Optional.empty());
        if (proposed.isPresent()) {
            mines.publish(proposed.orElseThrow());
            refusal = Optional.empty();
            // A colleague may be waiting for the one store access of this trade.
            opening.waits.published(queue);
            audit.add(Map.of("tick", at, "worker", actor.value(), "old", current.phase(), "phase", job() == null ? "RETIRED" : job().phase().name(), "jobRevision", mines.state().revision()));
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
        if (current.phase() == MiningJob.Phase.DRAIN && !admission.permits(true)) {
            var due = SettlementDailySchedule.from(rules.residentLife()).nextWindowBoundaryAfter(at);
            audit.add(Map.of("tick", at, "phase", current.phase().name(), "wait", admission.reason().name(),
                    "readiness", admission.reason(), "next", due, "worker", actor.value(), "held", item().item().custody()));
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
                current.filter(task -> task.phase() == MiningJob.Phase.DEPOSIT).flatMap(MiningJob::delivery).filter(this::receiverFull).isPresent(), readiness.permits(current.isPresent()), at, current.flatMap(this::returning), refusal)
                .fit(OrdinaryWorkReadiness.fitnessPermille(rules, opening.population.view(), actor, at));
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
                ? toolHome(task.toolReturn()) : Optional.empty();
    }

    private void authorize() {
        turns.add(queue.dispatch());
        var offer = job();
        if (!admits(offer.admission())) {
            mines.publish(new ExtractionOwnerState.JobChanged(actor, Optional.of(offer), Optional.empty()));
            wake("extraction/refused");
            answered.run();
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
                answered.run();
            });
        });
    }
}
