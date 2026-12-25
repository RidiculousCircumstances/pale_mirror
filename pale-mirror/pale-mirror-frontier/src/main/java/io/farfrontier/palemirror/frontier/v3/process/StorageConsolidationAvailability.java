package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Local stock/rank/admission facts; only the worker compares consolidation alternatives. */
final class StorageConsolidationAvailability {
    private static final Set<ResourceStorageRole> ROLES = Set.of(ResourceStorageRole.WAREHOUSE);
    private record Stock(long total, int available, int firstAvailable, long incoming, boolean receives) { }
    private record Warehouse(ShipmentEndpoint endpoint, int priority, Optional<SubjectId> account, Map<String, Stock> stock) {
        Warehouse { stock = Map.copyOf(stock); }
        static Warehouse capture(FrontierWorldState state, SubjectId home, SubjectId id) {
            var policy = state.inventory().containers().get(id).storage().orElseThrow();
            var ledger = state.inventory().fungibleResources();
            var canonical = FungibleResourceCustodySupport.accountAtContainer(state, id);
            var first = FungibleResourceCustodySupport.accountsAt(ledger, policy.endpoint().custody()).stream().findFirst();
            var result = new HashMap<String, Stock>();
            if (canonical.isPresent() && !ResidentDiningPlaces.pantry(state, home, id)
                    && !ReferenceContainerCustody.blocksCanonicalUse(state, id)) {
                var total = new HashMap<String, Long>(); var incoming = new HashMap<String, Long>();
                canonical.orElseThrow().lotQuantities().forEach((lotId, count) -> {
                    var lot = ledger.lots().get(lotId);
                    if (lot.economicOwnerId().equals(home) && policy.filter().accepts(lot.itemKind()))
                        total.merge(lot.itemKind(), (long) count, Math::addExact);
                });
                for (var shipment : state.shipments().receiving(id)) if (!shipment.terminal())
                    incoming.merge(shipment.itemKind(), (long) shipment.quantity(), Math::addExact);
                incoming.forEach((kind, count) -> total.merge(kind, count, Math::addExact));
                total.forEach((kind, count) -> {
                    if (policy.filter().accepts(kind)) result.put(kind, new Stock(count,
                            ledger.unclaimedQuantity(canonical.orElseThrow().id(), home, kind),
                            first.map(account -> ledger.unclaimedQuantity(account.id(), home, kind)).orElse(0),
                            incoming.getOrDefault(kind, 0L), ResourceStorageSelection.receivesAt(state, policy.endpoint(), home, kind, 1, ROLES, Optional.empty())));
                });
            }
            return new Warehouse(policy.endpoint(), policy.priority(), first.map(CustodyAccount::id), result);
        }
    }
    private record Flow(SubjectId source, SubjectId receiver, String kind) { }
    private static Set<Flow> flows(FrontierWorldState state, Map<SubjectId, Warehouse> warehouses) {
        var sources = new HashSet<SubjectId>(); var flows = new HashSet<Flow>();
        warehouses.values().forEach(row -> row.account().ifPresent(sources::add));
        for (var id : warehouses.keySet()) for (var shipment : state.shipments().receiving(id))
            if (!shipment.terminal() && shipment.authorization().kind() == ResourceClaimDelegation.Kind.INTERNAL_SHIPMENT
                    && sources.contains(shipment.sourceAccountId())) flows.add(new Flow(shipment.sourceAccountId(), id, shipment.itemKind()));
        return Set.copyOf(flows);
    }
    private record Inputs(SubjectId home, Map<SubjectId, Warehouse> warehouses, Set<Flow> flows) {
        Inputs { warehouses = Map.copyOf(warehouses); flows = Set.copyOf(flows); }
        boolean current(FrontierWorldState state) {
            var current = new HashMap<SubjectId, Warehouse>();
            for (var id : ResourceStorageSelection.declaredContainers(state.inventory(), home, ROLES))
                current.put(id, Warehouse.capture(state, home, id));
            return warehouses.equals(current) && flows.equals(StorageConsolidationAvailability.flows(state, current));
        }
    }
    static ResidentWorkAvailabilityPort.ReadCalculation prepare(FrontierWorldState snapshot, ResidentProfile resident, long at) {
        return new ResidentWorkAvailabilityPort.ReadCalculation() {
            private List<SubjectId> ids;
            private final Map<SubjectId, Warehouse> warehouses = new HashMap<>();
            private final Map<String, List<Warehouse>> byKind = new TreeMap<>();
            private List<String> kinds;
            private Set<Flow> flows;
            private int capture, kind, candidate;
            private Warehouse target;
            private boolean selecting = true, done;
            private Optional<ResidentWorkAvailabilityPort.Read> result = Optional.empty();
            public boolean advance(PreparationSliceBudget budget) {
                if (done) return true;
                var home = resident.settlementId();
                if (ids == null) {
                    if (!budget.tryAcquire()) return false;
                    ids = ResourceStorageSelection.declaredContainers(snapshot.inventory(), home, ROLES).stream().sorted().toList();
                }
                while (capture < ids.size()) {
                    if (!budget.tryAcquire()) return false;
                    var id = ids.get(capture++); var row = Warehouse.capture(snapshot, home, id); warehouses.put(id, row);
                    row.stock().keySet().forEach(item -> byKind.computeIfAbsent(item, ignored -> new ArrayList<>()).add(row));
                }
                if (kinds == null) {
                    if (!budget.tryAcquire()) return false;
                    kinds = List.copyOf(byKind.keySet()); flows = StorageConsolidationAvailability.flows(snapshot, warehouses);
                }
                while (kind < kinds.size()) {
                    if (!budget.tryAcquire()) return false;
                    var item = kinds.get(kind); var rows = byKind.get(item);
                    if (rows.size() < 2) { kind++; continue; }
                    if (selecting) {
                        if (candidate < rows.size()) {
                            var next = rows.get(candidate++);
                            if (target == null || precedes(next, target, item)) target = next;
                            continue;
                        }
                        selecting = false; candidate = 0;
                    }
                    if (candidate == rows.size() || target.stock().get(item).total() >= 64 || !target.stock().get(item).receives()) {
                        kind++; candidate = 0; target = null; selecting = true; continue;
                    }
                    var from = rows.get(candidate++); var stock = from.stock().get(item);
                    if (from == target || stock.available() == 0 || stock.firstAvailable() == 0 || stock.incoming() > 0
                            || flows.contains(new Flow(from.account().orElseThrow(), target.endpoint().containerId(), item))) continue;
                    finish(true); return true;
                }
                finish(false); return true;
            }
            private void finish(boolean available) {
                var inputs = new Inputs(resident.settlementId(), warehouses, flows);
                result = Optional.of(new ResidentWorkAvailabilityPort.Read(snapshot.bootstrap(), resident, ResidentWorkKind.LOGISTICS, at,
                        available, Optional.empty(), (state, now) -> inputs.current(state)));
                done = true;
            }
            public Optional<ResidentWorkAvailabilityPort.Read> result() {
                if (!done) throw new IllegalStateException("consolidation inquiry is not complete");
                return result;
            }
        };
    }
    private static boolean precedes(Warehouse left, Warehouse right, String kind) {
        if (left.priority() != right.priority()) return left.priority() > right.priority();
        if (left.stock().get(kind).total() != right.stock().get(kind).total()) return left.stock().get(kind).total() > right.stock().get(kind).total();
        return left.endpoint().containerId().compareTo(right.endpoint().containerId()) < 0;
    }
    private StorageConsolidationAvailability() { }
}
