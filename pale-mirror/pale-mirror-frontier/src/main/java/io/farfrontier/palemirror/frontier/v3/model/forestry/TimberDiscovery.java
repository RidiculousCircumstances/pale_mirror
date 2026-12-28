package io.farfrontier.palemirror.frontier.v3.model.forestry;

import io.farfrontier.palemirror.frontier.v3.model.ownership.OwnedProductionDemand.FuelProspect;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Sliced selection among the home's declared and observed tree generations.
 * Exhaustion requests further survey from the platform; admission and physical
 * inspection remain separate owner operations. */
public final class TimberDiscovery {
    private TimberDiscovery() { }
    public record Input(FrontierWorldState geometry, ForestryOwnerState forest, SiteUseState rights,
            Map<String, Long> rawRequirements, Set<TreeId> explorationSources, FuelProspect heat, boolean needsSurveyOrder) { }
    public static final class Preparation {
        private final Input input;
        private List<GrayboxForestPlan.Header> candidates;
        private int cursor;
        private boolean exhausted;
        public boolean exhausted() { return exhausted; }
        public Preparation(Input input) { this.input = input; }
        public Optional<Optional<ForestryOwnerState.Pending>> advance() {
            var rules = input.geometry().bootstrap().ruleset(); var home = input.forest().owner().subject();
            if (candidates == null) {
                var demand = sourceDemand(rules, input.forest(), input.rawRequirements(), input.explorationSources(), input.heat());
                if (!demand.needed()) return Optional.of(Optional.empty());
                var origin = FrontierWorldStateSupport.settlement(input.geometry().bootstrap(), home).anchor();
                var species = rules.forestry().harvests().stream()
                        .filter(harvest -> input.rawRequirements().getOrDefault(harvest.outputItem(), 0L) > 0)
                        .map(TreeHarvestProfile::species).collect(java.util.stream.Collectors.toSet());
                var ground = HusbandryGround.of(input.geometry().bootstrap());
                candidates = ForestKnowledge.knownBy(input.geometry(), home).stream().filter(value -> demand.accepts(value.species()) || ground.inTheWay(value.origin())).sorted(Comparator
                        .comparing((GrayboxForestPlan.Header value) -> !ground.inTheWay(value.origin()))
                        .thenComparing(value -> !species.contains(value.species()))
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
                    // A crown can cover every place from which its own trunk is in reach.
                    // Such a tree is no stock: a plan that counts it orders logs nobody can cut.
                    if (!workable(source)) return Optional.empty();
                    rules.production().requireHeat(rules.forestry().requireHarvest(tree.species(), tree.logs().block(0).kind()).outputItem());
                    return Optional.of(Optional.of(new ForestryOwnerState.Pending(tree, header.operation(), area)));
                } catch (IllegalArgumentException unavailable) { /* Unregistered content or a border tree is not this parcel's usable source. */ }
            }
            exhausted = cursor == candidates.size();
            return exhausted ? Optional.of(Optional.empty()) : Optional.empty();
        }
        /** False only when known terrain leaves no footing at the working log. Unknown terrain is left to the contact survey. */
        private boolean workable(ForestTree tree) {
            var knowledge = KnownPedestrianRouteKnowledge.forFrontier(input.geometry()).forProfile(UnitNavigationProfile.VILLAGER);
            var access = knowledge.interactionAccess(TreeFelling.contact(tree), BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN);
            return !access.coverageComplete() || access.candidates().stream()
                    .anyMatch(point -> TimberWorkSelection.stableFooting(knowledge, point)
                            && tree.declaration().logs().indexOf(tree.declaration().origin(), point.support()) < 0)
                    || access.candidates().isEmpty() && TimberWorkSelection.clearing(knowledge, tree, input.geometry().bootstrap().ruleset().forestry()).isPresent();
        }
    }

    public record SourceDemand(Set<String> deficientSpecies, boolean alternatives) {
        public SourceDemand { deficientSpecies = Set.copyOf(deficientSpecies); }
        public boolean needed() { return alternatives || !deficientSpecies.isEmpty(); }
        public boolean accepts(String species) { return alternatives || deficientSpecies.contains(species); }
    }
    public static SourceDemand sourceDemand(FrontierRuleset rules, ForestryOwnerState forest,
            Map<String, Long> rawRequirements, Set<TreeId> unavailable) {
        return sourceDemand(rules, forest, rawRequirements, unavailable, FuelProspect.NONE);
    }
    public static SourceDemand sourceDemand(FrontierRuleset rules, ForestryOwnerState forest,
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
        int crew = rules.labour().equippedHands(io.farfrontier.palemirror.frontier.v3.model.ResidentWorkKind.FORESTRY,
                requested.values().stream().mapToLong(Long::longValue).max().orElse(0));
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

    public static double travelPerLog(BlockPosition home, BlockPosition tree, int logs) {
        long travel = 1 + Math.abs((long) home.x() - tree.x()) + Math.abs((long) home.z() - tree.z());
        return (double) travel / logs;
    }
}
