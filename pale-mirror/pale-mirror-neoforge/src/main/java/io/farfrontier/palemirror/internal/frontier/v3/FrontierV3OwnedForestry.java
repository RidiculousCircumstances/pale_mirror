package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.OwnedProductionDemand.FuelProspect;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentForestry;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentLandUse;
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
            Map<String, Long> rawRequirements, Set<TreeId> explorationSources, FuelProspect heat, boolean needsSurveyOrder) { }
    private static final class Preparation {
        final Input input;
        List<GrayboxForestPlan.Header> candidates;
        int cursor;
        boolean exhausted;
        FrontierV3ResourceProspecting.Columns surveyColumns;
        Preparation(Input input) { this.input = input; }
        Optional<Optional<ForestryOwnerState.Pending>> advance() {
            var rules = input.geometry().bootstrap().ruleset(); var home = input.forest().owner().subject();
            if (candidates == null) {
                var demand = sourceDemand(rules, input.forest(), input.rawRequirements(), input.explorationSources(), input.heat());
                if (!demand.needed()) return Optional.of(Optional.empty());
                var origin = FrontierWorldStateSupport.settlement(input.geometry().bootstrap(), home).anchor();
                var species = rules.forestry().harvests().stream()
                        .filter(harvest -> input.rawRequirements().getOrDefault(harvest.outputItem(), 0L) > 0)
                        .map(TreeHarvestProfile::species).collect(java.util.stream.Collectors.toSet());
                candidates = ForestKnowledge.knownBy(input.geometry(), home).stream().filter(value -> demand.accepts(value.species())).sorted(Comparator
                        .comparing((GrayboxForestPlan.Header value) -> !species.contains(value.species()))
                        .thenComparingDouble(value -> travelPerLog(origin, value.origin(), value.logs()))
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
            exhausted = cursor == candidates.size();
            if (exhausted && input.needsSurveyOrder() && rules.genesis().natural().isPresent())
                surveyColumns = timberSurvey(input.geometry(), input.forest());
            return exhausted ? Optional.of(Optional.empty()) : Optional.empty();
        }
    }
    /** Revisit promising columns in the settlement's own initial survey before
     * opening new terrain. Tree history orders inspections; the current native
     * blocks, parcel rights and forest owner still decide admission. */
    static FrontierV3ResourceProspecting.Columns timberSurvey(FrontierWorldState geometry, ForestryOwnerState forest) {
        var boot = geometry.bootstrap();
        var home = FrontierWorldStateSupport.settlement(boot, forest.owner().subject());
        var anchor = home.anchor();
        int radius = boot.ruleset().genesis().natural().orElseThrow().settlementSurveyRadius();
        int capacity = Math.min(boot.ruleset().forestry().cargoItems(),
                io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtractionBatch.MAX_BLOCKS);
        var initial = new ArrayList<>(FrontierV3ResourceProspecting.columns(boot, home));
        var effort = new HashMap<Region, Double>();
        int minX = (anchor.x() - radius) >> 4, maxX = (anchor.x() + radius) >> 4;
        int minZ = (anchor.z() - radius) >> 4, maxZ = (anchor.z() + radius) >> 4;
        for (var region : initial) {
            if (region.x() < minX || region.x() > maxX || region.z() < minZ || region.z() > maxZ) continue;
            var known = geometry.forest().regions().get(new ForestRegion(region.x(), region.z()));
            if (known == null) continue;
            for (var source : known.values()) {
                var tree = source.declaration();
                if (tree.footprint().size() == 1 && source.remaining() > 0 && tree.logs().size() <= capacity
                        && !forest.sources().containsKey(tree.id()))
                    effort.merge(region, travelPerLog(anchor, tree.origin(), source.remaining()), Math::min);
            }
        }
        initial.sort(Comparator.comparingDouble(region -> effort.getOrDefault(region, Double.POSITIVE_INFINITY)));
        return new FrontierV3ResourceProspecting.Columns(boot, home, initial);
    }

    record SourceDemand(Set<String> deficientSpecies, boolean alternatives) {
        SourceDemand { deficientSpecies = Set.copyOf(deficientSpecies); }
        boolean needed() { return alternatives || !deficientSpecies.isEmpty(); }
        boolean accepts(String species) { return alternatives || deficientSpecies.contains(species); }
    }
    static SourceDemand sourceDemand(FrontierRuleset rules, ForestryOwnerState forest,
            Map<String, Long> rawRequirements, Set<TreeId> unavailable) {
        return sourceDemand(rules, forest, rawRequirements, unavailable, FuelProspect.NONE);
    }
    static SourceDemand sourceDemand(FrontierRuleset rules, ForestryOwnerState forest,
            Map<String, Long> rawRequirements, Set<TreeId> unavailable, FuelProspect heat) {
        var requested = new HashMap<String, Long>();
        for (var harvest : rules.forestry().harvests()) {
            long missing = rawRequirements.getOrDefault(harvest.outputItem(), 0L);
            if (missing > 0) requested.merge(harvest.species(), missing, Math::max);
        }
        if (requested.isEmpty() && heat.additionalHeat() == 0) return new SourceDemand(Set.of(), false);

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
            if (tree.remaining() == 0 || tree.remaining() > rules.forestry().cargoItems()
                    || source.surface().filter(value -> !value.loading().isEmpty()).isPresent() || unavailable.contains(id)) continue;
            standing.merge(species, (long) tree.remaining(), Long::sum);
            if (!reserved.contains(id)) candidates++;
        }
        int crew = rules.forestry().workersPerSettlement();
        long cycleCapacity = (long) crew * rules.forestry().cargoItems();
        var deficient = requested.entrySet().stream()
                .filter(need -> standing.getOrDefault(need.getKey(), 0L) < Math.min(need.getValue(), cycleCapacity))
                .map(Map.Entry::getKey).collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (heat.additionalHeat() > 0) {
            var fuels = new HashSet<String>(); var known = new HashMap<String, Long>();
            for (var harvest : rules.forestry().harvests()) {
                long unit = heat.heatPerUnit().getOrDefault(harvest.outputItem(), 0L);
                if (unit == 0 || !fuels.add(harvest.species())) continue;
                known.merge(harvest.outputItem(), standing.getOrDefault(harvest.species(), 0L), Math::addExact);
            }
            if (heat.needsSources(known.keySet(), known)) {
                fuels.addAll(deficient);
                return new SourceDemand(fuels, !requested.isEmpty() && candidates <= crew);
            }
        }
        return new SourceDemand(deficient, !requested.isEmpty() && candidates <= crew);
    }

    private static final class Task {
        final Preparation cursor;
        CompletableFuture<Optional<ForestryOwnerState.Pending>> planning;
        CompletableFuture<PersistentForestry.Receipt> delivery;
        CompletableFuture<FrontierV3NavigationTerrain.Prospect> scouting;
        CompletableFuture<PersistentLandUse.Receipt> registering;
        TreeDescriptor found;
        Set<TreeId> alternativesInColumn = Set.of();
        Task(Input input) { cursor = new Preparation(input); }
    }
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final List<FrontierV3SecurityOwners.ForestryHandle> homes;
    private final Map<SubjectId, Task> tasks = new HashMap<>();
    private final Map<SubjectId, Long> nextReview = new HashMap<>();
    private final Map<SubjectId, Long> nextProspect = new HashMap<>();
    // A survey may reveal several real trees. Keep only the untried IDs in
    // this one column; each admission still obtains a fresh native observation.
    private final Map<SubjectId, Set<TreeId>> remainingInColumn = new HashMap<>();
    private final Map<SubjectId, FrontierV3ResourceProspecting.Columns> prospectColumns = new HashMap<>();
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
    void adoptCompleted(ServerLevel level, int index) { work.adoptCompleted(level, homes.get(index)); }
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
        var currentStock = stock.state().orElseThrow();
        var explorationSources = work.explorationSources(state);
        var rawRequirements = TimberProductionRequests.discoveryRequirements(currentStock, state, explorationSources);
        var economy = bindings.economies().get(id);
        var heat = economy == null ? FuelProspect.NONE : economy.foodOutlook(tick, economy.owner.subject(), FrontierV3ForecastUse.Kind.FORESTRY_HEAT).map(OwnedProductionDemand.FoodOutlook::fuelProspect)
                .orElse(FuelProspect.NONE);
        if (task != null) {
            if (task.scouting != null || task.registering != null) {
                adoptProspect(level, home, land, task, rawRequirements, heat);
                return;
            }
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
            if (selected.isEmpty()) {
                if (!task.cursor.exhausted || !requestProspect(level, home, environment, task, rawRequirements, heat, tick)) tasks.remove(id);
                return;
            }
            var proposal = selected.orElseThrow();
            if (!sourceDemand(bootstrap.ruleset(), state, rawRequirements, explorationSources, heat).accepts(proposal.tree().species())
                    || state.pending().isPresent() || state.sources().containsKey(proposal.tree().id())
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
                            "rawRequirements", currentStock.allocations().rawRequirements(),
                            "discoveryRequirements", rawRequirements, "selection", work.routeStatus(id)));
        tasks.put(id, new Task(new Input(environment.geometry(), state, land.state().orElseThrow().rights(), rawRequirements, explorationSources, heat, !prospectColumns.containsKey(id))));
    }

    private boolean requestProspect(ServerLevel level, FrontierV3SecurityOwners.ForestryHandle home, FrontierV3ResidentEnvironment environment,
            Task task, Map<String, Long> required, FuelProspect heat, long tick) {
        if (bootstrap.ruleset().forestry().source() != ForestryRules.Source.NATIVE_TREES || !sourceDemand(bootstrap.ruleset(), home.state().orElseThrow(), required,
                work.explorationSources(home.state().orElseThrow()), heat).needed()) return false;
        var id = home.owner.subject();
        if (tick < nextProspect.getOrDefault(id, 0L)) return false;
        var columns = prospectColumns.computeIfAbsent(id, key -> Objects.requireNonNull(task.cursor.surveyColumns));
        var column = columns.current();
        if (column.isEmpty()) return false;
        var request = environment.prospect(column.orElseThrow(), false);
        if (request.isEmpty()) return false;
        task.scouting = request.orElseThrow();
        ActivityTrace.record(FrontierV3ActivityTrace.scope(level, id), null, "forestry-discovery", ActivityTrace.Kind.DECISION,
                "SCOUT_REQUESTED", "", "source-discovery", tick, home.state().orElseThrow().revision(), "",
                Map.of("column", column.orElseThrow().toString(), "rawRequirements", required));
        nextProspect.put(id, tick + bootstrap.ruleset().cadence().strategicReviewInterval());
        task.scouting.whenComplete((ignored, failure) -> bindings.signalEconomicReady(home.owner, ready));
        return true;
    }

    private boolean requiresTimber(Map<String, Long> required) {
        return bootstrap.ruleset().forestry().harvests().stream().anyMatch(harvest -> required.getOrDefault(harvest.outputItem(), 0L) > 0);
    }

    private void adoptProspect(ServerLevel level, FrontierV3SecurityOwners.ForestryHandle home, FrontierV3SecurityOwners.LandHandle land,
            Task task, Map<String, Long> required, FuelProspect heat) {
        var id = home.owner.subject();
        var current = home.state().orElseThrow();
        if ((!requiresTimber(required) && heat.additionalHeat() == 0) || current.pending().isPresent()) { tasks.remove(id); return; }
        if (task.registering != null) {
            if (!task.registering.isDone()) return;
            if (task.registering.isCompletedExceptionally()) { tasks.remove(id); return; }
            if (!sourceDemand(bootstrap.ruleset(), current, required, work.explorationSources(current), heat).accepts(task.found.species())) {
                tasks.remove(id); return;
            }
            var receipt = task.registering.join();
            if (task.alternativesInColumn.isEmpty()) finishColumn(id, task.scouting.join().region());
            else remainingInColumn.put(id, task.alternativesInColumn);
            land.published(new PersistentLandUse.Projection(receipt.state().rights().revision(), receipt.state()));
            if (!receipt.accepted()) { tasks.remove(id); return; }
            var area = receipt.state().rights().candidate(id, SiteUseState.Kind.FORESTRY, task.found.origin()).orElse(null);
            if (area == null) { tasks.remove(id); return; }
            var operation = new SiteUseState.Operation(SiteUseState.Kind.FORESTRY, area.id());
            var proposal = new ForestryOwnerState.Pending(task.found, operation, area);
            long next = nextReview.get(id);
            ActivityTrace.record(FrontierV3ActivityTrace.scope(level, id), null, "forestry-discovery", ActivityTrace.Kind.DECISION,
                    "SCOUT_FOUND", "", "source-discovery", level.getGameTime(), current.revision(), "",
                    Map.of("tree", task.found.id().toString(), "area", area.id().value(), "origin", task.found.origin().toString()));
            task.scouting = null; task.registering = null;
            task.delivery = AskPattern.<PersistentForestry.Command, PersistentForestry.Receipt>ask(home.actor,
                    reply -> new PersistentForestry.Offer(proposal, next, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            task.delivery.whenComplete((ignored, failure) -> bindings.signalEconomicReady(home.owner, ready));
            return;
        }
        if (!task.scouting.isDone()) return;
        if (task.scouting.isCompletedExceptionally()) { tasks.remove(id); return; }
        var result = task.scouting.join();
        var demand = sourceDemand(bootstrap.ruleset(), current, required, work.explorationSources(current), heat);
        var remaining = remainingInColumn.get(id);
        ActivityTrace.record(FrontierV3ActivityTrace.scope(level, id), null, "forestry-discovery", ActivityTrace.Kind.DECISION,
                "SCOUT_OBSERVED", "", "source-discovery", level.getGameTime(), current.revision(), "",
                Map.of("column", result.region().toString(), "observedTrees", result.trees().size()));
        var rights = land.state().orElseThrow().rights();
        var occupied = new HashSet<BlockPosition>();
        var region = new ForestRegion(result.region().x(), result.region().z());
        for (var source : current.sources().values()) {
            var tree = source.tree();
            if (tree.remaining() == 0 || !tree.declaration().footprint().contains(region)) continue;
            for (int log = 0; log < tree.declaration().logs().size(); log++) {
                if (tree.present(log)) occupied.add(tree.declaration().logs().position(tree.declaration().origin(), log));
            }
        }
        var requestedSpecies = bootstrap.ruleset().forestry().harvests().stream()
                .filter(harvest -> required.getOrDefault(harvest.outputItem(), 0L) > 0)
                .map(TreeHarvestProfile::species).collect(java.util.stream.Collectors.toSet());
        var origin = FrontierWorldStateSupport.settlement(bootstrap, id).anchor();
        int maxLogs = Math.min(bootstrap.ruleset().forestry().cargoItems(),
                io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtractionBatch.MAX_BLOCKS);
        var trees = result.trees().stream().filter(tree -> remaining == null || remaining.contains(tree.id()))
                .filter(tree -> demand.accepts(tree.species()) && tree.logs().size() <= maxLogs)
                .sorted(Comparator.comparing((TreeDescriptor tree) -> !requestedSpecies.contains(tree.species()))
                        .thenComparingDouble(tree -> travelPerLog(origin, tree.origin(), tree.logs().size()))
                        .thenComparing(TreeDescriptor::id)).toList();
        var choices = trees.iterator();
        while (choices.hasNext()) {
            var tree = choices.next();
            if (current.sources().containsKey(tree.id()) || java.util.stream.IntStream.range(0, tree.logs().size())
                    .anyMatch(log -> occupied.contains(tree.logs().position(tree.origin(), log)))) continue;
            var survey = prospectArea(level, result.region(), tree, rights, id);
            if (survey == null) continue;
            task.found = tree;
            var alternatives = new HashSet<TreeId>();
            choices.forEachRemaining(other -> alternatives.add(other.id()));
            task.alternativesInColumn = Set.copyOf(alternatives);
            task.registering = AskPattern.<PersistentLandUse.Command, PersistentLandUse.Receipt>ask(land.actor,
                    reply -> new PersistentLandUse.Discover(new LandUseOwnerState.Discover(id, survey), reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            task.registering.whenComplete((ignored, failure) -> bindings.signalEconomicReady(home.owner, ready));
            return;
        }
        finishColumn(id, result.region());
        tasks.remove(id);
    }

    private void finishColumn(SubjectId home, Region region) {
        prospectColumns.get(home).observed(region);
        remainingInColumn.remove(home);
    }

    private static double travelPerLog(BlockPosition home, BlockPosition tree, int logs) {
        long travel = 1 + Math.abs((long) home.x() - tree.x()) + Math.abs((long) home.z() - tree.z());
        return (double) travel / logs;
    }

    private static SiteUseState.Area prospectArea(ServerLevel level, Region region, TreeDescriptor tree, SiteUseState rights, SubjectId home) {
        var known = rights.areas().values().stream().filter(area -> area.kind() == SiteUseState.Kind.FORESTRY
                && area.extent().contains(tree.origin())).min(Comparator.comparing(SiteUseState.Area::id));
        if (known.isPresent()) {
            var area = known.orElseThrow();
            var grant = rights.grants().get(area.id());
            if (grant != null && !grant.holder().equals(home)) return null;
            for (int log = 0; log < tree.logs().size(); log++)
                if (!area.extent().contains(tree.logs().position(tree.origin(), log))) return null;
            return new SiteUseState.Area(area.id(), area.kind(), area.extent(), Set.of(home));
        }
        return new SiteUseState.Area(new SubjectId("natural:scouted-forest-" + region.x() + "-" + region.z()),
                SiteUseState.Kind.FORESTRY, new BlockVolume(new BlockPosition(region.x() * 16, level.getMinBuildHeight(), region.z() * 16),
                        new BlockPosition(region.x() * 16 + 15, level.getMaxBuildHeight() - 1, region.z() * 16 + 15)), Set.of(home));
    }
}
