package io.farfrontier.palemirror.frontier.v3.model.combat;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** A completed mechanical choice. Negative results carry their real geometry,
 * spatial claims, tactics and completed navigation reads; publication does no
 * candidate enumeration, ranking or replacement route search. */
public final class PreparedCombatPosition {
    private record Space(SurfaceAnchor station, int width, int height) { }
    private record Inputs(CombatOrder order, Optional<WeaponProfile> weapon, Optional<MeleeSector> sector,
            Optional<CombatFacing> facing, Set<SurfaceAnchor> rejected, Optional<MeleePosition> ownPosition,
            List<CombatOrder> peers, Set<Space> occupied, PedestrianGeometryRevision geometry,
            ServiceBoundaryComposition.RestrictionInputs restrictions, Map<SurfaceAnchor,Boolean> serviceAccess,
            Optional<RangedFollowup> relocation, boolean holding) {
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
            boolean melee=order.method()==CombatMethod.MELEE;
            var activePeers = peers.stream().filter(peer -> (!melee || peer.method()==CombatMethod.MELEE)
                    && peer.party().equals(order.party()) && peer.target().equals(order.target())).filter(peer -> {
                if(!melee)return true;
                var point = combat.positions().get(peer.owner()); return point != null && point.active(tick, rules);
            }).toList();
            var access=ServiceAccessCoordinator.transientDestinations(state,order.execution().actorId());
            var serviceAccess=new HashMap<SurfaceAnchor,Boolean>();
            for(var station:serviceStations)serviceAccess.put(station,access.test(station));
            return new Inputs(order, MeleePositions.weapon(combat, order), melee?Optional.of(MeleeTactics.sector(combat, order, tick, rules)):Optional.empty(),
                    melee?MeleeRearApproach.facing(combat, order, tick, rules):Optional.empty(), rejected, Optional.ofNullable(combat.positions().get(order.owner())),
                    activePeers, Set.copyOf(occupied), knowledge.geometry().regionalRevision().orElseThrow().restrictedTo(regions),
                    ServiceBoundaryComposition.restrictionInputs(state, columns),Map.copyOf(serviceAccess),
                    melee?Optional.empty():RangedTactics.followup(combat.ranged(),order,tick).filter(v->RangedTactics.relocate(combat.ranged(),order,tick)),
                    CombatPositioning.holding(state,order,tick));
        }
    }
    private final CombatPositionChoice choice;
    private final Inputs negative;
    private final Set<TerrainColumn> columns;
    private final Set<PedestrianGeometryRevision.Region> regions;
    private final List<PedestrianCalculationMemory.Read> routeReads;
    private final boolean awaitingRoutes;
    private PreparedCombatPosition(CombatPositionChoice choice, Inputs negative, Set<TerrainColumn> columns,
            Set<PedestrianGeometryRevision.Region> regions, List<PedestrianCalculationMemory.Read> routeReads, boolean awaitingRoutes) {
        this.choice = choice; this.negative = negative; this.columns = columns; this.regions = regions; this.routeReads = List.copyOf(routeReads); this.awaitingRoutes = awaitingRoutes;
    }
    public static PreparedCombatPosition prepare(FrontierWorldState state, CombatOrder order, KnownPedestrianRouteKnowledge knowledge,
            List<CombatOrder> peers, long tick) {
        return prepare(state, order, knowledge, peers, tick, Set.of());
    }
    public static PreparedCombatPosition prepare(FrontierWorldState state, CombatOrder order, KnownPedestrianRouteKnowledge knowledge,
            List<CombatOrder> peers, long tick, Set<SurfaceAnchor> failed) {
        return new Search(state,order,knowledge,peers,tick,failed).advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.inline()).orElseThrow();
    }
    /** The domain cursor stays on the owner lane; completed facts are immutable. */
    public static final class Search {
        private final FrontierWorldState state;
        private final CombatOrder order;
        private final KnownPedestrianRouteKnowledge knowledge;
        private final List<CombatOrder> peers;
        private final long tick;
        private final Set<SurfaceAnchor> failed;
        private final RangedPositions.Search ranged;
        private PedestrianCalculationMemory reads=PedestrianCalculationMemory.empty();
        private PreparedCombatPosition completed;
        public Search(FrontierWorldState state,CombatOrder order,KnownPedestrianRouteKnowledge knowledge,List<CombatOrder> peers,long tick,Set<SurfaceAnchor> failed) {
            this.state=state;this.order=order;this.knowledge=knowledge;this.peers=List.copyOf(peers);this.tick=tick;this.failed=Set.copyOf(failed);
            ranged=switch(order.method()) {
                case MELEE -> null;
                case CROSSBOW -> new RangedPositions.Search(state,order,knowledge,peers,tick,failed);
            };
        }
        public Optional<PreparedCombatPosition> advance(int workBudget) {
            return advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(workBudget));
        }
        public Optional<PreparedCombatPosition> advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget budget) {
            if(completed!=null)return Optional.of(completed);
            var observed=PedestrianRoutePlanning.observe(reads,()->ranged==null
                    ?Optional.of(MeleePositions.plan(state,order,knowledge,peers,tick,failed)):ranged.advance(budget));
            reads=observed.reads();var choice=observed.result();
            if(choice.isEmpty())return Optional.empty();
            completed=capture(state,order,knowledge,peers,tick,choice.orElseThrow(),ranged,reads.completedReads(),!observed.requests().isEmpty());
            return Optional.of(completed);
        }
    }
    private static PreparedCombatPosition capture(FrontierWorldState state,CombatOrder order,KnownPedestrianRouteKnowledge knowledge,
            List<CombatOrder> peers,long tick,CombatPositionChoice choice,RangedPositions.Search ranged,List<PedestrianCalculationMemory.Read> reads,boolean waiting) {
        if (choice.station().isPresent()) return new PreparedCombatPosition(choice, null, Set.of(), Set.of(), reads, waiting);
        int radius = Math.max(state.bootstrap().ruleset().melee().maximumRadius(), state.bootstrap().ruleset().melee().engagements().outerRadius() + 1);
        var columns = new HashSet<TerrainColumn>();
        if(ranged==null)include(columns,order.targetPosition(),radius);else columns.addAll(ranged.columns());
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
        if(ranged==null)for(var column:columns)serviceStations.addAll(knowledge.geometry().surfacesAt(column.x(),column.z()));
        else serviceStations.addAll(ranged.serviceStations());
        order.station().ifPresent(serviceStations::add);
        return new PreparedCombatPosition(choice, Inputs.capture(state, order, knowledge, peers, tick, readColumns, readRegions,serviceStations),
                readColumns, readRegions,reads,waiting);
    }
    private static void include(Set<TerrainColumn> columns, SurfaceAnchor center, int radius) {
        for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++)
            columns.add(new TerrainColumn(center.x() + dx, center.z() + dz));
    }
    public CombatPositionChoice choice() { return choice; }
    public boolean awaitingRoutes() { return awaitingRoutes; }
    public boolean acceptsPositive(FrontierWorldState state,CombatOrder order,KnownPedestrianRouteKnowledge knowledge,long tick) {
        var station=choice.station().orElseThrow();
        return (switch(order.method()) {
            case MELEE -> MeleePositions.acceptsPrepared(state,order,knowledge,station,tick);
            case CROSSBOW -> RangedPositions.acceptsPrepared(state,order,knowledge,station,tick);
        }) && routesCurrent(knowledge);
    }
    public boolean acceptsNegative(FrontierWorldState state, CombatOrder order, KnownPedestrianRouteKnowledge knowledge,
            List<CombatOrder> peers, long tick) {
        if (negative == null) throw new IllegalArgumentException("positive choice has no negative preparation proof");
        if (!negative.equals(Inputs.capture(state, order, knowledge, peers, tick, columns, regions,negative.serviceAccess().keySet()))) return false;
        return routesCurrent(knowledge);
    }
    private boolean routesCurrent(KnownPedestrianRouteKnowledge knowledge) {
        for (var read : routeReads) {
            var query = read.query();
            if (!read.matches(knowledge.routeRequest(query.start(), query.target(), query.extent()))) return false;
        }
        return true;
    }
}
