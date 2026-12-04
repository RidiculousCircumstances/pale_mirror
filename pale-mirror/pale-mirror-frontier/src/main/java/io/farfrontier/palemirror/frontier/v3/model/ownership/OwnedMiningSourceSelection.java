package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockGeometry;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;

/** Volatile mining-source advice. Geometry refresh rechecks the current opening
 * without rewinding unrelated origins; land and effects stay with their owners. */
public final class OwnedMiningSourceSelection {
    public record Input(FrontierWorldState geometry, ExtractionOwnerState mines, SiteUseState rights,
            Map<SubjectId, ResourceFieldLayout> fields, Map<String, Long> missing, Map<Region, SurveyedTerrain> surveys, OwnedProductionDemand.FuelProspect fuel) {
        public Input(FrontierWorldState geometry, ExtractionOwnerState mines, SiteUseState rights,
                Map<SubjectId, ResourceFieldLayout> fields, Map<String, Long> missing) {
            this(geometry, mines, rights, fields, missing, Map.of(), OwnedProductionDemand.FuelProspect.NONE);
        }
        public Input { fields = Map.copyOf(fields); missing = Map.copyOf(missing); surveys = Map.copyOf(surveys); }
    }
    private static final List<FacilityFacing> OUTWARD = List.of(FacilityFacing.NORTH, FacilityFacing.EAST, FacilityFacing.SOUTH, FacilityFacing.WEST);
    private static final int MAX_PENDING_ORIGINS = 4;
    private final NavigableSet<Integer> pendingOrigins = new TreeSet<>();
    // Coalesce only exact, already known mutual components of this opening.
    // Aliases remain alternatives: a calculation limit is not a connectivity proof.
    private final NavigableSet<Integer> retryOrigins = new TreeSet<>();
    private final Map<Integer, NavigableSet<Integer>> equivalentOrigins = new HashMap<>();
    private final Set<Object> rejectedComponents = new HashSet<>();
    private int equivalentOriginsSkipped;
    private final Input input;
    private final Optional<MiningSourceOpportunity> preferred;
    private FrontierWorldState geometry;
    private final Map<String, Long> missing;
    private final Set<BlockPosition> indexedOrOpened = new HashSet<>();
    private Set<String> wanted;
    private Iterator<List<NativeMineralProspects.Prospect>> alternatives;
    private int surveyedTiles;
    private List<NativeMineralProspects.Prospect> candidates;
    private DevelopmentGroundKnowledge ground;
    private List<SurfaceAnchor> departures;
    private NativeMiningBlueprint.Plan plan;
    private Set<Region> surveyReads = Set.of();
    private NativeMineralTarget target;
    private int candidate, direction, distance = 1, departure;
    private int rejectedBlueprints, rejectedRoutes, rejectedTargets;
    private String traceGate = "DEMAND_SELECTION", routeReason = "", blueprintReason = "";
    private boolean routeAwaitable;
    public OwnedMiningSourceSelection(Input input) { this(input, Optional.empty()); }
    public OwnedMiningSourceSelection(Input input, Optional<MiningSourceOpportunity> preferred) {
        this.input = Objects.requireNonNull(input); this.preferred = Objects.requireNonNull(preferred);
        geometry = input.geometry(); missing = input.missing();
    }
    public NativeMineralTarget selectedTarget() { return Objects.requireNonNull(target); }
    public NativeMiningBlueprint.Plan selectedOpening() { return Objects.requireNonNull(plan); }
    /** Exact survey regions consulted by the selected opening, including absent
     * neighbors probed for clearance and optional vein extensions. This is not
     * a route proof; ordinary admission still checks the current approach. */
    public Set<Region> selectedSurveyReads() { Objects.requireNonNull(plan); return surveyReads; }
    public String gate() { return traceGate; }
    public Set<String> wanted() { return wanted == null ? Set.of() : wanted; }
    public Map<String, Object> progress() {
        var facts = new TreeMap<String, Object>();
        facts.put("missing", missing); facts.put("candidates", candidates == null ? -1 : candidates.size()); facts.put("candidateCursor", candidate);
        facts.put("alternativeSurveyTiles", surveyedTiles);
        facts.put("directionCursor", direction); facts.put("distance", distance); facts.put("departureCursor", departure); facts.put("pendingOrigins", pendingOrigins.size());
        facts.put("blueprintReason", blueprintReason); facts.put("blueprintsRejected", rejectedBlueprints); facts.put("routesRejected", rejectedRoutes); facts.put("targetsRejected", rejectedTargets);
        facts.put("routeReason", routeReason); facts.put("routeAwaitable", routeAwaitable); facts.put("equivalentOriginsSkipped", equivalentOriginsSkipped);
        if (candidates != null && candidate < candidates.size()) facts.put("material", candidates.get(candidate).material().id());
        if (plan != null) {
            var output = new TreeMap<String, Long>();
            long work = 0;
            for (var cell : plan.layout().cells()) {
                for (var item : cell.definition().coldOutput()) output.merge(item.itemKind(), (long) item.quantity(), Long::sum);
                work = Math.addExact(work, geometry.bootstrap().ruleset().workCatalog()
                        .require(cell.definition().before().kind(), WorkOperation.EXTRACT).workUnits());
            }
            facts.put("plannedOutput", output); facts.put("plannedCutCells", plan.layout().cells().size());
            facts.put("plannedWorkUnits", work);
        }
        return Map.copyOf(facts);
    }
    public Optional<Optional<ExtractionOwnerState.Pending>> advance(FrontierWorldState latestGeometry) {
        if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latestGeometry)) {
            var currentGround = new DevelopmentGroundKnowledge(latestGeometry, LandUseExclusions.columns(latestGeometry, input.fields()), input.surveys());
            var currentPlan = target == null ? Optional.<NativeMiningBlueprint.Plan>empty()
                    : compile(latestGeometry, currentGround, target, ignored -> { });
            geometry = latestGeometry; ground = currentGround; rejectedComponents.clear();
            equivalentOrigins.values().forEach(retryOrigins::addAll); equivalentOrigins.clear();
            if (target != null && (currentPlan.isEmpty() || !currentPlan.orElseThrow().equals(plan))) {
                rejectedBlueprints++; traceGate = "SELECTED_BLUEPRINT_CHANGED";
                next(geometry.bootstrap().ruleset().extraction().nativeSources().orElseThrow());
                return Optional.empty();
            }
        }
        var bootstrap = geometry.bootstrap(); var policy = bootstrap.ruleset().extraction().nativeSources().orElseThrow(); var home = input.mines().owner().subject();
        if (candidates == null) {
            var remaining = new HashMap<String, Long>();
            input.mines().sources().values().stream().flatMap(source -> source.deposit().site().layout().cells().stream()
                    .filter(cell -> source.deposit().cells().get(cell.id()).disposition() == ExtractionDeposit.Disposition.PRESENT).flatMap(cell -> cell.definition().coldOutput().stream()))
                    .forEach(output -> remaining.merge(output.itemKind(), (long) output.quantity(), Math::addExact));
            if (input.mines().sources().size() >= policy.maximumSitesPerSettlement() && input.mines().sources().values().stream()
                    .noneMatch(this::canExtend)) { traceGate = "SOURCE_BUDGET_EXHAUSTED"; return Optional.of(Optional.empty()); }
            var materials = policy.materials().stream().flatMap(material -> material.coldOutput().stream())
                    .map(BlockExtraction.Output::itemKind).collect(java.util.stream.Collectors.toSet());
            wanted = preferred.map(p -> Set.of(p.product())).orElseGet(() -> wantedProducts(materials, missing, remaining, input.fuel()));
            if (wanted.isEmpty()) { traceGate = "NO_NEEDED_UNADMITTED_PROSPECT"; return Optional.of(Optional.empty()); }
            input.mines().sources().values().forEach(source -> indexedOrOpened.addAll(source.deposit().site().layout().cellsByPosition().keySet()));
            candidates = NativeMineralProspects.read(bootstrap, input.rights(), home).stream()
                    .filter(prospect -> prospect.material().coldOutput().stream().anyMatch(output -> wanted.contains(output.itemKind())))
                    .filter(prospect -> indexedOrOpened.add(prospect.source()))
                    .toList();
            if (preferred.isPresent()) {
                var chosen = preferred.orElseThrow().target();
                var material = policy.materials().stream().filter(m -> m.id().equals(chosen.materialId())).findFirst().orElseThrow();
                candidates = List.of(new NativeMineralProspects.Prospect(chosen.areaId(), material, chosen.source(), 0));
                direction = OUTWARD.indexOf(chosen.outward());
                distance = Math.toIntExact(Math.abs((long) chosen.entrance().x() - chosen.source().x())
                        + Math.abs((long) chosen.entrance().z() - chosen.source().z()));
            }
            ground = new DevelopmentGroundKnowledge(geometry, LandUseExclusions.columns(geometry, input.fields()), input.surveys());
            departures = FrontierWorldStateSupport.settlement(bootstrap, home).structures().stream().flatMap(facility -> FrontierTraversalPlan.facilityPorts(facility).stream()
                    .flatMap(port -> port.exteriorApproach().stream())).distinct().toList();
            traceGate = candidates.isEmpty() ? "NO_NEEDED_UNADMITTED_PROSPECT" : "SELECTING_BLUEPRINT";
            return Optional.empty();
        }
        var budget = PreparationSliceBudget.bounded(128);
        while (budget.tryAcquire()) {
            if (candidate >= candidates.size()) {
                if (preferred.isPresent()) { traceGate = "ACCEPTED_PROSPECT_CHANGED"; return Optional.of(Optional.empty()); }
                if (alternatives == null) alternatives = java.util.stream.Stream.concat(
                        java.util.stream.StreamSupport.stream(Spliterators.spliteratorUnknownSize(
                                NativeMineralProspects.supplemented(bootstrap, input.rights(), home, wanted, input.surveys()), 0), false),
                        java.util.stream.StreamSupport.stream(Spliterators.spliteratorUnknownSize(
                                NativeMineralProspects.alternatives(bootstrap, input.rights(), home, wanted), 0), false)).iterator();
                if (!alternatives.hasNext()) { traceGate = "PROSPECTS_EXHAUSTED"; return Optional.of(Optional.empty()); }
                candidates = alternatives.next().stream().filter(prospect -> !indexedOrOpened.contains(prospect.source())).toList();
                candidate = 0; surveyedTiles++;
                traceGate = "SURVEYING_ALTERNATIVE_PROSPECTS";
                continue;
            }
            var prospect = candidates.get(candidate);
            if (!input.rights().available(prospect.area(), SiteUseState.Kind.EXTRACTION, home)) {
                candidate++; direction = 0; distance = 1; continue;
            }
            if (target == null) {
                var source = prospect.source(); var outward = OUTWARD.get(direction);
                int x = source.x() + outward.x() * distance, z = source.z() + outward.z() * distance;
                var additional = input.surveys().get(new Region(x >> 4, z >> 4));
                var height = additional == null ? bootstrap.terrain().surveyedTerrain().orElseThrow().data().groundAt(x, z) : additional.groundAt(x, z);
                if (height.isEmpty() || height.getAsInt() != source.y() + distance - 2) { next(policy); continue; }
                var selection = new NativeMineralTarget(prospect.area(), prospect.material().id(), source, outward, new SurfaceAnchor(new BlockPosition(x, height.getAsInt(), z)));
                var compiled = compile(geometry, ground, selection,
                        reason -> blueprintReason = reason + " source=" + selection.source() + " entrance=" + selection.entrance());
                if (compiled.isPresent() && !input.mines().permitsOpening(compiled.orElseThrow().layout())) {
                    blueprintReason = "DECLARED_MINE_GEOMETRY_CONFLICT"; rejectedBlueprints++; next(policy); continue;
                }
                if (compiled.isPresent() && preferred.isPresent()
                        && !NativeMiningBlueprint.signature(compiled.orElseThrow()).equals(NativeMiningBlueprint.signature(preferred.orElseThrow().opening()))) {
                    blueprintReason = "ACCEPTED_PROSPECT_CHANGED"; rejectedBlueprints++; next(policy); continue;
                }
                boolean overlapsField = compiled.filter(value -> !NativeMiningBlueprint.avoidsFields(value.layout(), input.fields().values())).isPresent();
                if (overlapsField) blueprintReason = "FIELD_COLUMN_CONFLICT source=" + selection.source() + " entrance=" + selection.entrance();
                if (compiled.isEmpty() || overlapsField) { rejectedBlueprints++; traceGate = "BLUEPRINT_REJECTED"; next(policy); continue; }
                target = selection; plan = compiled.orElseThrow(); departure = 0;
                departures = departures.stream().sorted(Comparator.comparingLong(value -> value.manhattanDistance(target.entrance()))).toList();
            }
            if (departure >= departures.size() && pendingOrigins.isEmpty() && retryOrigins.isEmpty()) { next(policy); continue; }
            var knowledge = KnownPedestrianRouteKnowledge.forSettlement(geometry, home, List.of())
                    .withTaskExclusions(plan.layout().cutSupports());
            var routeGeometry = knowledge.geometry(); var entrance = target.entrance();
            if (routeGeometry.supportExcluded(entrance) || routeGeometry.knowsSupport(entrance) && routeGeometry.clearanceKnown(entrance) && routeGeometry.blocked(entrance)) {
                rejectedTargets++; traceGate = "TARGET_KNOWN_BLOCKED"; next(policy); continue;
            }
            var retainedPending = Set.copyOf(pendingOrigins);
            var probes = new ArrayList<>(pendingOrigins); pendingOrigins.clear();
            while (probes.size() < MAX_PENDING_ORIGINS && (!retryOrigins.isEmpty() || departure < departures.size()))
                probes.add(retryOrigins.isEmpty() ? departure++ : retryOrigins.pollFirst());
            var pendingComponents = new HashMap<Object, Integer>();
            var waits = new ArrayList<PedestrianRouteRequest>(); boolean reachable = false;
            for (int n = 0; n < probes.size(); n++) {
                if (!budget.tryAcquire()) {
                    for (int unseen : probes.subList(n, probes.size())) {
                        if (retainedPending.contains(unseen)) pendingOrigins.add(unseen);
                        else retryOrigins.add(unseen);
                    }
                    break;
                }
                int index = probes.get(n); PedestrianRouteRequest request; PedestrianRouteResult result;
                try {
                    request = knowledge.routeRequest(departures.get(index), entrance, PedestrianRouteExtent.COMPLETE);
                    var component = PedestrianRoutePlanning.knownComponent(request.geometry(), request.start());
                    if (component.filter(rejectedComponents::contains).isPresent()) {
                        equivalentOrigins.remove(index); equivalentOriginsSkipped++; continue;
                    }
                    var representative = component.map(pendingComponents::get).orElse(null);
                    if (representative != null) {
                        var aliases = equivalentOrigins.computeIfAbsent(representative, ignored -> new TreeSet<>());
                        aliases.add(index);
                        var previous = equivalentOrigins.remove(index);
                        if (previous != null) aliases.addAll(previous);
                        equivalentOriginsSkipped++; continue;
                    }
                    result = KnownPedestrianNavigation.queryBetween(request.geometry(), request.start(), request.target());
                } catch (KnownPedestrianNavigation.RouteUnavailable blockedOrigin) {
                    routeReason = Objects.toString(blockedOrigin.getMessage(), ""); routeAwaitable = false;
                    rejectedRoutes++; retryEquivalentOrigins(index); PedestrianRoutePlanning.retireCompletedReadPhase(); continue;
                }
                routeReason = result.reason(); routeAwaitable = result.awaitable();
                traceGate = "ROUTE_" + result.status() + (result.awaitable() ? "_WAIT" : "_TERMINAL");
                if (result.status() == PedestrianRouteResult.Status.FOUND) {
                    if (plan.layout().preservesApproach(result.route())) { reachable = true; break; }
                    // A provider result must still respect the exact exclusion proof.
                    traceGate = "ENTRANCE_APPROACH_DEPENDS_ON_CUT";
                    rejectedRoutes++; retryEquivalentOrigins(index); PedestrianRoutePlanning.retireCompletedReadPhase(); continue;
                }
                if (result.awaitable()) {
                    pendingOrigins.add(index); waits.add(request);
                    PedestrianRoutePlanning.knownComponent(request.geometry(), request.start())
                            .ifPresent(component -> pendingComponents.putIfAbsent(component, index));
                } else {
                    rejectedRoutes++;
                    if (result.status() == PedestrianRouteResult.Status.NO_PATH || result.status() == PedestrianRouteResult.Status.UNKNOWN_GEOMETRY) {
                        PedestrianRoutePlanning.knownComponent(request.geometry(), request.start()).ifPresent(rejectedComponents::add);
                        equivalentOrigins.remove(index);
                    } else retryEquivalentOrigins(index);
                    PedestrianRoutePlanning.retireCompletedReadPhase();
                }
            }
            if (!reachable) {
                if (!waits.isEmpty()) {
                    // The existing wait index wakes on ANY delivered result.
                    // Declare dependencies only if no ready origin was selected.
                    waits.forEach(PedestrianRoutePlanning::await); return Optional.empty();
                }
                if (!pendingOrigins.isEmpty()) return Optional.empty(); // CPU budget, not an external wait.
                continue;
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
                var point = target.source();
                var additional = input.surveys().get(new Region(point.x() >> 4, point.z() >> 4));
                var sampled = Optional.ofNullable(additional).flatMap(tile -> tile.cellAt(point)).flatMap(cell -> cell.observedState())
                        .map(block -> new BlockExtraction.Block(block.kind(), block.properties()));
                String digest = sampled.isPresent() ? additional.sha256() : survey.data().sha256();
                site = new ExtractionSite(id, home, plan.layout(), Set.of(),
                        new ExtractionOrigin.Surveyed(survey.producer(), bootstrap.worldId(), digest, target, sampled));
            }
            plan.areas().forEach(value -> areas.put(value, input.rights().areas().get(value)));
            traceGate = "SURVEYED_FACE_SELECTED";
            return Optional.of(Optional.of(new ExtractionOwnerState.Pending(site, new SiteUseState.Operation(SiteUseState.Kind.EXTRACTION, site.id()), areas, predecessor)));
        }
        return Optional.empty();
    }
    private Optional<NativeMiningBlueprint.Plan> compile(FrontierWorldState current, DevelopmentGroundKnowledge knowledge,
            NativeMineralTarget selection, java.util.function.Consumer<String> refusal) {
        var reads = new HashSet<Region>();
        // Blueprint radius/provenance and entrance-height selection also read
        // these regions directly, outside the ground provider.
        reads.add(new Region(selection.source().x() >> 4, selection.source().z() >> 4));
        reads.add(new Region(selection.entrance().x() >> 4, selection.entrance().z() >> 4));
        KnownBlockGeometry<NavigationBlockState> recorded = point -> {
            reads.add(new Region(point.x() >> 4, point.z() >> 4));
            return knowledge.at(point);
        };
        var result = NativeMiningBlueprint.compile(new NativeMiningBlueprint.Input(current, input.rights(), recorded, input.surveys()),
                input.mines().owner().subject(), selection, refusal);
        if (result.isPresent()) surveyReads = Set.copyOf(reads);
        return result;
    }
    static Set<String> wantedProducts(Set<String> minerals, Map<String, Long> demand, Map<String, Long> remaining,
            OwnedProductionDemand.FuelProspect fuel) {
        var wanted = new HashSet<String>();
        for (var product : minerals)
            if (demand.getOrDefault(product, 0L) > remaining.getOrDefault(product, 0L)) wanted.add(product);
        if (fuel.needsSources(minerals, remaining))
            minerals.stream().filter(fuel.heatPerUnit()::containsKey).forEach(wanted::add);
        return Set.copyOf(wanted);
    }

    private boolean canExtend(ExtractionOwnerState.Source source) {
        // An unused soil or stone cell does not close a mine to further ore.
        // The owner retains every old cell/depletion record and refuses an
        // extension while a worker is operating in this source.
        return source.deposit().site().layout().cells().size() < input.geometry().bootstrap().ruleset().extraction().nativeSources().orElseThrow().maximumCellsPerSite()
                && input.mines().jobs().values().stream().flatMap(job -> job.work().stream()).noneMatch(work -> work.site().equals(source.deposit().site().id()));
    }
    private void retryEquivalentOrigins(int index) {
        var aliases = equivalentOrigins.remove(index);
        if (aliases != null) retryOrigins.addAll(aliases);
    }
    private void next(NativeMineralRules policy) {
        if (preferred.isPresent()) {
            if (target != null) PedestrianRoutePlanning.retireCompletedReadPhase();
            target = null; plan = null; candidate = candidates.size(); return;
        }
        // Failed blueprints never reached navigation; another CPU slice can
        // continue directly without publishing an empty route checkpoint.
        if (target != null) PedestrianRoutePlanning.retireCompletedReadPhase();
        target = null; plan = null; departure = 0; pendingOrigins.clear(); retryOrigins.clear(); equivalentOrigins.clear(); rejectedComponents.clear();
        if (++distance > policy.maximumInitialDepth() + 2) { distance = 1; if (++direction == OUTWARD.size()) { direction = 0; candidate++; } }
    }
}
