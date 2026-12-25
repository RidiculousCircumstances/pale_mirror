package io.farfrontier.palemirror.frontier.v3.model.forestry;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Regional composition of immutable authored sources and their sparse current changes.
 * This index owns no navigation, work admission, inventory or physical authority. */
public final class ForestKnowledge {
    private static final ImmutableKeyedInputView<ForestRegion, List<ForestTree>> REGIONS = new ImmutableKeyedInputView<>(256);
    private static final ImmutableKeyedInputView<SubjectId, List<GrayboxForestPlan.Header>> KNOWN = new ImmutableKeyedInputView<>(SimulationCapacity.MAX_SETTLEMENTS);
    private static final ImmutableKeyedInputView<SubjectId, KnownSources> READS = new ImmutableKeyedInputView<>(SimulationCapacity.MAX_SETTLEMENTS);
    private static final ImmutableInputView<Map<SubjectId, List<GrayboxForestPlan.Header>>> KNOWN_HOMES = new ImmutableInputView<>();
    private static final ImmutableReferenceIndex.Source<FrontierWorldState, ForestRegion, Map<TreeId, ForestTree>> SOURCES =
            new ImmutableReferenceIndex.Source<>(s -> s.forest().regions());
    private static final ImmutableReadProjection<FrontierWorldState, SubjectId, List<GrayboxForestPlan.Header>, Map<String, Long>> AVAILABLE =
            new ImmutableReadProjection<>(SimulationCapacity.MAX_SETTLEMENTS, ForestState.MAX_REGIONS, List.of(SOURCES),
                    (state, headers) -> headers.stream().map(header -> header.tree().region()).distinct()
                            .map(SOURCES::at).toList(), (state, headers) -> {
                        var result = new TreeMap<String, Long>();
                        headers.forEach(header -> result.merge(header.species(), (long) remaining(state, header), Math::addExact));
                        return Map.copyOf(result);
                    });
    public record Log(TreeReference tree, long revision, int index) { }
    private ForestKnowledge() { }
    /** Cheap source availability only; routes and economic decisions have different owners. */
    public static boolean harvestable(FrontierWorldState state, SubjectId home) {
        int capacity = state.bootstrap().ruleset().forestry().cargoItems();
        return knownBy(state, home).stream().anyMatch(header -> {
            int remaining = remaining(state, header);
            return remaining > 0 && remaining <= capacity;
        });
    }
    public static List<ForestTree> touching(FrontierWorldState state, ForestRegion region) {
        return REGIONS.get(state.bootstrap(), region, state.forest().regionalInputs(region), () -> {
            var trees = new TreeMap<TreeId, ForestTree>();
            for (var authored : GrayboxForestPlan.compile(state.bootstrap()).touching(region))
                trees.put(authored.id(), ForestTree.initial(authored));
            for (var changed : state.forest().touching(region)) trees.put(changed.declaration().id(), changed);
            return List.copyOf(trees.values());
        });
    }
    /** Discovery under explicitly declared forest-knowledge patches, separate from economic title.
     * Current losses do not invalidate the origin directory or trigger a whole-forest rebuild. */
    public static List<GrayboxForestPlan.Header> knownBy(FrontierWorldState state, SubjectId home) {
        var inputs = KnownForestInputs.capture(state, home);
        return KNOWN.getPublished(state.bootstrap(), home, List.of(inputs), () -> {
            var result = new TreeMap<TreeId, GrayboxForestPlan.Header>();
            GrayboxForestPlan.compile(state.bootstrap()).knownBy(home).forEach(header -> result.put(header.tree().id(), header));
            var settlement = state.bootstrap().settlements().stream().filter(value -> value.id().equals(home)).findFirst().orElseThrow();
            var patches = state.bootstrap().ruleset().forestry().patches().stream().filter(patch -> patch.knownBy().equals(home)).toList();
            for (var sourceRows : inputs.regions().values()) for (var declaration : sourceRows.values()) {
                if(state.bootstrap().ruleset().forestry().source()==ForestryRules.Source.NATIVE_TREES) {
                    // Technical capture covers both towns and their corridor. Initial settlement
                    // knowledge is its declared local survey, not ownership or global omniscience.
                    int radius=state.bootstrap().ruleset().genesis().natural().orElseThrow().settlementSurveyRadius();
                    int minX=(settlement.anchor().x()-radius)>>4,maxX=(settlement.anchor().x()+radius)>>4;
                    int minZ=(settlement.anchor().z()-radius)>>4,maxZ=(settlement.anchor().z()+radius)>>4;
                    if(declaration.footprint().stream().anyMatch(region->region.x()<minX || region.x()>maxX || region.z()<minZ || region.z()>maxZ))continue;
                    // Knowledge survives changes of title. Admission separately arbitrates the free parcel.
                    inputs.areas().stream().filter(area->area.extent().contains(declaration.origin()))
                            .findFirst()
                            .ifPresent(area->result.putIfAbsent(declaration.id(),new GrayboxForestPlan.Header(TreeReference.declaredBy(declaration),
                                    declaration.origin(),declaration.logs().size(),declaration.species(),
                                    new io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Operation(
                                            io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.FORESTRY,area.id()))));
                    continue;
                }
                long dx = (long)declaration.origin().x()-settlement.anchor().x(), dz = (long)declaration.origin().z()-settlement.anchor().z();
                long distance = dx*dx+dz*dz;
                var patch=patches.stream().filter(rule->distance>=(long)rule.innerRadius()*rule.innerRadius()
                        && distance<=(long)rule.outerRadius()*rule.outerRadius()).sorted(Comparator.comparing(ForestryRules.Patch::id)).findFirst();
                if(patch.isPresent()) result.putIfAbsent(declaration.id(),new GrayboxForestPlan.Header(TreeReference.declaredBy(declaration),
                        declaration.origin(),declaration.logs().size(),declaration.species(),
                        new io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Operation(io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.FORESTRY,
                                new SubjectId(patch.orElseThrow().id()))));
            }
            return List.copyOf(result.values());
        });
    }
    /** Exact nominal local knowledge proof. Rights, remaining wood and body
     * admission remain with their existing owners. No world snapshot is retained. */
    public static final class KnownSources {
        private final FrontierBootstrap bootstrap;
        private final SubjectId home;
        private final KnownForestInputs inputs;
        private final List<GrayboxForestPlan.Header> headers;
        private KnownSources(FrontierWorldState state, SubjectId home, KnownForestInputs inputs) {
            this.bootstrap = state.bootstrap(); this.home = home; this.inputs = inputs;
            this.headers = knownBy(state, home);
        }
        public List<GrayboxForestPlan.Header> headers() { return headers; }
        public boolean current(FrontierWorldState state, SubjectId expectedHome) {
            return state.bootstrap() == bootstrap && home.equals(expectedHome) && inputs.equals(KnownForestInputs.capture(state, home));
        }
    }
    public static KnownSources prepareKnownBy(FrontierWorldState state, SubjectId home) {
        var inputs = KnownForestInputs.capture(state, home);
        return READS.get(state.bootstrap(), home, List.of(inputs), () -> new KnownSources(state, home, inputs));
    }
    /** Compact source accounting: pristine authored quantity needs no block/tree expansion.
     * Current sparse source changes retain their exact generation/address checks. */
    public static int remaining(FrontierWorldState state, GrayboxForestPlan.Header header) {
        return state.forest().find(header.tree()).map(ForestTree::remaining).orElse(header.logs());
    }
    /** Source quantity depends on forest generations/losses and declared knowledge,
     * not on another market draft's inventory, price or provisional reservation. */
    public static long remaining(FrontierWorldState state, SubjectId home, String species) {
        return remainingBySpecies(state, home).getOrDefault(species, 0L);
    }
    /** Declared local forest amounts, updated only by knowledge or intersecting source regions. */
    public static Map<String, Long> remainingBySpecies(FrontierWorldState state, SubjectId home) {
        var homes = KNOWN_HOMES.getPublished(List.of(state.bootstrap(), state.forest().treeDirectory(),state.siteUses().areas()), () -> {
            var result = new HashMap<SubjectId, List<GrayboxForestPlan.Header>>();
            state.bootstrap().settlements().forEach(settlement -> result.put(settlement.id(), knownBy(state, settlement.id())));
            return ImmutableLookupMap.copyOf(result);
        });
        return AVAILABLE.project(state.bootstrap(), homes, state).getOrDefault(home, Map.of());
    }
    public static Optional<Log> at(FrontierWorldState state, BlockPosition position) {
        Log found = null;
        for (var tree : touching(state, ForestRegion.containing(position))) {
            int log = tree.declaration().logs().indexOf(tree.declaration().origin(), position);
            if (log < 0 || !tree.present(log) && !tree.extracted(log)) continue;
            if (found != null) throw new IllegalArgumentException("competing current natural tree declarations");
            found = new Log(tree.reference(), tree.revision(), log);
        }
        return Optional.ofNullable(found);
    }
    public static ForestTree require(FrontierWorldState state, TreeReference reference) {
        var changed = state.forest().find(reference);
        if (changed.isPresent()) return changed.orElseThrow();
        return touching(state, reference.region()).stream().filter(tree -> reference.matches(tree.declaration())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown exact tree generation"));
    }
}
