package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** One active calculation per field owner. Capture and publication are separate turns. */
final class SettlementSowing {
    private final TurnQueue queue;
    private final SettlementOpening opening;
    private final SettlementAdmission owners;
    private final SettlementTimber forest;
    private final SettlementFields fields;
    private final SettlementMining mines;
    private final List<TurnQueue.Wake> turns;
    private final List<Map<String, Object>> audit = new ArrayList<>();
    private CultivationWorkSelection.Preparation selection;
    private CultivationWorkSelection.Advice demand;
    private CultivationOwnerState planned;
    private long retry;

    SettlementSowing(TurnQueue queue, SettlementOpening opening, SettlementAdmission owners, SettlementTimber forest,
            SettlementFields fields, SettlementMining mines, List<TurnQueue.Wake> turns) {
        this.queue = queue;
        this.opening = opening;
        this.owners = owners;
        this.forest = forest;
        this.fields = fields;
        this.mines = mines;
        this.turns = turns;
    }

    /** An offer carries the next work number of the field. Until it is admitted or refused no other
     * search may start: it would be given the same number. A request meanwhile is kept, not lost. */
    private boolean offered, again;

    List<Map<String, Object>> audit() { return List.copyOf(audit); }

    void begin() {
        turns.add(queue.dispatch());
        var tick = queue.dispatch().tick();
        var field = fields.state();
        if (offered) { again = true; return; }
        if (selection != null || field.fields().declarations().isEmpty() || tick < retry) return;
        fields.observeDetachedColumns();
        field = fields.state();
        planned = field;
        var stock = owners.stock();
        var workers = opening.workers(stock);
        var people = workers.people().stream().map(worker -> new CultivationWorkSelection.Person(worker.authority(),
                worker.body(), worker.facts(), worker.hot(), worker.cold(), worker.authority().generation())).toList();
        var tools = workers.tools().stream().map(source -> new CultivationWorkSelection.Tool(source.state(),
                source.storage(), source.returning(), source.hot(), source.cold(), false)).toList();
        demand = CultivationWorkSelection.Advice.calculate(opening.production(owners.economy(), stock, forest.state(), field, mines.state(), tick));
        selection = new CultivationWorkSelection.Preparation(new CultivationWorkSelection.Input(opening.state.geography(), field,
                owners.economy(), people, tools, stock, opening.equipment(), opening.population.view(), demand, Set.of(), tick));
        advance();
    }

    private void advance() {
        queue.resume("cultivation/work", () -> {
            var wake = queue.dispatch();
            turns.add(wake);
            var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, opening.state.home);
            selection.bind(new OwnerCalculationDependency("settlement/field", wake.sequence(), owner, Optional.empty()));
            var answer = FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(selection::advance));
            if (answer.isEmpty()) {
                advance();
                return;
            }
            var offer = answer.orElseThrow().job();
            audit.add(Map.of("at", wake.tick(), "missing", demand.missing(), "excluded", selection.exclusions(),
                    "actor", offer.map(job -> job.actor().value()).orElse(""), "site", offer.map(job -> job.site().value()).orElse("")));
            selection = null;
            if (offer.isEmpty()) {
                retry = wake.tick() + Math.max(1, opening.state.world.ruleset().cadence().resourceHarvestRetryInterval());
                return;
            }
            offered = true;
            queue.post(wake.tick(), TurnQueue.Lane.PUBLISH, "cultivation/admission", () -> {
                offered = false;
                admit(offer.orElseThrow());
                if (again) { again = false; begin(); }
            });
        });
    }

    private void admit(CultivationJob offer) {
        turns.add(queue.dispatch());
        var state = fields.state();
        if (state.pending().isPresent() || !state.fields().declarations().containsKey(offer.site())
                || !state.fields().cycle(offer.site()).layout().equals(planned.fields().cycle(offer.site()).layout())) {
            audit.add(Map.of("at", queue.dispatch().tick(), "admission", "LAND_PUBLICATION_CHANGED"));
            return;
        }
        var now = queue.dispatch().tick();
        var rules = opening.state.world.ruleset();
        var id = offer.actor();
        var resident = opening.person(id);
        var worker = opening.workers(owners.stock()).people().stream().filter(value -> value.authority().owner().subject().equals(id))
                .findFirst().orElseThrow();
        var tool = offer.equipment().map(value -> opening.tools.get(value.claim().target().subject()));
        var ordinary = OrdinaryWorkReadiness.admission(rules, opening.population.view(), resident.authority().profile().orElseThrow(), now);
        var kind = state.fields().declarations().get(offer.site()).kind();
        boolean harvest = demand.missing().getOrDefault(kind, 0L) > 0;
        var batch = demand.batches().getOrDefault(kind, new OwnedCropDemand.DeliveryBatch(64, 64));
        int quantity = OwnedCropDemand.dispatch(state, owners.stock(), opening.state.storage, kind, batch, id).quantity();
        var input = new CultivationWorkReview.Input(id, Optional.empty(), resident.authority(), resident.body(), owners.economy(),
                tool, owners.stock(), Optional.empty(), worker.cold(), Optional.of(offer), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, ordinary.permitted(),
                harvest, quantity, now, Optional.empty(), Optional.empty(), 0, opening.equipment());
        var change = CultivationWorkReview.review(state, rules, input);
        audit.add(Map.of("at", now, "actor", id.value(), "admission", CultivationWorkReview.admission(state, rules, input).reason()));
        if (change.isPresent()) {
            fields.publish(change.orElseThrow());
            new SettlementFieldJob(offer, queue, opening, owners, fields, turns, audit, this::begin, forest, mines).start();
        }
    }
}
