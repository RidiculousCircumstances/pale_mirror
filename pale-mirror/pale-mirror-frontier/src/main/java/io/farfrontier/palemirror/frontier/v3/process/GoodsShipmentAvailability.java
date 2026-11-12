package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Seller-delivery opportunity facts only. No worker, cargo, route or commercial
 * obligation is reserved by an availability inquiry. */
final class GoodsShipmentAvailability {
    private static final ImmutableGroupView<SubjectId, GoodsParticipant, SubjectId> PARTICIPANTS = new ImmutableGroupView<>();
    private record Candidate(GoodsTradeContract contract, boolean buyerPresent) {
        boolean current(FrontierWorldState state, SubjectId home) {
            var trade = state.companies().goodsTrade();
            var seller = trade.participants().participants().get(contract.seller().id());
            return contract.equals(trade.contracts().get(contract.id())) && seller != null && seller.settlementId().equals(home)
                    && buyerPresent == trade.participants().participants().containsKey(contract.buyer().id());
        }
    }
    private record Claim(Candidate candidate, SubjectId id, Optional<GoodsTripAssembly.Parcel> parcel,
                         boolean held, boolean dispatched) {
        static Claim capture(FrontierWorldState state, Candidate candidate, SubjectId id) {
            return new Claim(candidate, id, GoodsShipmentPlanning.parcel(state, candidate.contract(), id),
                    state.shipments().holds(id), state.shipments().shipments().containsKey(shipmentId(id)));
        }
        boolean eligible() { return !held && !dispatched && parcel.isPresent(); }
        boolean current(FrontierWorldState state) {
            return equals(capture(state, candidate, id));
        }
    }
    private record Route(ShipmentEndpoint source, ShipmentEndpoint receiver,
                         List<PedestrianCalculationMemory.Read> reads, boolean sourceBlocked, boolean receiverBlocked, boolean ready) {
        Route { reads = List.copyOf(reads); }
        static boolean blocked(PedestrianRouteGeometry geometry, SurfaceAnchor point) {
            return !geometry.bounds().contains(point.support()) || geometry.clearanceKnown(point) && geometry.blocked(point);
        }
        boolean current(FrontierWorldState state) {
            try {
                if (!source.equals(GoodsParticipantStorage.endpoint(state, source.containerId()))
                        || !receiver.equals(GoodsParticipantStorage.endpoint(state, receiver.containerId()))) return false;
                var knowledge = GoodsShipmentPlanning.knowledge(state, source, receiver);
                var request = knowledge.routeRequest(source.station(), receiver.station(), PedestrianRouteExtent.COMPLETE);
                if (sourceBlocked) return blocked(request.geometry(), source.station());
                if (receiverBlocked) return blocked(request.geometry(), receiver.station());
                if (blocked(request.geometry(), source.station()) || blocked(request.geometry(), receiver.station())) return false;
                if (!reads.isEmpty()) return reads.stream().allMatch(read -> {
                    var query = read.query(); return read.matches(knowledge.routeRequest(query.start(), query.target(), query.extent()));
                });
                // An unresolved retained-only inquiry is not a no-path proof.
                // It stays unavailable only while this exact endpoint query has
                // no ready route; checking it cannot acquire a calculation.
                return PedestrianRoutePlanning.peek(request.geometry(), request.start(), request.target(), request.extent())
                        .map(result -> result.status() != PedestrianRouteResult.Status.FOUND).orElse(true);
            } catch (IllegalArgumentException changed) { return false; }
        }
    }
    static ResidentWorkAvailabilityPort.ReadCalculation prepare(FrontierWorldState snapshot, ResidentProfile resident, long at) {
        return new ResidentWorkAvailabilityPort.ReadCalculation() {
            private Map<SubjectId, Candidate> declared;
            private List<Candidate> candidates;
            private int candidate, claim;
            private List<SubjectId> claims;
            private final List<Claim> checked = new ArrayList<>();
            private final Map<GoodsOrderMatching.Endpoints, Route> routes = new HashMap<>();
            private Optional<ResidentWorkAvailabilityPort.Read> result = Optional.empty();
            private boolean done;
            public boolean advance(PreparationSliceBudget budget) {
                if (done) return true;
                var person = resident;
                if (candidates == null) {
                    if (!budget.tryAcquire()) return false;
                    if (!admissible(snapshot, resident)) {
                        finish(false, (state, now) -> !admissible(state, person)); return true;
                    }
                    declared = candidates(snapshot, resident.settlementId());
                    candidates = declared.values().stream().sorted(Comparator.comparing(value -> value.contract().id())).toList();
                }
                while (candidate < candidates.size()) {
                    if (!budget.tryAcquire()) return false;
                    var current = candidates.get(candidate);
                    if (!current.buyerPresent()) { candidate++; continue; }
                    if (claims == null) claims = current.contract().outstandingClaims().keySet().stream().sorted().toList();
                    if (claim == claims.size()) { candidate++; claims = null; claim = 0; continue; }
                    var selected = Claim.capture(snapshot, current, claims.get(claim++)); checked.add(selected);
                    if (!selected.eligible()) continue;
                    var source = GoodsParticipantStorage.endpoint(snapshot, current.contract().sourceContainerId());
                    var receiver = GoodsParticipantStorage.endpoint(snapshot, current.contract().receiverContainerId());
                    var key = new GoodsOrderMatching.Endpoints(source.containerId(), receiver.containerId());
                    var route = routes.get(key);
                    if (route == null) {
                        var knowledge = GoodsShipmentPlanning.knowledge(snapshot, source, receiver);
                        var request = knowledge.routeRequest(source.station(), receiver.station(), PedestrianRouteExtent.COMPLETE);
                        var observed = PedestrianRoutePlanning.observe(() -> PedestrianRoutePlanning.inspectAvailability(
                                () -> GoodsShipmentPlanning.reachable(snapshot, source, receiver, shipmentId(selected.id()))));
                        route = new Route(source, receiver, observed.reads().completedReads(), Route.blocked(request.geometry(), source.station()),
                                Route.blocked(request.geometry(), receiver.station()), observed.result() == PedestrianRoutePlanning.Readiness.READY);
                        routes.put(key, route);
                    }
                    if (route.ready()) {
                        var chosen = route;
                        finish(true, (state, now) -> admissible(state, person) && selected.candidate().current(state, person.settlementId())
                                && selected.current(state) && chosen.current(state));
                        return true;
                    }
                }
                var contracts = declared; var parcels = List.copyOf(checked); var routeReads = List.copyOf(routes.values());
                finish(false, (state, now) -> admissible(state, person) && contracts.equals(candidates(state, person.settlementId()))
                        && parcels.stream().allMatch(value -> value.current(state)) && routeReads.stream().allMatch(value -> value.current(state)));
                return true;
            }
            private void finish(boolean available, java.util.function.BiPredicate<FrontierWorldState, Long> current) {
                result = Optional.of(new ResidentWorkAvailabilityPort.Read(snapshot.bootstrap(), resident, ResidentWorkKind.LOGISTICS, at,
                        available, Optional.empty(), current)); done = true;
            }
            public Optional<ResidentWorkAvailabilityPort.Read> result() {
                if (!done) throw new IllegalStateException("shipment opportunity is not complete");
                return result;
            }
        };
    }
    private static boolean admissible(FrontierWorldState state, ResidentProfile resident) {
        return SettlementLabourAllocation.canCommitToMission(state, resident.settlementId(), ResidentWorkKind.LOGISTICS, List.of(resident.id()));
    }
    private static SubjectId shipmentId(SubjectId claim) { return new SubjectId("shipment:goods/" + claim.value().replace(':', '-')); }
    private static Map<SubjectId, Candidate> candidates(FrontierWorldState state, SubjectId home) {
        var trade = state.companies().goodsTrade(); var result = new HashMap<SubjectId, Candidate>();
        for (var seller : PARTICIPANTS.unorderedRows(state.bootstrap(), trade.participants().participants(), value -> Set.of(value.settlementId()), home))
            for (var contract : trade.salesFor(seller.party())) if (!contract.terminal()
                    && contract.fulfillment().mode() == GoodsTradeFulfillment.Mode.SELLER_DELIVERY
                    && !contract.sourceContainerId().equals(contract.receiverContainerId()))
                result.put(contract.id(), new Candidate(contract, trade.participants().participants().containsKey(contract.buyer().id())));
        return Map.copyOf(result);
    }
    private GoodsShipmentAvailability() { }
}
