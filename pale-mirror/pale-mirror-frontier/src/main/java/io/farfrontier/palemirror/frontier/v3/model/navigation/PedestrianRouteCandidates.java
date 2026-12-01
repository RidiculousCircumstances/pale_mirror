package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import java.util.function.LongFunction;

/** A bounded lookahead over a caller's stable candidate indices. This calculation
 * owns no activity, clock or route executor. Before waiting on its bounded
 * search window it also checks later choices against the immutable preparation
 * view. A retained or immediate route needs no additional acquired search. */
public final class PedestrianRouteCandidates<T> {
    /** A proposed contact is usable metadata for a following activity
     * transition. The selector cannot report it as a route result. */
    public record Choice<T>(T value, PedestrianRouteRequest request, Optional<SurfaceAnchor> proposedContact) {
        public Choice(T value, PedestrianRouteRequest request) { this(value, request, Optional.empty()); }
        public Choice {
            Objects.requireNonNull(value);
            Objects.requireNonNull(request);
            if (proposedContact.filter(contact -> !request.targets().contains(contact)).isPresent())
                throw new IllegalArgumentException("proposed contact is outside the declared route targets");
        }
    }
    public record Selected<T>(T value, Optional<PedestrianRouteResult> proof, Optional<SurfaceAnchor> proposedContact) {
        public Selected(T value, PedestrianRouteResult route) { this(value, Optional.of(route), Optional.empty()); }
        public Selected {
            if (proof.isPresent() == proposedContact.isPresent())
                throw new IllegalArgumentException("candidate needs either a route proof or a proposed contact");
        }
        public PedestrianRouteResult route() { return proof.orElseThrow(); }
    }
    private long size;
    private final int window;
    private final List<Long> pending = new ArrayList<>();
    private final Map<Long, PedestrianRouteRequest> waiting = new LinkedHashMap<>();
    private final List<Long> preferred = new ArrayList<>();
    private final Map<Long, Integer> preferredPositions = new HashMap<>();
    private int nextPreferred;
    private long next;
    private long discovered;
    private int inspected;
    private boolean reconsider, deferFallbackAcquisition, waitingForRoutes, unresolvedMetadata;
    private PedestrianRouteResult last;
    public PedestrianRouteCandidates(long size, int window) {
        if (size < 0 || window < 1) throw new IllegalArgumentException("invalid route candidate window");
        this.size = size; this.window = window;
    }
    public int pendingCount() { return pending.size(); }
    /** The participant left this selection. Other saved positions stay intact. */
    void retireChoice(long index) {
        int position = pending.indexOf(index);
        if (position >= 0) { pending.remove(position); if (position < inspected) inspected--; }
        waiting.remove(index);
    }
    boolean retainsDemand(long index, PedestrianDemandKey key) {
        var request = waiting.get(index);
        return request != null && key.equals(PedestrianDemandKey.of(request));
    }
    /** Bounded composition reads; excluding an index accounts for replacing its old request. */
    Set<PedestrianDemandKey> pendingDemandsExcept(long excluded) {
        var demands = new HashSet<PedestrianDemandKey>();
        waiting.forEach((index, request) -> { if (index != excluded) demands.add(PedestrianDemandKey.of(request)); });
        return Set.copyOf(demands);
    }
    /** Stable existing indices; a producer may append newly available choices. */
    public void extendTo(long count) {
        if (count < size) throw new IllegalArgumentException("route candidate indices cannot shrink");
        size = count;
    }
    /** Representative stable indices get the same bounded window before its
     * ordinary tail. All fallback indices remain available; no search is granted
     * merely by declaring a preference. Repeated publications are idempotent. */
    public void prefer(Collection<Long> indices) {
        for (long index : indices) {
            if (index < 0 || index >= size) throw new IllegalArgumentException("preferred candidate outside declared range");
            if (preferredPositions.putIfAbsent(index, preferred.size()) == null) preferred.add(index);
        }
    }
    /** A streaming producer has not published all representative families yet.
     * Ordinary fallback metadata remains inspectable, but cannot fill the search
     * window before later representatives arrive. Reopen it when discovery ends. */
    public void deferFallbackAcquisition(boolean defer) {
        if (deferFallbackAcquisition && !defer) reconsiderDescriptions();
        deferFallbackAcquisition = defer;
    }
    /** A selected, previously completed candidate needs a fresh route. Return
     * it to this same bounded window; a metadata-only winner has no acquired
     * prefix to lose and waits for room while existing calculations continue. */
    public void reconsiderSelected(long index) {
        if (index < 0 || index >= size) throw new IllegalArgumentException("foreign selected candidate");
        if (!pending.contains(index) && pending.size() < window) pending.add(index);
        else { prefer(List.of(index)); reconsiderDescriptions(); }
        inspected = 0;
    }
    /** A different phase can revisit metadata without abandoning this window. */
    public void prefetchPending() { waiting.values().forEach(PedestrianRoutePlanning::prefetch); }
    public record Progress(long next, long discovered, int pending, int inspected, String lastStatus, String lastReason) { }
    public Progress progress() {
        return new Progress(next, discovered, pending.size(), inspected, last == null ? "NONE" : last.status().name(), last == null ? "" : last.reason());
    }
    /** Stable candidate indices survive a geometry refresh. Re-describe every
     * unresolved choice against the new view before declaring its dependency. */
    public void refreshDescriptions() { inspected = 0; discovered = next; waiting.clear(); }
    /** Revisit conclusively rejected metadata after this scan round, retaining
     * the acquired window and its subscriptions. Repeated publications coalesce. */
    public void reconsiderDescriptions() { reconsider = true; }
    private boolean reconsiderRound() {
        if (!reconsider) return false;
        reconsider = false; unresolvedMetadata = false; next = discovered = 0; nextPreferred = 0;
        return true;
    }
    public Optional<PedestrianRouteResult> lastResult() { return Optional.ofNullable(last); }
    boolean waitingForRoutes() { return waitingForRoutes; }
    void awaitPending() { waiting.values().forEach(PedestrianRoutePlanning::await); }
    private void awaitRound(boolean block) {
        PedestrianRoutePlanning.retireCompletedReadPhase();
        inspected = 0;
        if (unresolvedMetadata) {
            unresolvedMetadata = false; next = discovered = 0; nextPreferred = 0;
        }
        if (reconsiderRound()) waiting.values().forEach(PedestrianRoutePlanning::prefetch);
        else {
            waitingForRoutes = true;
            if (block) awaitPending(); else prefetchPending();
        }
    }

    /** Empty outer result means a CPU yield or an explicitly declared route wait;
     * a present empty result means every candidate was conclusively exhausted. */
    public Optional<Optional<Selected<T>>> advance(LongFunction<Optional<Choice<T>>> describe, PreparationSliceBudget budget) {
        return advance(describe, budget, window, true);
    }
    /** A composed selection shares acquired slots across its child cursors.
     * Existing pending work survives a smaller allowance; unacquired metadata
     * can still provide a complete alternative without creating another search. */
    Optional<Optional<Selected<T>>> advance(LongFunction<Optional<Choice<T>>> describe, PreparationSliceBudget budget,
                                           int acquisitionLimit, boolean block) {
        return advance(describe, budget, acquisitionLimit, block, (index, request) -> true);
    }
    Optional<Optional<Selected<T>>> advance(LongFunction<Optional<Choice<T>>> describe, PreparationSliceBudget budget,
            int acquisitionLimit, boolean block, java.util.function.BiPredicate<Long, PedestrianRouteRequest> retain) {
        if (acquisitionLimit < 0 || acquisitionLimit > window) throw new IllegalArgumentException("foreign candidate allowance");
        // A publication arriving after a completed round may revisit rejected
        // metadata now, without adding another idle grant before that rescan.
        if (reconsider && discovered == size && inspected == 0) reconsiderRound();
        // A completed acquired contact must not wait for a huge metadata tail.
        // Peek only the bounded retained window; describe/recheck the candidate
        // normally before accepting it, never grant a route from this probe.
        if (inspected == pending.size() && waiting.values().stream().anyMatch(request ->
                PedestrianRoutePlanning.peek(request)
                        .filter(result -> !result.awaitable()).isPresent())) inspected = 0;
        while (budget.tryAcquire()) {
            waitingForRoutes = false;
            boolean retry = inspected < pending.size();
            boolean priority = !retry && pending.size() < acquisitionLimit && nextPreferred < preferred.size();
            boolean discover = !retry && !priority && pending.size() >= acquisitionLimit && discovered < size;
            boolean deferredFallback = !retry && !priority && deferFallbackAcquisition;
            if (!retry && !priority && !discover && (next == size || pending.size() >= acquisitionLimit)) {
                if (pending.isEmpty()) {
                    if (reconsiderRound()) continue;
                    if (unresolvedMetadata) {
                        // Unacquired metadata is not a permanent negative or a
                        // historical wait. Reinspect the next metadata pass.
                        unresolvedMetadata = false; next = discovered = 0; nextPreferred = 0;
                        waitingForRoutes = true; return Optional.empty();
                    }
                    PedestrianRoutePlanning.retireCompletedReadPhase();
                    return Optional.of(Optional.empty());
                }
                // Every remaining candidate in this round is still unresolved.
                // Completed negative reads belong to discarded candidates only.
                awaitRound(block); return Optional.empty();
            }
            long index = retry ? pending.get(inspected) : priority ? preferred.get(nextPreferred++) : discover ? discovered++ : next++;
            discovered = Math.max(discovered, next);
            // A metadata rescan shares the existing acquired window; an index
            // already in that window must not acquire a second pending slot.
            if (!retry && pending.contains(index)) continue;
            if (!retry && !priority && preferredPositions.getOrDefault(index, Integer.MAX_VALUE) < nextPreferred) continue;
            Optional<Choice<T>> choice;
            try { choice = describe.apply(index); }
            catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                if (unavailable.status() != PedestrianRouteResult.Status.NO_PATH && unavailable.status() != PedestrianRouteResult.Status.FORECAST_EXHAUSTED) {
                    // Describing a not-yet-known choice must not consume its
                    // stable index. Its owner retains the ordinary wait/error.
                    if (priority) nextPreferred--;
                    else if (discover) discovered--;
                    else if (!retry) next--;
                    throw unavailable;
                }
                // Scope rejection can precede construction of a route request.
                // It has the same meaning as a conclusive negative query result,
                // never an exceptional failure of the resident/world owner.
                last = new PedestrianRouteResult(unavailable.status(), List.of(), 0, 0, unavailable.getMessage());
                choice = Optional.empty();
            }
            if (choice.isEmpty()) { if (retry) pending.remove(inspected); waiting.remove(index); continue; }
            var described = choice.orElseThrow();
            if (described.proposedContact().isPresent()) {
                if (retry) pending.remove(inspected);
                waiting.remove(index);
                return Optional.of(Optional.of(new Selected<>(described.value(), Optional.empty(), described.proposedContact())));
            }
            var request = choice.orElseThrow().request();
            var retained = deferredFallback ? PedestrianRoutePlanning.peek(request) : Optional.<PedestrianRouteResult>empty();
            var result = deferredFallback && retained.filter(value -> !value.awaitable()).isEmpty()
                    ? new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "PLANNING_REPRESENTATIVE_DISCOVERY")
                    : KnownPedestrianNavigation.queryBetween(request);
            last = result;
            if (result.destination().isPresent() || result.estimate().isPresent()) {
                if (retry) pending.remove(inspected);
                waiting.remove(index);
                return Optional.of(Optional.of(new Selected<>(choice.orElseThrow().value(), result)));
            }
            if (result.awaitable()) {
                if (acquisitionLimit == 0 && discover) unresolvedMetadata = true;
                // Later unresolved choices keep their ordinary admission index.
                // Discovery never acquires additional route/chunk demand and
                // must not replace the retained primary window's subscriptions.
                if (!discover && !deferredFallback) {
                    if (retain.test(index, request)) {
                        if (!retry) pending.add(index);
                        waiting.put(index, request); inspected++;
                    } else {
                        // The old request can be obsolete (e.g. a moved worker).
                        // Capacity denial is not a negative route proof. Revisit
                        // metadata after this round, retaining other live requests.
                        if (retry) pending.remove(inspected);
                        waiting.remove(index); unresolvedMetadata = true;
                    }
                }
            } else {
                if (retry) pending.remove(inspected);
                waiting.remove(index);
                if (pending.isEmpty()) PedestrianRoutePlanning.retireCompletedReadPhase();
            }
        }
        // Publishing an already-discovered dependency is not another search
        // operation. Do it before yielding, even at the exact slice boundary.
        // While discovery has CPU work left, retain this cursor and continue
        // cooperatively. Publishing an empty replacement wait would cancel
        // existing searches; parking now would hide the unvisited choices.
        if (!pending.isEmpty() && inspected == pending.size()) {
            if (next == size || pending.size() >= acquisitionLimit && discovered == size) awaitRound(block);
            else waiting.values().forEach(PedestrianRoutePlanning::prefetch);
        }
        return Optional.empty();
    }
}
