package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Finds the next woodcutter while the accepted plan still wants trees. Those already at work go on by themselves. */
final class SettlementFelling {
    private final TurnQueue queue;
    private final SettlementOpening opening;
    private final SettlementAdmission owners;
    private final SettlementTimber forest;
    private final List<TurnQueue.Wake> turns;
    private final List<Map<String, Object>> audit = new ArrayList<>();
    /** Work places without a route in or out, until the next working window, as on the server. */
    private final Map<TimberWorkSelection.TreeContact, Long> rejected = new HashMap<>();
    private TimberWorkSelection.Preparation preparation;
    /** An offer carries the next work number of the forest. No other search may start until its tool is reserved,
     * or two workers would choose the same one. */
    private boolean offered, again;

    SettlementFelling(TurnQueue queue, SettlementOpening opening, SettlementAdmission owners, SettlementTimber forest, List<TurnQueue.Wake> turns) {
        this.queue = queue;
        this.opening = opening;
        this.owners = owners;
        this.forest = forest;
        this.turns = turns;
    }

    List<Map<String, Object>> audit() { return List.copyOf(audit); }

    private TimberWorkSelection.Input capture(long tick) {
        var stock = owners.stock();
        var workers = opening.workers(stock);
        rejected.values().removeIf(until -> until <= tick);
        return new TimberWorkSelection.Input(opening.state.geography(), forest.state(), owners.economy(), workers.people(), workers.tools(),
                opening.population.view(), stock, opening.state.storage, Set.copyOf(rejected.keySet()), Set.of(), tick);
    }

    void begin() {
        turns.add(queue.dispatch());
        if (offered || preparation != null) {
            again = true;
            return;
        }
        if (TimberProductionRequests.read(owners.stock(), forest.state()).isEmpty()) return;
        preparation = new TimberWorkSelection.Preparation(capture(queue.dispatch().tick()));
        next();
    }

    private void next() {
        queue.resume("forestry/job", () -> {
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
            var choice = answer.orElseThrow().job();
            if (choice.isEmpty()) {
                repeat();
                return;
            }
            offered = true;
            queue.post(queue.dispatch().tick(), TurnQueue.Lane.PUBLISH, "forestry/job-admit", () -> {
                turns.add(queue.dispatch());
                admit(choice.orElseThrow(), predecessor, auditRow);
            });
        });
    }

    private void admit(ForestryJob job, TimberWorkSelection.Input predecessor, Map<String, Object> auditRow) {
        if (!TimberProductionRequests.sameSelection(TimberProductionRequests.read(predecessor.stock(), predecessor.forest()),
                TimberProductionRequests.read(owners.stock(), forest.state()))) {
            auditRow.put("retry", "SOURCE_USE_CHANGED");
            offered = false;
            begin();
            return;
        }
        if (!new SettlementCut(job, queue, opening, owners, forest, turns, audit, rejected, this::begin).start(job, this::another)) {
            auditRow.put("retry", "DECLINED_ON_PUBLICATION");
            offered = false;
            repeat();
            return;
        }
        auditRow.put("actor", job.actor().value());
        auditRow.put("admitted", forest.state().revision());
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
