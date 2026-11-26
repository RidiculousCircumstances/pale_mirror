package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import java.util.*;
import java.util.function.*;

/** Shared transfer leg followed by an actual participant's approach. This is a
 * resumable calculation, not a worker appointment, stock claim or executor. */
public final class PedestrianTransferSelection<Cargo, Worker> {
    public record Selected<Cargo, Worker>(Cargo cargo, Worker worker) { }
    private record Indexed<T>(long index, long cursorIndex, boolean retry, T value, PedestrianRouteRequest request) { }
    private final PedestrianRouteCandidates<Indexed<Cargo>> transfers;
    private final int window;
    private final java.util.function.Function<Worker, ?> workerIdentity;
    private List<?> workerKeys = List.of();
    private final Set<Long> workerRejected = new LinkedHashSet<>();
    private List<Long> retryIndices = List.of();
    private PedestrianRouteCandidates<Indexed<Cargo>> workerRetries;
    private boolean retryTurn;
    private Indexed<Cargo> transfer;
    private List<Worker> workers = List.of();
    private PedestrianRouteCandidates<Worker> approaches;
    private String phase = "SELECTING_TRANSFER";
    private boolean awaitingWorkers;

    public PedestrianTransferSelection(long choices, int window) {
        this(choices, window, java.util.function.Function.identity());
    }
    public PedestrianTransferSelection(long choices, int window, java.util.function.Function<Worker, ?> workerIdentity) {
        transfers = new PedestrianRouteCandidates<>(choices, window); this.window = window;
        this.workerIdentity = Objects.requireNonNull(workerIdentity);
    }
    public String phase() { return phase; }
    /** True only after this advance actually checked its current worker pool. */
    public boolean awaitingWorkers() { return awaitingWorkers; }
    /** Describers read current facts on each visit. A publication must not
     * rewind a partly inspected window; retry rejected alternatives after the
     * current pass, while keeping all existing route subscriptions alive. */
    public void refreshDescriptions() {
        reconsiderChoices();
        if (approaches != null) approaches.reconsiderDescriptions();
    }
    public void extendChoices(long count) { transfers.extendTo(count); }
    public void preferTransfers(Collection<Long> indices) { transfers.prefer(indices); }
    public void deferTransferFallbackAcquisition(boolean defer) { transfers.deferFallbackAcquisition(defer); }
    public void prefetchPending() {
        transfers.prefetchPending();
        if (workerRetries != null) workerRetries.prefetchPending();
        if (approaches != null) approaches.prefetchPending();
    }
    public void reconsiderChoices() {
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
    public PedestrianRouteCandidates.Progress transferProgress() { return transfers.progress(); }
    public Optional<PedestrianRouteCandidates.Progress> approachProgress() {
        return Optional.ofNullable(approaches).map(PedestrianRouteCandidates::progress);
    }
    /** An empty participant pool is not evidence against a transfer. A changed
     * pool restarts only approach selection; the shared transfer remains ready. */
    public Optional<Optional<Selected<Cargo, Worker>>> advance(
            LongFunction<Optional<PedestrianRouteCandidates.Choice<Cargo>>> describeTransfer,
            Supplier<List<Worker>> availableWorkers,
            BiFunction<Worker, Cargo, Optional<PedestrianRouteRequest>> describeApproach,
            PreparationSliceBudget budget) {
        awaitingWorkers = false;
        while (true) {
            var currentWorkers = List.copyOf(availableWorkers.get());
            var currentKeys = currentWorkers.stream().map(workerIdentity).toList();
            if (!workerKeys.equals(currentKeys)) {
                workerKeys = currentKeys; workers = currentWorkers; approaches = null;
                reconsiderWorkers();
            } else if (!workers.equals(currentWorkers)) {
                workers = currentWorkers;
                // New body observations update descriptions at retained indices.
                if (approaches != null) approaches.reconsiderDescriptions();
                reconsiderWorkers();
            }
            if (transfer == null) {
                phase = "SELECTING_TRANSFER";
                // Both retained windows get turns. A reopened pickup can acquire
                // fresh work without hiding a completed original cargo route.
                boolean retry = workerRetries != null && retryTurn;
                var enumerator = retry ? workerRetries : transfers;
                var result = enumerator.advance(index -> {
                    long actual = retry ? retryIndices.get(Math.toIntExact(index)) : index;
                    return describeTransfer.apply(actual).map(choice -> new PedestrianRouteCandidates.Choice<>(
                            new Indexed<>(actual, index, retry, choice.value(), choice.request()), choice.request()));
                }, budget);
                if (result.isEmpty()) { retryTurn = !retry; prefetchPending(); return Optional.empty(); }
                if (result.orElseThrow().isEmpty()) {
                    if (retry) { workerRetries = null; retryIndices = List.of(); continue; }
                    if (workerRetries != null) { retryTurn = true; continue; }
                    phase = "EXHAUSTED"; return Optional.of(Optional.empty());
                }
                transfer = result.orElseThrow().orElseThrow().value(); approaches = null;
            }
            Optional<PedestrianRouteCandidates.Choice<Cargo>> current;
            try { current = describeTransfer.apply(transfer.index()); }
            catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                if (unavailable.awaitable()) throw unavailable;
                current = Optional.empty();
            }
            if (current.isEmpty()) { transfer = null; approaches = null; continue; }
            var choice = current.orElseThrow();
            if (!transfer.request().sameDemand(choice.request()) || !transfer.request().version().equals(choice.request().version())) {
                var request = choice.request();
                var ready = PedestrianRoutePlanning.peek(request.geometry(), request.start(), request.target(), request.extent())
                        .filter(result -> result.status() == PedestrianRouteResult.Status.FOUND);
                var currentRoute = ready.map(ignored -> KnownPedestrianNavigation.queryBetween(request.geometry(), request.start(), request.target()));
                if (currentRoute.isEmpty() || currentRoute.orElseThrow().status() != PedestrianRouteResult.Status.FOUND) {
                    // A changed completed leg is an alternative again. Do not
                    // acquire it outside the bounded window and pin all other
                    // current ready transfers behind its new calculation.
                    var enumerator = transfer.retry() ? workerRetries : transfers;
                    enumerator.reconsiderSelected(transfer.cursorIndex()); retryTurn = transfer.retry();
                    transfer = null; approaches = null; continue;
                }
                if (approaches != null) approaches.reconsiderDescriptions();
            }
            transfer = new Indexed<>(transfer.index(), transfer.cursorIndex(), transfer.retry(), choice.value(), choice.request());
            if (workers.isEmpty()) { awaitingWorkers = true; phase = "WAITING_WORKER"; prefetchPending(); return Optional.empty(); }
            if (approaches == null) approaches = new PedestrianRouteCandidates<>(workers.size(), window);
            phase = "SELECTING_WORKER";
            var result = approaches.advance(index -> {
                var worker = workers.get(Math.toIntExact(index));
                return describeApproach.apply(worker, transfer.value()).map(request -> new PedestrianRouteCandidates.Choice<>(worker, request));
            }, budget);
            if (result.isEmpty()) { prefetchPending(); return Optional.empty(); }
            if (result.orElseThrow().isPresent()) {
                phase = "READY";
                var worker = result.orElseThrow().orElseThrow().value();
                approaches = null;
                return Optional.of(Optional.of(new Selected<>(transfer.value(), worker)));
            }
            // Every actual participant was conclusively rejected. Continue the
            // transfer alternatives rather than pinning this request forever.
            workerRejected.add(transfer.index());
            transfer = null; approaches = null;
            PedestrianRoutePlanning.retireCompletedReadPhase();
        }
    }
}
