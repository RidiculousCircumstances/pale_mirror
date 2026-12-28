package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.ImmutableLookupMap;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import java.util.*;

/** Only this home's land-admitted tree generations. Depleted and externally lost
 * sources remain here; ordinary discovery can never recreate them as pristine. */
public record ForestryOwnerState(CanonicalOwnerId owner, long revision, Map<TreeId, Source> sources, Optional<Pending> pending, long nextReviewTick, long workSequence, Map<SubjectId, ForestryJob> jobs) {
    public record Source(ForestTree tree, SiteUseState.Operation operation, SiteUseState.Area area, SiteUseState.Grant grant, Optional<ForestrySurface> surface, Optional<Long> ripeAt) {
        public Source(ForestTree tree, SiteUseState.Operation operation, SiteUseState.Area area, SiteUseState.Grant grant, Optional<ForestrySurface> surface) {
            this(tree, operation, area, grant, surface, Optional.empty());
        }
        public Source {
            if (Objects.requireNonNull(ripeAt).isPresent() && (ripeAt.orElseThrow() < 0 || !tree.felled()))
                throw new IllegalArgumentException("only a wholly felled tree can be replanted");
            Objects.requireNonNull(tree); Objects.requireNonNull(operation); Objects.requireNonNull(area); Objects.requireNonNull(grant); Objects.requireNonNull(surface);
            requireWholeTree(tree.declaration(), operation, area);
            if (grant.kind() != SiteUseState.Kind.FORESTRY || !grant.area().equals(area.id()) || !area.knownBy().contains(grant.holder()))
                throw new IllegalArgumentException("tree source lost its exact land grant");
            surface = surface.map(value -> value.planted(ripeAt.isPresent()));
            surface.ifPresent(value -> value.require(tree));
        }
        public Source changed(ForestTree next, ForestrySurface image) {
            if (!tree.declaration().equals(next.declaration()) || next.revision() < tree.revision()) throw new IllegalArgumentException("tree generation was replaced");
            for (int log = 0; log < tree.declaration().logs().size(); log++) {
                if (!tree.present(log) && next.present(log)) throw new IllegalArgumentException("a depleted tree generation cannot be restored");
                if (!tree.present(log) && !tree.extracted(log) && next.extracted(log)) throw new IllegalArgumentException("a foreign tree loss cannot become harvest credit");
            }
            return new Source(next, operation, area, grant, Optional.of(image), ripeAt.filter(ignored -> next.felled()));
        }
        private Source replanted(Optional<Long> ripe) { return new Source(tree, operation, area, grant, surface, ripe.filter(ignored -> tree.felled())); }
        /** Its saplings stand in the loaded world and their time has come. */
        public boolean ripeInSight(long tick) { return ripeAt.filter(due -> due <= tick).isPresent() && inSight() && surface.orElseThrow().rootsShown(tree); }
        /** A replanted site in the loaded world. */
        public boolean inSight() { return ripeAt.isPresent() && surface.filter(image -> !image.cold() && image.loading().isEmpty()).isPresent(); }
        /** Grown and unwatched: a loaded site first returns its saved image. */
        public boolean ripe(long tick) {
            return ripeAt.filter(due -> due <= tick).isPresent() && surface.filter(image -> image.cold() && image.loading().isEmpty()
                    && image.saved().size() == tree.declaration().logs().size()).isPresent();
        }
    }
    public record Pending(TreeDescriptor tree, SiteUseState.Operation operation, SiteUseState.Area area) {
        public Pending { requireWholeTree(tree, operation, area); }
        public LandUseOwnerState.Admit request(SubjectId home) { return new LandUseOwnerState.Admit(home, Map.of(operation, Set.of(area.id()))); }
    }
    public ForestryOwnerState {
        Objects.requireNonNull(owner); sources = ImmutableLookupMap.copyOf(sources); Objects.requireNonNull(pending); jobs = Map.copyOf(jobs);
        if (owner.kind() != CanonicalOwnerId.Kind.FORESTRY || revision < 0 || nextReviewTick < 0 || workSequence < 0 || jobs.size() > 8
                || sources.size() > Math.multiplyExact(ForestState.MAX_REGIONS, ForestState.MAX_TREES_PER_REGION))
            throw new IllegalArgumentException("invalid independent forestry owner");
        for (var entry : sources.entrySet()) if (!entry.getKey().equals(entry.getValue().tree().declaration().id()) || !entry.getValue().grant().holder().equals(owner.subject()))
            throw new IllegalArgumentException("foreign tree generation or land holder");
        var currentSources = sources; var occupied = new HashSet<TreeId>();
        for (var entry : jobs.entrySet()) {
            var job = entry.getValue();
            if (!entry.getKey().equals(job.actor()) || !job.admission().operation().producer().equals(owner))
                throw new IllegalArgumentException("forestry retained a foreign worker");
            job.work().ifPresent(work -> {
                var source = currentSources.get(work.felling().tree().id());
                if (source == null || !source.tree().reference().equals(work.felling().tree()) || !occupied.add(work.felling().tree().id()))
                    throw new IllegalArgumentException("forestry worker lost its exclusive admitted tree generation");
            });
        }
        if (pending.isPresent() && (sources.containsKey(pending.orElseThrow().tree().id()) || !pending.orElseThrow().area().knownBy().contains(owner.subject())))
            throw new IllegalArgumentException("forest offer reuses an admitted generation or foreign territory");
    }
    public static ForestryOwnerState fresh(CanonicalOwnerId owner) { return new ForestryOwnerState(owner, 0, Map.of(), Optional.empty(), 0, 0, Map.of()); }
    private static void requireWholeTree(TreeDescriptor tree, SiteUseState.Operation operation, SiteUseState.Area area) {
        Objects.requireNonNull(tree); Objects.requireNonNull(operation); Objects.requireNonNull(area);
        if (operation.kind() != SiteUseState.Kind.FORESTRY || area.kind() != SiteUseState.Kind.FORESTRY || !operation.id().equals(area.id()))
            throw new IllegalArgumentException("tree source lost its declared forestry parcel operation");
        for (int log = 0; log < tree.logs().size(); log++) if (!area.extent().contains(tree.logs().position(tree.origin(), log)))
            throw new IllegalArgumentException("border tree crosses its admitted parcel");
    }
    private ForestryOwnerState replace(Source before, Source after) {
        if (!before.equals(sources.get(before.tree().declaration().id()))) throw new IllegalArgumentException("tree source changed during preparation");
        return new ForestryOwnerState(owner, Math.incrementExact(revision), ImmutableLookupMap.withEntry(sources, before.tree().declaration().id(), after), pending, nextReviewTick, workSequence, jobs);
    }
    public sealed interface Change permits Offered, LandAnswered, SourceCaptured, SourceLoading, SourcePresented, JobChanged, ChildApplied, LogObserved, Regrown, SaplingsShown, SaplingLost, Fertilized {
        ForestryOwnerState apply(ForestryOwnerState state);
    }
    public record Offered(long expectedRevision, Pending proposal, long nextReviewTick) implements Change {
        public Offered { Objects.requireNonNull(proposal); }
        public ForestryOwnerState apply(ForestryOwnerState state) {
            if (state.revision() != expectedRevision || state.pending().isPresent()) throw new IllegalArgumentException("stale forest admission proposal");
            return new ForestryOwnerState(state.owner(), Math.incrementExact(state.revision()), state.sources(), Optional.of(proposal), nextReviewTick, state.workSequence(), state.jobs());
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
            return new ForestryOwnerState(state.owner(), Math.incrementExact(state.revision()), sources, Optional.empty(), nextReviewTick, state.workSequence(), state.jobs());
        }
    }
    public record SourceCaptured(Source expected, Map<Integer, BlockExtraction.Block> observed, Set<Integer> foreignFabric) implements Change {
        public SourceCaptured { Objects.requireNonNull(expected); observed = Map.copyOf(observed); foreignFabric = Set.copyOf(foreignFabric); }
        public ForestryOwnerState apply(ForestryOwnerState state) {
            if (state.jobs().values().stream().flatMap(job -> job.work().stream()).anyMatch(work -> work.felling().tree().equals(expected.tree().reference())
                    && (work.execution().isPresent() || work.progress().running())))
                throw new IllegalArgumentException("saved tree capture overtook retained work");
            var captured = ForestrySurface.capture(expected.tree(), expected.surface(), observed, foreignFabric);
            return state.replace(expected, expected.changed(captured.source(), captured.surface()));
        }
    }
    /** A loaded external loss withdraws source membership, never produces timber. */
    public record LogObserved(Source expected, int log, BlockExtraction.Block actual) implements Change {
        public LogObserved { Objects.requireNonNull(expected); Objects.requireNonNull(actual); }
        public ForestryOwnerState apply(ForestryOwnerState state) {
            var tree = expected.tree(); var surface = expected.surface().orElseGet(() -> new ForestrySurface(tree.reference(), 1, Map.of(), Set.of(), false));
            if (surface.cold() || !surface.loading().isEmpty() || !tree.present(log) || tree.declaration().logs().block(log).equals(actual)
                    || state.jobs().values().stream().flatMap(job -> job.work().stream()).anyMatch(work -> work.felling().tree().equals(tree.reference()) && work.execution().isPresent()))
                throw new IllegalArgumentException("native log observation overtook an owned effect or unchanged source");
            var image = new HashMap<>(surface.saved()); image.remove(log);
            return state.replace(expected, expected.changed(tree.external(log), new ForestrySurface(tree.reference(), surface.generation(), image, surface.loading(), false)));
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
    /** The planted sapling is a tree again. Its earlier generation stays felled for every receipt that names it. */
    public record Regrown(Source expected, long tick) implements Change {
        public Regrown { Objects.requireNonNull(expected); }
        public ForestryOwnerState apply(ForestryOwnerState state) {
            boolean inSight = expected.ripeInSight(tick);
            if (!inSight && !expected.ripe(tick) || state.jobs().values().stream().flatMap(job -> job.work().stream())
                    .anyMatch(work -> work.felling().tree().equals(expected.tree().reference())))
                throw new IllegalArgumentException("tree growth overtook its time, its image or its last work");
            var tree = ForestTree.initial(expected.tree().declaration().nextGeneration());
            return state.replace(expected, new Source(tree, expected.operation(), expected.area(), expected.grant(),
                    Optional.of(inSight ? expected.surface().orElseThrow().grownInSight(tree) : expected.surface().orElseThrow().grown(tree))));
        }
    }
    /** The saplings of a replanted tree now stand where somebody can see them. */
    public record SaplingsShown(Source expected, Set<Integer> roots) implements Change {
        public SaplingsShown { Objects.requireNonNull(expected); roots = Set.copyOf(roots); }
        public ForestryOwnerState apply(ForestryOwnerState state) {
            if (!expected.inSight()) throw new IllegalArgumentException("sapling was set outside its replanted site");
            return state.replace(expected, new Source(expected.tree(), expected.operation(), expected.area(), expected.grant(),
                    Optional.of(expected.surface().orElseThrow().rooted(expected.tree(), roots)), expected.ripeAt()));
        }
    }
    /** Somebody broke a sapling or built on its place: nothing grows here any more. */
    public record SaplingLost(Source expected, int root) implements Change {
        public SaplingLost { Objects.requireNonNull(expected); }
        public ForestryOwnerState apply(ForestryOwnerState state) {
            if (!expected.inSight() || !expected.tree().declaration().roots().contains(root)) throw new IllegalArgumentException("sapling loss names no replanted root");
            var tree = expected.tree().external(root);
            return state.replace(expected, expected.changed(tree, expected.surface().orElseThrow().uprooted(tree)));
        }
    }
    /** Bone meal ends the wait, as it does for any sapling. */
    public record Fertilized(Source expected, long tick) implements Change {
        public Fertilized { Objects.requireNonNull(expected); }
        public ForestryOwnerState apply(ForestryOwnerState state) {
            if (!expected.inSight() || tick < 0 || expected.ripeAt().orElseThrow() <= tick) throw new IllegalArgumentException("fertilizer needs a growing sapling");
            return state.replace(expected, expected.replanted(Optional.of(tick)));
        }
    }
    /** The next grown tree nobody works at. */
    public Optional<Regrown> regrowth(long tick) {
        var busy = new HashSet<TreeId>(); jobs.values().forEach(job -> job.work().ifPresent(work -> busy.add(work.felling().tree().id())));
        return sources.values().stream().filter(source -> source.ripe(tick) && !busy.contains(source.tree().declaration().id()))
                .min(Comparator.comparing((Source source) -> source.ripeAt().orElseThrow()).thenComparing(source -> source.tree().declaration().id()))
                .map(source -> new Regrown(source, tick));
    }
    public SubjectId jobId(long sequence) {
        if (sequence < 1) throw new IllegalArgumentException("forestry needs a positive work sequence");
        return new SubjectId("forest-work:" + owner.subject().value().replace(':', '-') + "-" + sequence);
    }
    public record JobChanged(SubjectId actor, Optional<ForestryJob> expected, Optional<ForestryJob> next) implements Change {
        public JobChanged { Objects.requireNonNull(actor); Objects.requireNonNull(expected); Objects.requireNonNull(next); }
        /** The worker finished a grove plot with this step. */
        public boolean planted() {
            return next.isPresent() && expected.filter(job -> job.phase() == ForestryJob.Phase.PLANT && next.orElseThrow().phase() == ForestryJob.Phase.DRAIN)
                    .flatMap(ForestryJob::planting).filter(planting -> planting.progress().complete()).isPresent();
        }
        public ForestryOwnerState apply(ForestryOwnerState state) {
            if (!Optional.ofNullable(state.jobs().get(actor)).equals(expected) || expected.equals(next))
                throw new IllegalArgumentException("forestry job changed during preparation");
            long sequence = state.workSequence();
            if (expected.isEmpty()) {
                sequence = Math.incrementExact(sequence);
                if (!next.orElseThrow().id().equals(state.jobId(sequence)) || next.orElseThrow().phase() != ForestryJob.Phase.ADMITTING)
                    throw new IllegalArgumentException("forestry admission skipped its owner sequence");
            } else if (next.filter(value -> !value.id().equals(expected.orElseThrow().id())).isPresent())
                throw new IllegalArgumentException("forestry replaced its current job identity");
            next.flatMap(ForestryJob::work).filter(work -> work.execution().flatMap(ForestryJob.Execution::cold).isPresent()
                    && expected.flatMap(ForestryJob::work).flatMap(ForestryJob.Work::execution).isEmpty()).ifPresent(work -> {
                        var source = state.sources().get(work.felling().tree().id()); var execution = work.execution().orElseThrow();
                        if (source == null || source.surface().filter(surface -> surface.generation() == execution.sourceGeneration() && surface.permitsCold(source.tree())).isEmpty())
                            throw new IllegalArgumentException("COLD forestry lost its positive saved source");
                    });
            var jobs = new HashMap<>(state.jobs()); if (next.isPresent()) jobs.put(actor, next.orElseThrow()); else jobs.remove(actor);
            var sources = state.sources();
            if (planted()) {
                var planting = expected.flatMap(ForestryJob::planting).orElseThrow(); long ripe = Math.addExact(next.orElseThrow().changedAt(), planting.growthTicks());
                if (!planting.current(state)) throw new IllegalArgumentException("grove place was taken during planting");
                for (var tree : planting.trees()) sources = ImmutableLookupMap.withEntry(sources, tree, sources.get(tree).replanted(Optional.of(ripe)));
            }
            return new ForestryOwnerState(state.owner(), Math.incrementExact(state.revision()), sources, state.pending(), state.nextReviewTick(), sequence, jobs);
        }
    }
    /** Only adopted common resource consequences can advance source membership. */
    public record ChildApplied(ForestryJob expected, long tick, Optional<Long> ripeAt) implements Change {
        public ChildApplied(ForestryJob expected, long tick) { this(expected, tick, Optional.empty()); }
        /** The last log of a tree also sets its saplings, whose labour the visit already contained. A crown that
         * dropped too few for this trunk leaves the place empty, and nothing is set between the houses or over the fields. */
        public static ChildApplied settle(ForestryRules rules, HusbandryGround ground, ForestryOwnerState state, ForestryJob job, long tick) {
            var tree = state.sources().get(job.work().orElseThrow().felling().tree().id()).tree().declaration();
            return new ChildApplied(job, tick, rules.replanting().filter(value -> !ground.unplanted(tree.origin()) && value.saplings(tree) >= tree.roots().size())
                    .map(value -> Math.addExact(tick, value.growthTicks())));
        }
        public ChildApplied { Objects.requireNonNull(expected); Objects.requireNonNull(ripeAt); if (tick < 0 || ripeAt.filter(due -> due <= tick).isPresent()) throw new IllegalArgumentException("negative tree consequence tick"); }
        public ForestryOwnerState apply(ForestryOwnerState state) {
            var work = expected.work().orElseThrow(); var source = state.sources().get(work.felling().tree().id());
            if (!expected.equals(state.jobs().get(expected.actor())) || expected.phase() != ForestryJob.Phase.EFFECT || work.completed().isEmpty()
                    || source == null || !source.tree().reference().equals(work.felling().tree())
                    || source.tree().revision() != work.felling().sourceRevision() + work.applied())
                throw new IllegalArgumentException("forestry consequence lost its exact source/settled prefix");
            var child = work.execution().orElseThrow().extraction();
            if (work.felling().clearing()) {
                var opened = source.tree().clear(child.target(), child.definition().before(), child.operationId());
                var image = source.surface().orElseGet(() -> new ForestrySurface(opened.reference(), 1, Map.of(), Set.of(), false));
                return settled(state, ImmutableLookupMap.withEntry(state.sources(), opened.declaration().id(), source.changed(opened, image)));
            }
            int log = source.tree().declaration().logs().indexOf(source.tree().declaration().origin(), child.target());
            if (log < 0 || !source.tree().present(log) || !source.tree().declaration().logs().block(log).equals(child.definition().before()))
                throw new IllegalArgumentException("forestry consequence replaced its exact current log");
            var tree = source.tree().extract(log, child.operationId()); boolean hot = work.execution().orElseThrow().hot().isPresent();
            var surface = source.surface().orElseGet(() -> new ForestrySurface(tree.reference(), 1, Map.of(), Set.of(), false));
            var sources = ImmutableLookupMap.withEntry(state.sources(), tree.declaration().id(), source.changed(tree, surface.cut(tree, log, hot)).replanted(ripeAt));
            return settled(state, sources);
        }
        private ForestryOwnerState settled(ForestryOwnerState state, Map<TreeId, Source> sources) {
            var jobs = new HashMap<>(state.jobs()); jobs.put(expected.actor(), expected.phase(ForestryJob.Phase.ACKNOWLEDGE, tick));
            return new ForestryOwnerState(state.owner(), Math.incrementExact(state.revision()), sources, state.pending(), state.nextReviewTick(), state.workSequence(), jobs);
        }
    }

}
