package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.Collection;
import java.util.Objects;
import java.util.Optional;

/** Neutral delivery request. The requesting domain declares the complete route
 * policy and payload; logistics never needs its recipe, station job or role. */
public record CargoDeliveryNeed(CanonicalOwnerId requester, SubjectId id, Route route, Payload payload, Priority priority,
                                Optional<Timing> timing, Optional<DeliveryObligation> obligation) {
    public CargoDeliveryNeed(CanonicalOwnerId requester, SubjectId id, Route route, Payload payload, Priority priority, Optional<Timing> timing) {
        this(requester, id, route, payload, priority, timing, Optional.empty());
    }
    public enum Priority { ROUTINE, BLOCKING, LAST_INPUT }
    /** Requester-owned consumption dates. They guide service, never promise
     * arrival or grant access to stock. Basis identifies the consuming step. */
    public record Milestone(int quantity, long byTick) {
        public Milestone { if (quantity < 1 || quantity > 64 || byTick < 0) throw new IllegalArgumentException("invalid delivery milestone"); }
    }
    public record Timing(String basis, java.util.List<Milestone> milestones) {
        public Timing {
            Objects.requireNonNull(basis);
            milestones = java.util.List.copyOf(milestones);
            if (basis.isBlank() || basis.length() > 512 || milestones.isEmpty() || milestones.size() > 64) throw new IllegalArgumentException("invalid delivery dates");
            for (int i = 1; i < milestones.size(); i++)
                if (milestones.get(i).quantity() <= milestones.get(i - 1).quantity() || milestones.get(i).byTick() < milestones.get(i - 1).byTick())
                    throw new IllegalArgumentException("delivery milestones must advance quantity and preserve time order");
        }
        public long usefulByTick() { return milestones.getFirst().byTick(); }
        public long remainderByTick() { return milestones.get(Math.min(1, milestones.size() - 1)).byTick(); }
        public long byTick(int quantity) {
            return milestones.stream().filter(point -> point.quantity() >= quantity).findFirst().orElseThrow().byTick();
        }
        Timing remaining(int committed) { return new Timing(basis, milestones.stream().filter(point -> point.quantity() > committed)
                .map(point -> new Milestone(point.quantity() - committed, point.byTick())).toList()); }
    }
    public CargoDeliveryNeed(CanonicalOwnerId requester, SubjectId id, Route route, Payload payload, Priority priority) {
        this(requester, id, route, payload, priority, Optional.empty());
    }
    public CargoDeliveryNeed scheduled(Timing value) { return new CargoDeliveryNeed(requester, id, route, payload, priority, Optional.of(value), obligation); }
    public CargoDeliveryNeed forObligation(DeliveryObligation value) { return new CargoDeliveryNeed(requester, id, route, payload, priority, timing, Optional.of(value)); }
    public CargoDeliveryNeed(CanonicalOwnerId requester, SubjectId id, Route route, Payload payload, boolean unblocksWork) {
        this(requester, id, route, payload, unblocksWork ? Priority.BLOCKING : Priority.ROUTINE);
    }
    public boolean unblocksWork() { return priority != Priority.ROUTINE; }
    public CargoDeliveryNeed(CanonicalOwnerId requester, SubjectId id, Route route, Payload payload) {
        this(requester, id, route, payload, false);
    }
    /** Current material deficit, less manifests already committed to this port.
     * A fungible collection covers its source only until the pickup. */
    public Optional<CargoDeliveryNeed> remainingAfter(Collection<LogisticsJob> jobs) {
        return remainingAfter(jobs, ResourceAllocationState.fresh());
    }
    public Optional<CargoDeliveryNeed> remainingAfter(Collection<LogisticsJob> jobs, ResourceAllocationState allocations) {
        var destination = materialDestination();
        if (fungibleCollection()) return jobs.stream().anyMatch(job -> job.pendingPickup() && indivisibleCoveredBy(job)) ? Optional.empty() : Optional.of(this);
        if (destination.isEmpty()) return jobs.stream().anyMatch(this::indivisibleCoveredBy) ? Optional.empty() : Optional.of(this);
        var material = (Material) payload;
        long committed = jobs.stream().filter(job -> job.pendingDestination(requester, destination.orElseThrow(), material.kind()))
                .filter(this::sameObligation)
                .filter(job -> job.economicUse().map(allocations::retainsDelivery).orElse(true))
                .map(job -> (LogisticsJob.Materials) job.cargo())
                .mapToLong(cargo -> ((ActorContainerItemOrder.Portion.Fungible) cargo.trip().place().portion()).lotQuantities().values().stream().mapToLong(Integer::longValue).sum()).sum();
        if (committed >= material.quantity()) return Optional.empty();
        int remaining = Math.toIntExact(material.quantity() - committed);
        var dates = timing.map(value -> value.remaining(Math.toIntExact(committed)));
        int useful = dates.map(value -> value.milestones().getFirst().quantity())
                .orElseGet(() -> Math.toIntExact(Math.max(1, material.usefulQuantity() - committed)));
        return Optional.of(new CargoDeliveryNeed(requester, id, route, new Material(material.kind(), remaining, useful),
                committed >= material.usefulQuantity() ? Priority.ROUTINE : priority,
                dates, obligation.map(value -> value.quantity(remaining))));
    }
    public boolean fungibleCollection() {
        return route instanceof Collect && payload instanceof Material;
    }
    boolean acceptsCollection(LogisticsJob job) {
        return route instanceof Collect collect && payload instanceof Material material && job.requester().equals(requester)
                && sameObligation(job)
                && job.request().equals(id) && job.cargo() instanceof LogisticsJob.Materials cargo
                && cargo.trip().following().isEmpty() && cargo.trip().gathered().isEmpty()
                && CargoTrip.material(cargo.trip().take()).sourceCustody().equals(collect.pickup().custody())
                && CargoTrip.material(cargo.trip().take()).itemKind().equals(material.kind())
                && CargoTrip.material(cargo.trip().take()).quantity() <= material.quantity();
    }
    public java.util.Optional<ResourceCustody> materialDestination() {
        var destination = route instanceof Supply supply ? supply.receiving() : route instanceof Relocate move ? move.receiving() : null;
        return payload instanceof Material && destination != null && destination.custody() instanceof ResourceCustody.Container container
                ? java.util.Optional.of(container) : java.util.Optional.empty();
    }
    /** An unadmitted partial manifest still belongs to this exact current request. */
    public boolean acceptsPart(LogisticsJob job) {
        if (!job.requester().equals(requester) || !job.request().equals(id) || !(payload instanceof Material material)
                || !sameObligation(job)
                || !(job.cargo() instanceof LogisticsJob.Materials cargo) || materialDestination().isEmpty()) return false;
        var place = CargoTrip.material(cargo.trip().place());
        int planned = cargo.trip().pendingStops().stream().map(CargoTrip::material).mapToInt(ActorContainerItemOrder.Portion.Fungible::quantity).sum();
        return cargo.trip().gathered().isEmpty() && place.destinationCustody().equals(materialDestination().orElseThrow())
                && place.itemKind().equals(material.kind()) && place.quantity() == planned && planned <= material.quantity()
                && (!(route instanceof Relocate move) || cargo.trip().following().isEmpty()
                        && CargoTrip.material(cargo.trip().take()).sourceCustody().equals(move.pickup().custody()));
    }
    private boolean indivisibleCoveredBy(LogisticsJob job) {
        if (!sameObligation(job)) return false;
        if (job.requester().equals(requester) && job.request().equals(id)) return true;
        return payload instanceof Equipment item && job.cargo() instanceof LogisticsJob.Equipment carried && item.item().equals(carried.item());
    }
    public boolean sameObligation(LogisticsJob job) {
        return obligation.isEmpty() || job.obligation().filter(obligation.orElseThrow()::samePurpose).isPresent();
    }
    public sealed interface Route permits Supply, Collect, Drain, Relocate { SubjectId home(); }
    public record Supply(ShipmentEndpoint receiving) implements Route {
        public Supply { Objects.requireNonNull(receiving); }
        public SubjectId home() { return receiving.settlementId(); }
    }
    public record Collect(ShipmentEndpoint pickup) implements Route {
        public Collect { Objects.requireNonNull(pickup); }
        public SubjectId home() { return pickup.settlementId(); }
    }
    /** An accumulating worksite sends surplus to an ordinary warehouse. */
    public record Drain(ShipmentEndpoint pickup) implements Route {
        public Drain { Objects.requireNonNull(pickup); }
        public SubjectId home() { return pickup.settlementId(); }
    }
    public record Relocate(ShipmentEndpoint pickup, ShipmentEndpoint receiving) implements Route {
        public Relocate { if (!pickup.settlementId().equals(receiving.settlementId())) throw new IllegalArgumentException("foreign cargo receiver"); }
        public SubjectId home() { return pickup.settlementId(); }
    }
    public sealed interface Payload permits Material, Equipment { }
    /** Useful quantity releases the consumer's next step; quantity also includes
     * its replenishment buffer. Both are advisory, never stock authority. */
    public record Material(String kind, int quantity, int usefulQuantity) implements Payload {
        public Material(String kind, int quantity) { this(kind, quantity, quantity); }
        public Material { Objects.requireNonNull(kind); if (kind.isBlank() || quantity < 1 || quantity > 64
                || usefulQuantity < 1 || usefulQuantity > quantity) throw new IllegalArgumentException("invalid cargo/useful quantity"); }
    }
    public record Equipment(CanonicalOwnerId item) implements Payload {
        public Equipment { if (item.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY) throw new IllegalArgumentException("cargo is not an exact item"); }
    }
    public CargoDeliveryNeed {
        Objects.requireNonNull(obligation);
        if (obligation.filter(value -> !value.consumer().owner().equals(requester)
                || payload instanceof Material material && (!value.item().equals(material.kind()) || value.quantity() != material.quantity())
                || payload instanceof Equipment && value.quantity() != 1).isPresent())
            throw new IllegalArgumentException("delivery obligation differs from its declared requester or quantity");
        Objects.requireNonNull(timing);
        Objects.requireNonNull(priority);
        Objects.requireNonNull(requester); Objects.requireNonNull(id); Objects.requireNonNull(route); Objects.requireNonNull(payload);
        if (timing.isPresent() && (!(payload instanceof Material material)
                || timing.orElseThrow().milestones().getFirst().quantity() != material.usefulQuantity()
                || timing.orElseThrow().milestones().getLast().quantity() != material.quantity()))
            throw new IllegalArgumentException("delivery dates differ from the requested material quantities");
        if (payload instanceof Equipment item && !item.item().world().equals(requester.world())) throw new IllegalArgumentException("foreign exact cargo");
    }
}
