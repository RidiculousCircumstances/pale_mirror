package io.farfrontier.palemirror.frontier.v3.model.supply;

import io.farfrontier.palemirror.frontier.v3.model.DecisionIdentifiers;
import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;

import io.farfrontier.palemirror.frontier.v3.model.DecisionIdentifiers;
import java.util.*;

/** Finite local comparisons on captured prices and commitments. No optimality proof is required. */
final class BatchPortfolioPlanning
        implements ProductionPlanningContinuation.Calculation<ProductionPortfolioChoice.Result> {
    private static final int MAX_TRIALS = 32;

    private record Trial(
            List<Request> requests, List<ProductionPurchaseOptions.Choice> purchases, Map<String, Long> servicePrefix,
            Map<String, Long> recoveryDates) {
        Trial(List<Request> requests, List<ProductionPurchaseOptions.Choice> purchases, Map<String, Long> servicePrefix) {
            this(requests, purchases, servicePrefix, Map.of());
        }
        Trial(List<Request> requests, List<ProductionPurchaseOptions.Choice> purchases) {
            this(requests, purchases, Map.of());
        }
    }

    private final ProductionPortfolioChoice.Query query;
    private final int workLimit;
    private final java.util.function.Consumer<ProductionPlanningEvidence.Probe> trace;
    private final List<ProductionPortfolioChoice.Evaluation> evaluated = new ArrayList<>();
    private ProductionPortfolioChoice.Result result;
    private final String id = DecisionIdentifiers.next().toString();
    private List<Trial> trials;
    private int cursor;
    private ProductionPortfolioChoice.Evaluation best;
    private boolean limited;
    private ProductionPortfolioChoice.Evaluation held;
    private ProductionPlanningContinuation.Phases tail;
    ProductionPlanningContinuation.Phases tail() { return tail; }
    private ProductionSearchReview fullDemand;
    ProductionSearchReview fullDemand() { return fullDemand; }
    private PlanCalculation pending;
    private boolean checkedTrial;

    BatchPortfolioPlanning(ProductionPortfolioChoice.Query query) {
        this(query, BatchProductionPlanning.WORK_LIMIT);
    }

    BatchPortfolioPlanning(ProductionPortfolioChoice.Query query, int workLimit) {
        this(query, workLimit, null);
    }

    BatchPortfolioPlanning(ProductionPortfolioChoice.Query query, int workLimit,
            java.util.function.Consumer<ProductionPlanningEvidence.Probe> trace) {
        this.trace = trace;
        if (workLimit < 0 || workLimit > BatchProductionPlanning.WORK_LIMIT)
            throw new IllegalArgumentException("invalid portfolio work limit");
        this.query = query;
        this.workLimit = workLimit;
    }

    public boolean complete() {
        return result != null;
    }

    public String nextPhase() {
        return "LOCAL_ALTERNATIVE:" + evaluated.size() + "/TRIAL:" + cursor;
    }

    public ProductionPortfolioChoice.Result result() {
        return Objects.requireNonNull(result);
    }

    @Override
    public Optional<ProductionPortfolioChoice.Result> checkpoint() {
        if (!checkedTrial || query.alternatives().size() != 1 || best == null || !best.feasible())
            return Optional.empty();
        return Optional.of(
                new ProductionPortfolioChoice.Result(
                        0,
                        List.of(best),
                        true,
                        ProductionPortfolioChoice.Assessment.WORK_LIMIT,
                        id));
    }

    public boolean advance() {
        var a = query.alternatives().get(evaluated.size());
        if (trials == null) {
            best =
                    a.production().incumbentFeasible
                            ? value(
                                    a,
                                    assign(a, normalise(a.production(), a.production().incumbent)))
                            : ProductionPortfolioChoice.Evaluation.unavailable(
                                    ProductionPortfolioChoice.Feasibility.UNKNOWN,
                                    a.essentialServices());
            trials = List.of(new Trial(a.production().requests, List.of()));
            cursor = 0;
            checkedTrial = false;
        }
        if (cursor < trials.size()) {
            try {
                if (pending == null) pending = new PlanCalculation(a, trials.get(cursor));
                boolean finished = pending.advance();
                var candidate = pending.candidate;
                // A cheap first-pass programme may compete with a higher-value route in
                // another trial. Keep it private until the entire comparison closes.
                // A later service may not trade away one protected item for another
                // with the same aggregate score. Compare the two dated cuts and
                // the actual outstanding consumption on this same alternative.
                boolean protectedLoss = candidate != null && !pending.trial.recoveryDates().isEmpty() && best.feasible()
                        && !candidate.protects(best)
                        || candidate != null && cursor > 0 && a.reserves().guarded() && best.feasible()
                        && a.reserves().firstHalves(candidate.reserveService()) < a.reserves().firstHalves(best.reserveService());
                if (trace != null && finished) recordProbe(candidate, protectedLoss ? "PROTECTED_LOSS"
                        : candidate == null ? "NO_CHECKED_RESULT"
                        : ProductionPortfolioChoice.distinction(candidate, best).name());
                if (protectedLoss) candidate = null;
                if (candidate != null && finished && pending.search.selectedSweep()) {
                    if (held == null || ProductionPortfolioChoice.compare(candidate, held) > 0) held = candidate;
                } else if (candidate != null) {
                    checkedTrial = true;
                    if (ProductionPortfolioChoice.compare(candidate, best) > 0) best = candidate;
                }
                if (!finished) return false;
                limited |= pending.candidate.allocation().next().searchStatus() == ProductionSearchStatus.WORK_LIMIT;
            } catch (ProductionPlanningIncomplete unavailable) {
                if (trace != null) recordProbe(null, unavailable.reason().name());
                limited |= unavailable.reason() == ProductionPlanningIncomplete.Reason.WORK_LIMIT;
            }
            if (cursor == 0) {
                // Generate local alternatives only after the first complete joint proof.
                // A held sweep can guide a probe without becoming a public checkpoint.
                var guide = held != null && ProductionPortfolioChoice.compare(held, best) > 0 ? held : best;
                trials = trials(a, guide, pending != null && pending.late && pending.search.complete()
                        ? pending.search.review() : null);
            }
            pending = null;
            cursor++;
            if (cursor < trials.size()) return false;
        }
        if (held != null && ProductionPortfolioChoice.compare(held, best) > 0) best = held;
        held = null;
        evaluated.add(best);
        trials = null;
        if (evaluated.size() < query.alternatives().size()) return false;
        int selected = 0;
        for (int i = 1; i < evaluated.size(); i++)
            if (ProductionPortfolioChoice.compare(evaluated.get(i), evaluated.get(selected)) > 0)
                selected = i;
        boolean feasible = evaluated.get(selected).feasible();
        result =
                new ProductionPortfolioChoice.Result(
                        selected,
                        evaluated,
                        feasible,
                        limited
                                ? ProductionPortfolioChoice.Assessment.WORK_LIMIT
                                : !feasible
                                        ? ProductionPortfolioChoice.Assessment.NO_WITNESS
                                        : ProductionPortfolioChoice.Assessment.CHECKED_OPTIONS,
                        id);
        return true;
    }

    void recordUnfinished() {
        if (trace == null || trials == null) return;
        recordProbe(null, pending == null ? "NOT_STARTED" : "IN_PROGRESS");
        for (int index = cursor + 1; index < trials.size(); index++)
            recordProbe(index, null, "NOT_STARTED");
    }

    private void recordProbe(ProductionPortfolioChoice.Evaluation candidate, String outcome) {
        recordProbe(cursor, candidate, outcome);
    }

    private void recordProbe(int index, ProductionPortfolioChoice.Evaluation candidate, String outcome) {
        var trial = trials.get(index);
        trace.accept(new ProductionPlanningEvidence.Probe(evaluated.size(), index, trial.servicePrefix(),
                trial.recoveryDates(), outcome, Optional.ofNullable(candidate)));
    }

    private JointSelection normalise(PortfolioProblem p, JointSelection incumbent) {
        var quantities = new TreeMap<>(incumbent.quantities());
        p.requests.forEach(
                r -> quantities.putIfAbsent(r.item(), p.fixedConsumer.getOrDefault(r.item(), 0L)));
        return new JointSelection(
                incumbent.next(),
                quantities,
                incumbent.requestedCoverageComplete(),
                incumbent.nearTerm(),
                incumbent.query(),
                incumbent.serviceAssignments(),
                incumbent.purchases());
    }

    private static Request capped(Request root, long maximum) {
        return new Request(root.item(), Math.min(root.maximum(), maximum),
                root.deadline(), root.allowed(), root.priority());
    }

    // The guide is a quantity hint only. Replay both phases against the original
    // basis, including all accepted obligations. Never copy its residual stock.
    private static void addCompletions(ProductionPortfolioChoice.Alternative a,
            ProductionPortfolioChoice.Evaluation guide, ProductionSearchReview review,
            Set<List<Request>> settings) {
        if (review == null || !guide.feasible() || !review.commitmentsChecked()) return;
        var p = a.production();
        var achieved = guide.allocation().quantities();
        var visits = new HashMap<String, ProductionSearchReview.Visit>();
        for (var visit : review.roots()) visits.put(visit.item(), visit);
        Request anchor = null;
        long ceiling = 0;
        Request competing = null;
        for (var root : p.requests) {
            var visit = visits.get(root.item());
            if (visit == null) continue;
            long net = achieved.getOrDefault(root.item(), 0L) - p.fixedConsumer.getOrDefault(root.item(), 0L);
            if (net > 0 && net < root.maximum() && visit.deepened()
                    && (anchor == null || root.maximum() - net > anchor.maximum() - ceiling)) {
                anchor = root;
                ceiling = net;
            }
            if (net == 0 && root.maximum() > 1 && !visit.conflict().isEmpty()
                    && a.serviceDemands().stream().anyMatch(d -> d.optionLimits().containsKey(root.item()))
                    && (competing == null || root.maximum() > competing.maximum())) competing = root;
        }
        if (anchor == null || visits.values().stream().noneMatch(v -> v.selected() == 0 && v.requested() > 0)) return;
        var fixed = new ArrayList<>(p.requests);
        fixed.set(fixed.indexOf(anchor), capped(anchor, ceiling));
        settings.add(List.copyOf(fixed));
        if (competing == null) return;
        int batch = Integer.MAX_VALUE;
        for (var process : p.basis.processes())
            if (process.product().equals(competing.item())
                    && (competing.allowed().isEmpty() || competing.allowed().contains(process.id())))
                batch = Math.min(batch, process.outputPerBatch());
        // Leave the other materials and repair routes open, even on a failed probe.
        if (batch >= competing.maximum()) return;
        fixed.set(fixed.indexOf(competing), capped(competing, batch));
        settings.add(List.copyOf(fixed));
    }

    private List<Trial> trials(ProductionPortfolioChoice.Alternative a,
            ProductionPortfolioChoice.Evaluation guide, ProductionSearchReview review) {
        var p = a.production();
        var settings = new LinkedHashSet<List<Request>>();
        settings.add(p.requests);
        var essential =
                p.requests.stream()
                        .map(
                                r ->
                                        new Request(
                                                r.item(),
                                                Math.min(
                                                        r.maximum(),
                                                        Math.max(
                                                                0,
                                                                a.reserves().needed(r.item(), a.essentialServices()
                                                                                .getOrDefault(
                                                                                        r.item(),
                                                                                        r.maximum()))
                                                                        - a.serviceCredits()
                                                                                .getOrDefault(
                                                                                        r.item(),
                                                                                        0L)
                                                                        - p.fixedConsumer
                                                                                .getOrDefault(
                                                                                        r.item(),
                                                                                        0L))),
                                                r.deadline(),
                                                r.allowed(),
                                                r.priority()))
                        .toList();
        if (!essential.equals(p.requests)) settings.add(essential);
        var improved = new LinkedHashSet<>(settings);
        addCompletions(a, guide, review, improved);
        // Large lists of exact repair targets must not spend every comparison
        // on marginal reductions before a currently provisionable service is
        // considered. Reuse the existing shortlist and the same joint proof.
        var repairProbes = new RepairProbes(List.of(), List.of(), List.of());
        if (a.serviceDemands().stream().anyMatch(service -> service.recovery().flatMap(ProductionServiceDemand.Recovery::gap).isPresent())
                || essential.stream().filter(root -> root.maximum() > 0).count() >= 16 - settings.size()
                || p.basis.processes().stream().filter(process -> process.finite().flatMap(FiniteProductionCapacity::equipment)
                        .filter(EquipmentTimeline.Use::service).isPresent()).map(SupplyPlanner.Process::product).distinct().limit(2).count() == 2) {
            var guided = improved.stream().filter(setting -> !settings.contains(setting)).findFirst();
            repairProbes = diverseServiceTrials(a, p.requests, essential, settings, guided);
        }
        // Reclaim a marginal redundant batch before considering another service option.
        for (var root : essential) {
            if (root.maximum() > 0 && settings.size() < 16)
                settings.add(
                        essential.stream()
                                .map(
                                        r ->
                                                r.item().equals(root.item())
                                                        ? new Request(
                                                                r.item(),
                                                                r.maximum() - 1,
                                                                r.deadline(),
                                                                r.allowed(),
                                                                r.priority())
                                                        : r)
                                .toList());
        }
        // One local substitution at a time; other demands and all hard obligations remain fixed.
        for (var demand : a.serviceDemands())
            for (var option : new TreeSet<>(demand.optionLimits().keySet())) {
                if (settings.size() >= 16) break;
                settings.add(serviceSubstitution(essential, demand, option));
                if (settings.size() >= 16) break;
            }
        var wanted = new TreeMap<String, Long>();
        p.accepted.forEach(g -> wanted.merge(g.item(), g.quantity(), Math::addExact));
        p.requests.forEach(r -> wanted.merge(r.item(), r.maximum(), Math::addExact));
        expand(p.basis, wanted, new HashSet<>(), 0);
        var purchases = purchaseChoices(p, wanted);
        var trials = new LinkedHashSet<Trial>();
        // Keep both comparison bases, then the combined input purchases. Single-lot
        // trials cannot demonstrate a recipe requiring two independently bought inputs.
        // Replace marginal probes, never enlarge the existing local shortlist
        // or move purchase comparisons out of the global budget.
        improved.addAll(settings);
        var localTrials = new ArrayList<>(improved.stream().limit(settings.size())
                .map(setting -> new Trial(setting, List.of())).toList());
        // Keep the ordinary first comparisons and replace later marginal
        // trials with checked repair prefixes. There is no extra work budget.
        localTrials.addAll(Math.min(2, localTrials.size()), repairProbes.pairs());
        // Reserve the later part of the same local shortlist for larger or
        // single exact repair proofs after the established comparisons.
        int recoveryAt = Math.min(2, localTrials.size());
        if (!repairProbes.pairs().isEmpty()) {
            int jointAt = Math.min(10, localTrials.size());
            localTrials.addAll(jointAt, repairProbes.extended());
            // A single tool probe cannot prove a joint crew. Preserve the
            // grouped service comparisons before replacing single-item peers.
            recoveryAt = jointAt;
            for (var probe : repairProbes.extended()) {
                if (probe.servicePrefix().size() <= 1) break;
                recoveryAt++;
            }
        }
        localTrials.addAll(recoveryAt, repairProbes.recovery());
        if (localTrials.size() > settings.size()) limited = true;
        localTrials.stream().limit(settings.size()).forEach(trials::add);
        for (var purchase : purchases) {
            trials.add(new Trial(p.requests, purchase));
            if (!essential.equals(p.requests)) trials.add(new Trial(essential, purchase));
        }
        if (trials.size() > MAX_TRIALS) limited = true;
        return trials.stream().limit(MAX_TRIALS).toList();
    }

    private record RepairProbes(List<Trial> pairs, List<Trial> extended, List<Trial> recovery) { }
    private record ServiceRecipe(String recipe, Optional<EquipmentTimeline.ServiceTerms> terms, Map<String, Integer> inputs,
            Map<String, Long> fuels, long heat, long firstOutput, long duration, long labour, Map<String, Long> workers,
            ProductionChainAllocation.ProcessStock workplace, Set<String> sourceConstraints, long cost, boolean repair) { }
    private record ServiceFamily(Set<ServiceRecipe> recipes, Map<String, ProductionServiceDemand.Contribution> contributions,
            long limit, long deadline, long availableAt, boolean localOnly) { }

    /** Exact repair targets with the same material path and productive role
     * share a bounded family probe. Distinct manufacture/repair paths remain
     * open even if an earlier material family owns many target IDs. */
    private static RepairProbes diverseServiceTrials(ProductionPortfolioChoice.Alternative alternative, List<Request> roots, List<Request> essential,
            Set<List<Request>> settings, Optional<List<Request>> guided) {
        var basis = alternative.production().basis;
        var products = new HashSet<String>();
        alternative.serviceDemands().forEach(demand -> products.addAll(demand.optionLimits().keySet()));
        var dates = BatchProductionSchedule.directlyProvisionedDates(basis, products);
        var recipes = new HashMap<String, Set<ServiceRecipe>>();
        var stations = new HashMap<String, Set<String>>();
        // A tool already participating in another source's finite work has
        // a different opportunity cost from an otherwise similar spare.
        var sourceConstraints = new HashMap<String, Set<String>>();
        for (var process : basis.processes()) process.finite().flatMap(FiniteProductionCapacity::equipment)
                .filter(use -> !use.service()).ifPresent(use -> use.items().forEach(item ->
                        sourceConstraints.computeIfAbsent(item.id(), ignored -> new TreeSet<>()).add(process.id())));
        for (var process : basis.processes()) if (products.contains(process.product())) {
            var use = process.finite().flatMap(FiniteProductionCapacity::equipment).filter(EquipmentTimeline.Use::service);
            var terms = use.flatMap(EquipmentTimeline.Use::serviceTerms);
            // Unknown equivalence leaves the exact option distinct. Explicit
            // terms allow compatible warehouse spares to share finite probes.
            String recipe = terms.map(EquipmentTimeline.ServiceTerms::recipe).orElse(process.id());
            var constraints = use.map(value -> sourceConstraints.getOrDefault(value.items().getFirst().id(), Set.of())).orElse(Set.of());
            var workplace = basis.local().get(process.id());
            long cost = basis.costing().map(value -> value.expenses().getOrDefault(process.id(), 0L)).orElse(0L);
            recipes.computeIfAbsent(process.product(), ignored -> new HashSet<>()).add(new ServiceRecipe(recipe, terms, process.inputs(),
                    process.fuels(), process.burnTicksPerBatch(), process.firstOutputDelayTicks(), process.operationTicks(), process.labourTicksPerOperation(),
                    process.labourCapacity(), workplace, Set.copyOf(constraints), cost, use.isPresent()));
            if (workplace != null) stations.computeIfAbsent(process.product(), ignored -> new HashSet<>()).add(workplace.scope());
        }
        var deadlines = new HashMap<String, Long>();
        for (var root : roots) deadlines.merge(root.item(), root.deadline(), Math::min);
        var alternatives = new LinkedHashMap<ProductionServiceDemand, List<List<String>>>();
        var repairFamilies = new HashMap<ProductionServiceDemand, List<List<String>>>();
        for (var demand : alternative.serviceDemands()) {
            var ranked = Comparator.<String>comparingLong(option -> dates.getOrDefault(option, Long.MAX_VALUE))
                    .thenComparing(Comparator.comparingLong((String option) -> minimumContribution(demand, option, ProductionServiceDemand.Minimum.CONTINUITY)).reversed())
                    .thenComparing(Comparator.naturalOrder());
            var families = new LinkedHashMap<ServiceFamily, List<String>>();
            demand.optionLimits().keySet().stream().filter(recipes::containsKey).sorted(ranked).forEach(option -> {
                var contributions = new TreeMap<String, ProductionServiceDemand.Contribution>();
                for (var metric : demand.metrics()) {
                    var contribution = metric.contributions().get(option);
                    if (contribution != null) contributions.put(metric.key(), contribution);
                }
                var family = new ServiceFamily(Set.copyOf(recipes.get(option)), Map.copyOf(contributions), demand.optionLimits().get(option),
                        deadlines.getOrDefault(option, Long.MAX_VALUE), dates.getOrDefault(option, Long.MAX_VALUE), demand.localOnlyOptions().contains(option));
                families.computeIfAbsent(family, ignored -> new ArrayList<>()).add(option);
            });
            // Keep a bounded prefix of distinct service options in each family.
            // One exact repair can restore only one target; two jointly feasible
            // repairs may open two concurrent positions for the same material.
            repairFamilies.put(demand, families.entrySet().stream()
                    .filter(entry -> entry.getKey().recipes().stream().allMatch(ServiceRecipe::repair))
                    .map(entry -> entry.getValue().stream().limit(4).toList()).toList());
            alternatives.put(demand, families.entrySet().stream().map(entry -> {
                int limit = entry.getKey().recipes().stream().allMatch(ServiceRecipe::repair) ? 2 : 1;
                return entry.getValue().stream().limit(limit).toList();
            }).toList());
        }
        // A narrowly provisionable service may still lose its trial to a
        // second large interchangeable group competing for the same station.
        // Compare bounded joint prefixes for the largest group and each real
        // competing service on the original economic basis.
        var anchor = alternatives.entrySet().stream().filter(entry -> !entry.getValue().isEmpty())
                .max(Comparator.comparingInt(entry -> entry.getKey().optionLimits().size())).orElse(null);
        List<Trial> repairProbes = List.of();
        var extended = new ArrayList<Trial>();
        if (anchor != null) {
            var demand = anchor.getKey();
            if (demand.metrics().stream().anyMatch(metric -> metric.minimum() == ProductionServiceDemand.Minimum.AVAILABILITY
                    && metric.maximum() >= 2)) {
                // Individually provisionable repairs can still contend for
                // one stock or station. Require the pair only in this private
                // candidate so the joint schedule must prove both targets.
                repairProbes = anchor.getValue().stream().filter(family -> family.size() == 2
                        && family.stream().allMatch(option -> recipes.get(option).stream().allMatch(ServiceRecipe::repair)
                                && dates.containsKey(option) && minimumContribution(demand, option, ProductionServiceDemand.Minimum.AVAILABILITY) > 0))
                        .limit(2).map(options -> new Trial(repairProbeRoots(roots, demand, options, recipes), List.of(),
                                Map.of(options.get(0), 1L, options.get(1), 1L))).toList();
            }
            if (!repairProbes.isEmpty()) {
                long missing = demand.metrics().stream().filter(metric -> metric.minimum() == ProductionServiceDemand.Minimum.AVAILABILITY)
                        .mapToLong(ProductionServiceDemand.Metric::maximum).max().orElse(0);
                for (int count : new int[]{3, 4, 1}) {
                    if (count > missing || extended.size() >= 6) continue;
                    for (var family : repairFamilies.get(demand)) {
                        if (family.size() < count) continue;
                        var targets = family.subList(0, count);
                        if (!targets.stream().allMatch(option -> dates.containsKey(option)
                                && minimumContribution(demand, option, ProductionServiceDemand.Minimum.AVAILABILITY) > 0)) continue;
                        var forced = new TreeMap<String, Long>();
                        targets.forEach(option -> forced.put(option, 1L));
                        extended.add(new Trial(repairProbeRoots(roots, demand, targets, recipes), List.of(), forced));
                        if (extended.size() >= 6) break;
                    }
                }
            }
            var option = anchor.getValue().getFirst();
            // Reuse a checked quantity hint with the ranked material family.
            // The original service targets and hard food prefix still govern
            // the joint evaluation; only this probe's request bounds change.
            if (settings.size() < 16)
                guided.ifPresent(base -> settings.add(serviceSubstitution(base, anchor.getKey(), option)));
            var narrowed = serviceSubstitution(essential, anchor.getKey(), option);
            for (var competitor : alternatives.entrySet()) {
                if (settings.size() >= 16) break;
                if (competitor.getKey().equals(anchor.getKey()) || competitor.getValue().isEmpty()) continue;
                var other = competitor.getValue().getFirst();
                if (Collections.disjoint(stations.getOrDefault(option.getFirst(), Set.of()), stations.getOrDefault(other.getFirst(), Set.of()))) continue;
                settings.add(serviceSubstitution(narrowed, competitor.getKey(), other));
            }
        }
        // A service with many exact options cannot crowd out other demands.
        // Each round compares another physical family on the unchanged basis.
        int rounds = alternatives.values().stream().mapToInt(List::size).max().orElse(0);
        for (int round = 0; round < rounds && settings.size() < 16; round++) for (var entry : alternatives.entrySet()) {
            if (settings.size() >= 16) break;
            if (round < entry.getValue().size()) settings.add(serviceSubstitution(roots, entry.getKey(), entry.getValue().get(round)));
        }
        return new RepairProbes(repairProbes, List.copyOf(extended), recoveryTrials(roots, alternatives, deadlines));
    }

    /** Check the exact repair prefix alongside manufacture alternatives.
     * Other exact repair targets stay bounded by the selected family probe. */
    /** Each private prefix replaces one unit of an existing service root.
     * It does not extend the deadline on the residual consumer or trade goals. */
    private static List<Trial> recoveryTrials(List<Request> roots,
            Map<ProductionServiceDemand, List<List<String>>> families, Map<String, Long> deadlines) {
        var trials = new LinkedHashSet<Trial>();
        for (var entry : families.entrySet()) {
            var window = entry.getKey().recovery().filter(w -> w.gap().isPresent());
            if (window.isEmpty()) continue;
            long horizon = window.get().horizon();
            for (var family : entry.getValue()) {
                String item = family.getFirst();
                if (deadlines.getOrDefault(item, Long.MAX_VALUE) >= horizon || !window.get().targets().containsKey(item)) continue;
                trials.add(new Trial(roots, List.of(), Map.of(item, 1L), Map.of(item, horizon)));
                if (trials.size() == 4) return List.copyOf(trials);
            }
        }
        return List.copyOf(trials);
    }

    private static List<Request> repairProbeRoots(List<Request> roots, ProductionServiceDemand demand,
            List<String> targets, Map<String, Set<ServiceRecipe>> recipes) {
        var options = new ArrayList<>(targets);
        demand.optionLimits().keySet().stream()
                .filter(option -> recipes.getOrDefault(option, Set.of()).stream().anyMatch(recipe -> !recipe.repair()))
                .sorted().forEach(options::add);
        return serviceSubstitution(roots, demand, options);
    }

    private static long minimumContribution(ProductionServiceDemand demand, String option, ProductionServiceDemand.Minimum minimum) {
        return demand.metrics().stream().filter(metric -> metric.minimum() == minimum)
                .map(metric -> metric.contributions().get(option)).filter(Objects::nonNull)
                .mapToLong(ProductionServiceDemand.Contribution::unitsPerItem).sum();
    }

    private static List<Request> serviceSubstitution(List<Request> roots, ProductionServiceDemand demand, String option) {
        return serviceSubstitution(roots, demand, List.of(option));
    }

    private static List<Request> serviceSubstitution(List<Request> roots, ProductionServiceDemand demand, List<String> options) {
        var caps = new HashMap<String, Long>();
        for (String option : options) {
            long count = demand.metrics().stream().filter(metric -> metric.contributions().containsKey(option))
                    .mapToLong(metric -> Math.ceilDiv(metric.maximum(), metric.contributions().get(option).unitsPerItem())).max().orElse(0);
            caps.put(option, Math.min(count, demand.optionLimits().get(option)));
        }
        return roots.stream().map(root -> demand.optionLimits().containsKey(root.item())
                ? capped(root, caps.getOrDefault(root.item(), 0L)) : root).toList();
    }

    private record RankedLot(ProductionPurchaseOptions.Lot lot, double unitCost, long useful) {}

    private List<List<ProductionPurchaseOptions.Choice>> purchaseChoices(
            PortfolioProblem problem, Map<String, Long> wanted) {
        long horizon =
                Math.max(
                        problem.requests.stream().mapToLong(Request::deadline).max().orElse(0),
                        problem.accepted.stream().mapToLong(Goal::deadline).max().orElse(0));
        var ranked = new ArrayList<RankedLot>();
        for (var lot : problem.purchaseOptions.lots()) {
            var offer = lot.offer();
            long missing =
                    Math.max(
                            0,
                            wanted.getOrDefault(offer.item(), 0L)
                                    - problem.basis.stock().getOrDefault(offer.item(), 0L));
            if (missing == 0 || offer.deliveryTicks() > horizon) continue;
            long useful = Math.min(missing, offer.quantity());
            double cost = Double.POSITIVE_INFINITY;
            for (int tariff = 0; tariff < offer.transport().options().size(); tariff++) {
                long maximum =
                        lot.exactQuantity()
                                ? offer.quantity()
                                : Math.min(
                                        useful, offer.transport().options().get(tariff).capacity());
                if (maximum < 1 || maximum > offer.transport().options().get(tariff).capacity())
                    continue;
                var smallest =
                        new ProductionPurchaseOptions.Choice(
                                lot, lot.exactQuantity() ? maximum : 1, tariff);
                if (smallest.cash() > problem.purchaseOptions.cashLimit()) continue;
                var estimate = new ProductionPurchaseOptions.Choice(lot, maximum, tariff);
                cost = Math.min(cost, (double) estimate.economic() / Math.min(useful, maximum));
            }
            if (Double.isFinite(cost)) ranked.add(new RankedLot(lot, cost, useful));
        }
        ranked.sort(
                Comparator.comparingDouble(RankedLot::unitCost)
                        .thenComparingLong(l -> l.lot().offer().deliveryTicks())
                        .thenComparing(Comparator.comparingLong(RankedLot::useful).reversed())
                        .thenComparing(l -> l.lot().offer().id()));
        // First cover distinct needed commodities. Repeated equivalent offers cannot
        // consume the entire finite shortlist while another prerequisite is absent.
        var selected = new LinkedHashSet<RankedLot>();
        var covered = new TreeMap<String, Long>();
        for (var candidate : ranked)
            if (!covered.containsKey(candidate.lot().offer().item()) && selected.size() < 16) {
                selected.add(candidate);
                covered.put(candidate.lot().offer().item(), candidate.useful());
            }
        for (var candidate : ranked) {
            var item = candidate.lot().offer().item();
            long missing =
                    Math.max(
                            0,
                            wanted.getOrDefault(item, 0L)
                                    - problem.basis.stock().getOrDefault(item, 0L));
            if (selected.size() < 16
                    && covered.getOrDefault(item, 0L) < missing
                    && selected.add(candidate))
                covered.merge(item, candidate.useful(), Math::addExact);
        }
        var full = new ArrayList<ProductionPurchaseOptions.Choice>();
        var units = new ArrayList<ProductionPurchaseOptions.Choice>();
        for (var candidate : selected) {
            ProductionPurchaseOptions.Choice best = null;
            ProductionPurchaseOptions.Choice unit = null;
            var lot = candidate.lot();
            var offer = lot.offer();
            for (int tariff = 0; tariff < offer.transport().options().size(); tariff++) {
                var option = offer.transport().options().get(tariff);
                long maximum =
                        lot.exactQuantity()
                                ? offer.quantity()
                                : Math.min(candidate.useful(), option.capacity());
                if (maximum > option.capacity()) continue;
                long quantity;
                if (lot.exactQuantity()) {
                    var exact = new ProductionPurchaseOptions.Choice(lot, maximum, tariff);
                    quantity = exact.cash() <= problem.purchaseOptions.cashLimit() ? maximum : 0;
                } else {
                    // Reuse the tariff owner's bounded funding calculation, including
                    // non-monotone rounded invoices, instead of assuming binary monotonicity.
                    quantity =
                            new LotTransportCost(List.of(option))
                                    .funded(
                                            0,
                                            new LotTransportCost.Cost(0, 0),
                                            maximum,
                                            offer.cashPerItem(),
                                            problem.purchaseOptions.cashLimit())
                                    .map(LotTransportCost.Purchase::added)
                                    .orElse(0L);
                }
                if (quantity == 0) continue;
                var choice = new ProductionPurchaseOptions.Choice(lot, quantity, tariff);
                if (best == null
                        || quantity > best.quantity()
                        || quantity == best.quantity() && choice.economic() < best.economic())
                    best = choice;
                var one =
                        new ProductionPurchaseOptions.Choice(
                                lot, lot.exactQuantity() ? quantity : 1, tariff);
                if (unit == null || one.economic() < unit.economic()) unit = one;
            }
            if (best != null) full.add(best);
            if (unit != null) units.add(unit);
        }
        var result = new ArrayList<List<ProductionPurchaseOptions.Choice>>();
        addBundle(problem.purchaseOptions, full, result);
        addBundle(problem.purchaseOptions, units, result);
        full.forEach(c -> result.add(List.of(c)));
        units.forEach(c -> result.add(List.of(c)));
        return result.stream().distinct().toList();
    }

    private static void addBundle(
            ProductionPurchaseOptions options,
            List<ProductionPurchaseOptions.Choice> choices,
            List<List<ProductionPurchaseOptions.Choice>> result) {
        var bundle = new ArrayList<ProductionPurchaseOptions.Choice>();
        for (var choice : choices) {
            var proposed = new ArrayList<>(bundle);
            proposed.add(choice);
            try {
                options.validate(proposed);
                bundle = proposed;
            } catch (IllegalArgumentException incompatible) {
                // Shared cash/preparation are physical conditions, not a search status.
            }
        }
        if (!bundle.isEmpty()) result.add(List.copyOf(bundle));
    }

    private static void expand(Basis b, Map<String, Long> wanted, Set<String> visiting, int depth) {
        if (depth >= 16) return;
        for (var item : new ArrayList<>(wanted.keySet())) {
            if (!visiting.add(item)) continue;
            for (var process : b.processes())
                if (process.product().equals(item)) {
                    long batches =
                            Math.min(
                                    process.maximumBatches(),
                                    Math.ceilDiv(wanted.get(item), process.outputPerBatch()));
                    for (var input : process.inputs().entrySet())
                        wanted.merge(input.getKey(), batches * input.getValue(), Math::max);
                    for (var fuel : process.fuels().entrySet())
                        wanted.merge(
                                fuel.getKey(),
                                Math.ceilDiv(
                                        batches * process.burnTicksPerBatch(), fuel.getValue()),
                                Math::max);
                }
        }
        if (wanted.keySet().stream().anyMatch(item -> !visiting.contains(item)))
            expand(b, wanted, visiting, depth + 1);
    }

    /** Two retained batch cursors. Every checked early witness is visible before
     * the residual search finishes, through the same owner-admitted comparison. */
    private final class PlanCalculation {
        private final ProductionPortfolioChoice.Alternative alternative;
        private final Trial trial;
        private final PortfolioProblem p;
        private final Basis physical;
        private final List<Request> requests;
        private final List<Goal> hard;
        private final Map<String, Long> timely, first = new TreeMap<>();
        private final Map<String, Long> probedServices = new TreeMap<>();
        private BatchProductionPlanning.Search search;
        private BatchProductionPlanning.JointResult prefix;
        private ProductionPortfolioChoice.Evaluation candidate;
        private boolean late, calculationLimited;

        PlanCalculation(ProductionPortfolioChoice.Alternative a, Trial trial) {
            alternative = a;
            this.trial = trial;
            p = a.production();
        var basis = p.basis;
        var bought = new TreeMap<>(basis.purchases());
        ProductionPurchaseOptions.arrivals(trial.purchases())
                .forEach(
                        (item, lots) -> {
                            var all = new ArrayList<>(bought.getOrDefault(item, List.of()));
                            all.addAll(lots);
                            bought.put(item, List.copyOf(all));
                        });
        physical =
                new Basis(
                        basis.processes(),
                        basis.stock(),
                        basis.used(),
                        basis.labour(),
                        basis.heat(),
                        basis.prices(),
                        basis.local(),
                        basis.absences(),
                        basis.costing(),
                        bought,
                        basis.serviceCaps(),
                        basis.labourCalendar(), basis.haul());
        requests = new ArrayList<>(trial.requests());
        if (requests.isEmpty())
            requests.add(
                    new Request(
                            basis.stock().keySet().stream().sorted().findFirst().orElseThrow(),
                            0,
                            0,
                            Set.of(),
                            0));
        var early = new ArrayList<Request>();
        for (var request : requests) {
            var target = a.earlyServices().get(request.item());
            if (target == null) continue;
            long count =
                    Math.min(
                            request.maximum(),
                            Math.max(
                                    0,
                                    target.quantity()
                                            - a.earlyCredits().getOrDefault(request.item(), 0L)
                                            - p.fixedConsumer.getOrDefault(request.item(), 0L)));
            if (count > 0)
                early.add(
                        new Request(
                                request.item(),
                                count,
                                Math.min(request.deadline(), target.withinTicks()),
                                request.allowed(),
                                request.priority()));
        }
            hard = new ArrayList<>(p.accepted);
            timely = new TreeMap<>(p.fixedConsumer);
            if (early.isEmpty()) startLate();
            else search = search(early);
        }

        /** Retained production is owed by the end of the horizon, not by the
         * date of the first meal. It joins the later cut, after the early
         * essentials are protected; an early witness has not checked it. */
        private boolean owesProduction() { return !late && !p.productionMinima.isEmpty(); }

        private BatchProductionPlanning.Search search(List<Request> roots) {
            var next = new BatchProductionPlanning.Search(new BatchProductionPlanning.Query(
                    physical, hard, goals(roots, late, alternative), roots.stream().map(Request::priority).toList(),
                    p.arrivals, p.reservations, false, owesProduction() ? List.of() : p.productionMinima, late ? query.focus() : null, late ? steps(roots) : List.of()), workLimit,
                    (left, right) -> ProductionPortfolioChoice.compare(evaluation(left, !late), evaluation(right, !late)));
            if (cursor == 0 && evaluated.isEmpty()) next.resume(ProductionPlanningContinuation.previous(late));
            return next;
        }

        private List<ReserveSteps.Step> steps(List<Request> roots) {
            var credited = new TreeMap<>(alternative.serviceCredits());
            first.forEach((item, n) -> credited.merge(item, n, Math::addExact));
            probedServices.forEach((item, n) -> credited.merge(item, n, Math::addExact));
            return alternative.reserves().steps(roots, credited, physical.stock(), physical.prices());
        }

        private void startLate() {
            late = true;
            // Early essential coverage is already protected by hard goals.
            // These additional goals belong only to this hypothetical trial.
            for (var request : requests) {
                long n = Math.max(0, Math.min(trial.servicePrefix().getOrDefault(request.item(), 0L), request.maximum())
                        - first.getOrDefault(request.item(), 0L));
                if (n == 0) continue;
                probedServices.put(request.item(), n);
                long due = trial.recoveryDates().getOrDefault(request.item(), request.deadline());
                hard.add(new Goal(request.item(), n, due, request.allowed(), false, List.of(), Purpose.EQUIPMENT_SERVICE));
            }
            search = search(requests.stream().map(r -> new Request(r.item(),
                    r.maximum() - first.getOrDefault(r.item(), 0L) - probedServices.getOrDefault(r.item(), 0L), r.deadline(),
                    r.allowed(), r.priority())).toList());
        }

        boolean advance() {
            for (int local = 0; local < 8; local++) {
                var previous = candidate;
                boolean wasLate = late;
                boolean finished = step();
                if (finished || late != wasLate) return finished;
                // Hand off useful changes immediately; batch only control steps and
                // non-improving inquiries. Early and late keep separate original budgets.
                if (candidate != null && (previous == null
                        || ProductionPortfolioChoice.compare(candidate, previous) > 0)) return false;
            }
            return false;
        }

        private boolean step() {
            try {
                boolean finished = search.advance();
                if (finished && cursor == 0 && evaluated.isEmpty()) {
                    fullDemand = search.review();
                    var early = late ? (tail == null ? null : tail.early()) : search.tail();
                    var residual = late ? search.tail() : null;
                    tail = early == null && residual == null ? null
                            : new ProductionPlanningContinuation.Phases(early, residual);
                }
                var checked = finished ? Optional.of(search.result()) : search.improvement();
                if (!owesProduction()) checked.ifPresent(value -> candidate = evaluation(value, !late));
                if (!finished) return false;
                var found = search.result();
                calculationLimited |= found.outcome().status() == ProductionSearchStatus.WORK_LIMIT;
                if (late) return true;
                prefix = found;
                first.putAll(found.quantities());
                for (var request : requests) {
                    long n = first.getOrDefault(request.item(), 0L);
                    if (n == 0) continue;
                    var early = alternative.earlyServices().get(request.item());
                    long date = Math.min(request.deadline(), early.withinTicks());
                    hard.add(new Goal(request.item(), n, date, request.allowed(), false));
                    timely.merge(request.item(), n, Math::addExact);
                }
                startLate();
                return false;
            } catch (ProductionPlanningIncomplete failure) {
                if (!late || prefix == null || !p.productionMinima.isEmpty()) throw failure;
                calculationLimited |= failure.reason() == ProductionPlanningIncomplete.Reason.WORK_LIMIT;
                candidate = evaluation(prefix, true);
                return true;
            }
        }

        private ProductionPortfolioChoice.Evaluation evaluation(
                BatchProductionPlanning.JointResult found, boolean earlyOnly) {
            var quantities = new TreeMap<>(found.quantities());
            var near = new TreeMap<>(timely);
            if (earlyOnly) {
                near = new TreeMap<>(p.fixedConsumer);
                for (var e : found.quantities().entrySet()) near.merge(e.getKey(), e.getValue(), Math::addExact);
            } else {
                first.forEach((item, n) -> quantities.merge(item, n, Math::addExact));
                // The late result has verified every hard goal. Its optional
                // quantities exclude this prefix, so credit each proved service once.
                probedServices.forEach((item, n) -> quantities.merge(item, n, Math::addExact));
            }
            boolean full = p.requests.stream().allMatch(r -> quantities.getOrDefault(r.item(), 0L) >= r.maximum());
            var outcome = calculationLimited ? found.outcome().withStatus(ProductionSearchStatus.WORK_LIMIT) : found.outcome();
            var selected = p.selection(outcome.withCoverage(full), quantities, found.query(), trial.purchases()).withNearTerm(near);
            return value(alternative, assign(alternative, selected));
        }
    }

    private static List<Goal> goals(List<Request> requests, boolean late, ProductionPortfolioChoice.Alternative alternative) {
        var services = new HashSet<String>();
        alternative.serviceDemands().forEach(demand -> services.addAll(demand.optionLimits().keySet()));
        return requests.stream().map(r -> new Goal(r.item(), r.maximum(), r.deadline(), r.allowed(), false, List.of(),
                !late ? Purpose.PROTECTED : services.contains(r.item()) ? Purpose.EQUIPMENT_SERVICE : Purpose.OUTPUT)).toList();
    }

    private JointSelection assign(
            ProductionPortfolioChoice.Alternative a, JointSelection selected) {
        var free = new TreeMap<>(selected.quantities());
        selected.nearTerm().forEach((item, n) -> free.merge(item, -n, Long::sum));
        var assigned = new TreeMap<String, Map<String, Long>>();
        for (var demand : a.serviceDemands()) {
            var use = new TreeMap<String, Long>();
            for (var option : new TreeMap<>(demand.optionLimits()).entrySet()) {
                long n = Math.min(option.getValue(), free.getOrDefault(option.getKey(), 0L));
                if (demand.localOnlyOptions().contains(option.getKey())) {
                    long imported =
                            selected.purchases().stream()
                                    .filter(c -> c.lot().offer().item().equals(option.getKey()))
                                    .mapToLong(ProductionPurchaseOptions.Choice::quantity)
                                    .sum();
                    n = Math.min(n, Math.max(0, free.getOrDefault(option.getKey(), 0L) - imported));
                }
                use.put(option.getKey(), n);
                if (n > 0) free.merge(option.getKey(), -n, Long::sum);
            }
            assigned.put(demand.key(), use);
        }
        return selected.withServiceAssignments(assigned);
    }

    private ProductionPortfolioChoice.Evaluation value(
            ProductionPortfolioChoice.Alternative a, JointSelection selected) {
        long service = a.service(selected, query.values()),
                cost = selected.next().expenditure().orElseThrow().total(),
                expense = a.useExpense(selected);
        long
                cash =
                        selected.purchases().stream()
                                .mapToLong(ProductionPurchaseOptions.Choice::cash)
                                .sum(),
                economic =
                        selected.purchases().stream()
                                .mapToLong(ProductionPurchaseOptions.Choice::economic)
                                .sum();
        long score =
                Math.subtractExact(
                        Math.subtractExact(
                                Math.subtractExact(Math.addExact(service, a.cash()), cost),
                                expense),
                        economic);
        return new ProductionPortfolioChoice.Evaluation(
                selected,
                service,
                a.cash() - cash,
                cost,
                expense,
                economic - cash,
                score,
                a.capabilityService(selected),
                a.continuityService(selected),
                materials(selected),
                a.essentialServices(),
                a.essentialCoverage(selected.quantities()),
                a.earlyCoverage(selected),
                a.reserveService(selected.quantities()));
    }

    private Map<String, ProductionPortfolioChoice.MaterialBalance> materials(
            JointSelection selected) {
        var witness = selected.next().materialWitness();
        if (witness.isEmpty()) return Map.of();
        var owned = new TreeMap<String, Long>();
        var purchased = new TreeMap<String, Long>();
        var produced = new TreeMap<String, Long>();
        var used = new TreeMap<String, Long>();
        var consumer = new TreeMap<String, Long>();
        for (var s : witness.orElseThrow().supplies())
            (s.origin() == ProductionMaterialWitness.Origin.PRODUCTION
                            ? produced
                            : s.origin() == ProductionMaterialWitness.Origin.PURCHASE
                                    ? purchased
                                    : owned)
                    .merge(s.item(), s.capturedQuantity(), Math::addExact);
        for (var n : witness.orElseThrow().requirements())
            (n.use() == ProductionMaterialWitness.Use.CONSUMER ? consumer : used)
                    .merge(n.item(), n.quantity(), Math::addExact);
        var items = new TreeSet<String>();
        items.addAll(owned.keySet());
        items.addAll(purchased.keySet());
        items.addAll(produced.keySet());
        var result = new TreeMap<String, ProductionPortfolioChoice.MaterialBalance>();
        for (var item : items) {
            long o = owned.getOrDefault(item, 0L),
                    b = purchased.getOrDefault(item, 0L),
                    p = produced.getOrDefault(item, 0L),
                    u = used.getOrDefault(item, 0L),
                    c = consumer.getOrDefault(item, 0L);
            result.put(
                    item,
                    new ProductionPortfolioChoice.MaterialBalance(
                            o, b, p, u, c, o + b + p - u - c));
        }
        return result;
    }
}
