package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;
import java.util.UUID;

/** Immutable admission of one native world's namespace. Domain state remains in its individual owners. */
public record WorldRegistration(CanonicalOwnerId owner, UUID incarnation, long seed, String bootstrapSha256) {
    public WorldRegistration {
        Objects.requireNonNull(owner); Objects.requireNonNull(incarnation); Objects.requireNonNull(bootstrapSha256);
        if (owner.kind() != CanonicalOwnerId.Kind.WORLD_REGISTRATION || !bootstrapSha256.matches("[a-f0-9]{64}"))
            throw new IllegalArgumentException("world registration requires its declared owner and exact genesis digest");
    }
}
