package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.ImmutableLookupMap;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import java.util.*;

/** Only this home's land-admitted tree generations. Depleted and externally lost
 * sources remain here; ordinary discovery can never recreate them as pristine. */
public record ForestryOwnerState(CanonicalOwnerId owner, long revision, Map<TreeId, Source> sources, Optional<Pending> pending, long nextReviewTick) {
    public record Source(ForestTree tree, SiteUseState.Operation operation, SiteUseState.Area area, SiteUseState.Grant grant, Optional<ForestrySurface> surface) {
        public Source {
            Objects.requireNonNull(tree); Objects.requireNonNull(operation); Objects.requireNonNull(area); Objects.requireNonNull(grant); Objects.requireNonNull(surface);
            requireWholeTree(tree.declaration(), operation, area);
            if (grant.kind() != SiteUseState.Kind.FORESTRY || !grant.area().equals(area.id()) || !area.knownBy().contains(grant.holder()))
                throw new IllegalArgumentException("tree source lost its exact land grant");
            surface.ifPresent(value -> value.require(tree));
        }
        public Source changed(ForestTree next, ForestrySurface image) {
            if (!tree.declaration().equals(next.declaration()) || next.revision() < tree.revision()) throw new IllegalArgumentException("tree generation was replaced");
            for (int log = 0; log < tree.declaration().logs().size(); log++) {
                if (!tree.present(log) && next.present(log)) throw new IllegalArgumentException("a depleted tree generation cannot be restored");
                if (!tree.present(log) && !tree.extracted(log) && next.extracted(log)) throw new IllegalArgumentException("a foreign tree loss cannot become harvest credit");
            }
            return new Source(next, operation, area, grant, Optional.of(image));
        }
    }
    public record Pending(TreeDescriptor tree, SiteUseState.Operation operation, SiteUseState.Area area) {
        public Pending { requireWholeTree(tree, operation, area); }
        public LandUseOwnerState.Admit request(SubjectId home) { return new LandUseOwnerState.Admit(home, Map.of(operation, Set.of(area.id()))); }
    }
    public ForestryOwnerState {
        Objects.requireNonNull(owner); sources = ImmutableLookupMap.copyOf(sources); Objects.requireNonNull(pending);
        if (owner.kind() != CanonicalOwnerId.Kind.FORESTRY || revision < 0 || nextReviewTick < 0
                || sources.size() > Math.multiplyExact(ForestState.MAX_REGIONS, ForestState.MAX_TREES_PER_REGION))
            throw new IllegalArgumentException("invalid independent forestry owner");
        for (var entry : sources.entrySet()) if (!entry.getKey().equals(entry.getValue().tree().declaration().id()) || !entry.getValue().grant().holder().equals(owner.subject()))
            throw new IllegalArgumentException("foreign tree generation or land holder");
        if (pending.isPresent() && (sources.containsKey(pending.orElseThrow().tree().id()) || !pending.orElseThrow().area().knownBy().contains(owner.subject())))
            throw new IllegalArgumentException("forest offer reuses an admitted generation or foreign territory");
    }
    public static ForestryOwnerState fresh(CanonicalOwnerId owner) { return new ForestryOwnerState(owner, 0, Map.of(), Optional.empty(), 0); }
    private static void requireWholeTree(TreeDescriptor tree, SiteUseState.Operation operation, SiteUseState.Area area) {
        Objects.requireNonNull(tree); Objects.requireNonNull(operation); Objects.requireNonNull(area);
        if (operation.kind() != SiteUseState.Kind.FORESTRY || area.kind() != SiteUseState.Kind.FORESTRY || !operation.id().equals(area.id()))
            throw new IllegalArgumentException("tree source lost its declared forestry parcel operation");
        for (int log = 0; log < tree.logs().size(); log++) if (!area.extent().contains(tree.logs().position(tree.origin(), log)))
            throw new IllegalArgumentException("border tree crosses its admitted parcel");
    }
    private ForestryOwnerState replace(Source before, Source after) {
        if (!before.equals(sources.get(before.tree().declaration().id()))) throw new IllegalArgumentException("tree source changed during preparation");
        return new ForestryOwnerState(owner, Math.incrementExact(revision), ImmutableLookupMap.withEntry(sources, before.tree().declaration().id(), after), pending, nextReviewTick);
    }
    public sealed interface Change permits Offered, LandAnswered, SourceCaptured, SourceLoading, SourcePresented {
        ForestryOwnerState apply(ForestryOwnerState state);
    }
    public record Offered(long expectedRevision, Pending proposal, long nextReviewTick) implements Change {
        public Offered { Objects.requireNonNull(proposal); }
        public ForestryOwnerState apply(ForestryOwnerState state) {
            if (state.revision() != expectedRevision || state.pending().isPresent()) throw new IllegalArgumentException("stale forest admission proposal");
            return new ForestryOwnerState(state.owner(), Math.incrementExact(state.revision()), state.sources(), Optional.of(proposal), nextReviewTick);
        }
    }
    public record LandAnswered(Pending expected, Optional<SiteUseState.Grant> admitted, long nextReviewTick) implements Change {
        public LandAnswered { Objects.requireNonNull(expected); Objects.requireNonNull(admitted); }
        public ForestryOwnerState apply(ForestryOwnerState state) {
            if (!state.pending().equals(Optional.of(expected))) throw new IllegalArgumentException("forest land reply belongs to another proposal");
            var sources = state.sources();
            if (admitted.isPresent()) {
                var tree = ForestTree.initial(expected.tree());
                if (sources.containsKey(tree.declaration().id())) throw new IllegalArgumentException("tree generation was already admitted");
                sources = ImmutableLookupMap.withEntry(sources, tree.declaration().id(), new Source(tree, expected.operation(), expected.area(), admitted.orElseThrow(), Optional.empty()));
            }
            return new ForestryOwnerState(state.owner(), Math.incrementExact(state.revision()), sources, Optional.empty(), nextReviewTick);
        }
    }
    public record SourceCaptured(Source expected, Map<Integer, BlockExtraction.Block> observed, Set<Integer> foreignFabric) implements Change {
        public SourceCaptured { Objects.requireNonNull(expected); observed = Map.copyOf(observed); foreignFabric = Set.copyOf(foreignFabric); }
        public ForestryOwnerState apply(ForestryOwnerState state) {
            var captured = ForestrySurface.capture(expected.tree(), expected.surface(), observed, foreignFabric);
            return state.replace(expected, expected.changed(captured.source(), captured.surface()));
        }
    }
    public record SourceLoading(Source expected, ForestRegion column) implements Change {
        public SourceLoading { Objects.requireNonNull(expected); Objects.requireNonNull(column); }
        public ForestryOwnerState apply(ForestryOwnerState state) {
            var surface = expected.surface().orElseGet(() -> new ForestrySurface(expected.tree().reference(), 1, Map.of(), Set.of(), false));
            return state.replace(expected, expected.changed(expected.tree(), surface.beginLoad(expected.tree(), column)));
        }
    }
    public record SourcePresented(Source expected, ForestRegion column, Map<Integer, BlockExtraction.Block> presented, Set<Integer> conflicts) implements Change {
        public SourcePresented { Objects.requireNonNull(expected); Objects.requireNonNull(column); presented = Map.copyOf(presented); conflicts = Set.copyOf(conflicts); }
        public ForestryOwnerState apply(ForestryOwnerState state) {
            var loaded = expected.surface().orElseThrow().loaded(expected.tree(), column, presented, conflicts);
            return state.replace(expected, expected.changed(loaded.source(), loaded.surface()));
        }
    }
}
