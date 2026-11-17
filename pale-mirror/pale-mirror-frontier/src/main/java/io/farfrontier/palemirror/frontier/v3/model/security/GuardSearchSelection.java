package io.farfrontier.palemirror.frontier.v3.model.security;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Last-seen approach/probe policy shared by both security adapters. Only its private cursor is mutable. */
public final class GuardSearchSelection {
    public record Statistics(int sampled, int entrances, int withinEnvelope, int idleExcluded, int candidates, int noPath) { }
    public record Result(Optional<SurfaceAnchor> station, Statistics statistics, int routeEdges) { }
    private final FrontierWorldState geometry;
    private KnownPedestrianRouteKnowledge knowledge;
    private final SurfaceAnchor origin, contact;
    private final SecurityState.Response response;
    private final boolean probe;
    private final int radius;
    private final Set<SurfaceAnchor> excluded = new HashSet<>();
    private final Set<TerrainColumn> columns = new HashSet<>();
    private final PedestrianInteractionStations.Search radial;
    private final ServiceBoundaryComposition.TurnoverPreparation turnover;
    private final Iterator<FacilityTraversalPort> entrances;
    private final PriorityQueue<SurfaceAnchor> doors;
    private final PriorityQueue<SurfaceAnchor> stations;
    private final Set<SurfaceAnchor> considered = new HashSet<>();
    private final Map<SurfaceAnchor, Integer> insertion = new HashMap<>();
    private Iterator<SurfaceAnchor> scanned;
    private SurfaceAnchor checking, candidate;
    private boolean doorsDone, radialDone;
    private Result completed;
    private int sampled, entranceCount, withinEnvelope, idleExcluded, available, noPath;

    public GuardSearchSelection(FrontierWorldState geometry, GuardDuty duty, SecurityState.Response response,
            SecurityState.Contact sighting, List<GuardDuty> roster, KnownPedestrianRouteKnowledge knowledge,
            SurfaceAnchor origin, boolean probe) {
        this.geometry = Objects.requireNonNull(geometry); this.knowledge = Objects.requireNonNull(knowledge);
        this.origin = Objects.requireNonNull(origin); this.response = Objects.requireNonNull(response); this.probe = probe;
        if (!response.duty().equals(duty.id()) || !response.contact().home().equals(duty.home())
                || !response.contact().target().equals(sighting.target()) || !sighting.home().equals(duty.home())
                || roster.stream().anyMatch(other -> !other.home().equals(duty.home())))
            throw new IllegalArgumentException("search requires the exact local assignment and sighting");
        contact = new SurfaceAnchor(sighting.position());
        radius = probe ? geometry.bootstrap().ruleset().security().searchRadius() : GuardResponse.MAX_CONTACT_STATION_DISTANCE;
        roster.stream().filter(other -> !other.id().equals(duty.id())).flatMap(other -> other.mission().stream()).map(GuardMission::station).forEach(excluded::add);
        if (probe) excluded.addAll(duty.mission().orElseThrow().search().orElseThrow().visited());
        radial = new PedestrianInteractionStations.Search(knowledge.geometry(), contact, radius, excluded);
        turnover = new ServiceBoundaryComposition.TurnoverPreparation(geometry);
        entrances = probe ? FrontierWorldStateSupport.settlement(geometry.bootstrap(), duty.home()).structures().stream()
                .flatMap(facility -> BuildingSpatialPlan.of(facility).publicEntrances().stream()).iterator() : Collections.emptyIterator();
        doors = new PriorityQueue<>(Comparator.comparingLong((SurfaceAnchor station) -> SecurityCoverage.distance(station, contact)).thenComparingInt(insertion::get));
        Comparator<SurfaceAnchor> ranking = probe
                ? Comparator.comparingLong((SurfaceAnchor station) -> -SecurityCoverage.distance(station, contact)).thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z)
                : Comparator.comparingLong((SurfaceAnchor station) -> SecurityCoverage.distance(station, contact))
                    .thenComparingInt(knowledge.geometry()::traversalPenalty).thenComparingLong(station -> SecurityCoverage.distance(station, origin));
        stations = new PriorityQueue<>(ranking.thenComparingInt(insertion::get));
        for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) columns.add(new TerrainColumn(contact.x() + dx, contact.z() + dz));
    }
    private void add(PriorityQueue<SurfaceAnchor> queue, SurfaceAnchor station) {
        insertion.computeIfAbsent(station, ignored -> insertion.size()); queue.add(station); available++;
        if (queue == doors) entranceCount++;
    }
    private Result result(Optional<SurfaceAnchor> station, int routeEdges) {
        return new Result(station, new Statistics(sampled, entranceCount, withinEnvelope, idleExcluded, available, noPath), routeEdges);
    }
    public Set<TerrainColumn> columns() { return Set.copyOf(columns); }
    public void rebase(KnownPedestrianRouteKnowledge current) { knowledge = Objects.requireNonNull(current); radial.rebase(current.geometry()); }
    public Optional<Result> advance(PreparationSliceBudget budget) {
        if (completed != null) return Optional.of(completed);
        while (!doorsDone) {
            if (!budget.tryAcquire()) return Optional.empty();
            if (!entrances.hasNext()) { doorsDone = true; break; }
            var port = entrances.next(); var station = port.interiorConnector();
            // Threshold proximity does not authorize a distant/raised actual connector.
            if (SecurityCoverage.distance(port.thresholdSurface(), contact) <= radius && SecurityCoverage.distance(station, contact) <= radius
                    && !excluded.contains(station) && knowledge.clearStation(station) && response.engagement().contains(station)) add(doors, station);
        }
        if (scanned == null) {
            var found = radial.advance(budget);
            if (found.isEmpty()) return Optional.empty();
            scanned = found.orElseThrow().iterator();
        }
        while (!radialDone) {
            if (checking != null) {
                var region = turnover.advance(checking, budget);
                if (region.isEmpty()) return Optional.empty();
                if (region.orElseThrow().point().isEmpty()) add(stations, checking); else idleExcluded++;
                checking = null; continue;
            }
            if (!budget.tryAcquire()) return Optional.empty();
            if (!scanned.hasNext()) { radialDone = true; break; }
            var station = scanned.next(); sampled++;
            if (!response.engagement().contains(station)) continue;
            withinEnvelope++;
            if (!probe) add(stations, station);
            else if (!FacilityPedestrianContacts.of(geometry.bootstrap()).noParking().contains(station.support())) checking = station; else idleExcluded++;
        }
        while (budget.tryAcquire()) {
            if (candidate == null) {
                var next = !doors.isEmpty() ? doors.poll() : stations.poll();
                if (next == null) { completed = result(Optional.empty(), 0); return Optional.of(completed); }
                if (!considered.add(next)) continue;
                candidate = next;
            }
            try {
                if (!knowledge.clearStation(candidate)) { candidate = null; continue; }
                var route = knowledge.plannedBetween(origin, candidate);
                completed = result(Optional.of(candidate), route.size() - 1); return Optional.of(completed);
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                if (unavailable.status() != PedestrianRouteResult.Status.NO_PATH) throw unavailable;
                noPath++; candidate = null;
            }
        }
        return Optional.empty();
    }
}
