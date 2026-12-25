package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.FinancialReservation;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import java.util.Objects;

/** Money authority owns funds only. The consumer owns the business decision to
 * settle or cancel its exact hold; physical inventory is not copied here. */
public sealed interface FinanceChange permits FinanceChange.Hold, FinanceChange.Settle, FinanceChange.Cancel {
    CanonicalOwnerId target(); OwnerOperationId operation(); FinancialReservation reservation();
    record Hold(CanonicalOwnerId target, OwnerOperationId operation, FinancialReservation reservation) implements FinanceChange {
        public Hold { require(target, operation, reservation, OwnerOperationId.Kind.FINANCE_HOLD); }
    }
    record Settle(CanonicalOwnerId target, OwnerOperationId operation, FinancialReservation reservation, FixedScalar paid) implements FinanceChange {
        public Settle(CanonicalOwnerId target, OwnerOperationId operation, FinancialReservation reservation) { this(target, operation, reservation, reservation.amount()); }
        public Settle {
            require(target, operation, reservation, OwnerOperationId.Kind.FINANCE_SETTLE); Objects.requireNonNull(paid);
            if (paid.raw() < 0 || paid.compareTo(reservation.amount()) > 0) throw new IllegalArgumentException("settled invoice portion exceeds its exact money hold");
        }
    }
    record Cancel(CanonicalOwnerId target, OwnerOperationId operation, FinancialReservation reservation) implements FinanceChange {
        public Cancel { require(target, operation, reservation, OwnerOperationId.Kind.FINANCE_CANCEL); }
    }
    private static void require(CanonicalOwnerId target, OwnerOperationId operation, FinancialReservation reservation, OwnerOperationId.Kind kind) {
        Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(reservation);
        if (target.kind() != CanonicalOwnerId.Kind.FINANCE || operation.producer().kind() != CanonicalOwnerId.Kind.TRADE && operation.producer().kind() != CanonicalOwnerId.Kind.TRANSPORT
                || !target.world().equals(operation.producer().world()) || operation.kind() != kind
                || !operation.producer().subject().equals(reservation.payerId()) || reservation.budgetId().isPresent())
            throw new IllegalArgumentException("financial command lost its declared payer, consumer or own operation kind");
    }
}
