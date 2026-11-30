package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Only the current frozen point needs exact geometry. Existing terrain leases supply missing contact columns. */
final class FrontierV3GeographicBodyLanding {
    private record Step(Optional<NavigationContact> contact, Set<PedestrianGeometryRevision.Region> missing) { }
    private ActorColdTravel expected;
    private CompletableFuture<Step> preparing;
    private final Map<PedestrianGeometryRevision.Region, CompletableFuture<FrontierV3NavigationTerrain.Prospect>> surveys = new LinkedHashMap<>();
    private Step result;
    private FrontierWorldState capturedGeometry;
    private UnitNavigationProfile capturedProfile;
    private String diagnostic = "WAITING_GEOGRAPHIC_CONTACT";
    String diagnostic() { return diagnostic; }
    Optional<NavigationContact> read(FrontierV3ResidentEnvironment environment, ActorBodyOwnerState state, Runnable ready) {
        var travel = state.travel().orElseThrow();
        if (!travel.equals(expected)) { clear(); expected = travel; }
        if (preparing != null && preparing.isDone()) { result = preparing.join(); preparing = null; }
        if (result != null && result.contact().isPresent()) {
            var contact = result.contact().orElseThrow();
            var footprint = KnownPedestrianRouteKnowledge.geometryFootprint(List.of(contact.support()), capturedProfile.footprintRadius() + 3);
            if (capturedProfile.equals(state.body().location().navigationProfile())
                    && KnownPedestrianRouteKnowledge.sameGeometryInputs(capturedGeometry, environment.geometry(), footprint)) return result.contact();
            result = null;
        }
        boolean refreshed = surveys.values().stream().anyMatch(CompletableFuture::isDone);
        if (refreshed) {
            for (var future : surveys.values()) if (future.isDone()) future.join();
            surveys.values().removeIf(CompletableFuture::isDone); result = null;
        }
        if (result != null) {
            diagnostic = result.missing().isEmpty() ? "GEOGRAPHIC_CONTACT_BLOCKED" : "WAITING_GEOGRAPHIC_CONTACT_GEOMETRY";
            for (var region : result.missing()) if (!surveys.containsKey(region))
                environment.prospect(region, true).ifPresent(future -> {
                    surveys.put(region, future); future.whenComplete((ignored, failure) -> ready.run());
                });
            if (result.missing().isEmpty()) result = null; // a later geometry publication may clear the contact
            return Optional.empty();
        }
        if (preparing == null) {
            var geometry = environment.geometry(); var profile = state.body().location().navigationProfile();
            capturedGeometry = geometry; capturedProfile = profile;
            var journey = (GeographicJourney) travel.journey(); var point = journey.pointAt(journey.departedAtTick());
            environment.<Step>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.TERRAIN, state.body().owner().subject()),
                    ScheduledExecutionUrgency.ORDINARY, () -> {
                        var ground = KnownPedestrianGround.forFrontier(geometry);
                        int x = (int) Math.floor(point.x()), z = (int) Math.floor(point.z());
                        var missing = new LinkedHashSet<PedestrianGeometryRevision.Region>();
                        if (!ground.supportColumnKnown(x, z)) missing.add(new PedestrianGeometryRevision.Region(x >> 4, z >> 4));
                        var contacts = new ArrayList<NavigationContact>();
                        NavigationCollisionView cells = position -> {
                            var cell = ground.collisionAt(position);
                            if (cell.isEmpty()) missing.add(new PedestrianGeometryRevision.Region(position.x() >> 4, position.z() >> 4));
                            return cell;
                        };
                        for (var support : ground.surfacesAt(x, z)) if (!ground.excluded(support))
                            contacts.addAll(NavigationBodyGeometry.contacts(cells, support, profile, point.x() - x, point.z() - z));
                        var contact = contacts.stream().min(Comparator.comparingDouble(value -> Math.abs(value.feetY() - point.y())));
                        return Optional.of(new Step(contact, Set.copyOf(missing)));
                    }).ifPresent(future -> { preparing = future; future.whenComplete((ignored, failure) -> ready.run()); });
        }
        diagnostic = "PREPARING_GEOGRAPHIC_CONTACT"; return Optional.empty();
    }
    void clear() {
        if (preparing != null) preparing.cancel(false);
        // Survey futures are shared terrain capabilities, not owned by this waiter.
        preparing = null; surveys.clear(); expected = null; result = null; capturedGeometry = null; capturedProfile = null;
    }
}
