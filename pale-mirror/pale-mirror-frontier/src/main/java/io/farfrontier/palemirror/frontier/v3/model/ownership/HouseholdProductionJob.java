package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.*;

/** Household-owned transport and attendance. The installed station alone owns
 * the processing clock; the stock owner alone owns every carried portion. */
public record HouseholdProductionJob(ResidentAuthorityChange.Acquire admission, ProductionStationSpec station, ProductionOperation operation,
        List<Trip> materials, Output output, SettlementActivityState.Stage stage, int trip, Phase phase, SurfaceAnchor returnTo,
        Optional<ResidentAuthorityChange.Release> release, long changedAt, long transitionSequence, Optional<Trip> refuelling) {
    public sealed interface Output permits Delivery, EquipmentDelivery { }
    public record Delivery(Trip trip) implements Output { public Delivery { Objects.requireNonNull(trip); } }
    public record EquipmentDelivery(CanonicalOwnerId target, ShipmentEndpoint.ProductionPort source, ShipmentEndpoint.Storage destination,
            Optional<ExactEquipmentChange.Reserve> reservation, Optional<ExactEquipmentChange> request) implements Output {
        public EquipmentDelivery {
            Objects.requireNonNull(source); Objects.requireNonNull(destination); Objects.requireNonNull(reservation); Objects.requireNonNull(request);
            if (target.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || source.port() != ActorContainerItemOrder.StationPort.OUTPUT
                    || !source.settlementId().equals(destination.settlementId())
                    || reservation.filter(value -> !value.target().equals(target) || !value.source().equals(source)).isPresent()
                    || request.filter(value -> !value.target().equals(target) || reservation.isEmpty()
                        || !(value instanceof ExactEquipmentChange.Reserve || value instanceof ExactEquipmentChange.Transfer
                            || value instanceof ColdEquipmentUse.Prepared || value instanceof ExactEquipmentChange.Release)).isPresent())
                throw new IllegalArgumentException("production delivery lost its exact item, output, warehouse or retained request");
        }
        public EquipmentDelivery progress(Optional<ExactEquipmentChange.Reserve> claim, Optional<ExactEquipmentChange> pending) {
            return new EquipmentDelivery(target, source, destination, claim, pending);
        }
    }
    public HouseholdProductionJob(ResidentAuthorityChange.Acquire admission, ProductionStationSpec station, ProductionOperation operation,
            List<Trip> materials, Trip output, SettlementActivityState.Stage stage, int trip, Phase phase, SurfaceAnchor returnTo,
            Optional<ResidentAuthorityChange.Release> release, long changedAt, long transitionSequence, Optional<Trip> refuelling) {
        this(admission, station, operation, materials, new Delivery(output), stage, trip, phase, returnTo, release, changedAt, transitionSequence, refuelling);
    }
    public enum Phase {
        TO_SOURCE(1), TAKE(2), TO_DESTINATION(3), PLACE(4), WORK(5);
        private final int tag;
        Phase(int tag) { this.tag = tag; }
        public int tag() { return tag; }
    }
    public record Trip(ActorContainerItemOrder take, ActorContainerItemOrder place) {
        public Trip {
            Objects.requireNonNull(take); Objects.requireNonNull(place);
            if (!(take.portion() instanceof ActorContainerItemOrder.Portion.Fungible from) || !(place.portion() instanceof ActorContainerItemOrder.Portion.Fungible to)
                    || take.direction() != ActorContainerItemOrder.Direction.TAKE || place.direction() != ActorContainerItemOrder.Direction.PLACE
                    || !take.actorId().equals(place.actorId()) || !take.ownerId().equals(place.ownerId()) || !take.actorSlot().equals(place.actorSlot())
                    || !from.destinationAccountId().equals(to.sourceAccountId()) || !from.destinationCustody().equals(to.sourceCustody())
                    || !from.itemKind().equals(to.itemKind()) || !from.lotQuantities().equals(to.lotQuantities()))
                throw new IllegalArgumentException("production trip lost its exact source, carried portion or deposit");
        }
    }
    public HouseholdProductionJob {
        Objects.requireNonNull(admission); Objects.requireNonNull(station); Objects.requireNonNull(operation); materials = List.copyOf(materials); Objects.requireNonNull(output);
        Objects.requireNonNull(stage); Objects.requireNonNull(phase); Objects.requireNonNull(returnTo); Objects.requireNonNull(release); Objects.requireNonNull(refuelling);
        if (admission.activity().kind() != ActorActivityKind.PRODUCTION || !operation.stationId().equals(station.id()) || !operation.orderId().equals(admission.successor().activityOwnerId())
                || materials.size() > 10 || trip < 0 || trip > materials.size() || changedAt < 0 || transitionSequence < 1
                || refuelling.isPresent() && (trip != materials.size() || phase == Phase.WORK)
                || phase == Phase.WORK && trip != materials.size() || release.isPresent() != (stage == SettlementActivityState.Stage.RELEASING)
                || release.filter(value -> !value.execution().equals(admission.successor())).isPresent())
            throw new IllegalArgumentException("production job lost its grant, station, trip cursor or terminal release");
        refuelling.ifPresent(value -> {
            if (!(value.place().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation endpoint)
                    || !endpoint.spec().equals(station) || endpoint.port() != ActorContainerItemOrder.StationPort.FUEL)
                throw new IllegalArgumentException("refuelling lost its actual fuel port");
        });
        for (var material : materials) if (!(material.place().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation endpoint)
                || !endpoint.spec().equals(station) || endpoint.port() != ActorContainerItemOrder.StationPort.INPUT && endpoint.port() != ActorContainerItemOrder.StationPort.FUEL)
            throw new IllegalArgumentException("production materials have a foreign machine destination");
        var transports = new ArrayList<>(materials); refuelling.ifPresent(transports::add);
        if (output instanceof Delivery delivery) transports.add(delivery.trip());
        for (var move : transports) {
            if (!move.take().actorId().equals(admission.target().subject()) || !move.take().ownerId().equals(admission.successor().activityOwnerId()))
                throw new IllegalArgumentException("production trip belongs to another worker or job");
        }
        if (output instanceof Delivery delivery && (!(delivery.trip().take().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation from)
                || !from.spec().equals(station) || from.port() != ActorContainerItemOrder.StationPort.OUTPUT))
            throw new IllegalArgumentException("production output has no explicit installed output port");
        if (output instanceof EquipmentDelivery delivery && (!delivery.target().subject().equals(operation.outputId()) || !delivery.target().world().equals(admission.target().world())
                || !delivery.source().spec().equals(station) || !(operation.initiator() instanceof ProductionOperation.SettlementInitiator initiator)
                || !delivery.source().settlementId().equals(initiator.settlementId())
                || operation.outputQuantity() != 1 || delivery.reservation().filter(value -> !value.activity().target().equals(admission.target())
                    || !value.activity().activity().owner().equals(admission.activity().owner())).isPresent()
                || delivery.request().filter(value -> !value.operation().producer().equals(admission.operation().producer())).isPresent()))
            throw new IllegalArgumentException("equipment work lost its declared delivery or producer");
    }
    public List<Trip> transports() {
        var result = new ArrayList<>(materials); refuelling.ifPresent(result::add);
        if (output instanceof Delivery delivery) result.add(delivery.trip());
        return List.copyOf(result);
    }
    private Trip delivery() {
        if (!(output instanceof Delivery delivery)) throw new IllegalArgumentException("individual output is collected through its exact owner");
        return delivery.trip();
    }
    public ActorContainerItemOrder interaction() {
        var current = refuelling.orElseGet(() -> trip < materials.size() ? materials.get(trip) : delivery());
        if (phase != Phase.TAKE && phase != Phase.PLACE) throw new IllegalArgumentException("production job is not interacting");
        return phase == Phase.TAKE ? current.take() : current.place();
    }
    public SurfaceAnchor target() {
        if (stage == SettlementActivityState.Stage.CLEARING || stage == SettlementActivityState.Stage.RELEASING) return returnTo;
        if (phase == Phase.WORK) return station.workerStation();
        if (output instanceof EquipmentDelivery delivery && trip == materials.size() && refuelling.isEmpty())
            return phase == Phase.TO_SOURCE || phase == Phase.TAKE ? delivery.source().station() : delivery.destination().station();
        var current = refuelling.orElseGet(() -> trip < materials.size() ? materials.get(trip) : delivery());
        return phase == Phase.TO_SOURCE || phase == Phase.TAKE ? current.take().station() : current.place().station();
    }
    public HouseholdProductionJob active(Phase next, int index, long tick) {
        return changed(SettlementActivityState.Stage.ACTIVE, next, index, Optional.empty(), refuelling, tick);
    }
    public HouseholdProductionJob equipment(EquipmentDelivery delivery, Phase next, long tick) {
        return new HouseholdProductionJob(admission, station, operation, materials, delivery, stage, trip, next, returnTo, release, tick,
                Math.incrementExact(transitionSequence), refuelling);
    }
    public HouseholdProductionJob clearing(long tick) { return changed(SettlementActivityState.Stage.CLEARING, phase, trip, Optional.empty(), refuelling, tick); }
    public HouseholdProductionJob releasing(ResidentAuthorityChange.Release request, long tick) {
        return changed(SettlementActivityState.Stage.RELEASING, phase, trip, Optional.of(request), refuelling, tick);
    }
    public HouseholdProductionJob resumed(ResidentAuthorityState.Grant grant, long tick) {
        return new HouseholdProductionJob(grant.request(), station, operation, materials, output, stage, trip, phase, returnTo, Optional.empty(), tick, Math.incrementExact(transitionSequence), refuelling);
    }
    public HouseholdProductionJob refuel(Trip delivery, long tick) {
        if (stage != SettlementActivityState.Stage.ACTIVE || phase != Phase.WORK || refuelling.isPresent()) throw new IllegalArgumentException("production is not awaiting a new fuel trip");
        return changed(stage, Phase.TO_SOURCE, trip, Optional.empty(), Optional.of(delivery), tick);
    }
    /** Only a confirmed unused TAKE may abandon a fuel trip; carried material is never discarded. */
    public HouseholdProductionJob refuelUnused(long tick) {
        if (refuelling.isEmpty() || phase != Phase.TAKE) throw new IllegalArgumentException("fuel trip has no unused pickup");
        return changed(SettlementActivityState.Stage.ACTIVE, Phase.WORK, trip, Optional.empty(), Optional.empty(), tick);
    }
    private HouseholdProductionJob changed(SettlementActivityState.Stage nextStage, Phase nextPhase, int nextTrip,
            Optional<ResidentAuthorityChange.Release> nextRelease, Optional<Trip> nextFuel, long tick) {
        return new HouseholdProductionJob(admission, station, operation, materials, output, nextStage, nextTrip, nextPhase, returnTo, nextRelease, tick,
                Math.incrementExact(transitionSequence), nextFuel);
    }
    public HouseholdProductionJob transferred(long tick) {
        if (phase == Phase.TAKE) return active(Phase.TO_DESTINATION, trip, tick);
        if (phase != Phase.PLACE) throw new IllegalArgumentException("production consequence has another interaction phase");
        if (refuelling.isPresent()) return changed(SettlementActivityState.Stage.ACTIVE, Phase.WORK, trip, Optional.empty(), Optional.empty(), tick);
        if (trip == materials.size()) return clearing(tick);
        return active(trip + 1 == materials.size() ? Phase.WORK : Phase.TO_SOURCE, trip + 1, tick);
    }
}
