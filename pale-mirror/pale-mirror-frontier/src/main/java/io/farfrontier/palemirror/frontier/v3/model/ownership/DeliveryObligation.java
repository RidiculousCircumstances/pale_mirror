package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;

/** Requester-declared contribution of a delivery to an actual accepted intent.
 * The material manifest and stock owner retain custody and spending authority. */
public record DeliveryObligation(OwnerIntentReference consumer, Role role, String item, int quantity) {
    public enum Role { INPUT, FUEL, OUTPUT, EQUIPMENT, STORAGE }
    public DeliveryObligation {
        Objects.requireNonNull(consumer); Objects.requireNonNull(role); Objects.requireNonNull(item);
        if (item.isBlank() || quantity < 1 || quantity > 64) throw new IllegalArgumentException("invalid finite delivery obligation");
    }
    public DeliveryObligation quantity(int remaining) { return new DeliveryObligation(consumer, role, item, remaining); }
    public boolean samePurpose(DeliveryObligation other) {
        return consumer.equals(other.consumer) && role == other.role && item.equals(other.item);
    }
}
