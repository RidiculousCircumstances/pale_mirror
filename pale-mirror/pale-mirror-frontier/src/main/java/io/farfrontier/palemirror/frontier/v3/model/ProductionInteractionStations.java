package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.util.Comparator;
import java.util.List;

/** Inventory contact is distinct from operating a machine. These are only
 * bounded reach candidates; actual support, clearance and routes remain required. */
public final class ProductionInteractionStations {
    private ProductionInteractionStations() { }

    public static BlockPosition container(ProductionStationSpec station) {
        return station.socketSurface().support().offset(0, 1, 0);
    }

    public static boolean permits(ProductionStationSpec station, SurfaceAnchor contact) {
        return station.workerStation().equals(contact)
                || BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(contact, container(station));
    }

    public static List<SurfaceAnchor> potential(ProductionStationSpec station, UnitNavigationProfile visitor) {
        var worker = station.workerStation(); var socket = station.socketSurface();
        // Registered resident operators use the native villager envelope. Keep
        // the visitor's actual declared width, including larger cargo carriers.
        long combinedWidth = (long) visitor.widthMicros() + UnitNavigationProfile.VILLAGER.widthMicros();
        return StorageInteractionStations.potential(container(station)).stream()
                .filter(point -> point.x() != socket.x() || point.z() != socket.z())
                .filter(point -> 2_000_000L * Math.abs((long) point.x() - worker.x()) >= combinedWidth
                        || 2_000_000L * Math.abs((long) point.z() - worker.z()) >= combinedWidth)
                .sorted(Comparator.comparingLong(point -> Math.abs((long) point.y() - worker.y())))
                .toList();
    }
}
