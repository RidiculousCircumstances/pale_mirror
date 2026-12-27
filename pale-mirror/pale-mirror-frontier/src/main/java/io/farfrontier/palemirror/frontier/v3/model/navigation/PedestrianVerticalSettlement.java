package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.ActorLocation;
import io.farfrontier.palemirror.frontier.v3.model.BodyPosition;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyGeometry;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact;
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
                        && surface.y() < pose.y() - 1 && pose.y() - 1L - surface.y() <= NavigationBodyGeometry.HARMLESS_FALL_BLOCKS)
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

    /** A retired physical contact may be superseded only by known geometry.
     * Preserve exact sub-cell contact while it still fits the current terrain. */
    public static Optional<SurfaceAnchor> confirmed(ActorLocation location, PedestrianRouteGeometry geometry) {
        if(location.coldTransitPoint().isPresent()||location.departurePose().filter(pose->!pose.supported()).isPresent())return Optional.empty();
        var result = confirmed(location.body(), geometry, location.navigationProfile());
        if (location.departurePose().isEmpty() && location.coldContact().isEmpty()) return result;
        var contact = location.contact();
        return result.filter(ignored -> geometry.clearanceKnown(contact.support()) && geometry.collisions().filter(view ->
                NavigationBodyGeometry.contacts(view, contact.support(), location.navigationProfile(),
                        contact.x() - contact.support().x(), contact.z() - contact.support().z()).stream()
                        .noneMatch(current -> Math.abs(current.feetY() - contact.feetY()) < 0.00001)).isPresent());
    }
    /** An actual unsupported pose comes down where its own footprint first meets a floor.
     * Water cannot become a floor and no fractional position is recentered. */
    public static Optional<NavigationContact> spatialContact(ActorLocation location, PedestrianRouteGeometry geometry) {
        var at = location.point(); var profile = location.navigationProfile();
        return geometry.collisions().flatMap(view -> {
            var unknown = new java.util.concurrent.atomic.AtomicBoolean();
            NavigationCollisionView observed = position -> { var cell = view.cell(position); if (cell.isEmpty()) unknown.set(true); return cell; };
            var below = landing(observed, geometry, profile, at.x(), at.y(), at.z());
            return below.isPresent() || unknown.get() ? below : steppedOff(view, geometry, profile, at.x(), at.y(), at.z());
        });
    }

    /** Somebody left on furniture or under a low ceiling has no floor of their own to come down to. They step off onto the
     * nearest free place beside them, at most a step up or down. A wall fills the neighbouring column, so none is crossed. */
    private static Optional<NavigationContact> steppedOff(NavigationCollisionView view, PedestrianRouteGeometry geometry,
                                                          UnitNavigationProfile profile, double x, double feetY, double z) {
        var beside = new java.util.ArrayList<NavigationContact>(); int cx = (int) Math.floor(x), cz = (int) Math.floor(z);
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (var support : geometry.surfacesAt(cx + dx, cz + dz))
            if (geometry.bounds().contains(support.support()) && geometry.knowsSupport(support) && !geometry.supportExcluded(support) && geometry.clearStation(support))
                beside.addAll(NavigationBodyGeometry.contacts(view, support, profile, .5, .5));
        return beside.stream().filter(contact -> Math.abs(contact.feetY() - feetY) <= profile.stepUpBlocks())
                .min(Comparator.<NavigationContact>comparingDouble(contact -> Math.hypot(contact.x() - x, contact.z() - z))
                        .thenComparingDouble(contact -> Math.abs(contact.feetY() - feetY))
                        .thenComparingInt(contact -> contact.support().x()).thenComparingInt(contact -> contact.support().z()));
    }

    /** The one rule for a body whose support is gone: keep its horizontal pose and take the highest known
     * contact under its footprint that it already touches or that gravity reaches. The support may belong to a
     * neighbouring column, exactly as for a body standing at an edge. */
    static Optional<NavigationContact> landing(NavigationCollisionView view, PedestrianRouteGeometry geometry,
                                               UnitNavigationProfile profile, double x, double feetY, double z) {
        return NavigationBodyGeometry.contactsAt(view, geometry::surfacesAt, profile, x, z).stream()
                .filter(contact -> geometry.bounds().contains(contact.support().support()) && geometry.knowsSupport(contact.support())
                        && !geometry.supportExcluded(contact.support()))
                .filter(contact -> Math.abs(contact.feetY() - feetY) <= 1e-7
                        || NavigationBodyGeometry.canDescend(view, profile, x, feetY, z, contact))
                .max(Comparator.comparingDouble(NavigationContact::feetY));
    }
}
