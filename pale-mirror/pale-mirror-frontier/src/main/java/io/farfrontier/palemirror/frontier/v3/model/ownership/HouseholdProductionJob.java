package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.*;

/** Household-owned transport and attendance. The installed station alone owns
 * the processing clock; the stock owner alone owns every carried portion. */
public record HouseholdProductionJob(ResidentAuthorityChange.Acquire admission, ProductionStationSpec station, Work work,
        List<Trip> materials, Output output, SettlementActivityState.Stage stage, int trip, Phase phase, SurfaceAnchor returnTo,
        Optional<ResidentAuthorityChange.Release> release, long changedAt, long transitionSequence, Optional<Trip> refuelling, Optional<Maintenance> maintenance,
        Optional<MaterialReturn> materialReturn) {
    /** A separate obligation to retain and safely discharge previously taken
     * goods. No destination exists until a reachable receiver is observed. */
    public record MaterialReturn(Optional<ActorContainerItemOrder> placement) {
        public MaterialReturn { Objects.requireNonNull(placement); }
    }
    public HouseholdProductionJob(ResidentAuthorityChange.Acquire admission, ProductionStationSpec station, Work work,
            List<Trip> materials, Output output, SettlementActivityState.Stage stage, int trip, Phase phase, SurfaceAnchor returnTo,
            Optional<ResidentAuthorityChange.Release> release, long changedAt, long transitionSequence, Optional<Trip> refuelling, Optional<Maintenance> maintenance) {
        this(admission, station, work, materials, output, stage, trip, phase, returnTo, release, changedAt, transitionSequence, refuelling, maintenance, Optional.empty());
    }
    /** An approach is a promise, never physical input custody or a running clock. */
    public sealed interface Work permits AwaitingSupply, Processing { }
    public record AwaitingSupply(StationSupplyOrder order) implements Work {
        public AwaitingSupply { Objects.requireNonNull(order); if (order.maintenance().isPresent()) throw new IllegalArgumentException("repair requires its exact target admission"); }
    }
    public record Processing(ProductionOperation operation) implements Work { public Processing { Objects.requireNonNull(operation); } }
    public Optional<ProductionOperation> processing() { return work instanceof Processing value ? Optional.of(value.operation()) : Optional.empty(); }
    public Optional<StationSupplyOrder> awaitingSupply() { return work instanceof AwaitingSupply value ? Optional.of(value.order()) : Optional.empty(); }
    public ProductionOperation operation() { return processing().orElseThrow(() -> new IllegalStateException("station appointment has no bound operation")); }
    public ProductionRecipe.Id recipeId() { return work instanceof AwaitingSupply value ? value.order().recipe() : operation().recipeId(); }
    public io.farfrontier.palemirror.frontier.v3.api.SubjectId outputId() { return work instanceof AwaitingSupply value ? value.order().output() : operation().outputId(); }
    public static HouseholdProductionJob approaching(ResidentAuthorityChange.Acquire admission, ProductionStationSpec station,
            StationSupplyOrder order, SurfaceAnchor origin, long tick) {
        return new HouseholdProductionJob(admission, station, new AwaitingSupply(order), List.of(), new StationOutput(order.output()),
                SettlementActivityState.Stage.ADMITTING, 0, Phase.WORK, origin, Optional.empty(), tick, 1, Optional.empty(), Optional.empty());
    }
    public sealed interface Output permits Delivery, EquipmentDelivery, StationOutput { }
    public record StationOutput(io.farfrontier.palemirror.frontier.v3.api.SubjectId item) implements Output { public StationOutput { Objects.requireNonNull(item); } }
    /** Returning home retains the worker, not the released machine. */
    public boolean occupiesStation() { return materialReturn.isEmpty() && maintenance.filter(Maintenance::returning).isEmpty() && stage != SettlementActivityState.Stage.CLEARING && stage != SettlementActivityState.Stage.RELEASING; }
    public record Delivery(Trip trip) implements Output { public Delivery { Objects.requireNonNull(trip); } }
    public record EquipmentDelivery(CanonicalOwnerId target, ShipmentEndpoint source, ShipmentEndpoint destination,
            Optional<ExactEquipmentChange.Reserve> reservation, Optional<ExactEquipmentChange> request) implements Output {
        public EquipmentDelivery {
            Objects.requireNonNull(source); Objects.requireNonNull(destination); Objects.requireNonNull(reservation); Objects.requireNonNull(request);
            if (target.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY
                    || !source.settlementId().equals(destination.settlementId())
                    || reservation.filter(value -> !value.target().equals(target) || !value.source().equals(source)).isPresent()
                    || request.filter(value -> !value.target().equals(target) || reservation.isEmpty()
                        || !(value instanceof ExactEquipmentChange.Reserve || value instanceof ExactEquipmentChange.Transfer
                            || value instanceof ColdEquipmentUse.Prepared || value instanceof ExactEquipmentChange.Release
                            || value instanceof EquipmentMaintenance.Prepared || value instanceof EquipmentMaintenance.Applied || value instanceof EquipmentMaintenance.Cancelled)).isPresent())
                throw new IllegalArgumentException("production delivery lost its exact item, output, warehouse or retained request");
        }
        public EquipmentDelivery progress(Optional<ExactEquipmentChange.Reserve> claim, Optional<ExactEquipmentChange> pending) {
            return new EquipmentDelivery(target, source, destination, claim, pending);
        }
    }
    public record Maintenance(EquipmentDelivery transport, boolean delivered) {
        public Maintenance {
            Objects.requireNonNull(transport);
            if (!(transport.destination() instanceof ShipmentEndpoint.ProductionPort port && port.port() == ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET)
                    && !(transport.destination() instanceof ShipmentEndpoint.Storage && !delivered))
                throw new IllegalArgumentException("repair target has no declared maintenance or receiving destination");
        }
        public boolean returning() { return transport.destination() instanceof ShipmentEndpoint.Storage; }
    }
    public HouseholdProductionJob(ResidentAuthorityChange.Acquire admission, ProductionStationSpec station, ProductionOperation operation,
            List<Trip> materials, Output output, SettlementActivityState.Stage stage, int trip, Phase phase, SurfaceAnchor returnTo,
            Optional<ResidentAuthorityChange.Release> release, long changedAt, long transitionSequence, Optional<Trip> refuelling, Optional<Maintenance> maintenance) {
        this(admission, station, new Processing(operation), materials, output, stage, trip, phase, returnTo, release, changedAt, transitionSequence, refuelling, maintenance);
    }
    public HouseholdProductionJob(ResidentAuthorityChange.Acquire admission, ProductionStationSpec station, ProductionOperation operation,
            List<Trip> materials, Output output, SettlementActivityState.Stage stage, int trip, Phase phase, SurfaceAnchor returnTo,
            Optional<ResidentAuthorityChange.Release> release, long changedAt, long transitionSequence, Optional<Trip> refuelling) {
        this(admission, station, operation, materials, output, stage, trip, phase, returnTo, release, changedAt, transitionSequence, refuelling, Optional.empty());
    }
    public HouseholdProductionJob(ResidentAuthorityChange.Acquire admission, ProductionStationSpec station, ProductionOperation operation,
            List<Trip> materials, Trip output, SettlementActivityState.Stage stage, int trip, Phase phase, SurfaceAnchor returnTo,
            Optional<ResidentAuthorityChange.Release> release, long changedAt, long transitionSequence, Optional<Trip> refuelling) {
        this(admission, station, operation, materials, new Delivery(output), stage, trip, phase, returnTo, release, changedAt, transitionSequence, refuelling);
    }
    public enum Phase {
        TO_SOURCE(1), TAKE(2), TO_DESTINATION(3), PLACE(4), WORK(5), WAITING_ORDER(6), WAITING_RETURN(7), PARKING(8);
        private final int tag;
        Phase(int tag) { this.tag = tag; }
        public int tag() { return tag; }
    }
    public record Trip(ActorContainerItemOrder take, ActorContainerItemOrder place) {
        public Trip {
            new CargoTrip(take, place);
        }
    }
    public HouseholdProductionJob {
        Objects.requireNonNull(admission); Objects.requireNonNull(station); Objects.requireNonNull(work); materials = List.copyOf(materials); Objects.requireNonNull(output);
        Objects.requireNonNull(maintenance); Objects.requireNonNull(materialReturn); Objects.requireNonNull(stage); Objects.requireNonNull(phase); Objects.requireNonNull(returnTo); Objects.requireNonNull(release); Objects.requireNonNull(refuelling);
        var operation = work instanceof Processing value ? value.operation() : null;
        if (admission.activity().kind() != ActorActivityKind.PRODUCTION
                || operation != null && (!operation.stationId().equals(station.id()) || !operation.orderId().equals(admission.successor().activityOwnerId()))
                || work instanceof AwaitingSupply waiting && (!waiting.order().producer().subject().equals(station.id())
                    || !waiting.order().producer().world().equals(admission.target().world()) || !(output instanceof StationOutput)
                    || !materials.isEmpty() || refuelling.isPresent() || maintenance.isPresent() || phase != Phase.WORK)
                || materials.size() > 10 || trip < 0 || trip > materials.size() || changedAt < 0 || transitionSequence < 1
                || refuelling.isPresent() && (trip != materials.size() || phase == Phase.WORK)
                || phase == Phase.WORK && trip != materials.size() || release.isPresent() != (stage == SettlementActivityState.Stage.RELEASING)
                || release.filter(value -> !value.execution().equals(admission.successor())).isPresent())
            throw new IllegalArgumentException("production job lost its grant, station, trip cursor or terminal release");
        maintenance.ifPresent(value -> {
            if (operation == null || !(operation.inputCustody() instanceof ProductionOperation.RepairInput target) || !target.target().id().equals(value.transport().target().subject())
                    || !value.transport().target().world().equals(admission.target().world())
                    || value.transport().destination() instanceof ShipmentEndpoint.ProductionPort port && !port.spec().equals(station)
                    || value.returning() && !value.transport().destination().settlementId().equals(target.target().economicOwnerId()))
                throw new IllegalArgumentException("repair transport has another exact target or station");
        });
        refuelling.ifPresent(value -> {
            if (!(value.place().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation endpoint)
                    || !endpoint.spec().equals(station) || endpoint.port() != ActorContainerItemOrder.StationPort.FUEL)
                throw new IllegalArgumentException("refuelling lost its actual fuel port");
        });
        for (var material : materials) if (!(material.place().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation endpoint)
                || !endpoint.spec().equals(station) || endpoint.port() != ActorContainerItemOrder.StationPort.INPUT && endpoint.port() != ActorContainerItemOrder.StationPort.FUEL)
            throw new IllegalArgumentException("production materials have a foreign machine destination");
        if (output instanceof StationOutput value && (!value.item().equals(work instanceof AwaitingSupply waiting ? waiting.order().output() : operation.outputId()) || !materials.isEmpty() || refuelling.isPresent()))
            throw new IllegalArgumentException("station-attendance job cannot retain personal hauling");
        var transports = new ArrayList<>(materials); refuelling.ifPresent(transports::add);
        if (output instanceof Delivery delivery) transports.add(delivery.trip());
        for (var move : transports) {
            if (!move.take().actorId().equals(admission.target().subject()) || !move.take().ownerId().equals(admission.successor().activityOwnerId()))
                throw new IllegalArgumentException("production trip belongs to another worker or job");
        }
        if (phase == Phase.PARKING && (!(output instanceof StationOutput) || maintenance.isPresent() || operation == null))
            throw new IllegalArgumentException("station parking requires an independent attended operation");
        if (phase == Phase.WAITING_RETURN && materialReturn.isEmpty()) throw new IllegalArgumentException("return wait lost its cargo obligation");
        if (materialReturn.isPresent()) {
            var returning = materialReturn.orElseThrow();
            var original = refuelling.isPresent() ? refuelling.orElseThrow() : trip < materials.size() ? materials.get(trip) : output instanceof Delivery delivery ? delivery.trip() : null;
            if (original == null || work instanceof AwaitingSupply || maintenance.isPresent()
                    || phase != Phase.WAITING_RETURN && phase != Phase.TO_DESTINATION && phase != Phase.PLACE
                    || (phase == Phase.WAITING_RETURN) == returning.placement().isPresent())
                throw new IllegalArgumentException("return does not retain an exact material trip");
            returning.placement().ifPresent(place -> {
                new CargoTrip(original.take(), place);
                var portion = CargoTrip.material(place);
                if (!(place.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleContainer container)
                        || !portion.destinationCustody().equals(new ResourceCustody.Container(container.containerId()))
                        || !portion.destinationAccountId().equals(ContainerResourceAccounts.id((ResourceCustody.Container) portion.destinationCustody()))
                        || portion.claimId().isPresent() || portion.delegation().isPresent())
                    throw new IllegalArgumentException("material return requires ordinary storage custody");
            });
        }
        if (output instanceof Delivery delivery && (!(delivery.trip().take().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation from)
                || !from.spec().equals(station) || from.port() != ActorContainerItemOrder.StationPort.OUTPUT))
            throw new IllegalArgumentException("production output has no explicit installed output port");
        if (output instanceof EquipmentDelivery delivery && (operation == null || !delivery.target().subject().equals(operation.outputId()) || !delivery.target().world().equals(admission.target().world())
                || !(delivery.source() instanceof ShipmentEndpoint.ProductionPort port) || port.port() != ActorContainerItemOrder.StationPort.OUTPUT
                || !port.spec().equals(station) || !(delivery.destination() instanceof ShipmentEndpoint.Storage) || !(operation.initiator() instanceof ProductionOperation.SettlementInitiator initiator)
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
        if (materialReturn.isPresent()) {
            if (phase != Phase.PLACE) throw new IllegalArgumentException("material return is not placing");
            return materialReturn.orElseThrow().placement().orElseThrow();
        }
        var current = refuelling.orElseGet(() -> trip < materials.size() ? materials.get(trip) : delivery());
        if (phase != Phase.TAKE && phase != Phase.PLACE) throw new IllegalArgumentException("production job is not interacting");
        return phase == Phase.TAKE ? current.take() : current.place();
    }
    public SurfaceAnchor target() {
        if (stage == SettlementActivityState.Stage.CLEARING || stage == SettlementActivityState.Stage.RELEASING) return returnTo;
        if (materialReturn.isPresent()) return materialReturn.orElseThrow().placement().map(ActorContainerItemOrder::station).orElse(returnTo);
        if (maintenance.filter(value -> !value.delivered()).isPresent()) {
            var move = maintenance.orElseThrow().transport();
            return phase == Phase.TO_SOURCE || phase == Phase.TAKE ? move.source().station() : move.destination().station();
        }
        if (phase == Phase.WORK || phase == Phase.WAITING_ORDER || phase == Phase.PARKING) return station.workerStation();
        if (output instanceof EquipmentDelivery delivery && trip == materials.size() && refuelling.isEmpty())
            return phase == Phase.TO_SOURCE || phase == Phase.TAKE ? delivery.source().station() : delivery.destination().station();
        var current = refuelling.orElseGet(() -> trip < materials.size() ? materials.get(trip) : delivery());
        return phase == Phase.TO_SOURCE || phase == Phase.TAKE ? current.take().station() : current.place().station();
    }
    public io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder movementOrder() {
        return new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(admission.successor().activityOwnerId(), admission.successor().actorId(),
                stage == SettlementActivityState.Stage.CLEARING ? 200 : trip * 10L + phase.tag(), transitionSequence,
                List.of(target()), TraversalCapability.PEDESTRIAN,
                io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.EXACT_STATION);
    }
    public ActorContainerItemOrder movingMaterial() {
        if (phase != Phase.TO_SOURCE && phase != Phase.TO_DESTINATION) throw new IllegalStateException("production is not carrying or approaching material");
        if (materialReturn.isPresent()) return materialReturn.orElseThrow().placement().orElseThrow();
        var current = refuelling.orElseGet(() -> trip < materials.size() ? materials.get(trip) : delivery());
        return phase == Phase.TO_SOURCE ? current.take() : current.place();
    }
    public HouseholdProductionJob reapproachMaterial(SurfaceAnchor contact, long tick) {
        var current = movingMaterial();
        if (materialReturn.isPresent()) return returningTo(current.withStation(contact), tick);
        var prior = refuelling.orElseGet(() -> trip < materials.size() ? materials.get(trip) : delivery());
        var replacement = phase == Phase.TO_SOURCE ? new Trip(current.withStation(contact), prior.place()) : new Trip(prior.take(), current.withStation(contact));
        var nextMaterials = new ArrayList<>(materials);
        var nextFuel = refuelling;
        var nextOutput = output;
        if (refuelling.isPresent()) nextFuel = Optional.of(replacement);
        else if (trip < materials.size()) nextMaterials.set(trip, replacement);
        else nextOutput = new Delivery(replacement);
        return new HouseholdProductionJob(admission, station, work, nextMaterials, nextOutput, stage, trip, phase, returnTo,
                release, tick, Math.incrementExact(transitionSequence), nextFuel, maintenance);
    }
    public ActorContainerItemOrder originalPlacement() {
        return refuelling.orElseGet(() -> trip < materials.size() ? materials.get(trip) : delivery()).place();
    }
    public boolean materialTrip() {
        return maintenance.isEmpty() && (refuelling.isPresent() || trip < materials.size() || output instanceof Delivery)
                && (phase == Phase.TO_SOURCE || phase == Phase.TAKE || phase == Phase.TO_DESTINATION
                    || phase == Phase.PLACE || phase == Phase.WAITING_RETURN);
    }
    public HouseholdProductionJob waitingReturn(long tick) {
        if (!materialTrip())
            throw new IllegalStateException("material return requires a retained pickup");
        return new HouseholdProductionJob(admission, station, work, materials, output, SettlementActivityState.Stage.ACTIVE, trip, Phase.WAITING_RETURN,
                returnTo, Optional.empty(), tick, Math.incrementExact(transitionSequence), refuelling, maintenance,
                Optional.of(new MaterialReturn(Optional.empty())));
    }
    public HouseholdProductionJob returningTo(ActorContainerItemOrder placement, long tick) {
        if (materialReturn.isEmpty()) throw new IllegalStateException("no material return obligation");
        return new HouseholdProductionJob(admission, station, work, materials, output, stage, trip, Phase.TO_DESTINATION,
                returnTo, release, tick, Math.incrementExact(transitionSequence), refuelling, maintenance,
                Optional.of(new MaterialReturn(Optional.of(placement))));
    }
    public HouseholdProductionJob revisePlacement(Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, Integer> remaining, long tick) {
        if (phase != Phase.PLACE && phase != Phase.TO_DESTINATION) throw new IllegalStateException("no carried delivery");
        var current = phase == Phase.PLACE ? interaction() : movingMaterial();
        var portion = CargoTrip.material(current);
        var next = current.withPortion(new ActorContainerItemOrder.Portion.Fungible(portion.sourceAccountId(), portion.sourceCustody(),
                portion.destinationAccountId(), portion.destinationCustody(), portion.claimId(), portion.itemKind(), remaining, portion.delegation()));
        if (materialReturn.isPresent()) return returningTo(next, tick);
        var tripToReplace = refuelling.orElseGet(() -> trip < materials.size() ? materials.get(trip) : delivery());
        var replacement = new Trip(tripToReplace.take(), next);
        var nextMaterials = new ArrayList<>(materials);
        var fuel = refuelling;
        var nextOutput = output;
        if (fuel.isPresent()) fuel = Optional.of(replacement);
        else if (trip < materials.size()) nextMaterials.set(trip, replacement);
        else nextOutput = new Delivery(replacement);
        return new HouseholdProductionJob(admission, station, work, nextMaterials, nextOutput, stage, trip,
                Phase.TO_DESTINATION, returnTo, release, tick, Math.incrementExact(transitionSequence), fuel, maintenance);
    }

    public HouseholdProductionJob active(Phase next, int index, long tick) {
        return changed(SettlementActivityState.Stage.ACTIVE, next, index, Optional.empty(), refuelling, tick);
    }
    public HouseholdProductionJob equipment(EquipmentDelivery delivery, Phase next, long tick) {
        return new HouseholdProductionJob(admission, station, work, materials, maintenance.isPresent() ? output : delivery, stage, trip, next, returnTo, release, tick,
                Math.incrementExact(transitionSequence), refuelling, maintenance.map(value -> new Maintenance(delivery, value.delivered())));
    }
    public EquipmentDelivery equipmentTransport() { return maintenance.map(Maintenance::transport).orElseGet(() -> (EquipmentDelivery) output); }
    public HouseholdProductionJob targetDelivered(long tick) {
        var target = maintenance.orElseThrow();
        return new HouseholdProductionJob(admission, station, work, materials, output, stage, 0, materials.isEmpty() ? Phase.WORK : Phase.TO_SOURCE,
                returnTo, release, tick, Math.incrementExact(transitionSequence), refuelling, Optional.of(new Maintenance(target.transport(), true)));
    }
    public HouseholdProductionJob repaired(ProductionOperation completed, long tick) {
        if (!completed.transformed() || !completed.samePlan(operation()) || !(completed.inputCustody() instanceof ProductionOperation.RepairInput))
            throw new IllegalArgumentException("repair output lost its completed same-item operation");
        return new HouseholdProductionJob(admission, station, completed, materials, output, stage, trip, phase, returnTo, release, tick,
                Math.incrementExact(transitionSequence), refuelling, maintenance);
    }
    public HouseholdProductionJob maintenanceReleased(long tick) {
        return new HouseholdProductionJob(admission, station, work, materials, output, stage, trip, Phase.WORK, returnTo, release, tick,
                Math.incrementExact(transitionSequence), refuelling, Optional.empty());
    }
    public HouseholdProductionJob clearing(long tick) { return changed(SettlementActivityState.Stage.CLEARING, phase, trip, Optional.empty(), refuelling, tick); }
    /** Attendance has no personal cargo to return. Release at the workplace;
     * the independent logistics owner retains the completed output. */
    public HouseholdProductionJob attendanceCompleted(long tick) {
        if (!(output instanceof StationOutput) || stage != SettlementActivityState.Stage.ACTIVE || (phase != Phase.WORK && phase != Phase.WAITING_ORDER) || maintenance.isPresent())
            throw new IllegalArgumentException("only station attendance can release at its workplace");
        return new HouseholdProductionJob(admission, station, work, materials, output, SettlementActivityState.Stage.CLEARING,
                trip, phase, station.workerStation(), Optional.empty(), tick, Math.incrementExact(transitionSequence), refuelling, maintenance);
    }
    public HouseholdProductionJob supplied(ProductionOperation bound, long tick) {
        var order = awaitingSupply().orElseThrow();
        if (stage != SettlementActivityState.Stage.ACTIVE || phase != Phase.WORK || !bound.outputId().equals(order.output())
                || !bound.recipeId().equals(order.recipe()) || bound.progress().isPresent() || bound.transformed())
            throw new IllegalArgumentException("supplied appointment changed its order or already owns work");
        return new HouseholdProductionJob(admission, station, bound, materials, output, stage, trip, Phase.WORK, returnTo,
                Optional.empty(), tick, Math.incrementExact(transitionSequence), refuelling, maintenance);
    }
    public HouseholdProductionJob waitingForOrder(long tick) {
        if (!(output instanceof StationOutput) || maintenance.isPresent() || processing().isEmpty())
            throw new IllegalArgumentException("only completed station attendance may await its next preparation");
        return changed(stage, Phase.WAITING_ORDER, trip, Optional.empty(), refuelling, tick);
    }
    public HouseholdProductionJob continuing(StationSupplyOrder next, long tick) {
        if (!(output instanceof StationOutput) || maintenance.isPresent() || stage != SettlementActivityState.Stage.ACTIVE)
            throw new IllegalArgumentException("only station attendance can continue its appointment");
        return new HouseholdProductionJob(admission, station, new AwaitingSupply(next), List.of(), new StationOutput(next.output()), stage,
                0, Phase.WORK, station.workerStation(), Optional.empty(), tick, Math.incrementExact(transitionSequence), Optional.empty(), Optional.empty());
    }
    public HouseholdProductionJob releasing(ResidentAuthorityChange.Release request, long tick) {
        return changed(SettlementActivityState.Stage.RELEASING, phase, trip, Optional.of(request), refuelling, tick);
    }
    public HouseholdProductionJob resumed(ResidentAuthorityState.Grant grant, long tick) {
        return new HouseholdProductionJob(grant.request(), station, work, materials, output,
                stage == SettlementActivityState.Stage.RELEASING ? SettlementActivityState.Stage.CLEARING : stage,
                trip, phase, returnTo, Optional.empty(), tick, Math.incrementExact(transitionSequence), refuelling, maintenance, materialReturn);
    }
    public HouseholdProductionJob refuelUnused(long tick) {
        if (refuelling.isEmpty() || phase != Phase.TAKE) throw new IllegalArgumentException("fuel trip has no unused pickup");
        return changed(SettlementActivityState.Stage.ACTIVE, Phase.WORK, trip, Optional.empty(), Optional.empty(), tick);
    }
    private HouseholdProductionJob changed(SettlementActivityState.Stage nextStage, Phase nextPhase, int nextTrip,
            Optional<ResidentAuthorityChange.Release> nextRelease, Optional<Trip> nextFuel, long tick) {
        return new HouseholdProductionJob(admission, station, work, materials, output, nextStage, nextTrip, nextPhase, returnTo, nextRelease, tick,
                Math.incrementExact(transitionSequence), nextFuel, maintenance, materialReturn);
    }
    public HouseholdProductionJob transferred(long tick) {
        if (phase == Phase.TAKE) return active(Phase.TO_DESTINATION, trip, tick);
        if (phase != Phase.PLACE) throw new IllegalArgumentException("production consequence has another interaction phase");
        if (materialReturn.isPresent()) return clearing(tick);
        if (refuelling.isPresent()) return changed(SettlementActivityState.Stage.ACTIVE, Phase.WORK, trip, Optional.empty(), Optional.empty(), tick);
        if (trip == materials.size()) return clearing(tick);
        return active(trip + 1 == materials.size() ? Phase.WORK : Phase.TO_SOURCE, trip + 1, tick);
    }
}
