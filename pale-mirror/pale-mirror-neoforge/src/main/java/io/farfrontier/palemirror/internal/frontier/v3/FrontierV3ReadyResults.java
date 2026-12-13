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

    FrontierV3ReadyResults(Set<Key> adopters, Set<Key> activities) {
        this.activities = Set.copyOf(activities);
        var all = new HashSet<>(adopters); all.addAll(activities); supported = Set.copyOf(all);
    }

    void adopt(int available, Supplier<Key> poll, Consumer<Key> accept, FrontierV3PhysicalTransitionBudget budget) {
        while (available-- > 0 && budget.tryStart()) {
            var owner = poll.get(); if (owner == null) break;
            if (!supported.contains(owner)) throw new IllegalStateException("unregistered ready owner: " + owner);
            accept.accept(owner);
            // Retain even when adoption spent the remaining budget. Another
            // domain's completed answer does not wait behind this continuation.
            requestCurrent(owner);
        }
    }

    void resume(BiConsumer<Key, FrontierV3PhysicalTransitionBudget> execute, FrontierV3PhysicalTransitionBudget budget) {
        int available = current.size();
        while (available-- > 0 && !current.isEmpty() && budget.tryStart()) {
            var owner = current.removeFirst(); queued.remove(owner);
            execute.accept(owner, budget);
        }
    }

    /** True means this registry has an activity adapter, including an already
     * queued key. A due activity needs no fictitious result-adoption round. */
    boolean requestCurrent(Key owner) {
        if (!activities.contains(owner)) return false;
        if (queued.add(owner)) current.addLast(owner);
        return true;
    }

    int pending() { return current.size(); }
}
