package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Explicitly selected autonomous portfolio calculation. Game callers continue
 * to use their existing factory. The run owns only immutable captured inputs and
 * temporary search state and has no authority to publish to game owners. */
public final class PortfolioEngineEvidence {
    private PortfolioEngineEvidence() {}
    public enum Engine { CONTROL, INDEPENDENT }
    public record Limits(int insertionWork, int width, int advances, long work, boolean traceAssignments) {
        public Limits(int insertionWork, int width, int advances, long work) { this(insertionWork, width, advances, work, false); }
        public Limits {
            if (insertionWork < 1 || insertionWork > BatchProductionPlanning.WORK_LIMIT || width < 1
                    || width > 32 || advances < 1 || work < 1) throw new IllegalArgumentException("invalid autonomous limits");
        }
    }
    public record Review(Engine engine, String phase, int advances, long work, long validationWork,
                         int trials, int checked, int open, int peakOpen, int dropped, int blocked,
                         boolean finished, Object detail, boolean oldTail) {}
    public static final class Run {
        private final Engine engine;
        private final ProductionPortfolioChoice.Query query;
        private final ProductionPlanningContinuation continuation = new ProductionPlanningContinuation();
        private final ProductionPlanningContinuation.PortfolioCalculation calculation;
        private ProductionPortfolioChoice.Result checkpoint, result;
        private int advances;
        private boolean retired;
        private Run(Engine engine, ProductionPortfolioChoice.Query query, Limits limits) {
            this.engine = engine; this.query = query;
            calculation = switch (engine) {
                case CONTROL -> new BatchPortfolioPlanning(query, limits.insertionWork());
                case INDEPENDENT -> new IndependentPortfolioPlanning(query, limits.insertionWork(), limits.width(), limits.advances(), limits.work(), limits.traceAssignments());
            };
        }
        public boolean advance() {
            if (retired) throw new IllegalStateException("retired captured frame");
            if (result != null) return true;
            advances++;
            var completed = continuation.advance(() -> ProductionPlanningContinuation.evaluate(query, () -> calculation, value -> checkpoint = value));
            completed.ifPresent(value -> { result = value; checkpoint = value; });
            return result != null;
        }
        public Optional<ProductionPortfolioChoice.Result> checkpoint() { return Optional.ofNullable(checkpoint); }
        public boolean complete() { return result != null; }
        public ProductionPortfolioChoice.Result result() { return Objects.requireNonNull(result); }
        public void retire() {
            retired = true; continuation.cancel(); checkpoint = null;
            if (calculation instanceof IndependentPortfolioPlanning independent) independent.discard();
        }
        public Review review() {
            if (calculation instanceof IndependentPortfolioPlanning independent) {
                var r = independent.review();
                return new Review(engine, calculation.nextPhase(), advances, r.work(), r.validationWork(), 0,
                        r.checked(), r.open(), r.peakOpen(), r.discarded(), r.blocked(), complete(), r, false);
            }
            var summary = continuation.summary();
            return new Review(engine, calculation.nextPhase(), advances, summary.work(), 0, summary.trials(), 0, 0, 0, 0, 0,
                    complete(), calculation.fullDemand(), calculation.tail() != null);
        }
    }
    public static Run create(Engine engine, Object capturedQuery, Limits limits) {
        if (!(capturedQuery instanceof ProductionPortfolioChoice.Query query)) throw new IllegalArgumentException("expected full portfolio query");
        return new Run(engine, query, limits);
    }

    public static Object withOccupations(Object capturedQuery, Map<String, LocalHaul.SourceOccupation> occupations) {
        if (!(capturedQuery instanceof ProductionPortfolioChoice.Query query)) throw new IllegalArgumentException("expected full portfolio query");
        if (occupations.isEmpty()) return query;
        var alternatives = new ArrayList<ProductionPortfolioChoice.Alternative>();
        for (var old : query.alternatives()) {
            var p = old.production(); var b = p.basis;
            var haul = b.haul().orElseThrow(() -> new IllegalArgumentException("capture has no physical haul basis"));
            var corrected = new LocalHaul(haul.depot(), haul.stations(), haul.stores(), haul.couriers(),
                    haul.loads(), haul.busyUntil(), haul.inbound(), occupations);
            var basis = new ProductionChainAllocation.Basis(b.processes(), b.stock(), b.used(), b.labour(), b.heat(),
                    b.prices(), b.local(), b.absences(), b.costing(), b.purchases(), b.serviceCaps(), b.labourCalendar(), Optional.of(corrected));
            alternatives.add(new ProductionPortfolioChoice.Alternative(p.withEvidenceBasis(basis), old.serviceCredits(),
                    old.serviceLimits(), old.cash(), old.essentialServices(), old.serviceDemands(), old.capabilityCredit(),
                    old.continuityCredit(), old.earlyServices(), old.earlyCredits()));
        }
        return new ProductionPortfolioChoice.Query(alternatives, query.values(), query.focus());
    }

    /** Explicit timing sensitivity on the captured geometry; no extra route or
     * ownership fact is invented. Both engines receive the same counterfactual. */
    public static Object withDeliverySpeed(Object capturedQuery, double multiplier) {
        if (!(capturedQuery instanceof ProductionPortfolioChoice.Query query) || !Double.isFinite(multiplier) || multiplier <= 0)
            throw new IllegalArgumentException("invalid captured route sensitivity");
        var alternatives = new ArrayList<ProductionPortfolioChoice.Alternative>();
        for (var old : query.alternatives()) {
            var p = old.production(); var b = p.basis;
            var haul = b.haul().orElseThrow(() -> new IllegalArgumentException("capture has no physical haul basis"));
            var couriers = new TreeMap<String, LocalHaul.Courier>();
            haul.couriers().forEach((worker, courier) -> couriers.put(worker, new LocalHaul.Courier(courier.position(),
                    courier.freeAt(), courier.blocksPerTick() * multiplier, courier.budget())));
            var corrected = new LocalHaul(haul.depot(), haul.stations(), haul.stores(), couriers,
                    haul.loads(), haul.busyUntil(), haul.inbound(), haul.sourceOccupations());
            var basis = new ProductionChainAllocation.Basis(b.processes(), b.stock(), b.used(), b.labour(), b.heat(),
                    b.prices(), b.local(), b.absences(), b.costing(), b.purchases(), b.serviceCaps(), b.labourCalendar(), Optional.of(corrected));
            alternatives.add(new ProductionPortfolioChoice.Alternative(p.withEvidenceBasis(basis), old.serviceCredits(),
                    old.serviceLimits(), old.cash(), old.essentialServices(), old.serviceDemands(), old.capabilityCredit(),
                    old.continuityCredit(), old.earlyServices(), old.earlyCredits()));
        }
        return new ProductionPortfolioChoice.Query(alternatives, query.values(), query.focus());
    }
}
