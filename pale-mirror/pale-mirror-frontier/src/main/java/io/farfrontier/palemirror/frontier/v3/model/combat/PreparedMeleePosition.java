package io.farfrontier.palemirror.frontier.v3.model.combat;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** A completed mechanical choice. Negative results carry their real geometry,
 * spatial claims, tactics and completed navigation reads; publication does no
 * candidate enumeration, ranking or replacement route search. */
public final class PreparedMeleePosition {
    private record Space(SurfaceAnchor station, int width, int height) { }
    private record Inputs(CombatOrder order, Optional<WeaponProfile> weapon, MeleeSector sector,
            Optional<CombatFacing> facing, Set<SurfaceAnchor> rejected, Optional<MeleePosition> ownPosition,
            List<CombatOrder> peers, Set<Space> occupied, PedestrianGeometryRevision geometry,
            ServiceBoundaryComposition.RestrictionInputs restrictions, Map<SurfaceAnchor,Boolean> serviceAccess) {
        static Inputs capture(FrontierWorldState state, CombatOrder order, KnownPedestrianRouteKnowledge knowledge,
                List<CombatOrder> peers, long tick, Set<TerrainColumn> columns, Set<PedestrianGeometryRevision.Region> regions,
                Set<SurfaceAnchor> serviceStations) {
            var combat = state.combat(); var rules = state.bootstrap().ruleset().melee();
            var obstruction = combat.obstructions().get(order.owner());
            var rejected = obstruction != null && obstruction.matches(order, tick, rules) ? Set.copyOf(obstruction.stations()) : Set.<SurfaceAnchor>of();
            var occupied = new HashSet<Space>();
            for (var point : combat.positions().values()) if (!point.execution().equals(order.execution()) && point.active(tick, rules)
                    && point.execution().equals(state.actorExecutions().current(point.execution().activityKind()).get(point.execution().actorId())))
                point.station().filter(station -> regions.contains(PedestrianGeometryRevision.Region.at(station.support())))
                        .ifPresent(station -> occupied.add(new Space(station, point.widthMicros(), point.heightMicros())));
            for (var maneuver : combat.maneuvers().values()) if (maneuver.open() && !maneuver.owner().equals(order.owner())
                    && regions.contains(PedestrianGeometryRevision.Region.at(maneuver.station().support()))) {
                var profile = state.actorLocations().get(maneuver.actor().execution().actorId()).navigationProfile();
                occupied.add(new Space(maneuver.station(), profile.widthMicros(), profile.heightMicros()));
            }
            var activePeers = peers.stream().filter(peer -> peer.method() == CombatMethod.MELEE
                    && peer.party().equals(order.party()) && peer.target().equals(order.target())).filter(peer -> {
                var point = combat.positions().get(peer.owner()); return point != null && point.active(tick, rules);
            }).toList();
            var access=ServiceAccessCoordinator.transientDestinations(state,order.execution().actorId());
            var serviceAccess=new HashMap<SurfaceAnchor,Boolean>();
            for(var station:serviceStations)serviceAccess.put(station,access.test(station));
            return new Inputs(order, MeleePositions.weapon(combat, order), MeleeTactics.sector(combat, order, tick, rules),
                    MeleeRearApproach.facing(combat, order, tick, rules), rejected, Optional.ofNullable(combat.positions().get(order.owner())),
                    activePeers, Set.copyOf(occupied), knowledge.geometry().regionalRevision().orElseThrow().restrictedTo(regions),
                    ServiceBoundaryComposition.restrictionInputs(state, columns),Map.copyOf(serviceAccess));
        }
    }
    private final CombatPositionChoice choice;
    private final Inputs negative;
    private final Set<TerrainColumn> columns;
    private final Set<PedestrianGeometryRevision.Region> regions;
    private final List<PedestrianCalculationMemory.Read> routeReads;
    private final boolean awaitingRoutes;
    private PreparedMeleePosition(CombatPositionChoice choice, Inputs negative, Set<TerrainColumn> columns,
            Set<PedestrianGeometryRevision.Region> regions, List<PedestrianCalculationMemory.Read> routeReads, boolean awaitingRoutes) {
        this.choice = choice; this.negative = negative; this.columns = columns; this.regions = regions; this.routeReads = List.copyOf(routeReads); this.awaitingRoutes = awaitingRoutes;
    }
    public static PreparedMeleePosition prepare(FrontierWorldState state, CombatOrder order, KnownPedestrianRouteKnowledge knowledge,
            List<CombatOrder> peers, long tick) {
        return prepare(state, order, knowledge, peers, tick, Set.of());
    }
    public static PreparedMeleePosition prepare(FrontierWorldState state, CombatOrder order, KnownPedestrianRouteKnowledge knowledge,
            List<CombatOrder> peers, long tick, Set<SurfaceAnchor> failed) {
        if (order.method() != CombatMethod.MELEE) throw new IllegalArgumentException("melee preparation rejects another declared combat method");
        var excluded = Set.copyOf(failed);
        var observed = PedestrianRoutePlanning.observe(() -> MeleePositions.plan(state, order, knowledge, peers, tick, excluded));
        var choice = observed.result();
        if (choice.station().isPresent()) return new PreparedMeleePosition(choice, null, Set.of(), Set.of(), List.of(), false);
        int radius = Math.max(state.bootstrap().ruleset().melee().maximumRadius(), state.bootstrap().ruleset().melee().engagements().outerRadius() + 1);
        var columns = new HashSet<TerrainColumn>(); include(columns, order.targetPosition(), radius);
        order.station().ifPresent(station -> include(columns, station, 0)); include(columns, order.actorPosition(), 0);
        var regions = new HashSet<PedestrianGeometryRevision.Region>();
        // Space claims can overlap a candidate from the neighbouring region.
        // Maximum declared actor width is four blocks; collision tokens already
        // contain the navigating actor's own body-envelope halo.
        for (var column : columns) for (int dx : new int[] { -4, 0, 4 }) for (int dz : new int[] { -4, 0, 4 })
            regions.add(new PedestrianGeometryRevision.Region((column.x() + dx) >> 4, (column.z() + dz) >> 4));
        var readColumns = Set.copyOf(columns); var readRegions = Set.copyOf(regions);
        // Retain the exact bounded service queries. Publication checks their
        // answers against current claims; it never enumerates replacement candidates.
        var serviceStations=new HashSet<SurfaceAnchor>();
        for(var column:columns)serviceStations.addAll(knowledge.geometry().surfacesAt(column.x(),column.z()));
        order.station().ifPresent(serviceStations::add);
        return new PreparedMeleePosition(choice, Inputs.capture(state, order, knowledge, peers, tick, readColumns, readRegions,serviceStations),
                readColumns, readRegions, observed.reads().completedReads(), !observed.requests().isEmpty());
    }
    private static void include(Set<TerrainColumn> columns, SurfaceAnchor center, int radius) {
        for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++)
            columns.add(new TerrainColumn(center.x() + dx, center.z() + dz));
    }
    public CombatPositionChoice choice() { return choice; }
    public boolean awaitingRoutes() { return awaitingRoutes; }
    public boolean acceptsNegative(FrontierWorldState state, CombatOrder order, KnownPedestrianRouteKnowledge knowledge,
            List<CombatOrder> peers, long tick) {
        if (negative == null) throw new IllegalArgumentException("positive choice has no negative preparation proof");
        if (!negative.equals(Inputs.capture(state, order, knowledge, peers, tick, columns, regions,negative.serviceAccess().keySet()))) return false;
        for (var read : routeReads) {
            var query = read.query();
            if (!read.matches(knowledge.routeRequest(query.start(), query.target(), query.extent()))) return false;
        }
        return true;
    }
}
