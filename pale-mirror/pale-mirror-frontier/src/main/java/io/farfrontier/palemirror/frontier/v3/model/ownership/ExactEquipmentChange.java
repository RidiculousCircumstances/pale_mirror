package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ExactItemStack;
import io.farfrontier.palemirror.frontier.v3.model.ShipmentEndpoint;
import java.util.Objects;

/** Reserving an exact stack grants no native pickup, activity admission or change of custody. */
public sealed interface ExactEquipmentChange permits ExactEquipmentChange.Reserve, ExactEquipmentChange.Release {
    CanonicalOwnerId target();
    OwnerOperationId operation();

    record Reserve(CanonicalOwnerId target, OwnerOperationId operation, long expectedRevision, ExactItemStack expectedItem,
            ResidentAuthorityChange.Acquire activity, ShipmentEndpoint source) implements ExactEquipmentChange {
        public Reserve {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(expectedItem);
            Objects.requireNonNull(activity); Objects.requireNonNull(source);
            if (target.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !target.subject().equals(expectedItem.id())
                    || !target.world().equals(activity.target().world()) || expectedRevision < 0
                    || operation.kind() != OwnerOperationId.Kind.EQUIPMENT_RESERVE
                    || !operation.producer().equals(activity.operation().producer())
                    || !source.settlementId().equals(expectedItem.economicOwnerId()))
                throw new IllegalArgumentException("equipment reservation lacks its exact item, activity producer or source declaration");
        }
    }
    record Release(CanonicalOwnerId target, OwnerOperationId operation, OwnerOperationId reservation) implements ExactEquipmentChange {
        public Release {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(reservation);
            if (target.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || operation.kind() != OwnerOperationId.Kind.EQUIPMENT_RELEASE
                    || reservation.kind() != OwnerOperationId.Kind.EQUIPMENT_RESERVE
                    || !operation.producer().equals(reservation.producer()) || operation.sequence() <= reservation.sequence())
                throw new IllegalArgumentException("equipment release lacks the reserving controller and exact earlier claim");
        }
    }
}
