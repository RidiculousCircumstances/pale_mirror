package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan;
import java.util.ArrayList;
import java.util.List;

/** Geometry for leaving an occupied declared port, independent of profession, task and home. */
public final class PedestrianLocalDeparture {
    private static final ImmutableInputView<java.util.Map<SurfaceAnchor, List<KnownPedestrianRouteKnowledge.SettlementPassage>>> EXITS =
            new ImmutableInputView<>();
    private PedestrianLocalDeparture() { }

    public static KnownPedestrianRouteKnowledge departure(FrontierWorldState state, SurfaceAnchor start) {
        return departure(state, start, List.of());
    }

    /** Planning and receipt validation share actual exit and declared continuation permissions. */
    public static KnownPedestrianRouteKnowledge departure(FrontierWorldState state, SurfaceAnchor start,
            List<KnownPedestrianRouteKnowledge.SettlementPassage> continuation) {
        var passages = new ArrayList<>(exits(state, start));
        passages.addAll(continuation);
        return journey(state, passages);
    }

    /** An actual body can leave an authored interior floor even when it did
     * not stop at a declared station. Hypothetical origins gain no such access. */
    public static KnownPedestrianRouteKnowledge forResident(FrontierWorldState state, SubjectId resident,
            SurfaceAnchor start, List<KnownPedestrianRouteKnowledge.SettlementPassage> continuation) {
        var passages = new ArrayList<>(exits(state, start));
        var body = state.actorLocations().get(resident);
        var profile = state.humanPopulation().resident(resident);
        if (body != null && profile != null) addInteriorExit(state, profile, body, start, passages);
        passages.addAll(continuation);
        return journey(state, passages).forActor(state, resident);
    }

    /** Actual independent owner facts grant the same interior departure as the legacy read adapter. */
    public static KnownPedestrianRouteKnowledge forOwnedResident(FrontierWorldState geometry, ResidentProfile profile,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts body,
            List<KnownPedestrianRouteKnowledge.SettlementPassage> continuation) {
        if (!profile.id().equals(body.actorId()) || !body.world().equals(geometry.bootstrap().worldId()))
            throw new IllegalArgumentException("resident departure has foreign owner facts");
        var start = body.location().supportingSurface(); var passages = new ArrayList<>(exits(geometry, start));
        addInteriorExit(geometry, profile, body.location(), start, passages); passages.addAll(continuation);
        return journey(geometry, passages).forOwnedActor(body);
    }
    private static void addInteriorExit(FrontierWorldState state, ResidentProfile profile, ActorLocation body, SurfaceAnchor start,
            List<KnownPedestrianRouteKnowledge.SettlementPassage> passages) {
        if (body.condition().status() == ActorLifeStatus.ALIVE
                && body.supportingSurface().equals(start)
                && FacilityPedestrianContacts.of(state.bootstrap()).noParking().contains(start.support())) {
            // Outside routes take only the indexed membership check. For an
            // actual interior floor inspect this resident's bounded home plots.
            passages.addAll(interiorPassages(state, profile.settlementId(), start));
        }
    }

    /** Declaration geometry only; the activity owner supplies its separately admitted origin/destination. */
    public static List<KnownPedestrianRouteKnowledge.SettlementPassage> interiorPassages(FrontierWorldState state, SubjectId homeId, SurfaceAnchor start) {
        var passages = new ArrayList<KnownPedestrianRouteKnowledge.SettlementPassage>();
            var home = FrontierWorldStateSupport.settlement(state.bootstrap(), homeId);
            for (var facility : home.structures()) {
                var definition = facility.definition();
                if (definition.representation() != BuildingDefinition.Representation.AUTHORED
                        || !definition.fabric().contains(facility.placement().local(start.support().offset(0, 1, 0)))
                        || !BuildingSpatialPlan.of(facility).authoredFloors().contains(start)
                        || FrontierTraversalPlan.facilityPorts(facility).isEmpty()) continue;
                passages.add(new KnownPedestrianRouteKnowledge.SettlementPassage(home.id(),
                        new KnownPedestrianRouteKnowledge.Passage(facility, KnownPedestrianRouteKnowledge.Passage.Reach.STATIONS)));
            }
        return List.copyOf(passages);
    }

    private static KnownPedestrianRouteKnowledge journey(FrontierWorldState state,
            List<KnownPedestrianRouteKnowledge.SettlementPassage> passages) {
        var declarations = passages.stream().distinct().toList();
        return declarations.isEmpty() ? KnownPedestrianRouteKnowledge.forFrontier(state)
                : KnownPedestrianRouteKnowledge.forJourney(state, declarations);
    }

    public static boolean publicPosition(FrontierWorldState state, SurfaceAnchor surface) {
        return publicPosition(state, surface, io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER);
    }

    public static boolean publicPosition(FrontierWorldState state, SurfaceAnchor surface,
            io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile profile) {
        return !FacilityPedestrianContacts.of(state.bootstrap()).noParking().contains(surface.support())
                && KnownPedestrianRouteKnowledge.forFrontier(state).forProfile(profile).traversable(List.of(surface));
    }

    /** Exact exterior contacts for the currently occupied building, before geographic transit. */
    public static List<SurfaceAnchor> exteriorTargets(FrontierWorldState state, SubjectId home, SurfaceAnchor start) {
        return exteriorTargets(state, home, start, io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER);
    }

    /** Declared aprons locate an exit; their nominal floor is not the only
     * receiving contact. Current supported public neighbours are alternatives
     * in the same one-to-any query, with its normal unknown-geometry wakeup.
     * This grants neither a private passage nor an unverified walking edge. */
    public static List<SurfaceAnchor> exteriorTargets(FrontierWorldState state, SubjectId home, SurfaceAnchor start,
            io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile profile) {
        if (publicPosition(state, start, profile)) return List.of();
        var passages = new ArrayList<>(exits(state, start)); passages.addAll(interiorPassages(state, home, start));
        var targets = passages.stream().flatMap(value -> FrontierTraversalPlan.facilityPorts(value.passage().facility()).stream())
                .flatMap(port -> port.exteriorApproach().stream()).distinct().toList();
        // Entrance aprons are often no-parking surfaces. That forbids waiting,
        // not continuing outwards from an already reached, supported exterior.
        // Asking to walk to this same point creates endless zero-edge journeys.
        if (targets.contains(start) && journey(state, passages).forProfile(profile).traversable(List.of(start))) return List.of();
        var result = new java.util.LinkedHashSet<>(targets);
        var publicKnowledge = KnownPedestrianRouteKnowledge.forFrontier(state).forProfile(profile);
        var noParking = FacilityPedestrianContacts.of(state.bootstrap()).noParking();
        int radius = profile.footprintRadius() + 2;
        var geometry = publicKnowledge.geometry();
        for (var apron : targets) for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
            int x = apron.x() + dx, z = apron.z() + dz;
            var surfaces = geometry.surfacesAt(x, z);
            for (var candidate : surfaces)
                if (Math.abs((long) candidate.y() - apron.y()) <= Math.max(profile.stepUpBlocks(), profile.dropBlocks()) + 1
                        && !noParking.contains(candidate.support())
                        && (!geometry.clearanceKnown(candidate) || geometry.clearStation(candidate))) result.add(candidate);
            // A partial observation may hide an actual floor from surfacesAt
            // while the column catalogue itself is known. Preserve its exact
            // missing footprint as a query as well as wholly unknown columns.
            for (int dy = -profile.dropBlocks() - 1; dy <= profile.stepUpBlocks() + 1; dy++) {
                var candidate = SurfaceAnchor.at(x, apron.y() + dy, z);
                if (!noParking.contains(candidate.support()) && !geometry.supportExcluded(candidate)
                        && !geometry.missingGeometry(candidate).isEmpty()) result.add(candidate);
            }
            if (surfaces.isEmpty() && !geometry.supportColumnKnown(x, z)) {
                // A seed requests missing facts, never asserts a standing floor.
                // Match the common geographic attachment query's unknown-column convention.
                var seed = geometry.supportAt(x, z);
                result.add(seed == null ? SurfaceAnchor.at(x, 0, z) : seed);
            }
        }
        return List.copyOf(result);
    }

    /** A private-station escape precedes an outdoor approach; it is not an unauthorized re-entry. */
    public static java.util.Optional<List<SurfaceAnchor>> publicContinuation(FrontierWorldState state, List<SurfaceAnchor> route) {
        var start = route.getFirst();
        if (publicPosition(state, start)) return java.util.Optional.of(route);
        for (int index = 0; index < route.size(); index++)
            if (publicPosition(state, route.get(index))) return java.util.Optional.of(route.subList(index, route.size()));
        return java.util.Optional.empty();
    }

    static List<KnownPedestrianRouteKnowledge.SettlementPassage> exits(FrontierWorldState state, SurfaceAnchor start) {
        // Only immutable declarations are indexed. Current collision, custody and
        // traversal permissions remain the journey knowledge's responsibility.
        var structural = EXITS.get(List.of(state.bootstrap()), () -> {
            var indexed = new java.util.LinkedHashMap<SurfaceAnchor, List<KnownPedestrianRouteKnowledge.SettlementPassage>>();
            for (var settlement : state.bootstrap().settlements()) for (var facility : settlement.structures()) {
                var ports = FrontierTraversalPlan.facilityPorts(facility);
                if (ports.isEmpty()) continue;
                var contacts = new java.util.LinkedHashSet<>(FrontierGrayboxPlan.publicAccessSurfaces(facility));
                for (var port : ports) { contacts.addAll(port.ingressSurfaces()); contacts.addAll(port.stations()); }
                var passage = new KnownPedestrianRouteKnowledge.SettlementPassage(settlement.id(),
                        new KnownPedestrianRouteKnowledge.Passage(facility, KnownPedestrianRouteKnowledge.Passage.Reach.STATIONS));
                for (var contact : contacts) indexed.computeIfAbsent(contact, ignored -> new java.util.ArrayList<>()).add(passage);
            }
            indexed.replaceAll((contact, passages) -> List.copyOf(passages));
            return java.util.Map.copyOf(indexed);
        }).getOrDefault(start, List.of());
        var passages = new java.util.ArrayList<>(structural);
        passages.addAll(ShipmentEndpointComposition.departurePassages(state, start));
        return passages.stream().distinct().toList();
    }
}
