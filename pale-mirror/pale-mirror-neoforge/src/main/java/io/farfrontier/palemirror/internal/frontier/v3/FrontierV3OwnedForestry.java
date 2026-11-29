package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentForestry;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Economically requested timber source admission. Survey/choice uses ordinary owner slices;
 * current land rights alone grant a tree, not discovery or an artificial order. */
final class FrontierV3OwnedForestry {
    private record Input(FrontierWorldState geometry, ForestryOwnerState forest, SiteUseState rights,
            Map<String, Long> rawRequirements, Set<TreeId> explorationSources) { }
    private static final class Preparation {
        final Input input;
        List<GrayboxForestPlan.Header> candidates;
        int cursor;
        Preparation(Input input) { this.input = input; }
        Optional<Optional<ForestryOwnerState.Pending>> advance() {
            var rules = input.geometry().bootstrap().ruleset(); var home = input.forest().owner().subject();
            if (candidates == null) {
                if (!needsSource(rules, input.forest(), input.rawRequirements(), input.explorationSources()))
                    return Optional.of(Optional.empty());
                var origin = FrontierWorldStateSupport.settlement(input.geometry().bootstrap(), home).anchor();
                var species = rules.forestry().harvests().stream()
                        .filter(harvest -> input.rawRequirements().getOrDefault(harvest.outputItem(), 0L) > 0)
                        .map(TreeHarvestProfile::species).collect(java.util.stream.Collectors.toSet());
                candidates = ForestKnowledge.knownBy(input.geometry(), home).stream().sorted(Comparator
                        .comparing((GrayboxForestPlan.Header value) -> !species.contains(value.species()))
                        .thenComparingLong(value -> Math.abs((long)value.origin().x() - origin.x()) + Math.abs((long)value.origin().z() - origin.z()))
                        .thenComparing(value -> value.tree().id())).toList();
                return Optional.empty();
            }
            var budget = PreparationSliceBudget.bounded(128);
            while (cursor < candidates.size() && budget.tryAcquire()) {
                var header = candidates.get(cursor++);
                if (input.forest().sources().containsKey(header.tree().id()) || header.logs() > rules.forestry().cargoItems()) continue;
                var area = input.rights().areas().get(header.operation().id());
                if (area == null || !input.rights().available(area.id(), SiteUseState.Kind.FORESTRY, home)) continue;
                var source = ForestKnowledge.require(input.geometry(), header.tree());
                if (source.remaining() == 0) continue;
                var tree = source.declaration();
                if (tree.logs().size() > io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtractionBatch.MAX_BLOCKS) continue;
                try {
                    rules.production().requireFuel(rules.forestry().requireHarvest(tree.species(), tree.logs().block(0).kind()).outputItem());
                    return Optional.of(Optional.of(new ForestryOwnerState.Pending(tree, header.operation(), area)));
                } catch (IllegalArgumentException unavailable) { /* Unregistered content or a border tree is not this parcel's usable source. */ }
            }
            return cursor == candidates.size() ? Optional.of(Optional.empty()) : Optional.empty();
        }
    }
    private static boolean needsSource(FrontierRuleset rules, ForestryOwnerState forest,
            Map<String, Long> rawRequirements, Set<TreeId> unavailable) {
        var requested = new HashMap<String, Long>();
        for (var harvest : rules.forestry().harvests()) {
            long missing = rawRequirements.getOrDefault(harvest.outputItem(), 0L);
            if (missing > 0) requested.merge(harvest.species(), missing, Math::max);
        }
        if (requested.isEmpty()) return false;

        // Maintain a small reserve of alternatives independent of the worker search.
        // Each settled shortage also gets enough observed standing wood to cover its volume.
        var standing = new HashMap<String, Long>();
        var reserved = new HashSet<TreeId>();
        forest.jobs().values().forEach(job -> job.work().ifPresent(work -> reserved.add(work.felling().tree().id())));
        int candidates = 0;
        for (var source : forest.sources().values()) {
            var tree = source.tree();
            var id = tree.declaration().id();
            var species = tree.declaration().species();
            if (tree.remaining() == 0 || unavailable.contains(id)) continue;
            standing.merge(species, (long) tree.remaining(), Long::sum);
            if (!reserved.contains(id)) candidates++;
        }
        int crew = rules.forestry().workersPerSettlement();
        long cycleCapacity = (long) crew * rules.forestry().cargoItems();
        return candidates <= crew || candidates < 2 * crew + 1 && requested.entrySet().stream()
                .anyMatch(need -> standing.getOrDefault(need.getKey(), 0L) < Math.min(need.getValue(), cycleCapacity));
    }

    private static final class Task {
        final Preparation cursor;
        CompletableFuture<Optional<ForestryOwnerState.Pending>> planning;
        CompletableFuture<PersistentForestry.Receipt> delivery;
        Task(Input input) { cursor = new Preparation(input); }
    }
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final List<FrontierV3SecurityOwners.ForestryHandle> homes;
    private final Map<SubjectId, Task> tasks = new HashMap<>();
    private final Map<SubjectId, Long> nextReview = new HashMap<>();
    private final FrontierV3OwnedForestrySources sources;
    private final FrontierV3OwnedForestryWork work;
    FrontierV3OwnedForestrySources sources() { return sources; }
    FrontierV3OwnedForestry(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.system = system; this.ready = ready;
        homes = bindings.forestries().values().stream().sorted(Comparator.comparing(value -> value.owner.subject())).toList();
        sources = new FrontierV3OwnedForestrySources(bootstrap, bindings, system, ready);
        work = new FrontierV3OwnedForestryWork(bootstrap, bindings, residents, system, ready);
    }
    int size() { return homes.size(); }
    void resumeCurrent(ServerLevel level, FrontierV3ResidentEnvironment environment, int index, FrontierV3PhysicalTransitionBudget budget) {
        work.resumeCurrent(level, environment, homes.get(index), budget);
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, int index) {
        var home = homes.get(index); var state = home.state().orElse(null); var land = bindings.land().orElse(null);
        if (home.failed() || land != null && land.failed()) throw new IllegalStateException("forestry/land owner stopped");
        if (state == null || land == null || land.state().isEmpty()) return;
        sources.advance(level, home); work.advance(level, environment, home); var id = home.owner.subject(); var task = tasks.get(id); long tick = level.getGameTime();
        var stock = bindings.resources().get(id);
        if (stock == null || stock.state().isEmpty()) return;
        var rawRequirements = stock.state().orElseThrow().allocations().rawRequirements();
        var explorationSources = work.explorationSources(state);
        if (task != null) {
            if (task.delivery != null) {
                if (!task.delivery.isDone()) return;
                if (task.delivery.isCompletedExceptionally()) { tasks.remove(id); nextReview.remove(id); return; }
                var receipt = task.delivery.join(); if (!receipt.accepted()) nextReview.remove(id); home.published(new PersistentForestry.Projection(receipt.state().revision(), receipt.state())); tasks.remove(id); return;
            }
            if (task.planning == null) {
                environment.<Optional<ForestryOwnerState.Pending>>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, id), ScheduledExecutionUrgency.ORDINARY,
                        () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(task.cursor::advance)))
                        .ifPresent(future -> { task.planning = future; future.whenComplete((ignored, error) -> bindings.signalEconomicReady(home.owner, ready)); });
                return;
            }
            if (!task.planning.isDone()) return;
            var selected = task.planning.join();
            nextReview.put(id, tick + bootstrap.ruleset().forestry().reviewTicks());
            if (selected.isEmpty()) { tasks.remove(id); return; }
            var proposal = selected.orElseThrow();
            if (state.pending().isPresent() || state.sources().containsKey(proposal.tree().id())
                    || bootstrap.ruleset().forestry().harvests().stream().noneMatch(harvest -> rawRequirements.getOrDefault(harvest.outputItem(), 0L) > 0)
                    || !Objects.equals(land.state().orElseThrow().rights().areas().get(proposal.area().id()), proposal.area())
                    || !land.state().orElseThrow().rights().available(proposal.area().id(), SiteUseState.Kind.FORESTRY, id)) {
                tasks.remove(id); return;
            }
            var reference = TreeReference.declaredBy(proposal.tree());
            var current = environment.geometry().forest().find(reference);
            if (current.isPresent() && (!current.orElseThrow().declaration().equals(proposal.tree())
                    || current.orElseThrow().remaining() == 0)) { tasks.remove(id); return; }
            task.delivery = AskPattern.<PersistentForestry.Command, PersistentForestry.Receipt>ask(home.actor,
                    reply -> new PersistentForestry.Offer(proposal, nextReview.get(id), reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            task.delivery.whenComplete((ignored, error) -> bindings.signalEconomicReady(home.owner, ready)); return;
        }
        if (state.pending().isPresent() || tick < Math.max(state.nextReviewTick(), nextReview.getOrDefault(id, 0L))) return;
        if (ActivityTrace.enabled(FrontierV3ActivityTrace.scope(level, id)))
            ActivityTrace.record(FrontierV3ActivityTrace.scope(level, id), null, "forestry-discovery", ActivityTrace.Kind.DECISION,
                    explorationSources.isEmpty() ? "ORDINARY" : "EXPLORING_ALTERNATIVE", "", "source-discovery", tick, state.revision(), "",
                    Map.of("explorationSources", explorationSources, "stockPlan", stock.state().orElseThrow().allocations().sequence(),
                            "rawRequirements", rawRequirements, "selection", work.routeStatus(id)));
        tasks.put(id, new Task(new Input(environment.geometry(), state, land.state().orElseThrow().rights(), rawRequirements, explorationSources)));
    }
}
