package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Due local-buffer/ground flow. Discovery, packing, batch time and title remain separate facts. */
final class RawHaulAvailability {
    private static final Set<ResourceStorageRole> ROLES = Set.of(ResourceStorageRole.WAREHOUSE);
    private record Stock(int quantity, Optional<Long> first) { }
    private record Source(Optional<SubjectId> account, boolean blocked, Map<String, Stock> stock) {
        Source { stock = Map.copyOf(stock); }
        static Source capture(FrontierWorldState state, SubjectId home, ResourceSourceEndpoint endpoint) {
            var ledger = state.inventory().fungibleResources();
            var account = FungibleResourceCustodySupport.accountsAt(ledger, endpoint.custody()).stream().findFirst();
            var stock = new HashMap<String, Stock>();
            if (account.isPresent()) for (var lot : account.orElseThrow().lotQuantities().keySet()) {
                var kind = ledger.lots().get(lot).itemKind();
                int quantity = Math.min(64, ledger.unclaimedQuantity(account.orElseThrow().id(), home, kind));
                if (quantity > 0) stock.put(kind, new Stock(quantity, Optional.ofNullable(state.shipments().accumulation().firstAvailable()
                        .get(new HaulAccumulation.Key(home, account.orElseThrow().id(), kind)))));
            }
            return new Source(account.map(CustodyAccount::id), endpoint.container().filter(id -> ReferenceContainerCustody.blocksCanonicalUse(state, id)).isPresent(), stock);
        }
    }
    private record Flow(SubjectId source, SubjectId receiver, String kind) { }
    private static Set<Flow> flows(FrontierWorldState state, Map<ResourceCustody, Source> sources, Set<SubjectId> receivers) {
        var accounts = new HashSet<SubjectId>(); sources.values().forEach(source -> source.account().ifPresent(accounts::add));
        var result = new HashSet<Flow>();
        for (var id : receivers) for (var shipment : state.shipments().receiving(id))
            if (!shipment.terminal() && shipment.authorization().kind() == ResourceClaimDelegation.Kind.INTERNAL_SHIPMENT
                    && accounts.contains(shipment.sourceAccountId())) result.add(new Flow(shipment.sourceAccountId(), id, shipment.itemKind()));
        return Set.copyOf(result);
    }
    private static Map<SubjectId, ShipmentEndpoint> receivers(FrontierWorldState state, SubjectId home) {
        var result = new HashMap<SubjectId, ShipmentEndpoint>();
        for (var id : ResourceStorageSelection.declaredContainers(state.inventory(), home, ROLES))
            result.put(id, state.inventory().containers().get(id).storage().orElseThrow().endpoint());
        return Map.copyOf(result);
    }
    private record Inputs(SubjectId home, ResourceSourceDiscovery.Read discovery,
                          Map<ResourceCustody, ResourceSourceEndpoint> representatives, Map<ResourceCustody, Source> sources,
                          Map<SubjectId, ShipmentEndpoint> receivers, Map<SubjectId, ContainerStorageAdmission.StockRead> packing,
                          Map<String, Boolean> shortage, Set<Flow> flows) {
        Inputs {
            representatives = Map.copyOf(representatives); sources = Map.copyOf(sources); receivers = Map.copyOf(receivers);
            packing = Map.copyOf(packing); shortage = Map.copyOf(shortage); flows = Set.copyOf(flows);
        }
        boolean current(FrontierWorldState state) {
            return discovery.current(state) && receivers.equals(RawHaulAvailability.receivers(state, home))
                    && representatives.entrySet().stream().allMatch(row -> sources.get(row.getKey()).equals(Source.capture(state, home, row.getValue())))
                    && packing.values().stream().allMatch(read -> read.current(state))
                    && shortage.entrySet().stream().allMatch(row -> row.getValue() == ResourceHaulingPolicy.receiverShortage(state, home, row.getKey()))
                    && flows.equals(RawHaulAvailability.flows(state, sources, receivers.keySet()));
        }
    }
    static ResidentWorkAvailabilityPort.ReadCalculation prepare(FrontierWorldState snapshot, ResidentProfile resident, long at) {
        return new ResidentWorkAvailabilityPort.ReadCalculation() {
            private final ResourceSourceDiscovery.Preparation discovery = ResourceSourceDiscovery.prepareLocalHaulSources(snapshot, resident.settlementId());
            private ResourceSourceDiscovery.Read discovered;
            private List<ResourceSourceEndpoint> endpoints;
            private final Map<ResourceCustody, ResourceSourceEndpoint> representatives = new LinkedHashMap<>();
            private final Map<ResourceCustody, Source> sources = new HashMap<>();
            private Map<SubjectId, ShipmentEndpoint> receivers;
            private List<ShipmentEndpoint> destinations;
            private final Map<SubjectId, ContainerStorageAdmission.StockRead> packing = new HashMap<>();
            private final Map<String, Boolean> shortage = new HashMap<>();
            private Set<Flow> flows;
            private int captureSource, captureReceiver, captureKind, source, kind, receiver;
            private List<String> allKinds, kinds;
            private Long recheck;
            private Optional<ResidentWorkAvailabilityPort.Read> result = Optional.empty();
            private boolean done;
            public boolean advance(PreparationSliceBudget budget) {
                if (done) return true;
                var home = resident.settlementId();
                if (discovered == null) {
                    if (!discovery.advance(budget)) return false;
                    discovered = discovery.result(); endpoints = discovered.endpoints();
                    receivers = RawHaulAvailability.receivers(snapshot, home);
                    destinations = receivers.values().stream().sorted(Comparator.comparing(ShipmentEndpoint::containerId)).toList();
                }
                while (captureSource < endpoints.size()) {
                    if (!budget.tryAcquire()) return false;
                    var endpoint = endpoints.get(captureSource++);
                    if (!sources.containsKey(endpoint.custody())) {
                        representatives.put(endpoint.custody(), endpoint); sources.put(endpoint.custody(), Source.capture(snapshot, home, endpoint));
                        endpoint.container().ifPresent(id -> packing.put(id, ContainerStorageAdmission.readStock(snapshot, id)));
                    }
                }
                while (captureReceiver < destinations.size()) {
                    if (!budget.tryAcquire()) return false;
                    var id = destinations.get(captureReceiver++).containerId(); packing.put(id, ContainerStorageAdmission.readStock(snapshot, id));
                }
                if (allKinds == null) {
                    if (!budget.tryAcquire()) return false;
                    allKinds = sources.values().stream().flatMap(row -> row.stock().keySet().stream()).distinct().sorted().toList();
                    flows = RawHaulAvailability.flows(snapshot, sources, receivers.keySet());
                }
                while (captureKind < allKinds.size()) {
                    if (!budget.tryAcquire()) return false;
                    var item = allKinds.get(captureKind++); shortage.put(item, ResourceHaulingPolicy.receiverShortage(snapshot, home, item));
                }
                while (source < endpoints.size()) {
                    if (!budget.tryAcquire()) return false;
                    var endpoint = endpoints.get(source); var from = sources.get(endpoint.custody());
                    if (from.blocked()) { source++; continue; }
                    if (kinds == null) kinds = from.stock().keySet().stream().sorted().toList();
                    if (kind == kinds.size()) { source++; kinds = null; kind = receiver = 0; continue; }
                    if (receiver == destinations.size()) { kind++; receiver = 0; continue; }
                    var item = kinds.get(kind); var stock = from.stock().get(item); var destination = destinations.get(receiver++);
                    if (!ResourceStorageSelection.permits(snapshot.inventory(), destination.containerId(), home, item, ROLES)) continue;
                    var portion = InternalHaulRequest.select(snapshot, home, endpoint, destination, item, stock.quantity());
                    if (portion.isEmpty()) continue;
                    long travel = Math.multiplyExact(endpoint.station().manhattanDistance(destination.station()),
                            snapshot.bootstrap().ruleset().resourceHarvestColdTravelTicksPerEdge());
                    boolean pressure = endpoint.container().filter(id -> !ContainerStorageAdmission.receive(snapshot,
                            new ResourceCustody.Container(id, ContainerSectionId.STOCK), item, 64, Optional.empty())).isPresent();
                    var batch = HaulBatchPolicy.decide(new HaulBatchPolicy.Request(portion.orElseThrow().quantity(), 64, travel,
                            stock.first().orElse(at), at, snapshot.bootstrap().ruleset().extraction().reviewTicks(), shortage.get(item), pressure));
                    if (batch.dispatch()) { finish(true, Optional.empty()); return true; }
                    if (stock.first().isPresent() && batch.deadline() > at) recheck = recheck == null ? batch.deadline() : Math.min(recheck, batch.deadline());
                }
                finish(false, Optional.ofNullable(recheck)); return true;
            }
            private void finish(boolean available, Optional<Long> atBoundary) {
                var inputs = new Inputs(resident.settlementId(), discovered, representatives, sources, receivers, packing, shortage, flows);
                result = Optional.of(new ResidentWorkAvailabilityPort.Read(snapshot.bootstrap(), resident, ResidentWorkKind.LOGISTICS, at,
                        available, atBoundary, (state, now) -> inputs.current(state))); done = true;
            }
            public Optional<ResidentWorkAvailabilityPort.Read> result() {
                if (!done) throw new IllegalStateException("raw haul inquiry is not complete");
                return result;
            }
        };
    }
    private RawHaulAvailability() { }
}
