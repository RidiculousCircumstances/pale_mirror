package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Existence of one food flow, separate from the courier's exact quantity,
 * route and custody admission. Publication reads facts, not alternative trips. */
final class DiningStorageAvailability {
    private static final Set<ResourceStorageRole> ROLES = Set.of(ResourceStorageRole.WAREHOUSE);
    private record Warehouse(ShipmentEndpoint endpoint, boolean pantry, Optional<SubjectId> account,
                             Set<String> available, Set<String> receiving) {
        static Warehouse capture(FrontierWorldState state, SubjectId home, SubjectId id) {
            var endpoint = state.inventory().containers().get(id).storage().orElseThrow().endpoint();
            boolean pantry = ResidentDiningPlaces.pantry(state, home, id);
            var first = FungibleResourceCustodySupport.accountsAt(state.inventory().fungibleResources(), endpoint.custody()).stream().findFirst();
            var declared = FungibleResourceCustodySupport.accountAtContainer(state, id);
            var available = new HashSet<String>(); var receiving = new HashSet<String>();
            if (!ReferenceContainerCustody.blocksCanonicalUse(state, id))
                for (var food : state.bootstrap().ruleset().residentLife().foods().foods().keySet()) {
                    var resources = state.inventory().fungibleResources();
                    if (!pantry && declared.isPresent() && first.isPresent()
                            && resources.unclaimedQuantity(declared.orElseThrow().id(), home, food) > 0
                            && resources.unclaimedQuantity(first.orElseThrow().id(), home, food) > 0) available.add(food);
                    if (pantry && ResourceStorageSelection.receivesAt(state, endpoint, home, food, 1, ROLES, Optional.empty())) receiving.add(food);
                }
            return new Warehouse(endpoint, pantry, first.map(CustodyAccount::id), Set.copyOf(available), Set.copyOf(receiving));
        }
    }
    private record Flow(SubjectId source, SubjectId receiver, String food) { }
    private record Inputs(SubjectId home, Map<SubjectId, Warehouse> warehouses, Set<Flow> flows) {
        Inputs { warehouses = Map.copyOf(warehouses); flows = Set.copyOf(flows); }
        static Inputs capture(FrontierWorldState state, SubjectId home) {
            var warehouses = new HashMap<SubjectId, Warehouse>();
            for (var id : ResourceStorageSelection.declaredContainers(state.inventory(), home, ROLES))
                warehouses.put(id, Warehouse.capture(state, home, id));
            return new Inputs(home, warehouses, DiningStorageAvailability.flows(state, warehouses));
        }
        boolean current(FrontierWorldState state) { return equals(capture(state, home)); }
    }
    private static Set<Flow> flows(FrontierWorldState state, Map<SubjectId, Warehouse> warehouses) {
        var sources = new HashSet<SubjectId>(); var flows = new HashSet<Flow>();
        warehouses.values().stream().filter(value -> !value.available().isEmpty()).flatMap(value -> value.account().stream()).forEach(sources::add);
        for (var receiver : warehouses.values()) if (receiver.pantry())
            for (var shipment : state.shipments().receiving(receiver.endpoint().containerId()))
                if (!shipment.terminal() && shipment.authorization().kind() == ResourceClaimDelegation.Kind.INTERNAL_SHIPMENT
                        && sources.contains(shipment.sourceAccountId()))
                    flows.add(new Flow(shipment.sourceAccountId(), receiver.endpoint().containerId(), shipment.itemKind()));
        return Set.copyOf(flows);
    }
    private static boolean current(FrontierWorldState state, SubjectId home, InternalHaulRequest request) {
        var id = request.source().container().orElseThrow(); var source = state.inventory().containers().get(id);
        return source != null && source.ownerId().equals(home) && source.storage().isPresent()
                && source.storage().orElseThrow().role() == ResourceStorageRole.WAREHOUSE
                && source.storage().orElseThrow().endpoint().equals(request.source())
                && !ResidentDiningPlaces.pantry(state, home, id) && ResidentDiningPlaces.pantry(state, home, request.receiver().containerId())
                && FungibleResourceCustodySupport.accountAtContainer(state, id).map(account -> state.inventory().fungibleResources()
                    .unclaimedQuantity(account.id(), home, request.kind()) > 0).orElse(false)
                && ResourceStorageSelection.receivesAt(state, request.receiver(), home, request.kind(), 1, ROLES, Optional.empty())
                && InternalHaulRequest.select(state, home, request.source(), request.receiver(), request.kind(), 1).isPresent();
    }
    static ResidentWorkAvailabilityPort.ReadCalculation prepare(FrontierWorldState snapshot, ResidentProfile resident, long at) {
        return new ResidentWorkAvailabilityPort.ReadCalculation() {
            private List<SubjectId> ids;
            private final Map<SubjectId, Warehouse> warehouses = new HashMap<>();
            private List<Warehouse> rows;
            private Set<Flow> flows;
            private List<String> foods;
            private int capture, source, food, receiver;
            private boolean done;
            private Optional<ResidentWorkAvailabilityPort.Read> result = Optional.empty();
            public boolean advance(PreparationSliceBudget budget) {
                if (done) return true;
                var home = resident.settlementId();
                if (ids == null) {
                    if (!budget.tryAcquire()) return false;
                    ids = ResourceStorageSelection.declaredContainers(snapshot.inventory(), home, ROLES).stream().sorted().toList();
                    foods = snapshot.bootstrap().ruleset().residentLife().foods().foods().keySet().stream().sorted().toList();
                }
                while (capture < ids.size()) {
                    if (!budget.tryAcquire()) return false;
                    var id = ids.get(capture++); warehouses.put(id, Warehouse.capture(snapshot, home, id));
                }
                if (rows == null) {
                    if (!budget.tryAcquire()) return false;
                    rows = ids.stream().map(warehouses::get).toList(); flows = flows(snapshot, warehouses);
                }
                while (source < rows.size()) {
                    if (!budget.tryAcquire()) return false;
                    var from = rows.get(source);
                    if (food == foods.size()) { source++; food = receiver = 0; continue; }
                    var kind = foods.get(food);
                    if (!from.available().contains(kind) || receiver == rows.size()) { food++; receiver = 0; continue; }
                    var to = rows.get(receiver++);
                    if (!to.receiving().contains(kind) || flows.contains(new Flow(from.account().orElseThrow(), to.endpoint().containerId(), kind))) continue;
                    var selected = new InternalHaulRequest(from.endpoint(), to.endpoint(), kind, 1);
                    result = Optional.of(new ResidentWorkAvailabilityPort.Read(snapshot.bootstrap(), resident, ResidentWorkKind.LOGISTICS, at,
                            true, Optional.empty(), (state, now) -> current(state, home, selected)));
                    done = true; return true;
                }
                var inputs = new Inputs(home, warehouses, flows);
                result = Optional.of(new ResidentWorkAvailabilityPort.Read(snapshot.bootstrap(), resident, ResidentWorkKind.LOGISTICS, at,
                        false, Optional.empty(), (state, now) -> inputs.current(state)));
                done = true; return true;
            }
            public Optional<ResidentWorkAvailabilityPort.Read> result() {
                if (!done) throw new IllegalStateException("dining storage inquiry is not complete");
                return result;
            }
        };
    }
    private DiningStorageAvailability() { }
}
