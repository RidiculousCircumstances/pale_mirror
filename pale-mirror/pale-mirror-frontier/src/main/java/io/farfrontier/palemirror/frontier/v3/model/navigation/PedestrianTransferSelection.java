package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import java.util.function.*;

/** Shared cargo legs and bounded lookahead over complete cargo/participant pairs.
 * Owns calculation cursors only, never worker appointments or resource claims. */
public final class PedestrianTransferSelection<Cargo, Worker> {
    public record Selected<Cargo, Worker>(Cargo cargo, Worker worker, List<SurfaceAnchor> cargoRoute, List<SurfaceAnchor> approach,
                                          SurfaceAnchor pickup, SurfaceAnchor destination) { }
    private record Indexed<T>(long index, T value, PedestrianRouteRequest request) { }
    private static boolean hasDestination(PedestrianRouteResult result) {
        return result.destination().isPresent() || result.estimate().isPresent();
    }
    private final class Match {
        Indexed<Cargo> transfer;
        Optional<PedestrianRouteResult> cargoRoute;
        Optional<SurfaceAnchor> proposedContact;
        PedestrianRouteCandidates<Worker> approaches;
        final boolean metadataOnly;
        boolean blocked;
        Match(PedestrianRouteCandidates.Selected<Indexed<Cargo>> selected, boolean metadataOnly) {
            this.transfer = selected.value();
            this.cargoRoute = selected.proof();
            this.proposedContact = selected.proposedContact();
            this.metadataOnly = metadataOnly;
        }
    }
    private final PedestrianRouteCandidates<Indexed<Cargo>> transfers;
    private final int window;
    private final Function<Worker, ?> workerIdentity;
    private List<Worker> workers = List.of();
    private final List<Object> workerSlots = new ArrayList<>();
    /** Ordered: slots freed together are reused in this order, which decides between equally good workers. */
    private final Map<Object, Integer> workerIndices = new LinkedHashMap<>();
    private final ArrayDeque<Integer> vacantWorkerSlots = new ArrayDeque<>();
    private Map<Object, Worker> workerFacts = Map.of();
    private final Set<Long> workerRejected = new LinkedHashSet<>();
    private List<Long> retryIndices = List.of();
    private PedestrianRouteCandidates<Indexed<Cargo>> workerRetries;
    private boolean retryTurn, producerBlocked, producerExhausted, producerTurn = true;
    private final List<Match> matches = new ArrayList<>();
    private Match metadata, observed;
    private int nextMatch;
    private String phase = "SELECTING_TRANSFER";
    private boolean awaitingWorkers, routeWaitPublished;

    public PedestrianTransferSelection(long choices, int window) { this(choices, window, Function.identity()); }
    public PedestrianTransferSelection(long choices, int window, Function<Worker, ?> workerIdentity) {
        transfers = new PedestrianRouteCandidates<>(choices, window); this.window = window;
        this.workerIdentity = Objects.requireNonNull(workerIdentity);
    }
    public String phase() { return phase; }
    public boolean awaitingWorkers() { return awaitingWorkers; }
    public void refreshDescriptions() {
        reconsiderChoices();
        for (var match : allMatches()) if (match.approaches != null) match.approaches.reconsiderDescriptions();
    }
    public void extendChoices(long count) { transfers.extendTo(count); producerExhausted = producerBlocked = false; }
    public void preferTransfers(Collection<Long> indices) { transfers.prefer(indices); }
    public void deferTransferFallbackAcquisition(boolean defer) { transfers.deferFallbackAcquisition(defer); }
    private List<Match> allMatches() {
        if (metadata == null) return List.copyOf(matches);
        var all = new ArrayList<>(matches); all.add(metadata); return all;
    }
    public void prefetchPending() {
        transfers.prefetchPending();
        if (workerRetries != null) workerRetries.prefetchPending();
        for (var match : allMatches()) if (match.approaches != null) match.approaches.prefetchPending();
    }
    public void reconsiderChoices() {
        producerExhausted = producerBlocked = false;
        transfers.reconsiderDescriptions();
        if (workerRetries != null) workerRetries.reconsiderDescriptions();
    }
    private void reconsiderWorkers() {
        if (workerRejected.isEmpty()) return;
        reconsiderChoices();
        if (workerRetries == null) {
            retryIndices = List.copyOf(workerRejected);
            workerRetries = new PedestrianRouteCandidates<>(retryIndices.size(), window);
            retryTurn = true;
        }
    }
    private void refreshWorkers(List<Worker> current) {
        if (workers.equals(current)) return;
        var facts = new LinkedHashMap<Object, Worker>();
        for (var worker : current) {
            var identity = Objects.requireNonNull(workerIdentity.apply(worker));
            if (facts.put(identity, worker) != null) throw new IllegalArgumentException("duplicate participant identity");
        }
        // Reuse vacant slots, bounding metadata by the largest concurrent pool.
        // An unrelated arrival/departure must not reset another worker's search.
        for (var iterator = workerIndices.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next();
            if (facts.containsKey(entry.getKey())) continue;
            int index = entry.getValue(); iterator.remove(); workerSlots.set(index, null); vacantWorkerSlots.addLast(index);
            for (var match : allMatches()) if (match.approaches != null) match.approaches.retireChoice(index);
        }
        for (var identity : facts.keySet()) if (!workerIndices.containsKey(identity)) {
            int index;
            if (vacantWorkerSlots.isEmpty()) { index = workerSlots.size(); workerSlots.add(identity); }
            else { index = vacantWorkerSlots.removeFirst(); workerSlots.set(index, identity); }
            workerIndices.put(identity, index);
        }
        workers = current; workerFacts = Map.copyOf(facts);
        for (var match : allMatches()) if (match.approaches != null) {
            match.approaches.extendTo(workerSlots.size());
            match.approaches.reconsiderDescriptions(); match.blocked = false;
        }
        reconsiderWorkers();
    }
    public PedestrianRouteCandidates.Progress transferProgress() { return transfers.progress(); }
    public Optional<PedestrianRouteCandidates.Progress> approachProgress() {
        return observed == null ? Optional.empty() : Optional.ofNullable(observed.approaches).map(PedestrianRouteCandidates::progress);
    }
    private boolean retained(long index) {
        return matches.stream().anyMatch(match -> match.transfer.index() == index)
                || metadata != null && metadata.transfer.index() == index;
    }
    private void release(Match match) {
        // Reopen metadata-only alternatives when actual retained capacity is
        // released; merely rotating the metadata tail does not trigger a rescan.
        if (matches.remove(match)) reconsiderChoices();
        if (metadata == match) metadata = null;
        if (observed == match) observed = null;
    }
    /** An outer empty means CPU work or an addressed wait. A present empty
     * means no currently eligible complete pair remains. */
    public Optional<Optional<Selected<Cargo, Worker>>> advance(
            LongFunction<Optional<PedestrianRouteCandidates.Choice<Cargo>>> describeTransfer,
            Supplier<List<Worker>> availableWorkers,
            BiFunction<Worker, Cargo, Optional<PedestrianRouteRequest>> describeApproach,
            PreparationSliceBudget budget) {
        if (awaitingWorkers) producerTurn = false;
        awaitingWorkers = false;
        if (routeWaitPublished) {
            producerBlocked = false;
            for (var match : matches) match.blocked = false;
            routeWaitPublished = false;
        }
        refreshWorkers(List.copyOf(availableWorkers.get()));
        // A zero-cost exhausted child cannot spin this wrapper indefinitely.
        // Actual search/metadata transitions spend the shared caller budget.
        for (int visits = 0; visits < 2 * (window + 2) && budget.hasCapacity(); visits++) {
            if (visits > 0 && parkForRoutes()) return Optional.empty();
            boolean produce = metadata == null && (producerTurn || matches.isEmpty()) && !producerExhausted;
            producerTurn = !producerTurn;
            if (produce) {
                phase = "SELECTING_TRANSFER";
                boolean retry = workerRetries != null && retryTurn;
                var enumerator = retry ? workerRetries : transfers;
                boolean metadataOnly = matches.size() == window;
                var result = enumerator.advance(index -> {
                    long actual = retry ? retryIndices.get(Math.toIntExact(index)) : index;
                    if (retained(actual) || !retry && workerRejected.contains(actual)) return Optional.empty();
                    return describeTransfer.apply(actual).map(choice -> new PedestrianRouteCandidates.Choice<>(
                            new Indexed<>(actual, choice.value(), choice.request()), choice.request(), choice.proposedContact()));
                }, budget, metadataOnly ? 0 : window, false);
                producerBlocked = enumerator.waitingForRoutes();
                if (result.isEmpty()) { retryTurn = !retry; }
                else if (result.orElseThrow().isEmpty()) {
                    if (retry) { workerRetries = null; retryIndices = List.of(); producerBlocked = false; }
                    else if (workerRetries != null) retryTurn = true;
                    else producerExhausted = true;
                } else {
                    var match = new Match(result.orElseThrow().orElseThrow(), metadataOnly);
                    if (metadataOnly) metadata = match; else matches.add(match);
                    observed = match; producerBlocked = false;
                    if (workers.isEmpty()) {
                        awaitingWorkers = true; phase = "WAITING_WORKER"; prefetchPending(); return Optional.empty();
                    }
                }
            } else {
                var all = allMatches();
                if (all.isEmpty()) {
                    if (producerExhausted) { phase = "EXHAUSTED"; return Optional.of(Optional.empty()); }
                    continue;
                }
                var match = all.get(Math.floorMod(nextMatch++, all.size())); observed = match;
                var transfer = match.transfer;
                Optional<PedestrianRouteCandidates.Choice<Cargo>> current;
                try { current = describeTransfer.apply(transfer.index()); }
                catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                    if (unavailable.awaitable()) throw unavailable;
                    current = Optional.empty();
                }
                if (current.isEmpty()) { release(match); continue; }
                var choice = current.orElseThrow();
                if (choice.proposedContact().isPresent()) {
                    if (!transfer.request().sameDemand(choice.request()) && match.approaches != null)
                        match.approaches.reconsiderDescriptions();
                    match.proposedContact = choice.proposedContact();
                    match.cargoRoute = Optional.empty();
                } else if (match.proposedContact.isPresent() || !transfer.request().sameDemand(choice.request())
                        || !transfer.request().version().equals(choice.request().version())) {
                    var request = choice.request();
                    var ready = PedestrianRoutePlanning.peek(request)
                            .filter(PedestrianTransferSelection::hasDestination);
                    var route = ready.map(ignored -> KnownPedestrianNavigation.queryBetween(request));
                    if (route.isEmpty() || !hasDestination(route.orElseThrow())) {
                        workerRejected.remove(transfer.index());
                        transfers.reconsiderSelected(transfer.index()); producerExhausted = producerBlocked = false;
                        release(match); continue;
                    }
                    match.cargoRoute = route;
                    match.proposedContact = Optional.empty();
                    if (match.approaches != null) match.approaches.reconsiderDescriptions();
                }
                match.transfer = new Indexed<>(transfer.index(), choice.value(), choice.request());
                if (workers.isEmpty()) { awaitingWorkers = true; phase = "WAITING_WORKER"; prefetchPending(); return Optional.empty(); }
                if (match.approaches == null) match.approaches = new PedestrianRouteCandidates<>(workerSlots.size(), Integer.MAX_VALUE);
                phase = "SELECTING_WORKER";
                var result = match.approaches.advance(index -> {
                    var identity = workerSlots.get(Math.toIntExact(index));
                    var worker = identity == null ? null : workerFacts.get(identity);
                    if (worker == null) return Optional.empty();
                    return describeApproach.apply(worker, match.transfer.value()).map(request -> new PedestrianRouteCandidates.Choice<>(worker, request));
                }, budget, Integer.MAX_VALUE, false, (index, request) -> {
                    if (match.metadataOnly) return false;
                    var key = PedestrianDemandKey.of(request);
                    if (match.approaches.retainsDemand(index, key)) return true;
                    var occupied = new HashSet<PedestrianDemandKey>();
                    for (var other : matches) if (other.approaches != null)
                        occupied.addAll(other.approaches.pendingDemandsExcept(other == match ? index : -1));
                    // Shared pickups and colocated participants can reuse one
                    // calculation. Check the CURRENT replacement request too,
                    // before it becomes an acquired dependency.
                    int reserved = producerExhausted ? 0 : Math.max(0, window - matches.size());
                    return occupied.contains(key) || occupied.size() < window - reserved;
                });
                match.blocked = match.approaches.waitingForRoutes();
                if (result.isEmpty()) {
                    if (match.metadataOnly && match.blocked) release(match);
                } else if (result.orElseThrow().isPresent()) {
                    phase = match.proposedContact.isPresent() ? "PICKUP_READY" : "READY";
                    var worker = result.orElseThrow().orElseThrow();
                    var route = match.cargoRoute.map(PedestrianRouteResult::route).orElseGet(List::of);
                    var destination = match.proposedContact.orElseGet(() -> {
                        var proof = match.cargoRoute.orElseThrow();
                        return proof.destination().orElseGet(() -> proof.estimate().orElseThrow().destination());
                    });
                    return Optional.of(Optional.of(new Selected<>(match.transfer.value(), worker.value(), route, worker.route().route(),
                            worker.route().destination().orElseThrow(), destination)));
                } else {
                    if (!match.metadataOnly) workerRejected.add(match.transfer.index());
                    release(match);
                }
            }
        }
        prefetchPending();
        parkForRoutes();
        return Optional.empty();
    }

    private boolean parkForRoutes() {
        // Once the entire scan is blocked, publish its wait before another
        // visit restarts a child scan and loses that observation.
        if ((!producerExhausted && !producerBlocked) || metadata != null || matches.isEmpty() && producerExhausted
                || matches.stream().anyMatch(match -> !match.blocked)) return false;
        transfers.awaitPending();
        if (workerRetries != null) workerRetries.awaitPending();
        for (var match : matches) if (match.approaches != null) match.approaches.awaitPending();
        routeWaitPublished = PedestrianRoutePlanning.awaitingDependency();
        return routeWaitPublished;
    }
}
