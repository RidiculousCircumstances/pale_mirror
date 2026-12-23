package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Server-thread delivery and retained service keys for a fixed owner registry.
 * Adopting a result never runs that owner's next physical/preparation portion.
 * The host supplies the existing shared tick budgets for the two services. */
final class FrontierV3ReadyResults<Key> {
    private final Set<Key> supported, activities;
    private final ArrayDeque<Key> current = new ArrayDeque<>();
    private final Set<Key> queued = new HashSet<>();
    private final java.util.function.Function<Key, String> diagnosticHome;
    private final java.util.Map<Key, Long> firstSignals;
    private final FrontierV3ReadyPressureDiagnostic pressure;

    FrontierV3ReadyResults(Set<Key> adopters, Set<Key> activities) {
        this(adopters, activities, null);
    }
    FrontierV3ReadyResults(Set<Key> adopters, Set<Key> activities, java.util.function.Function<Key, String> diagnosticHome) {
        this.diagnosticHome = diagnosticHome;
        firstSignals = diagnosticHome == null ? null : new java.util.HashMap<>();
        pressure = diagnosticHome == null ? null : new FrontierV3ReadyPressureDiagnostic();
        this.activities = Set.copyOf(activities);
        var all = new HashSet<>(adopters); all.addAll(activities); supported = Set.copyOf(all);
    }

    void adopt(int available, Supplier<Key> poll, Consumer<Key> accept, FrontierV3PhysicalTransitionBudget budget) {
        while (available-- > 0 && budget.tryStart()) {
            var owner = poll.get(); if (owner == null) break;
            adoptOne(owner, accept);
        }
    }

    void adoptOne(Key owner, Consumer<Key> accept) {
        if (!supported.contains(owner)) throw new IllegalStateException("unregistered ready owner: " + owner);
        accept.accept(owner);
        // Retain even when adoption spent the remaining budget. Another
        // domain's completed answer does not wait behind this continuation.
        requestCurrent(owner);
    }

    void resume(BiConsumer<Key, FrontierV3PhysicalTransitionBudget> execute, FrontierV3PhysicalTransitionBudget budget) {
        int available = current.size();
        while (available-- > 0 && !current.isEmpty() && budget.tryStart()) {
            var owner = current.removeFirst(); queued.remove(owner);
            if (pressure != null) pressure.taken(diagnosticHome.apply(owner), firstSignals.remove(owner), System.nanoTime());
            execute.accept(owner, budget);
        }
    }

    /** True means this registry has an activity adapter, including an already
     * queued key. A due activity needs no fictitious result-adoption round. */
    boolean requestCurrent(Key owner) {
        if (!activities.contains(owner)) return false;
        if (queued.add(owner)) {
            if (firstSignals != null) firstSignals.put(owner, System.nanoTime());
            current.addLast(owner);
        }
        return true;
    }

    int pending() { return current.size(); }
    java.util.Map<String, Object> diagnostic() {
        if (pressure == null) return java.util.Map.of();
        return pressure.snapshot(current, diagnosticHome, Object::toString, firstSignals::get, System.nanoTime());
    }
}
