package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.buildings.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;

import java.util.*;

/**
 * Sparse pristine fabric and complete declared air volumes. Current native observations win. No
 * private navigator, resource, placement executor or repair permission lives here.
 */
final class AuthoredBuildingKnownGeometry implements KnownSpatialGeometry.Provider {
    @Override public Optional<Object> adoptionInputs(FrontierWorldState state, Set<Region> regions) {
        return images.find(List.of(state.bootstrap()), "authored-image").map(image -> {
            var owners = new TreeSet<SubjectId>();
            for (var region : regions) owners.addAll(Optional.ofNullable(image.owners().get(region)).orElse(Set.of()));
            return owners.stream().map(id -> PreparedNavigationGeometry.identity(state.structureConditions().get(id))).toList();
        });
    }
    private record Coverage(BuildingVolume volume, int airFromY, BuildingSpatialPlan plan, BuildingSitePlan site,
                            Map<TerrainColumn, List<BlockPosition>> workColumns) {
        Coverage(BuildingVolume volume, int airFromY, BuildingSpatialPlan plan, BuildingSitePlan site) {
            this(volume, airFromY, plan, site, columns(site));
        }
        private static Map<TerrainColumn, List<BlockPosition>> columns(BuildingSitePlan site) {
            var result = new HashMap<TerrainColumn, List<BlockPosition>>();
            for (var p : site.preparation().keySet())
                result.computeIfAbsent(new TerrainColumn(p.x(), p.z()), ignored -> new ArrayList<>()).add(p);
            result.replaceAll((column, points) -> List.copyOf(points));
            return Map.copyOf(result);
        }
    }

    private record Image(
            ImmutableRegionMap<Set<SubjectId>> owners,
            Map<SubjectId, Coverage> coverage,
            ImmutableRegionMap<List<SettlementStructure>> tokens,
            TerrainSurfacePlan terrain, Set<BlockPosition> paving,
            BoundedValueMemo<BlockPosition, Optional<NavigationCell>> declarations,
            BoundedValueMemo<TerrainColumn, List<BlockPosition>> columns) {
        Image(Map<Region, Set<SubjectId>> owners, Map<SubjectId, Coverage> coverage,
                Map<Region, List<SettlementStructure>> tokens, TerrainSurfacePlan terrain, Set<BlockPosition> paving) {
            this(ImmutableRegionMap.copyOf(owners),coverage,ImmutableRegionMap.copyOf(tokens),terrain,paving,
                    BoundedValueMemo.readMostly(16_384),BoundedValueMemo.readMostly(4_096));
        }
        Optional<NavigationCell> declaration(BlockPosition position) {
            // This image contains pristine immutable authored facts only. The
            // outer snapshot still gives current observations/damage precedence.
            var localOwners = owners.get(position.x() >> 4, position.z() >> 4);
            if (localOwners == null) return Optional.empty();
            return declarations.get(position, () -> compileDeclaration(position, localOwners));
        }
        private Optional<NavigationCell> compileDeclaration(BlockPosition position, Set<SubjectId> localOwners) {
            NavigationCell found = null;
            boolean declaredAir = false;
            for (var owner : localOwners) {
                var part = coverage.get(owner);
                var block = part.plan().blocks().get(position);
                if (block == null) block = part.site().preparation().get(position);
                if (block != null) {
                    var material = (StructureMaterial.Authored) block.material();
                    var fact = material.emptySpace() && paving.contains(position) ? NavigationCell.SOLID :
                            BuildingCollisionCatalog.standard(material.block())
                                    .flatMap(NavigationObservation::cell)
                                    .orElseThrow(
                                            () ->
                                                    new IllegalStateException(
                                                            "authored content lacks compiled native"
                                                                    + " collision at "
                                                                    + position));
                    if (found != null && !found.equals(fact))
                        throw new IllegalArgumentException(
                                "conflicting authored fabric at " + position);
                    found = fact;
                }
                declaredAir |=
                        position.y() >= part.airFromY()
                                && position.y() > terrain.supportYAt(position.x(), position.z())
                                && part.volume().contains(position);
            }
            return found != null
                    ? Optional.of(found)
                    : declaredAir ? Optional.of(NavigationCell.AIR) : Optional.empty();
        }

        List<BlockPosition> column(TerrainColumn column) {
            var localOwners = owners.get(column.x() >> 4, column.z() >> 4);
            if (localOwners == null) return List.of();
            return columns.get(column, () -> compileColumn(column, localOwners));
        }
        private List<BlockPosition> compileColumn(TerrainColumn column, Set<SubjectId> localOwners) {
            var result = new ArrayList<BlockPosition>();
            for (var owner : localOwners)
                {
                    var part = coverage.get(owner);
                    result.addAll(part.plan().columns().getOrDefault(column, List.of()));
                    result.addAll(part.workColumns().getOrDefault(column, List.of()));
                }
            return List.copyOf(result);
        }
    }

    // Completed immutable fabric is shared when a continuation changes workers.
    // Image's bounded declaration/column memos already support concurrent reads.
    private final ImmutableResultView<String, Image> images = new ImmutableResultView<>(4);
    private final ImmutableInputView<RegionalBlockSet> mutations = new ImmutableInputView<>();
    private final ImmutableResultView<String, KnownSpatialGeometry.Snapshot> snapshots =
            new ImmutableResultView<>(4);
    private final ImmutableInputView<Set<NavigationBlockState>> palettes =
            new ImmutableInputView<>();

    @Override
    public KnownSpatialGeometry.Key key() {
        return KnownSpatialGeometry.Key.AUTHORED_BUILDINGS;
    }

    private static List<SettlementStructure> buildings(FrontierBootstrap bootstrap) {
        return bootstrap.settlements().stream()
                .flatMap(s -> s.structures().stream())
                .filter(
                        s ->
                                s.definition().representation()
                                        == BuildingDefinition.Representation.AUTHORED)
                .toList();
    }

    @Override
    public Set<NavigationBlockState> palette(FrontierWorldState state) {
        return palettes.get(
                List.of(state.bootstrap()),
                () -> {
                    var values = new HashSet<NavigationBlockState>();
                    buildings(state.bootstrap())
                            .forEach(s -> values.addAll(BuildingSpatialPlan.of(s).palette()));
                    return Set.copyOf(values);
                });
    }

    @Override
    public KnownSpatialGeometry.Snapshot snapshot(FrontierWorldState state) {
        var image = images.get(List.of(state.bootstrap()), "authored-image", () -> image(state.bootstrap()));
        return snapshots.get(
                List.of(
                        image,
                        state.structureConditions(),
                        state.navigationGeometry(),
                        state.physicalDeltas()), "authored-snapshot",
                () ->
                        new Snapshot(
                                state.bootstrap(),
                                image,
                                state.structureConditions(),
                                state.navigationGeometry(),
                                mutations.get(
                                        List.of(state.physicalDeltas()),
                                        () ->
                                                RegionalBlockSet.copyOf(
                                                        state.physicalDeltas().keySet()))));
    }

    private static Image image(FrontierBootstrap bootstrap) {
        // The reusable placement projection already owns blocks and column indices.
        // A bootstrap switch builds only a small regional placement directory, never
        // another world-sized map of the exact same native block facts.
        var owners = new HashMap<Region, Set<SubjectId>>();
        var coverage = new HashMap<SubjectId, Coverage>();
        var tokens = new HashMap<Region, List<SettlementStructure>>();
        for (var structure : buildings(bootstrap)) {
            var plan = BuildingSpatialPlan.of(structure);
            var bounds = plan.placement().volume(plan.definition().fabric());
            coverage.put(structure.id(), new Coverage(bounds, structure.anchor().y(), plan, BuildingSitePlan.compile(bootstrap.terrain(), structure)));
            for (int x = bounds.min().x() >> 4; x <= (bounds.max().x() - 1) >> 4; x++)
                for (int z = bounds.min().z() >> 4; z <= (bounds.max().z() - 1) >> 4; z++) {
                    var region = new Region(x, z);
                    owners.computeIfAbsent(region, ignored -> new HashSet<>()).add(structure.id());
                    tokens.computeIfAbsent(region, ignored -> new ArrayList<>()).add(structure);
                }
        }
        owners.replaceAll((region, ids) -> Set.copyOf(ids));
        tokens.replaceAll((region, parts) -> List.copyOf(parts));
        return new Image(
                owners, Map.copyOf(coverage), tokens, bootstrap.terrain(), bootstrap.settlements().stream().flatMap(home -> home.layout().paving().stream()).collect(java.util.stream.Collectors.toUnmodifiableSet()));
    }

    private record Snapshot(
            FrontierBootstrap bootstrap,
            Image image,
            Map<SubjectId, StructureCondition> conditions,
            NavigationGeometryState observations,
            RegionalBlockSet deltas)
            implements KnownSpatialGeometry.Snapshot {
        @Override public Set<Region> potentialSupportRegions() { return image.owners().keySet(); }
        @Override
        public Set<Region> regions() {
            return image.owners().keySet();
        }

        @Override
        public Optional<Object> token(Region region) {
            var owners = image.owners().get(region);
            if (owners == null) return Optional.empty();
            return Optional.of(
                    List.of(
                            image.tokens().get(region),
                            owners.stream()
                                    .sorted()
                                    .map(id -> Map.entry(id, conditions.get(id)))
                                    .toList()));
        }

        @Override
        public Set<Region> changesFrom(KnownSpatialGeometry.Snapshot previous) {
            // The immutable world epoch owns lineage, not a disposable cache row.
            if (!(previous instanceof Snapshot old) || bootstrap != old.bootstrap)
                throw new IllegalArgumentException("building geometry requires one world lineage");
            if (conditions == old.conditions) return Set.of();
            var changed = new HashSet<Region>();
            image.owners()
                    .forEach(
                            (r, ids) -> {
                                if (ids.stream()
                                        .anyMatch(
                                                id -> conditions.get(id) != old.conditions.get(id)))
                                    changed.add(r);
                            });
            return Set.copyOf(changed);
        }

        @Override
        public BoundedPedestrianApproach.SurveyedSurface overlay(
                BoundedPedestrianApproach.SurveyedSurface base) {
            if (image.coverage().isEmpty()) return base;
            return KnownBlockSurfaceOverlay.apply(
                    base,
                    p ->
                            (observations.cells().containsKey(p) ? Optional.<NavigationCell>empty() : image.declaration(p))
                                    .map(
                                            cell ->
                                                    new KnownBlockSurfaceOverlay.Cell(
                                                            cell,
                                                            KnownBlockSurfaceOverlay.Precedence
                                                                    .DECLARATION_FIRST)),
                    image::column,
                    area -> NavigationRegionCoverage.intersects(image.owners().keySet(), area),
                    p -> {
                        if (observations.cells().containsKey(p))
                            return base.collisionAt(p).isPresent();
                        if (deltas.contains(p)) return false;
                        if (image.declaration(p).isEmpty()) return base.blockKnown(p);
                        return true; // Exact cells and retained observations own geometry; aggregate damage is not disappearance.
                    });
        }
    }
}
