package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute;
import io.farfrontier.palemirror.frontier.v3.model.supply.LocalHaul;
import java.util.*;

/** Courier relationship and cursor. Actual material and exact custody stay with
 * their existing owners. A suspended visit retains its cargo and request. */
public record LogisticsJob(ResidentAuthorityChange.Acquire admission, CanonicalOwnerId requester, SubjectId request,
        Cargo cargo, Phase phase, SurfaceAnchor returnTo, Optional<ResidentAuthorityChange.Release> release, long transition,
        Optional<EconomicResourceUse> economicUse, Optional<DeliveryObligation> obligation) {
    public LogisticsJob(ResidentAuthorityChange.Acquire admission, CanonicalOwnerId requester, SubjectId request, Cargo cargo, Phase phase,
            SurfaceAnchor returnTo, Optional<ResidentAuthorityChange.Release> release, long transition, Optional<EconomicResourceUse> economicUse) {
        this(admission, requester, request, cargo, phase, returnTo, release, transition, economicUse, Optional.empty());
    }
    public LogisticsJob(ResidentAuthorityChange.Acquire admission, CanonicalOwnerId requester, SubjectId request, Cargo cargo, Phase phase,
            SurfaceAnchor returnTo, Optional<ResidentAuthorityChange.Release> release, long transition) {
        this(admission, requester, request, cargo, phase, returnTo, release, transition, Optional.empty());
    }
    /** Worker matching, approach checks and optional trip consolidation are
     * caller-owned. The admitted identifiers and paired custody endpoints are
     * identical across native and detached dispatch. */
    public static LogisticsJob propose(CanonicalOwnerId controller, ResidentAuthorityState person, ActorLocation location,
            ResourceStockState stock, CargoDeliveryNeed selected, CargoDeliveryNeed currentNeed,
            ShipmentEndpoint source, ShipmentEndpoint receiver, SurfaceAnchor pickup, SurfaceAnchor destination,
            Optional<FungibleResourceCustodySupport.LotSelection> selection, java.util.function.UnaryOperator<CargoTrip> pickups) {
        var actor = person.owner().subject(); long sequence = person.acceptedSequences().getOrDefault(controller, 0L) + 1;
        var claim = new SubjectId("work:courier-" + actor.value().replace(':', '-') + "-" + sequence);
        var cargoAccount = new SubjectId("custody:courier-" + actor.value().replace(':', '-') + "-" + sequence);
        var admission = new ResidentAuthorityChange.Acquire(person.owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, sequence),
                person.generation(), Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, claim,
                    ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.COURIER).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        LogisticsJob.Cargo cargo;
        if (currentNeed.payload() instanceof CargoDeliveryNeed.Material material) {
            var pocket = ActorConsumables.freePocket(stock.resources(), actor).orElseThrow(); var portion = selection.orElseThrow(); var carried = new ResourceCustody.Actor(actor);
            var take = new ActorContainerItemOrder(claim, actor, ActorContainerItemOrder.Direction.TAKE,
                    new ActorContainerItemOrder.Portion.Fungible(portion.accountId(), source.custody(), cargoAccount, carried, Optional.empty(), material.kind(), portion.lotQuantities()),
                    source.pickupPort(), pickup, pocket, 2, 1);
            var place = new ActorContainerItemOrder(claim, actor, ActorContainerItemOrder.Direction.PLACE,
                    new ActorContainerItemOrder.Portion.Fungible(cargoAccount, carried, ContainerResourceAccounts.id((ResourceCustody.Container) receiver.custody()), receiver.custody(), Optional.empty(), material.kind(), portion.lotQuantities()),
                    receiver.receivingPort(), destination, pocket, 4, 1);
            var trip = new CargoTrip(take, place);
            cargo = new LogisticsJob.Materials(pickups.apply(trip));
        } else cargo = new LogisticsJob.Equipment(((CargoDeliveryNeed.Equipment) selected.payload()).item(), source.withStation(pickup), receiver.withStation(destination), Optional.empty(), Optional.empty());
        return new LogisticsJob(admission, selected.requester(), selected.id(), cargo, LogisticsJob.Phase.ADMITTING,
                location.supportingSurface(), Optional.empty(), 1).forObligation(selected.obligation());
    }

    public enum Phase {
        ADMITTING(1), TO_SOURCE(2), TAKE(3), TO_DESTINATION(4), PLACE(5), CLEARING(6), RELEASING(7);
        private final int tag; Phase(int tag) { this.tag = tag; } public int tag() { return tag; }
        public static Phase require(int tag) { for (var phase : values()) if (phase.tag == tag) return phase; throw new IllegalArgumentException("unknown logistics phase"); }
    }
    public sealed interface Cargo permits Materials, Equipment {
        SurfaceAnchor source(); SurfaceAnchor destination();
    }
    public record Materials(CargoTrip trip) implements Cargo {
        public Materials { Objects.requireNonNull(trip); }
        public SurfaceAnchor source() { return trip.take().station(); }
        public SurfaceAnchor destination() { return trip.place().station(); }
    }
    public record Equipment(CanonicalOwnerId item, ShipmentEndpoint pickup, ShipmentEndpoint receiving,
            Optional<ExactEquipmentChange.Reserve> reservation, Optional<ExactEquipmentChange> pending) implements Cargo {
        public Equipment {
            Objects.requireNonNull(item); Objects.requireNonNull(pickup); Objects.requireNonNull(receiving); Objects.requireNonNull(reservation); Objects.requireNonNull(pending);
            if (item.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !pickup.settlementId().equals(receiving.settlementId())
                    || reservation.filter(value -> !value.target().equals(item) || !value.source().equals(pickup)).isPresent()
                    || pending.filter(value -> !value.target().equals(item) || reservation.isEmpty()
                        || !(value instanceof ExactEquipmentChange.Reserve || value instanceof ExactEquipmentChange.Transfer
                            || value instanceof ColdEquipmentUse.Prepared || value instanceof ExactEquipmentChange.Release)).isPresent())
                throw new IllegalArgumentException("courier exact cargo lost its declared item or transfer");
        }
        public SurfaceAnchor source() { return pickup.station(); }
        public SurfaceAnchor destination() { return receiving.station(); }
        public Equipment progress(Optional<ExactEquipmentChange.Reserve> claim, Optional<ExactEquipmentChange> action) { return new Equipment(item, pickup, receiving, claim, action); }
    }
    public LogisticsJob {
        Objects.requireNonNull(economicUse); Objects.requireNonNull(obligation);
        if (obligation.filter(value -> !value.consumer().owner().equals(requester)).isPresent()) throw new IllegalArgumentException("foreign delivery obligation");
        if (economicUse.isPresent()) {
            if (!(cargo instanceof Materials material) || !(material.trip().place().portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)
                    || !economicUse.orElseThrow().producer().equals(requester) || !economicUse.orElseThrow().destination().equals(portion.destinationCustody())
                    || !economicUse.orElseThrow().item().equals(portion.itemKind())) throw new IllegalArgumentException("courier changed its economic assignment");
        }
        Objects.requireNonNull(admission); Objects.requireNonNull(requester); Objects.requireNonNull(request); Objects.requireNonNull(cargo);
        Objects.requireNonNull(phase); Objects.requireNonNull(returnTo); Objects.requireNonNull(release);
        if (admission.activity().kind() != ActorActivityKind.COURIER || admission.operation().producer().kind() != CanonicalOwnerId.Kind.LOGISTICS
                || !requester.world().equals(admission.target().world()) || transition < 1 || release.isPresent() != (phase == Phase.RELEASING)
                || release.filter(value -> !value.execution().equals(admission.successor())).isPresent()) throw new IllegalArgumentException("invalid courier declaration");
        if (cargo instanceof Materials material && (!material.trip().take().actorId().equals(admission.target().subject())
                || !material.trip().take().ownerId().equals(admission.successor().activityOwnerId()))) throw new IllegalArgumentException("cargo belongs to another courier job");
        if (cargo instanceof Equipment item && (!item.item().world().equals(admission.target().world())
                || item.reservation().filter(value -> !value.activity().target().equals(admission.target()) || !value.activity().activity().equals(admission.activity())).isPresent()
                || item.pending().filter(value -> !value.operation().producer().equals(admission.operation().producer())).isPresent()))
            throw new IllegalArgumentException("exact cargo has another activity owner");
    }
    public SubjectId actor() { return admission.target().subject(); }
    public SubjectId id() { return admission.successor().activityOwnerId(); }
    /** Once TAKE settles, current stock owns the remaining source balance;
     * the retained delivery manifest no longer promises a future withdrawal. */
    /** Forecast remaining local handling and travel from the current owner facts.
     * An admitted cold journey already has a clock. A segment that ends before
     * the job's target only proves its own remaining time; the onward leg is
     * still estimated with the same geometric policy as an unprepared trip. */
    public long forecastRemainingTicks(ActorBodyOwnerState body, long tick, double pace) {
        if (phase == Phase.RELEASING) return 1;
        long remaining = 0;
        SurfaceAnchor from = body.body().location().supportingSurface();
        var retained = body.travel().filter(travel -> travel.grant().execution().equals(admission.successor()))
                .map(ActorBodyTravel::journey).filter(TimedKnownRoute.class::isInstance).map(TimedKnownRoute.class::cast);
        if (retained.isPresent()) {
            var journey = retained.orElseThrow();
            remaining = Math.max(0, journey.arrivalTick() - tick);
            from = journey.route().getLast();
        }
        long distance = from.manhattanDistance(target());
        if (pendingPickup()) distance = Math.addExact(distance, cargo.source().manhattanDistance(cargo.destination()));
        return Math.addExact(remaining, Math.addExact(LocalHaul.walkTicks(distance, pace), pendingPickup() ? 2 : 1));
    }
    public boolean pendingPickup() { return phase == Phase.ADMITTING || phase == Phase.TO_SOURCE || phase == Phase.TAKE; }
    public ResidentAuthorityState.Grant grant() { return new ResidentAuthorityState.Grant(admission, admission.successor()); }
    public SurfaceAnchor target() { return switch (phase) {
        case ADMITTING, TO_SOURCE, TAKE -> cargo.source(); case TO_DESTINATION, PLACE -> cargo.destination(); case CLEARING, RELEASING -> returnTo;
    }; }
    public ActorContainerItemOrder interaction() {
        if (!(cargo instanceof Materials material) || phase != Phase.TAKE && phase != Phase.PLACE) throw new IllegalArgumentException("courier has no material interaction");
        return phase == Phase.TAKE ? material.trip().take() : material.trip().place();
    }
    public Optional<ActorContainerItemOrder.ContainerEndpoint.FungibleStation> assignedStationDelivery() {
        if (economicUse.isEmpty() || phase != Phase.TO_DESTINATION && phase != Phase.PLACE
                || !(cargo instanceof Materials material)
                || !(material.trip().place().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation station)) return Optional.empty();
        return Optional.of(station);
    }
    public boolean pendingDestination(CanonicalOwnerId producer, ResourceCustody destination, String kind) {
        if (!(destination instanceof ResourceCustody.Container)) return false;
        if (!requester.equals(producer) || phase == Phase.CLEARING || phase == Phase.RELEASING || !(cargo instanceof Materials material)) return false;
        var portion = (ActorContainerItemOrder.Portion.Fungible) material.trip().place().portion();
        return portion.destinationCustody().equals(destination) && portion.itemKind().equals(kind);
    }
    public LogisticsJob forObligation(Optional<DeliveryObligation> value) {
        if (obligation.isPresent() && !obligation.equals(value)) throw new IllegalArgumentException("cannot relabel a delivery's consuming intent");
        return new LogisticsJob(admission, requester, request, cargo, phase, returnTo, release, transition, economicUse, value);
    }
    public LogisticsJob allocated(EconomicResourceUse use) { return new LogisticsJob(admission, requester, request, cargo, phase, returnTo, release, transition, Optional.of(use), obligation); }
    public LogisticsJob abandonedAt(SurfaceAnchor position) {
        if (!pendingPickup()) throw new IllegalArgumentException("carried goods require their real delivery or return");
        return new LogisticsJob(admission, requester, request, cargo, Phase.CLEARING, position, Optional.empty(), transition + 1, economicUse, obligation);
    }
    public LogisticsJob advance(Phase next) { return new LogisticsJob(admission, requester, request, cargo, next, returnTo, Optional.empty(), transition + 1, economicUse, obligation); }
    LogisticsJob clearingAt(SurfaceAnchor target) {
        if (phase != Phase.CLEARING) throw new IllegalStateException("courier must finish transferring before changing its exit");
        return new LogisticsJob(admission, requester, request, cargo, phase, target, Optional.empty(), transition + 1, economicUse, obligation);
    }
    public LogisticsJob cargo(Cargo next, Phase nextPhase) {
        var retained = economicUse.filter(use -> next instanceof Materials material
                && material.trip().place().portion() instanceof ActorContainerItemOrder.Portion.Fungible portion
                && portion.destinationCustody().equals(use.destination()) && portion.itemKind().equals(use.item()));
        return new LogisticsJob(admission, requester, request, next, nextPhase, returnTo, Optional.empty(), transition + 1, retained, obligation);
    }
    public LogisticsJob releasing(ResidentAuthorityChange.Release value) { return new LogisticsJob(admission, requester, request, cargo, Phase.RELEASING, returnTo, Optional.of(value), transition + 1, economicUse, obligation); }
    public LogisticsJob resumed(ResidentAuthorityState.Grant grant) {
        if (!grant.controller().equals(admission.operation().producer()) || !grant.execution().actorId().equals(actor()) || !grant.execution().activityOwnerId().equals(id()))
            throw new IllegalArgumentException("foreign courier resumption");
        var next = cargo;
        if (cargo instanceof Equipment item && item.pending().isPresent()) throw new IllegalArgumentException("cannot replace an unsettled exact cargo request");
        // A reservation retains its original admission and ExactEquipmentState accepts the same borrower on resumption.
        return new LogisticsJob(grant.request(), requester, request, next, phase == Phase.RELEASING ? Phase.CLEARING : phase, returnTo, Optional.empty(), transition + 1, economicUse, obligation);
    }
}
