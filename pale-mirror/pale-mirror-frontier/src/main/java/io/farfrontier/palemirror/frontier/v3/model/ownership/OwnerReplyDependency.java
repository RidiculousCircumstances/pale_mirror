package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;
import java.util.Set;

/** An actual process-local actor reply channel. The originating calculation
 * and Pekko reply address identify the request; no operation or reservation is
 * fabricated. A ready reply still needs domain interpretation. */
public record OwnerReplyDependency(CanonicalOwnerId producer, OwnerCalculationDependency origin,
        String phase, String replyAddress) implements OwnerDependency {
    public OwnerReplyDependency {
        Objects.requireNonNull(producer); Objects.requireNonNull(origin);
        Objects.requireNonNull(phase); Objects.requireNonNull(replyAddress);
        if (phase.isBlank() || phase.length() > 128 || replyAddress.isBlank() || replyAddress.length() > 2048)
            throw new IllegalArgumentException("actor reply requires its actual bounded channel identity");
    }
    @Override public Set<CanonicalOwnerId> producers() { return Set.of(producer); }
    public String resultKey() {
        return "owner-reply:" + producer.world().value() + "/" + producer.kind().name() + "/" + producer.subject().value()
                + "/" + origin.resultKey() + "/" + phase + "/" + replyAddress;
    }
}
