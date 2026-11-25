package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import java.util.*;
import java.util.function.*;

/** Shared transfer leg followed by an actual participant's approach. This is a
 * resumable calculation, not a worker appointment, stock claim or executor. */
public final class PedestrianTransferSelection<Cargo, Worker> {
    public record Selected<Cargo, Worker>(Cargo cargo, Worker worker) { }
    private record Indexed<T>(long index, T value, PedestrianRouteRequest request) { }
    private final PedestrianRouteCandidates<Indexed<Cargo>> transfers;
    private final int window;
    private long choices;
    private final Set<Long> workerRejected = new LinkedHashSet<>();
    private List<Long> reconsiderIndices = List.of();
    private boolean reconsiderAll;
    private PedestrianRouteCandidates<Indexed<Cargo>> reconsider;
    private Indexed<Cargo> transfer, parked;
    private List<Worker> workers = List.of();
    private PedestrianRouteCandidates<Worker> approaches;
    private String phase = "SELECTING_TRANSFER";

    public PedestrianTransferSelection(long choices, int window) {
        transfers = new PedestrianRouteCandidates<>(choices, window); this.window = window; this.choices = choices;
    }
    public String phase() { return phase; }
    public void refreshDescriptions() {
        transfers.refreshDescriptions();
        reconsiderChoices();
        if (approaches != null) approaches.refreshDescriptions();
    }
    public void extendChoices(long count) { transfers.extendTo(count); choices = count; }
    public void prefetchPending() {
        transfers.prefetchPending();
        if (reconsider != null) reconsider.prefetchPending();
        if (approaches != null) approaches.prefetchPending();
    }
    public void reconsiderChoices() {
        if (choices > 0) {
            if (transfer != null && parked == null) parked = transfer;
            transfer = null; approaches = null;
            reconsiderAll = true;
            reconsider = new PedestrianRouteCandidates<>(choices, window);
        }
    }
    public PedestrianRouteCandidates.Progress transferProgress() { return (reconsider == null ? transfers : reconsider).progress(); }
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
        while (true) {
            var currentWorkers = List.copyOf(availableWorkers.get());
            if (!workers.equals(currentWorkers)) {
                workers = currentWorkers; approaches = null;
                if (!workerRejected.isEmpty() && (reconsider == null || !reconsiderAll)) {
                    if (transfer != null && parked == null) parked = transfer;
                    transfer = null;
                    reconsiderIndices = List.copyOf(workerRejected); reconsiderAll = false;
                    reconsider = new PedestrianRouteCandidates<>(reconsiderIndices.size(), window);
                }
            }
            if (transfer == null) {
                phase = "SELECTING_TRANSFER";
                var enumerator = reconsider == null ? transfers : reconsider;
                var result = enumerator.advance(index -> {
                    long cargoIndex = reconsider != null && !reconsiderAll ? reconsiderIndices.get(Math.toIntExact(index)) : index;
                    return describeTransfer.apply(cargoIndex).map(choice ->
                        new PedestrianRouteCandidates.Choice<>(new Indexed<>(cargoIndex, choice.value(), choice.request()), choice.request()));
                }, budget);
                if (result.isEmpty()) { if (reconsider != null) transfers.prefetchPending(); return Optional.empty(); }
                if (result.orElseThrow().isEmpty()) {
                    if (reconsider != null) { reconsider = null; transfer = parked; parked = null; continue; }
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
                var route = KnownPedestrianNavigation.queryBetween(request.geometry(), request.start(), request.target());
                if (route.status() != PedestrianRouteResult.Status.FOUND) {
                    if (route.awaitable()) { phase = "WAITING_TRANSFER"; PedestrianRoutePlanning.await(request); if (reconsider != null) transfers.prefetchPending(); return Optional.empty(); }
                    transfer = null; approaches = null; continue;
                }
                if (approaches != null) approaches.refreshDescriptions();
            }
            transfer = new Indexed<>(transfer.index(), choice.value(), choice.request());
            if (workers.isEmpty()) { phase = "WAITING_WORKER"; transfers.prefetchPending(); return Optional.empty(); }
            if (approaches == null) approaches = new PedestrianRouteCandidates<>(workers.size(), window);
            phase = "SELECTING_WORKER";
            var result = approaches.advance(index -> {
                var worker = workers.get(Math.toIntExact(index));
                return describeApproach.apply(worker, transfer.value()).map(request -> new PedestrianRouteCandidates.Choice<>(worker, request));
            }, budget);
            if (result.isEmpty()) { if (reconsider != null) transfers.prefetchPending(); return Optional.empty(); }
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
