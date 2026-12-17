package io.farfrontier.palemirror.frontier.v3.model.supply;

import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;

import java.util.*;

/** Finite local comparisons on captured prices and commitments. No optimality proof is required. */
final class BatchPortfolioPlanning
        implements ProductionPlanningContinuation.Calculation<ProductionPortfolioChoice.Result> {
    private static final int MAX_TRIALS = 32;

    private record Trial(
            List<Request> requests, List<ProductionPurchaseOptions.Choice> purchases) {}

    private final ProductionPortfolioChoice.Query query;
    private final List<ProductionPortfolioChoice.Evaluation> evaluated = new ArrayList<>();
    private ProductionPortfolioChoice.Result result;
    private final String id = UUID.randomUUID().toString();
    private List<Trial> trials;
    private int cursor;
    private ProductionPortfolioChoice.Evaluation best;
    private boolean limited;

    BatchPortfolioPlanning(ProductionPortfolioChoice.Query query) {
        this.query = query;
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
        if (query.alternatives().size() != 1 || best == null || !best.feasible())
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
            trials = trials(a);
            cursor = 0;
        }
        if (cursor < trials.size()) {
            try {
                var candidate = plan(a, trials.get(cursor));
                limited |=
                        candidate.allocation().next().searchStatus()
                                == ProductionSearchStatus.WORK_LIMIT;
                if (ProductionPortfolioChoice.compare(candidate, best) > 0 || !best.feasible())
                    best = candidate;
            } catch (ProductionPlanningIncomplete unavailable) {
                /* A checked local refusal is not a proof of global impossibility. */
            }
            cursor++;
            if (cursor < trials.size()) return false;
        }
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
                        !feasible
                                ? ProductionPortfolioChoice.Assessment.NO_WITNESS
                                : limited
                                        ? ProductionPortfolioChoice.Assessment.WORK_LIMIT
                                        : ProductionPortfolioChoice.Assessment.CHECKED_OPTIONS,
                        id);
        return true;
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

    private List<Trial> trials(ProductionPortfolioChoice.Alternative a) {
        var p = a.production();
        var settings = new ArrayList<List<Request>>();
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
                                                                a.essentialServices()
                                                                                .getOrDefault(
                                                                                        r.item(),
                                                                                        r.maximum())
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
                long cap = 0;
                for (var metric : demand.metrics()) {
                    var contribution = metric.contributions().get(option);
                    if (contribution != null)
                        cap =
                                Math.max(
                                        cap,
                                        Math.ceilDiv(
                                                metric.maximum(), contribution.unitsPerItem()));
                }
                final long count = Math.min(cap, demand.optionLimits().get(option));
                settings.add(
                        essential.stream()
                                .map(
                                        r ->
                                                demand.optionLimits().containsKey(r.item())
                                                        ? new Request(
                                                                r.item(),
                                                                r.item().equals(option)
                                                                        ? Math.min(
                                                                                r.maximum(), count)
                                                                        : 0,
                                                                r.deadline(),
                                                                r.allowed(),
                                                                r.priority())
                                                        : r)
                                .toList());
                if (settings.size() >= 16) break;
            }
        var purchases = new ArrayList<List<ProductionPurchaseOptions.Choice>>();
        purchases.add(List.of());
        var unitBundle = new ArrayList<ProductionPurchaseOptions.Choice>();
        var bundle = new ArrayList<ProductionPurchaseOptions.Choice>();
        var wanted = new TreeMap<String, Long>();
        p.accepted.forEach(g -> wanted.merge(g.item(), g.quantity(), Math::addExact));
        p.requests.forEach(r -> wanted.merge(r.item(), r.maximum(), Math::addExact));
        expand(p.basis, wanted, new HashSet<>(), 0);
        for (var lot :
                p.purchaseOptions.lots().stream()
                        .sorted(Comparator.comparing(l -> l.offer().id()))
                        .limit(16)
                        .toList()) {
            var offer = lot.offer();
            long needed =
                    Math.min(
                            offer.quantity(),
                            Math.max(
                                    1,
                                    wanted.getOrDefault(offer.item(), 1L)
                                            - p.basis.stock().getOrDefault(offer.item(), 0L)));
            for (int tariff = 0; tariff < offer.transport().options().size(); tariff++) {
                long high =
                        lot.exactQuantity()
                                ? offer.quantity()
                                : Math.min(
                                        needed, offer.transport().options().get(tariff).capacity());
                if (high < 1 || high > offer.transport().options().get(tariff).capacity()) continue;
                long n = high;
                boolean fullFits = true;
                try {
                    p.purchaseOptions.validate(
                            List.of(new ProductionPurchaseOptions.Choice(lot, n, tariff)));
                } catch (IllegalArgumentException noCash) {
                    fullFits = false;
                }
                if (!lot.exactQuantity() && !fullFits) {
                    long low = 0;
                    while (low < n) {
                        long mid = low + Math.ceilDiv(n - low, 2);
                        try {
                            p.purchaseOptions.validate(
                                    List.of(
                                            new ProductionPurchaseOptions.Choice(
                                                    lot, mid, tariff)));
                            low = mid;
                        } catch (IllegalArgumentException noCash) {
                            n = mid - 1;
                        }
                    }
                    n = low;
                }
                if (n == 0) continue;
                var choice = new ProductionPurchaseOptions.Choice(lot, n, tariff);
                try {
                    p.purchaseOptions.validate(List.of(choice));
                } catch (IllegalArgumentException invalid) {
                    continue;
                }
                purchases.add(List.of(choice));
                var extended = new ArrayList<>(bundle);
                extended.add(choice);
                try {
                    p.purchaseOptions.validate(extended);
                    bundle = extended;
                    purchases.add(List.copyOf(bundle));
                } catch (IllegalArgumentException invalid) {
                }
                var unit =
                        new ProductionPurchaseOptions.Choice(
                                lot, lot.exactQuantity() ? n : 1, tariff);
                var units = new ArrayList<>(unitBundle);
                units.add(unit);
                try {
                    p.purchaseOptions.validate(units);
                    unitBundle = units;
                    purchases.add(List.copyOf(unitBundle));
                } catch (IllegalArgumentException invalid) {
                }
            }
        }
        var result = new ArrayList<Trial>();
        for (var setting : settings)
            if (result.size() < MAX_TRIALS) result.add(new Trial(setting, List.of()));
        for (var purchase : purchases)
            if (!purchase.isEmpty()) {
                if (result.size() < MAX_TRIALS) result.add(new Trial(p.requests, purchase));
                if (result.size() < MAX_TRIALS && !essential.equals(p.requests))
                    result.add(new Trial(essential, purchase));
            }
        return result;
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

    private ProductionPortfolioChoice.Evaluation plan(
            ProductionPortfolioChoice.Alternative a, Trial trial) {
        var p = a.production();
        var basis = p.basis;
        var bought = new TreeMap<>(basis.purchases());
        ProductionPurchaseOptions.arrivals(trial.purchases())
                .forEach(
                        (item, lots) -> {
                            var all = new ArrayList<>(bought.getOrDefault(item, List.of()));
                            all.addAll(lots);
                            bought.put(item, List.copyOf(all));
                        });
        var physical =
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
                        basis.labourCalendar());
        var requests = new ArrayList<>(trial.requests());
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
        var hard = new ArrayList<>(p.accepted);
        var timely = new TreeMap<>(p.fixedConsumer);
        var first = new TreeMap<String, Long>();
        BatchProductionPlanning.JointResult prefix = null;
        if (!early.isEmpty()) {
            prefix =
                    BatchProductionPlanning.calculate(
                            new BatchProductionPlanning.Query(
                                    physical,
                                    hard,
                                    goals(early),
                                    early.stream().map(Request::priority).toList(),
                                    p.arrivals,
                                    p.reservations,
                                    false,
                                    p.productionMinima),
                            BatchProductionPlanning.WORK_LIMIT);
            first.putAll(prefix.quantities());
            for (var r : early) {
                long n = first.getOrDefault(r.item(), 0L);
                if (n > 0) {
                    hard.add(new Goal(r.item(), n, r.deadline(), r.allowed(), false));
                    timely.merge(r.item(), n, Math::addExact);
                }
            }
        }
        var remaining =
                requests.stream()
                        .map(
                                r ->
                                        new Request(
                                                r.item(),
                                                r.maximum() - first.getOrDefault(r.item(), 0L),
                                                r.deadline(),
                                                r.allowed(),
                                                r.priority()))
                        .toList();
        BatchProductionPlanning.JointResult planned;
        var quantities = new TreeMap<String, Long>();
        try {
            planned =
                    BatchProductionPlanning.calculate(
                            new BatchProductionPlanning.Query(
                                    physical,
                                    hard,
                                    goals(remaining),
                                    remaining.stream().map(Request::priority).toList(),
                                    p.arrivals,
                                    p.reservations,
                                    false,
                                    p.productionMinima),
                            BatchProductionPlanning.WORK_LIMIT);
            quantities.putAll(planned.quantities());
            first.forEach((item, n) -> quantities.merge(item, n, Math::addExact));
        } catch (ProductionPlanningIncomplete incomplete) {
            // Rebuilding hypothetical hard goals may miss a schedule already found.
            // The checked prefix owns its complete witness and conditional purchases.
            if (prefix == null) throw incomplete;
            planned = prefix;
            quantities.putAll(first);
        }
        boolean full =
                p.requests.stream()
                        .allMatch(r -> quantities.getOrDefault(r.item(), 0L) >= r.maximum());
        var selected =
                p.selection(
                                planned.outcome().withCoverage(full),
                                quantities,
                                planned.query(),
                                trial.purchases())
                        .withNearTerm(timely);
        return value(a, assign(a, selected));
    }

    private static List<Goal> goals(List<Request> requests) {
        return requests.stream()
                .map(r -> new Goal(r.item(), r.maximum(), r.deadline(), r.allowed(), false))
                .toList();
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
                a.earlyCoverage(selected));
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
