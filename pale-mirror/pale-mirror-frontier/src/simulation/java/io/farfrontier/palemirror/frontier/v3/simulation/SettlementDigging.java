package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Finds the next miner while the accepted plan still wants ore or stone. Those already at work go on by themselves. */
final class SettlementDigging {
    private final TurnQueue queue;
    private final SettlementOpening opening;
    private final SettlementAdmission owners;
    private final SettlementMining mines;
    private final List<TurnQueue.Wake> turns;
    private final TurnQueue.Delivery changed;
    private final List<Map<String, Object>> audit = new ArrayList<>();
    private final Map<MiningWorkSelection.Contact, Long> rejected = new HashMap<>();
    private MiningWorkSelection.Preparation preparation;
    /** An offer carries the next work number of the mines. No other search may start until its tool is reserved,
     * or two workers would choose the same one. */
    private boolean offered, again;

    SettlementDigging(TurnQueue queue, SettlementOpening opening, SettlementAdmission owners, SettlementMining mines,
            List<TurnQueue.Wake> turns, TurnQueue.Delivery changed) {
        this.queue = queue;
        this.opening = opening;
        this.owners = owners;
        this.mines = mines;
        this.turns = turns;
        this.changed = changed;
    }

    List<Map<String, Object>> audit() { return List.copyOf(audit); }

    private MiningWorkSelection.Input capture(long tick) {
        rejected.values().removeIf(until -> until <= tick);
        var stock = owners.stock();
        var workers = opening.workers(stock);
        var people = workers.people().stream().map(worker -> new MiningWorkSelection.Person(worker.authority(),
                worker.body(), worker.facts(), worker.hot(), worker.cold())).toList();
        var tools = workers.tools().stream().map(source -> new MiningWorkSelection.Tool(source.state(),
                source.storage(), source.returning(), source.hot(), source.cold())).toList();
        return new MiningWorkSelection.Input(opening.state.geography(), mines.state(), owners.economy(), people, tools,
                stock, opening.state.storage, opening.population.view(), Set.copyOf(rejected.keySet()), tick);
    }

    void begin() {
        turns.add(queue.dispatch());
        if (!SettlementDailySchedule.from(opening.state.world.ruleset().residentLife()).admitsWork(queue.dispatch().tick())) return;
        if (offered || preparation != null) {
            again = true;
            return;
        }
        if (MiningProductionRequests.read(owners.stock(), mines.state()).isEmpty()) return;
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
            var choice = answer.orElseThrow().job();
            if (choice.isEmpty()) {
                repeat();
                return;
            }
            offered = true;
            queue.post(queue.dispatch().tick(), TurnQueue.Lane.PUBLISH, "extraction/job-admit", () -> {
                turns.add(queue.dispatch());
                admit(choice.orElseThrow(), predecessor, auditRow);
            });
        });
    }

    private void admit(MiningJob job, MiningWorkSelection.Input predecessor, Map<String, Object> auditRow) {
        if (!MiningProductionRequests.sameSelection(MiningProductionRequests.read(predecessor.stock(), predecessor.mines()),
                MiningProductionRequests.read(owners.stock(), mines.state()))) {
            auditRow.put("retry", "SOURCE_USE_CHANGED");
            offered = false;
            begin();
            return;
        }
        if (!new SettlementDig(job, queue, opening, owners, mines, turns, audit, rejected, changed).start(job, this::another)) {
            auditRow.put("retry", "DECLINED_ON_PUBLICATION");
            offered = false;
            repeat();
            return;
        }
        auditRow.put("actor", job.actor().value());
        auditRow.put("admitted", mines.state().revision());
    }

    /** The plan may want more hands than this one. */
    private void another() {
        offered = false;
        begin();
    }

    private void repeat() {
        if (!again) return;
        again = false;
        begin();
    }
}
