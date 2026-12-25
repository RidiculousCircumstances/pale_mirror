package io.farfrontier.palemirror.frontier.v3.model.forestry;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import java.util.*;

/** Complete local declaration/knowledge inputs, not tree stock or work authority.
 * Origin-region lookups include absent regions, so new local captures are visible.
 * Comparing this image never enumerates logs or the world tree directory. */
record KnownForestInputs(List<KnownForestInputs.Area> areas, Map<ForestRegion, Map<TreeId, TreeDescriptor>> regions) {
    record Area(SubjectId id, BlockVolume extent) { }
    private static final ImmutableGroupView<SubjectId, SiteUseState.Area, SubjectId> AREAS = new ImmutableGroupView<>();
    private static final ImmutableKeyedInputView<SubjectId, KnownForestInputs> IMAGES =
            new ImmutableKeyedInputView<>(SimulationCapacity.MAX_SETTLEMENTS);

    static KnownForestInputs capture(FrontierWorldState state, SubjectId home) {
        return IMAGES.getPublished(state.bootstrap(), home, List.of(state.forest().regions(), state.siteUses().areas()), () -> local(state, home));
    }
    private static KnownForestInputs local(FrontierWorldState state, SubjectId home) {
        var town = FrontierWorldStateSupport.settlement(state.bootstrap(), home);
        var rules = state.bootstrap().ruleset().forestry();
        var nativeSource = rules.source() == ForestryRules.Source.NATIVE_TREES;
        var areas = nativeSource ? AREAS.unorderedRows(state.bootstrap(), state.siteUses().areas(),
                area -> area.kind() == SiteUseState.Kind.FORESTRY ? area.knownBy() : Set.of(), home).stream()
                .map(area -> new Area(area.id(), area.extent())).sorted(Comparator.comparing(Area::id)).toList() : List.<Area>of();
        int radius;
        if (nativeSource) {
            var natural = state.bootstrap().ruleset().genesis().natural();
            // With no captured sources, no origin classification is needed.
            // A nonempty native directory requires its actual declared survey;
            // knowledge must never invent that spatial scope.
            if (natural.isEmpty() && state.forest().treeDirectory().isEmpty()) return new KnownForestInputs(areas, Map.of());
            radius = natural.orElseThrow().settlementSurveyRadius();
        } else radius = rules.patches().stream().filter(patch -> patch.knownBy().equals(home))
                .mapToInt(ForestryRules.Patch::outerRadius).max().orElse(0);
        if (radius == 0) return new KnownForestInputs(areas, Map.of());
        int minX = (town.anchor().x() - radius) >> 4, maxX = (town.anchor().x() + radius) >> 4;
        int minZ = (town.anchor().z() - radius) >> 4, maxZ = (town.anchor().z() + radius) >> 4;
        var declarations = new HashMap<ForestRegion, Map<TreeId, TreeDescriptor>>();
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
            var region = new ForestRegion(x, z); var rows = state.forest().regions().get(region);
            if (rows == null || rows.isEmpty()) continue;
            var trees = new HashMap<TreeId, TreeDescriptor>();
            rows.forEach((id, tree) -> trees.put(id, tree.declaration()));
            declarations.put(region, Map.copyOf(trees));
        }
        return new KnownForestInputs(areas, Map.copyOf(declarations));
    }
}
