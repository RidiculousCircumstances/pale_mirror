package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Read-only closed point registry. An ID addresses a complete producer declaration, never discovers its type. */
public final class ServiceBoundaryComposition {
    private static final List<ServiceBoundaryProvider> PROVIDERS = List.of(new DepotServiceBoundaries(), new ExtractionServiceBoundaries(),
            new StorageServiceBoundaries(), new ProductionServiceBoundaries());
    static {
        if (PROVIDERS.size() != ServicePointId.Kind.values().length
                || !PROVIDERS.stream().map(ServiceBoundaryProvider::kind).collect(java.util.stream.Collectors.toSet())
                    .equals(EnumSet.allOf(ServicePointId.Kind.class)))
            throw new IllegalArgumentException("missing or duplicate service boundary owner");
    }
    // Provider version tokens may be thread-confined. Publish/cache on the same
    // immutable planning lane rather than comparing tokens from different workers.
    private static final ImmutableInputView<Map<SubjectId, ServiceBoundaryProvider.Declaration>> DECLARATIONS = new ImmutableInputView<>();
    private static final ImmutableInputView<Map<SubjectId, ServiceBoundaryProvider.Declaration>> ACTIVE = new ImmutableInputView<>();
    /** Explicit all-points view; ordinary local turnover uses the declaration-only column index. */
    private static final ImmutableResultView<String, List<ServiceAccessPoint>> TURNOVER = new ImmutableResultView<>(4);
    private record ColumnIndex(Object declarations, List<Object> providerVersions, Object residents,
            Map<ServicePointId, ServiceBoundaryProvider.SearchFootprint> footprints,
            Map<TerrainColumn, List<ServiceBoundaryProvider.Declaration>> candidates) { }
    private static final ThreadLocal<ColumnIndex> COLUMN_INDEX = new ThreadLocal<>();
    private ServiceBoundaryComposition() { }
    static Map<SubjectId, ServiceBoundaryProvider.Declaration> declarations(FrontierWorldState state) {
        var inputs = new ArrayList<Object>();
        inputs.add(state.bootstrap());
        PROVIDERS.forEach(provider -> inputs.add(provider.version(state)));
        return DECLARATIONS.getPublished(inputs, () -> {
            var result = new LinkedHashMap<SubjectId, ServiceBoundaryProvider.Declaration>();
            for (var provider : PROVIDERS) for (var declaration : provider.declarations(state)) {
                if (declaration.kind() != provider.kind() || result.putIfAbsent(declaration.pointId(), declaration) != null)
                    throw new IllegalArgumentException("foreign or duplicate service boundary declaration");
            }
            return Map.copyOf(result);
        });
    }
    static ServiceAccessBoundary boundary(FrontierWorldState state, SubjectId point) {
        var declaration = declarations(state).get(point);
        if (declaration == null) throw new IllegalArgumentException("unknown declared service point: " + point);
        return declaration.boundary();
    }
    public static ServiceBoundaryProvider.Declaration declaration(FrontierWorldState state, SubjectId point) {
        var declared = declarations(state).get(point);
        if (declared == null) throw new IllegalArgumentException("unknown declared service point: " + point);
        declared.identity().validate(state.inventory());
        return declared;
    }
    public static ServiceBoundaryProvider.Declaration require(FrontierWorldState state, ServicePointId point) {
        var declared = declaration(state, point.containerId());
        if (!declared.identity().equals(point)) throw new IllegalArgumentException("foreign service point declaration");
        return declared;
    }
    private static ServiceBoundaryProvider provider(ServicePointId.Kind kind) {
        return PROVIDERS.stream().filter(value -> value.kind() == kind).findFirst().orElseThrow();
    }
    public static KnownPedestrianRouteKnowledge knowledge(FrontierWorldState state, ServicePointId point) {
        var declared = require(state, point);
        return provider(point.kind()).knowledge(state, declared);
    }
    public static ServiceAccessPoint geometry(FrontierWorldState state, ServicePointId point) {
        var declared = require(state, point);
        return provider(point.kind()).geometry(state, declared);
    }
    /** Exact local exit evidence does not require construction of the optional waiting area. */
    public static Set<SurfaceAnchor> egressSurfaces(FrontierWorldState state, ServicePointId point) {
        var declared=require(state,point);
        return ServiceClearanceTargets.egressRegion(declared.boundary(),provider(point.kind()).knowledge(state,declared));
    }
    public static List<ServiceAccessPoint> geometries(FrontierWorldState state) {
        return turnoverPoints(state);
    }
    /** Retained identities remain resolvable for draining work; retired facilities impose no new spatial restrictions. */
    static Map<SubjectId, ServiceBoundaryProvider.Declaration> operationalDeclarations(FrontierWorldState state) {
        var declared = declarations(state);
        return ACTIVE.getPublished(List.of(declared, state.inventory().surfaces()), () -> {
            var result = new LinkedHashMap<SubjectId, ServiceBoundaryProvider.Declaration>();
            declared.forEach((id, value) -> {
                var surface = state.inventory().surfaces().get(id);
                if (surface != null && surface.status() != ContainerSurfaceStatus.RETIRED) result.put(id, value);
            });
            return Map.copyOf(result);
        });
    }
    public static boolean occupancyChanged(FrontierWorldState state, BodyPosition previous, BodyPosition observed) {
        return !previous.equals(observed) && operationalDeclarations(state).values().stream()
                .anyMatch(point -> point.boundary().occupied(previous) || point.boundary().occupied(observed));
    }
    /** A retired/destroyed access point cannot fence departure as though it still operated. */
    public static Optional<ServiceBoundaryProvider.Declaration> operational(FrontierWorldState state, SubjectId point) {
        return Optional.ofNullable(operationalDeclarations(state).get(point));
    }
    public static Optional<ServiceBoundaryProvider.Declaration> occupiedTurnoverPoint(FrontierWorldState state, SurfaceAnchor actual) {
        var candidates = nearbyDeclarations(state, new TerrainColumn(actual.x(), actual.z()));
        // Actual service boundaries outrank adjacent aprons, in stable point-ID order.
        for (var declaration : candidates)
            if (declaration.boundary().occupiedSurfaces().contains(actual)) return Optional.of(declaration);
        // Facility occupancy is a turnover policy, never part of the exclusive access boundary.
        for (var declaration : candidates)
            if (declaration.idleClearanceAt(actual)) return Optional.of(declaration);
        return Optional.empty();
    }
    public static Optional<ServiceBoundaryProvider.Declaration> turnoverPoint(FrontierWorldState state, SurfaceAnchor actual) {
        return new TurnoverPreparation(state).advance(actual,
                io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.inline()).orElseThrow().point();
    }
    public record TurnoverResult(Optional<ServiceBoundaryProvider.Declaration> point) {
        public TurnoverResult { Objects.requireNonNull(point); }
    }
    /** Bound to one immutable input, private to its caller's preparation. Each
     * provider declares its own geometry; a CPU yield grants no clearance. */
    public static final class TurnoverPreparation {
        private final FrontierWorldState state;
        private final Map<TerrainColumn,List<ServiceBoundaryProvider.Declaration>> index;
        private final Map<ServicePointId,ServiceAccessPoint> completed=new HashMap<>();
        private SurfaceAnchor query;
        private List<ServiceBoundaryProvider.Declaration> candidates=List.of();
        private int stage,cursor;
        private ServiceBoundaryProvider.GeometryPreparation pending;
        private TurnoverResult result;
        public TurnoverPreparation(FrontierWorldState state) {this.state=state;index=nearbyDeclarationIndex(state);}
        public Optional<TurnoverResult> advance(SurfaceAnchor actual,
                io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget budget) {
            if(!actual.equals(query)) {
                if(query!=null && result==null)throw new IllegalArgumentException("unfinished turnover query changed its surface");
                query=actual;candidates=index.getOrDefault(new TerrainColumn(actual.x(),actual.z()),List.of());
                stage=0;cursor=0;pending=null;result=null;
            }
            if(result!=null)return Optional.of(result);
            while(stage<2) {
                if(cursor==candidates.size()){stage++;cursor=0;continue;}
                if(!budget.tryAcquire())return Optional.empty();
                var declaration=candidates.get(cursor++);
                if(stage==0?declaration.boundary().occupiedSurfaces().contains(actual):declaration.idleClearanceAt(actual))
                    return finish(Optional.of(declaration));
            }
            while(cursor<candidates.size()) {
                var declaration=candidates.get(cursor);var point=completed.get(declaration.identity());
                if(point==null) {
                    if(pending==null) {
                        if(!budget.tryAcquire())return Optional.empty();
                        pending=provider(declaration.kind()).prepareTurnover(state,declaration);
                        if(!pending.point().equals(declaration.identity()))throw new IllegalArgumentException("foreign prepared service geometry owner");
                    }
                    var calculated=pending.calculation().advance(budget);if(calculated.isEmpty())return Optional.empty();
                    point=calculated.orElseThrow();
                    if(!point.boundary().equals(declaration.boundary()) || !point.settlementId().equals(declaration.settlementId()))
                        throw new IllegalArgumentException("prepared service geometry lost its declared boundary");
                    completed.put(declaration.identity(),point);pending=null;
                } else if(!budget.tryAcquire())return Optional.empty();
                if(point.waitingSurfaces().contains(actual) || point.egressSurfaces().contains(actual))return finish(Optional.of(declaration));
                cursor++;
            }
            return finish(Optional.empty());
        }
        private Optional<TurnoverResult> finish(Optional<ServiceBoundaryProvider.Declaration> point) {
            result=new TurnoverResult(point);return Optional.of(result);
        }
    }
    /** Complete geometry dependencies of temporary restrictions in the queried
     * columns. No waiting-area flood or route selection occurs during capture.
     * A newly declared nearby point is part of the negative read as well. */
    public record RestrictionInputs(Map<ServicePointId, Restriction> points) {
        public RestrictionInputs { points = Map.copyOf(points); }
    }
    public record Restriction(ServiceBoundaryProvider.Declaration declaration, ServiceBoundaryProvider.SearchFootprint footprint,
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision accessGeometry,
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision waitingGeometry) { }
    public static RestrictionInputs restrictionInputs(FrontierWorldState state, Set<TerrainColumn> columns) {
        var index = columnIndex(state); var points = new HashSet<ServiceBoundaryProvider.Declaration>();
        for (var column : columns) points.addAll(index.candidates().getOrDefault(column, List.of()));
        var result = new HashMap<ServicePointId, Restriction>();
        for (var point : points) {
            var footprint = index.footprints().get(point.identity()); var regions = footprint.geometryRegions();
            var access = provider(point.kind()).knowledge(state, point).geometry().regionalRevision().orElseThrow();
            var waiting = footprint.waiting() ? KnownPedestrianRouteKnowledge.forPublicJourney(state, point.settlementId(), List.of())
                    .geometry().regionalRevision().orElseThrow() : access;
            result.put(point.identity(), new Restriction(point, footprint, access.restrictedTo(regions), waiting.restrictedTo(regions)));
        }
        return new RestrictionInputs(result);
    }
    /** Causal wake addresses may over-approximate occupancy, but must never build
     * waiting/egress geometry while the scheduler indexes a held activity. */
    public static Set<SubjectId> turnoverWakePoints(FrontierWorldState state, SurfaceAnchor actual) {
        return nearbyDeclarations(state, new TerrainColumn(actual.x(), actual.z())).stream()
                .map(ServiceBoundaryProvider.Declaration::pointId)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    /** Exact occupied service geometry for a detached body/contact publication; grants no service turn. */
    public static Set<SubjectId> pointsOccupiedBy(FrontierWorldState geometry, java.util.Collection<SurfaceAnchor> contacts) {
        if (contacts.isEmpty()) return Set.of();
        var points = new java.util.HashSet<SubjectId>();
        // Ask each producer for exact local occupancy. In particular, storage
        // must not construct every world's boundary to answer one pedestrian.
        for (var provider : PROVIDERS) for (var point : provider.occupiedDeclarations(geometry, contacts)) {
            if (point.kind() != provider.kind() || contacts.stream().noneMatch(point.boundary().occupiedSurfaces()::contains))
                throw new IllegalArgumentException("foreign or unoccupied service declaration");
            point.identity().validate(geometry.inventory());
            var surface = geometry.inventory().surfaces().get(point.pointId());
            if (surface != null && surface.status() != ContainerSurfaceStatus.RETIRED && !points.add(point.pointId()))
                throw new IllegalArgumentException("duplicate occupied service declaration");
        }
        return Set.copyOf(points);
    }

    static List<ServiceBoundaryProvider.Declaration> nearbyDeclarations(FrontierWorldState state, TerrainColumn column) {
        return nearbyDeclarationIndex(state).getOrDefault(column, List.of());
    }
    /** Exact immutable broad phase captured once by a multi-contact clearance calculation. */
    static Map<TerrainColumn, List<ServiceBoundaryProvider.Declaration>> nearbyDeclarationIndex(FrontierWorldState state) {
        return columnIndex(state).candidates();
    }
    private static ColumnIndex columnIndex(FrontierWorldState state) {
        var columnIndex = COLUMN_INDEX.get();
        var versions = PROVIDERS.stream().map(provider -> provider.version(state)).toList();
        var declared = operationalDeclarations(state);
        var residents = state.humanPopulation().residents();
        if (columnIndex != null && columnIndex.declarations() == declared
                && ImmutablePlanningScope.same(columnIndex.providerVersions(), versions) && columnIndex.residents() == residents) return columnIndex;
        var footprints = new HashMap<ServicePointId, ServiceBoundaryProvider.SearchFootprint>();
        declared.values().forEach(value -> footprints.put(value.identity(),
                provider(value.kind()).searchFootprint(state, value)));
        // Inventory/resident revisions may change without changing any search area.
        // Compare compact producer declarations before expanding thousands of columns.
        if (columnIndex != null && columnIndex.declarations() == declared && columnIndex.footprints().equals(footprints)) {
            columnIndex = new ColumnIndex(declared, versions, residents, columnIndex.footprints(), columnIndex.candidates());
            COLUMN_INDEX.set(columnIndex);
            return columnIndex;
        }
        var byColumn = new HashMap<TerrainColumn, List<ServiceBoundaryProvider.Declaration>>();
        declared.values().stream().sorted(Comparator.comparing(ServiceBoundaryProvider.Declaration::pointId)).forEach(value -> {
            var columns = new HashSet<>(footprints.get(value.identity()).columns());
            value.idleClearanceArea().ifPresent(area -> {
                for (int x = area.min().x(); x <= area.max().x(); x++)
                    for (int z = area.min().z(); z <= area.max().z(); z++) columns.add(new TerrainColumn(x, z));
            });
            for (var column : columns) byColumn.computeIfAbsent(column, ignored -> new ArrayList<>()).add(value);
        });
        byColumn.replaceAll((column, values) -> List.copyOf(values));
        // Terrain-column hashes cluster on regular grids; retain HashMap's bucket
        // separation instead of rehashing this large index into MapN's linear probes.
        columnIndex = new ColumnIndex(declared, versions, residents, Map.copyOf(footprints),
                Collections.unmodifiableMap(byColumn));
        COLUMN_INDEX.set(columnIndex);
        return columnIndex;
    }
    private static List<ServiceAccessPoint> turnoverPoints(FrontierWorldState state) {
        var declared = operationalDeclarations(state);
        // Capture exact immutable inputs, then resolve geometry outside the
        // declaration/index monitor. An all-points diagnostic or clearance view
        // cannot hold local admission behind terrain preparation for every site.
        var inputs = new ArrayList<Object>();
        inputs.add(state.bootstrap()); inputs.add(declared);
        inputs.add(KnownPedestrianRouteKnowledge.forFrontier(state));
        inputs.add(state.humanPopulation().residents());
        PROVIDERS.forEach(provider -> inputs.add(provider.version(state)));
        return TURNOVER.get(inputs, "points", () -> declared.values().stream()
                .sorted(Comparator.comparing(ServiceBoundaryProvider.Declaration::pointId))
                .map(value -> geometry(state, value.identity())).toList());
    }
}
