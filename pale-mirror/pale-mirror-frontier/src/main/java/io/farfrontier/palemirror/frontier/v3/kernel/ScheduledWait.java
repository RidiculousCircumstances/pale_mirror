package io.farfrontier.palemirror.frontier.v3.kernel;

import java.util.Objects;

/** A completed owner calculation may park without a canonical transaction.
 * Activation installs disposable calculation subscriptions on the engine thread
 * after its exact action and read proof pass. It grants no native-effect authority.
 * Timed work retains its ordinary durable deadline. An owner may explicitly
 * expire its read proof earlier; the existing queue rebuilds that disposable
 * boundary on recovery without replacing the canonical action. */
public record ScheduledWait<S>(ScheduledHold<S> proof, Runnable activate) {
    public ScheduledWait {
        Objects.requireNonNull(proof, "owner wait proof");
        Objects.requireNonNull(activate, "owner wait activation");
    }
    public static <S> ScheduledWait<S> passive(ScheduledHold<S> proof) {
        return new ScheduledWait<>(proof, () -> { });
    }
}
