package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.TimberWorkSelection.TreeContact;
import java.util.*;

/** The next tree of a retained forestry visit, shared by the native environment and the COLD
 * driver. A worker who already carries logs looks only for the same product, within the cargo
 * limit and no farther away than the nearest store: walking home between two neighbouring trees
 * costs more than the trees. The caller names the load at departure: a search made on the way
 * to the store departs from there with empty hands. */
public final class TimberContinuation {
    public record Next(Optional<ForestryJob.Work> work, Map<TreeId, ForestryOwnerState.Source> examined) {
        public Next { Objects.requireNonNull(work); examined = Map.copyOf(examined); }
    }
    public record Load(String item, int quantity) { }

    /** Logs in the worker's hands. Empty when the visit carries nothing. */
    public static Optional<Load> load(ResourceStockState stock, ForestryJob job) {
        var cargo = stock.resources().accounts().get(job.cargoAccount());
        return cargo == null || cargo.lotQuantities().isEmpty() ? Optional.empty()
                : Optional.of(new Load(stock.resources().lots().get(cargo.lotQuantities().keySet().iterator().next()).itemKind(),
                        cargo.lotQuantities().values().stream().mapToInt(Integer::intValue).sum()));
    }
    public static boolean fits(FrontierRuleset rules, Optional<Load> load, ForestTree tree) {
        int carried = load.map(Load::quantity).orElse(0);
        return tree.remaining() > 0 && carried + tree.remaining() <= rules.forestry().cargoItems()
                && load.filter(value -> !value.item().equals(product(rules, tree))).isEmpty();
    }
    private static String product(FrontierRuleset rules, ForestTree tree) {
        var declared = tree.declaration();
        return rules.forestry().requireHarvest(declared.species(), declared.logs().block(0).kind()).outputItem();
    }

    private final ForestryJob job;
    private final TimberProductionRequests.Selection selectedSources;
    private final ResidentAuthorityState.Grant grant;
    private final ExactEquipmentState tool;
    private final FrontierRuleset rules;
    private final io.farfrontier.palemirror.frontier.v3.model.forestry.HusbandryGround ground;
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
    private final Optional<Load> load;
    private FrontierWorldState priorGeometry;
    private KnownPedestrianRouteKnowledge knowledge;
    private PedestrianAlternativeRoutes<ForestryOwnerState.Source> routes;
    private final Map<TreeId, ForestryOwnerState.Source> examined = new HashMap<>();
    private final Map<TreeId, ApproachClearing> covered = new HashMap<>();
    private volatile int candidateCount;
    private volatile int examinedCount;
    private final java.util.concurrent.atomic.AtomicReference<Map<TreeId, ForestryOwnerState.Source>> discovery = new java.util.concurrent.atomic.AtomicReference<>();
    private boolean discoveryPublished;

    public TimberContinuation(ForestryOwnerState state, ForestryJob job, ResidentAuthorityState.Grant grant,
            ResidentAuthorityState authority, ActorActuationFacts facts, ExactEquipmentState tool,
            FrontierWorldState geometry, SurfaceAnchor origin, Optional<ShipmentEndpoint> pickup,
            Set<TreeContact> rejected, Set<TreeId> exhausted, ResourceStockState stock, List<ContainerRecord> stores, boolean hot, long tick, Optional<Load> load) {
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
        ground = io.farfrontier.palemirror.frontier.v3.model.forestry.HusbandryGround.of(geometry.bootstrap());
        this.origin = origin;
        this.pickup = pickup;
        this.load = load;
    }

    /** Sources of one finished pass without a prepared approach, once. */
    public Map<TreeId, ForestryOwnerState.Source> takeDiscovery() { return discovery.getAndSet(null); }
    public int candidateCount() { return candidateCount; }
    public int examinedCount() { return examinedCount; }

    /** While an untouched current approach is pending, keep it running
     * and search other trees. A ready result must name another source. */
    public List<ForestryOwnerState.Source> candidates() {
        var used = state.jobs().values().stream()
                .flatMap(value -> value.work().stream()).map(value -> value.felling().tree().id())
                .collect(java.util.stream.Collectors.toSet());
        long reach = load.map(value -> storeDistance(value.item())).orElse(Long.MAX_VALUE);
        var candidates = state.sources().values().stream().filter(value -> fits(rules, load, value.tree())
                        && !used.contains(value.tree().declaration().id())
                        && !exhausted.contains(value.tree().declaration().id())
                        && origin.support().manhattanDistance(value.tree().declaration().origin()) <= reach
                        && selectedSources.maximumLogs(authority.profile().orElseThrow(), tool.item(), rules, value.tree()) > 0).toList();
        return TimberRanking.rankTrees(rules, candidates, tool.item(), hot, origin, state.owner().subject(),
                stock, stores, selectedSources.availableItems(), ground);
    }
    private long storeDistance(String item) {
        return TimberRanking.receivers(stores, state.owner().subject(), stock, item).stream()
                .mapToLong(origin.support()::manhattanDistance).min().orElse(0);
    }

    public Optional<Optional<Next>> advance(FrontierWorldState geometry) {
        if (tool.retired()) return Optional.of(Optional.empty());
        if (priorGeometry == null || !KnownPedestrianRouteKnowledge.sameGeometryInputs(priorGeometry, geometry)) {
            var passages = pickup.map(endpoint -> ShipmentEndpointComposition.passages(geometry, endpoint)).orElse(List.of());
            knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, authority.profile().orElseThrow(), facts, passages);
            priorGeometry = geometry; covered.clear();
        }
        if (routes == null) {
            var candidates = candidates();
            candidateCount = candidates.size();
            routes = PedestrianAlternativeRoutes.sharedSearch(candidates, this::contacts, 2);
        }
        var result = routes.advance((start, targets) -> knowledge.localPlaceRequest(state.owner().subject(), start, targets, PedestrianRouteExtent.ACTIVITY_SEGMENT),
                origin, knowledge::clearStation, PreparationSliceBudget.bounded(24));
        // Trees too far for a loaded worker are not evidence that wood is missing.
        if (load.isEmpty() && result.isEmpty() && routes.contactsPrepared() && !discoveryPublished && !examined.isEmpty()) {
            // Standing wood with no prepared approach is not near-term
            // supply. One completed pass may discover another source while
            // all acquired paths keep computing; it proves no unreachability.
            discoveryPublished = true;
            discovery.set(Map.copyOf(examined));
        }
        return result.map(selected -> Optional.of(new Next(selected.map(this::work),
                selected.isEmpty() && load.isEmpty() ? examined : Map.of())));
    }

    private TreeFelling felling(ForestTree tree, SurfaceAnchor station, int logs) {
        var operation = job.id().value() + "/" + tree.declaration().id().value() + "/" + tree.revision();
        return TreeFelling.prepareKnown(tree, grant.execution(), station, operation, rules.forestry(), logs);
    }

    private List<SurfaceAnchor> contacts(ForestryOwnerState.Source source) {
        examinedCount++;
        var tree = source.tree();
        int logs = logs(tree);
        if (logs == 0) return List.of();
        var prepared = felling(tree, origin, logs);
        examined.put(tree.declaration().id(), source);
        var access = knowledge.interactionAccess(prepared.batch().contact(), BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN);
        if (access.coverageComplete() && access.candidates().isEmpty()) {
            var opening = TimberWorkSelection.clearing(knowledge, tree, rules.forestry())
                    .filter(value -> !rejected.contains(new TreeContact(tree.declaration().id(), value.station())));
            opening.ifPresent(value -> covered.put(tree.declaration().id(), value));
            return opening.map(value -> List.of(value.station())).orElse(List.of());
        }
        return access.candidates().stream().filter(point -> TimberWorkSelection.stableWorkStation(knowledge, prepared, point))
                .filter(point -> !rejected.contains(new TreeContact(tree.declaration().id(), point))).toList();
    }
    private int logs(ForestTree tree) {
        return Math.min(TreeFelling.affordableLogs(tree, tool.item(), rules),
                selectedSources.maximumLogs(authority.profile().orElseThrow(), tool.item(), rules, tree));
    }

    private ForestryJob.Work work(PedestrianRouteCandidates.Selected<ForestryOwnerState.Source> result) {
        var tree = result.value().tree();
        var opening = covered.get(tree.declaration().id());
        var felling = opening == null ? felling(tree, result.route().destination().orElseThrow(), logs(tree))
                : TimberWorkSelection.clear(knowledge, opening, tree, grant.execution(),
                        job.id().value() + "/" + tree.declaration().id().value() + "/" + tree.revision(), rules.forestry());
        return new ForestryJob.Work(felling, 0, WorkProgress.pending(TimberWorkSelection.workUnits(rules, tree, felling), tick), Optional.empty(), Optional.empty());
    }
}
