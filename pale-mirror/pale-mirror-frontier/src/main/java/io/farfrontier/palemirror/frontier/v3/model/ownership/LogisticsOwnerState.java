package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity;
import io.farfrontier.palemirror.frontier.v3.model.CustodyAccount;
import io.farfrontier.palemirror.frontier.v3.model.ActorContainerItemOrder;
import java.util.*;

/** One settlement's deliveries, independent from recipe selection and guards. */
public record LogisticsOwnerState(CanonicalOwnerId owner, long revision, Set<SubjectId> residents,
        Map<SubjectId, LogisticsJob> jobs, Optional<ResourceStockChange> stock, long sequence) {
    public LogisticsOwnerState {
        Objects.requireNonNull(owner); residents = Set.copyOf(residents); jobs = Map.copyOf(jobs); Objects.requireNonNull(stock);
        if (owner.kind() != CanonicalOwnerId.Kind.LOGISTICS || revision < 0 || sequence < 0 || residents.isEmpty()
                || residents.size() > SimulationCapacity.MAX_RESIDENTS || !residents.containsAll(jobs.keySet())) throw new IllegalArgumentException("invalid logistics owner");
        var members = jobs;
        jobs.forEach((actor, job) -> { if (!actor.equals(job.actor()) || !job.admission().operation().producer().equals(owner)) throw new IllegalArgumentException("foreign courier job"); });
        stock.ifPresent(value -> {
            var access = access(value);
            if (!access.client().equals(owner) || !members.containsKey(access.activity().execution().actorId())
                    || !access.activity().execution().equals(members.get(access.activity().execution().actorId()).admission().successor()))
                throw new IllegalArgumentException("courier stock request differs from its retained job");
        });
    }
    public static ResourceStockChange.Borrow access(ResourceStockChange value) {
        return switch (value) {
            case ResourceStockChange.Borrow request -> request;
            case ResourceStockChange.Prepared request -> request.access();
            case ResourceStockColdChange request -> request.access();
            case ResourceStockChange.Release request -> request.access();
            default -> throw new IllegalArgumentException("unsupported courier stock request");
        };
    }
    public static LogisticsOwnerState fresh(CanonicalOwnerId owner, Collection<SubjectId> residents) { return new LogisticsOwnerState(owner, 0, Set.copyOf(residents), Map.of(), Optional.empty(), 0); }
    /** Every delivery of every trip. Goods on their way are counted here; couriers are counted by their jobs. */
    public List<LogisticsJob> deliveries() {
        return jobs.values().stream().sorted(Comparator.comparing(LogisticsJob::actor)).flatMap(job -> job.deliveries().stream()).toList();
    }
    /** Outstanding quantities, not stock reservations. A pending pickup cannot
     * hide the unpromised remainder of a fungible lot in the same account. */
    public Map<SubjectId, Integer> unavailablePickupLots(CustodyAccount account) {
        var unavailable = new HashMap<SubjectId, Integer>();
        for (var job : deliveries()) if (job.pendingPickup() && job.cargo() instanceof LogisticsJob.Materials material) {
            for (var stop : material.trip().pendingStops()) {
                var take = CargoTrip.material(stop);
                if (!take.sourceAccountId().equals(account.id())) continue;
                take.lotQuantities().forEach((lot, quantity) -> unavailable.merge(lot, quantity, Math::addExact));
            }
        }
        return Map.copyOf(unavailable);
    }
    public LogisticsOwnerState changed(LogisticsJob job, Optional<ResourceStockChange> use) {
        var next = new HashMap<>(jobs); next.put(job.actor(), job);
        return new LogisticsOwnerState(owner, revision + 1, residents, next, use, sequence + (jobs.containsKey(job.actor()) ? 0 : 1));
    }
    public LogisticsOwnerState removed(SubjectId actor) {
        var next = new HashMap<>(jobs); next.remove(actor); return new LogisticsOwnerState(owner, revision + 1, residents, next, stock, sequence);
    }
    public record Changed(long predecessor, LogisticsOwnerState next) {
        public Changed { if (predecessor < 0 || next.revision() != predecessor + 1) throw new IllegalArgumentException("logistics predecessor"); }
        public LogisticsOwnerState apply(LogisticsOwnerState state) {
            if (state.revision() != predecessor || !state.owner().equals(next.owner()) || !state.residents().equals(next.residents())
                    || next.sequence() < state.sequence() || next.sequence() > state.sequence() + 1) throw new IllegalArgumentException("foreign or stale logistics transition");
            return next;
        }
    }
}
