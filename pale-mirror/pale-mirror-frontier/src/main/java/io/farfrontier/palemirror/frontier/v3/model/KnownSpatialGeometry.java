package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;

import java.util.*;

/**
 * Closed read-only spatial geometry composition. Providers publish immutable lazy regional facts;
 * common movement never discovers a task/owner from the terrain being queried.
 */
final class KnownSpatialGeometry {
    enum Key {
        GRAYBOX_TERRAIN,
        SURVEYED_TERRAIN,
        OBSERVED_TERRAIN,
        FOREST,
        AUTHORED_BUILDINGS,
        INSTALLED_MACHINES
    }

    interface Provider {
        Key key();

        Snapshot snapshot(FrontierWorldState state);

        /** Cheap immutable source identities; must cover every input of the spatial projection. */
        Optional<Object> adoptionInputs(FrontierWorldState state, Set<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region> regions);

        Set<NavigationBlockState> palette(FrontierWorldState state);
    }

    interface Snapshot {
        BoundedPedestrianApproach.SurveyedSurface overlay(
                BoundedPedestrianApproach.SurveyedSurface base);

        Set<Region> changesFrom(Snapshot previous);

        /** Dynamic facts only; pristine procedural terrain belongs to the bootstrap epoch. */
        Set<Region> regions();

        /** Superset of every region whose support columns this provider may add. */
        Set<Region> potentialSupportRegions();

        Optional<Object> token(Region region);
    }

    static Optional<List<Object>> adoptionInputs(FrontierWorldState state,
            Set<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region> regions) {
        var inputs = new ArrayList<Object>();
        for (var provider : PROVIDERS) {
            var input = provider.adoptionInputs(state, regions);
            if (input.isEmpty()) return Optional.empty();
            inputs.add(input.orElseThrow());
        }
        return Optional.of(List.copyOf(inputs));
    }

    private static final List<Provider> PROVIDERS =
            List.of(
                    new GrayboxTerrainKnownGeometry(),
                    new SurveyedTerrainKnownGeometry(),
                    new ObservedTerrainKnownGeometry(),
                    new ForestryKnownGeometry(),
                    new AuthoredBuildingKnownGeometry(),
                    new InstalledMachineKnownGeometry());
    private static final ImmutableResultView<String, Composite> VIEWS =
            new ImmutableResultView<>(4);
    private static final ImmutableResultView<String, Set<NavigationBlockState>> PALETTES =
            new ImmutableResultView<>(4);

    static {
        if (PROVIDERS.size() != Key.values().length
                || !PROVIDERS.stream()
                        .map(Provider::key)
                        .collect(java.util.stream.Collectors.toSet())
                        .equals(EnumSet.allOf(Key.class)))
            throw new IllegalArgumentException("missing or duplicate natural geometry provider");
    }

    static final class Composite {
        private final List<Snapshot> parts;
        private final java.util.function.Supplier<Set<Region>> supportRegions;
        Composite(List<Snapshot> parts) {
            this.parts = List.copyOf(parts);
            supportRegions = com.google.common.base.Suppliers.memoize(() -> {
                var result = new HashSet<Region>();
                this.parts.forEach(part -> result.addAll(part.potentialSupportRegions()));
                return Set.copyOf(result);
            });
        }

        BoundedPedestrianApproach.SurveyedSurface overlay(
                BoundedPedestrianApproach.SurveyedSurface base) {
            for (var part : parts) base = part.overlay(base);
            return base;
        }

        Set<Region> potentialSupportRegions() { return supportRegions.get(); }

        Set<Region> regions() {
            var result = new HashSet<Region>();
            parts.forEach(part -> result.addAll(part.regions()));
            return Set.copyOf(result);
        }

        Optional<Object> token(Region region) {
            var values = parts.stream().map(part -> part.token(region)).toList();
            return values.stream().allMatch(Optional::isEmpty)
                    ? Optional.empty()
                    : Optional.of(values);
        }

        Set<Region> changesFrom(Composite previous) {
            if (this == previous || previous == null) return Set.of();
            var changed = new HashSet<Region>();
            for (int i = 0; i < parts.size(); i++)
                changed.addAll(parts.get(i).changesFrom(previous.parts.get(i)));
            return Set.copyOf(changed);
        }
    }

    static Composite forState(FrontierWorldState state) {
        var parts = PROVIDERS.stream().map(provider -> provider.snapshot(state)).toList();
        var inputs = new ArrayList<Object>();
        inputs.add(state.bootstrap());
        inputs.addAll(parts);
        return VIEWS.get(inputs, "natural-geometry", () -> new Composite(parts));
    }

    static Set<NavigationBlockState> palette(FrontierWorldState state) {
        var parts = PROVIDERS.stream().map(provider -> provider.palette(state)).toList();
        return PALETTES.get(
                new ArrayList<Object>(parts),
                "natural-palette",
                () -> {
                    var result = new HashSet<NavigationBlockState>();
                    parts.forEach(result::addAll);
                    return Set.copyOf(result);
                });
    }

    private KnownSpatialGeometry() {}
}
