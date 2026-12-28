package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.ForestTree;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TreeFelling;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TreeId;
import io.farfrontier.palemirror.frontier.v3.model.forestry.ForestRegion;
import io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TreeReference;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TimberRanking;
import java.util.*;

/** Owner selection shared by the native resident environment and the COLD driver.
 * Geometry and all publication predecessors belong to the captured input. */
public final class TimberWorkSelection {
    private TimberWorkSelection() { }
    public record Person(ResidentAuthorityState authority, ActorBodyOwnerState body, ActorActuationFacts facts, boolean hot, Optional<OwnedWorkEffect.ColdResult> cold) { }
    public record Tool(ExactEquipmentState state, EquipmentContainerMove.Source storage, EquipmentContainerMove.Storage returning, boolean hot, boolean cold) { }
    public record Input(FrontierWorldState geometry, ForestryOwnerState forest, SettlementEconomyState economy, List<Person> people, List<Tool> tools, SettlementActivityState household, ResourceStockState stock,
        List<ContainerRecord> stores, Set<TreeContact> rejected, Set<TreeId> exhausted, long tick) { }
    public record TreeContact(TreeId tree, SurfaceAnchor station) { }
    public static Optional<Optional<SurfaceAnchor>> workContact(KnownPedestrianRouteKnowledge knowledge, SubjectId settlement,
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
    public static boolean stableWorkStation(KnownPedestrianRouteKnowledge knowledge, TreeFelling felling, SurfaceAnchor point) {
        return knowledge.clearStation(point) && retainedWorkSupport(knowledge, felling, point);
    }
    public static boolean retainedWorkSupport(KnownPedestrianRouteKnowledge knowledge, TreeFelling felling, SurfaceAnchor point) {
        return stableFooting(knowledge, point)
                && felling.batch().effects().stream().noneMatch(effect -> effect.target().equals(point.support()));
    }
    /** Foliage to cut when a tree's own crown covers every place from which its trunk can be worked.
     * Only for a fully surveyed trunk without a footing; anything but permitted natural leaves stays. */
    public static Optional<ApproachClearing> clearing(KnownPedestrianRouteKnowledge knowledge, ForestTree tree, ForestryRules rules) {
        return rules.clearing().flatMap(limits -> {
            var declaration = tree.declaration();
            return ApproachClearing.find(knowledge.geometry(), TreeFelling.contact(tree), BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN,
                    Math.min(limits.maximumBlocks(), ForestTree.MAX_CLEARED - tree.cleared().size()), new ApproachClearing.Permission() {
                @Override public boolean removable(BlockPosition position, NavigationBlockState state) {
                    return limits.permits(state.kind(), state.properties()) && declaration.footprint().contains(ForestRegion.containing(position))
                            && !tree.cleared().containsKey(position);
                }
                @Override public boolean footing(SurfaceAnchor support) {
                    return stableFooting(knowledge, support) && declaration.logs().indexOf(declaration.origin(), support.support()) < 0;
                }
            });
        });
    }
    public static TreeFelling clear(KnownPedestrianRouteKnowledge knowledge, ApproachClearing clearing, ForestTree tree,
            ActorExecutionId execution, String operation, ForestryRules rules) {
        var view = knowledge.geometry().collisions().orElseThrow(); var foliage = new HashMap<BlockPosition, BlockExtraction.Block>();
        for (var position : clearing.blocks()) {
            var state = view.cell(position).orElseThrow().observedState().orElseThrow();
            foliage.put(position, new BlockExtraction.Block(state.kind(), state.properties()));
        }
        return TreeFelling.prepareClearing(tree, execution, clearing.station(), operation, rules, foliage);
    }
    /** A visit that takes the whole tree also sets the next one. */
    public static long workUnits(FrontierRuleset rules, ForestTree tree, TreeFelling felling) {
        boolean last = !felling.clearing() && felling.batch().effects().size() == tree.remaining()
                && tree.extractionOperations().size() + tree.remaining() == tree.declaration().logs().size();
        return Math.addExact(workUnits(rules, felling), last ? plantingUnits(rules) : 0);
    }
    public static long plantingUnits(FrontierRuleset rules) {
        return rules.forestry().replanting().map(ForestryRules.Replanting::workUnits).orElse(0);
    }
    private static long workUnits(FrontierRuleset rules, TreeFelling felling) {
        long units = 0;
        for (var effect : felling.batch().effects()) {
            var definition = rules.workCatalog().require(effect.definition().before().kind(), WorkOperation.EXTRACT);
            if (definition.capability() != HumanCapability.EXTRACTION) throw new IllegalArgumentException("tree labour has another declared capability");
            units = Math.addExact(units, definition.workUnits());
        }
        return units;
    }
    public record ContactSurvey(SubjectId tool, TreeReference tree,
            Map<PedestrianGeometryRevision.Region, Set<BlockPosition>> missing, Object revision) {
        static Optional<ContactSurvey> from(SubjectId tool, TreeReference tree, BlockWorkAccess.Assessment access,
                KnownPedestrianRouteKnowledge knowledge) {
            return access.coverageComplete() ? Optional.empty() : Optional.of(new ContactSurvey(tool, tree,
                    access.missingGeometry(), knowledge.stationRevision(access.missingGeometry().keySet())));
        }
    }
    public record Result(Optional<ForestryJob> job, Set<TreeId> explorationSources, Optional<ContactSurvey> contactSurvey) {
        Result(Optional<ForestryJob> job) { this(job, Set.of(), Optional.empty()); }
        public Result { explorationSources = Set.copyOf(explorationSources); }
    }
    public static boolean stableFooting(KnownPedestrianRouteKnowledge knowledge, SurfaceAnchor point) {
            return knowledge.geometry().collisions().flatMap(view -> view.cell(point.support())).flatMap(cell -> cell.observedState())
                    .map(block -> !io.farfrontier.palemirror.frontier.v3.model.geometry.ApproachClearing.naturalLeaves(block)).orElse(true);
        }

    public static final class Preparation {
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
        String traceGate = "FILTERING", routeReason = "", traceSource = "", traceTool = "";
        boolean traceSourceCold, traceWorkerHot, traceSourceNative;
        boolean toolRouteReady, contactCoverageComplete;
        int observedContacts = -1;
        String traceWorkContact = "";
        String traceWorker = "";
        final TimberProductionRequests.Selection selectedSources;
        public Preparation(Input input) { this.input = input; geometry = input.geometry(); latestGeometry = geometry;
            selectedSources = TimberProductionRequests.select(input.stock(), input.forest()); }
        public Input input() { return input; }
        public void observe(FrontierWorldState next) { latestGeometry = Objects.requireNonNull(next); }
        public String status() { return traceGate; }
        public Optional<Result> advance() { return advanceStep(); }
        public Map<String, Object> diagnosticFacts(Optional<Result> result) {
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
            return facts;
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
                rankedTrees = TimberRanking.rankTrees(rules, selected, item.item(), worker.hot(), pickup, home,
                        input.stock(), input.stores(), selectedSources.availableItems(),
                        io.farfrontier.palemirror.frontier.v3.model.forestry.HusbandryGround.of(geometry.bootstrap()));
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
                    return offer(rules, worker, item, endpoint, returnEndpoint, returnSlot, acquire, candidate,
                            TreeFelling.prepareKnown(selected, acquire.successor(), station.orElseThrow(), acquire.successor().activityOwnerId().value(), rules.forestry(), logs));
                if (logs > 0 && access.coverageComplete() && access.candidates().isEmpty()) {
                    var opening = clearing(knowledge, selected, rules.forestry())
                            .filter(value -> !input.rejected().contains(new TreeContact(selected.declaration().id(), value.station())));
                    if (opening.isPresent())
                        return offer(rules, worker, item, endpoint, returnEndpoint, returnSlot, acquire, candidate,
                                clear(knowledge, opening.orElseThrow(), selected, acquire.successor(), acquire.successor().activityOwnerId().value(), rules.forestry()));
                }
                if (!access.coverageComplete()) {
                    if (contactSurvey.isEmpty()) contactSurvey = ContactSurvey.from(item.owner().subject(), selected.reference(), access, knowledge);
                } else explorationSources.add(selected.declaration().id());
            }
            return Optional.empty();
        }

        private Optional<Result> offer(FrontierRuleset rules, Person worker, ExactEquipmentState item,
                ShipmentEndpoint endpoint, ShipmentEndpoint returnEndpoint, InventoryCustody.ContainerSlot returnSlot,
                ResidentAuthorityChange.Acquire acquire, ForestryOwnerState.Source selected, TreeFelling felling) {
            var controller = input.forest().owner();
            traceSource = selected.tree().declaration().id().value().toString();
            var claim = new ExactEquipmentChange.Reserve(item.owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.EQUIPMENT_RESERVE,
                    item.acceptedSequences().getOrDefault(controller, 0L) + 1), item.revision(), item.item(), acquire, endpoint);
            long units = workUnits(rules, selected.tree(), felling);
            traceGate = "OFFER_READY"; routeReason = "";
            var work = new ForestryJob.Work(felling, 0, WorkProgress.pending(units, input.tick()), Optional.empty(), Optional.empty());
            return Optional.of(new Result(Optional.of(new ForestryJob(acquire, ForestryJob.Phase.ADMITTING, claim, returnEndpoint, returnSlot, Optional.empty(), Optional.of(work),
                    Optional.empty(), Optional.empty(), worker.body().body().location().supportingSurface(), Optional.empty(), 1, input.tick())
                    .withSourceUse(selectedSources.forTree(worker.authority().profile().orElseThrow(), item.item(), rules, selected.tree()).orElseThrow().use()))));
        }
    }

    public static final class ExitPreparation {
        private final TreeFelling felling;
        private volatile String reason = "NOT_STARTED", routeStatus = "", routeReason = "";
        private final ResidentProfile profile;
        private final ActorActuationFacts facts;
        private final Set<SurfaceAnchor> removed = new HashSet<>();
        private FrontierWorldState basis;
        private Set<PedestrianGeometryRevision.Region> footprint;
        public ExitPreparation(TreeFelling felling, ResidentProfile profile, ActorActuationFacts facts) {
            this.felling = felling; this.profile = profile; this.facts = facts;
            felling.batch().effects().forEach(effect -> removed.add(new SurfaceAnchor(effect.target())));
        }
        public String reason() { return reason; }
        public String routeStatus() { return routeStatus; }
        public String routeReason() { return routeReason; }
        public boolean current(FrontierWorldState geometry) {
            return basis != null && (footprint == null ? KnownPedestrianRouteKnowledge.sameGeometryInputs(basis, geometry)
                    : KnownPedestrianRouteKnowledge.sameGeometryInputs(basis, geometry, footprint));
        }
        public Optional<Optional<SurfaceAnchor>> advance(FrontierWorldState geometry) {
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
                if (felling.clearing()) {
                    // The worker walked in over this ground and removes nothing they stand on.
                    reason = "EXIT_READY"; footprint = KnownPedestrianRouteKnowledge.geometryFootprint(List.of(station), 2);
                    return Optional.of(Optional.of(station));
                }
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
    }
}
