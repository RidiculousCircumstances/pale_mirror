package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** The onward route a loaded resident will need, described before anyone starts walking it. */
public final class OnwardApproach {
    private OnwardApproach() { }

    public static PedestrianRouteRequest request(SubjectId home, KnownPedestrianRouteKnowledge knowledge, SurfaceAnchor pickup, SurfaceAnchor receiver) {
        return knowledge.localPlaceRequest(home, pickup, List.of(receiver), PedestrianRouteExtent.ACTIVITY_SEGMENT);
    }

    public static List<KnownPedestrianRouteKnowledge.SettlementPassage> passages(FrontierWorldState geometry, ShipmentEndpoint endpoint) {
        if (endpoint instanceof ShipmentEndpoint.ProductionPort port)
            return PedestrianLocalDeparture.interiorPassages(geometry, port.settlementId(), port.spec().workerStation());
        return ShipmentEndpointComposition.passages(geometry, endpoint);
    }

    /** Every contact the admitted receiver accepts. The courier's nominated destination is only one of them. */
    public static List<SurfaceAnchor> contacts(LogisticsJob job, Optional<ResourceStorageAccess> storage, UnitNavigationProfile profile) {
        var contacts = job.cargo() instanceof LogisticsJob.Materials material
                ? contacts(material.trip().place(), storage, profile) : List.<SurfaceAnchor>of();
        return contacts.isEmpty() ? List.of(job.cargo().destination()) : contacts;
    }

    /** Every standing place from which this container order can be carried out. */
    public static List<SurfaceAnchor> contacts(ActorContainerItemOrder order, Optional<ResourceStorageAccess> storage, UnitNavigationProfile profile) {
        if (order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation station)
            return ProductionInteractionStations.potential(station.spec(), profile);
        return storage.map(access -> StorageInteractionStations.potential(access.surface(), access.station())).orElse(List.of());
    }

    /** Current physical storage surface and its declared contact. */
    public record ResourceStorageAccess(BlockPosition surface, SurfaceAnchor station) { }

    /** A proved onward leg together with the geometry it relied on. */
    public record Reached(SurfaceAnchor contact, List<SurfaceAnchor> route, Set<PedestrianGeometryRevision.Region> footprint) { }

    /** A loaded resident needs only its next segment. A detached journey asks for the complete proof.
     * Empty means no contact can be stood on; an unfinished or closed search keeps its {@link KnownPedestrianNavigation.RouteUnavailable}. */
    public static Optional<Reached> search(SubjectId home, KnownPedestrianRouteKnowledge knowledge, SurfaceAnchor source,
            List<SurfaceAnchor> receivers, UnitNavigationProfile profile, PedestrianRouteExtent extent) {
        var targets = receivers;
        if (targets.size() > 1) {
            var geometry = knowledge.geometry();
            targets = targets.stream().filter(point -> !geometry.clearanceKnown(point)
                    || knowledge.surfacesAt(point.x(), point.z()).contains(point) && knowledge.clearStation(point)).toList();
            if (targets.isEmpty()) return Optional.empty();
        }
        var route = KnownPedestrianNavigation.approach(knowledge.localPlaceRequest(home, source, targets, extent));
        var selected = route.destination().orElseThrow();
        int margin = profile.footprintRadius() + 3;
        var footprint = new HashSet<>(KnownPedestrianRouteKnowledge.geometryFootprint(route.route(), margin));
        footprint.addAll(KnownPedestrianRouteKnowledge.geometryFootprint(List.of(selected), margin));
        return Optional.of(new Reached(selected, route.route(), Set.copyOf(footprint)));
    }

    public static KnownPedestrianRouteKnowledge knowledge(FrontierWorldState geometry,
            List<KnownPedestrianRouteKnowledge.SettlementPassage> passages, UnitNavigationProfile profile) {
        return (passages.isEmpty() ? KnownPedestrianRouteKnowledge.forFrontier(geometry)
                : KnownPedestrianRouteKnowledge.forJourney(geometry, passages)).forProfile(profile);
    }
}
