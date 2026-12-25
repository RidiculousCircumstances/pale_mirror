package io.farfrontier.palemirror.frontier.v3.model;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/** Opaque work receipts and planning invocation identifiers. A detached host
 * may supply its own stream for a synchronous run on one private thread. */
public final class DecisionIdentifiers {
    private static final ThreadLocal<Supplier<UUID>> SOURCE = new ThreadLocal<>();

    private DecisionIdentifiers() { }

    public static UUID next() {
        var source = SOURCE.get();
        return source == null ? UUID.randomUUID() : source.get();
    }

    public static void withSource(Supplier<UUID> source, Runnable run) {
        if (SOURCE.get() != null) throw new IllegalStateException("nested identity source");
        SOURCE.set(Objects.requireNonNull(source));
        try {
            run.run();
        } finally {
            SOURCE.remove();
        }
    }
}
