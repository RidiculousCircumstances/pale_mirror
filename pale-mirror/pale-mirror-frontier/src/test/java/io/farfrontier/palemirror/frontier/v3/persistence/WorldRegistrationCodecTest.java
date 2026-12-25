package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.UncheckedIOException;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A malformed routing address must never recover as a fresh PostgreSQL world. */
class WorldRegistrationCodecTest {
    private static final CanonicalOwnerId OWNER = new CanonicalOwnerId(new WorldId("test:world"),
            CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:root"));
    @Test void retainedAddressIncludesIncarnationSeedAndGenesisAndRejectsPartialOrExtraBytes() {
        var value = new WorldRegistration(OWNER, UUID.randomUUID(), Long.MIN_VALUE, "0123456789abcdef".repeat(4));
        var bytes = WorldRegistrationCodec.encode(value);
        assertEquals(value, WorldRegistrationCodec.decode(bytes));
        assertThrows(UncheckedIOException.class, () -> WorldRegistrationCodec.decode(Arrays.copyOf(bytes, bytes.length - 1)));
        assertThrows(UncheckedIOException.class, () -> WorldRegistrationCodec.decode(Arrays.copyOf(bytes, bytes.length + 1)));
        bytes[0] = 0;
        assertThrows(UncheckedIOException.class, () -> WorldRegistrationCodec.decode(bytes));
        assertThrows(IllegalArgumentException.class, () -> WorldRegistrationCodec.decode(new byte[4097]));
    }
    @Test void aResidentOwnerOrInvalidGenesisCannotBecomeAWorldRegistration() {
        var resident = new CanonicalOwnerId(OWNER.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, OWNER.subject());
        assertThrows(IllegalArgumentException.class, () -> new WorldRegistration(resident, UUID.randomUUID(), 1, "a".repeat(64)));
        assertThrows(IllegalArgumentException.class, () -> new WorldRegistration(OWNER, UUID.randomUUID(), 1, "not-a-digest"));
    }
}
