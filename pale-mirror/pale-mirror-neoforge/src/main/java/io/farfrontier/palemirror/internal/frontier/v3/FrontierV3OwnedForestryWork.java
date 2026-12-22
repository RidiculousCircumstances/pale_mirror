package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.ForestTree;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TreeFelling;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TreeId;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TreeReference;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockWorkAccess;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Forestry's ready adapter. Shared body, item, stock and navigation ports
 * execute its retained tree job; economic staffing supplies actual demand. */
final class FrontierV3OwnedForestryWork {
    private record Person(ResidentAuthorityState authority, ActorBodyOwnerState body, ActorActuationFacts facts, boolean hot, Optional<OwnedWorkEffect.ColdResult> cold) { }
    private record Tool(ExactEquipmentState state, EquipmentContainerMove.Source storage, EquipmentContainerMove.Storage returning, boolean hot, boolean cold) { }
    private record Input(FrontierWorldState geometry, ForestryOwnerState forest, SettlementEconomyState economy, List<Person> people, List<Tool> tools, SettlementActivityState household, ResourceStockState stock,
        List<ContainerRecord> stores, Set<TreeContact> rejected, Set<TreeId> exhausted, long tick) { }
    private record TreeContact(TreeId tree, SurfaceAnchor station) { }
    private record TriedApproaches(SubjectId job, TreeId tree, long day, Set<SurfaceAnchor> stations) { }
    private record AlternateApproach(ForestryJob expected, RouteWork<SurfaceAnchor> preparation) { }
    private record ExitCheck(TreeFelling felling, RouteWork<SurfaceAnchor> preparation, ExitPreparation check) { }
    private record NextSource(Optional<ForestryJob.Work> work, Map<TreeId, ForestryOwnerState.Source> examined) {
        NextSource { examined = Map.copyOf(examined); }
    }
    private record NextTree(ActorExecutionId execution, SurfaceAnchor departure, Set<TreeId> catalog, List<SourceProductionRequest> sourceRequests, RouteWork<NextSource> preparation, NextTreePreparation selection) { }

    private static final class RouteWork<T> {
        private final PedestrianPreparationWaitIndex.Key key;
        private final java.util.function.Function<FrontierWorldState, Optional<Optional<T>>> slice;
        private CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Optional<T>>>> future;
        private Optional<Optional<T>> result = Optional.empty();
        private boolean waiting, movementService;

        RouteWork(ScheduledExecutionOwner owner, SubjectId visit, String leg,
                java.util.function.Function<FrontierWorldState, Optional<Optional<T>>> slice) {
            this.slice = slice;
            key = new PedestrianPreparationWaitIndex.Key(owner,
                    new CommandId("executor:forestry/" + leg + "/" + visit.value().replace(':', '/')));
        }

        Optional<Optional<T>> advance(FrontierV3ResidentEnvironment environment, boolean movementRequired, Runnable wake) {
            if (result.isPresent()) return result;
            if (future != null && future.isDone()) {
                FrontierV3DelayTrace.observed(future);
                var step = future.join();
                future = null;
                result = step.observation().result();
                if (result.isPresent()) FrontierV3ResidentNavigation.releaseNative(key);
                else waiting = FrontierV3ResidentNavigation.awaitNative(key, step, wake);
            }
            if (result.isEmpty() && future == null && (!waiting || movementRequired && !movementService
                    || FrontierV3ResidentNavigation.nativeReady(key))) {
                var view = PedestrianRoutePlanning.readView();
                var reads = FrontierV3ResidentNavigation.nativeReads(key);
                var geometry = environment.geometry();
                java.util.function.Supplier<Optional<Optional<T>>> calculation = () -> slice.apply(geometry);
                environment.prepareAssignedSlices(key.owner(), key.command(), ScheduledExecutionUrgency.ORDINARY,
                        () -> FrontierV3ResidentNavigation.captureStep(view, reads, () -> ImmutablePlanningScope.within(
                                () -> movementRequired ? PedestrianRoutePlanning.forMovementExecution(calculation) : calculation.get())))
                        .ifPresent(value -> {
                            future = value;
                            movementService = movementRequired;
                            waiting = false;
                            value.whenComplete((ignored, error) -> wake.run());
                        });
            }
            return result;
        }

        Map<String, Object> observation() {
            return Map.of("future", future == null ? "NONE" : future.isDone() ? "READY" : "RUNNING",
                    "waiting", waiting, "route", FrontierV3ResidentNavigation.diagnostic(key, 2));
        }

        void clear() {
            if (future != null) future.cancel(false);
            FrontierV3ResidentNavigation.releaseNative(key);
        }
    }


    private static Optional<Optional<SurfaceAnchor>> workContact(KnownPedestrianRouteKnowledge knowledge, SubjectId settlement,
            SurfaceAnchor departure, List<SurfaceAnchor> candidates) {
        if (candidates.isEmpty()) return Optional.of(Optional.empty());
        try {
            var request = knowledge.localPlaceRequest(settlement, departure, candidates, PedestrianRouteExtent.ACTIVITY_SEGMENT);
            return Optional.of(KnownPedestrianNavigation.approach(request).destination());
        } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
            // A failed tree or a continuation with a tool can move on to another
            // candidate when this one needs scouting. Keep a live calculation's cursor.
            return unavailable.awaitable() && unavailable.status() != PedestrianRouteResult.Status.UNKNOWN_GEOMETRY
                    ? Optional.empty() : Optional.of(Optional.empty());
        }
    }
    /** A selected work contact must survive the exact cut, just as its exit proof requires. */
    static boolean stableWorkStation(KnownPedestrianRouteKnowledge knowledge, TreeFelling felling, SurfaceAnchor point) {
        return knowledge.clearStation(point) && retainedWorkSupport(knowledge, felling, point);
    }
    private static boolean retainedWorkSupport(KnownPedestrianRouteKnowledge knowledge, TreeFelling felling, SurfaceAnchor point) {
        return ExitPreparation.stableFooting(knowledge, point)
                && felling.batch().effects().stream().noneMatch(effect -> effect.target().equals(point.support()));
    }
    record ContactSurvey(SubjectId tool, TreeReference tree,
            Map<PedestrianGeometryRevision.Region, Set<BlockPosition>> missing, Object revision) {
        static Optional<ContactSurvey> from(SubjectId tool, TreeReference tree, BlockWorkAccess.Assessment access,
                KnownPedestrianRouteKnowledge knowledge) {
            return access.coverageComplete() ? Optional.empty() : Optional.of(new ContactSurvey(tool, tree,
                    access.missingGeometry(), knowledge.stationRevision(access.missingGeometry().keySet())));
        }
    }
    private record Result(Optional<ForestryJob> job, Set<TreeId> explorationSources, Optional<ContactSurvey> contactSurvey) {
        Result(Optional<ForestryJob> job) { this(job, Set.of(), Optional.empty()); }
        Result { explorationSources = Set.copyOf(explorationSources); }
    }
    /** A geometry publication is a real external wait; no worker or tree is
     * reserved before the refreshed contact is positively checked. */
    static final class ContactSurveyWork {
        enum State { PENDING, READY, FAILED }
        final ContactSurvey request;
        private final Map<PedestrianGeometryRevision.Region, CompletableFuture<FrontierV3NavigationTerrain.Prospect>> surveys = new HashMap<>();
        ContactSurveyWork(ContactSurvey request) { this.request = request; }
        boolean terminal() {
            return surveys.values().stream().anyMatch(CompletableFuture::isCompletedExceptionally)
                    || surveys.size() == request.missing().size() && surveys.values().stream().allMatch(CompletableFuture::isDone);
        }
        State advance(java.util.function.BiFunction<PedestrianGeometryRevision.Region, Set<BlockPosition>,
                Optional<CompletableFuture<FrontierV3NavigationTerrain.Prospect>>> submit, Runnable wake) {
            if (surveys.values().stream().anyMatch(CompletableFuture::isCompletedExceptionally)) return State.FAILED;
            for (var entry : request.missing().entrySet()) if (!surveys.containsKey(entry.getKey())) {
                submit.apply(entry.getKey(), entry.getValue()).ifPresent(future -> {
                    surveys.put(entry.getKey(), future);
                    future.whenComplete((ignored, failure) -> wake.run());
                });
            }
            if (surveys.values().stream().anyMatch(CompletableFuture::isCompletedExceptionally)) return State.FAILED;
            return terminal() ? State.READY : State.PENDING;
        }
    }
    /** One exhausted candidate pass permits exploration of one alternative. It
     * does not certify current unreachability or grant depletion/work/land rights.
     * The first pending admission or changed source catalog consumes this hint. */
    static final class Discovery {
        private final Map<TreeId, ForestryOwnerState.Source> sources;
        private final Set<TreeId> explorationSources, catalog;
        private boolean consumed;
        Discovery(ForestryOwnerState forest, Map<TreeId, ForestryOwnerState.Source> sources, Set<TreeId> explorationSources) {
            this.sources = Map.copyOf(sources); this.explorationSources = Set.copyOf(explorationSources);
            catalog = Set.copyOf(forest.sources().keySet());
        }
        Set<TreeId> current(ForestryOwnerState forest) {
            // A pending admission consumes the pass permanently, including a
            // later rejected offer. A completed admission also changes catalog.
            if (forest.pending().isPresent() || !catalog.equals(forest.sources().keySet())) consumed = true;
            if (consumed) return Set.of();
            return explorationSources.stream().filter(id -> {
                var source = sources.get(id);
                return source != null && source.equals(forest.sources().get(id))
                        && forest.jobs().values().stream().flatMap(job -> job.work().stream())
                                .noneMatch(work -> work.felling().tree().equals(source.tree().reference()));
            }).collect(java.util.stream.Collectors.toUnmodifiableSet());
        }
    }

    private static final class Preparation {
        final Input input;
        volatile FrontierWorldState latestGeometry;
        FrontierWorldState geometry;
        List<Person> people;
        List<Tool> tools;
        List<ForestryOwnerState.Source> trees;
        List<ForestryOwnerState.Source> rankedTrees;
        KnownPedestrianRouteKnowledge knowledge;
        PedestrianContactSet pickups;
        SurfaceAnchor pickup;
        SurfaceAnchor rankedFrom;
        int person, tool, treeIndex;
        final Set<TreeId> explorationSources = new HashSet<>();
        Optional<ContactSurvey> contactSurvey = Optional.empty();
        boolean mixedGeometry;
        volatile ActivityTrace.Scope traceScope;
        String traceGate = "FILTERING", routeReason = "", traceSource = "", traceTool = "";
        boolean traceSourceCold, traceWorkerHot, traceSourceNative;
        boolean toolRouteReady, contactCoverageComplete;
        int observedContacts = -1;
        String traceWorkContact = "";
        String traceWorker = "";
        final TimberProductionRequests.Selection selectedSources;
        Preparation(Input input) { this.input = input; geometry = input.geometry(); latestGeometry = geometry;
            selectedSources = TimberProductionRequests.select(input.stock(), input.forest()); }
        Optional<Result> advance() {
            var result = advanceStep();
            if (ActivityTrace.enabled(traceScope)) {
                var facts = new TreeMap<String, Object>();
                facts.put("peopleEligible", people == null ? -1 : people.size()); facts.put("tools", input.tools().size());
                facts.put("trees", trees == null ? -1 : trees.size()); facts.put("personCursor", person); facts.put("toolCursor", tool);
                facts.put("treeCursor", treeIndex);
                facts.put("allocationSequence", input.stock().allocations().sequence());
                facts.put("rawRequirements", input.stock().allocations().rawRequirements());
                facts.put("acceptedItems", selectedSources.availableItems());
                facts.put("routeReason", routeReason); facts.put("source", traceSource); facts.put("tool", traceTool);
                facts.put("worker", traceWorker); facts.put("workerHot", traceWorkerHot); facts.put("sourceNative", traceSourceNative);
                facts.put("sourcePermitsCold", traceSourceCold); facts.put("explorationSources", result.map(Result::explorationSources).orElse(Set.of()));
                facts.put("mixedGeometry", mixedGeometry); facts.put("exhaustedSourceCandidates", explorationSources.size());
                facts.put("toolRouteReady", toolRouteReady); facts.put("workContact", traceWorkContact);
                facts.put("observedContacts", observedContacts); facts.put("contactCoverageComplete", contactCoverageComplete);
                ActivityTrace.record(traceScope, result.flatMap(Result::job).map(job -> job.admission().successor()).orElse(null),
                        "forestry-work-selection", ActivityTrace.Kind.DECISION,
                        result.isEmpty() ? "PREPARING" : result.orElseThrow().job().isPresent() ? "OFFERED" : "NO_CANDIDATE",
                        traceGate, "worker-selection", input.tick(), input.forest().revision(), "", facts);
            }
            return result;
        }
        private void resetContacts() {
            knowledge = null;
            pickups = null;
            pickup = null;
        }
        private Optional<Result> nextTool() {
            tool++;
            treeIndex = 0;
            rankedTrees = null;
            resetContacts();
            return Optional.empty();
        }
        private Optional<Result> advanceStep() {
            var rules = input.geometry().bootstrap().ruleset(); var home = input.forest().owner().subject();
            if (selectedSources.availableItems().isEmpty()) {
                traceGate = "NO_TIMBER_DEMAND";
                return Optional.of(new Result(Optional.empty()));
            }
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latestGeometry)) {
                geometry = latestGeometry; resetContacts(); contactSurvey = Optional.empty(); mixedGeometry = true;
            }
            if (people == null) {
                people = input.people().stream().filter(value -> (value.hot() || value.cold().isPresent()) && value.authority().alive()
                        && input.economy().permissions().permits(ResidentWorkKind.FORESTRY, value.authority().owner().subject())
                        && value.authority().current().isEmpty() && value.authority().pending().isEmpty() && value.authority().continuations().isEmpty()
                        && !input.forest().jobs().containsKey(value.authority().owner().subject())
                        && OrdinaryWorkReadiness.admission(rules, input.household(), value.authority().profile().orElseThrow(), input.tick()).permitted()).sorted(Comparator.comparing(value -> value.authority().owner().subject())).toList();
                var occupied = input.forest().jobs().values().stream().flatMap(value -> value.work().stream()).map(work -> work.felling().tree().id()).collect(java.util.stream.Collectors.toSet());
                trees = input.forest().sources().values().stream().filter(value -> value.tree().remaining() > 0 && value.tree().remaining() <= rules.forestry().cargoItems()
                        && selectedSources.quotedTrees().contains(value.tree().reference())
                        && !occupied.contains(value.tree().declaration().id()) && !input.exhausted().contains(value.tree().declaration().id())).sorted(Comparator.comparing(value -> value.tree().declaration().id())).toList();
                tools = input.tools().stream().filter(value -> selectedSources.quotedTools().contains(value.state().owner().subject())).toList();
                return Optional.empty();
            }
            if (person >= people.size() || trees.isEmpty() || input.forest().jobs().size() >= rules.forestry().workersPerSettlement()) {
                traceGate = person >= people.size() ? "WORKERS_EXHAUSTED" : trees.isEmpty() ? "NO_AVAILABLE_TREE" : "WORKER_LIMIT";
                return Optional.of(new Result(Optional.empty(), person >= people.size() && !people.isEmpty() ? explorationSources : Set.of(), contactSurvey));
            }
            if (tools.isEmpty()) { traceGate = "NO_SELECTED_TOOL_AVAILABLE"; return Optional.of(new Result(Optional.empty())); }
            if (tool >= tools.size()) { person++; tool = 0; treeIndex = 0; resetContacts(); return Optional.empty(); }
            var worker = people.get(person); var source = tools.get(tool); var item = source.state();
            toolRouteReady = false; routeReason = "";
            traceTool = item.lastItem().itemKind();
            traceWorker = worker.authority().owner().subject().value(); traceWorkerHot = worker.hot();
            if (!(source.hot() || source.cold()) || item.retired() || item.nativePending() || item.reservation().isPresent()
                    || !(item.item().custody() instanceof InventoryCustody.ContainerSlot slot) || !slot.containerId().equals(source.storage().container().id())
                    || !rules.tools().serviceable(item.item(), rules.forestry().tool())) { traceGate = "TOOL_UNAVAILABLE"; return nextTool(); }
            boolean selectedTool = TimberProductionRequests.read(input.stock(), input.forest()).stream()
                    .map(request -> (TimberProductionWitness) request.witness())
                    .anyMatch(witness -> TimberProductionRequests.canExecute(witness, worker.authority().profile().orElseThrow(), item.item(), rules));
            if (!selectedTool) { traceGate = "NO_SELECTED_SOURCE_BINDING"; return nextTool(); }
            var declared = EquipmentSourceAccess.pickup(source.storage(), item.item(), input.geometry().bootstrap());
            if (declared.isEmpty()) { traceGate = "NO_PICKUP_CONTACT"; return nextTool(); }
            var declaredEndpoint = declared.orElseThrow();
            var returnEndpoint = source.returning().container().storage().orElseThrow().endpoint();
            var returnSlot = slot.containerId().equals(returnEndpoint.containerId()) ? slot : new InventoryCustody.ContainerSlot(returnEndpoint.containerId(), 0);
            if (knowledge == null) {
                var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, home, worker.body().body().location().supportingSurface()));
                passages.addAll(ShipmentEndpointComposition.passages(geometry, declaredEndpoint));
                knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, worker.authority().profile().orElseThrow(), worker.facts(), passages);
            }
            var budget = PreparationSliceBudget.bounded(24);
            traceGate = "TOOL_ROUTE";
            if (pickup == null) {
                if (pickups == null) pickups = new PedestrianContactSet(EquipmentSourceAccess.pickupContacts(
                        source.storage(), declaredEndpoint));
                if (!pickups.advance(knowledge::clearStation, budget)) return Optional.empty();
                var targets = pickups.targets();
                if (targets.isEmpty()) return nextTool();
                try {
                    var request = knowledge.localPlaceRequest(home, worker.facts().location().supportingSurface(), targets, PedestrianRouteExtent.ACTIVITY_SEGMENT);
                    pickup = KnownPedestrianNavigation.approach(request).destination().orElseThrow();
                }
                catch (KnownPedestrianNavigation.RouteUnavailable wait) {
                    routeReason = wait.status() + ":" + Objects.toString(wait.getMessage(), "");
                    if (!wait.awaitable()) return nextTool();
                    return Optional.empty();
                }
            }
            if (rankedTrees == null || !pickup.equals(rankedFrom)) {
                var selected = trees.stream().filter(candidate -> selectedSources.maximumLogs(worker.authority().profile().orElseThrow(), item.item(), rules, candidate.tree()) > 0).toList();
                rankedTrees = FrontierV3ForestryRanking.rankTrees(rules, selected, item.item(), worker.hot(), pickup, home,
                        input.stock(), input.stores(), selectedSources.availableItems());
                rankedFrom = pickup;
                treeIndex = 0;
            }
            if (treeIndex >= rankedTrees.size()) return nextTool();
            var endpoint = declaredEndpoint.withStation(pickup);
            toolRouteReady = true;
            var controller = input.forest().owner(); var acquire = new ResidentAuthorityChange.Acquire(worker.authority().owner(),
                    new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, worker.authority().acceptedSequences().getOrDefault(controller, 0L) + 1),
                    worker.authority().generation(), Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.FORESTRY, input.forest().jobId(input.forest().workSequence() + 1),
                        ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            traceGate = "TREE_CONTACT";
            // The first leg ends at the tool. The retained job prepares its
            // approach to the tree while the resident walks to this pickup.
            while (treeIndex < rankedTrees.size() && budget.tryAcquire()) {
                var candidate = rankedTrees.get(treeIndex++);
                var selected = candidate.tree();
                int logs = Math.min(TreeFelling.affordableLogs(selected, item.item(), rules),
                        selectedSources.maximumLogs(worker.authority().profile().orElseThrow(), item.item(), rules, selected));
                traceSource = selected.declaration().id().value().toString();
                traceSourceCold = candidate.surface().filter(value -> value.permitsCold(selected)).isPresent();
                traceSourceNative = candidate.surface().filter(value -> !value.cold() && value.loading().isEmpty()).isPresent();
                var felling = TreeFelling.prepareKnown(selected, acquire.successor(), pickup, acquire.successor().activityOwnerId().value(),
                        rules.forestry(), logs);
                traceWorkContact = felling.batch().contact().toString();
                var access = knowledge.interactionAccess(felling.batch().contact(),
                        io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN);
                contactCoverageComplete = access.coverageComplete();
                observedContacts = access.candidates().size();
                var station = access.candidates().stream().filter(point -> stableWorkStation(knowledge, felling, point))
                        .filter(point -> !input.rejected().contains(new TreeContact(selected.declaration().id(), point)))
                        .min(Comparator.comparingLong(point -> point.support().manhattanDistance(pickup.support())));
                if (station.isPresent())
                    return offer(rules, worker, item, endpoint, returnEndpoint, returnSlot, acquire, candidate, station.orElseThrow(), logs);
                if (!access.coverageComplete()) {
                    if (contactSurvey.isEmpty()) contactSurvey = ContactSurvey.from(item.owner().subject(), selected.reference(), access, knowledge);
                } else explorationSources.add(selected.declaration().id());
            }
            return Optional.empty();
        }

        private Optional<Result> offer(FrontierRuleset rules, Person worker, ExactEquipmentState item,
                ShipmentEndpoint endpoint, ShipmentEndpoint returnEndpoint, InventoryCustody.ContainerSlot returnSlot,
                ResidentAuthorityChange.Acquire acquire, ForestryOwnerState.Source selected, SurfaceAnchor station, int logs) {
            var controller = input.forest().owner();
            traceSource = selected.tree().declaration().id().value().toString();
            var claim = new ExactEquipmentChange.Reserve(item.owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.EQUIPMENT_RESERVE,
                    item.acceptedSequences().getOrDefault(controller, 0L) + 1), item.revision(), item.item(), acquire, endpoint);
            var felling = TreeFelling.prepareKnown(selected.tree(), acquire.successor(), station, acquire.successor().activityOwnerId().value(), rules.forestry(), logs);
            long units = 0;
            for (var effect : felling.batch().effects()) {
                var definition = rules.workCatalog().require(effect.definition().before().kind(), WorkOperation.EXTRACT);
                if (definition.capability() != HumanCapability.EXTRACTION) throw new IllegalArgumentException("tree labour has another declared capability");
                units = Math.addExact(units, definition.workUnits());
            }
            traceGate = "OFFER_READY"; routeReason = "";
            var work = new ForestryJob.Work(felling, 0, WorkProgress.pending(units, input.tick()), Optional.empty(), Optional.empty());
            return Optional.of(new Result(Optional.of(new ForestryJob(acquire, ForestryJob.Phase.ADMITTING, claim, returnEndpoint, returnSlot, Optional.empty(), Optional.of(work),
                    Optional.empty(), Optional.empty(), worker.body().body().location().supportingSurface(), Optional.empty(), 1, input.tick())
                    .withSourceUse(selectedSources.forTree(worker.authority().profile().orElseThrow(), item.item(), rules, selected.tree()).orElseThrow().use()))));
        }
    }
    private static final class Home {
        Preparation preparation;
        Discovery discovery;
        ContactSurveyWork contactSurvey;
        ContactSurvey completedContactSurvey;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Result>>> planning;
        final PedestrianPreparationWaitIndex.Key key;
        final Runnable ready;
        boolean admissionRetired;
        final FrontierV3PreparationContinuation preparationWait = new FrontierV3PreparationContinuation();
        volatile ActivityTrace.Scope continuationTraceScope;
        Home(CanonicalOwnerId owner, Runnable ready) {
            this.ready = ready;
            continuations = FrontierV3ActivityContinuations.traced(owner, "forestry-continuations", () -> continuationTraceScope);
            routeContinuations = FrontierV3ActivityContinuations.traced(owner, "forestry-route", () -> continuationTraceScope);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, owner.subject()),
                    new CommandId("executor:forestry-selection/" + owner.subject().value().replace(':', '/')));
        }
        CompletableFuture<PersistentForestry.Receipt> delivery;
        java.util.function.Function<org.apache.pekko.actor.typed.ActorRef<PersistentForestry.Receipt>, PersistentForestry.Command> retry;
        FrontierV3OwnedCargo cargo;
        final Map<SubjectId, FrontierV3OwnedActivityNavigation> navigation = new HashMap<>();
        final Map<SubjectId, FrontierV3OwnedEquipmentExecutor> equipment = new HashMap<>();
        final Map<SubjectId, FrontierV3OwnedEquipmentReceiving> returning = new HashMap<>();
        final Map<TreeContact, FrontierV3RejectedApproach> rejected = new HashMap<>();
        final Map<TreeId, Long> exhausted = new HashMap<>();
        final Map<SubjectId, TriedApproaches> triedApproaches = new HashMap<>();
        final Map<SubjectId, AlternateApproach> alternateApproaches = new HashMap<>();
        final Map<SubjectId, ExitCheck> exitChecks = new HashMap<>();
        final Map<SubjectId, NextTree> nextTrees = new HashMap<>();
        final Map<SubjectId, ResourceStockColdChange.Transfer> coldStock = new HashMap<>();
        final Map<SubjectId, UUID> coldWork = new HashMap<>();
        final Map<SubjectId, ColdEquipmentUse.Prepared> coldTools = new HashMap<>();
        Optional<UUID> cancelledTicket = Optional.empty(); UUID cancelledIntent;

        final FrontierV3ActivityContinuations continuations;
        final FrontierV3ActivityContinuations routeContinuations;
        final FrontierV3FairTurn<SubjectId> workTurns = new FrontierV3FairTurn<>();
        void wake(ActorExecutionId execution) {
            if (continuations.signal(execution)) ready.run();
        }
        private record HandoffAttempt(ForestryJob job, long accessSequence, long bodySequence, long authorityGeneration,
                Optional<ActorContainerItemOrder> receiver, DepositTransfer prepared) { }
        final Map<SubjectId, HandoffAttempt> reviewedHandoffs = new HashMap<>();
        int nativeCursor;
        long nextPlan;
    }
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final Map<SubjectId, Home> homes = new HashMap<>();
    FrontierV3OwnedForestryWork(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
        bindings.forestries().values().forEach(owner -> owner.sourcePursuits = () -> sourcePursuits(owner));
    }
    private List<SourceProductionPursuit> sourcePursuits(FrontierV3SecurityOwners.ForestryHandle owner) {
        var state = owner.state().orElse(null); var resources = bindings.resources().get(owner.owner.subject());
        if (state == null || resources == null || resources.state().isEmpty()) return List.of();
        var requests = TimberProductionRequests.read(resources.state().orElseThrow(), state);
        var home = homes.get(owner.owner.subject());
        var result = new ArrayList<SourceProductionPursuit>();
        for (var request : requests) {
            var selected = ProductionMaterialProgramme.Source.of(request);
            for (var job : state.jobs().values()) {
                boolean unloading = job.phase() == ForestryJob.Phase.DRAIN || job.phase() == ForestryJob.Phase.TO_STORE || job.phase() == ForestryJob.Phase.DEPOSIT;
                boolean productive = switch (job.phase()) {
                    case ADMITTING, RESERVING_TOOL, TO_TOOL, TAKE_TOOL, TO_TREE, WORK, EFFECT, ACKNOWLEDGE -> true;
                    default -> false;
                };
                if (unloading) {
                    var economy = bindings.economies().get(owner.owner.subject()); var tool = bindings.equipment().get(job.toolClaim().target().subject());
                    productive = economy != null && economy.state().isPresent() && tool != null && tool.state().isPresent()
                            && ForestryWorkReview.canResumeAfterDeposit(bootstrap.ruleset(), state, job, economy.state().orElseThrow(),
                                    tool.state().orElseThrow(), resources.state().orElseThrow());
                }
                if (!productive || job.work().isEmpty() || job.work().orElseThrow().completed().isPresent()) continue;
                job.sourceUse().filter(selected::accepts).ifPresent(use -> result.add(new SourceProductionPursuit(request,
                        Optional.of(job.admission().successor()), Optional.of(use), Optional.empty(), unloading ? "RETAINED_CUT_AWAITING_CARGO" : "ACTIVE")));
            }
            if (home == null || home.admissionRetired || home.preparation == null
                    || !TimberProductionRequests.read(home.preparation.input.stock(), home.preparation.input.forest()).contains(request)) continue;
            home.preparationWait.observation().filter(observation -> !observation.state().equals("FAILED") && !observation.state().equals("CANCELLED"))
                    .ifPresent(observation -> result.add(new SourceProductionPursuit(request, Optional.empty(), Optional.empty(), Optional.of(observation.condition()), observation.state())));
        }
        return List.copyOf(result);
    }

    Set<TreeId> explorationSources(ForestryOwnerState forest) {
        var home = homes.get(forest.owner().subject());
        if (home == null) return Set.of();
        if (home.discovery == null) return Set.copyOf(home.exhausted.keySet());
        var failed = home.discovery.current(forest);
        if (failed.isEmpty()) home.discovery = null;
        var unavailable = new HashSet<>(home.exhausted.keySet());
        unavailable.addAll(failed);
        return Set.copyOf(unavailable);
    }

    Map<String, Object> routeStatus(SubjectId id) {
        var home = homes.get(id);
        if (home == null) return Map.of();
        return Map.of("waiting", home.preparationWait.awaitingInputs(), "planning", home.planning != null,
                "routeWait", FrontierV3ResidentNavigation.diagnostic(home.key));
    }

    void adoptCompleted(ServerLevel level, FrontierV3SecurityOwners.ForestryHandle owner) {
        var home = homes.get(owner.owner.subject()); var resources = bindings.resources().get(owner.owner.subject());
        if (home != null && resources != null && resources.state().isPresent()) adoptCompleted(level, owner, resources, home);
    }
    private boolean adoptCompleted(ServerLevel level, FrontierV3SecurityOwners.ForestryHandle owner,
            FrontierV3SecurityOwners.ResourceHandle resources, Home home) {
        boolean replyOnly = home.delivery != null;
        if (home.delivery != null && home.delivery.isDone()) {
            if (home.delivery.isCompletedExceptionally()) {
                send(home, owner, Objects.requireNonNull(home.retry));
            } else {
                var result = home.delivery.join(); owner.published(new PersistentForestry.Projection(result.state().revision(), result.state()));
                if (home.cancelledIntent != null && result.state().jobs().values().stream().flatMap(job -> job.work().stream()).noneMatch(work -> work.execution().filter(value -> value.intent().equals(home.cancelledIntent)).isPresent())) {
                    home.cancelledTicket.ifPresent(ticket -> FrontierV3OwnedForestryEffect.acknowledge(level, ticket)); home.cancelledTicket = Optional.empty(); home.cancelledIntent = null;
                }
                home.delivery = null; home.retry = null; retireColdTools(home, result.state()); retireColdStock(home, result.state(), resources, level.getGameTime());
                home.coldWork.forEach(owner::completeColdPreparation); home.coldWork.clear();
                replyOnly = !result.accepted();
                if (result.accepted() || home.continuations.hasReady()) home.ready.run();
            }
        }
        return replyOnly;
    }

    private record DepositTransfer(Optional<ActorItemTransferStep> transfer,
            Optional<ResourceStockColdChange.Transfer> coldTransfer, boolean unavailable) { }
    private DepositTransfer prepareDeposit(ServerLevel level, FrontierV3SecurityOwners.ForestryHandle owner,
            FrontierV3SecurityOwners.ResourceHandle resources, Home home, ForestryJob job, ActorBodyOwnerState body,
            Optional<ActorActuationId> hot, Optional<ActorStationArrival> arrival, Optional<OwnedWorkEffect.ColdResult> coldActor,
            ResidentAuthorityState.Grant grant) {
        var transfer = job != null && job.phase() == ForestryJob.Phase.DEPOSIT && hot.isPresent() && arrival.isPresent()
                && job.stock().filter(value -> value instanceof ResourceStockChange.Borrow && resources.state().orElseThrow().accepted(value)).isPresent()
                    ? home.cargo.step(level, job.delivery().orElseThrow(), hot.orElseThrow(), body.sequence()) : Optional.<ActorItemTransferStep>empty();
        boolean coldFull = false;
        var coldTransfer = Optional.<ResourceStockColdChange.Transfer>empty();
        if (job != null && job.phase() == ForestryJob.Phase.DEPOSIT && grant != null && coldActor.isPresent() && body.body().location().supportingSurface().equals(job.delivery().orElseThrow().station())
                && job.stock().filter(value -> value instanceof ResourceStockChange.Borrow && resources.state().orElseThrow().accepted(value)).isPresent()) {
            var order = job.delivery().orElseThrow(); var source = resources.state().orElseThrow().sources().containers().get(order.containerEndpoint().containerId());
            if (source != null && source.permitsCold()) {
                var capacity = FrontierV3ColdStorageCapacity.capture(bindings, resources, source, order.portion().itemKind());
                var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
                int quantity = portion.lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
                coldFull = capacity.filter(value -> value.remaining(resources.state().orElseThrow().resources(),
                        (ResourceCustody.Container) portion.destinationCustody(), portion.itemKind()) < quantity).isPresent();
                if (capacity.isPresent() && !coldFull) coldTransfer = Optional.of(new ResourceStockColdChange.Transfer(resources.owner, new OwnerOperationId(owner.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER,
                        resources.state().orElseThrow().operationSequences().getOrDefault(new ResourceStockState.Requester(owner.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1),
                        ForestryJob.access(job.stock().orElseThrow()), new ResourceStockColdChange.Actor(body, coldActor.orElseThrow().vacancy()), order, source, capacity));
            }
        }
        boolean unavailable = coldFull || job != null && job.phase() == ForestryJob.Phase.DEPOSIT && hot.isPresent() && arrival.isPresent()
                && job.stock().filter(value -> value instanceof ResourceStockChange.Borrow && resources.state().orElseThrow().accepted(value)).isPresent() && transfer.isEmpty();
        if (unavailable) home.cargo.rejected(job.delivery().orElseThrow(), level.getGameTime(), bootstrap.ruleset());
        return new DepositTransfer(transfer, coldTransfer, unavailable);
    }

    /** Retained cargo preparation and stock consequences. No worker admission,
     * source discovery, new receiver catalogue or felling selection runs here. */
    private boolean resumeStock(ServerLevel level, FrontierV3ResidentEnvironment environment,
            FrontierV3SecurityOwners.ForestryHandle owner, Home home, FrontierV3PhysicalTransitionBudget budget) {
        var resources = bindings.resources().get(owner.owner.subject()); var economy = bindings.economies().get(owner.owner.subject());
        if (home.delivery != null || home.cargo == null || resources == null || resources.state().isEmpty()
                || economy == null || economy.state().isEmpty()) return false;
        var state = owner.state().orElseThrow(); var stock = resources.state().orElseThrow();
        home.reviewedHandoffs.keySet().retainAll(state.jobs().keySet());
        boolean slotHeld = stock.access().containsKey(state.owner()) || stock.pending().containsKey(state.owner())
                || state.jobs().values().stream().anyMatch(job -> job.stock().isPresent());
        // The common native executor may already have a retained transfer whose
        // terminal stock response has not arrived yet. Installation is not closure.
        if (state.jobs().values().stream().flatMap(job -> job.stock().stream())
                .anyMatch(request -> request instanceof ResourceStockChange.Prepared && !ResourceStockResponses.ready(stock, request, Optional.empty()))) {
            if (!budget.tryStart()) { signalCurrent(owner.owner); return true; }
            home.cargo.advance(level);
        }
        for (var job : state.jobs().values().stream().sorted(Comparator.comparing(ForestryJob::actor)).toList()) {
            if (job.phase() == ForestryJob.Phase.EFFECT || job.phase() == ForestryJob.Phase.ACKNOWLEDGE) continue;
            var request = job.stock().orElse(null);
            var held = stock.resources().accounts().get(job.cargoAccount());
            boolean receiving = request == null && job.phase() == ForestryJob.Phase.DRAIN
                    && held != null && !held.lotQuantities().isEmpty() && held.claimQuantities().isEmpty()
                    && home.cargo.preparationReady(job.admission().successor());
            if (request == null && !receiving && job.phase() != ForestryJob.Phase.TO_STORE && job.phase() != ForestryJob.Phase.DEPOSIT) continue;
            // A resource-side Release can already be accepted while the owner
            // still retains it. Do not memoize another job's failed Borrow in
            // that interval: clearing the holder does not change accessSequence.
            if (request == null && job.phase() == ForestryJob.Phase.DEPOSIT && slotHeld) continue;
            if (request != null && !ResourceStockResponses.ready(stock, request, Optional.empty())) continue;
            var check = home.exitChecks.get(job.actor());
            boolean exitReady = check != null && check.preparation().result.flatMap(value -> value).isPresent()
                    && check.check().current(environment.geometry());
            // Ready cutting remains an ordinary work decision. The completion
            // lane may only release its unused access after an exit invalidation.
            if (request instanceof ResourceStockChange.Borrow && job.phase() == ForestryJob.Phase.WORK && exitReady) continue;
            var person = residents.get(job.actor()); var tool = bindings.equipment().get(job.toolClaim().target().subject());
            if (person == null || person.authorityView().isEmpty() || person.bodyView().isEmpty() || person.actuationFacts().isEmpty()
                    || tool == null || tool.state().isEmpty()) continue;
            var authority = person.authorityView().orElseThrow().state(); var body = person.bodyView().orElseThrow().state();
            if (!budget.tryStart()) { signalCurrent(owner.owner); return true; }
            var facts = person.actuationFacts().orElseThrow(); var grant = job.activeGrant(authority).orElse(null);
            var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), job.actor()));
            var binding = body.body().recovery().current().get(ActorBodyId.recoveryBindingId(job.actor()));
            var hot = Optional.<ActorActuationId>empty();
            if (entity instanceof Villager nativeBody && grant != null && binding != null) {
                var actuation = new ActorActuationId(new ActorBodyId(job.actor(), binding.authorityEpoch()), grant.execution());
                if (FrontierV3ActorActuation.current(facts, actuation, nativeBody)) hot = Optional.of(actuation);
            }
            var coldActor = hot.isEmpty() && body.travel().isEmpty() ? FrontierV3BodyVacancy.read(level, body)
                    .map(vacancy -> new OwnedWorkEffect.ColdResult(body, vacancy)) : Optional.<OwnedWorkEffect.ColdResult>empty();
            var arrival = Optional.<ActorStationArrival>empty();
            if (job.goal().isPresent() && hot.isPresent() && entity instanceof Villager nativeBody
                    && FrontierV3SemanticMovement.arrived(level, nativeBody, job.goal().orElseThrow()))
                arrival = Optional.of(new ActorStationArrival(new ActorHotObservation(hot.orElseThrow(), body.sequence()), job.goal().orElseThrow()));
            if (request == null && !receiving && (job.goal().filter(body.body().location().supportingSurface()::equals).isEmpty()
                    || arrival.isEmpty() && coldActor.isEmpty())) continue;
            var receiver = Optional.<ActorContainerItemOrder>empty();
            if (receiving) {
                if (grant == null || hot.isEmpty() && coldActor.isEmpty()) continue;
                receiver = home.cargo.destination(level, environment, new FrontierV3OwnedCargo.Job(job.admission(), job.cargoAccount(), List.of(job.returnTo())),
                        coldActor.isPresent(), true).order();
                if (receiver.isEmpty()) {
                    if (home.cargo.needsDiscovery(job.actor())) home.ready.run();
                    continue;
                }
            }
            var placing = prepareDeposit(level, owner, resources, home, job, body, hot, arrival, coldActor, grant);
            boolean attending = body.travel().isEmpty() && job.goal().filter(body.body().location().supportingSurface()::equals).isPresent()
                    && (arrival.isPresent() || coldActor.isPresent());
            // Missing source/capacity is still preparation, not a stock response
            // to memoize. A fresh readiness publication must be able to retry it.
            if (request instanceof ResourceStockChange.Borrow loan && job.phase() == ForestryJob.Phase.DEPOSIT
                    && authority.permitsActuation(loan.activity().execution()) && attending && !placing.unavailable()
                    && placing.transfer().isEmpty() && placing.coldTransfer().isEmpty()) continue;
            var attempt = new Home.HandoffAttempt(job, stock.accessSequences().getOrDefault(state.owner(), 0L),
                    body.sequence(), authority.generation(), receiver, placing);
            if (attempt.equals(home.reviewedHandoffs.get(job.actor()))) continue;
            var input = new ForestryWorkReview.Input(job.actor(), Optional.of(job), authority, body, economy.state().orElseThrow(),
                    tool.state().orElseThrow(), stock, arrival, coldActor, Optional.empty(), Optional.empty(), Optional.empty(), receiver,
                    placing.transfer(), placing.coldTransfer(), placing.unavailable(), false, level.getGameTime(), Optional.empty(), false,
                    Optional.empty(), Optional.empty(), false, exitReady);
            placing.coldTransfer().ifPresent(prepared -> { resources.prepareCold(prepared); home.coldStock.put(job.actor(), prepared); });
            home.reviewedHandoffs.put(job.actor(), attempt);
            send(home, owner, reply -> new PersistentForestry.ReviewWork(input, reply));
            return true;
        }
        return false;
    }

    /** Publish exact route progress for the existing worker. Candidate discovery
     * and the owner decision continue through the ordinary forestry turn. */
    void resumeCurrent(ServerLevel level, FrontierV3ResidentEnvironment environment,
            FrontierV3SecurityOwners.ForestryHandle owner, FrontierV3PhysicalTransitionBudget budget) {
        var home = homes.get(owner.owner.subject());
        if (home == null || owner.state().isEmpty()) return;
        adoptCompleted(level, owner);
        if (home.delivery != null || resumeStock(level, environment, owner, home, budget)) return;
        if (!home.routeContinuations.hasReady()
                || SettlementDailySchedule.from(bootstrap.ruleset().residentLife()).windowAt(level.getGameTime()) != SettlementDailySchedule.Window.WORK) return;
        var state = owner.state().orElseThrow();
        var readyRoutes = home.routeContinuations.eligible(actor -> {
            var job = state.jobs().get(actor);
            return job == null || retainedRoute(home, job) == null ? null : job.admission().successor();
        }, Optional.empty());
        if (readyRoutes.isEmpty()) return;
        if (!budget.tryStart()) { signalCurrent(owner.owner); return; }
        var next = home.routeContinuations.next(readyRoutes);
        if (next.isEmpty()) return;
        var execution = next.orElseThrow(); var job = state.jobs().get(execution.actorId());
        var route = retainedRoute(home, job);
        try (var trace = FrontierV3DelayTrace.operation(owner.owner, job.id(), level.getGameTime(), state.revision())) {
            if (route.advance(environment, true, () -> wakeRoute(home, owner.owner, execution)).isPresent()) home.wake(execution);
        }
        if (home.routeContinuations.hasReady()) signalCurrent(owner.owner);
    }

    private static RouteWork<?> retainedRoute(Home home, ForestryJob job) {
        if (job.phase() == ForestryJob.Phase.DRAIN || ForestryWorkReview.canSelectAlternative(job)) {
            var candidate = home.nextTrees.get(job.actor());
            return candidate == null || !candidate.execution().equals(job.admission().successor()) ? null : candidate.preparation();
        }
        var alternate = home.alternateApproaches.get(job.actor());
        return alternate != null && alternate.expected().equals(job) ? alternate.preparation() : null;
    }

    private void wakeRoute(Home home, CanonicalOwnerId owner, ActorExecutionId execution) {
        if (home.routeContinuations.signal(execution)) signalCurrent(owner);
    }

    private void signalCurrent(CanonicalOwnerId owner) {
        bindings.economicCompletionReady(owner);
        ready.run();
    }

    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3SecurityOwners.ForestryHandle owner) {
        var economy = bindings.economies().get(owner.owner.subject()); var resources = bindings.resources().get(owner.owner.subject());
        if (owner.state().isEmpty() || economy == null || economy.state().isEmpty() || resources == null || resources.state().isEmpty()) return;
        var home = homes.computeIfAbsent(owner.owner.subject(), ignored -> {
            var created = new Home(owner.owner, () -> { bindings.economicClientReady(owner.owner); ready.run(); });
            for (var person : residents.values()) if (person.declaration().settlementId().equals(owner.owner.subject())) {
                Runnable wakeActor = () -> owner.state().map(current -> current.jobs().get(person.declaration().id()))
                        .ifPresent(job -> created.wake(job.admission().successor()));
                person.onBodyChange(owner.owner, wakeActor);
                person.onAuthorityChange(owner.owner, wakeActor);
            }
            bindings.onEquipmentContainerChange(owner.owner, container -> owner.state().stream().flatMap(current -> current.jobs().values().stream())
                    .filter(job -> job.toolReturn().containerId().equals(container)
                        && (job.phase() == ForestryJob.Phase.RETURN_TOOL || job.phase() == ForestryJob.Phase.TO_RETURN_TOOL)).forEach(job -> created.ready.run()));
            return created;
        });
        home.continuationTraceScope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
        boolean replyOnly = adoptCompleted(level, owner, resources, home);
        var state = owner.state().orElseThrow();
        home.returning.entrySet().removeIf(entry -> {
            var retained = state.jobs().get(entry.getKey());
            if (retained != null && (retained.phase() == ForestryJob.Phase.RETURN_TOOL || retained.phase() == ForestryJob.Phase.TO_RETURN_TOOL)) return false;
            entry.getValue().clear(); return true;
        });
        if (home.cargo == null) home.cargo = new FrontierV3OwnedCargo(owner.owner,
                () -> owner.state().map(value -> value.jobs().keySet()).orElse(Set.of()),
                request -> owner.state().flatMap(value -> Optional.ofNullable(value.jobs().get(request.actorId())))
                    .filter(job -> job.phase() == ForestryJob.Phase.DEPOSIT && job.admission().successor().equals(request.access().activity().execution())
                        && job.stock().filter(use -> use.equals(request)).isPresent()).isPresent(),
                resources, bindings, residents, system, home.ready, home::wake);
        home.cargo.advance(level);
        home.exitChecks.entrySet().removeIf(entry -> {
            var job = state.jobs().get(entry.getKey());
            if (job != null && (job.phase() == ForestryJob.Phase.TO_TREE || job.phase() == ForestryJob.Phase.WORK || job.phase() == ForestryJob.Phase.EFFECT)
                    && job.work().filter(work -> work.felling().equals(entry.getValue().felling())).isPresent()) return false;
            entry.getValue().preparation().clear(); return true;
        });
        if (home.preparation != null && (home.planning == null || home.planning.isDone())) home.preparation.latestGeometry = environment.geometry();
        var nativeJobs = state.jobs().values().stream().sorted(Comparator.comparing(ForestryJob::actor)).toList();
        if (!nativeJobs.isEmpty()) {
            home.nativeCursor = Math.floorMod(home.nativeCursor, nativeJobs.size()); var job = nativeJobs.get(home.nativeCursor++);
            var item = bindings.equipment().get(job.toolClaim().target().subject()); if (item == null) return;
            home.equipment.computeIfAbsent(item.owner.subject(), ignored -> new FrontierV3OwnedEquipmentExecutor(item.owner, item.actor, system,
                    FrontierV3OwnedEquipmentSources.source(bindings, item, actor -> Optional.ofNullable(residents.get(actor)).flatMap(FrontierV3ResidentOwners.ResidentHandle::actuationFacts)), home.ready, Duration.ofSeconds(3))).advance(level);
            var resident = residents.get(job.actor());
            if (resident != null && resident.authorityView().flatMap(value -> value.state().current()).filter(value -> value.controller().equals(owner.owner) && value.execution().activityOwnerId().equals(job.id())).isPresent())
                home.navigation.computeIfAbsent(job.actor(), ignored -> new FrontierV3OwnedActivityNavigation(resident, state.owner(),
                    new FrontierV3ResidentBodyActivities(() -> bindings), home.ready)).advance(level, environment);
        }
        if (replyOnly) return;
        retireColdTools(home, state); retireColdStock(home, state, resources, level.getGameTime());
        var currentGeometry = environment.geometry();
        long reviewTick = level.getGameTime();
        home.exhausted.values().removeIf(until -> until <= reviewTick);
        home.triedApproaches.entrySet().removeIf(entry -> {
            var job = state.jobs().get(entry.getKey());
            return job == null || !job.id().equals(entry.getValue().job())
                    || job.work().filter(work -> work.felling().tree().id().equals(entry.getValue().tree())).isEmpty();
        });
        home.alternateApproaches.entrySet().removeIf(entry -> {
            if (entry.getValue().expected().equals(state.jobs().get(entry.getKey()))) return false;
            entry.getValue().preparation().clear();
            return true;
        });
        boolean admissionOpen = SettlementDailySchedule.from(bootstrap.ruleset().residentLife()).windowAt(reviewTick)
                == SettlementDailySchedule.Window.WORK;
        home.nextTrees.entrySet().removeIf(entry -> {
            var job = state.jobs().get(entry.getKey());
            if (admissionOpen && canPrepareNextTree(job) && entry.getValue().execution().equals(job.admission().successor())
                    && residents.get(entry.getKey()).authorityView().filter(view -> view.state().permitsActuation(job.admission().successor())).isPresent()) return false;
            entry.getValue().preparation().clear();
            return true;
        });
        if (home.preparation != null && (!admissionOpen
                || !TimberProductionRequests.sameSelection(TimberProductionRequests.read(home.preparation.input.stock(), home.preparation.input.forest()),
                        TimberProductionRequests.read(resources.state().orElseThrow(), state)))) home.admissionRetired = true;
        var offer = Optional.<ForestryJob>empty();
        if (home.preparationWait.inputsReady()) home.preparationWait.clear();
        if (home.planning != null && home.planning.isDone()) {
            var future = home.planning;
            var attempt = home.preparationWait.consume(future);
            home.planning = null; var step = future.join();
            if (!admissionOpen || home.admissionRetired) {
                home.preparation = null; home.preparationWait.clear();
                FrontierV3ResidentNavigation.releaseNative(home.key);
                home.nextPlan = level.getGameTime();
            } else if (step.observation().result().isEmpty()) {
                home.preparationWait.awaitInputs(attempt, home.key, step, "SOURCE_WORK_SELECTION_INPUTS", level.getGameTime(), home.ready);
            } else {
                var result = step.observation().result().orElseThrow();
                var currentStock = resources.state().orElseThrow();
                var permissions = economy.state().orElseThrow().permissions();
                var currentSources = TimberProductionRequests.select(currentStock, state);
                offer = result.job().filter(job -> permissions.permits(ResidentWorkKind.FORESTRY, job.actor())
                        && job.work().filter(work -> currentSources.available(job.toolClaim().target().subject(),
                                work.felling().tree())).isPresent());
                if (ActivityTrace.enabled(FrontierV3ActivityTrace.scope(level, owner.owner.subject()))) {
                    var adopted = offer.isPresent();
                    result.job().ifPresent(job -> ActivityTrace.record(FrontierV3ActivityTrace.scope(level, owner.owner.subject()),
                            job.admission().successor(), "forestry-admission", ActivityTrace.Kind.DECISION,
                            adopted ? "OFFERED" : "WITHDRAWN", adopted ? "CURRENT_TIMBER_DEMAND" : "DEMAND_OR_PERMISSION_CHANGED",
                            job.id().value(), reviewTick, state.revision(), "", Map.of(
                                    "allocationSequence", currentStock.allocations().sequence(),
                                    "sourceRequest", job.sourceUse().map(use -> use.id().value()).orElse(""),
                                    "sourceProcess", job.sourceUse().map(SourceProductionRequest.Use::process).orElse(""),
                                    "rawRequirements", currentStock.allocations().rawRequirements(),
                                    "output", job.work().orElseThrow().felling().batch().effects().getFirst().output().getFirst().itemKind(),
                                    "permitted", permissions.permits(ResidentWorkKind.FORESTRY, job.actor()))));
                }
                if (!result.explorationSources().isEmpty()) {
                    var observed = new HashMap<TreeId, ForestryOwnerState.Source>();
                    result.explorationSources().forEach(tree -> observed.put(tree, home.preparation.input.forest().sources().get(tree)));
                    home.discovery = new Discovery(home.preparation.input.forest(), observed, result.explorationSources());
                }
                home.preparation = null; FrontierV3ResidentNavigation.releaseNative(home.key);
                home.nextPlan = level.getGameTime() + (offer.isPresent() ? 0 : Math.max(1, bootstrap.ruleset().cadence().resourceHarvestRetryInterval()));
                if (offer.isEmpty()) result.contactSurvey()
                        .filter(survey -> !survey.equals(home.completedContactSurvey) && currentSources.available(survey.tool(), survey.tree()))
                        .ifPresent(survey -> {
                            home.contactSurvey = new ContactSurveyWork(survey);
                            home.nextPlan = reviewTick;
                        });
            }
        }
        // Retire only speculative admission. Existing jobs must still deposit,
        // return tools and release ownership outside the work window.
        if ((!admissionOpen || home.admissionRetired) && home.planning == null) {
            home.preparation = null; home.preparationWait.clear();
            FrontierV3ResidentNavigation.releaseNative(home.key);
            home.nextPlan = level.getGameTime();
        }
        if (home.contactSurvey != null) {
            var survey = home.contactSurvey;
            if (!admissionOpen || !TimberProductionRequests.select(resources.state().orElseThrow(), state)
                    .available(survey.request.tool(), survey.request.tree())) home.contactSurvey = null;
            else if (reviewTick >= home.nextPlan || survey.terminal()) {
                var result = survey.advance(environment::geometry, home.ready);
                if (result != ContactSurveyWork.State.PENDING) {
                    home.contactSurvey = null;
                    if (result == ContactSurveyWork.State.READY) home.completedContactSurvey = survey.request;
                }
                home.nextPlan = result == ContactSurveyWork.State.READY ? reviewTick
                        : reviewTick + Math.max(1, bootstrap.ruleset().cadence().resourceHarvestRetryInterval());
                ActivityTrace.record(FrontierV3ActivityTrace.scope(level, owner.owner.subject()), null,
                        "forestry-contact-geometry", ActivityTrace.Kind.DECISION, result.name(), "TREE_CONTACT_OBSERVATION",
                        survey.request.tree().id().toString(), reviewTick, state.revision(), "",
                        Map.of("regions", survey.request.missing().keySet().toString(), "points",
                                survey.request.missing().values().stream().mapToInt(Set::size).sum()));
            }
        }
        if (admissionOpen && offer.isEmpty() && home.contactSurvey == null && home.planning == null
                && !home.preparationWait.awaitingInputs() && level.getGameTime() >= home.nextPlan) {
            if (home.preparation == null) {
                home.admissionRetired = false;
                var people = new ArrayList<Person>();
                var householdState = bindings.activities().get(owner.owner.subject()).state().orElse(null);
                var storageContainers = resources.sources.values().stream().map(ResourceStockGenesis.Source::container).toList();
                for (var declaration : FrontierWorldStateSupport.settlement(bootstrap, owner.owner.subject()).residents()) {
                    var person = residents.get(declaration.id()); if (person == null || person.authorityView().isEmpty() || person.bodyView().isEmpty() || person.actuationFacts().isEmpty()) return;
                    var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), declaration.id()));
                    var body = person.bodyView().orElseThrow().state();
                    var cold = body.travel().isEmpty() ? FrontierV3BodyVacancy.read(level, body).map(vacancy -> new OwnedWorkEffect.ColdResult(body, vacancy)) : Optional.<OwnedWorkEffect.ColdResult>empty();
                    people.add(new Person(person.authorityView().orElseThrow().state(), body, person.actuationFacts().orElseThrow(), entity instanceof Villager && entity.isAlive(), cold));
                }
                var tools = new ArrayList<Tool>();
                for (var item : bindings.homeEquipment(owner.owner.subject())) item.state().ifPresent(value -> {
                    if (value.retired() || !(value.lastItem().custody() instanceof InventoryCustody.ContainerSlot slot)
                            || StationSupplyPlanning.maintenanceBacked(resources.state().orElseThrow(), value.owner().subject())) return;
                    var storage = bindings.equipmentSources().get(slot.containerId());
                    var returning = EquipmentSourceAccess.returning(bindings.equipmentSources(), value.lastItem());
                    if (storage != null && returning.isPresent() && !value.nativePending() && value.reservation().isEmpty()
                            && bootstrap.ruleset().tools().serviceable(value.item(), bootstrap.ruleset().forestry().tool()))
                        tools.add(new Tool(value, storage, returning.orElseThrow(), resources.state().orElseThrow().sources().hot(slot.containerId()),
                            Optional.ofNullable(resources.state().orElseThrow().sources().containers().get(slot.containerId())).filter(ResourceStockSource::permitsCold).isPresent()));
                });
                home.rejected.values().removeIf(rejection -> rejection.expired(currentGeometry, reviewTick));
                tools.sort(Comparator.comparing(tool -> tool.state().item(), TreeFelling.toolPreference(bootstrap.ruleset())));
                home.preparation = new Preparation(new Input(environment.geometry(), state, economy.state().orElseThrow(), List.copyOf(people), List.copyOf(tools), householdState, resources.state().orElseThrow(), storageContainers,
                    Set.copyOf(home.rejected.keySet()), Set.copyOf(home.exhausted.keySet()), level.getGameTime()));
            }
            var preparation = home.preparation;
            preparation.traceScope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(home.key);
            environment.prepareAssignedSlices(home.key.owner(), home.key.command(), ScheduledExecutionUrgency.ORDINARY,
                    () -> FrontierV3ResidentNavigation.captureStep(view, reads, () -> ImmutablePlanningScope.within(preparation::advance)))
                    .ifPresent(future -> { home.planning = future; home.preparationWait.submitted(future, "SOURCE_WORK_SELECTION", preparation.input.tick(), home.ready); });
        }
        if (state.jobs().isEmpty() && offer.isEmpty()) return;
        var addressed = home.continuations.eligible(actor -> {
            var job = state.jobs().get(actor);
            return job == null ? null : job.admission().successor();
        }, Optional.empty());
        var actor = offer.map(ForestryJob::actor).orElseGet(() -> {
            // Route preparation can keep re-enqueuing one resident. Service a
            // finite cohort of ready work before reviewing any waiting peers.
            var selected = home.workTurns.nextReady(state.jobs().values(), ForestryJob::actor,
                    job -> addressed.contains(job.admission().successor())).orElseThrow();
            home.continuations.consume(selected.admission().successor());
            return selected.actor();
        });
        var job = state.jobs().get(actor); var offered = offer.orElse(null); var retained = job == null ? offered : job;
        var person = residents.get(actor); if (person == null || person.authorityView().isEmpty() || person.bodyView().isEmpty() || person.actuationFacts().isEmpty()) return;
        var navigator = home.navigation.computeIfAbsent(actor, ignored -> new FrontierV3OwnedActivityNavigation(person, state.owner(), new FrontierV3ResidentBodyActivities(() -> bindings), home.ready));
        var authority = person.authorityView().orElseThrow().state(); var body = person.bodyView().orElseThrow().state(); var facts = person.actuationFacts().orElseThrow();
        var tool = bindings.equipment().get(retained.toolClaim().target().subject()); if (tool == null || tool.state().isEmpty()) return;
        var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor)); var hot = Optional.<ActorActuationId>empty();
        var binding = body.body().recovery().current().get(ActorBodyId.recoveryBindingId(actor)); var grant = retained.activeGrant(authority).orElse(null);
        if (entity instanceof Villager nativeBody && grant != null && binding != null) {
            var actuation = new ActorActuationId(new ActorBodyId(actor, binding.authorityEpoch()), grant.execution());
            if (FrontierV3ActorActuation.current(facts, actuation, nativeBody)) hot = Optional.of(actuation);
        }
        var coldActor = hot.isEmpty() && body.travel().isEmpty() ? FrontierV3BodyVacancy.read(level, body).map(vacancy -> new OwnedWorkEffect.ColdResult(body, vacancy)) : Optional.<OwnedWorkEffect.ColdResult>empty();
        var arrival = Optional.<ActorStationArrival>empty();
        if (job != null && job.goal().isPresent() && hot.isPresent() && entity instanceof Villager nativeBody && FrontierV3SemanticMovement.arrived(level, nativeBody, job.goal().orElseThrow()))
            arrival = Optional.of(new ActorStationArrival(new ActorHotObservation(hot.orElseThrow(), body.sequence()), job.goal().orElseThrow()));
        if (job != null && hot.isPresent() && job.work().filter(work -> work.execution().isEmpty()).isPresent()) {
            var work = job.work().orElseThrow(); var source = state.sources().get(work.felling().tree().id());
            if (source != null && source.surface().filter(value -> value.cold() || !value.loading().isEmpty()).isEmpty()) {
                var child = work.felling().batch().effects().get(work.applied()); var position = new BlockPos(child.target().x(), child.target().y(), child.target().z());
                if (FrontierV3LoadedWorld.ready(level, position)) {
                    var actual = FrontierV3MinecraftBlockExtraction.describe(level.getBlockState(position));
                    int log = source.tree().declaration().logs().indexOf(source.tree().declaration().origin(), child.target());
                    if (log >= 0 && source.tree().present(log) && !source.tree().declaration().logs().block(log).equals(actual)) {
                        var observation = new ForestryOwnerState.LogObserved(source, log, actual);
                        send(home, owner, reply -> new PersistentForestry.ObserveLog(observation, reply)); return;
                    }
                }
            }
        }
        var action = Optional.<ExactEquipmentChange>empty(); var item = tool.state().orElseThrow();
        var geometry = environment.geometry();
        var movementFailure = navigator.movementFailure(geometry);
        boolean routeRejected = movementFailure.filter(status -> status == PedestrianRouteResult.Status.NO_PATH
                || job != null && job.phase() == ForestryJob.Phase.TO_TREE && status == PedestrianRouteResult.Status.SAFETY_LIMIT).isPresent();
        boolean exitReady = false;
        if (job != null && (job.phase() == ForestryJob.Phase.TO_TREE || job.phase() == ForestryJob.Phase.WORK || job.phase() == ForestryJob.Phase.EFFECT)
                && grant != null && job.work().isPresent()) {
            var felling = job.work().orElseThrow().felling();
            var check = home.exitChecks.get(actor);
            if (check != null && check.preparation().result.isPresent() && !check.check().current(geometry)) {
                check.preparation().clear(); home.exitChecks.remove(actor); check = null;
            }
            if (check == null) {
                var preparation = new ExitPreparation(felling, authority.profile().orElseThrow(), facts);
                check = new ExitCheck(felling, new RouteWork<>(home.key.owner(), job.id(), "exit", preparation::advance), preparation);
                home.exitChecks.put(actor, check);
            }
            var result = check.preparation().advance(environment, true, () -> home.wake(job.admission().successor()));
            if (result.isPresent() && !check.check().current(geometry)) {
                check.preparation().clear(); home.exitChecks.remove(actor); result = Optional.empty();
                home.wake(job.admission().successor());
            }
            exitReady = result.flatMap(value -> value).isPresent();
            if (job.phase() != ForestryJob.Phase.EFFECT && result.isPresent() && result.orElseThrow().isEmpty()) routeRejected = true;
            var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            if (ActivityTrace.enabled(scope)) ActivityTrace.record(scope, job.admission().successor(), "forestry-exit", ActivityTrace.Kind.DECISION,
                    exitReady ? "READY" : result.isPresent() ? "UNAVAILABLE" : "PLANNING", "CUT_SUPPORTS_EXCLUDED",
                    job.id().value(), reviewTick, state.revision(), hot.isPresent() ? "HOT" : "COLD",
                    Map.of("station", felling.batch().workStation().toString(), "exit", "STABLE_LOCAL_FOOTING",
                            "detail", check.check().reason, "routeStatus", check.check().routeStatus, "routeReason", check.check().routeReason));
        }
        if (job != null && job.phase() == ForestryJob.Phase.TO_STORE && routeRejected)
            home.cargo.rejectedContact(job.delivery().orElseThrow(), geometry);
        var household = bindings.activities().get(owner.owner.subject()).state().orElse(null);
        var readiness = OrdinaryWorkReadiness.admission(bootstrap.ruleset(), household, authority.profile().orElseThrow(), level.getGameTime());
        boolean ordinary = readiness.permitted();
        var alternateApproach = Optional.<SurfaceAnchor>empty();
        boolean awaitingAlternate = false;
        // Only an active search for a follow-up during work may defer the rejection.
        // Otherwise the pause would retain the invalid contact and resume it next shift.
        if (job != null && job.phase() == ForestryJob.Phase.TO_TREE && routeRejected && ordinary) {
            var work = job.work().orElseThrow();
            var tree = work.felling().tree().id();
            var rejectedStation = work.felling().batch().workStation();
            var departure = facts.location().supportingSurface();
            var schedule = SettlementDailySchedule.from(bootstrap.ruleset().residentLife());
            var footprint = KnownPedestrianRouteKnowledge.geometryFootprint(List.of(rejectedStation, departure), 3);
            var rejection = new FrontierV3RejectedApproach(geometry, footprint, schedule.nextWindowBoundaryAfter(reviewTick));
            home.rejected.put(new TreeContact(tree, rejectedStation), rejection);
            var execution = job.admission().successor();
            var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            boolean onlyTravelled = job.phase() == ForestryJob.Phase.TO_TREE && work.applied() == 0
                    && !work.progress().running() && work.progress().completedMilliWork() == 0;
            if (onlyTravelled) {
                // DRAIN keeps the axe and considers this tree's other approaches
                // alongside alternatives, with no cutting progress to save.
                if (ActivityTrace.enabled(scope)) ActivityTrace.record(scope, execution, "forestry-recovery", ActivityTrace.Kind.DECISION,
                        "RESELECTING_SOURCE", "UNWORKED_APPROACH_REJECTED", job.id().value(), reviewTick, state.revision(),
                        hot.isPresent() ? "HOT" : "COLD", Map.of("tree", tree.toString(), "contact", rejectedStation.toString()));
            } else {
                long day = reviewTick / schedule.dayTicks();
                var rerouted = job;
                var tried = home.triedApproaches.compute(actor, (id, existing) ->
                        existing != null && existing.job().equals(rerouted.id()) && existing.tree().equals(tree) && existing.day() == day
                                ? existing : new TriedApproaches(rerouted.id(), tree, day, new HashSet<>()));
                tried.stations().add(rejectedStation);
                var alternate = home.alternateApproaches.get(actor);
                if (alternate == null) {
                    var rejected = new HashSet<>(tried.stations());
                    home.rejected.keySet().stream().filter(contact -> contact.tree().equals(tree)).map(TreeContact::station).forEach(rejected::add);
                    var preparation = new TreeApproachPreparation(authority.profile().orElseThrow(), facts,
                            work.felling(), departure, Set.copyOf(rejected));
                    alternate = new AlternateApproach(rerouted, new RouteWork<>(home.key.owner(), job.id(), "alternate", preparation::advance));
                    home.alternateApproaches.put(actor, alternate);
                    ActivityTrace.record(scope, execution,
                            "forestry-recovery", ActivityTrace.Kind.DECISION, "RESELECTING_APPROACH", "ROUTE_REJECTED", job.id().value(),
                            reviewTick, state.revision(), hot.isPresent() ? "HOT" : "COLD", Map.of("tree", tree.toString(), "contact", rejectedStation.toString()));
                }
                var result = alternate.preparation().advance(environment, true, () -> wakeRoute(home, owner.owner, execution));
                awaitingAlternate = result.isEmpty();
                if (awaitingAlternate && ActivityTrace.enabled(scope))
                    ActivityTrace.record(scope, execution, "forestry-recovery", ActivityTrace.Kind.DECISION, "WAITING_APPROACH",
                            "ALTERNATE_PENDING", job.id().value(), reviewTick, state.revision(), hot.isPresent() ? "HOT" : "COLD",
                            alternate.preparation().observation());
                if (!awaitingAlternate) {
                    alternateApproach = result.orElseThrow();
                    if (alternateApproach.isEmpty()) home.exhausted.put(tree, rejection.until());
                    if (ActivityTrace.enabled(scope)) ActivityTrace.record(scope, execution,
                            "forestry-recovery", ActivityTrace.Kind.DECISION, alternateApproach.isPresent() ? "ALTERNATE_READY" : "CHANGE_TREE",
                            "APPROACH_REVIEW_COMPLETE", job.id().value(), reviewTick, state.revision(), hot.isPresent() ? "HOT" : "COLD",
                            Map.of("tree", tree.toString(), "contact", alternateApproach.map(Object::toString).orElse("")));
                }
            }
        }
        boolean canStartToolTransfer = job != null && (job.phase() != ForestryJob.Phase.TAKE_TOOL || !routeRejected);
        var returnDestination = Optional.<ShipmentEndpoint>empty();
        if (job != null && grant != null && (job.phase() == ForestryJob.Phase.RETURN_TOOL || job.phase() == ForestryJob.Phase.TO_RETURN_TOOL)
                && job.toolRequest().isEmpty() && !item.nativePending() && item.item().custody().equals(new InventoryCustody.Actor(actor))) {
            var available = FrontierV3OwnedEquipmentTransactions.receiverAvailable(level, bindings, resources, item, job.toolReturn(), hot.isPresent());
            if (FrontierV3OwnedEquipmentReceiving.needsReselection(available, movementFailure)) {
                var receiving = home.returning.computeIfAbsent(actor, ignored -> new FrontierV3OwnedEquipmentReceiving(home.ready));
                navigator.routeRefusal(environment.geometry()).ifPresent(value -> receiving.rejectContact(value, environment.geometry(), level.getGameTime()));
                returnDestination = receiving.advanceAvailable(level, environment, bindings, resources, grant, authority.profile().orElseThrow(), facts, item, hot.isPresent(), level.getGameTime());
            }
            else { var prior = home.returning.remove(actor); if (prior != null) prior.clear(); }
        }
        if (canStartToolTransfer && requiresTransfer(job, item) && arrival.isPresent() && hot.isPresent()) {
            boolean taking = job.phase() == ForestryJob.Phase.TAKE_TOOL;
            var endpoint = taking ? job.toolClaim().source() : job.toolReturn(); var storage = bindings.equipmentSources().get(endpoint.containerId());
            var slot = taking && item.item().custody() instanceof InventoryCustody.ContainerSlot value ? Optional.of(value) : Optional.<InventoryCustody.ContainerSlot>empty();
            if (!taking && storage != null) {
                var position = storage.surface().position(); var physical = FrontierV3FixedContainerProviders.inspect(level, new BlockPos(position.x(), position.y(), position.z()), storage.container()).orElse(null);
                if (physical != null && physical.declared()) for (int index = 0; index < physical.inventory().getContainerSize();
                        index++) if (physical.inventory().getItem(index).isEmpty()) { slot = Optional.of(new InventoryCustody.ContainerSlot(endpoint.containerId(), index)); break; }
            }
            if (storage != null && slot.isPresent()) action = Optional.of(new ExactEquipmentChange.Transfer(item.owner(), new OwnerOperationId(owner.owner, OwnerOperationId.Kind.EQUIPMENT_TRANSFER,
                    item.acceptedSequences().getOrDefault(owner.owner, 0L) + 1), job.toolClaim().operation(), item.revision(), item.item(), hot.orElseThrow(),
                    new EquipmentVisit(taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE,
                        new EquipmentServiceRequest(new ServiceAccessDemand.Identity(ServiceAccessDemand.Kind.FORESTRY, job.id(), actor, endpoint.containerId()), level.getGameTime()),
                        new FixedPosition(new FixedScalar(Math.round(entity.getX() * FixedScalar.SCALE)), new FixedScalar(Math.round(entity.getY() * FixedScalar.SCALE)), new FixedScalar(Math.round(entity.getZ() * FixedScalar.SCALE)))),
                    endpoint, slot.orElseThrow(), storage.custody()));
        }
        if (canStartToolTransfer && requiresTransfer(job, item)
                && grant != null && coldActor.isPresent()) {
            action = coldTool(job, grant, item, resources, coldActor.orElseThrow()).map(value -> (ExactEquipmentChange) value);
        }
        if (job != null && job.phase() == ForestryJob.Phase.WORK && job.work().filter(value -> value.progress().running() && value.progress().activeUntilTick() > level.getGameTime()).isPresent()
                && hot.filter(value -> value.execution().equals(job.admission().successor())).isPresent() && arrival.isPresent() && entity instanceof Villager nativeBody) {
            var crop = job.work().orElseThrow().felling().batch().contact();
            FrontierV3WorkPresentation.face(nativeBody, new net.minecraft.world.phys.Vec3(crop.x() + .5, crop.y() + .5, crop.z() + .5));
            FrontierV3WorkPresentation.pulse(nativeBody, io.farfrontier.palemirror.internal.network.ResidentWorkGesture.STRIKE);
        }
        if (job != null && job.phase() == ForestryJob.Phase.EFFECT && job.work().orElseThrow().completed().isEmpty() && exitReady) {
            var outcome = FrontierV3OwnedForestryEffect.apply(level, bootstrap.ruleset(), state, job, person, item, resources.state().orElseThrow(), navigator);
            if (outcome.completed().isPresent()) {
                var completed = outcome.completed().orElseThrow();
                long completedAt = level.getGameTime();
                send(home, owner, reply -> new PersistentForestry.WorkCompleted(job, completed, completedAt, reply));
            } else if (outcome.unused()) {
                home.cancelledTicket = outcome.ticket(); home.cancelledIntent = job.work().orElseThrow().execution().orElseThrow().intent();
                long cancelledAt = level.getGameTime();
                send(home, owner, reply -> new PersistentForestry.WorkCancelled(job, cancelledAt, reply));
            }
            if (home.delivery != null) home.delivery.whenComplete((ignored, failure) -> home.ready.run());
            return;
        }
        if (job != null && job.phase() == ForestryJob.Phase.ACKNOWLEDGE && job.work().orElseThrow().execution().orElseThrow().hot().isPresent()) {
            job.work().orElseThrow().completed().orElseThrow().effect().nativeResult().ifPresent(value -> FrontierV3OwnedForestryEffect.acknowledge(level, value.ticket()));
            long acknowledgedAt = level.getGameTime();
            send(home, owner, reply -> new PersistentForestry.NativeAcknowledged(job, acknowledgedAt, reply));
            home.delivery.whenComplete((ignored, failure) -> home.ready.run()); return;
        }
        var effect = Optional.<ForestryJob.Execution>empty();
        if (job != null && job.phase() == ForestryJob.Phase.WORK && job.work().orElseThrow().progress().complete() && exitReady
                && hot.isPresent() && arrival.isPresent() && grant != null)
            effect = entity instanceof Villager nativeBody ? FrontierV3OwnedForestryEffect.prepare(level, bootstrap.ruleset(), state, job, grant, hot.orElseThrow(), item, resources.state().orElseThrow(), nativeBody, navigator) : Optional.empty();
        if (job != null && job.phase() == ForestryJob.Phase.WORK && job.work().orElseThrow().progress().complete() && exitReady && coldActor.isPresent() && grant != null)
            effect = OwnedForestryWork.cold(bootstrap.ruleset(), state, job, grant, item, resources.state().orElseThrow(), coldActor.orElseThrow());
        var deposit = Optional.<ActorContainerItemOrder>empty();
        if (job != null && grant != null && (hot.isPresent() || coldActor.isPresent())) {
            var cargo = new FrontierV3OwnedCargo.Job(job.admission(), job.cargoAccount(), List.of(job.returnTo()));
            if (job.phase() == ForestryJob.Phase.WORK) {
                var felling = job.work().orElseThrow().felling();
                home.cargo.prepareDestination(level, environment, cargo,
                        felling.batch().effects().getFirst().output().getFirst().itemKind(),
                        felling.batch().workStation(), coldActor.isPresent());
            } else if (job.phase() == ForestryJob.Phase.DRAIN) {
                deposit = home.cargo.destination(level, environment, cargo, coldActor.isPresent()).order();
            }
        }
        var placing = prepareDeposit(level, owner, resources, home, job, body, hot, arrival, coldActor, grant);
        var transfer = placing.transfer(); var coldTransfer = placing.coldTransfer(); boolean unavailable = placing.unavailable();
        var nextTree = Optional.<ForestryJob.Work>empty();
        boolean nextTreePending = false;
        var settlement = economy.state().orElseThrow();
        var requested = resources.state().orElseThrow().allocations().rawRequirements();
        // Only a job that may select another tree needs a new source review.
        var currentSources = canPrepareNextTree(job) ? TimberProductionRequests.select(resources.state().orElseThrow(), state) : null;
        boolean needsTimber = currentSources != null && !currentSources.availableItems().isEmpty();
        if (job != null && job.phase() == ForestryJob.Phase.DRAIN) {
            var traceScope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            if (ActivityTrace.enabled(traceScope)) {
                boolean maintenance = StationSupplyPlanning.maintenanceBacked(resources.state().orElseThrow(), job.toolClaim().target().subject());
                boolean permitted = settlement.permissions().permits(ResidentWorkKind.FORESTRY, actor);
                String gate = !canPrepareNextTree(job) ? "RETAINED_TREE_WORK" : grant == null ? "NO_CURRENT_GRANT"
                        : !ordinary ? "ORDINARY_WORK_UNAVAILABLE" : !needsTimber ? "NO_TIMBER_DEMAND"
                        : maintenance ? "MAINTENANCE_READY" : !permitted ? "ECONOMIC_PERMISSION_WITHDRAWN" : "READY";
                ActivityTrace.record(traceScope, job.admission().successor(), "forestry-recovery-gate", ActivityTrace.Kind.DECISION,
                        gate.equals("READY") ? "PERMITTED" : "DEFERRED", gate, job.id().value(), reviewTick, state.revision(),
                        hot.isPresent() ? "HOT" : "COLD", Map.of("rawRequirements", requested, "tool", job.toolClaim().target().subject().value(),
                                "ordinaryWindow", readiness.window().name(), "hasMeal", readiness.member().flatMap(SettlementActivityState.Person::meal).isPresent(),
                                "retainedWork", job.work().isPresent(), "toolRetired", item.retired(), "toolPending", item.nativePending()));
            }
        }
        if (canPrepareNextTree(job) && grant != null && ordinary && needsTimber
                && (job.phase() != ForestryJob.Phase.TO_TREE || body.travel().isEmpty())
                && !StationSupplyPlanning.maintenanceBacked(resources.state().orElseThrow(), job.toolClaim().target().subject())
                && settlement.permissions().permits(ResidentWorkKind.FORESTRY, actor)) {
            var cargo = resources.state().orElseThrow().resources().accounts().get(job.cargoAccount());
            boolean returningWithCargo = job.phase() == ForestryJob.Phase.DRAIN && cargo != null && !cargo.lotQuantities().isEmpty();
            if (!returningWithCargo) {
                var pickup = job.phase() == ForestryJob.Phase.TO_TOOL || job.phase() == ForestryJob.Phase.TAKE_TOOL
                        ? Optional.of(job.toolClaim().source()) : Optional.<ShipmentEndpoint>empty();
                var departure = pickup.map(ShipmentEndpoint::station).orElseGet(() -> job.delivery()
                        .map(ActorContainerItemOrder::station).orElse(facts.location().supportingSurface()));
                var candidate = home.nextTrees.get(actor);
                if (candidate != null && (!candidate.departure().equals(departure)
                        || !candidate.catalog().equals(state.sources().keySet())
                        || !candidate.execution().equals(grant.execution())
                        || !TimberProductionRequests.sameSelection(candidate.sourceRequests(), TimberProductionRequests.read(resources.state().orElseThrow(), state)))) {
                    candidate.preparation().clear();
                    candidate = null;
                }
                if (candidate == null) {
                    var preparation = new NextTreePreparation(state, job, grant, authority, facts, item, geometry, departure, pickup,
                            Set.copyOf(home.rejected.keySet()), Set.copyOf(home.exhausted.keySet()), resources.state().orElseThrow(),
                            resources.sources.values().stream().map(ResourceStockGenesis.Source::container).toList(), hot.isPresent(), level.getGameTime());
                    candidate = new NextTree(grant.execution(), departure, Set.copyOf(state.sources().keySet()),
                            TimberProductionRequests.read(resources.state().orElseThrow(), state), new RouteWork<>(home.key.owner(), job.id(), "next", preparation::advance), preparation);
                    home.nextTrees.put(actor, candidate);
                }
                var execution = job.admission().successor();
                Optional<Optional<NextSource>> result;
                try (var trace = FrontierV3DelayTrace.operation(owner.owner, job.id(), reviewTick, state.revision())) {
                    boolean required = job.phase() == ForestryJob.Phase.DRAIN || job.phase() == ForestryJob.Phase.TO_TREE;
                    result = candidate.preparation().advance(environment, required,
                            () -> { if (required) wakeRoute(home, owner.owner, execution); else home.wake(execution); });
                }
                var discovery = candidate.selection().takeDiscovery();
                if (discovery != null) {
                    home.discovery = discovery;
                    home.ready.run();
                }
                if (job.phase() == ForestryJob.Phase.DRAIN || job.phase() == ForestryJob.Phase.TO_TREE) {
                    nextTreePending = result.isEmpty();
                    var selection = result.orElse(Optional.empty());
                    nextTree = selection.flatMap(NextSource::work).filter(work -> currentSources.available(
                            item.owner().subject(), work.felling().tree()));
                    boolean changed = nextTree.isPresent() && !ForestryWorkReview.currentNextTree(
                            state, bootstrap.ruleset(), execution, item.item(), nextTree.orElseThrow());
                    if (changed) {
                        // A peer can claim this tree while the route is being searched.
                        // Release the obsolete selection and prepare against current jobs.
                        home.nextTrees.remove(actor);
                        candidate.preparation().clear();
                        nextTree = Optional.empty();
                        nextTreePending = true;
                        home.wake(execution);
                    }
                    // One exhausted set can wake discovery without treating
                    // standing wood as removed or hindering another worker.
                    selection.filter(value -> !value.examined().isEmpty()).ifPresent(value -> {
                        home.discovery = new Discovery(state, value.examined(), value.examined().keySet());
                        home.ready.run();
                    });
                    var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
                    if (ActivityTrace.enabled(scope)) {
                        var details = new HashMap<>(candidate.preparation().observation());
                        details.put("candidates", candidate.selection().candidateCount);
                        details.put("examined", candidate.selection().examinedCount);
                        selection.flatMap(NextSource::work).ifPresent(work ->
                                details.put("selectedTree", work.felling().tree().id().value().toString()));
                        ActivityTrace.record(scope, execution, "forestry-recovery", ActivityTrace.Kind.DECISION,
                                nextTreePending ? "WAITING_NEXT_SOURCE" : nextTree.isPresent() ? "NEXT_SOURCE_READY" : "NO_NEXT_SOURCE",
                                changed ? "NEXT_TREE_CHANGED" : "NEXT_TREE_SELECTION", job.id().value(), reviewTick, state.revision(),
                                hot.isPresent() ? "HOT" : "COLD", details);
                    }
                }
            }
        }
        var input = new ForestryWorkReview.Input(actor, Optional.ofNullable(job), authority, body, settlement, item, resources.state().orElseThrow(), arrival, coldActor,
                offer, action, effect, deposit, transfer, coldTransfer, unavailable, ordinary, level.getGameTime(), returnDestination,
                routeRejected && !awaitingAlternate, nextTree, alternateApproach, nextTreePending, exitReady);
        coldTransfer.ifPresent(prepared -> { resources.prepareCold(prepared); home.coldStock.put(actor, prepared); });
        if (effect.filter(value -> value.cold().isPresent()).isPresent()) {
            owner.prepareColdWork(job, effect.orElseThrow()); home.coldWork.put(actor, effect.orElseThrow().intent());
        }
        if (action.orElse(null) instanceof ColdEquipmentUse.Prepared prepared) {
            tool.prepareCold(prepared); home.coldTools.put(actor, prepared);
        }
        send(home, owner, reply -> new PersistentForestry.ReviewWork(input, reply));
    }
    private static final class TreeApproachPreparation {
        private final ResidentProfile profile;
        private final ActorActuationFacts facts;
        private final TreeFelling felling;
        private final SurfaceAnchor origin;
        private final Set<SurfaceAnchor> rejected;
        private final Set<PedestrianGeometryRevision.Region> regions;
        private FrontierWorldState priorGeometry;
        private KnownPedestrianRouteKnowledge knowledge;
        private PedestrianContactSet contacts;

        TreeApproachPreparation(ResidentProfile profile, ActorActuationFacts facts,
                TreeFelling felling, SurfaceAnchor origin, Set<SurfaceAnchor> rejected) {
            this.profile = profile;
            this.facts = facts;
            this.felling = felling;
            this.origin = origin;
            this.rejected = rejected;
            regions = KnownPedestrianRouteKnowledge.geometryFootprint(List.of(new SurfaceAnchor(felling.batch().contact())), 6);
        }

        Optional<Optional<SurfaceAnchor>> advance(FrontierWorldState geometry) {
            if (priorGeometry == null || !KnownPedestrianRouteKnowledge.sameGeometryInputs(priorGeometry, geometry)) {
                if (priorGeometry != null && !KnownPedestrianRouteKnowledge.sameGeometryInputs(priorGeometry, geometry, regions))
                    contacts = null;
                knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, profile, facts, List.of());
                priorGeometry = geometry;
            }
            if (contacts == null) {
                contacts = new PedestrianContactSet(knowledge.interactionAccess(felling.batch().contact(),
                        io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN).candidates());
            }
            if (!contacts.advance(point -> !rejected.contains(point) && stableWorkStation(knowledge, felling, point), PreparationSliceBudget.bounded(24))) return Optional.empty();
            return workContact(knowledge, profile.settlementId(), origin, contacts.targets());
        }
    }

    /** The shared task-exclusion geometry removes future footing without
     * changing the world or crediting extraction. A route that avoids these
     * supports is conservative while the logs still block their volumes. */
    static final class ExitPreparation {
        private final TreeFelling felling;
        private volatile String reason = "NOT_STARTED", routeStatus = "", routeReason = "";
        private final ResidentProfile profile;
        private final ActorActuationFacts facts;
        private final Set<SurfaceAnchor> removed = new HashSet<>();
        private FrontierWorldState basis;
        private Set<PedestrianGeometryRevision.Region> footprint;
        ExitPreparation(TreeFelling felling, ResidentProfile profile, ActorActuationFacts facts) {
            this.felling = felling; this.profile = profile; this.facts = facts;
            felling.batch().effects().forEach(effect -> removed.add(new SurfaceAnchor(effect.target())));
        }
        boolean current(FrontierWorldState geometry) {
            return basis != null && (footprint == null ? KnownPedestrianRouteKnowledge.sameGeometryInputs(basis, geometry)
                    : KnownPedestrianRouteKnowledge.sameGeometryInputs(basis, geometry, footprint));
        }
        Optional<Optional<SurfaceAnchor>> advance(FrontierWorldState geometry) {
            basis = geometry; reason = "CHECKING_FOOTING"; routeStatus = ""; routeReason = "";
            var knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, profile, facts, List.of()).withTaskExclusions(removed);
            if (!retainedWorkSupport(knowledge, felling, felling.batch().workStation())) {
                reason = "UNSTABLE_WORK_SUPPORT"; return Optional.of(Optional.empty());
            }
            try {
                // A missing neighbouring observation is not an unusable contact.
                // Acquire its existing profiled endpoint dependency before making
                // a definitive footing decision; this parks the retained work.
                var station = felling.batch().workStation();
                if (!knowledge.geometry().clearanceKnown(station))
                    KnownPedestrianNavigation.approach(knowledge.localPlaceRequest(profile.settlementId(),
                            station, List.of(station), PedestrianRouteExtent.COMPLETE));
                if (!knowledge.clearStation(station)) { reason = "BLOCKED_WORK_STATION"; return Optional.of(Optional.empty()); }
                var targets = knowledge.interactionAccess(felling.batch().contact(),
                        io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN)
                        .candidates().stream().filter(point -> point.y() < felling.batch().contact().y())
                        .filter(knowledge::clearStation)
                        // Natural leaf support may decay when the tree is cut.
                        // Persistent authored foliage is not an expiring footing.
                        .filter(point -> stableFooting(knowledge, point))
                        .toList();
                if (targets.isEmpty()) { reason = "NO_STABLE_EXIT_CONTACT"; return Optional.of(Optional.empty()); }
                var route = KnownPedestrianNavigation.approach(knowledge.localPlaceRequest(profile.settlementId(),
                        felling.batch().workStation(), targets, PedestrianRouteExtent.COMPLETE));
                routeStatus = route.status().name(); routeReason = route.reason(); reason = "EXIT_READY";
                var unstable = route.route().stream().filter(point -> !stableFooting(knowledge, point)).toList();
                if (!unstable.isEmpty()) {
                    if (removed.size() + unstable.size() > TraversalRejoin.MAX_SURFACES) { reason = "UNSTABLE_EXIT_LIMIT"; return Optional.of(Optional.empty()); }
                    reason = "REFINING_UNSTABLE_EXIT";
                    removed.addAll(unstable); PedestrianRoutePlanning.retireCompletedReadPhase(); return Optional.empty();
                }
                footprint = KnownPedestrianRouteKnowledge.geometryFootprint(route.route(), 2);
                return Optional.of(Optional.of(felling.batch().workStation()));
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                routeStatus = unavailable.status().name(); routeReason = unavailable.getMessage();
                reason = unavailable.awaitable() ? "WAITING_EXIT_ROUTE" : "EXIT_ROUTE_UNAVAILABLE";
                return unavailable.awaitable() ? Optional.empty() : Optional.of(Optional.empty());
            }
        }
        private static boolean stableFooting(KnownPedestrianRouteKnowledge knowledge, SurfaceAnchor point) {
            return knowledge.geometry().collisions().flatMap(view -> view.cell(point.support())).flatMap(cell -> cell.observedState())
                    .map(block -> !block.properties().containsKey("distance")
                            || !block.properties().getOrDefault("persistent", "true").equals("false")).orElse(true);
        }
    }

    private static boolean canPrepareNextTree(ForestryJob job) {
        return job != null && switch (job.phase()) {
            case TO_TOOL, TAKE_TOOL, TO_STORE, DEPOSIT, DRAIN -> job.work().isEmpty();
            default -> ForestryWorkReview.canSelectAlternative(job);
        };
    }

    private static final class NextTreePreparation {
        private final ForestryJob job;
        private final TimberProductionRequests.Selection selectedSources;
        private final ResidentAuthorityState.Grant grant;
        private final ExactEquipmentState tool;
        private final FrontierRuleset rules;
        private final Set<TreeContact> rejected;
        private final Set<TreeId> exhausted;
        private final ResourceStockState stock;
        private final List<ContainerRecord> stores;
        private final boolean hot;
        private final SurfaceAnchor origin;
        private final Optional<ShipmentEndpoint> pickup;
        private final long tick;
        private final ForestryOwnerState state;
        private final ResidentAuthorityState authority;
        private final ActorActuationFacts facts;
        private FrontierWorldState priorGeometry;
        private KnownPedestrianRouteKnowledge knowledge;
        private PedestrianAlternativeRoutes<ForestryOwnerState.Source> routes;
        private final Map<TreeId, ForestryOwnerState.Source> examined = new HashMap<>();
        private volatile int candidateCount;
        private volatile int examinedCount;
        private final java.util.concurrent.atomic.AtomicReference<Discovery> discovery = new java.util.concurrent.atomic.AtomicReference<>();
        private boolean discoveryPublished;
        Discovery takeDiscovery() { return discovery.getAndSet(null); }

        NextTreePreparation(ForestryOwnerState state, ForestryJob job, ResidentAuthorityState.Grant grant,
                ResidentAuthorityState authority, ActorActuationFacts facts, ExactEquipmentState tool,
                FrontierWorldState geometry, SurfaceAnchor origin, Optional<ShipmentEndpoint> pickup,
                Set<TreeContact> rejected, Set<TreeId> exhausted, ResourceStockState stock, List<ContainerRecord> stores, boolean hot, long tick) {
            this.state = state;
            this.authority = authority;
            this.facts = facts;
            this.job = job;
            this.grant = grant;
            this.tool = tool;
            this.rejected = rejected;
            this.exhausted = exhausted;
            this.stock = stock;
            this.selectedSources = TimberProductionRequests.select(stock, state);
            this.stores = stores;
            this.hot = hot;
            this.tick = tick;
            rules = geometry.bootstrap().ruleset();
            this.origin = origin;
            this.pickup = pickup;
        }

        private List<ForestryOwnerState.Source> candidates() {
            // While an untouched current approach is pending, keep it running
            // and search other trees. A ready result must name another source.
            var used = state.jobs().values().stream()
                    .flatMap(value -> value.work().stream()).map(value -> value.felling().tree().id())
                    .collect(java.util.stream.Collectors.toSet());
            var candidates = state.sources().values().stream().filter(value -> value.tree().remaining() > 0
                            && value.tree().remaining() <= rules.forestry().cargoItems() && !used.contains(value.tree().declaration().id())
                            && !exhausted.contains(value.tree().declaration().id())
                            && selectedSources.maximumLogs(authority.profile().orElseThrow(), tool.item(), rules, value.tree()) > 0).toList();
            return FrontierV3ForestryRanking.rankTrees(rules, candidates, tool.item(), hot, origin, state.owner().subject(),
                    stock, stores, selectedSources.availableItems());
        }

        Optional<Optional<NextSource>> advance(FrontierWorldState geometry) {
            if (tool.retired()) return Optional.of(Optional.empty());
            if (priorGeometry == null || !KnownPedestrianRouteKnowledge.sameGeometryInputs(priorGeometry, geometry)) {
                var passages = pickup.map(endpoint -> ShipmentEndpointComposition.passages(geometry, endpoint)).orElse(List.of());
                knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, authority.profile().orElseThrow(), facts, passages);
                priorGeometry = geometry;
            }
            if (routes == null) {
                var candidates = candidates();
                candidateCount = candidates.size();
                routes = PedestrianAlternativeRoutes.sharedSearch(candidates, this::contacts, 2);
            }
            var result = routes.advance((start, targets) -> knowledge.localPlaceRequest(state.owner().subject(), start, targets, PedestrianRouteExtent.ACTIVITY_SEGMENT),
                    origin, knowledge::clearStation, PreparationSliceBudget.bounded(24));
            if (result.isEmpty() && routes.contactsPrepared() && !discoveryPublished && !examined.isEmpty()) {
                // Standing wood with no prepared approach is not near-term
                // supply. One completed pass may discover another source while
                // all acquired paths keep computing; it proves no unreachability.
                discoveryPublished = true;
                discovery.set(new Discovery(state, examined, examined.keySet()));
            }
            return result.map(selected -> Optional.of(new NextSource(selected.map(this::work), selected.isEmpty() ? examined : Map.of())));
        }

        private TreeFelling felling(ForestTree tree, SurfaceAnchor station, int logs) {
            var operation = job.id().value() + "/" + tree.declaration().id().value() + "/" + tree.revision();
            return TreeFelling.prepareKnown(tree, grant.execution(), station, operation, rules.forestry(), logs);
        }

        private List<SurfaceAnchor> contacts(ForestryOwnerState.Source source) {
            examinedCount++;
            var tree = source.tree();
            int logs = Math.min(TreeFelling.affordableLogs(tree, tool.item(), rules),
                    selectedSources.maximumLogs(authority.profile().orElseThrow(), tool.item(), rules, tree));
            if (logs == 0) return List.of();
            var prepared = felling(tree, origin, logs);
            var batch = prepared.batch();
            examined.put(tree.declaration().id(), source);
            return knowledge.interactionAccess(batch.contact(),
                    io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN)
                    .candidates().stream().filter(point -> stableWorkStation(knowledge, prepared, point))
                    .filter(point -> !rejected.contains(new TreeContact(tree.declaration().id(), point))).toList();
        }

        private ForestryJob.Work work(PedestrianRouteCandidates.Selected<ForestryOwnerState.Source> result) {
            var tree = result.value().tree();
            var felling = felling(tree, result.route().destination().orElseThrow(), Math.min(TreeFelling.affordableLogs(tree, tool.item(), rules),
                    selectedSources.maximumLogs(authority.profile().orElseThrow(), tool.item(), rules, tree)));
            long units = felling.batch().effects().stream().mapToLong(effect -> rules.workCatalog().require(effect.definition().before().kind(), WorkOperation.EXTRACT).workUnits()).sum();
            return new ForestryJob.Work(felling, 0, WorkProgress.pending(units, tick), Optional.empty(), Optional.empty());
        }
    }

    private void retireColdStock(Home home, ForestryOwnerState current, FrontierV3SecurityOwners.ResourceHandle stock, long tick) {
        for (var iterator = home.coldStock.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next(); var request = entry.getValue(); var job = current.jobs().get(entry.getKey());
            if (stock.state().filter(state -> state.accepted(request)).isPresent() || job == null || !job.stock().equals(Optional.of(request))) {
                if (!stock.state().orElseThrow().accepted(request)) home.cargo.rejected(request.order(), tick, bootstrap.ruleset());
                stock.completeCold(request); iterator.remove();
            }
        }
    }
    private void retireColdTools(Home home, ForestryOwnerState current) {
        for (var iterator = home.coldTools.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next(); var request = entry.getValue(); var job = current.jobs().get(entry.getKey());
            var item = bindings.equipment().get(request.target().subject());
            if (job == null || !job.toolRequest().equals(Optional.of(request)) || item.state().filter(value -> value.coldUse().last().filter(last -> last.request().equals(request)).isPresent()).isPresent()) {
                item.completeCold(request); iterator.remove();
            }
        }
    }
    private Optional<ColdEquipmentUse.Prepared> coldTool(ForestryJob job, ResidentAuthorityState.Grant grant, ExactEquipmentState item,
            FrontierV3SecurityOwners.ResourceHandle resources, OwnedWorkEffect.ColdResult actor) {
        boolean taking = job.phase() == ForestryJob.Phase.TAKE_TOOL;
        var endpoint = taking ? job.toolClaim().source() : job.toolReturn();
        if (!actor.actor().body().location().supportingSurface().equals(endpoint.station())) return Optional.empty();
        var stock = resources.state().orElseThrow(); var source = stock.sources().containers().get(endpoint.containerId());
        if (source == null || !source.permitsCold() || bindings.containerEquipment(source.container()).stream().anyMatch(handle -> handle.state().isEmpty() || handle.failed() || handle.state().orElseThrow().nativePending())) return Optional.empty();
        var snapshot = FrontierV3ColdStorageCapacity.captureExact(bindings, resources, source); if (snapshot.isEmpty()) return Optional.empty();
        var capacity = snapshot.orElseThrow().capacity();
        var exact = snapshot.orElseThrow().exact();
        var slots = new ArrayList<Integer>();
        if (taking && item.item().custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(source.container())) slots.add(slot.slot());
        else if (!taking) {
            var sections = new HashSet<ContainerSectionId>();
            for (int slot = 0; slot < capacity.layout().capacity(); slot++) if (!exact.slots().containsKey(slot)
                    && sections.add(capacity.layout().sectionAt(slot))) slots.add(slot);
        }
        for (var slot : slots) {
            var claim = new ContainerColdLease.Claim(source, new OwnerOperationId(item.owner(), OwnerOperationId.Kind.CONTAINER_COLD_USE, item.revision() + 1),
                    job.actor(), item.item(), taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE, slot, capacity, exact, endpoint);
            var request = new ColdEquipmentUse.Prepared(item.owner(), new OwnerOperationId(grant.controller(), OwnerOperationId.Kind.EQUIPMENT_COLD_TRANSFER,
                    item.acceptedSequences().getOrDefault(grant.controller(), 0L) + 1), item.revision(), job.toolClaim().operation(), grant, actor.actor(), actor.vacancy(), claim);
            try { request.source().requireCapacity(stock.resources()); return Optional.of(request); } catch (IllegalArgumentException full) { /* Another declared compartment may fit. */ }
        }
        return Optional.empty();
    }
    private static boolean requiresTransfer(ForestryJob job, ExactEquipmentState item) {
        if (job.toolRequest().isPresent() || item.retired() || item.nativePending() || !item.reservation().equals(Optional.of(job.toolClaim()))) return false;
        return job.phase() == ForestryJob.Phase.TAKE_TOOL && item.item().custody() instanceof InventoryCustody.ContainerSlot
                || job.phase() == ForestryJob.Phase.RETURN_TOOL && item.item().custody().equals(new InventoryCustody.Actor(job.actor()));
    }
    private void send(Home home, FrontierV3SecurityOwners.ForestryHandle owner,
            java.util.function.Function<org.apache.pekko.actor.typed.ActorRef<PersistentForestry.Receipt>, PersistentForestry.Command> request) {
        home.retry = request;
        home.delivery = AskPattern.<PersistentForestry.Command, PersistentForestry.Receipt>ask(owner.actor, request::apply, Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
        home.delivery.whenComplete((ignored, failure) -> home.ready.run());
    }

}
