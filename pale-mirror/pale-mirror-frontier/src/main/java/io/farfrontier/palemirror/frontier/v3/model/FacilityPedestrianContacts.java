package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalBlockSet;

import java.util.*;

/** Read-only contact policy from declared ports, independent of physical block collisions. */
public final class FacilityPedestrianContacts {
    public record View(RegionalBlockSet workstations, RegionalBlockSet noParking) {}

    // One completed immutable product for the same bootstrap on every lane.
    // Per-thread copies made identity-based service caches rebuild on each handoff.
    private static final ImmutableResultView<String, View> VIEWS = new ImmutableResultView<>(4);

    private FacilityPedestrianContacts() {}

    public static View of(FrontierBootstrap bootstrap) {
        return VIEWS.get(List.of(bootstrap), "facility-contacts", () -> compile(bootstrap));
    }

    private static View compile(FrontierBootstrap bootstrap) {
        var stations = new HashSet<BlockPosition>();
        var noParking = new HashSet<BlockPosition>();
        for (var settlement : bootstrap.settlements())
            for (var facility : settlement.structures())
                FrontierTraversalPlan.facilityPort(facility)
                        .ifPresent(
                                port -> {
                                    var publicSurfaces = new HashSet<>(port.exteriorApproach());
                                    publicSurfaces.addAll(port.publicStations());
                                    port.stations()
                                            .forEach(surface -> noParking.add(surface.support()));
                                    publicSurfaces.addAll(
                                            FrontierGrayboxPlan.publicAccessSurfaces(facility));
                                    port.stations().stream()
                                            .filter(surface -> !publicSurfaces.contains(surface))
                                            .forEach(surface -> stations.add(surface.support()));
                                    if (facility.definition().representation()
                                            == io.farfrontier.palemirror.frontier.v3.model.buildings
                                                    .BuildingDefinition.Representation.AUTHORED) {
                                        var layout =
                                                io.farfrontier.palemirror.frontier.v3.model
                                                        .buildings.BuildingSpatialPlan.of(facility);
                                        layout.circulation()
                                                .forEach(
                                                        surface ->
                                                                noParking.add(surface.support()));
                                        layout.definition().passages().values().stream()
                                                .filter(entry -> !entry.publicAccess())
                                                .forEach(
                                                        entry -> {
                                                            var ingress =
                                                                    layout.entrances()
                                                                            .get(entry.id());
                                                            if (ingress != null)
                                                                ingress.ingressSurfaces()
                                                                        .subList(
                                                                                1,
                                                                                ingress.ingressSurfaces()
                                                                                        .size())
                                                                        .forEach(
                                                                                surface ->
                                                                                        stations
                                                                                                .add(
                                                                                                        surface
                                                                                                                .support()));
                                                        });
                                    }
                                    // Facility interiors are transit/work space, not fallback idle
                                    // parking.
                                    SettlementStructureFootprint.supportSurfaces(facility).stream()
                                            .filter(surface -> !publicSurfaces.contains(surface))
                                            .forEach(surface -> noParking.add(surface.support()));
                                });
        noParking.addAll(stations);
        return new View(RegionalBlockSet.copyOf(stations), RegionalBlockSet.copyOf(noParking));
    }
}
