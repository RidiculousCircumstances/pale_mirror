package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Volatile mining-source advice over one immutable search image. Only a selected
 * opening is checked against current geometry; land and effects stay with owners. */
public final class OwnedMiningSourceSelection {
    public record Input(FrontierWorldState geometry, ExtractionOwnerState mines, SiteUseState rights,
            Map<SubjectId, ResourceFieldLayout> fields, Map<String, Long> missing) {
        public Input { fields = Map.copyOf(fields); missing = Map.copyOf(missing); }
    }
    private static final List<FacilityFacing> OUTWARD = List.of(FacilityFacing.NORTH, FacilityFacing.EAST, FacilityFacing.SOUTH, FacilityFacing.WEST);
    private final Input input;
    private FrontierWorldState geometry;
    private final Map<String, Long> missing;
    private List<NativeMineralProspects.Prospect> candidates;
    private DevelopmentGroundKnowledge ground;
    private List<SurfaceAnchor> departures;
    private NativeMiningBlueprint.Plan plan;
    private NativeMineralTarget target;
    private int candidate, direction, distance = 1, departure;
    private int rejectedBlueprints, rejectedRoutes, rejectedTargets;
    private String traceGate = "DEMAND_SELECTION", routeReason = "";
    private boolean routeAwaitable;
    public OwnedMiningSourceSelection(Input input) { this.input = Objects.requireNonNull(input); geometry = input.geometry(); missing = input.missing(); }
    public String gate() { return traceGate; }
    public Map<String, Object> progress() {
        var facts = new TreeMap<String, Object>();
        facts.put("missing", missing); facts.put("candidates", candidates == null ? -1 : candidates.size()); facts.put("candidateCursor", candidate);
        facts.put("directionCursor", direction); facts.put("distance", distance); facts.put("departureCursor", departure);
        facts.put("blueprintsRejected", rejectedBlueprints); facts.put("routesRejected", rejectedRoutes); facts.put("targetsRejected", rejectedTargets);
        facts.put("routeReason", routeReason); facts.put("routeAwaitable", routeAwaitable);
        if (candidates != null && candidate < candidates.size()) facts.put("material", candidates.get(candidate).material().id());
        return Map.copyOf(facts);
    }
    public Optional<Optional<ExtractionOwnerState.Pending>> advance(FrontierWorldState latestGeometry) {
        var bootstrap = geometry.bootstrap(); var policy = bootstrap.ruleset().extraction().nativeSources().orElseThrow(); var home = input.mines().owner().subject();
        if (candidates == null) {
            var reservedProducts = input.mines().sources().values().stream().flatMap(source -> source.deposit().site().layout().cells().stream()
                    .filter(cell -> source.deposit().cells().get(cell.id()).disposition() == ExtractionDeposit.Disposition.PRESENT).flatMap(cell -> cell.definition().coldOutput().stream()))
                    .map(BlockExtraction.Output::itemKind).collect(java.util.stream.Collectors.toSet());
            if (input.mines().sources().size() >= policy.maximumSitesPerSettlement() && input.mines().sources().values().stream()
                    .noneMatch(this::canExtend)) { traceGate = "SOURCE_BUDGET_EXHAUSTED"; return Optional.of(Optional.empty()); }
            candidates = NativeMineralProspects.read(bootstrap, input.rights(), home).stream().filter(prospect -> prospect.material().coldOutput().stream()
                    .anyMatch(output -> missing.getOrDefault(output.itemKind(), 0L) > 0 && !reservedProducts.contains(output.itemKind())))
                    .filter(prospect -> input.mines().sources().values().stream().noneMatch(source -> source.deposit().site().layout().cellsByPosition().containsKey(prospect.source())))
                    .toList();
            ground = new DevelopmentGroundKnowledge(geometry, LandUseExclusions.columns(geometry, input.fields()));
            departures = FrontierWorldStateSupport.settlement(bootstrap, home).structures().stream().flatMap(facility -> FrontierTraversalPlan.facilityPorts(facility).stream()
                    .flatMap(port -> port.exteriorApproach().stream())).distinct().toList();
            traceGate = candidates.isEmpty() ? "NO_NEEDED_UNADMITTED_PROSPECT" : "SELECTING_BLUEPRINT";
            return Optional.empty();
        }
        var budget = PreparationSliceBudget.bounded(128);
        while (candidate < candidates.size() && budget.tryAcquire()) {
            var prospect = candidates.get(candidate);
            if (!input.rights().available(prospect.area(), SiteUseState.Kind.EXTRACTION, home)) { next(policy); continue; }
            if (target == null) {
                var source = prospect.source(); var outward = OUTWARD.get(direction);
                int x = source.x() + outward.x() * distance, z = source.z() + outward.z() * distance;
                var height = bootstrap.terrain().surveyedTerrain().orElseThrow().data().groundAt(x, z);
                if (height.isEmpty() || height.getAsInt() != source.y() + distance - 2) { next(policy); continue; }
                var selection = new NativeMineralTarget(prospect.area(), prospect.material().id(), source, outward, new SurfaceAnchor(new BlockPosition(x, height.getAsInt(), z)));
                var compiled = NativeMiningBlueprint.compile(new NativeMiningBlueprint.Input(geometry, input.rights(), ground), home, selection);
                if (compiled.isEmpty()) { rejectedBlueprints++; traceGate = "BLUEPRINT_REJECTED"; next(policy); continue; }
                target = selection; plan = compiled.orElseThrow(); departure = 0;
                departures = departures.stream().sorted(Comparator.comparingLong(value -> value.manhattanDistance(target.entrance()))).toList();
            }
            if (departure >= departures.size()) { next(policy); continue; }
            var knowledge = KnownPedestrianRouteKnowledge.forSettlement(geometry, home, List.of());
            var routeGeometry = knowledge.geometry(); var entrance = target.entrance();
            if (routeGeometry.supportExcluded(entrance) || routeGeometry.knowsSupport(entrance) && routeGeometry.clearanceKnown(entrance) && routeGeometry.blocked(entrance)) {
                rejectedTargets++; traceGate = "TARGET_KNOWN_BLOCKED"; next(policy); continue;
            }
            try { knowledge.plannedBetween(departures.get(departure), entrance); }
            catch (KnownPedestrianNavigation.RouteUnavailable wait) {
                traceGate = "ROUTE_" + wait.status() + (wait.awaitable() ? "_WAIT" : "_TERMINAL");
                routeReason = Objects.toString(wait.getMessage(), ""); if (routeReason.length() > 256) routeReason = routeReason.substring(0, 256);
                routeAwaitable = wait.awaitable();
                if (wait.awaitable()) return Optional.empty();
                PedestrianRoutePlanning.retireCompletedReadPhase(); departure++; rejectedRoutes++;
                continue; // A completed negative needs CPU service, not a host round trip.
            }
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latestGeometry)) {
                // Search one immutable image; revalidate only a selected opening.
                // Remote changes must not rewind all previously rejected origins.
                var currentGround = new DevelopmentGroundKnowledge(latestGeometry, LandUseExclusions.columns(latestGeometry, input.fields()));
                var currentPlan = NativeMiningBlueprint.compile(new NativeMiningBlueprint.Input(latestGeometry, input.rights(), currentGround), home, target);
                if (currentPlan.isEmpty() || !currentPlan.orElseThrow().equals(plan)) {
                    geometry = latestGeometry; ground = currentGround;
                    rejectedBlueprints++; traceGate = "SELECTED_BLUEPRINT_CHANGED"; next(policy);
                    return Optional.empty();
                }
                try { KnownPedestrianRouteKnowledge.forSettlement(latestGeometry, home, List.of()).plannedBetween(departures.get(departure), entrance); }
                catch (KnownPedestrianNavigation.RouteUnavailable wait) {
                    traceGate = "SELECTED_ROUTE_" + wait.status() + (wait.awaitable() ? "_WAIT" : "_TERMINAL");
                    routeReason = Objects.toString(wait.getMessage(), ""); routeAwaitable = wait.awaitable();
                    if (wait.awaitable()) return Optional.empty();
                    geometry = latestGeometry; ground = currentGround;
                    PedestrianRoutePlanning.retireCompletedReadPhase(); departure++; rejectedRoutes++;
                    continue;
                }
                geometry = latestGeometry; ground = currentGround; plan = currentPlan.orElseThrow();
            }
            var predecessor = Optional.<ExtractionOwnerState.Source>empty();
            if (input.mines().sources().size() >= policy.maximumSitesPerSettlement()) {
                predecessor = input.mines().sources().values().stream().filter(this::canExtend)
                        .filter(source -> source.deposit().site().layout().cells().size() + plan.layout().cells().size() <= policy.maximumCellsPerSite())
                        .sorted(Comparator.comparing(source -> source.deposit().site().id())).findFirst();
                if (predecessor.isEmpty()) { next(policy); continue; }
            }
            var survey = bootstrap.terrain().surveyedTerrain().orElseThrow();
            ExtractionSite site; var areas = new HashMap<SubjectId, SiteUseState.Area>();
            if (predecessor.isPresent()) {
                var before = predecessor.orElseThrow(); var prior = before.deposit().site(); areas.putAll(before.areas());
                site = new ExtractionSite(prior.id(), home, NativeMiningBlueprint.append(prior.layout(), plan.layout()), prior.mineralDeposits(), prior.origin());
            } else {
                var id = new SubjectId(home.value() + "/native-mine/" + (input.mines().sources().size() + 1));
                site = new ExtractionSite(id, home, plan.layout(), Set.of(), new ExtractionOrigin.Surveyed(survey.producer(), bootstrap.worldId(), survey.data().sha256(), target));
            }
            plan.areas().forEach(value -> areas.put(value, input.rights().areas().get(value)));
            traceGate = "SURVEYED_FACE_SELECTED";
            return Optional.of(Optional.of(new ExtractionOwnerState.Pending(site, new SiteUseState.Operation(SiteUseState.Kind.EXTRACTION, site.id()), areas, predecessor)));
        }
        return candidate >= candidates.size() ? Optional.of(Optional.empty()) : Optional.empty();
    }
    private boolean canExtend(ExtractionOwnerState.Source source) {
        return source.deposit().cells().values().stream().noneMatch(cell -> cell.disposition() == ExtractionDeposit.Disposition.PRESENT)
                && source.deposit().site().layout().cells().size() < input.geometry().bootstrap().ruleset().extraction().nativeSources().orElseThrow().maximumCellsPerSite()
                && input.mines().jobs().values().stream().flatMap(job -> job.work().stream()).noneMatch(work -> work.site().equals(source.deposit().site().id()));
    }
    private void next(NativeMineralRules policy) {
        PedestrianRoutePlanning.retireCompletedReadPhase();
        target = null; plan = null; departure = 0;
        if (++distance > policy.maximumInitialDepth() + 2) { distance = 1; if (++direction == OUTWARD.size()) { direction = 0; candidate++; } }
    }
}
