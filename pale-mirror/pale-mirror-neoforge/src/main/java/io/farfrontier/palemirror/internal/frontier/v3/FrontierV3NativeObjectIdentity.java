package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.nbt.*;
import java.util.UUID;

/** Persistent identity of a native object, independent of its job/authority owner.
 * This is not an operation receipt or a disk acknowledgement. */
final class FrontierV3NativeObjectIdentity {
    static final String LIFETIME = "pm_v3_native_object_identity";
    private FrontierV3NativeObjectIdentity() { }
    static long lifetime(CompoundTag persistent) {
        if (!persistent.contains(LIFETIME)) {
            long value;
            do { value = UUID.randomUUID().getLeastSignificantBits() & Long.MAX_VALUE; } while (value == 0);
            persistent.putLong(LIFETIME, value);
        }
        if (!persistent.contains(LIFETIME, Tag.TAG_LONG) || persistent.getLong(LIFETIME) < 1)
            throw new IllegalStateException("invalid native operation lifetime");
        return persistent.getLong(LIFETIME);
    }
}
