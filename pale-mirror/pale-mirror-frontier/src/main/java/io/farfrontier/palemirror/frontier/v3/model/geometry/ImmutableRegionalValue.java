package io.farfrontier.palemirror.frontier.v3.model.geometry;

import com.google.common.collect.Interner;
import com.google.common.collect.Interners;
import java.util.Objects;

/** Equal published regions share their immutable payload across readers. Full
 * equality is checked at publication; reads compare the shared representative.
 * Weak interning retains neither a world reader nor a parent geometry image. */
abstract class ImmutableRegionalValue<T> {
    private static final Interner<Payload> PAYLOADS = Interners.newWeakInterner();
    private static final class Payload {
        final Class<?> kind;
        final Object values;
        final int hash;

        Payload(Class<?> kind, Object values) {
            this.kind = kind;
            this.values = Objects.requireNonNull(values);
            hash = values.hashCode();
        }
        @Override public int hashCode() { return 31 * kind.hashCode() + hash; }
        @Override public boolean equals(Object other) {
            return this == other || other instanceof Payload value && kind == value.kind
                    && hash == value.hash && values.equals(value.values);
        }
    }
    final T values;
    final int hash;
    private final Payload payload;

    @SuppressWarnings("unchecked")
    ImmutableRegionalValue(T values) {
        payload = PAYLOADS.intern(new Payload(getClass(), values));
        this.values = (T) payload.values;
        hash = payload.hash;
    }
    @Override public final int hashCode() { return hash; }
    @Override public final boolean equals(Object other) {
        return this == other || other instanceof ImmutableRegionalValue<?> value && payload == value.payload;
    }
}
