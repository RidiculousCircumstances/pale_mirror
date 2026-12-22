package io.farfrontier.palemirror.frontier.v3.model.supply;

import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
import java.util.*;

/** Material and clock relaxations of the captured catalogue. They can overcount
 * common lots and cyclic outputs and are never a global-world impossibility proof. */
public final class PortfolioFrameFacts {
    private PortfolioFrameFacts() {}
    public record Limit(String process, long nominal, long input, long heat, long worker,
                        long ideal, long scoped) {}
    public record RootBound(String item, long deadline, long demand, long stock, long optimistic,
                            long scoped, List<Limit> limits, boolean physicalRoutesCaptured, boolean catalogueComplete) {}
    public record Frame(int alternative, int processes, int workers, int localScopes, int hardGoals,
                        int productionMinima, int activeOccupations, List<RootBound> roots, List<Set<String>> conflictComponents) {}
    public static List<Frame> analyze(Object captured) {
        if (!(captured instanceof ProductionPortfolioChoice.Query query)) throw new IllegalArgumentException("expected full portfolio query");
        var frames = new ArrayList<Frame>();
        for (var alternative : query.alternatives()) {
            var p = alternative.production(); var b = p.basis;
            var roots = new ArrayList<RootBound>();
            for (var request : p.requests) {
                roots.add(bound(p, request.item(), request.maximum(), request.deadline(), request.allowed()));
                var early = alternative.earlyServices().get(request.item());
                if (early != null) roots.add(bound(p, request.item(), early.quantity(), Math.min(request.deadline(), early.withinTicks()), request.allowed()));
            }
            frames.add(new Frame(frames.size(), b.processes().size(), b.labour().size(), (int)b.local().values().stream().map(ProcessStock::scope).distinct().count(),
                    p.accepted.size(), p.productionMinima.size(), b.haul().map(haul -> haul.sourceOccupations().size()).orElse(0), roots, components(b)));
        }
        return List.copyOf(frames);
    }

    private record Resource(String type, String identity) {}
    private static List<Set<String>> components(Basis basis) {
        var groups = new ArrayList<Set<String>>();
        var resources = new ArrayList<Set<Resource>>();
        for (var process : basis.processes()) {
            var connected = new HashSet<Resource>();
            connected.add(new Resource("material", process.product()));
            connected.add(new Resource("process", process.id()));
            process.inputs().keySet().forEach(item -> connected.add(new Resource("material", item)));
            process.fuels().keySet().forEach(item -> connected.add(new Resource("material", item)));
            process.labourCapacity().keySet().forEach(worker -> connected.add(new Resource("worker", worker)));
            process.finite().flatMap(FiniteProductionCapacity::equipment).ifPresent(use -> {
                use.items().forEach(item -> connected.add(new Resource("equipment", item.id())));
                use.options().forEach(option -> connected.add(new Resource("material", option.product())));
            });
            var local = basis.local().get(process.id());
            if (local != null) {
                connected.add(new Resource("station", local.scope()));
                local.predecessors().forEach(predecessor -> connected.add(new Resource("process", predecessor)));
                basis.haul().ifPresent(haul -> haul.couriers().keySet().forEach(worker -> connected.add(new Resource("worker", worker))));
            }
            var members = new TreeSet<String>(); members.add(process.id());
            // Every earlier group touching any common resource enters the same
            // component. Shared workers connect otherwise distinct technologies.
            for (int i = groups.size() - 1; i >= 0; i--) if (!Collections.disjoint(connected, resources.get(i))) {
                connected.addAll(resources.remove(i)); members.addAll(groups.remove(i));
            }
            groups.add(members); resources.add(connected);
        }
        return groups.stream().map(Set::copyOf).toList();
    }

    private static RootBound bound(PortfolioProblem p, String item, long demand, long deadline, Set<String> allowed) {
        var b = p.basis;
        var shared = new TreeMap<>(b.stock());
        for (var arrivals : List.of(p.arrivals, b.purchases())) arrivals.forEach((id, lots) -> lots.stream().filter(l -> l.afterTicks() <= deadline)
                .forEach(l -> shared.merge(id, l.quantity(), PortfolioFrameFacts::add)));
        b.haul().ifPresent(haul -> haul.inbound().stream().filter(l -> l.ready() <= deadline).forEach(l -> shared.merge(l.item(), l.quantity(), PortfolioFrameFacts::add)));
        for (var lot : p.purchaseOptions.lots()) if (lot.offer().deliveryTicks() <= deadline)
            shared.merge(lot.offer().item(), lot.offer().quantity(), PortfolioFrameFacts::add);
        long stock = shared.getOrDefault(item, 0L);
        // Overcount all producer output including shared resources and cycles. This
        // makes material/energy ceilings safe for the model even with alternatives.
        for (var process : b.processes()) shared.merge(process.product(), multiply(remaining(b, process, deadline), process.outputPerBatch()), PortfolioFrameFacts::add);
        var global = new TreeMap<>(shared);
        var scopes = new TreeMap<String, ProcessStock>();
        b.local().values().forEach(local -> scopes.put(local.scope(), local));
        scopes.values().forEach(local -> {
            local.inputs().forEach((id, quantity) -> global.merge(id, quantity, PortfolioFrameFacts::add));
            local.fuels().forEach((id, quantity) -> global.merge(id, quantity, PortfolioFrameFacts::add));
        });
        long nominalRoot = stock, scopedRoot = stock;
        var limits = new ArrayList<Limit>();
        for (var process : b.processes()) {
            if (!process.product().equals(item) || !allowed.contains(process.id())) continue;
            long nominal = remaining(b, process, deadline);
            var local = b.local().get(process.id());
            var legal = new TreeMap<>(shared);
            if (local != null) {
                local.inputs().forEach((id, n) -> legal.merge(id, n, PortfolioFrameFacts::add));
                local.fuels().forEach((id, n) -> legal.merge(id, n, PortfolioFrameFacts::add));
            }
            long inputs = inputLimit(process, global), scopedInputs = inputLimit(process, legal);
            long heat = heatLimit(process, global, initialHeat(b, process, local)), scopedHeat = heatLimit(process, legal, initialHeat(b, process, local));
            long labour = nominal;
            // Paid prefixes and dated recovery may have a different work curve.
            // Keep the wider bound unless the plain unpaid operation is captured.
            if (!process.labourCapacity().isEmpty() && process.labourTicksPerOperation() > 0
                    && process.recipesPerOperation() == 1 && b.used().getOrDefault(process.id(), 0L) == 0
                    && process.labourLimits().isEmpty() && process.finite().isEmpty() && p.reservations.getOrDefault(process.id(), 0L) == 0) {
                long available = 0;
                for (var worker : process.labourCapacity().entrySet()) {
                    var calendar = b.haul().isPresent() && local != null ? Optional.<LabourCalendar>empty() : b.labourCalendar();
                    long from = b.haul().map(haul -> Math.max(haul.busyUntil().getOrDefault(worker.getKey(), 0L),
                            Optional.ofNullable(haul.sourceOccupations().get(worker.getKey())).filter(o -> !o.process().equals(process.id()))
                                    .map(LocalHaul.SourceOccupation::availableAt).orElse(0L))).orElse(0L);
                    var absences = new ArrayList<>(b.absences().getOrDefault(worker.getKey(), List.of()));
                    if (from > 0) absences.add(new Absence(0, from));
                    long ticks = LabourCalendar.availableUntil(calendar, LabourCalendar.union(absences), deadline);
                    available = add(available, Math.min(ticks, Math.min(worker.getValue(), b.labour().getOrDefault(worker.getKey(), 0L))));
                }
                labour = process.recipesForLabour(available);
            }
            long ideal = Math.min(nominal, Math.min(inputs, heat));
            long scoped = Math.min(nominal, Math.min(scopedInputs, Math.min(scopedHeat, labour)));
            nominalRoot = add(nominalRoot, multiply(ideal, process.outputPerBatch()));
            scopedRoot = add(scopedRoot, multiply(scoped, process.outputPerBatch()));
            limits.add(new Limit(process.id(), nominal, inputs, heat, labour, ideal, scoped));
        }
        return new RootBound(item, deadline, demand, stock, Math.min(demand, nominalRoot), Math.min(demand, scopedRoot),
                List.copyOf(limits), b.haul().isPresent(), false);
    }
    private static long remaining(Basis b, SupplyPlanner.Process process, long deadline) {
        return Math.max(0, process.recipesAvailableBy(deadline) - b.used().getOrDefault(process.id(), 0L));
    }
    private static long inputLimit(SupplyPlanner.Process process, Map<String, Long> supply) {
        long limit = Long.MAX_VALUE;
        for (var need : process.inputs().entrySet()) limit = Math.min(limit, supply.getOrDefault(need.getKey(), 0L) / need.getValue());
        return limit;
    }
    private static long initialHeat(Basis b, SupplyPlanner.Process process, ProcessStock local) {
        // Include all captured heat for the ideal relaxation. Duplicate representations only loosen it.
        return add(process.availableFuelTicks(), add(b.heat().values().stream().reduce(0L, PortfolioFrameFacts::add), local == null ? 0 : local.heat()));
    }
    private static long heatLimit(SupplyPlanner.Process process, Map<String, Long> supply, long heat) {
        if (process.burnTicksPerBatch() == 0) return Long.MAX_VALUE;
        for (var fuel : process.fuels().entrySet()) heat = add(heat, multiply(supply.getOrDefault(fuel.getKey(), 0L), fuel.getValue()));
        return heat / process.burnTicksPerBatch();
    }
    private static long multiply(long a, long b) {
        try { return Math.multiplyExact(a, b); } catch (ArithmeticException overflow) { return Long.MAX_VALUE; }
    }
    private static long add(long a, long b) {
        try { return Math.addExact(a, b); } catch (ArithmeticException overflow) { return Long.MAX_VALUE; }
    }
}
