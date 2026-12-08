package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** A bounded visit with one delivery and at most two distinct pickup stops. */
public record CargoTrip(ActorContainerItemOrder take, ActorContainerItemOrder place,
        Optional<ActorContainerItemOrder> following, Map<SubjectId, Integer> gathered) {
    public CargoTrip(ActorContainerItemOrder take, ActorContainerItemOrder place) {
        this(take, place, Optional.empty(), Map.of());
    }
    public CargoTrip {
        Objects.requireNonNull(take);
        Objects.requireNonNull(place);
        Objects.requireNonNull(following);
        gathered = Map.copyOf(gathered);
        if (!(place.portion() instanceof ActorContainerItemOrder.Portion.Fungible to)
                || place.direction() != ActorContainerItemOrder.Direction.PLACE || !compatible(take, place, to)
                || following.filter(next -> !compatible(next, place, to)
                    || next.containerEndpoint().containerId().equals(take.containerEndpoint().containerId())).isPresent()
                || !gathered.isEmpty() && following.isPresent()
                || gathered.values().stream().anyMatch(quantity -> quantity < 1))
            throw new IllegalArgumentException("cargo pickup and delivery differ in worker, slot, material or carrying account");
        var lots = new HashMap<>(gathered);
        material(take).lotQuantities().forEach((id, count) -> lots.merge(id, count, Math::addExact));
        following.ifPresent(next -> material(next).lotQuantities().forEach((id, count) -> lots.merge(id, count, Math::addExact)));
        if (lots.values().stream().mapToLong(Integer::longValue).sum() > 64
                || to.lotQuantities().entrySet().stream().anyMatch(entry -> lots.getOrDefault(entry.getKey(), 0) < entry.getValue()))
            throw new IllegalArgumentException("cargo trip delivers beyond the bounded gathered and planned lots");
    }
    private static boolean compatible(ActorContainerItemOrder take, ActorContainerItemOrder place, ActorContainerItemOrder.Portion.Fungible to) {
        return take.portion() instanceof ActorContainerItemOrder.Portion.Fungible from
                && take.direction() == ActorContainerItemOrder.Direction.TAKE
                && take.actorId().equals(place.actorId()) && take.ownerId().equals(place.ownerId()) && take.actorSlot().equals(place.actorSlot())
                && from.destinationAccountId().equals(to.sourceAccountId()) && from.destinationCustody().equals(to.sourceCustody())
                && from.itemKind().equals(to.itemKind());
    }
    static ActorContainerItemOrder.Portion.Fungible material(ActorContainerItemOrder order) {
        return (ActorContainerItemOrder.Portion.Fungible) order.portion();
    }
    public List<ActorContainerItemOrder> pendingStops() {
        return following.map(next -> List.of(take, next)).orElseGet(() -> List.of(take));
    }
    public CargoTrip withTake(ActorContainerItemOrder next) { return new CargoTrip(next, place, following, gathered); }
    public CargoTrip withPlace(ActorContainerItemOrder next) { return new CargoTrip(take, next, following, gathered); }
    public CargoTrip addPickup(ActorContainerItemOrder next) {
        if (following.isPresent() || !gathered.isEmpty()) throw new IllegalStateException("courier already has a second pickup");
        var delivery = material(place);
        var combined = new HashMap<>(delivery.lotQuantities());
        material(next).lotQuantities().forEach((id, count) -> combined.merge(id, count, Math::addExact));
        return new CargoTrip(take, placeWithLots(combined), Optional.of(next), Map.of());
    }
    CargoTrip advancePickup() {
        return new CargoTrip(following.orElseThrow(), place, Optional.empty(), material(take).lotQuantities());
    }
    private ActorContainerItemOrder placeWithLots(Map<SubjectId, Integer> lots) {
        var next = material(place);
        return place.withPortion(new ActorContainerItemOrder.Portion.Fungible(next.sourceAccountId(), next.sourceCustody(),
                next.destinationAccountId(), next.destinationCustody(), next.claimId(), next.itemKind(), lots, next.delegation()));
    }
    public CargoTrip firstOnly() {
        if (!gathered.isEmpty()) throw new IllegalStateException("first stop is already complete");
        return new CargoTrip(take, placeWithLots(material(take).lotQuantities()));
    }
    /** Resize an unadmitted manifest without discarding a still useful second
     * stop. Gathered cargo belongs to execution and cannot be resized here. */
    public CargoTrip limit(int quantity) {
        if (quantity < 1 || quantity > 64 || !gathered.isEmpty()) throw new IllegalArgumentException("invalid unadmitted cargo limit");
        if (material(place).quantity() <= quantity) return this;
        int left = quantity;
        var stops = new ArrayList<ActorContainerItemOrder>();
        var delivered = new LinkedHashMap<SubjectId, Integer>();
        for (var stop : pendingStops()) {
            var lots = new TreeMap<SubjectId, Integer>();
            for (var entry : new TreeMap<>(material(stop).lotQuantities()).entrySet()) {
                int count = Math.min(left, entry.getValue());
                if (count > 0) { lots.put(entry.getKey(), count); delivered.merge(entry.getKey(), count, Math::addExact); left -= count; }
            }
            if (!lots.isEmpty()) {
                var old = material(stop);
                stops.add(stop.withPortion(new ActorContainerItemOrder.Portion.Fungible(old.sourceAccountId(), old.sourceCustody(), old.destinationAccountId(),
                        old.destinationCustody(), old.claimId(), old.itemKind(), lots, old.delegation())));
            }
        }
        return new CargoTrip(stops.getFirst(), placeWithLots(delivered), stops.size() > 1 ? Optional.of(stops.get(1)) : Optional.empty(), Map.of());
    }
}
