package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;
import java.util.Optional;

/** A bounded owner transition, not a second store of the operation's state.
 * Domains supply their own change and dependency; the caller retains the
 * execution identity and connects the dependency to its existing wakeup. */
public sealed interface OwnerReviewOutcome<C, D> {
    record Changed<C, D>(C value) implements OwnerReviewOutcome<C, D> {
        public Changed { Objects.requireNonNull(value); }
    }
    record Awaiting<C, D>(D value) implements OwnerReviewOutcome<C, D> {
        public Awaiting { Objects.requireNonNull(value); }
    }
    record Superseded<C, D>(String reason) implements OwnerReviewOutcome<C, D> {
        public Superseded { if (Objects.requireNonNull(reason).isBlank()) throw new IllegalArgumentException("empty supersession reason"); }
    }
    default Optional<C> change() {
        return this instanceof Changed<C, D> changed ? Optional.of(changed.value()) : Optional.empty();
    }
    default Optional<D> dependency() {
        return this instanceof Awaiting<C, D> awaiting ? Optional.of(awaiting.value()) : Optional.empty();
    }
    static <C, D> OwnerReviewOutcome<C, D> changed(C change) { return new Changed<>(change); }
    static <C, D> OwnerReviewOutcome<C, D> awaiting(D dependency) { return new Awaiting<>(dependency); }
    static <C, D> OwnerReviewOutcome<C, D> superseded(String reason) { return new Superseded<>(reason); }
}
