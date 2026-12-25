package io.farfrontier.palemirror.frontier.v3.model.security;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import java.util.*;

/** Family-owned structural obligations. Work phases, body poses and a world
 * revision do not determine which declared places require protection. */
public final class ProtectionObligations {
    private record Field(ResourceSite site, boolean permitted) { }
    private record Mine(SubjectId id, SurfaceAnchor entrance, boolean permitted) { }
    private record Area(SubjectId id, BlockVolume extent) { }
    private record Tree(BlockPosition origin, SiteUseState.Operation operation, Optional<SurfaceAnchor> support, boolean permitted) { }
    private record Inputs(List<Field> fields, List<Mine> mines, List<Area> areas, List<Tree> trees) { }
    private static final ImmutableGroupView<SubjectId, ResourceSite, SubjectId> FIELDS = new ImmutableGroupView<>();
    private static final ImmutableGroupView<SubjectId, SiteUseState.Grant, SubjectId> GRANTS = new ImmutableGroupView<>();
    private static final ImmutableKeyedInputView<SubjectId, Inputs> INPUTS = new ImmutableKeyedInputView<>(SimulationCapacity.MAX_SETTLEMENTS);
    /** Cache cells publish only complete immutable targets. Each unfinished
     * calculation has its own cursors, even when it shares this empty cell. */
    private static final class Completed { private final java.util.concurrent.atomic.AtomicReference<List<ProtectedTarget>> targets = new java.util.concurrent.atomic.AtomicReference<>(); }
    private static final ImmutableKeyedInputView<SubjectId, Completed> COMPLETED = new ImmutableKeyedInputView<>(SimulationCapacity.MAX_SETTLEMENTS);

    public static List<ProtectedTarget> read(FrontierWorldState state, SubjectId home) {
        var calculation = prepare(state, home);
        if (!calculation.advance(PreparationSliceBudget.inline())) throw new IllegalStateException("inline obligations did not finish");
        return calculation.result().targets();
    }
    public static Calculation prepare(FrontierWorldState state, SubjectId home) { return new Calculation(state, home); }

    /** Complete nominal evidence; validation compares local inputs and rights,
     * never recomputes field centres or selects a forest watch point. */
    public static final class Read {
        private final FrontierBootstrap bootstrap;
        private final SubjectId home;
        private final Inputs inputs;
        private final Optional<ForestKnowledge.KnownSources> knowledge;
        private final List<ProtectedTarget> targets;
        private Read(FrontierBootstrap bootstrap, SubjectId home, Inputs inputs,
                Optional<ForestKnowledge.KnownSources> knowledge, List<ProtectedTarget> targets) {
            this.bootstrap = bootstrap; this.home = home; this.inputs = inputs; this.knowledge = knowledge; this.targets = targets;
        }
        public List<ProtectedTarget> targets() { return targets; }
        public boolean current(FrontierWorldState state, SubjectId expectedHome) {
            if (state.bootstrap() != bootstrap || !home.equals(expectedHome)
                    || !inputs.fields().equals(fields(state, home)) || !inputs.mines().equals(mines(state, home))
                    || !inputs.areas().equals(areas(state, home))
                    || knowledge.isPresent() && !knowledge.orElseThrow().current(state, home)) return false;
            for (var tree : inputs.trees()) if (tree.permitted() != state.siteUses().permits(tree.operation(), home, tree.origin())) return false;
            return true;
        }
    }

    /** Bounded cell/source traversal on the declaring owner, with one shared
     * grant. Nothing publishes a partial list or stores an unfinished cursor. */
    public static final class Calculation {
        private final FrontierBootstrap bootstrap;
        private final SubjectId home;
        private final Settlement town;
        private final Inputs inputs;
        private final Optional<ForestKnowledge.KnownSources> knowledge;
        private final Completed completed;
        private final List<ProtectedTarget> targets = new ArrayList<>();
        private int phase, townIndex, fieldIndex, fieldPass, cellIndex, mineIndex, areaIndex, treeIndex;
        private long sumX, sumZ, centreX, centreZ, nearest = Long.MAX_VALUE;
        private SurfaceAnchor fieldBest, forestBest;
        private Calculation(FrontierWorldState state, SubjectId home) {
            this.bootstrap = state.bootstrap(); this.home = home;
            this.town = FrontierWorldStateSupport.settlement(bootstrap, home);
            var areas = areas(state, home);
            knowledge = !areas.isEmpty() && bootstrap.ruleset().forestry().source() == ForestryRules.Source.NATIVE_TREES
                    ? Optional.of(ForestKnowledge.prepareKnownBy(state, home)) : Optional.empty();
            var headers = knowledge.map(ForestKnowledge.KnownSources::headers).orElse(List.of());
            inputs = INPUTS.getPublished(bootstrap, home, List.of(state.resourceSiteDescriptors(), state.siteUses(), state.extractionSites(), headers),
                    () -> new Inputs(fields(state, home), mines(state, home), areas, trees(state, home, areas, headers)));
            completed = COMPLETED.get(bootstrap, home, List.of(inputs), Completed::new);
        }
        public boolean advance(PreparationSliceBudget budget) {
            Objects.requireNonNull(budget);
            if (completed.targets.get() != null) return true;
            while (phase < 4 && budget.tryAcquire()) {
                switch (phase) {
                    case 0 -> {
                        if (townIndex == town.structures().size()) { phase++; continue; }
                        var facility = town.structures().get(townIndex++);
                        targets.add(new ProtectedTarget(ProtectedTarget.Kind.SETTLEMENT, facility.id(), home, new SurfaceAnchor(facility.anchor()), 3));
                    }
                    case 1 -> advanceField();
                    case 2 -> {
                        if (mineIndex == inputs.mines().size()) { phase++; continue; }
                        var mine = inputs.mines().get(mineIndex++);
                        if (mine.permitted()) targets.add(new ProtectedTarget(ProtectedTarget.Kind.EXTRACTION_SITE, mine.id(), home, mine.entrance(), 2));
                    }
                    case 3 -> advanceForest();
                    default -> throw new IllegalStateException("unknown protection phase");
                }
            }
            if (phase < 4) return false;
            targets.sort(Comparator.comparingInt(ProtectedTarget::importance).reversed()
                    .thenComparing(target -> target.kind().wireTag()).thenComparing(ProtectedTarget::id));
            completed.targets.compareAndSet(null, List.copyOf(targets));
            return true;
        }
        private void advanceField() {
            if (fieldIndex == inputs.fields().size()) { phase++; return; }
            var field = inputs.fields().get(fieldIndex); var cells = field.site().layout().cells();
            if (!field.permitted()) { fieldIndex++; return; }
            var cell = cells.get(cellIndex++);
            if (fieldPass == 0) {
                sumX += cell.crop().x(); sumZ += cell.crop().z();
                if (cellIndex == cells.size()) { centreX = sumX / cells.size(); centreZ = sumZ / cells.size(); fieldPass = 1; cellIndex = 0; }
            } else {
                long distance = Math.abs(cell.crop().x() - centreX) + Math.abs(cell.crop().z() - centreZ);
                if (distance < nearest) { nearest = distance; fieldBest = cell.workstation(); }
                if (cellIndex == cells.size()) {
                    targets.add(new ProtectedTarget(ProtectedTarget.Kind.CULTIVATION_SITE, field.site().id(), home, fieldBest, 2));
                    fieldIndex++; fieldPass = 0; cellIndex = 0; sumX = 0; sumZ = 0; nearest = Long.MAX_VALUE; fieldBest = null;
                }
            }
        }
        private void advanceForest() {
            if (areaIndex == inputs.areas().size()) { phase++; return; }
            var area = inputs.areas().get(areaIndex); var min = area.extent().min(); var max = area.extent().max();
            int x = min.x() + (max.x() - min.x()) / 2, z = min.z() + (max.z() - min.z()) / 2;
            if (bootstrap.ruleset().forestry().source() == ForestryRules.Source.NATIVE_TREES) {
                if (treeIndex < inputs.trees().size()) {
                    var tree = inputs.trees().get(treeIndex++);
                    if (tree.permitted() && tree.support().isPresent() && area.extent().contains(tree.origin())) {
                        var point = tree.support().orElseThrow();
                        if (forestBest == null || compare(point, forestBest, x, z) < 0) forestBest = point;
                    }
                    return;
                }
                if (forestBest != null) targets.add(new ProtectedTarget(ProtectedTarget.Kind.FOREST_AREA, area.id(), home, forestBest, 1));
            } else {
                x += (max.x() - min.x()) / 3;
                targets.add(new ProtectedTarget(ProtectedTarget.Kind.FOREST_AREA, area.id(), home, SurfaceAnchor.at(x, bootstrap.terrain().supportYAt(x, z), z), 1));
            }
            areaIndex++; treeIndex = 0; forestBest = null;
        }
        public Read result() {
            if (completed.targets.get() == null) throw new IllegalStateException("protection calculation unfinished");
            return new Read(bootstrap, home, inputs, knowledge, completed.targets.get());
        }
    }
    private static int compare(SurfaceAnchor a, SurfaceAnchor b, int x, int z) {
        int distance = Long.compare(Math.abs((long)a.x() - x) + Math.abs((long)a.z() - z), Math.abs((long)b.x() - x) + Math.abs((long)b.z() - z));
        return distance != 0 ? distance : a.x() != b.x() ? Integer.compare(a.x(), b.x()) : Integer.compare(a.z(), b.z());
    }
    private static List<Field> fields(FrontierWorldState state, SubjectId home) {
        return FIELDS.unorderedRows(state.bootstrap(), state.resourceSiteDescriptors(), field -> Set.of(field.settlementId()), home).stream()
                .map(field -> new Field(field, !field.layout().cells().isEmpty() && state.siteUses().permits(
                        new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, field.id()), home, field.layout().cells().getFirst().crop())))
                .sorted(Comparator.comparing(field -> field.site().id())).toList();
    }
    private static List<Mine> mines(FrontierWorldState state, SubjectId home) {
        return state.extractionSites().depositsIn(home).stream().map(deposit -> new Mine(deposit.site().id(), deposit.site().layout().entrance(),
                state.siteUses().permits(new SiteUseState.Operation(SiteUseState.Kind.EXTRACTION, deposit.site().id()), home, deposit.site().layout().entrance().support())))
                .sorted(Comparator.comparing(Mine::id)).toList();
    }
    private static List<Area> areas(FrontierWorldState state, SubjectId home) {
        return GRANTS.unorderedRows(state.bootstrap(), state.siteUses().grants(), grant -> Set.of(grant.holder()), home).stream()
                .filter(grant -> grant.kind() == SiteUseState.Kind.FORESTRY).map(grant -> state.siteUses().areas().get(grant.area()))
                .map(area -> new Area(area.id(), area.extent())).sorted(Comparator.comparing(Area::id)).toList();
    }
    private static List<Tree> trees(FrontierWorldState state, SubjectId home, List<Area> areas, List<GrayboxForestPlan.Header> headers) {
        return headers.stream().filter(header -> areas.stream().anyMatch(area -> area.extent().contains(header.origin())))
                .map(header -> new Tree(header.origin(), header.operation(), state.bootstrap().terrain().knownSupportYAt(header.origin().x(), header.origin().z()).stream()
                        .mapToObj(y -> SurfaceAnchor.at(header.origin().x(), y, header.origin().z())).findFirst(),
                        state.siteUses().permits(header.operation(), home, header.origin()))).toList();
    }
    private ProtectionObligations() { }
}
