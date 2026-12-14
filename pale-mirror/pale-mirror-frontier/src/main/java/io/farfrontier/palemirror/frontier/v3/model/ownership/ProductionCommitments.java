package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ClaimAllocation;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.Absence;
import java.util.*;

/** Captured obligations shared with the production allocator. Quantities are
 * actual outstanding inputs, not a second stock ledger or execution grant. */
public record ProductionCommitments(Map<String, Long> inputs, Map<String, Long> workerTicks,
                                    Set<SubjectId> earmarkedAccounts, Map<String, Long> deadlines,
                                    Map<String, Long> coveredDemand, Map<String, Long> urgentCoverage, Map<String, Long> addedTargets,
                                    List<Loading> loading, Map<String, List<Absence>> absences, List<EconomicCoverageFloor> minimumUrgent, Map<SubjectId, RetainedWork> retainedWork,
                                    Optional<ProductionRemainder> remainder) {
    public ProductionCommitments(Map<String, Long> inputs, Map<String, Long> workerTicks, Set<SubjectId> earmarkedAccounts,
            Map<String, Long> deadlines, Map<String, Long> coveredDemand, Map<String, Long> urgentCoverage, Map<String, Long> addedTargets,
            List<Loading> loading, Map<String, List<Absence>> absences, List<EconomicCoverageFloor> minimumUrgent, Map<SubjectId, RetainedWork> retainedWork) {
        this(inputs, workerTicks, earmarkedAccounts, deadlines, coveredDemand, urgentCoverage, addedTargets, loading, absences, minimumUrgent, retainedWork, Optional.empty());
    }
    public record RetainedWork(String worker, long workTicks, List<Absence> dates) {
        public RetainedWork { dates = List.copyOf(dates); if (worker.isBlank() || workTicks < 0) throw new IllegalArgumentException("invalid retained work"); }
    }
    public ProductionCommitments(Map<String, Long> inputs, Map<String, Long> workerTicks, Set<SubjectId> earmarkedAccounts,
            Map<String, Long> deadlines, Map<String, Long> coveredDemand, Map<String, Long> urgentCoverage, Map<String, Long> addedTargets,
            List<Loading> loading, Map<String, List<Absence>> absences, List<EconomicCoverageFloor> minimumUrgent) {
        this(inputs, workerTicks, earmarkedAccounts, deadlines, coveredDemand, urgentCoverage, addedTargets, loading, absences, minimumUrgent, Map.of());
    }
    public record Loading(String item, long quantity, long afterTicks) {
        public Loading { if (item.isBlank() || quantity < 1 || afterTicks < 0) throw new IllegalArgumentException("invalid dated loading"); }
    }
    public ProductionCommitments(Map<String, Long> inputs, Map<String, Long> workerTicks, Set<SubjectId> earmarkedAccounts,
            Map<String, Long> deadlines, Map<String, Long> coveredDemand, Map<String, Long> urgentCoverage, Map<String, Long> addedTargets,
            List<Loading> loading, Map<String, List<Absence>> absences) {
        this(inputs, workerTicks, earmarkedAccounts, deadlines, coveredDemand, urgentCoverage, addedTargets, loading, absences, List.of());
    }
    public ProductionCommitments(Map<String, Long> inputs, Map<String, Long> workerTicks, Set<SubjectId> earmarkedAccounts,
            Map<String, Long> deadlines, Map<String, Long> coveredDemand, Map<String, Long> urgentCoverage, Map<String, Long> addedTargets) {
        this(inputs, workerTicks, earmarkedAccounts, deadlines, coveredDemand, urgentCoverage, addedTargets,
                inputs.entrySet().stream().filter(e -> e.getValue() > 0).map(e -> new Loading(e.getKey(), e.getValue(), deadlines.getOrDefault(e.getKey(), Long.MAX_VALUE))).toList(), Map.of());
    }
    public static final ProductionCommitments NONE = new ProductionCommitments(Map.of(), Map.of(), Set.of(), Map.of(), Map.of(), Map.of(), Map.of());
    public ProductionCommitments {
        Objects.requireNonNull(remainder); retainedWork = Map.copyOf(retainedWork); minimumUrgent = List.copyOf(minimumUrgent);
        var calendars = new TreeMap<String, List<Absence>>(); absences.forEach((person, dates) -> calendars.put(person, List.copyOf(dates))); absences = Map.copyOf(calendars);
        loading = List.copyOf(loading);
        var total = new TreeMap<String, Long>(); loading.forEach(lot -> total.merge(lot.item(), lot.quantity(), Math::addExact));
        if (inputs.entrySet().stream().anyMatch(e -> e.getValue().longValue() != total.getOrDefault(e.getKey(), 0L).longValue())
                || !inputs.keySet().containsAll(total.keySet())) throw new IllegalArgumentException("dated loading differs from total obligation");
        addedTargets = Map.copyOf(addedTargets); deadlines = Map.copyOf(deadlines); coveredDemand = Map.copyOf(coveredDemand); urgentCoverage = Map.copyOf(urgentCoverage);
        inputs = Map.copyOf(inputs); workerTicks = Map.copyOf(workerTicks); earmarkedAccounts = Set.copyOf(earmarkedAccounts);
        if (java.util.stream.Stream.of(inputs, workerTicks, deadlines, coveredDemand, urgentCoverage, addedTargets)
                .flatMap(values -> values.values().stream()).anyMatch(value -> value < 0))
            throw new IllegalArgumentException("negative captured production obligation");
    }
    /** Distinct non-overlapping journeys share one finite production budget.
     * Callers validate crew calendars before combining their WORK overlaps. */
    /** Identified physical work is included once even when a trial is rebuilt
     * from an earlier compiled definition. The current capture replaces its dates. */
    public ProductionCommitments withRetainedWork(Map<SubjectId, RetainedWork> current) {
        return new ProductionCommitments(inputs, workerTicks, earmarkedAccounts, deadlines, coveredDemand, urgentCoverage, addedTargets,
                loading, absences, minimumUrgent, current, remainder);
    }
    public ProductionCommitments preserving(ProductionRemainder current) {
        return new ProductionCommitments(inputs, workerTicks, earmarkedAccounts, deadlines, coveredDemand, urgentCoverage, addedTargets,
                loading, absences, minimumUrgent, retainedWork, Optional.of(current));
    }
    @Override public Map<String, Long> workerTicks() {
        var result = new TreeMap<>(workerTicks);
        retainedWork.values().forEach(value -> result.merge(value.worker(), value.workTicks(), Math::addExact));
        return Map.copyOf(result);
    }
    @Override public Map<String, List<Absence>> absences() {
        var result = new TreeMap<>(absences);
        retainedWork.values().forEach(value -> {
            var dates = new ArrayList<>(result.getOrDefault(value.worker(), List.of())); dates.addAll(value.dates()); result.put(value.worker(), List.copyOf(dates));
        });
        return Map.copyOf(result);
    }
    public boolean compatibleWith(ProductionCommitments other) {
        var dates = new TreeMap<>(absences);
        var retained = new HashMap<>(other.retainedWork); retained.putAll(retainedWork);
        var additions = new TreeMap<String, List<Absence>>(other.absences);
        retained.values().forEach(value -> { var all = new ArrayList<>(additions.getOrDefault(value.worker(), List.of())); all.addAll(value.dates()); additions.put(value.worker(), all); });
        for (var entry : additions.entrySet()) for (var next : entry.getValue()) {
            if (dates.getOrDefault(entry.getKey(), List.of()).stream().anyMatch(prior -> prior.from() < next.until() && next.from() < prior.until())) return false;
            var all = new ArrayList<>(dates.getOrDefault(entry.getKey(), List.of())); all.add(next); dates.put(entry.getKey(), all);
        }
        return true;
    }
    public ProductionCommitments plus(ProductionCommitments other) {
        if (!compatibleWith(other)) throw new IllegalArgumentException("two operations need the same absent worker");
        if (remainder.isPresent() && other.remainder.isPresent() && !remainder.equals(other.remainder))
            throw new IllegalArgumentException("different canonical production remainders");
        var lots = new ArrayList<>(loading); lots.addAll(other.loading);
        var accounts = new HashSet<>(earmarkedAccounts); accounts.addAll(other.earmarkedAccounts);
        var due = new TreeMap<>(deadlines); other.deadlines.forEach((item, date) -> due.merge(item, date, Math::min));
        var calendars = new TreeMap<>(absences);
        other.absences.forEach((worker, dates) -> {
            var combined = new ArrayList<>(calendars.getOrDefault(worker, List.of()));
            for (var next : dates) {
                if (combined.stream().anyMatch(prior -> prior.from() < next.until() && next.from() < prior.until()))
                    throw new IllegalArgumentException("two journeys need the same absent worker");
                combined.add(next);
            }
            calendars.put(worker, List.copyOf(combined));
        });
        var retained = new HashMap<>(retainedWork); other.retainedWork.forEach((id, value) -> {
            var prior = retained.putIfAbsent(id, value); if (prior != null && !prior.equals(value)) throw new IllegalArgumentException("retained work has two capture dates");
        });
        return new ProductionCommitments(sum(inputs, other.inputs), sum(workerTicks, other.workerTicks), accounts, due,
                sum(coveredDemand, other.coveredDemand), sum(urgentCoverage, other.urgentCoverage), sum(addedTargets, other.addedTargets), lots, calendars,
                java.util.stream.Stream.concat(minimumUrgent.stream(), other.minimumUrgent.stream()).distinct().toList(), retained,
                remainder.or(() -> other.remainder));
    }
    public ProductionCommitments away(Map<String, List<Absence>> dates) {
        return new ProductionCommitments(inputs, workerTicks, earmarkedAccounts, deadlines, coveredDemand, urgentCoverage, addedTargets, loading, dates, minimumUrgent, retainedWork, remainder);
    }
    public ProductionCommitments protectUrgent(List<EconomicCoverageFloor> minimum) {
        return new ProductionCommitments(inputs, workerTicks, earmarkedAccounts, deadlines, coveredDemand, urgentCoverage, addedTargets, loading, absences,
                java.util.stream.Stream.concat(minimumUrgent.stream(), minimum.stream()).distinct().toList(), retainedWork, remainder);
    }
    public ProductionCommitments cargo(String item, long quantity, long afterTicks) {
        var extra = new ProductionCommitments(Map.of(item, quantity), Map.of(), Set.of(), Map.of(item, afterTicks), Map.of(), Map.of(), Map.of());
        return plus(extra);
    }
    private static Map<String, Long> sum(Map<String, Long> a, Map<String, Long> b) {
        var result = new TreeMap<>(a); b.forEach((key, value) -> result.merge(key, value, Math::addExact)); return result;
    }
    public static int outstanding(ResourceStockState stock, ResourceConsumptionCommitment use) {
        var receipt = stock.allocations().consumptions().get(use.consumer());
        if (receipt == null || !receipt.use().equals(use.use())) return use.quantity();
        int held = receipt.reservations().keySet().stream().map(stock.resources().claims()::get).filter(Objects::nonNull)
                .mapToInt(ClaimAllocation::quantity).sum();
        return Math.max(0, use.quantity() - receipt.covered() - held);
    }
    public static ProductionCommitments capture(ResourceStockState stock, List<ResourceConsumptionCommitment> uses,
                                                Map<String, Long> workers) {
        var inputs = new TreeMap<String, Long>(); var accounts = new HashSet<SubjectId>();
        var consumers = new HashSet<CanonicalOwnerId>();
        for (var use : uses) {
            if (!use.consumer().world().equals(stock.owner().world()) || !use.consumer().subject().equals(stock.owner().subject())
                    || !consumers.add(use.consumer())) throw new IllegalArgumentException("foreign or competing consumption obligation");
            inputs.merge(use.item(), (long) outstanding(stock, use), Math::addExact);
            var receipt = stock.allocations().consumptions().get(use.consumer());
            if (receipt != null && receipt.use().equals(use.use())) accounts.addAll(receipt.loadedAccounts().keySet());
        }
        return new ProductionCommitments(inputs, workers, accounts, Map.of(), Map.of(), Map.of(), inputs);
    }
    public Map<String, Long> remainingLabour(Map<String, Long> capacities) {
        var remaining = new TreeMap<>(capacities);
        workerTicks().forEach((worker, ticks) -> remaining.computeIfPresent(worker, (id, available) -> Math.max(0, available - ticks)));
        return Map.copyOf(remaining);
    }
}
