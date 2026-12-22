package io.farfrontier.palemirror.frontier.v3.model.supply;

import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness.*;
import java.util.*;

/** Independent arithmetic and authority check on a programme reconstructed with
 * fresh calendars. The mutable insertion state is not consulted. */
final class PortfolioWitnessAudit {
    private PortfolioWitnessAudit() {}
    static void check(Basis basis, Map<String, List<SupplyPlanner.Arrival>> arrivals,
                      ProductionMaterialWitness witness, Footprint footprint) {
        // Run the immutable witness verifier independently of its originating schedule.
        new ProductionMaterialWitness(witness.invocation(), witness.events(), witness.supplies(), witness.requirements(), witness.transfers(), witness.heat());
        var scopes = new TreeMap<String, ProcessStock>();
        basis.local().values().forEach(local -> scopes.put(local.scope(), local));
        var allowed = new HashMap<List<Object>, Long>();
        basis.stock().forEach((item, quantity) -> add(allowed, Origin.STOCK, item, null, 0, quantity));
        for (var local : scopes.values()) {
            local.inputs().forEach((item, quantity) -> add(allowed, Origin.LOCAL_INPUT, item, local.scope(), 0, quantity));
            local.fuels().forEach((item, quantity) -> add(allowed, Origin.LOCAL_FUEL, item, local.scope(), 0, quantity));
        }
        arrivals.forEach((item, lots) -> lots.forEach(lot -> add(allowed, Origin.ARRIVAL, item, null, lot.afterTicks(), lot.quantity())));
        basis.purchases().forEach((item, lots) -> lots.forEach(lot -> add(allowed, Origin.PURCHASE, item, null, lot.afterTicks(), lot.quantity())));
        basis.haul().ifPresent(haul -> haul.inbound().forEach(lot -> add(allowed, Origin.ARRIVAL, lot.item(), null, lot.ready(), lot.quantity())));
        for (var source : witness.supplies()) if (source.origin() != Origin.PRODUCTION) {
            var key = key(source.origin(), source.item(), source.scope().orElse(null), source.availableAt());
            long left = allowed.getOrDefault(key, 0L) - source.capturedQuantity();
            if (left < 0) throw new IllegalArgumentException("programme captured foreign or excess stock");
            allowed.put(key, left);
        }
        var processes = new HashMap<String, SupplyPlanner.Process>();
        basis.processes().forEach(process -> processes.put(process.id(), process));
        var used = new TreeMap<>(basis.used());
        var intervals = new HashMap<String, List<Absence>>();
        var requirements = new HashMap<String, List<ProductionMaterialWitness.Requirement>>();
        for (var requirement : witness.requirements()) requirement.event().ifPresent(event ->
                requirements.computeIfAbsent(event, ignored -> new ArrayList<>()).add(requirement));
        var inheritedHeat = new HashMap<String, Long>();
        for (var transfer : witness.heat()) inheritedHeat.merge(transfer.consumer(), transfer.quantity(), Math::addExact);
        for (var event : witness.events()) {
            var process = processes.get(event.process());
            if (process == null || !process.product().equals(event.product()) || event.output() != Math.multiplyExact(event.batches(), process.outputPerBatch()))
                throw new IllegalArgumentException("programme used undeclared process or output");
            long count = used.merge(process.id(), event.batches(), Math::addExact);
            if (count > process.recipesAvailableBy(event.releasedAt())) throw new IllegalArgumentException("programme exceeded dated process capacity");
            var local = basis.local().get(process.id());
            if (!event.scope().equals(Optional.ofNullable(local == null ? null : local.scope()))) throw new IllegalArgumentException("programme at foreign station");
            String clock = event.scope().orElse(process.id());
            if (event.releasedAt() > event.startsAt()) {
                var times = intervals.computeIfAbsent(clock, ignored -> new ArrayList<>());
                for (var time : times) if (event.startsAt() < time.until() && time.from() < event.releasedAt())
                    throw new IllegalArgumentException("programme overlapped exclusive station intervals");
                times.add(new Absence(event.startsAt(), event.releasedAt()));
            }
            var inputs = new HashMap<String, Long>();
            long heat = inheritedHeat.getOrDefault(event.id(), 0L);
            for (var requirement : requirements.getOrDefault(event.id(), List.of())) {
                if (requirement.use() == Use.INPUT) inputs.merge(requirement.item(), requirement.quantity(), Math::addExact);
                else if (requirement.use() == Use.FUEL) {
                    long value = process.fuels().getOrDefault(requirement.item(), 0L);
                    if (value == 0) throw new IllegalArgumentException("programme used foreign fuel");
                    heat = Math.addExact(heat, Math.multiplyExact(value, requirement.quantity()));
                }
            }
            for (var input : process.inputs().entrySet()) if (inputs.getOrDefault(input.getKey(), 0L) != Math.multiplyExact(event.batches(), input.getValue()))
                throw new IllegalArgumentException("programme recipe inputs do not agree with declared quantity");
            if (heat < Math.multiplyExact(process.burnTicksPerBatch(), event.batches())) throw new IllegalArgumentException("programme lacked heat at start");
        }
        footprint.workerTicks().forEach((worker, ticks) -> {
            long budget = basis.labour().getOrDefault(worker, basis.haul().flatMap(haul -> Optional.ofNullable(haul.couriers().get(worker)))
                    .map(LocalHaul.Courier::budget).orElse(0L));
            if (ticks > budget) throw new IllegalArgumentException("programme exceeded worker budget");
        });
    }
    private static List<Object> key(Origin origin, String item, String scope, long at) {
        return List.of(origin, item, Optional.ofNullable(scope), at);
    }
    static void checkAssignments(Basis basis, IndependentPortfolioPlanning.Proof proof, Footprint footprint) {
        var spans = new HashMap<String, List<BatchProductionSchedule.WorkerSpan>>();
        var charged = new TreeMap<String, Long>();
        for (var span : proof.workers()) {
            if (span.from() < 0 || span.until() < span.from() || span.work() < 1 || span.work() > span.until() - span.from())
                throw new IllegalArgumentException("invalid dated worker reservation");
            var haul = basis.haul().orElse(null);
            if (haul != null) {
                var occupation = haul.sourceOccupations().get(span.worker());
                long release = haul.busyUntil().getOrDefault(span.worker(), 0L);
                if (occupation != null && !occupation.process().equals(span.process())) release = Math.max(release, occupation.availableAt());
                if (span.from() < release) throw new IllegalArgumentException("incompatible source occupation overlapped another duty");
            }
            spans.computeIfAbsent(span.worker(), ignored -> new ArrayList<>()).add(span);
            charged.merge(span.worker(), span.work(), Math::addExact);
        }
        for (var actor : spans.values()) {
            actor.sort(Comparator.comparingLong(BatchProductionSchedule.WorkerSpan::from));
            long free = 0;
            for (var span : actor) {
                if (span.from() < free) throw new IllegalArgumentException("programme assigned an actor twice");
                free = span.until();
            }
        }
        if (!charged.equals(footprint.workerTicks())) throw new IllegalArgumentException("worker trace and labour footprint differ");
        var tools = new HashMap<String, Long>();
        for (var span : proof.tools().stream().filter(s -> !s.conditional()).sorted(Comparator.comparingLong(BatchProductionSchedule.ToolSpan::from)).toList()) {
            if (span.from() < tools.getOrDefault(span.item(), 0L) || span.until() < span.from())
                throw new IllegalArgumentException("programme assigned an owned tool twice");
            tools.put(span.item(), span.until());
        }
        for (var trip : proof.hauls()) {
            var haul = basis.haul().orElseThrow();
            var courier = haul.couriers().get(trip.courier());
            if (courier == null || trip.origin() == null || !trip.destination().equals(haul.stations().get(trip.scope()))
                    || trip.quantity() < 1 || trip.quantity() > haul.loads().getOrDefault(trip.item(), 0)
                    || trip.start() > trip.pickup() || trip.start() < courier.freeAt()
                    || trip.arrival() - trip.pickup() < courier.travel(trip.origin(), trip.destination()) + 2)
                throw new IllegalArgumentException("programme violated captured delivery capacity or travel duration");
        }
    }
    private static void add(Map<List<Object>, Long> allowed, Origin origin, String item, String scope, long at, long quantity) {
        allowed.merge(key(origin, item, scope, at), quantity, Math::addExact);
    }
}
