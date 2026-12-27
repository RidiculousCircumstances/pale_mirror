package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionSiteState;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.land.InitialSiteUsePlan;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Observation of the sealed opening image. Never admit a log by the tree
 * declaration alone: obtain the parcel and then read every surveyed log. */
final class SettlementTimber {
    private final SettlementFoundation state;
    private final SettlementAdmission owners;
    private final TurnQueue queue;
    private final List<TurnQueue.Wake> turns;
    private final List<Map<String, Object>> audit = new ArrayList<>();
    interface Changed extends java.util.function.Consumer<SettlementTimber>, java.io.Serializable { }
    private final Changed changed;
    private LandUseOwnerState land;
    private ForestryOwnerState forest;
    private final SettlementForecast forecast;
    private long nextReview;
    private long scheduled = -1;
    private boolean selecting;

    SettlementTimber(SettlementFoundation state, SettlementAdmission owners, TurnQueue queue, List<TurnQueue.Wake> turns,
            SettlementForecast forecast, Changed changed) {
        this.state = state;
        this.owners = owners;
        this.queue = queue;
        this.turns = turns;
        this.forecast = forecast;
        this.changed = changed;
        forest = state.forestry;
        var field = new ResourceSiteState(Map.of(), Map.of(), Map.of());
        land = new LandUseOwnerState(state.owner(CanonicalOwnerId.Kind.LAND_USE, new SubjectId("world:land")),
                InitialSiteUsePlan.initial(state.world, field, ExtractionSiteState.empty()));
    }

    ForestryOwnerState state() { return forest; }

    void publish(ForestryOwnerState.Change event) {
        var successor = event.apply(forest);
        if (successor.sources() != forest.sources()) state.publishForest(forest, successor, queue.dispatch().tick());
        forest = successor;
        // A visit adopts its last log before it releases the tree, so growth is looked up again at its own time.
        if (event instanceof ForestryOwnerState.ChildApplied cut) cut.ripeAt().ifPresent(due -> {
            var tree = cut.expected().work().orElseThrow().felling().tree().id();
            if (forest.sources().get(tree).ripeAt().isPresent()) queue.post(due, TurnQueue.Lane.INPUT, "forestry/growth", () -> grow(due));
        });
        if (event instanceof ForestryOwnerState.JobChanged step && step.planted()) {
            var planting = step.expected().orElseThrow().planting().orElseThrow();
            audit.add(Map.of("tick", queue.dispatch().tick(), "planted", planting.trees().size(), "station", planting.station(), "worker", step.actor().value()));
            for (var tree : planting.trees()) {
                long due = forest.sources().get(tree).ripeAt().orElseThrow();
                queue.post(due, TurnQueue.Lane.INPUT, "forestry/growth", () -> grow(due));
            }
        }
    }
    private void grow(long due) {
        turns.add(queue.dispatch());
        forest.regrowth(due).ifPresent(event -> {
            publish(event);
            var tree = event.expected().tree().declaration();
            audit.add(Map.of("tick", queue.dispatch().tick(), "regrown", tree.id().toString(), "generation", tree.generation() + 1,
                    "logs", tree.logs().size(), "revision", forest.revision()));
            changed.accept(this);
        });
    }
    LandUseOwnerState land() { return land; }
    void publishLand(LandUseOwnerState predecessor, LandUseOwnerState next) {
        if (!predecessor.equals(land)) throw new IllegalArgumentException("stale land review");
        land = next;
    }
    List<Map<String, Object>> audit() { return List.copyOf(audit); }

    /** Standing trees are reviewed on the forestry cadence, independently of
     * whatever other sources the accepted plan already uses. */
    void demand() {
        schedule();
    }

    private void schedule() {
        if (selecting) return;
        long due = Math.max(queue.dispatch().tick(), Math.max(nextReview, forest.nextReviewTick()));
        if (scheduled >= queue.dispatch().tick() && scheduled <= due) return;
        scheduled = due;
        queue.post(due, TurnQueue.Lane.REVIEW, "forestry/demand", () -> {
            if (scheduled != due) return;
            scheduled = -1;
            turns.add(queue.dispatch());
            review();
        });
    }

    private void review() {
        long now = queue.dispatch().tick();
        if (selecting) return;
        if (forest.pending().isPresent() || now < Math.max(nextReview, forest.nextReviewTick())) {
            nextReview = Math.max(nextReview, now + 1);
            schedule();
            return;
        }
        var place = GrovePlanting.opening(state.world, forest, land.rights());
        if (place.isPresent()) {
            nextReview = now + 1;
            admit(place.orElseThrow(), now + 1);
            schedule();
            return;
        }
        var requirements = TimberProductionRequests.discoveryRequirements(owners.stock(), forest, Set.of());
        var input = new TimberDiscovery.Input(state.geography(), forest, land.rights(), requirements, Set.of(), forecast.heat(), true);
        selecting = true;
        select(new TimberDiscovery.Preparation(input));
    }

    private void select(TimberDiscovery.Preparation task) {
        queue.resume("forestry/propose", () -> {
            turns.add(queue.dispatch());
            var selection = FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(task::advance));
            if (selection.isEmpty()) {
                select(task);
                return;
            }
            selecting = false;
            nextReview = queue.dispatch().tick() + state.world.ruleset().forestry().reviewTicks();
            var answer = selection.orElseThrow();
            if (answer.isEmpty()) {
                if (task.exhausted()) audit.add(Map.of("tick", queue.dispatch().tick(), "exhausted", true,
                        "sources", forest.sources().size()));
            } else {
                var candidate = answer.orElseThrow();
                queue.post(queue.dispatch().tick(), TurnQueue.Lane.PUBLISH, "forestry/offer", () -> offer(candidate));
            }
            schedule();
        });
    }

    private void offer(ForestryOwnerState.Pending proposal) {
        turns.add(queue.dispatch());
        var now = queue.dispatch().tick();
        var home = state.home;
        var tree = proposal.tree();
        var current = state.geography().forest().find(TreeReference.declaredBy(tree));
        if (current.isPresent() && (!current.orElseThrow().declaration().equals(tree) || current.orElseThrow().remaining() == 0)
                || forest.sources().containsKey(tree.id()) || forest.pending().isPresent()
                || !proposal.area().equals(land.rights().areas().get(proposal.area().id()))
                || !land.rights().available(proposal.area().id(), proposal.area().kind(), home)
                || !TimberDiscovery.sourceDemand(state.world.ruleset(), forest,
                        TimberProductionRequests.discoveryRequirements(owners.stock(), forest, Set.of()), Set.of(), forecast.heat()).accepts(tree.species())) {
            // The proposal is advice over an earlier publication; the next review asks again.
            audit.add(Map.of("tick", now, "tree", tree.id().toString(), "outcome", "PROPOSAL_SUPERSEDED"));
            return;
        }
        admit(proposal, now + state.world.ruleset().forestry().reviewTicks());
    }

    private void admit(ForestryOwnerState.Pending proposal, long next) {
        var now = queue.dispatch().tick();
        var home = state.home;
        var tree = proposal.tree();
        forest = new ForestryOwnerState.Offered(forest.revision(), proposal, next).apply(forest);
        queue.post(now, TurnQueue.Lane.PUBLISH, "land/forest", () -> {
            turns.add(queue.dispatch());
            land = proposal.request(home).apply(land);
            var title = land.rights().operations().getOrDefault(proposal.operation(), Set.of()).stream()
                    .filter(grant -> grant.area().equals(proposal.area().id()) && grant.holder().equals(home)).findFirst();
            queue.post(now, TurnQueue.Lane.RECEIPT, "forestry/land", () -> {
                turns.add(queue.dispatch());
                forest = new ForestryOwnerState.LandAnswered(proposal, title, forest.nextReviewTick()).apply(forest);
                audit.add(Map.of("tick", now, "tree", tree.id().toString(), "area", proposal.area().id().value(),
                        "permission", title.isPresent(), "revision", forest.revision(), "origin", tree.origin(),
                        "species", tree.species(), "logs", tree.logs().size()));
                if (title.isPresent()) queue.post(now + 1, TurnQueue.Lane.INPUT, "forestry/observe",
                        () -> observe(forest.sources().get(tree.id())));
            });
        });
    }

    private void observe(ForestryOwnerState.Source admitted) {
        turns.add(queue.dispatch());
        var terrain = state.world.terrain().surveyedTerrain().orElseThrow();
        var tree = admitted.tree().declaration();
        var logs = new TreeMap<Integer, BlockExtraction.Block>();
        for (int index = 0; index < tree.logs().size(); index++) {
            var position = tree.logs().position(tree.origin(), index);
            var actual = terrain.cellAt(position).flatMap(cell -> cell.observedState())
                    .orElseThrow(() -> new IllegalStateException("unknown terrain at " + position
                            + " t=" + queue.dispatch().tick() + " forest observation " + tree.id()));
            logs.put(index, new BlockExtraction.Block(actual.kind(), actual.properties()));
        }
        publish(new ForestryOwnerState.SourceCaptured(admitted, logs, Set.of()));
        var observed = forest.sources().get(tree.id());
        audit.add(Map.of("tick", queue.dispatch().tick(), "observedLogs", logs.size(), "remaining", observed.tree().remaining(),
                "allowsCold", observed.surface().orElseThrow().permitsCold(observed.tree()), "revision", forest.revision()));
        changed.accept(this);
    }
}
