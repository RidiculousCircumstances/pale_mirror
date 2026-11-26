package io.farfrontier.palemirror.frontier.v3.kernel;

import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Volatile execution capacity, never a game rule or an external-result wait.
 * Algorithms checkpoint before advancing their own retained cursor. The pure
 * host supplies only the operation bound; a native host can additionally revoke
 * the current CPU grant. No clock enters canonical state or decision inputs. */
public final class PreparationSliceBudget {
    private static final BooleanSupplier UNRESTRICTED = () -> true;
    private static final ThreadLocal<BooleanSupplier> GRANT = new ThreadLocal<>();
    private final BooleanSupplier grant;
    private int remaining;
    private boolean first = true;

    private PreparationSliceBudget(int operations,BooleanSupplier grant) {
        if (operations < 1) throw new IllegalArgumentException("slice operation bound must be positive");
        remaining = operations;
        this.grant = grant;
    }
    public static PreparationSliceBudget bounded(int operations) {
        var current = GRANT.get();
        return new PreparationSliceBudget(operations,current == null ? UNRESTRICTED : current);
    }
    /** Whether the host has explicitly leased CPU to this calculation thread.
     * Merely replaying detached reads on the owner does not grant computation. */
    public static boolean hasGrant() { return GRANT.get() != null; }
    /** Legacy synchronous entry points cannot suspend their caller. */
    public static PreparationSliceBudget inline() { return new PreparationSliceBudget(Integer.MAX_VALUE,UNRESTRICTED); }
    /** Non-consuming check for composed cursors. Only the child that actually
     * advances its saved state consumes the first guaranteed checkpoint. */
    public boolean hasCapacity() { return remaining > 0 && (first || grant.getAsBoolean()); }
    public boolean tryAcquire() {
        // One checkpoint always advances: an expensive prefix must not consume
        // every renewed grant before the retained cursor can move at all.
        if (remaining == 0 || !first && !grant.getAsBoolean()) return false;
        first = false;
        remaining--;
        return true;
    }
    /** Binding is lexical and thread-confined, including exceptional return and
     * nested preparation. A resumed algorithm obtains a new budget each slice. */
    public static Scope bind(BooleanSupplier grant) {
        var previous = GRANT.get();
        GRANT.set(Objects.requireNonNull(grant));
        return () -> { if (previous == null) GRANT.remove(); else GRANT.set(previous); };
    }
    @FunctionalInterface public interface Scope extends AutoCloseable {
        @Override void close();
    }
}
