package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.function.Supplier;

/** Bounded diagnostic comparison of complete decisions over the same immutable input. */
public final class ProductionCaptureParity {
    private static final ThreadLocal<Boolean> REFERENCE = new ThreadLocal<>();
    private ProductionCaptureParity() { }

    public static boolean reference() { return Boolean.TRUE.equals(REFERENCE.get()); }
    public static <T> T readReference(Supplier<T> comparison) {
        if (reference()) throw new IllegalStateException("invalid production capture comparison scope");
        REFERENCE.set(true);
        try { return comparison.get(); }
        finally { REFERENCE.remove(); }
    }
}
