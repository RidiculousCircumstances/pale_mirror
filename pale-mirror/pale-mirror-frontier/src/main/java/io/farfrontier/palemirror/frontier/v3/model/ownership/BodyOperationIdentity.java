package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Shared exact body-request receipt identity, independent of the calling family. */
public final class BodyOperationIdentity {
    private BodyOperationIdentity() { }
    public static UUID of(CanonicalOwnerId body, CommandId command) {
        if (body.kind() != CanonicalOwnerId.Kind.PHYSICAL_EXECUTION) throw new IllegalArgumentException("body operation has another owner kind");
        return UUID.nameUUIDFromBytes((body.world().value() + "/" + body.subject().value() + "/" + command.value()).getBytes(StandardCharsets.UTF_8));
    }
}
