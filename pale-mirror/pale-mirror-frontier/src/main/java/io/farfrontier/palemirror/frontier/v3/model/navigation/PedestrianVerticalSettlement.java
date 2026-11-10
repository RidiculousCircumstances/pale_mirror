package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BodyPosition;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyGeometry;
import java.util.Comparator;
import java.util.Optional;

/** Refines an unsupported saved spatial cell to known contact, never route arrival. */
public final class PedestrianVerticalSettlement {
    private PedestrianVerticalSettlement() { }

    /** Geometry candidate only. Native reconstruction must still validate actual physical placement. */
    public static Optional<SurfaceAnchor> candidate(BodyPosition pose, PedestrianRouteGeometry geometry, UnitNavigationProfile profile) {
        var partial = partialContact(pose, geometry, profile);
        if (partial.isPresent()) return partial;
        if (!geometry.bounds().contains(pose.supportingSurface().support())
                || geometry.knowsSupport(pose.supportingSurface())) return Optional.empty();
        // Select the highest known floor, never fall through an obstructed/excluded floor to another one.
        return geometry.surfacesAt(pose.x(), pose.z()).stream()
                .filter(surface -> surface.x() == pose.x() && surface.z() == pose.z()
                        && surface.y() < pose.y() - 1 && pose.y() - 1L - surface.y() <= profile.dropBlocks())
                .max(Comparator.comparingInt(SurfaceAnchor::y));
    }

    /** A partial top inside the retained spatial cell refines its nominal
     * support. Complete known clearance is required even for the candidate. */
    private static Optional<SurfaceAnchor> partialContact(BodyPosition pose, PedestrianRouteGeometry geometry,
                                                         UnitNavigationProfile profile) {
        if (!geometry.bounds().contains(pose.supportingSurface().support()) || profile.stepUpBlocks() < 1
                || geometry.clearStation(pose.supportingSurface())) return Optional.empty();
        var support = SurfaceAnchor.at(pose.x(), pose.y(), pose.z());
        return geometry.knowsSupport(support) && geometry.clearStation(support) && geometry.collisions().filter(view ->
                NavigationBodyGeometry.contacts(view, support, profile, .5, .5).stream()
                        .anyMatch(contact -> contact.feetY() >= pose.y() && contact.feetY() < pose.y() + 1.0D)).isPresent()
                ? Optional.of(support) : Optional.empty();
    }

    /** COLD requires exact known contact and clearance. A real drop also needs its complete sweep. */
    public static Optional<SurfaceAnchor> confirmed(BodyPosition pose, PedestrianRouteGeometry geometry,
                                                   UnitNavigationProfile profile) {
        return candidate(pose, geometry, profile).filter(geometry::clearStation).filter(surface ->
                surface.y() == pose.y() || geometry.collisions().filter(view -> NavigationBodyGeometry.contacts(view, surface, profile, .5, .5)
                        .stream().anyMatch(contact -> NavigationBodyGeometry.canDescend(view, profile,
                                pose.x() + .5, pose.y(), pose.z() + .5, contact))).isPresent());
    }
}
