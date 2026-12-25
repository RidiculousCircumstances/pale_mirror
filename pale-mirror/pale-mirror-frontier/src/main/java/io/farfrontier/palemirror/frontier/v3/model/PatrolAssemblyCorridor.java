package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Compiles the exact two-person patrol ingress from named resident surfaces to
 * the named Hall route port.
 *
 * <p>This is deliberately not a nearest-road query.  The residential ingress
 * plan owns the only permitted path from a resident's home surface to the Hall
 * port, while the retained supply topology owns the first inspected route
 * edge.  The leader crosses that first edge during assembly; the scout ends
 * one cell behind.  Consequently the subsequent {@link PatrolTravel} starts
 * as a real one-cell column without teleporting either resident or silently
 * skipping the first route edge.</p>
 */
public final class PatrolAssemblyCorridor {
    private PatrolAssemblyCorridor() { }

    public static PatrolAssembly compile(FrontierWorldState state, SubjectId patrolId, Settlement settlement,
                                         RouteUnitManifest unit) {
        return compile(state, patrolId, settlement, unit,
                state.routeTopology().settlementTraversalTopology(state.bootstrap(), settlement.id()));
    }

    /** Compiles ingress only onto the caller's already retained causal inspection topology. */
    public static PatrolAssembly compile(FrontierWorldState state, SubjectId patrolId, Settlement settlement,
                                         RouteUnitManifest unit, TraversalTopology supply) {
        var preparation = new PatrolAssemblyPreparation(state, patrolId, settlement, supply).pair(unit);
        java.util.Optional<PatrolAssemblyPreparation.Outcome> result;
        do { result = preparation.advance(512); } while (result.isEmpty());
        return result.orElseThrow().selected().orElseThrow(() ->
                new IllegalArgumentException("patrol assembly pair has no non-overlapping retained ingress")).assembly();
    }

    /**
     * Admission predicate for a named pair.  A guard left at an earlier
     * operation's lateral formation cell is not silently snapped home merely
     * because a route inspection needs staff; it is simply not a valid member
     * of this home-originating patrol.  The selector can therefore try the
     * next exact pair without converting an ordinary staffing fact into an
     * engine quarantine.
     */
    public static boolean canCompile(FrontierWorldState state, Settlement settlement, RouteUnitManifest unit,
                                     TraversalTopology supply) {
        Objects.requireNonNull(state, "patrol assembly admission state");
        Objects.requireNonNull(settlement, "patrol assembly admission settlement");
        Objects.requireNonNull(unit, "patrol assembly admission unit");
        Objects.requireNonNull(supply, "patrol assembly admission route");
        if (unit.kind() != RouteUnitKind.PATROL || unit.memberIds().size() != 2 || supply.linearCorridorSurfaces().size() < 3) return false;
        try {
            compile(state, unit.ownerId(), settlement, unit, supply);
            return true;
        } catch (IllegalArgumentException unavailable) {
            return false;
        }
    }

    static PatrolAssembly.Member member(SubjectId patrolId, SubjectId actorId, List<SurfaceAnchor> approach,
                                                SurfaceAnchor firstInspectionSurface,
                                                TraversalAvailability finalAvailability) {
        List<SurfaceAnchor> surfaces = new ArrayList<>(approach);
        if (firstInspectionSurface != null) surfaces.add(firstInspectionSurface);
        if (surfaces.size() < 2 || surfaces.size() > TraversalTopology.MAX_NODES) {
            throw new IllegalArgumentException("patrol assembly corridor is outside bounded profile");
        }
        TraversalTopology topology = TraversalTopology.corridor(new TraversalTopologyId("topology:patrol-assembly:"
                + patrolId.value() + ":" + actorId.value()), revision(surfaces), patrolId, TraversalKind.PEDESTRIAN,
                Set.of(TraversalCapability.PEDESTRIAN), surfaces);
        if (finalAvailability != TraversalAvailability.OPEN) {
            topology = topology.withAvailability(Set.of(topology.edges().getLast().id()), finalAvailability);
        }
        return new PatrolAssembly.Member(topology, 0);
    }

    private static long revision(List<SurfaceAnchor> surfaces) {
        long hash = 0xcbf29ce484222325L;
        for (SurfaceAnchor surface : surfaces) {
            hash = (hash ^ Integer.toUnsignedLong(surface.x())) * 0x100000001b3L;
            hash = (hash ^ Integer.toUnsignedLong(surface.y())) * 0x100000001b3L;
            hash = (hash ^ Integer.toUnsignedLong(surface.z())) * 0x100000001b3L;
        }
        return hash & Long.MAX_VALUE;
    }
}
