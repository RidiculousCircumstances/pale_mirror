package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

final class SettlementMining {
    private final SettlementFoundation state;
    private final TurnQueue queue;
    private final List<TurnQueue.Wake> turns;
    private final List<Map<String, Object>> audit = new ArrayList<>();
    private final SettlementTimber forest;
    private final SettlementFields fields;
    private final Runnable changed;
    private ExtractionOwnerState mines;
    private boolean searching;
    private long nextReview;

    SettlementMining(SettlementFoundation state, TurnQueue queue, List<TurnQueue.Wake> turns, SettlementTimber forest,
            SettlementFields fields, Runnable changed) {
        this.state = state;
        this.queue = queue;
        this.turns = turns;
        this.forest = forest;
        this.fields = fields;
        this.changed = changed;
        mines = state.extraction;
    }

    ExtractionOwnerState state() { return mines; }
    List<Map<String, Object>> audit() { return List.copyOf(audit); }

    void begin(SettlementProductionPlan plan, OwnedProductionDemand.FuelProspect heat) {
        turns.add(queue.dispatch());
        var tick = queue.dispatch().tick();
        if (searching || mines.pending().isPresent() || tick < Math.max(nextReview, mines.nextReviewTick())) return;
        var land = forest.land();
        var capture = new OwnedMiningSourceSelection.Input(state.geography, mines, land.rights(), fields.layouts(),
                plan.shortfalls(), land.surveys(), heat);
        searching = true;
        advance(capture, new OwnedMiningSourceSelection(capture));
    }

    private void advance(OwnedMiningSourceSelection.Input capture, OwnedMiningSourceSelection cursor) {
        queue.post(queue.dispatch().tick() + 1, TurnQueue.Lane.CONTINUATION, "mining/selection", () -> {
            turns.add(queue.dispatch());
            var result = FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(() -> cursor.advance(state.geography)));
            if (result.isEmpty()) {
                advance(capture, cursor);
                return;
            }
            searching = false;
            var tick = queue.dispatch().tick();
            nextReview = Math.addExact(tick, state.world.ruleset().extraction().reviewTicks());
            var selected = result.orElseThrow();
            audit.add(Map.of("tick", tick, "gate", cursor.gate(), "wanted", cursor.wanted().stream().sorted().toList(),
                    "offered", selected.isPresent()));
            selected.ifPresent(proposal -> queue.post(tick, TurnQueue.Lane.PUBLISH, "mining/offer", () -> {
                turns.add(queue.dispatch());
                var land = forest.land();
                if (!mines.hasDeclarations(capture.mines().sourceDeclarations()) || proposal.areas().entrySet().stream().anyMatch(entry ->
                        !entry.getValue().equals(land.rights().areas().get(entry.getKey())) ||
                                !land.rights().available(entry.getKey(), entry.getValue().kind(), state.home))) {
                    audit.add(Map.of("tick", tick, "gate", "SOURCE_OR_PARCEL_CHANGED"));
                    return;
                }
                mines = mines.offer(capture.mines().sourceDeclarations(), proposal, nextReview).apply(mines);
                queue.post(tick, TurnQueue.Lane.PUBLISH, "land/extraction", () -> {
                    turns.add(queue.dispatch());
                    var prior = forest.land();
                    var granted = proposal.request().apply(prior);
                    forest.publishLand(prior, granted);
                    queue.post(tick, TurnQueue.Lane.RECEIPT, "mining/land", () -> {
                        turns.add(queue.dispatch());
                        var grants = granted.rights().operations().getOrDefault(proposal.operation(), Set.of());
                        mines = new ExtractionOwnerState.LandAnswered(proposal, grants, mines.nextReviewTick()).apply(mines);
                        audit.add(Map.of("tick", tick, "owner", mines.revision(), "site", proposal.site().id().value(),
                                "grants", grants.size(), "sources", mines.sources().size()));
                        changed.run();
                    });
                });
            }));
        });
    }
}
