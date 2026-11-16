package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentExtraction;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Economic finite-source admission; progress survives route preparation waits.
 * Surveyed material is a forecast, never inventory or a command to mine. */
final class FrontierV3OwnedMining {
    private record Input(FrontierWorldState geometry, ExtractionOwnerState mines, SiteUseState rights,
            Map<SubjectId, ResourceFieldLayout> fields, FrontierV3OwnedManufacturing.Input manufacturing) { }
    private static final class Preparation {
        private static final List<FacilityFacing> OUTWARD = List.of(FacilityFacing.NORTH, FacilityFacing.EAST, FacilityFacing.SOUTH, FacilityFacing.WEST);
        final Input input;
        FrontierWorldState geometry;
        volatile FrontierWorldState latestGeometry;
        Map<String, Long> missing;
        List<NativeMineralProspects.Prospect> candidates;
        DevelopmentGroundKnowledge ground;
        List<SurfaceAnchor> departures;
        NativeMiningBlueprint.Plan plan;
        NativeMineralTarget target;
        int candidate, direction, distance = 1, departure;
        int rejectedBlueprints, rejectedRoutes;
        volatile ActivityTrace.Scope traceScope;
        String traceGate = "DEMAND_SELECTION";
        String routeReason = "";
        boolean routeAwaitable;
        List<String> requested = List.of();
        Preparation(Input input) { this.input = input; geometry = input.geometry(); latestGeometry = geometry; }
        Optional<Optional<ExtractionOwnerState.Pending>> advance() {
            var result = advanceStep();
            if (ActivityTrace.enabled(traceScope)) {
                var facts = new TreeMap<String, Object>();
                facts.put("requested", requested); facts.put("missing", missing == null ? Map.of() : missing);
                facts.put("candidates", candidates == null ? -1 : candidates.size()); facts.put("candidateCursor", candidate);
                facts.put("directionCursor", direction); facts.put("distance", distance); facts.put("departureCursor", departure);
                facts.put("blueprintsRejected", rejectedBlueprints); facts.put("routesRejected", rejectedRoutes);
                facts.put("routeReason", routeReason); facts.put("routeAwaitable", routeAwaitable);
                if (candidates != null && candidate < candidates.size()) facts.put("material", candidates.get(candidate).material().id());
                ActivityTrace.record(traceScope, null, "mining-selection", ActivityTrace.Kind.DECISION,
                        result.isEmpty() ? "PREPARING" : result.orElseThrow().isEmpty() ? "NO_CANDIDATE" : "OFFERED", traceGate,
                        "source-selection", input.manufacturing().tick(), input.mines().revision(), "", facts);
            }
            return result;
        }
        private Optional<Optional<ExtractionOwnerState.Pending>> advanceStep() {
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latestGeometry)) {
                PedestrianRoutePlanning.retireCompletedReadPhase();
                geometry = latestGeometry; target = null; plan = null; departure = 0;
                if (candidates != null) ground = new DevelopmentGroundKnowledge(geometry, LandUseExclusions.columns(geometry, input.fields()));
            }
            var bootstrap = geometry.bootstrap(); var policy = bootstrap.ruleset().extraction().nativeSources().orElseThrow(); var home = input.mines().owner().subject();
            if (candidates == null) {
                var demand = input.manufacturing().calculate(); missing = demand.rawShortfalls();
                requested = demand.requests().stream().map(value -> value.recipe().id().value() + ":" + value.inputsReady()).toList();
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
                try { knowledge.plannedBetween(departures.get(departure), target.entrance()); }
                catch (KnownPedestrianNavigation.RouteUnavailable wait) {
                    traceGate = "ROUTE_" + wait.status() + (wait.awaitable() ? "_WAIT" : "_TERMINAL");
                    routeReason = Objects.toString(wait.getMessage(), ""); if (routeReason.length() > 256) routeReason = routeReason.substring(0, 256);
                    routeAwaitable = wait.awaitable();
                    if (!wait.awaitable()) { PedestrianRoutePlanning.retireCompletedReadPhase(); departure++; rejectedRoutes++; }
                    return Optional.empty();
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
    private static final class Task {
        final Preparation cursor;
        final PedestrianPreparationWaitIndex.Key key;
        boolean waiting;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Optional<ExtractionOwnerState.Pending>>>> planning;
        CompletableFuture<PersistentExtraction.Receipt> delivery;
        Task(Input input) {
            cursor = new Preparation(input);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.mines().owner().subject()),
                    new io.farfrontier.palemirror.frontier.v3.api.CommandId("executor:mineral-source-admission"));
        }
    }
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final List<FrontierV3SecurityOwners.ExtractionHandle> homes;
    private final Map<SubjectId, Task> tasks = new HashMap<>();
    private final Map<SubjectId, Long> nextReview = new HashMap<>();
    private final FrontierV3OwnedMiningSources sources;
    private final FrontierV3OwnedMiningWork work;
    FrontierV3OwnedMiningSources sources() { return sources; }
    FrontierV3OwnedMining(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
        homes = bindings.extractions().values().stream().sorted(Comparator.comparing(value -> value.owner.subject())).toList();
        sources = new FrontierV3OwnedMiningSources(bootstrap, bindings, system, ready); work = new FrontierV3OwnedMiningWork(bootstrap, bindings, residents, system, ready);
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, int index) {
        var home = homes.get(index); var state = home.state().orElse(null); var land = bindings.land().orElse(null);
        if (home.failed() || land != null && land.failed()) throw new IllegalStateException("mining/land owner stopped");
        if (state == null || land == null || land.state().isEmpty()) return;
        sources.advance(level, home); work.advance(level, environment, home); var id = home.owner.subject(); var task = tasks.get(id); long tick = level.getGameTime();
        if (task != null) {
            task.cursor.latestGeometry = environment.geometry();
            task.cursor.traceScope = FrontierV3ActivityTrace.scope(level, id);
            if (task.delivery != null) {
                if (!task.delivery.isDone()) return;
                if (task.delivery.isCompletedExceptionally()) { tasks.remove(id); nextReview.remove(id); return; }
                var receipt = task.delivery.join(); if (!receipt.accepted()) nextReview.remove(id);
                admission(task, receipt.state(), receipt.accepted() ? "ACCEPTED" : "OWNER_REFUSED");
                home.published(new PersistentExtraction.Projection(receipt.state().revision(), receipt.state())); tasks.remove(id); return;
            }
            if (task.waiting && !FrontierV3ResidentNavigation.nativeReady(task.key)) return;
            task.waiting = false;
            if (task.planning == null) {
                var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(task.key);
                environment.<PedestrianRoutePlanning.Prepared<Optional<Optional<ExtractionOwnerState.Pending>>>>prepareOwnerSlices(task.key.owner(), ScheduledExecutionUrgency.ORDINARY,
                        () -> FrontierV3ResidentNavigation.captureStep(view, reads, () -> ImmutablePlanningScope.within(task.cursor::advance)))
                        .ifPresent(future -> { task.planning = future; future.whenComplete((ignored, error) -> ready.run()); });
                return;
            }
            if (!task.planning.isDone()) return;
            var step = task.planning.join(); task.planning = null;
            if (step.observation().result().isEmpty()) {
                if (step.observation().requests().isEmpty()) FrontierV3ResidentNavigation.retainNativeReads(task.key, step);
                else { task.waiting = true; FrontierV3ResidentNavigation.awaitNative(task.key, step, ready); }
                return;
            }
            var selected = step.observation().result().orElseThrow();
            FrontierV3ResidentNavigation.releaseNative(task.key);
            String invalid = !state.sourceDeclarations().equals(task.cursor.input.mines().sourceDeclarations()) ? "SOURCE_DECLARATIONS_CHANGED"
                    : state.pending().isPresent() ? "PENDING_OFFER"
                    : selected.filter(value -> !NativeMiningBlueprint.avoidsFields(value.site().layout(), bindings.managedFields().values())).isPresent() ? "FIELD_COLUMN_CONFLICT" : "";
            if (!invalid.isEmpty()) {
                admission(task, state, invalid);
                tasks.remove(id); nextReview.remove(id); return;
            }
            nextReview.put(id, tick + bootstrap.ruleset().extraction().reviewTicks());
            if (selected.isEmpty()) { tasks.remove(id); return; }
            task.delivery = AskPattern.<PersistentExtraction.Command, PersistentExtraction.Receipt>ask(home.actor,
                    reply -> new PersistentExtraction.Offer(task.cursor.input.mines().sourceDeclarations(), selected.orElseThrow(), nextReview.get(id), reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            task.delivery.whenComplete((ignored, error) -> ready.run()); return;
        }
        if (state.pending().isPresent() || tick < Math.max(state.nextReviewTick(), nextReview.getOrDefault(id, 0L))) return;
        var stock = bindings.resources().get(id); var household = bindings.activities().get(id);
        if (stock == null || stock.state().isEmpty() || household == null || household.state().isEmpty()) return;
        var living = new ArrayList<ResidentProfile>();
        for (var actor : household.state().orElseThrow().people().keySet()) {
            var resident = residents.get(actor); if (resident == null || resident.authorityView().isEmpty()) return;
            var authority = resident.authorityView().orElseThrow().state(); if (authority.alive()) living.add(authority.profile().orElseThrow());
        }
        var stations = bindings.stations().values().stream().filter(value -> value.stock.owner.equals(stock.owner)).flatMap(value -> value.state().stream()).toList();
        var containers = stock.sources.values().stream().filter(value -> value.surface().status() == ContainerSurfaceStatus.ACTIVE).map(ResourceStockGenesis.Source::container).toList();
        tasks.put(id, new Task(new Input(environment.geometry(), state, land.state().orElseThrow().rights(), bindings.managedFields(),
                FrontierV3OwnedManufacturing.capture(bootstrap, bindings, id, stock.state().orElseThrow(), containers, household.state().orElseThrow(), stations, living, tick))));
    }
    private static void admission(Task task, ExtractionOwnerState current, String reason) {
        ActivityTrace.record(task.cursor.traceScope, null, "mining-admission", ActivityTrace.Kind.DECISION,
                reason.equals("ACCEPTED") ? "ACCEPTED" : "DISCARDED", reason, "source-admission", task.cursor.input.manufacturing().tick(), current.revision(), "",
                Map.of("preparedRevision", task.cursor.input.mines().revision(), "currentRevision", current.revision()));
    }
}
