package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision;
import java.util.*;

/** Prepared physical facts for native adoption. Peeking never projects geometry or
 * starts a search. Crop progress, stock quantities and jobs are not terrain;
 * query permissions, profile and activity authority remain the caller's checks. */
public final class PreparedNavigationGeometry {
    private record Area(Set<PedestrianGeometryRevision.Region> regions, List<Object> local) {
        private Area { regions = Set.copyOf(regions); local = List.copyOf(local); }
    }
    private record Identity(Object value) {
        @Override public int hashCode() { return System.identityHashCode(value); }
        @Override public boolean equals(Object other) { return other instanceof Identity id && value == id.value; }
    }
    static Object identity(Object value) { return new Identity(value); }
    private static final ImmutableResultView<Area, Image> IMAGES = new ImmutableResultView<>(1024);
    public record Proof(PedestrianGeometryRevision revision, Set<PedestrianGeometryRevision.Region> regions) {
        public Proof { regions = Set.copyOf(regions); }
        public boolean matches(Image current) { return current.revision.matches(revision, regions); }
    }
    public record Image(PedestrianGeometryRevision revision) {
        public Proof capture(Set<PedestrianGeometryRevision.Region> regions) {
            return new Proof(revision.restrictedTo(regions), regions);
        }
    }
    private PreparedNavigationGeometry() { }
    private static List<Object> globalInputs(FrontierWorldState state) {
        // Legacy semantic deltas/road or hive topology remain conservative epochs.
        // Routine observations, harvest, mining and stock publications are local.
        return List.of(state.bootstrap(), state.hiveColony().addedOrgans(), state.routeTopology(), state.physicalDeltas());
    }
    private static Optional<Area> area(FrontierWorldState state, Set<PedestrianGeometryRevision.Region> regions) {
        if (regions.isEmpty() || regions.size() > PedestrianGeometryRevision.MAX_REGIONS)
            throw new IllegalArgumentException("prepared navigation requires a bounded nonempty footprint");
        var natural = KnownSpatialGeometry.adoptionInputs(state, regions);
        var sites = KnownSiteGeometry.adoptionInputs(state, regions);
        if (natural.isEmpty() || sites.isEmpty()) return Optional.empty();
        var inputs = new ArrayList<Object>(natural.orElseThrow()); inputs.addAll(sites.orElseThrow());
        return Optional.of(new Area(regions, inputs));
    }
    /** Worker lane only. Publish regional facts under their local source cutoff,
     * so continuous remote observations cannot keep a ready path waiting. */
    public static Image prepare(FrontierWorldState state, Set<PedestrianGeometryRevision.Region> regions) {
        KnownStorageGeometry.prepareAdoption(state);
        var revision = KnownPedestrianRouteKnowledge.forFrontier(state).geometry().regionalRevision().orElseThrow();
        return IMAGES.get(globalInputs(state), area(state, regions).orElseThrow(), () -> new Image(revision.restrictedTo(regions)));
    }
    public static Optional<Image> find(FrontierWorldState state, Set<PedestrianGeometryRevision.Region> regions) {
        return area(state, regions).flatMap(area -> IMAGES.find(globalInputs(state), area));
    }
    public static Proof capture(FrontierWorldState state, Set<PedestrianGeometryRevision.Region> regions) {
        return prepare(state, regions).capture(regions);
    }
}
