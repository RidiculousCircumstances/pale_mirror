package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Raw captured terrain evidence, not a movement permit. Missing observations
 * fence old cells. Owner changes, station permissions and access remain separate. */
final class ArchiveRouteCoverage {
    private ArchiveRouteCoverage() { }

    /** The same domain constructor as the adapter's initial geometry carrier.
     * This deliberately does not admit a private work port or claim to model
     * native declarations which have not been published into the archive. */
    static Map<String, Object> publicControl(FrontierWorldState carrier,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId actor, UnitNavigationProfile profile,
            TimedKnownRoute route, long date) {
        var report = new TreeMap<String, Object>();
        report.put("unscoped", contacts(KnownPedestrianRouteKnowledge.forFrontier(carrier), profile, route, date));
        var homes = carrier.bootstrap().settlements().stream()
                .filter(town -> town.residents().stream().anyMatch(person -> person.id().equals(actor))).toList();
        if (homes.size() == 1) {
            var settlement = homes.getFirst().id();
            report.put("declaredHome", settlement.value());
            report.put("publicAccess", contacts(KnownPedestrianRouteKnowledge.forPublicJourney(carrier,
                    settlement, List.of()), profile, route, date));
        }
        return report;
    }

    static Map<String, Object> contacts(KnownPedestrianRouteKnowledge map, UnitNavigationProfile profile,
            TimedKnownRoute route, long date) {
        var from = route.indexAt(date);
        var remaining = route.route().subList(from, route.route().size());
        try {
            map.forProfile(profile).requireRoute(remaining);
            return Map.of("publicProjection", "CONTACTS_OBSERVED", "surfaces", remaining.size());
        } catch (IllegalArgumentException routeRejected) {
            return Map.of("publicProjection", "ADDITIONAL_FACTS_REQUIRED", "surfaces", remaining.size(),
                    "detail", routeRejected.getMessage());
        }
    }

    record Coverage(int fromIndex, int surfaces, int links, int recordedUnknowns,
            int missingPositions, Map<String, Integer> sampledBySource, List<BlockPosition> firstMissing,
            int terrainContactPrefix, int rawContactPrefix, List<ContactGap> firstUnprovedContact) { }

    record ContactGap(int anchorIndex, SurfaceAnchor anchor, String obstruction,
            String reportedBlock, int collisionBoxes, boolean supportsBody) { }

    static Coverage read(FrontierBootstrap world, NavigationGeometryState geometry, UnitNavigationProfile profile,
            TimedKnownRoute route, long date) {
        var counts = new TreeMap<String, Integer>();
        var samples = new HashMap<BlockPosition, Optional<NavigationCell>>();
        var gaps = new HashSet<BlockPosition>();
        int start = route.indexAt(date);
        NavigationCollisionView view = location -> samples.computeIfAbsent(location, atom -> {
            var overlay = geometry.cells().get(atom);
            if (overlay != null) {
                counts.merge("OBSERVED_" + overlay.kind().name(), 1, Integer::sum);
                return overlay.cell();
            }
            var tile = geometry.surveys().index().get(atom.x() >> 4, atom.z() >> 4);
            if (tile != null) {
                var reading = tile.cellAt(atom);
                if (reading.isPresent()) {
                    counts.merge("SURVEY", 1, Integer::sum);
                    return reading;
                }
            }
            var genesis = world.terrain().surveyedTerrain().flatMap(source -> source.cellAt(atom));
            counts.merge(genesis.isPresent() ? "GENESIS" : "ABSENT", 1, Integer::sum);
            return genesis;
        });
        var remaining = route.route().subList(start, route.route().size());
        var tail = route.route().subList(start, route.route().size());
        var raw = prefix(view, tail, profile);
        NavigationCollisionView adapted = profile.operatesPassages()
                ? position -> view.cell(position).map(NavigationCell::passageTransit) : view;
        var passable = adapted == view ? raw : prefix(adapted, tail, profile);
        for (int i = 0; i < tail.size(); i++) {
            var point = tail.get(i);
            gaps.addAll(NavigationBodyGeometry.missing(adapted, point, profile));
            if (i > 0) gaps.addAll(NavigationBodyGeometry.missingTransition(adapted, profile, tail.get(i - 1), point));
        }
        int fenced = 0;
        for (var position : gaps) if (geometry.cells().containsKey(position)) fenced++;
        var witness = gaps.stream().min(Comparator.comparingInt(BlockPosition::x)
                .thenComparingInt(BlockPosition::y).thenComparingInt(BlockPosition::z));
        var blocker = new ArrayList<ContactGap>(1);
        if (passable < tail.size()) {
            var support = tail.get(passable);
            var cell = adapted.cell(support.support());
            String reason;
            if (cell.isEmpty()) reason = "NO_SUPPORT_READING";
            else if (cell.get().shape().boxes().isEmpty() || !cell.get().supportSafe()) reason = "NO_SAFE_CONTACT";
            else if (!NavigationBodyGeometry.missing(adapted, support, profile).isEmpty()) reason = "UNKNOWN_CLEARANCE";
            else reason = "UNPROVED_CONTACT_OR_SWEEP";
            blocker.add(new ContactGap(start + passable, support, reason, cell.flatMap(NavigationCell::observedState)
                    .map(NavigationBlockState::kind).orElse("UNSPECIFIED"),
                    cell.map(value -> value.shape().boxes().size()).orElse(0),
                    cell.map(NavigationCell::supportSafe).orElse(false)));
        }
        return new Coverage(start, tail.size(), tail.size() - 1, fenced, gaps.size(), counts,
                witness.stream().toList(), passable, raw, List.copyOf(blocker));
    }

    private static int prefix(NavigationCollisionView view, List<SurfaceAnchor> tail, UnitNavigationProfile profile) {
        var possible = List.<NavigationContact>of();
        NavigationBodyGeometry.ClearanceQuery clearance = (x, y, z) ->
                NavigationBodyGeometry.clearance(view, profile, x, y, z);
        for (int i = 0; i < tail.size(); i++) {
            var anchor = tail.get(i);
            var body = NavigationBodyGeometry.travelContacts(view, anchor, profile, clearance);
            var candidates = NavigationBodyGeometry.transitionContacts(view, anchor, profile, body, clearance);
            var preceding = possible;
            possible = i == 0 ? candidates : candidates.stream().filter(to -> preceding.stream()
                    .anyMatch(from -> NavigationBodyGeometry.traversable(view, profile, from, to))).toList();
            if (possible.isEmpty()) return i;
        }
        return tail.size();
    }
}
