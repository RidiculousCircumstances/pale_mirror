package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Map;
import java.util.Objects;

/** A bounded immutable preimage of an examined predicate, never a reservation. */
public record OwnerAdmissionEvidence(CanonicalOwnerId subject, long revision, String reason, Map<String, String> facts) {
    public OwnerAdmissionEvidence {
        Objects.requireNonNull(subject); Objects.requireNonNull(reason); facts = Map.copyOf(facts);
        if (revision < -1 || reason.isBlank() || reason.length() > 128 || facts.size() > 16
                || facts.entrySet().stream().anyMatch(entry -> entry.getKey().length() > 64 || entry.getValue().length() > 256))
            throw new IllegalArgumentException("unbounded admission evidence");
    }
}
