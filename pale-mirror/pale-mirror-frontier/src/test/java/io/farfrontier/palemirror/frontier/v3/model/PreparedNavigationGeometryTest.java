package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PreparedNavigationGeometryTest {
    @Test void remotePublicationKeepsThePathButLocalObstructionAndUnknownInvalidateIt() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:prepared-path"), 91L));
        var start = DeclaredRouteFixtures.openStreet(state, state.bootstrap().settlements().getFirst());
        var path = List.of(start);
        var proof = PreparedNavigationGeometry.capture(state, KnownPedestrianRouteKnowledge.geometryFootprint(path, 4));
        assertTrue(PedestrianPathValidation.supportsRoute(KnownPedestrianRouteKnowledge.forFrontier(state).geometry(), path));
        var remote = new NavigationGeometryObserved(state.navigationGeometry().revision(), Map.of(
                new BlockPosition(start.x() + 256, start.y() + 1, start.z()), NavigationObservation.known(NavigationCell.SOLID)))
                .apply(state, NavigationGeometryObserved.OWNER);
        assertTrue(proof.matches(PreparedNavigationGeometry.find(remote, proof.regions()).orElseThrow()),
                "even before remote image preparation, a ready local route must remain adoptable");
        assertTrue(proof.matches(PreparedNavigationGeometry.prepare(remote, proof.regions())), "a remote obstruction must not discard the ready local route");
        for (int i = 1; i <= 16; i++) {
            remote = new NavigationGeometryObserved(remote.navigationGeometry().revision(), Map.of(
                    new BlockPosition(start.x() + 256 + i, start.y() + 1, start.z()), NavigationObservation.known(NavigationCell.SOLID)))
                    .apply(remote, NavigationGeometryObserved.OWNER);
            assertTrue(proof.matches(PreparedNavigationGeometry.find(remote, proof.regions()).orElseThrow()),
                    "continuous remote publications must not require global quiescence before departure");
        }
        var blocked = new NavigationGeometryObserved(remote.navigationGeometry().revision(), Map.of(
                start.support().offset(0, 1, 0), NavigationObservation.known(NavigationCell.SOLID)))
                .apply(remote, NavigationGeometryObserved.OWNER);
        assertTrue(PreparedNavigationGeometry.find(blocked, proof.regions()).isEmpty(), "native peek cannot synchronously calculate new local facts");
        assertTrue(PreparedNavigationGeometry.find(blocked, proof.regions()).isEmpty(), "a missed peek cannot manufacture a completed image");
        assertFalse(proof.matches(PreparedNavigationGeometry.prepare(blocked, proof.regions())));
        assertFalse(PedestrianPathValidation.supportsRoute(KnownPedestrianRouteKnowledge.forFrontier(blocked).geometry(), path));
        var unknown = new NavigationGeometryObserved(remote.navigationGeometry().revision(), Map.of(
                start.support().offset(0, 1, 0), NavigationObservation.unavailable(NavigationObservation.Kind.NOT_OBSERVED)))
                .apply(remote, NavigationGeometryObserved.OWNER);
        assertFalse(proof.matches(PreparedNavigationGeometry.prepare(unknown, proof.regions())), "unavailable local collision facts cannot adopt an old positive path");
    }

    @Test void cropPublicationDoesNotWaitForOrCancelPhysicalNavigation() throws Exception {
        var state = ResourceSiteHarvestProcessTest.ready(ResourceSiteHarvestProcessTest.initial());
        var site = state.resourceSite(new SubjectId("site:1-wheat-field"));
        var cycle = state.resourceSites().cycle(site.id());
        var cell = cycle.layout().cells().getFirst();
        var start = DeclaredRouteFixtures.openStreet(state, state.bootstrap().settlements().getFirst());
        var proof = PreparedNavigationGeometry.capture(state, KnownPedestrianRouteKnowledge.geometryFootprint(List.of(start), 4));
        var changed = state.withResourceSites(state.resourceSites().replace(state.resourceSites().site(site.id()), cycle.cropObstructed(cell.id())));
        assertTrue(proof.matches(PreparedNavigationGeometry.find(changed, proof.regions()).orElseThrow()),
                "field task overlays retain their own checks; metadata alone is not a physical obstruction");
    }
}
