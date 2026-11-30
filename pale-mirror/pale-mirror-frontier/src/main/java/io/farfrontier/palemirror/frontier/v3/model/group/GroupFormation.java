package io.farfrontier.palemirror.frontier.v3.model.group;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.KnownPedestrianRouteKnowledge;
import io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Formation projects goals onto a legal route, never inventing off-route flat offsets. */
public final class GroupFormation {
    private GroupFormation() { }
    /** An individual's advisory route must end at their own formation station.
     * A short leg can place them off the common route; normal navigation must
     * then find that real approach rather than inventing a connector. */
    public static List<SurfaceAnchor> routeHint(UnitGroup.Journey journey, SubjectId actor) {
        if (journey.corridor().isPresent()) return List.of();
        var station = java.util.Objects.requireNonNull(journey.stations().get(actor), "actor has no formation station");
        int end = journey.route().lastIndexOf(station);
        return end < 0 ? List.of() : List.copyOf(journey.route().subList(0, end + 1));
    }
    public static Map<SubjectId, SurfaceAnchor> stations(UnitGroup group, List<SurfaceAnchor> route, int cursor,
                                                       KnownPedestrianRouteKnowledge knowledge, int spacing) {
        return stations(group.members(), route, cursor, knowledge, spacing);
    }
    public static Map<SubjectId, SurfaceAnchor> stations(List<UnitGroup.Member> members, List<SurfaceAnchor> route, int cursor,
                                                       KnownPedestrianRouteKnowledge knowledge, int spacing) {
        if (spacing < 2 || spacing > 16) throw new IllegalArgumentException("undeclared formation spacing");
        return stations(members, route, cursor, knowledge.geometry(), knowledge.formationSpacing(spacing));
    }
    static Map<SubjectId, SurfaceAnchor> stations(List<UnitGroup.Member> members, List<SurfaceAnchor> route, int cursor,
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry geometry, int spacing) {
        if (members.isEmpty()) throw new IllegalArgumentException("formation needs current active participants");
        if (spacing < 2 || spacing > 16) throw new IllegalArgumentException("undeclared formation spacing");
        final int bodySpacing = spacing;
        if (cursor < 0 || cursor >= route.size()) throw new IllegalArgumentException("formation cursor outside route");
        var result = new LinkedHashMap<SubjectId, SurfaceAnchor>();
        int index = cursor;
        for (var member : members) {
            while (index >= 0 && (!separated(route.get(index), result.values(), bodySpacing) || !geometry.clearStation(route.get(index)))) index--;
            SurfaceAnchor station;
            if (index >= 0) station = route.get(index);
            else {
                // A short final leg still needs distinct assembly places. Select from known 3-D geometry,
                // never from invented flat offsets or a fabricated walk by the leader.
                var queue = new java.util.ArrayDeque<SurfaceAnchor>(); var seen = new java.util.HashSet<SurfaceAnchor>();
                queue.add(route.get(cursor)); seen.add(route.get(cursor)); station = null;
                while (!queue.isEmpty() && seen.size() <= GroupRendezvous.MAX_VISITED) {
                    var candidate = queue.removeFirst();
                    if (geometry.clearStation(candidate) && separated(candidate, result.values(), bodySpacing)) { station = candidate; break; }
                    for (int[] offset : List.of(new int[]{0,-1}, new int[]{-1,0}, new int[]{1,0}, new int[]{0,1})) {
                        for (var next : geometry.surfacesAt(candidate.x() + offset[0], candidate.z() + offset[1])) {
                            if (geometry.bounds().contains(next.support()) && !geometry.blocked(next)
                                    && geometry.canTraverse(candidate, next) && seen.add(next)) queue.addLast(next);
                        }
                    }
                }
                if (station == null) throw new KnownPedestrianNavigation.RouteUnavailable("group lacks distinct known assembly space");
            }
            result.put(member.actorId(), station);
            // Two support columns avoid overlapping one-block pedestrian footprints.
            index -= bodySpacing;
        }
        return Map.copyOf(result);
    }
    private static boolean separated(SurfaceAnchor candidate, java.util.Collection<SurfaceAnchor> selected, int spacing) {
        return selected.stream().allMatch(value -> Math.hypot((double) value.x() - candidate.x(),
                (double) value.z() - candidate.z()) >= spacing);
    }
    /** Only the local destination neighbourhood is exact; no distant supported route is invented. */
    public static Map<SubjectId, SurfaceAnchor> atDestination(List<UnitGroup.Member> members, SurfaceAnchor destination,
            KnownPedestrianRouteKnowledge knowledge, int spacing) {
        return stations(members, List.of(destination), 0, knowledge, spacing);
    }
    /** A distant forecast has no incoming cell path to form a column on. Prepare
     * only the real terminal approach; searching outwards from its end reverses
     * directed access and can miss the companion's reachable waiting station. */
    public static Map<SubjectId, SurfaceAnchor> atApproach(List<UnitGroup.Member> members, SurfaceAnchor exterior,
            SurfaceAnchor destination, KnownPedestrianRouteKnowledge knowledge, int spacing) {
        if (spacing < 2 || spacing > 16) throw new IllegalArgumentException("undeclared formation spacing");
        return atApproach(members, exterior, destination, knowledge.geometry(), knowledge.formationSpacing(spacing));
    }
    static Map<SubjectId, SurfaceAnchor> atApproach(List<UnitGroup.Member> members, SurfaceAnchor exterior,
            SurfaceAnchor destination, io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry geometry, int spacing) {
        int minX = Math.max(geometry.bounds().minX(), Math.min(exterior.x(), destination.x()) - 16);
        int minZ = Math.max(geometry.bounds().minZ(), Math.min(exterior.z(), destination.z()) - 16);
        int maxX = Math.min(geometry.bounds().maxXExclusive(), Math.max(exterior.x(), destination.x()) + 17);
        int maxZ = Math.min(geometry.bounds().maxZExclusive(), Math.max(exterior.z(), destination.z()) + 17);
        var local = new io.farfrontier.palemirror.frontier.v3.model.navigation.BoundedPedestrianGeometry(geometry,
                new io.farfrontier.palemirror.frontier.v3.model.WorldBounds(minX, minZ, maxX - minX, maxZ - minZ));
        var route = KnownPedestrianNavigation.plannedToAny(
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest.toAny(local, exterior, List.of(destination)));
        return stations(members, route, route.size() - 1, geometry, spacing);
    }
    public static UnitGroup.Journey first(UnitGroup group, SurfaceAnchor destination, List<SurfaceAnchor> route, KnownPedestrianRouteKnowledge knowledge, int spacing) {
        return first(group.members(), destination, route, knowledge, spacing);
    }
    public static UnitGroup.Journey first(List<UnitGroup.Member> members, SurfaceAnchor destination, List<SurfaceAnchor> route, KnownPedestrianRouteKnowledge knowledge, int spacing) {
        // One accepted bounded regional leg, not a procession of stop-and-wait micro-waypoints.
        int cursor = route.size() - 1;
        var stations = stations(members, route, cursor, knowledge, spacing);
        return new UnitGroup.Journey(destination, route, cursor, stations);
    }
}
