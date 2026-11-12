package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.LinkedHashMap;
import java.util.HashSet;

/** Bounded live/terminal transport records; no resource totals, wallets or actor poses. */
public record ShipmentState(Map<SubjectId, Shipment> shipments, Map<SubjectId, TransportMission> missions, HaulAccumulation accumulation) {
    public static final int MAX_SHIPMENTS = 1024;
    private sealed interface ReceiveScope permits ReceiptScope, ContainerScope, SettlementScope { }
    private record ReceiptScope(SubjectId container, String itemKind) implements ReceiveScope { }
    private record ContainerScope(SubjectId container) implements ReceiveScope { }
    private record SettlementScope(SubjectId settlement) implements ReceiveScope { }
    private static final ImmutableGroupView<SubjectId, Shipment, ReceiveScope> RECEIVERS = new ImmutableGroupView<>();
    private static java.util.Set<ReceiveScope> receiveScopes(Shipment shipment) {
        return java.util.Set.of(new ReceiptScope(shipment.receiver().containerId(), shipment.itemKind()),
                new ContainerScope(shipment.receiver().containerId()), new SettlementScope(shipment.receiver().settlementId()));
    }
    /** Current declarations only; each consumer owns its status, title and port rules. */
    java.util.List<Shipment> receiving(SubjectId container, String itemKind) {
        return RECEIVERS.rows(ShipmentState.class, shipments, ShipmentState::receiveScopes,
                new ReceiptScope(Objects.requireNonNull(container), Objects.requireNonNull(itemKind)));
    }
    public java.util.List<Shipment> receiving(SubjectId container) {
        return RECEIVERS.rows(ShipmentState.class, shipments, ShipmentState::receiveScopes,
                new ContainerScope(Objects.requireNonNull(container)));
    }
    public java.util.List<Shipment> receivingSettlement(SubjectId settlement) {
        return RECEIVERS.unorderedRows(ShipmentState.class, shipments, ShipmentState::receiveScopes,
                new SettlementScope(Objects.requireNonNull(settlement)));
    }
    public ShipmentState(Map<SubjectId, Shipment> shipments, Map<SubjectId, TransportMission> missions) {
        this(shipments, missions, HaulAccumulation.empty());
    }
    public ShipmentState withAccumulation(HaulAccumulation next) { return new ShipmentState(shipments, missions, next); }
    public ShipmentState {
        Objects.requireNonNull(accumulation);
        shipments = ImmutableLookupMap.copyOf(Objects.requireNonNull(shipments));
        missions = ImmutableLookupMap.copyOf(Objects.requireNonNull(missions));
        if (missions.size() > io.farfrontier.palemirror.frontier.v3.model.group.UnitGroupState.MAX_GROUPS)
            throw new IllegalArgumentException("transport mission retention capacity reached");
        for (var entry : missions.entrySet()) if (!entry.getKey().equals(entry.getValue().id()))
            throw new IllegalArgumentException("foreign transport mission key");
        if (shipments.size() > MAX_SHIPMENTS) throw new IllegalArgumentException("shipment retention capacity reached");
        var claims = new HashSet<SubjectId>();
        var actors = new java.util.HashMap<SubjectId, Shipment>();
        var carriedAccounts = new java.util.HashMap<SubjectId, Shipment>();
        for (var entry : shipments.entrySet()) {
            Shipment value = entry.getValue();
            if (!entry.getKey().equals(value.id()) || !value.terminal() && !claims.add(value.authorization().claimId()))
                throw new IllegalArgumentException("shipment identity, allocation or courier has competing owners");
            if (!value.terminal()) {
                var actorPrior = actors.putIfAbsent(value.execution().actorId(), value);
                var accountPrior = value.cargo() instanceof ShipmentCargo.Fungible cargo
                        ? carriedAccounts.putIfAbsent(cargo.carriedAccountId(), value) : null;
                for (var prior : java.util.stream.Stream.of(actorPrior, accountPrior).filter(Objects::nonNull).toList())
                    if (!TransportCargoExecution.shared(value) || !TransportCargoExecution.shared(prior)
                            || !value.execution().equals(prior.execution()) || !value.transportMissionId().equals(prior.transportMissionId())
                            || value.mobileContainerId().isEmpty() || !value.mobileContainerId().equals(prior.mobileContainerId())
                            || value.cargo() instanceof ShipmentCargo.Fungible a && prior.cargo() instanceof ShipmentCargo.Fungible b
                                && !a.carriedAccountId().equals(b.carriedAccountId()))
                        throw new IllegalArgumentException("shared cargo lacks one exact asset/mission/execution");
            }
        }
    }
    public ShipmentState(Map<SubjectId, Shipment> shipments) { this(shipments, Map.of()); }
    public static ShipmentState empty() { return new ShipmentState(Map.of(), Map.of()); }
    public ShipmentState admit(Shipment shipment) {
        if (shipments.containsKey(shipment.id()) || shipment.status() != Shipment.Status.AWAITING_LOAD
                || shipment.revision() != 1 || shipment.pendingPhysicalStep().isPresent() || shipment.reception().isPresent())
            throw new IllegalArgumentException("shipment admission needs one fresh declared obligation");
        var next = ImmutableLookupMap.withEntry(shipments, shipment.id(), shipment); return new ShipmentState(next, missions, accumulation);
    }
    public ShipmentState replace(Shipment previous, Shipment replacement) {
        if (!previous.equals(shipments.get(previous.id())) || !replacement.id().equals(previous.id())
                || !(replacement.reception().isPresent() && previous.status() == Shipment.Status.CARRYING
                    && previous.reception().isEmpty() && previous.unloaded(replacement.reception().orElseThrow()).equals(replacement)
                    || previous.cargo() instanceof ShipmentCargo.Individual && previous.reception().isPresent()
                        && replacement.status() == Shipment.Status.CARGO_DISPOSED && previous.receivedItemLost().equals(replacement)
                    || previous.reception().isPresent() && previous.acknowledged(previous.reception().orElseThrow().id()).equals(replacement)
                    || ShipmentStorageRetargeted.unbegun(previous) && !previous.receiver().containerId().equals(replacement.receiver().containerId())
                        && (replacement.cargo() instanceof ShipmentCargo.Fungible cargo
                            ? previous.retargetStorage(replacement.receiver(), cargo.receivingAccountId())
                            : previous.retargetIndividualStorage(replacement.receiver())).equals(replacement)
                    || (replacement.status() == previous.status()
                    ? replacement.pendingPhysicalStep().isPresent() && previous.prepare(replacement.pendingPhysicalStep().orElseThrow()).equals(replacement)
                    : previous.withStatus(replacement.status()).equals(replacement))))
            throw new IllegalArgumentException("shipment transition has a stale predecessor");
        var next = ImmutableLookupMap.withEntry(shipments, replacement.id(), replacement); return new ShipmentState(next, missions, accumulation);
    }
    public ShipmentState purchased(Shipment previous, ResourceClaimDelegation grant, Map<SubjectId, Integer> lots) {
        if (!previous.equals(shipments.get(previous.id())) || previous.status() != Shipment.Status.CARRYING
                || previous.pendingPhysicalStep().isPresent() || previous.reception().isPresent()
                || previous.authorization().kind() != ResourceClaimDelegation.Kind.GOODS_CONTRACT_SHIPMENT
                || grant.kind() != ResourceClaimDelegation.Kind.OWNED_GOODS_SHIPMENT
                || !grant.executorId().equals(previous.id()) || grant.authorizationRevision() != 1
                || previous.quantity() != lots.values().stream().reduce(0, Math::addExact))
            throw new IllegalArgumentException("paid pickup changed its exact carrying predecessor or quantity");
        var next = new LinkedHashMap<>(shipments);
        next.put(previous.id(), new Shipment(previous.id(), grant, previous.execution(), previous.sender(), previous.receiver(),
                previous.sourceAccountId(), previous.carriedAccountId(), previous.receivingAccountId(), previous.itemKind(), lots,
                previous.status(), Math.addExact(previous.revision(), 1), Optional.empty(), Optional.empty(),
                previous.transportMissionId(), previous.mobileContainerId()));
        return new ShipmentState(next, missions, accumulation);
    }
    public ShipmentState purchasedIndividual(Shipment previous, ResourceClaimDelegation grant, io.farfrontier.palemirror.frontier.v3.api.SubjectId buyer) {
        if (!previous.equals(shipments.get(previous.id())) || !(previous.cargo() instanceof ShipmentCargo.Individual cargo)
                || previous.status() != Shipment.Status.CARRYING || previous.pendingPhysicalStep().isPresent() || previous.reception().isPresent()
                || previous.authorization().kind() != ResourceClaimDelegation.Kind.GOODS_CONTRACT_SHIPMENT
                || grant.kind() != ResourceClaimDelegation.Kind.OWNED_GOODS_SHIPMENT
                || !grant.executorId().equals(previous.id()) || !grant.claimantId().equals(buyer) || grant.authorizationRevision() != 1)
            throw new IllegalArgumentException("individual purchase lacks its exact carrying predecessor");
        var next = new LinkedHashMap<>(shipments);
        next.put(previous.id(), new Shipment(previous.id(), grant, previous.execution(), previous.sender(), previous.receiver(),
                cargo.ownedBy(buyer), previous.status(), Math.addExact(previous.revision(), 1), Optional.empty(), Optional.empty(),
                previous.transportMissionId(), previous.mobileContainerId()));
        return new ShipmentState(next, missions, accumulation);
    }
    public ShipmentState cancelUnusedEffect(Shipment previous) {
        if (!previous.equals(shipments.get(previous.id()))) throw new IllegalArgumentException("stale shipment effect cancellation");
        var next = ImmutableLookupMap.withEntry(shipments, previous.id(), previous.withoutUnusedEffect());
        return new ShipmentState(next, missions, accumulation);
    }
    public ShipmentState returned(Shipment previous, Map<SubjectId, Integer> lots) {
        if (!previous.equals(shipments.get(previous.id()))) throw new IllegalArgumentException("stale returned shipment");
        var next = ImmutableLookupMap.withEntry(shipments, previous.id(), previous.returned(lots));
        return new ShipmentState(next, missions, accumulation);
    }
    public ShipmentState recallMission(TransportMission previous) {
        if (!previous.equals(missions.get(previous.id()))) throw new IllegalArgumentException("stale mission recall");
        var next = ImmutableLookupMap.withEntry(missions, previous.id(), previous.recallLoading());
        return new ShipmentState(shipments, next, accumulation);
    }
    public ShipmentState retire(SubjectId id, long revision) {
        Shipment current = shipments.get(id);
        if (current == null || !current.terminal() || current.revision() != revision || current.reception().isPresent())
            throw new IllegalArgumentException("only an exact terminal shipment can retire");
        if (missions.values().stream().anyMatch(m -> m.shipmentIds().contains(id)))
            throw new IllegalArgumentException("shipment retirement retains a transport mission reference");
        var next = ImmutableLookupMap.withoutEntry(shipments, id); return new ShipmentState(next, missions, accumulation);
    }
    public ShipmentState resume(Shipment previous, io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId successor) {
        if (!previous.equals(shipments.get(previous.id()))) throw new IllegalArgumentException("shipment resumption has a stale predecessor");
        var next = ImmutableLookupMap.withEntry(shipments, previous.id(), previous.resumed(successor)); return new ShipmentState(next, missions, accumulation);
    }
    public boolean holds(SubjectId claimId) {
        return shipments.values().stream().anyMatch(s -> !s.terminal() && s.authorization().claimId().equals(claimId));
    }
    public ShipmentState resumeManifest(java.util.List<Shipment> parcels,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId predecessor,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId successor) {
        var next = new LinkedHashMap<>(shipments);
        for (var parcel : parcels) if (!parcel.terminal()) {
            if (!parcel.equals(shipments.get(parcel.id())) || !parcel.execution().equals(predecessor)
                    || !TransportCargoExecution.shared(parcel)) throw new IllegalArgumentException("manifest resumption has stale parcel authority");
            next.put(parcel.id(), parcel.resumed(successor));
        }
        return new ShipmentState(next, missions, accumulation);
    }
    public ShipmentState admitMission(TransportMission mission) {
        if (missions.containsKey(mission.id()) || !mission.preparingSupplies() || mission.revision() != 1)
            throw new IllegalArgumentException("mission admission requires a fresh declaration");
        var next = ImmutableLookupMap.withEntry(missions, mission.id(), mission); return new ShipmentState(shipments, next, accumulation);
    }
    public ShipmentState advanceMission(TransportMission mission, TransportMission.Stage stage) {
        if (!mission.equals(missions.get(mission.id()))) throw new IllegalArgumentException("stale mission predecessor");
        var next = ImmutableLookupMap.withEntry(missions, mission.id(), mission.advance(stage)); return new ShipmentState(shipments, next, accumulation);
    }
    public ShipmentState replaceSupplies(TransportMission mission,
            io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionSupplyLoad supplies) {
        if (!mission.equals(missions.get(mission.id()))) throw new IllegalArgumentException("stale provisioning predecessor");
        var next = ImmutableLookupMap.withEntry(missions, mission.id(), mission.withSupplies(supplies));
        return new ShipmentState(shipments, next, accumulation);
    }
    public ShipmentState replaceSupplyPlan(TransportMission mission,
            io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionSupplyLoad supplies,
            java.util.Optional<SubjectId> budgetId) {
        if (!mission.equals(missions.get(mission.id()))) throw new IllegalArgumentException("stale provisioning predecessor");
        var next = ImmutableLookupMap.withEntry(missions, mission.id(), mission.replanSupplies(supplies,budgetId));
        return new ShipmentState(shipments, next, accumulation);
    }
    public ShipmentState abortLoadingMission(TransportMission mission) {
        if (!mission.equals(missions.get(mission.id()))) throw new IllegalArgumentException("stale loading-abort predecessor");
        var next = ImmutableLookupMap.withEntry(missions, mission.id(), mission.abortLoading());
        return new ShipmentState(shipments, next, accumulation);
    }
    public ShipmentState replaceReplenishment(TransportMission mission, java.util.Optional<UnitResourceTransfer> transfer) {
        if (!mission.equals(missions.get(mission.id()))) throw new IllegalArgumentException("stale replenishment predecessor");
        var next = ImmutableLookupMap.withEntry(missions, mission.id(), mission.withReplenishment(transfer));
        return new ShipmentState(shipments, next, accumulation);
    }
    public ShipmentState replaceReplenishment(TransportMission mission, java.util.Optional<UnitResourceTransfer> transfer, java.util.Optional<GoodsSpotPurchase> purchase) {
        if (!mission.equals(missions.get(mission.id()))) throw new IllegalArgumentException("stale replenishment predecessor");
        var next = ImmutableLookupMap.withEntry(missions, mission.id(), mission.withReplenishment(transfer, purchase));
        return new ShipmentState(shipments, next, accumulation);
    }
    public ShipmentState retireMission(TransportMission mission) {
        if (!mission.equals(missions.get(mission.id())) || mission.stage() != TransportMission.Stage.COMPLETE)
            throw new IllegalArgumentException("only an exact completed mission may retire");
        var next = new LinkedHashMap<>(missions); next.remove(mission.id());
        var retained = new LinkedHashMap<>(shipments);
        for (var id : mission.shipmentIds()) {
            var shipment = retained.get(id);
            if (shipment == null || !shipment.terminal() || shipment.reception().isPresent() || shipment.pendingPhysicalStep().isPresent()
                    || !shipment.transportMissionId().equals(java.util.Optional.of(mission.id())))
                throw new IllegalArgumentException("mission retirement retains unfinished shipment evidence");
            retained.remove(id);
        }
        return new ShipmentState(retained, next, accumulation);
    }
    public ShipmentState fundReplenishment(TransportMission mission, UnitResourceTransfer transfer, GoodsSpotPurchase purchase) {
        if (!mission.equals(missions.get(mission.id()))) throw new IllegalArgumentException("stale replenishment funding predecessor");
        var next = ImmutableLookupMap.withEntry(missions, mission.id(), mission.withFundedReplenishment(transfer, purchase));
        return new ShipmentState(shipments, next, accumulation);
    }
}
