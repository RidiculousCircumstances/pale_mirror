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
    private record Step(Optional<NavigationContact> contact, Set<PedestrianGeometryRevision.Region> missing,
            Set<BlockPosition> missingCells, Map<String, Object> facts, Object revision, PreparedNavigationGeometry.Proof proof) { }
    private ActorColdTravel expected;
    private CompletableFuture<Step> preparing;
    private final Map<PedestrianGeometryRevision.Region, CompletableFuture<FrontierV3NavigationTerrain.Prospect>> surveys = new LinkedHashMap<>();
    private Step result;
    private boolean currentResult;
    private UnitNavigationProfile capturedProfile;
    private String diagnostic = "WAITING_GEOGRAPHIC_CONTACT";
    private Map<String, Object> facts = Map.of();
    String diagnostic() { return diagnostic; }
    Map<String, Object> details() { return facts; }
    /** No usable positive contact is enough to prepare another positive entry.
     * It does not prove that unknown parts of this column are impassable. */
    boolean unresolved() { return currentResult && result != null && result.contact().isEmpty(); }
    Optional<NavigationContact> read(FrontierV3ResidentEnvironment environment, ScheduledExecutionOwner settlement, ActorBodyOwnerState state, Runnable ready) {
        currentResult = false;
        var travel = state.travel().orElseThrow();
        if (!travel.equals(expected)) { clear(); expected = travel; }
        boolean completed = preparing != null && preparing.isDone();
        if (completed) { result = preparing.join(); facts = result.facts(); preparing = null; }
        if (result != null) {
            if (!capturedProfile.equals(state.body().location().navigationProfile())) result = null;
            else currentResult = PreparedNavigationGeometry.find(environment.geometry(), result.proof().regions()).filter(result.proof()::matches).isPresent();
            if (currentResult && result.contact().isPresent()) return result.contact();
        }
        boolean refreshed = surveys.values().stream().anyMatch(CompletableFuture::isDone);
        if (refreshed) {
            for (var future : surveys.values()) if (future.isDone()) future.join();
            surveys.values().removeIf(CompletableFuture::isDone); result = null;
        }
        if (result != null && currentResult) {
            diagnostic = result.missing().isEmpty() ? "GEOGRAPHIC_CONTACT_BLOCKED" : "WAITING_GEOGRAPHIC_CONTACT_GEOMETRY";
            for (var region : result.missing()) if (!surveys.containsKey(region))
                environment.geometry(region, result.missingCells().stream().filter(point -> PedestrianGeometryRevision.Region.at(point).equals(region))
                        .collect(java.util.stream.Collectors.toSet())).ifPresent(future -> {
                    surveys.put(region, future); future.whenComplete((ignored, failure) -> ready.run());
                });
            return Optional.empty();
        }
        if (preparing == null) {
            var geometry = environment.geometry(); var profile = state.body().location().navigationProfile();
            var prior = result;
            capturedProfile = profile;
            var journey = (GeographicJourney) travel.journey(); var point = journey.pointAt(journey.departedAtTick());
            environment.<Step>prepareAssignedSlices(settlement, FrontierV3ResidentEnvironment.actionCommand("geographic-landing", travel.grant().execution()),
                    ScheduledExecutionUrgency.ORDINARY, () -> {
                        var footprint = KnownPedestrianRouteKnowledge.geometryFootprint(List.of(SurfaceAnchor.at(
                                (int) Math.floor(point.x()), (int) Math.floor(point.y()) - 1, (int) Math.floor(point.z()))), profile.footprintRadius() + 3);
                        var proof = PreparedNavigationGeometry.capture(geometry, footprint);
                        var revision = KnownPedestrianRouteKnowledge.forFrontier(geometry).forProfile(profile).stationRevision(footprint);
                        if (prior != null && prior.revision().equals(revision)) return Optional.of(prior);
                        var ground = KnownPedestrianGround.forFrontier(geometry);
                        var missing = new LinkedHashSet<PedestrianGeometryRevision.Region>();
                        var missingCells = new LinkedHashSet<BlockPosition>();
                        var columns = new ArrayList<Map<String, Object>>();
                        NavigationCollisionView cells = position -> {
                            var cell = ground.collisionAt(position);
                            if (cell.isEmpty()) { missing.add(PedestrianGeometryRevision.Region.at(position)); missingCells.add(position); }
                            return cell;
                        };
                        java.util.function.BiFunction<Integer, Integer, List<SurfaceAnchor>> candidates = (x, z) -> {
                            if (!ground.supportColumnKnown(x, z)) missing.add(new PedestrianGeometryRevision.Region(x >> 4, z >> 4));
                            var supports = ground.surfacesAt(x, z).stream().filter(support -> !ground.excluded(support)).toList();
                            columns.add(Map.of("x", x, "z", z, "known", ground.supportColumnKnown(x, z),
                                    "supportHeights", supports.stream().sorted(Comparator.comparingDouble(support -> Math.abs(support.y() + 1 - point.y())))
                                            .map(SurfaceAnchor::y).limit(12).toList()));
                            return supports;
                        };
                        var previous = state.body().location().contact();
                        boolean physical = Math.abs(point.x() - previous.x()) < 1e-7 && Math.abs(point.y() - previous.feetY()) < 1e-7
                                && Math.abs(point.z() - previous.z()) < 1e-7;
                        var contacts = physical ? NavigationBodyGeometry.contactsAt(cells, candidates, profile, point.x(), point.z())
                                : NavigationBodyGeometry.surfaceContactsAt(cells, candidates, profile, point.x(), point.z(), point.y());
                        var contact = contacts.stream().min(Comparator.comparingDouble(value -> Math.abs(value.feetY() - point.y())));
                        var pointCell = ground.collisionAt(new BlockPosition((int) Math.floor(point.x()), (int) Math.floor(point.y()), (int) Math.floor(point.z())))
                                .map(cell -> Map.<String, Object>of("dry", cell.dry(), "supportSafe", cell.supportSafe(), "boxes", cell.shape().boxes().size(),
                                        "block", cell.observedState().map(Object::toString).orElse("unlabelled"))).orElse(Map.of());
                        return Optional.of(new Step(contact, Set.copyOf(missing), Set.copyOf(missingCells), Map.of("point", point, "profile", profile,
                                "missingCollisionCells", missingCells.size(), "missingColumns", missing.size(),
                                "footprintColumns", List.copyOf(columns), "candidateContacts", contacts.size(), "pointCell", pointCell), revision, proof));
                    }).ifPresent(future -> { preparing = future; future.whenComplete((ignored, failure) -> ready.run()); });
        }
        diagnostic = "PREPARING_GEOGRAPHIC_CONTACT"; return Optional.empty();
    }
    void clear() {
        if (preparing != null) preparing.cancel(false);
        // Survey futures are shared terrain capabilities, not owned by this waiter.
        currentResult = false; preparing = null; surveys.clear(); expected = null; result = null; capturedProfile = null; facts = Map.of();
    }
}
