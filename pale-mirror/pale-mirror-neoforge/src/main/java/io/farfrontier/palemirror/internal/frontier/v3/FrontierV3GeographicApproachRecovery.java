package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Resolve only the unconfirmed end of a coarse journey. Real HOT poses are
 * not relocated, and the existing addressed local planner owns every path. */
final class FrontierV3GeographicApproachRecovery {
    record Approach(double entryWork, NavigationContact entry, List<SurfaceAnchor> path, PassageRefinementArea area) { }
    private record Answer(Optional<Approach> approach, Set<PedestrianGeometryRevision.Region> missing, Set<BlockPosition> missingCells, String status) { }
    private static final class Cursor {
        final ActorColdTravel expected;
        FrontierWorldState geometry;
        final NavigationContact departure;
        final Set<PedestrianGeometryRevision.Region> regions;
        Object revision;
        PreparedNavigationGeometry.Proof proof;
        Answer retained;
        final UnitNavigationProfile profile;
        final PedestrianPreparationWaitIndex.Key key;
        final Set<PedestrianGeometryRevision.Region> missing = new LinkedHashSet<>();
        final Set<BlockPosition> missingCells = new LinkedHashSet<>();
        KnownPedestrianRouteKnowledge knowledge;
        NavigationContact entry;
        double entryWork;
        int backward = 1;
        Cursor(ActorBodyOwnerState state, FrontierWorldState geometry) {
            expected = state.travel().orElseThrow(); this.geometry = geometry; profile = state.body().location().navigationProfile();
            departure = state.body().location().contact();
            var point = ((GeographicJourney) expected.journey()).pointAt(expected.journey().departedAtTick());
            // Covers 64 incoming + 24 outgoing work, local detour and body halo.
            int halo = 96 + profile.footprintRadius();
            var covered = new LinkedHashSet<PedestrianGeometryRevision.Region>();
            for (int x = ((int) Math.floor(point.x()) - halo) >> 4; x <= ((int) Math.floor(point.x()) + halo) >> 4; x++)
                for (int z = ((int) Math.floor(point.z()) - halo) >> 4; z <= ((int) Math.floor(point.z()) + halo) >> 4; z++)
                    covered.add(new PedestrianGeometryRevision.Region(x, z));
            regions = Set.copyOf(covered);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.BODY, state.body().owner().subject()),
                    new CommandId("executor:geographic-approach/" + state.body().owner().subject().value().replace(':', '/') + "/" + state.sequence()));
        }
        Optional<Answer> advance(FrontierWorldState current) {
            proof = PreparedNavigationGeometry.capture(current, regions);
            var latest = KnownPedestrianRouteKnowledge.forFrontier(current).forProfile(profile);
            var stamp = latest.stationRevision(regions);
            if (revision != null && !revision.equals(stamp)) {
                entry = null; backward = 1; missing.clear(); missingCells.clear(); retained = null;
            }
            revision = stamp; geometry = current; knowledge = latest;
            if (retained != null) return Optional.of(retained);
            var answer = search();
            answer.ifPresent(value -> retained = value);
            return answer;
        }
        Optional<Answer> search() {
            var journey = (GeographicJourney) expected.journey(); var corridor = journey.trajectory().corridor();
            if (knowledge == null) knowledge = KnownPedestrianRouteKnowledge.forFrontier(geometry).forProfile(profile);
            var ground = KnownPedestrianGround.forFrontier(geometry);
            NavigationCollisionView cells = position -> {
                var value = ground.collisionAt(position);
                if (value.isEmpty()) { missing.add(PedestrianGeometryRevision.Region.at(position)); missingCells.add(position); }
                return value;
            };
            var allowance = PreparationSliceBudget.bounded(4);
            while (entry == null && backward * 2 <= ActorBodyOwnerEvent.GeographicApproached.MAX_BACKTRACK_WORK
                    && journey.trajectory().checkpointWork() > 0 && allowance.tryAcquire()) {
                entryWork = Math.max(0, journey.trajectory().checkpointWork() - backward++ * 2);
                var point = corridor.pointAt(entryWork);
                var contacts = NavigationBodyGeometry.surfaceContactsAt(cells, (x, z) -> {
                    if (!ground.supportColumnKnown(x, z)) missing.add(new PedestrianGeometryRevision.Region(x >> 4, z >> 4));
                    return ground.surfacesAt(x, z).stream().filter(at -> !ground.excluded(at)).toList();
                }, profile, point.x(), point.z(), point.y());
                if (entryWork == 0) {
                    // The departure is a real saved pose, possibly inside a cave.
                    // Never replace it with an unrelated outdoor level at the same x/z.
                    contacts = NavigationBodyGeometry.contactsAt(cells, ground::surfacesAt, profile, point.x(), point.z()).stream()
                            .filter(contact -> Math.abs(contact.feetY() - departure.feetY()) < 1e-7
                                    && Math.abs(contact.x() - departure.x()) < 1e-7 && Math.abs(contact.z() - departure.z()) < 1e-7).toList();
                }
                entry = contacts.stream().min(Comparator.comparingDouble(contact -> Math.abs(contact.feetY() - point.y()))).orElse(null);
                if (entryWork == 0 && entry == null) backward = 33;
            }
            if (entry == null) {
                if (backward <= 32 && journey.trajectory().checkpointWork() > 0) return Optional.empty();
                return Optional.of(new Answer(Optional.empty(), Set.copyOf(missing), Set.copyOf(missingCells), "LANDING_UNAVAILABLE:NO_SURFACE_ENTRY"));
            }
            var forward = corridor.pointAt(Math.min(corridor.totalCost(), journey.trajectory().checkpointWork() + 24));
            var from = new TravelCorridor.Point(entry.x(), entry.feetY(), entry.z());
            int x = (int) Math.floor(Math.min(from.x(), forward.x())) - 8, z = (int) Math.floor(Math.min(from.z(), forward.z())) - 8;
            int width = (int) Math.ceil(Math.max(from.x(), forward.x())) - x + 9;
            int depth = (int) Math.ceil(Math.max(from.z(), forward.z())) - z + 9;
            var area = new PassageRefinementArea(corridor.geography(), new WorldBounds(x, z, width, depth), profile,
                    entry.support(), SurfaceAnchor.at((int) Math.floor(forward.x()), (int) Math.floor(forward.y()) - 1, (int) Math.floor(forward.z())), journey.departedAtTick());
            try {
                var local = knowledge.routeToAnyRequest(entry.support(), List.of(entry.support())).geometry();
                List<SurfaceAnchor> path;
                try { path = GeographicRouteRefinement.toward(local, entry.support(), forward); }
                catch (KnownPedestrianNavigation.RouteUnavailable refused) {
                    if (refused.awaitable()) throw refused;
                    var segment = new TravelCorridor(corridor.geography(), List.of(from, forward), List.of(Math.max(1e-6, from.distance(forward))));
                    path = GeographicRouteRefinement.prepare(Set.of(area), local, entry.support(), segment).local();
                }
                if (path.size() > 1) return Optional.of(new Answer(Optional.of(new Approach(entryWork, entry,
                        List.copyOf(path.subList(0, Math.min(128, path.size()))), area)), Set.of(), Set.of(), "READY"));
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                if (unavailable.awaitable()) return Optional.empty();
                for (int cx = x >> 4; cx <= (x + width - 1) >> 4; cx++) for (int cz = z >> 4; cz <= (z + depth - 1) >> 4; cz++)
                    if (!ground.supportColumnKnown(cx * 16 + 8, cz * 16 + 8)) missing.add(new PedestrianGeometryRevision.Region(cx, cz));
            }
            entry = null;
            return Optional.empty(); // next bounded incoming contact; never restart the cursor
        }
    }
    private Cursor cursor;
    private CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Answer>>> future;
    private boolean waiting;
    private Answer result;
    private final Map<PedestrianGeometryRevision.Region, CompletableFuture<FrontierV3NavigationTerrain.Prospect>> surveys = new LinkedHashMap<>();
    private String status = "PREPARING";
    String diagnostic() { return status; }

    Optional<Approach> read(FrontierV3ResidentEnvironment environment, ScheduledExecutionOwner settlement, ActorBodyOwnerState state, Runnable ready) {
        var geometry = environment.geometry();
        if (cursor != null) {
            if (!cursor.expected.equals(state.travel().orElseThrow()) || !cursor.profile.equals(state.body().location().navigationProfile())) clear();
        }
        if (cursor == null) cursor = new Cursor(state, geometry);
        if (!surveys.isEmpty()) {
            for (var survey : surveys.values()) if (survey.isDone()) survey.join();
            surveys.values().removeIf(CompletableFuture::isDone);
            if (!surveys.isEmpty()) return Optional.empty();
            clear(); cursor = new Cursor(state, geometry);
        }
        if (result != null && PreparedNavigationGeometry.find(geometry, cursor.regions)
                .filter(cursor.proof::matches).isEmpty()) result = null;
        if (result != null) {
            if (result.approach().isPresent()) return result.approach();
            for (var region : result.missing()) environment.geometry(region, result.missingCells().stream()
                    .filter(point -> PedestrianGeometryRevision.Region.at(point).equals(region)).collect(java.util.stream.Collectors.toSet())).ifPresent(value -> {
                surveys.put(region, value); value.whenComplete((ignored, failure) -> ready.run());
            });
            status = result.status(); return Optional.empty();
        }
        if (waiting && !FrontierV3ResidentNavigation.nativeReady(cursor.key)) return Optional.empty();
        waiting = false;
        if (future != null) {
            if (!future.isDone()) return Optional.empty();
            var step = future.join(); future = null;
            if (step.observation().result().isEmpty()) waiting = FrontierV3ResidentNavigation.awaitNative(cursor.key, step, ready);
            else { result = step.observation().result().orElseThrow(); status = result.status(); ready.run(); return Optional.empty(); }
            return Optional.empty();
        }
        var selected = cursor;
        FrontierV3ResidentNavigation.prepareAssignedRouteRead(settlement, selected.key, ScheduledExecutionUrgency.ORDINARY, () -> selected.advance(geometry))
                .ifPresent(value -> { future = value; value.whenComplete((ignored, failure) -> ready.run()); });
        return Optional.empty();
    }
    void clear() {
        if (future != null) future.cancel(false);
        if (cursor != null) FrontierV3ResidentNavigation.releaseNative(cursor.key);
        cursor = null; future = null; waiting = false; result = null; surveys.clear(); status = "PREPARING";
    }
}
