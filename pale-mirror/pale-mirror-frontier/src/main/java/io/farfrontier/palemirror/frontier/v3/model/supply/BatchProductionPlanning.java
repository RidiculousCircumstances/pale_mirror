package io.farfrontier.palemirror.frontier.v3.model.supply;

import io.farfrontier.palemirror.frontier.v3.model.DecisionIdentifiers;
import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness.*;
import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionSearchReview.*;

import io.farfrontier.palemirror.frontier.v3.model.DecisionIdentifiers;
import java.util.*;

/**
 * Bounded, reversible batch advice. No solver, world access, claims or worker assignments. Trials
 * rebuild hypothetical choices only; accepted quantities and dates are hard inputs.
 */
final class BatchProductionPlanning {
    static final int WORK_LIMIT = 12000, VARIANTS = 4, MAX_EVENTS = 512;

    static final class Limit extends RuntimeException {
        Limit() {
            super(null, null, false, false);
        }
    }

    private static final class ShareExhausted extends RuntimeException {
        ShareExhausted() { super(null, null, false, false); }
    }

    static final class Budget {
        private int floor;
        int remaining;
        int repairsRemaining = VARIANTS;
        boolean repairTruncated, sampleTruncated;

        Budget(int limit) {
            if (limit < 0 || limit > WORK_LIMIT)
                throw new IllegalArgumentException("invalid batch work limit");
            remaining = limit;
        }

        void step() {
            ProductionPlanningContinuation.checkCancellation();
            if (remaining == 0 || Thread.currentThread().isInterrupted()) throw new Limit();
            if (remaining == floor) throw new ShareExhausted();
            remaining--;
        }

        /** Charge array/map copy traffic in blocks of 64 entries, including failed branches. */
        void copyWork(int entries) {
            for (int blocks = Math.ceilDiv(entries, 64); blocks > 0; blocks--) step();
        }

        boolean repair() {
            if (repairsRemaining == 0) { repairTruncated = true; return false; }
            step();
            repairsRemaining--;
            return true;
        }
    }

    record JointResult(
            ProductionPlanningResult outcome, Map<String, Long> quantities, String query) {}

    record Query(
            Basis basis,
            List<Goal> accepted,
            List<Goal> requests,
            List<Integer> priorities,
            Map<String, List<SupplyPlanner.Arrival>> arrivals,
            Map<String, Long> reservations,
            boolean required,
            List<ProductionMinimum> minima,
            ProductionSearchReview.Focus focus,
            List<ReserveSteps.Step> steps)
            implements ProductionPlanningContinuation.Query<JointResult> {
        Query(Basis basis, List<Goal> accepted, List<Goal> requests, List<Integer> priorities,
                Map<String, List<SupplyPlanner.Arrival>> arrivals, Map<String, Long> reservations,
                boolean required, List<ProductionMinimum> minima, ProductionSearchReview.Focus focus) {
            this(basis, accepted, requests, priorities, arrivals, reservations, required, minima, focus, List.of());
        }
        Query(
                Basis basis,
                List<Goal> accepted,
                List<Goal> requests,
                List<Integer> priorities,
                Map<String, List<SupplyPlanner.Arrival>> arrivals,
                Map<String, Long> reservations,
                boolean required) {
            this(
                    basis,
                    accepted,
                    requests,
                    priorities,
                    arrivals,
                    reservations,
                    required,
                    List.of());
        }

        Query(Basis basis, List<Goal> accepted, List<Goal> requests, List<Integer> priorities,
                Map<String, List<SupplyPlanner.Arrival>> arrivals, Map<String, Long> reservations,
                boolean required, List<ProductionMinimum> minima) {
            this(basis, accepted, requests, priorities, arrivals, reservations, required, minima, null);
        }

        Query {
            if (requests.size() != priorities.size() || requests.stream().map(Goal::item).distinct().count() != requests.size())
                throw new IllegalArgumentException("ambiguous batch request indices");
            minima = List.copyOf(minima);
            accepted = accepted.stream().map(Goal::protect).toList();
            requests = required ? requests.stream().map(Goal::protect).toList() : List.copyOf(requests);
            priorities = List.copyOf(priorities);
            arrivals = Map.copyOf(arrivals);
            reservations = Map.copyOf(reservations);
            steps = List.copyOf(steps);
            if (required && !steps.isEmpty()) throw new IllegalArgumentException("required goods have no reserve steps");
        }

        public String label() {
            return "batches:" + requests.stream().map(Goal::item).toList();
        }
    }

    static ProductionPlanningResult solve(
            Basis basis,
            List<Goal> accepted,
            Goal request,
            Map<String, List<SupplyPlanner.Arrival>> arrivals,
            Map<String, Long> reservations) {
        return run(new Query(
                        basis,
                        accepted,
                        List.of(request),
                        List.of(0),
                        arrivals,
                        reservations,
                        false))
                .outcome();
    }

    static JointResult solveAll(
            Basis basis,
            List<Goal> accepted,
            List<Request> requests,
            Map<String, List<SupplyPlanner.Arrival>> arrivals,
            Map<String, Long> reservations,
            Map<String, List<Carry>> carry,
            boolean required) {
        return run(
                new Query(
                        basis,
                        accepted,
                        requests.stream()
                                .map(
                                        r ->
                                                new Goal(
                                                        r.item(),
                                                        r.maximum(),
                                                        r.deadline(),
                                                        r.allowed(),
                                                        false,
                                                        carry.getOrDefault(r.item(), List.of())))
                                .toList(),
                        requests.stream().map(Request::priority).toList(),
                        arrivals,
                        reservations,
                        required));
    }

    static JointResult run(Query query) {
        return ProductionPlanningContinuation.evaluate(query, () -> new Search(query, WORK_LIMIT));
    }

    static JointResult calculate(Query query, int workLimit) {
        var search = new Search(query, workLimit);
        while (!search.advance()) { }
        return search.result();
    }

    private static List<ReserveSteps.Step> requestOrder(Query query, int variant) {
        var order = new ArrayList<>(query.steps());
        if (order.isEmpty()) for (int i = 0; i < query.requests().size(); i++) {
            var goal = query.requests().get(i);
            order.add(new ReserveSteps.Step(i, 0, goal.quantity(), goal.deadline(), query.priorities().get(i), false));
        }
        // The sort is stable: equal steps keep the order in which they were given.
        order.sort(Comparator.comparingInt(ReserveSteps.Step::rank)
                .thenComparingLong(step -> variant >= 2 ? step.deadline() : 0));
        return order;
    }

    private static boolean minimumProduction(BatchProductionSchedule state, Query query) {
        for (var minimum : query.minima()) {
            long completed =
                    state.events.stream()
                            .mapToLong(
                                    e ->
                                            e.batches()
                                                    * minimum.processes()
                                                            .getOrDefault(e.process(), 0L))
                            .sum();
            for (var process :
                    query.basis().processes().stream()
                            .sorted(Comparator.comparing(SupplyPlanner.Process::id))
                            .toList()) {
                long coefficient = minimum.processes().getOrDefault(process.id(), 0L);
                if (coefficient == 0 || completed >= minimum.quantity()) continue;
                long count = Math.ceilDiv(minimum.quantity() - completed, coefficient);
                var trial = new BatchProductionSchedule(state);
                long deadline =
                        query.requests().stream()
                                .mapToLong(Goal::deadline)
                                .max()
                                .orElse(Long.MAX_VALUE);
                if (trial.produce(process, count, deadline, Set.of(process.product()))) {
                    state.copy(trial);
                    completed += count * coefficient;
                }
            }
            if (completed < minimum.quantity()) return false;
        }
        return true;
    }

    private record RootCheckpoint(Goal goal, long quantity, BatchProductionSchedule before) {}

    private record RootAttempt(
            BatchProductionSchedule state,
            List<RootCheckpoint> history,
            BatchProductionSchedule beforeRoot) {}

    private static ArrayList<RootCheckpoint> remember(
            RootAttempt attempt, Goal goal, long quantity) {
        var history = new ArrayList<>(attempt.history());
        if (quantity > 0) history.add(new RootCheckpoint(goal, quantity, attempt.beforeRoot()));
        while (history.size() > VARIANTS) history.removeFirst();
        return history;
    }

    private static RootAttempt tryRoot(
            BatchProductionSchedule state, List<RootCheckpoint> history, Goal goal, long quantity) {
        var trial = new BatchProductionSchedule(state);
        trial.resetConflictHints();
        if (trial.root(goal, quantity)) return new RootAttempt(trial, history, state);
        // A failed draw is a conflict hint, not a proof of the cause or a capacity bound.
        // Only replace one hypothetical producer and replay the affected suffix. Earlier
        // quantities, dates, permissions, carry identities and physical basis stay fixed.
        var blocked = Set.copyOf(trial.blockedItems);
        var blockedWorkers = Set.copyOf(trial.blockedWorkers);
        var blockedStations = Set.copyOf(trial.blockedStations);
        // Nested production can succeed, occupy a worker/station, then disappear when
        // its enclosing recipe fails. Retain only that branch's producer IDs as hints;
        // rebuild from the original state and validate every obligation again.
        var visited = new HashSet<String>();
        var attempted = new ArrayList<>(trial.checkedProducers);
        Collections.reverse(attempted);
        for (String processId : attempted) {
            var producer = state.basis.processes().stream().filter(p -> p.id().equals(processId)).findFirst().orElseThrow();
            for (var alternative : state.basis.processes().stream()
                    .filter(p -> p.product().equals(producer.product()) && !p.id().equals(processId))
                    .sorted(Comparator.comparing(SupplyPlanner.Process::id)).toList()) {
                if (!visited.add(alternative.id()) || !state.budget.repair()) continue;
                var revised = new BatchProductionSchedule(state);
                revised.preferredProducers.put(producer.product(), alternative.id());
                revised.resetConflictHints();
                if (revised.root(goal, quantity)) return new RootAttempt(revised, history, state);
            }
        }
        for (int i = history.size() - 1; i >= 0; i--) {
            var checkpoint = history.get(i);
            int firstEvent = checkpoint.before().events.size();
            int lastEvent =
                    i + 1 < history.size()
                            ? history.get(i + 1).before().events.size()
                            : state.events.size();
            for (int eventIndex = firstEvent; eventIndex < lastEvent; eventIndex++) {
                var event = state.events.get(eventIndex);
                boolean consumesBlocked =
                        state.needs.stream()
                                .anyMatch(
                                        need ->
                                                need.event().equals(Optional.of(event.id()))
                                                        && blocked.contains(need.item()));
                boolean occupiesWorker = state.eligibilityUsed.getOrDefault(event.process(), Map.of()).keySet()
                        .stream().anyMatch(blockedWorkers::contains);
                boolean occupiesStation = blockedStations.contains(event.process())
                        || event.scope().filter(blockedStations::contains).isPresent()
                        || event.heatScope().filter(blockedStations::contains).isPresent();
                if (!consumesBlocked && !occupiesWorker && !occupiesStation) continue;
                for (var alternative :
                        state.basis.processes().stream()
                                .filter(
                                        p ->
                                                p.product().equals(event.product())
                                                        && !p.id().equals(event.process()))
                                .sorted(
                                        Comparator.comparingLong(
                                                        (SupplyPlanner.Process p) ->
                                                                p.completionTicks(1))
                                                .thenComparing(SupplyPlanner.Process::id))
                                .toList()) {
                    if (!state.budget.repair()) continue;
                    var replay = new BatchProductionSchedule(checkpoint.before());
                    replay.preferredProducers.put(event.product(), alternative.id());
                    replay.resetConflictHints();
                    var revised = new ArrayList<>(history.subList(0, i));
                    boolean retained = true;
                    for (int j = i; j < history.size(); j++) {
                        var prior = history.get(j);
                        var before = new BatchProductionSchedule(replay);
                        if (!replay.root(prior.goal(), prior.quantity())) {
                            retained = false;
                            break;
                        }
                        revised.add(new RootCheckpoint(prior.goal(), prior.quantity(), before));
                    }
                    if (!retained) continue;
                    var beforeRoot = new BatchProductionSchedule(replay);
                    if (replay.root(goal, quantity))
                        return new RootAttempt(replay, revised, beforeRoot);
                }
            }
        }
        return null;
    }

    private static int compare(Map<String, Long> a, Map<String, Long> b, Query q) {
        if (!q.steps().isEmpty()) {
            for (int rank : new TreeSet<>(q.steps().stream().map(ReserveSteps.Step::rank).toList())) {
                long x = 0, y = 0;
                for (var step : q.steps()) if (step.rank() == rank) {
                    String item = q.requests().get(step.index()).item();
                    x += step.reached(a.getOrDefault(item, 0L));
                    y += step.reached(b.getOrDefault(item, 0L));
                }
                if (x != y) return Long.compare(x, y);
            }
            return 0;
        }
        for (int priority : new TreeSet<>(q.priorities())) {
            long x = 0, y = 0;
            for (int i = 0; i < q.requests().size(); i++)
                if (q.priorities().get(i) == priority) {
                    x += a.getOrDefault(q.requests().get(i).item(), 0L);
                    y += b.getOrDefault(q.requests().get(i).item(), 0L);
                }
            if (x != y) return Long.compare(x, y);
        }
        return 0;
    }
    /** A retained cursor over local hypotheses, not a restart with a larger budget.
     * Each advance performs at most one root inquiry; the original shared limit bounds it.
     * Failed inquiries spend work but cannot mutate the best checked schedule. */
    static final class Search implements ProductionPlanningContinuation.Calculation<JointResult> {
        private final Query query;
        private final Budget budget;
        private final int workLimit;
        private final long evidence;
        private final String invocation = DecisionIdentifiers.next().toString();
        private BatchProductionSchedule state, best;
        private List<RootCheckpoint> history = new ArrayList<>();
        private Map<String, Long> quantities = new TreeMap<>(), bestQuantities = Map.of();
        private List<ReserveSteps.Step> order;
        private List<Long> probes;
        private RootAttempt chosen;
        private long chosenQuantity;
        // The first unvisited index plus sparse exceptions reconstructs the
        // checked set in the deterministic sample. Costs are lower bounds.
        private final TreeMap<Integer, Integer> deferred = new TreeMap<>();
        private int probing = -1;
        private int variant, hardCursor, requestCursor, probeCursor;
        private boolean minimaReady, limited, done, stepsSpent, interrupted, resumed;
        private ProductionPlanningContinuation.Tail prior, tail;
        ProductionPlanningContinuation.Tail tail() { return tail; }

        // A previous terminal search may only change which probes we check.
        // No material, worker reservation, price, date or witness is transplanted.
        void resume(ProductionPlanningContinuation.Tail previous) {
            if (previous == null || workLimit <= Math.ceilDiv(query.basis().processes().size() + query.requests().size(), 64)) return;
            budget.copyWork(query.basis().processes().size() + query.requests().size());
            if (query.steps().isEmpty() && query.equals(previous.input())) {
                prior = previous;
                variant = previous.variant();
                resumed = true;
            }
        }
        private String stop() {
            if (!done) return "PAUSED";
            if (interrupted) return "INTERRUPTED";
            if (stepsSpent) return "STEPS";
            if (limited) return "STRUCTURAL_LIMIT";
            if (budget.repairTruncated) return "RESCHEDULING_LIMIT";
            if (budget.sampleTruncated) return "QUANTITY_SAMPLE";
            return best == null ? "NO_WITNESS" : "CHECKED";
        }
        private final Map<Integer, Attempt> attempts = new HashMap<>();
        private final Map<Integer, String> conflicts = new HashMap<>();
        private final BitSet deepened = new BitSet();
        private List<Integer> sweep = List.of();
        private BatchProductionSchedule draft;
        private Map<String, Long> additions;
        private int sweepCursor, reserve, lastIndex = -1;
        private boolean pooled, surveyed, selectedSweep;
        private int allowanceRank = -1, rankFloor, stepFloor;
        private final Comparator<JointResult> portfolioOrder;

        boolean selectedSweep() { return selectedSweep; }

        private Focus identity(int i) {
            var goal = query.requests().get(i);
            return new Focus(goal.item(), goal.allowed(), query.priorities().get(i), goal.deadline());
        }

        private void beginSweep() {
            surveyed = true;
            if (query.required()) return;
            var indices = new ArrayList<>(order.stream().map(ReserveSteps.Step::index).distinct().toList());
            indices.removeIf(i -> query.requests().get(i).quantity() == 0);
            if (indices.size() < 2) return;
            if (query.focus() != null) {
                for (int pos = 0; pos < indices.size(); pos++)
                    if (identity(indices.get(pos)).equals(query.focus())) {
                        Collections.rotate(indices, -pos);
                        pooled = true;
                        break;
                    }
            }
            sweep = indices;
            reserve = budget.remaining - budget.remaining / 2;
            draft = state; // Only private copies are mutated. Deepening keeps the hard prefix.
            additions = new TreeMap<>(quantities);
        }

        private void visit() {
            int left = sweep.size() - sweepCursor;
            int index = sweep.get(sweepCursor++);
            var goal = query.requests().get(index);
            int share = (budget.remaining - reserve) / (pooled && sweepCursor == 1 ? 1 : left);
            if (share == 0) return;
            lastIndex = index;
            int previousFloor = budget.floor;
            budget.floor = Math.max(previousFloor, budget.remaining - share);
            try {
                attempts.put(index, Attempt.DEFERRED);
                if (physicalUpper(goal) == 0) {
                    conflicts.put(index, "NO_DATED_CAPACITY");
                } else {
                    var trial = new BatchProductionSchedule(draft);
                    trial.resetConflictHints();
                    if (trial.root(goal, 1)) {
                        draft = trial;
                        additions.put(goal.item(), 1L);
                        attempts.put(index, Attempt.ADDED);
                        return;
                    }
                    // These are hints from one route, never an infeasibility certificate.
                    conflicts.put(index, trial.blockedItems.stream().filter(item -> !item.equals(goal.item()))
                            .findFirst().orElse("NO_CHECKED_ROUTE"));
                }
                attempts.put(index, Attempt.CHECKED);
            } catch (ShareExhausted exhausted) {
                // The private branch dies here. The common counter is never restored.
            } finally {
                budget.floor = previousFloor;
            }
        }

        /** Equal ranks have no order of their own; the names of the goods must not decide which of them
         * is worked out. A goal without even one checked unit waits for those that have one. */
        private void reachableFirst() {
            order.sort(Comparator.comparingInt(ReserveSteps.Step::rank)
                    .thenComparing(step -> attempts.get(step.index()) != Attempt.ADDED));
        }

        ProductionSearchReview review() {
            var visits = new ArrayList<Visit>();
            for (int i = 0; i < query.requests().size(); i++) {
                var goal = query.requests().get(i);
                visits.add(new Visit(i, goal.item(), goal.quantity(),
                        attempts.getOrDefault(i, goal.quantity() == 0 ? Attempt.ZERO : Attempt.SKIPPED),
                        deepened.get(i), bestQuantities.getOrDefault(goal.item(), 0L), conflicts.getOrDefault(i, "")));
            }
            // Give the oldest missed request a pooled attempt. Even if it exceeds
            // that share, move on before considering it again on a later review.
            Optional<Focus> next = Optional.empty();
            for (int n = 0; n < sweep.size(); n++) {
                int i = sweep.get((n + (pooled ? 1 : 0)) % sweep.size());
                var attempt = attempts.getOrDefault(i, Attempt.SKIPPED);
                if ((attempt == Attempt.SKIPPED || attempt == Attempt.DEFERRED) && !deepened.get(i)) {
                    next = Optional.of(identity(i));
                    break;
                }
            }
            return new ProductionSearchReview(invocation, best != null, visits, lastIndex, next,
                    workLimit - budget.remaining, stop(), budget.sampleTruncated, budget.repairTruncated,
                    variant, deferred.isEmpty() ? probeCursor : deferred.firstKey(), resumed);
        }

        private boolean truncated() {
            return limited || budget.repairTruncated || budget.sampleTruncated;
        }

        Search(Query query, int workLimit) {
            this(query, workLimit, null);
        }

        Search(Query query, int workLimit, Comparator<JointResult> portfolioOrder) {
            this.portfolioOrder = portfolioOrder;
            this.query = query;
            this.workLimit = workLimit;
            budget = new Budget(workLimit);
            evidence = ProductionPlanningContinuation.trialStarted(query, workLimit);
        }

        public boolean complete() { return done; }

        public String nextPhase() {
            if (sweepCursor < sweep.size()) return "SWEEP/ROOT:" + sweep.get(sweepCursor) + "/MINIMUM";
            return "VARIANT:" + variant + "/ROOT:" + requestCursor + "/PROBE:" + probeCursor;
        }

        private BatchProductionSchedule published;
        Optional<JointResult> improvement() {
            if (published == best) return Optional.empty();
            published = best;
            return checkpoint();
        }

        public Optional<JointResult> checkpoint() {
            boolean useful = bestQuantities.values().stream().anyMatch(n -> n > 0)
                    || query.requests().stream().allMatch(goal -> goal.quantity() == 0);
            return best == null || !useful ? Optional.empty() : Optional.of(snapshot(true));
        }

        public JointResult result() {
            if (!done) throw new IllegalStateException("unfinished batch search");
            boolean truncated = truncated();
            if (best == null) throw new ProductionPlanningIncomplete(
                    truncated ? ProductionPlanningIncomplete.Reason.WORK_LIMIT
                            : ProductionPlanningIncomplete.Reason.NO_WITNESS,
                    truncated ? "BATCH_WORK_LIMIT_NO_WITNESS" : "NO_CHECKED_BATCH_PROGRAMME");
            return snapshot(truncated);
        }

        private JointResult snapshot(boolean unfinished) {
            return snapshot(best, bestQuantities, unfinished);
        }

        private JointResult snapshot(BatchProductionSchedule best, Map<String, Long> bestQuantities, boolean unfinished) {
            boolean covered = query.requests().stream().allMatch(goal ->
                    bestQuantities.getOrDefault(goal.item(), 0L) == goal.quantity());
            return new JointResult(best.result(query.requests().getFirst(), bestQuantities,
                    covered, invocation, unfinished, workLimit - budget.remaining),
                    bestQuantities, invocation);
        }

        private void keep(BatchProductionSchedule candidate, Map<String, Long> counts) {
            int improvement = compare(counts, bestQuantities, query);
            if (best == null || improvement > 0 || improvement == 0
                    && (candidate.cost() < best.cost() || candidate.cost() == best.cost()
                            && candidate.lastService() < best.lastService())) {
                best = candidate;
                bestQuantities = Map.copyOf(counts);
            }
        }

        /** One costly step must not take the work that later steps need: while any of them waits, a rank
         * keeps a fifth of the remaining work for the later ranks and a step a quarter of it for its peers. */
        private void beginAllowance(ReserveSteps.Step step) {
            stepFloor = 0;
            if (query.steps().isEmpty()) return;
            boolean peers = false, later = false;
            for (var waiting : order.subList(requestCursor + 1, order.size())) if (waiting.upTo() > waiting.from()) {
                if (waiting.rank() > step.rank()) later = true; else peers = true;
            }
            if (allowanceRank != step.rank()) {
                allowanceRank = step.rank();
                rankFloor = budget.remaining / 5;
            }
            if (!later) rankFloor = 0;
            stepFloor = peers ? rankFloor + Math.max(0, budget.remaining - rankFloor) / 4 : rankFloor;
        }

        private void nextVariant() {
            prior = null;
            allowanceRank = -1;
            state = null;
            history = new ArrayList<>();
            quantities = new TreeMap<>();
            probes = null;
            chosen = null;
            hardCursor = requestCursor = probeCursor = 0;
            minimaReady = false;
            if (++variant == VARIANTS) finish();
        }

        private void finish() {
            if (draft != null && additions.containsValue(1L)) {
                if (portfolioOrder == null) keep(draft, additions);
                else if (portfolioOrder.compare(snapshot(draft, additions, truncated()), snapshot(truncated())) > 0) {
                    best = draft;
                    bestQuantities = Map.copyOf(additions);
                    selectedSweep = true;
                }
            }
            draft = null;
            ProductionPlanningContinuation.account(workLimit - budget.remaining);
            done = true;
            state = null;
            history = List.of();
            probes = null;
            chosen = null;
            try { ProductionPlanningContinuation.trialFinished(evidence, query, workLimit, result(), ""); }
            catch (ProductionPlanningIncomplete failure) {
                ProductionPlanningContinuation.trialFinished(evidence, query, workLimit, null,
                        failure.reason() + ":" + failure.getMessage());
            }
        }

        /** A conservative physical bound, independent of hypothetical choices/repairs:
         * all captured shared stock, dated arrivals/purchases and every producer's
         * remaining declared output. It deliberately overcounts competing/cyclic uses.
         * Unlike a failed scheduling probe, this can safely restrict sampled quantities. */
        private long physicalUpper(Goal goal) {
            try {
                long upper = query.basis().stock().getOrDefault(goal.item(), 0L);
                for (var arrivals : List.of(query.arrivals(), query.basis().purchases()))
                    for (var lot : arrivals.getOrDefault(goal.item(), List.of())) {
                        budget.step();
                        if (lot.afterTicks() <= goal.deadline()) upper = Math.addExact(upper, lot.quantity());
                    }
                budget.copyWork(query.basis().processes().size());
                for (var process : query.basis().processes()) {
                    if (!process.product().equals(goal.item())) continue;
                    budget.step();
                    long count = Math.max(0, process.recipesAvailableBy(goal.deadline())
                            - query.basis().used().getOrDefault(process.id(), 0L));
                    // A plain, unpaid operation cannot exceed the entire
                    // eligible workforce even if all competing jobs disappear.
                    // Recovery curves and prepaid work keep their wider bound.
                    if (count > 0 && process.labourTicksPerOperation() > 0
                            && !process.labourCapacity().isEmpty() && process.labourLimits().isEmpty()
                            && process.finite().isEmpty() && query.reservations().getOrDefault(process.id(), 0L) == 0) {
                        budget.copyWork(process.labourCapacity().size());
                        long ticks = 0;
                        for (var worker : process.labourCapacity().entrySet())
                            ticks = Math.addExact(ticks, Math.min(worker.getValue(),
                                    query.basis().labour().getOrDefault(worker.getKey(), 0L)));
                        count = Math.min(count, process.recipesForLabour(ticks));
                    }
                    upper = Math.addExact(upper, Math.multiplyExact(count, process.outputPerBatch()));
                }
                if (goal.purpose() == Purpose.PROTECTED) upper = Math.min(upper, protectedInputUpper(goal, upper));
                return Math.min(upper, goal.quantity());
            } catch (ArithmeticException overflow) {
                return goal.quantity(); // Overflow must never manufacture a restrictive bound.
            }
        }

        /** A necessary material bound. All other uses, hauling, alternative schedules and
         * shared capacities are deliberately overcounted. It cannot assert feasibility. */
        private long protectedInputUpper(Goal goal, long bound) {
            var basis = query.basis();
            boolean solelyProtected = query.accepted().stream().allMatch(root -> root.purpose() == Purpose.PROTECTED)
                    && query.requests().stream().allMatch(root -> root.purpose() == Purpose.PROTECTED);
            budget.copyWork(basis.processes().size());
            var eligible = basis.processes().stream().filter(process -> !solelyProtected || process.finite()
                    .flatMap(FiniteProductionCapacity::equipment).filter(EquipmentTimeline.Use::requiresDelivery).isEmpty()).toList();
            var outputs = eligible.stream().filter(process -> process.product().equals(goal.item())).toList();
            if (outputs.isEmpty()) return bound;
            var ingredients = new TreeSet<String>();
            outputs.forEach(process -> ingredients.addAll(process.inputs().keySet()));
            ingredients.remove(goal.item());
            if (ingredients.isEmpty()) return bound;
            long captured = capturedInputUpper(goal.item(), goal.deadline());
            for (String item : ingredients) {
                long source = capturedInputUpper(item, goal.deadline());
                budget.copyWork(eligible.size());
                for (var process : eligible) if (process.product().equals(item))
                    source = Math.addExact(source, Math.multiplyExact(process.recipesAvailableBy(goal.deadline()), process.outputPerBatch()));
                long exempt = 0, numerator = 0, denominator = 1;
                for (var process : outputs) {
                    budget.step();
                    int input = process.inputs().getOrDefault(item, 0);
                    if (input == 0) {
                        exempt = Math.addExact(exempt, Math.multiplyExact(process.recipesAvailableBy(goal.deadline()), process.outputPerBatch()));
                    } else if (Math.multiplyExact(process.outputPerBatch(), denominator) > Math.multiplyExact(numerator, input)) {
                        numerator = process.outputPerBatch();
                        denominator = input;
                    }
                }
                long fromIngredient = Math.floorDiv(Math.multiplyExact(source, numerator), denominator);
                bound = Math.min(bound, Math.addExact(captured, Math.addExact(exempt, fromIngredient)));
            }
            return bound;
        }

        private long capturedInputUpper(String item, long deadline) {
            var basis = query.basis();
            long quantity = basis.stock().getOrDefault(item, 0L);
            for (var arrivals : List.of(query.arrivals(), basis.purchases())) for (var lot : arrivals.getOrDefault(item, List.of())) {
                budget.step();
                if (lot.afterTicks() <= deadline) quantity = Math.addExact(quantity, lot.quantity());
            }
            // Several recipe choices may refer to the same physical port. Take
            // the largest captured amount for that scope, never their sum.
            var local = new HashMap<String, Long>();
            budget.copyWork(basis.local().size());
            for (var scope : basis.local().values())
                local.merge(scope.scope(), scope.inputs().getOrDefault(item, 0L), Math::max);
            for (long count : local.values()) quantity = Math.addExact(quantity, count);
            if (basis.haul().isPresent()) for (var inbound : basis.haul().orElseThrow().inbound()) {
                budget.step();
                if (inbound.item().equals(item) && !inbound.fuel() && inbound.ready() <= deadline)
                    quantity = Math.addExact(quantity, inbound.quantity());
            }
            return quantity;
        }

        public boolean advance() {
            if (done) return true;
            try {
                if (state == null) {
                    state = new BatchProductionSchedule(query.basis(), query.arrivals(),
                            query.reservations(), budget, variant);
                    order = requestOrder(query, variant);
                    query.requests().forEach(goal -> quantities.put(goal.item(), 0L));
                    return false;
                }
                if (hardCursor < query.accepted().size()) {
                    var goal = query.accepted().get(hardCursor++);
                    var retained = tryRoot(state, history, goal, goal.quantity());
                    if (retained == null) nextVariant();
                    else {
                        state = retained.state();
                        history = remember(retained, goal, goal.quantity());
                    }
                    return done;
                }
                if (!minimaReady) {
                    state.protect = true;
                    if (!minimumProduction(state, query)) { nextVariant(); return done; }
                    state.protect = false;
                    // Process minima cannot be exchanged for other consumer roots.
                    if (!query.minima().isEmpty()) history.clear();
                    minimaReady = true;
                    keep(state, quantities);
                    if (!surveyed) beginSweep();
                    return false;
                }
                if (sweepCursor < sweep.size()) {
                    visit();
                    if (sweepCursor == sweep.size()) reachableFirst();
                    return false;
                }
                if (requestCursor == order.size()) { nextVariant(); return done; }
                var step = order.get(requestCursor);
                lastIndex = step.index();
                var whole = query.requests().get(lastIndex);
                // An earlier step of the same goods is already in the schedule.
                long held = quantities.get(whole.item());
                var goal = query.steps().isEmpty() ? whole : new Goal(whole.item(), Math.max(0, step.upTo() - held),
                        step.deadline(), whole.allowed(), whole.fresh(), whole.carry(), whole.purpose());
                if (probes == null) {
                    long upper = held == 0 ? physicalUpper(goal) : Math.max(0, physicalUpper(new Goal(whole.item(), step.upTo(),
                            step.deadline(), whole.allowed(), whole.fresh(), whole.carry(), whole.purpose())) - held);
                    deferred.clear();
                    beginAllowance(step);
                    probes = BatchQuantityProbes.roots(upper);
                    if (upper == 0) deepened.set(lastIndex);
                    chosen = new RootAttempt(state, history, state);
                    chosenQuantity = 0;
                    probeCursor = 0;
                    // A finite sample is not a proof over unsampled sizes.
                    budget.sampleTruncated |= upper > probes.size();
                    if (prior != null) {
                        // Revalidate only the successful prefix on today's calendar. Failure
                        // discards the cursor and restores the ordinary complete sample.
                        boolean prefix = requestCursor < prior.root();
                        long replay = prefix ? prior.prefix().get(goal.item()) : prior.chosen();
                        int skip = prefix ? probes.size() : prior.probe();
                        var attempt = replay == 0 ? chosen : tryRoot(state, history, goal, replay);
                        if (attempt != null) {
                            chosen = attempt;
                            chosenQuantity = replay;
                            probeCursor = skip;
                            if (!prefix) {
                                deferred.putAll(prior.deferred());
                                // At most one borrowed probe on each fresh budget.
                                // Others remain exceptions until the next review.
                                while (!deferred.isEmpty()) {
                                    var entry = deferred.pollFirstEntry();
                                    if (probes.get(entry.getKey()) <= replay) continue;
                                    if (entry.getValue() < budget.remaining) {
                                        probing = entry.getKey();
                                        break;
                                    }
                                    budget.sampleTruncated = true;
                                }
                            }
                            if (skip > 0) deepened.set(lastIndex);
                            if (replay > 0) {
                                var counts = new TreeMap<>(quantities);
                                counts.put(goal.item(), replay);
                                keep(attempt.state(), counts);
                            }
                        }
                        if (!prefix || attempt == null) prior = null;
                        return false;
                    }
                }
                // A local deferral waits for a fresh invocation. Never retry
                // under the same or smaller allowance, even on repeated Tail.
                if (probing >= 0 || probeCursor < probes.size()) {
                    int index = probing >= 0 ? probing : probeCursor++;
                    boolean retry = probing >= 0;
                    probing = -1;
                    long n = probes.get(index);
                    if (n > chosenQuantity) {
                        int probeStart = budget.remaining;
                        int floor = budget.floor;
                        // Keep room for another size and for later requests after
                        // a useful prefix. Replays can borrow the full remainder.
                        boolean reached = chosenQuantity > 0;
                        if (!retry && (reached ? n - chosenQuantity > chosenQuantity && probeCursor < probes.size()
                                : attempts.get(lastIndex) == Attempt.CHECKED)) {
                            int waiting = order.size() - requestCursor;
                            int share = Math.max(1, (probeStart - floor) / (waiting + 1));
                            budget.floor = probeStart - share;
                        }
                        budget.floor = Math.max(budget.floor, Math.min(stepFloor, probeStart));
                        RootAttempt trial;
                        try {
                            trial = tryRoot(state, history, goal, n);
                        } catch (ShareExhausted exhausted) {
                            budget.sampleTruncated = true;
                            deferred.put(index, probeStart - budget.remaining);
                            return false;
                        } catch (Limit exhausted) {
                            deferred.put(index, probeStart - budget.remaining);
                            throw exhausted;
                        } finally {
                            budget.floor = floor;
                        }
                        deepened.set(lastIndex);
                        if (trial != null) {
                            chosen = trial;
                            chosenQuantity = n;
                            var counts = new TreeMap<>(quantities);
                            counts.put(goal.item(), held + n);
                            keep(trial.state(), counts);
                        }
                    }
                    return false;
                }
                history = remember(chosen, goal, chosenQuantity);
                state = chosen.state();
                quantities.put(goal.item(), held + chosenQuantity);
                keep(state, quantities);
                requestCursor++;
                probes = null;
            } catch (Limit exhausted) {
                interrupted = Thread.currentThread().isInterrupted();
                stepsSpent = !interrupted && budget.remaining == 0;
                if (stepsSpent && minimaReady && requestCursor < order.size() && query.steps().isEmpty()) {
                    // Replaying an unaffordable prefix cannot create new progress.
                    if (prior == null) tail = new ProductionPlanningContinuation.Tail(query, variant,
                            requestCursor, probes == null ? 0 : probeCursor, probes == null ? 0 : chosenQuantity,
                            quantities, probes == null ? Map.of() : deferred);
                }
                limited = true;
                finish();
            } catch (ProductionPlanningIncomplete failure) {
                if (failure.reason() == ProductionPlanningIncomplete.Reason.WORK_LIMIT) {
                    limited = true;
                    finish();
                } else nextVariant();
            }
            return done;
        }
    }
}
