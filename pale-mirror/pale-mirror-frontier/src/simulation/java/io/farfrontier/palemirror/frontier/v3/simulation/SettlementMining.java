package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import java.util.*;

final class SettlementMining {
    private final SettlementFoundation state;
    private final TurnQueue queue;
    private final List<TurnQueue.Wake> turns;
    private final List<Map<String, Object>> audit = new ArrayList<>();
    private final SettlementTimber forest;
    private final SettlementFields fields;
    private final TurnQueue.Delivery changed;
    private ExtractionOwnerState mines;
    private boolean searching;
    private long nextReview;
    /** When a running search next records where it stands; a finished one never does. */
    private long slowAt;
    private SettlementProductionPlan plan;
    private final SettlementForecast forecast;

    SettlementMining(SettlementFoundation state, TurnQueue queue, List<TurnQueue.Wake> turns, SettlementTimber forest,
            SettlementFields fields, SettlementForecast forecast, TurnQueue.Delivery changed) {
        this.state = state;
        this.queue = queue;
        this.turns = turns;
        this.forest = forest;
        this.fields = fields;
        this.forecast = forecast;
        this.changed = changed;
        mines = state.extraction;
    }

    ExtractionOwnerState state() { return mines; }
    List<Map<String, Object>> audit() { return List.copyOf(audit); }

    void publish(ExtractionOwnerState.Change change) {
        var next = change.apply(mines);
        if (next.sources() != mines.sources()) state.publishDeposits(next, forest.land(), queue.dispatch().tick());
        mines = next;
    }

    private void detached(io.farfrontier.palemirror.frontier.v3.api.SubjectId site) {
        var source = mines.sources().get(site);
        if (source == null || source.surface().filter(value -> value.permitsCold(source.deposit())).isPresent()) return;
        var survey = state.world.terrain().surveyedTerrain().orElseThrow();
        var image = new HashMap<BlockPosition, BlockExtraction.Block>();
        for (var position : MiningSurface.footprint(source.deposit())) {
            var actual = survey.cellAt(position).flatMap(value -> value.observedState())
                    .orElseThrow(() -> new UnsupportedOperationException("terrain unknown: " + position
                            + " operation=prospect site=" + site + " tick=" + queue.dispatch().tick()));
            image.put(position, new BlockExtraction.Block(actual.kind(), actual.properties()));
        }
        publish(new ExtractionOwnerState.SourceCaptured(source, image, Set.of()));
        var observed = mines.sources().get(site);
        var surface = observed.surface().orElseThrow();
        audit.add(Map.of("tick", queue.dispatch().tick(), "source", site.value(), "observed", image.size(),
                "cold", surface.permitsCold(observed.deposit()), "blocked", surface.blocked().size()));
    }

    void begin(SettlementProductionPlan plan) {
        this.plan = plan;
        review();
    }

    /** Every search captures current owners. A deadline or refusal repeats it with the latest admitted plan. */
    private void review() {
        turns.add(queue.dispatch());
        var tick = queue.dispatch().tick();
        if (searching || mines.pending().isPresent() || tick < Math.max(nextReview, mines.nextReviewTick())) return;
        var land = forest.land();
        var capture = new OwnedMiningSourceSelection.Input(state.geography(), mines, land.rights(), fields.layouts(),
                plan.shortfalls(), land.surveys(), forecast.heat());
        searching = true;
        slowAt = Math.addExact(tick, state.world.ruleset().extraction().reviewTicks());
        advance(capture, new OwnedMiningSourceSelection(capture));
    }

    private void advance(OwnedMiningSourceSelection.Input capture, OwnedMiningSourceSelection cursor) {
        queue.resume("mining/selection", () -> {
            turns.add(queue.dispatch());
            var result = FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(() -> cursor.advance(state.geography())));
            if (result.isEmpty()) {
                long now = queue.dispatch().tick();
                if (now >= slowAt) {
                    audit.add(Map.of("tick", now, "searching", cursor.gate(), "progress", new TreeMap<>(cursor.progress())));
                    slowAt = Math.addExact(now, state.world.ruleset().extraction().reviewTicks());
                }
                if (!cursor.unscouted().isEmpty()) unscouted(cursor, now);
                advance(capture, cursor);
                return;
            }
            searching = false;
            var tick = queue.dispatch().tick();
            nextReview = Math.addExact(tick, state.world.ruleset().extraction().reviewTicks());
            reviewAt(nextReview);
            var selected = result.orElseThrow();
            audit.add(Map.of("tick", tick, "gate", cursor.gate(), "wanted", cursor.wanted().stream().sorted().toList(),
                    "offered", selected.isPresent()));
            selected.ifPresent(proposal -> queue.post(tick, TurnQueue.Lane.PUBLISH, "mining/offer", () -> {
                turns.add(queue.dispatch());
                var land = forest.land();
                if (!mines.hasDeclarations(capture.mines().sourceDeclarations()) || proposal.areas().entrySet().stream().anyMatch(entry ->
                        !entry.getValue().equals(land.rights().areas().get(entry.getKey())) ||
                                !land.rights().available(entry.getKey(), entry.getValue().kind(), state.home))) {
                    refused(tick, "SOURCE_OR_PARCEL_CHANGED");
                    return;
                }
                if (!NativeMiningBlueprint.avoidsFields(proposal.site().layout(), fields.layouts().values())) {
                    refused(tick, "FIELD_COLUMN_CONFLICT");
                    return;
                }
                ExtractionOwnerState offered;
                try {
                    offered = mines.offer(capture.mines().sourceDeclarations(), proposal, nextReview).apply(mines);
                } catch (IllegalArgumentException stale) {
                    // A worker may enter the predecessor while its extension is being searched.
                    // As in the persistent owner, refusal leaves state intact and asks for fresh facts.
                    refused(tick, "OWNER_REFUSED");
                    return;
                }
                mines = offered;
                queue.post(tick, TurnQueue.Lane.PUBLISH, "land/extraction", () -> {
                    turns.add(queue.dispatch());
                    var prior = forest.land();
                    var granted = proposal.request().apply(prior);
                    forest.publishLand(prior, granted);
                    queue.post(tick, TurnQueue.Lane.RECEIPT, "mining/land", () -> {
                        turns.add(queue.dispatch());
                        var grants = granted.rights().operations().getOrDefault(proposal.operation(), Set.of());
                        publish(new ExtractionOwnerState.LandAnswered(proposal, grants, mines.nextReviewTick()));
                        audit.add(Map.of("tick", tick, "owner", mines.revision(), "site", proposal.site().id().value(),
                                "grants", grants.size(), "sources", mines.sources().size()));
                        if (!grants.isEmpty()) detached(proposal.site().id());
                        changed.run();
                    });
                });
            }));
        });
    }

    /** Blocks of the map are looked at. It is complete, so no later turn brings blocks from beyond its edge. */
    private void unscouted(OwnedMiningSourceSelection cursor, long tick) {
        var survey = state.world.terrain().surveyedTerrain().orElseThrow();
        var mapped = cursor.unscouted().stream().filter(position -> survey.cellAt(position).isPresent()).sorted(
                Comparator.comparingInt(BlockPosition::x).thenComparingInt(BlockPosition::z).thenComparingInt(BlockPosition::y)).toList();
        if (state.answer(mapped, tick)) {
            audit.add(Map.of("tick", tick, "observed", mapped.size()));
            return;
        }
        if (!mapped.isEmpty()) throw new IllegalStateException("mapped blocks missing from geography: " + mapped.getFirst()
                + " count=" + mapped.size() + " of " + cursor.unscouted().size() + " operation=mining/selection tick=" + tick
                + " route=" + cursor.progress().get("routeReason") + " opening=" + cursor.selectedTarget());
        audit.add(Map.of("tick", tick, "beyondMap", cursor.unscouted().size()));
        cursor.declineUnscouted();
    }

    private void refused(long tick, String reason) {
        audit.add(Map.of("tick", tick, "gate", reason));
        nextReview = 0;
        reviewAt(tick + 1);
    }

    private void reviewAt(long at) {
        queue.post(at, TurnQueue.Lane.REVIEW, "mining/review", this::review);
    }
}
