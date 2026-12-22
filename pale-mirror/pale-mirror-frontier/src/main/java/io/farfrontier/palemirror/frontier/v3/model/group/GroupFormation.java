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
        return stations(members, route, cursor, ignored -> geometry, spacing, (member, point) -> true);
    }
    private static Map<SubjectId, SurfaceAnchor> stations(List<UnitGroup.Member> members, List<SurfaceAnchor> route, int cursor,
            java.util.function.Function<UnitGroup.Member, io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry> geometries,
            int spacing, java.util.function.BiPredicate<UnitGroup.Member, SurfaceAnchor> allowed) {
        return stations(members, route, cursor, geometries, spacing, allowed, null);
    }
    private static Map<SubjectId, SurfaceAnchor> stations(List<UnitGroup.Member> members, List<SurfaceAnchor> route, int cursor,
            java.util.function.Function<UnitGroup.Member, io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry> geometries,
            int spacing, java.util.function.BiPredicate<UnitGroup.Member, SurfaceAnchor> allowed,
            Map<SubjectId, List<SurfaceAnchor>> witnesses) {
        if (members.isEmpty()) throw new IllegalArgumentException("formation needs current active participants");
        if (spacing < 2 || spacing > 16) throw new IllegalArgumentException("undeclared formation spacing");
        final int bodySpacing = spacing;
        if (cursor < 0 || cursor >= route.size()) throw new IllegalArgumentException("formation cursor outside route");
        var result = new LinkedHashMap<SubjectId, SurfaceAnchor>();
        int index = cursor;
        for (var member : members) {
            var geometry = geometries.apply(member);
            while (index >= 0 && (!separated(route.get(index), result.values(), bodySpacing)
                    || !geometry.clearStation(route.get(index)) || !allowed.test(member, route.get(index)))) index--;
            SurfaceAnchor station;
            if (index >= 0) {
                station = route.get(index);
                if (witnesses != null) witnesses.put(member.actorId(), List.copyOf(route.subList(index, cursor + 1)));
            }
            else {
                // A short final leg still needs distinct assembly places. Select from known 3-D geometry,
                // never from invented flat offsets or a fabricated walk by the leader.
                var queue = new java.util.ArrayDeque<SurfaceAnchor>(); var seen = new java.util.HashSet<SurfaceAnchor>();
                var parents = witnesses == null ? null : new java.util.HashMap<SurfaceAnchor, SurfaceAnchor>();
                queue.add(route.get(cursor)); seen.add(route.get(cursor)); station = null;
                while (!queue.isEmpty() && seen.size() <= GroupRendezvous.MAX_VISITED) {
                    var candidate = queue.removeFirst();
                    if (geometry.clearStation(candidate) && allowed.test(member, candidate)
                            && separated(candidate, result.values(), bodySpacing)) { station = candidate; break; }
                    for (int[] offset : List.of(new int[]{0,-1}, new int[]{-1,0}, new int[]{1,0}, new int[]{0,1})) {
                        for (var next : geometry.surfacesAt(candidate.x() + offset[0], candidate.z() + offset[1])) {
                            if (geometry.bounds().contains(next.support()) && !geometry.blocked(next)
                                    && geometry.canTraverse(candidate, next) && seen.add(next)) {
                                queue.addLast(next);
                                if (parents != null) parents.put(next, candidate);
                            }
                        }
                    }
                }
                if (station == null) throw new KnownPedestrianNavigation.RouteUnavailable("group lacks distinct known assembly space");
                if (witnesses != null) {
                    var path = new java.util.ArrayList<SurfaceAnchor>();
                    for (var point = station; point != null; point = parents.get(point)) path.add(point);
                    java.util.Collections.reverse(path);
                    witnesses.put(member.actorId(), List.copyOf(path));
                }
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
        return atDestination(members, destination, knowledge, spacing, (member, point) -> true);
    }
    public static Map<SubjectId, SurfaceAnchor> atDestination(List<UnitGroup.Member> members, SurfaceAnchor destination,
            KnownPedestrianRouteKnowledge knowledge, int spacing, java.util.function.BiPredicate<UnitGroup.Member, SurfaceAnchor> allowed) {
        if (spacing < 2 || spacing > 16) throw new IllegalArgumentException("undeclared formation spacing");
        return stations(members, List.of(destination), 0, ignored -> knowledge.geometry(), knowledge.formationSpacing(spacing), allowed);
    }
    /** Group arrival is public staging. Only the inventory actor subsequently
     * approaches the exact port; companions need their own legal waiting places. */
    public static Map<SubjectId, SurfaceAnchor> atStaging(List<UnitGroup.Member> members, SurfaceAnchor exterior,
            KnownPedestrianRouteKnowledge knowledge, int spacing,
            java.util.function.Function<UnitGroup.Member, io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profiles,
            java.util.function.BiPredicate<UnitGroup.Member, SurfaceAnchor> publicParking) {
        return atStaging(members, exterior, member -> knowledge.forProfile(profiles.apply(member)).geometry(),
                knowledge.formationSpacing(spacing), publicParking);
    }
    /** Positive assembly witnesses can be rechecked without repeating the BFS.
     * A station alone cannot prove the companion can still reach it. */
    public record Staging(Map<SubjectId, SurfaceAnchor> stations, Map<SubjectId, List<SurfaceAnchor>> paths) {
        public Staging {
            stations = Map.copyOf(stations);
            var captured = new java.util.HashMap<SubjectId, List<SurfaceAnchor>>();
            paths.forEach((actor, path) -> captured.put(actor, List.copyOf(path)));
            paths = Map.copyOf(captured);
        }
        public boolean current(List<UnitGroup.Member> members, KnownPedestrianRouteKnowledge knowledge,
                java.util.function.Function<UnitGroup.Member, io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profiles,
                java.util.function.BiPredicate<UnitGroup.Member, SurfaceAnchor> publicParking) {
            return current(members, member -> knowledge.forProfile(profiles.apply(member)).geometry(), publicParking);
        }
        boolean current(List<UnitGroup.Member> members,
                java.util.function.Function<UnitGroup.Member, io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry> geometries,
                java.util.function.BiPredicate<UnitGroup.Member, SurfaceAnchor> publicParking) {
            if (members.size() != stations.size()) return false;
            for (var member : members) {
                var station = stations.get(member.actorId()); var path = paths.get(member.actorId());
                if (station == null || path == null || path.isEmpty()) return false;
                var geometry = geometries.apply(member);
                if (!geometry.clearStation(station) || !publicParking.test(member, station)) return false;
                for (int i = 0; i < path.size(); i++) {
                    var point = path.get(i);
                    if (!geometry.knowsSupport(point) || geometry.blocked(point)
                            || i > 0 && !geometry.canTraverse(path.get(i - 1), point)) return false;
                }
            }
            return true;
        }
    }
    public static Staging prepareStaging(List<UnitGroup.Member> members, SurfaceAnchor exterior,
            KnownPedestrianRouteKnowledge knowledge, int spacing,
            java.util.function.Function<UnitGroup.Member, io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profiles,
            java.util.function.BiPredicate<UnitGroup.Member, SurfaceAnchor> publicParking) {
        var paths = new java.util.HashMap<SubjectId, List<SurfaceAnchor>>();
        var stations = stations(members, List.of(exterior), 0, member -> knowledge.forProfile(profiles.apply(member)).geometry(),
                knowledge.formationSpacing(spacing), publicParking, paths);
        return new Staging(stations, paths);
    }
    static Map<SubjectId, SurfaceAnchor> atStaging(List<UnitGroup.Member> members, SurfaceAnchor exterior,
            java.util.function.Function<UnitGroup.Member, io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry> geometries,
            int spacing, java.util.function.BiPredicate<UnitGroup.Member, SurfaceAnchor> publicParking) {
        return stations(members, List.of(exterior), 0, geometries, spacing, publicParking);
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
        var route = terminalRoute(exterior, destination, geometry);
        return stations(members, route, route.size() - 1, geometry, spacing);
    }
    public static List<SurfaceAnchor> terminalRoute(SurfaceAnchor exterior, SurfaceAnchor destination,
            KnownPedestrianRouteKnowledge carrier) {
        return terminalRoute(exterior, destination, carrier.geometry());
    }
    static List<SurfaceAnchor> terminalRoute(SurfaceAnchor exterior, SurfaceAnchor destination,
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry geometry) {
        int minX = Math.max(geometry.bounds().minX(), Math.min(exterior.x(), destination.x()) - 16);
        int minZ = Math.max(geometry.bounds().minZ(), Math.min(exterior.z(), destination.z()) - 16);
        int maxX = Math.min(geometry.bounds().maxXExclusive(), Math.max(exterior.x(), destination.x()) + 17);
        int maxZ = Math.min(geometry.bounds().maxZExclusive(), Math.max(exterior.z(), destination.z()) + 17);
        var local = new io.farfrontier.palemirror.frontier.v3.model.navigation.BoundedPedestrianGeometry(geometry,
                new io.farfrontier.palemirror.frontier.v3.model.WorldBounds(minX, minZ, maxX - minX, maxZ - minZ));
        return KnownPedestrianNavigation.plannedToAny(
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest.toAny(local, exterior, List.of(destination)));
    }
    public static UnitGroup.Journey first(UnitGroup group, SurfaceAnchor destination, List<SurfaceAnchor> route, KnownPedestrianRouteKnowledge knowledge, int spacing) {
        return first(group.members(), destination, route, knowledge, spacing);
    }
    public static UnitGroup.Journey first(List<UnitGroup.Member> members, SurfaceAnchor destination, List<SurfaceAnchor> route, KnownPedestrianRouteKnowledge knowledge, int spacing) {
        return first(members, destination, route, knowledge, spacing, (member, point) -> true);
    }
    public static UnitGroup.Journey first(List<UnitGroup.Member> members, SurfaceAnchor destination, List<SurfaceAnchor> route,
            KnownPedestrianRouteKnowledge knowledge, int spacing, java.util.function.BiPredicate<UnitGroup.Member, SurfaceAnchor> allowed) {
        if (spacing < 2 || spacing > 16) throw new IllegalArgumentException("undeclared formation spacing");
        // One accepted bounded regional leg, not a procession of stop-and-wait micro-waypoints.
        int cursor = route.size() - 1;
        var stations = stations(members, route, cursor, ignored -> knowledge.geometry(), knowledge.formationSpacing(spacing), allowed);
        return new UnitGroup.Journey(destination, route, cursor, stations);
    }
}
