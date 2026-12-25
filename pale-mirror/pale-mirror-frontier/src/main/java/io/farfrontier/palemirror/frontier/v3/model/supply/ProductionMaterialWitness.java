package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** The positive material/heat flows of one captured feasible programme.
 * Quantities and dates explain the choice; actual owners still admit custody,
 * orders and work. This immutable evidence is independent of trace recording. */
public record ProductionMaterialWitness(String invocation, List<Event> events, List<Supply> supplies,
        List<Requirement> requirements, List<Transfer> transfers, List<HeatTransfer> heat) {
    public enum Origin { STOCK, LOCAL_INPUT, LOCAL_FUEL, ARRIVAL, PURCHASE, PRODUCTION }
    public enum Use { INPUT, FUEL, CONSUMER }
    public record Event(String id, String process, Optional<String> scope, Optional<String> heatScope, String product,
            long batches, long output, int rank, long startsAt, long releasedAt) {
        public Event {
            Objects.requireNonNull(id); Objects.requireNonNull(process); Objects.requireNonNull(scope); Objects.requireNonNull(heatScope); Objects.requireNonNull(product);
            if (id.isBlank() || process.isBlank() || product.isBlank() || batches < 1 || output < 1
                    || rank < 0 || startsAt < 0 || releasedAt < startsAt) throw new IllegalArgumentException("invalid material event");
        }
    }
    public record Supply(Origin origin, String item, long capturedQuantity, long availableAt,
            Optional<String> event, Optional<String> scope) {
        public Supply {
            Objects.requireNonNull(origin); Objects.requireNonNull(item); Objects.requireNonNull(event); Objects.requireNonNull(scope);
            if (item.isBlank() || capturedQuantity < 1 || availableAt < 0 || (origin == Origin.PRODUCTION) != event.isPresent()
                    || (origin == Origin.LOCAL_INPUT || origin == Origin.LOCAL_FUEL) != scope.isPresent())
                throw new IllegalArgumentException("invalid captured material source");
        }
    }
    public record Requirement(Use use, String item, long quantity, long neededAt,
            Optional<String> event, Optional<String> scope) {
        public Requirement {
            Objects.requireNonNull(use); Objects.requireNonNull(item); Objects.requireNonNull(event); Objects.requireNonNull(scope);
            if (item.isBlank() || quantity < 1 || neededAt < 0 || (use != Use.CONSUMER) != event.isPresent())
                throw new IllegalArgumentException("invalid captured material requirement");
        }
    }
    /** Indices address the supply/requirement in this same immutable witness. */
    public record Transfer(int source, int consumer, long quantity) {
        public Transfer { if (source < 0 || consumer < 0 || quantity < 1) throw new IllegalArgumentException("invalid material transfer"); }
    }
    public record HeatTransfer(Optional<String> predecessor, String consumer, String scope,
            long sourceHeat, long quantity, long availableAt, long neededAt) {
        public HeatTransfer {
            Objects.requireNonNull(predecessor); Objects.requireNonNull(consumer); Objects.requireNonNull(scope);
            if (consumer.isBlank() || scope.isBlank() || sourceHeat < 1 || quantity < 1 || availableAt < 0 || neededAt < availableAt
                    || quantity > Math.max(0, sourceHeat - (neededAt - availableAt)))
                throw new IllegalArgumentException("invalid dated heat transfer");
        }
    }
    public ProductionMaterialWitness {
        if (invocation == null || invocation.isBlank()) throw new IllegalArgumentException("missing material invocation");
        events = List.copyOf(events); supplies = List.copyOf(supplies); requirements = List.copyOf(requirements);
        transfers = List.copyOf(transfers); heat = List.copyOf(heat);
        if (events.size() > 512 || supplies.size() > 32768 || requirements.size() > 32768 || transfers.size() > 32768 || heat.size() > 512)
            throw new IllegalArgumentException("material witness exceeds finite planning bounds");
        var byId = new HashMap<String, Event>();
        for (var event : events) if (byId.putIfAbsent(event.id(), event) != null) throw new IllegalArgumentException("duplicate material event");
        var used = new long[supplies.size()]; var covered = new long[requirements.size()];
        for (var transfer : transfers) {
            if (transfer.source() >= supplies.size() || transfer.consumer() >= requirements.size()) throw new IllegalArgumentException("foreign material endpoint");
            var source = supplies.get(transfer.source()); var need = requirements.get(transfer.consumer());
            if (!source.item().equals(need.item()) || source.availableAt() > need.neededAt()
                    || source.scope().isPresent() && (!source.scope().equals(need.scope()) || (source.origin() == Origin.LOCAL_FUEL) != (need.use() == Use.FUEL)))
                throw new IllegalArgumentException("material flow violates its scope or date");
            used[transfer.source()] = Math.addExact(used[transfer.source()], transfer.quantity());
            covered[transfer.consumer()] = Math.addExact(covered[transfer.consumer()], transfer.quantity());
            if (source.event().isPresent() && need.event().isPresent()
                    && require(byId, source.event().orElseThrow()).rank() >= require(byId, need.event().orElseThrow()).rank())
                throw new IllegalArgumentException("material flow cannot seed its own production cycle");
        }
        var capturedOutput = new HashMap<String, Long>();
        for (int i = 0; i < supplies.size(); i++) {
            var source = supplies.get(i);
            source.event().ifPresent(id -> {
                var event = require(byId, id);
                if (!source.item().equals(event.product()) || source.availableAt() != event.releasedAt()
                        || capturedOutput.merge(id, source.capturedQuantity(), Math::addExact) > event.output())
                    throw new IllegalArgumentException("material source lost its unique production result");
            });
            if (used[i] > source.capturedQuantity()) throw new IllegalArgumentException("material source was assigned twice");
        }
        for (int i = 0; i < requirements.size(); i++) {
            var need = requirements.get(i); need.event().ifPresent(id -> {
                if (need.neededAt() != require(byId, id).startsAt()) throw new IllegalArgumentException("material requirement lost its event boundary");
            });
            if (covered[i] != need.quantity()) throw new IllegalArgumentException("material witness lost a required input");
        }
        var heatSources = new HashSet<List<String>>(); var heatRecipients = new HashSet<String>();
        for (var flow : heat) {
            var consumer = require(byId, flow.consumer());
            if (!consumer.heatScope().equals(Optional.of(flow.scope())) || flow.neededAt() != consumer.startsAt()
                    || !heatRecipients.add(flow.consumer()) || !heatSources.add(List.of(flow.scope(), flow.predecessor().orElse(""))))
                throw new IllegalArgumentException("heat transfer lost its unique dated station recipient");
            flow.predecessor().ifPresent(id -> {
                var before = require(byId, id);
                if (!before.heatScope().equals(consumer.heatScope()) || before.rank() >= consumer.rank() || flow.availableAt() != before.releasedAt())
                    throw new IllegalArgumentException("heat cannot fork across scopes or seed a cycle");
            });
        }
    }
    /** Execution accounting is independent of optional JFR footprint capture.
     * Shared residue includes unassigned captured supply, not just used edges. */
    public record Balance(Map<String, Long> stockDraw, Map<String, Long> localDraw, Map<String, Long> unallocatedSharedSupply) {
        public static final Balance EMPTY = new Balance(Map.of(), Map.of(), Map.of());
        public Balance { stockDraw = Map.copyOf(stockDraw); localDraw = Map.copyOf(localDraw); unallocatedSharedSupply = Map.copyOf(unallocatedSharedSupply); }
    }
    public Balance balance() {
        var stock = new TreeMap<String, Long>(); var local = new TreeMap<String, Long>(); var residue = new TreeMap<String, Long>();
        var used = new long[supplies.size()];
        for (var flow : transfers) {
            used[flow.source()] = Math.addExact(used[flow.source()], flow.quantity());
            var source = supplies.get(flow.source());
            if (source.origin() == Origin.STOCK) stock.merge(source.item(), flow.quantity(), Math::addExact);
            else if (source.scope().isPresent()) local.merge(source.item(), flow.quantity(), Math::addExact);
        }
        for (int i = 0; i < supplies.size(); i++) {
            var source = supplies.get(i); long remaining = source.capturedQuantity() - used[i];
            if (source.scope().isEmpty() && remaining > 0) residue.merge(source.item(), remaining, Math::addExact);
        }
        return new Balance(stock, local, residue);
    }
    private static Event require(Map<String, Event> events, String id) {
        var event = events.get(id); if (event == null) throw new IllegalArgumentException("unknown material event " + id); return event;
    }
}
