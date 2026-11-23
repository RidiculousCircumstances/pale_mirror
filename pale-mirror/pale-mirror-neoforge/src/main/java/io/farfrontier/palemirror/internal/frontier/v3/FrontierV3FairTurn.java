package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.Collection;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/** Ephemeral service order, never canonical progress or authority. One retained key per queue. */
final class FrontierV3FairTurn<Key extends Comparable<? super Key>> {
    private Key previous;
    private Key readyPrevious;
    private boolean ordinaryNext;
    private boolean admissionNext;

    /** Advances on an attempt, including a waiting/unknown item, not only on successful work. */
    <Value> Optional<Value> next(Collection<Value> candidates, Function<Value, Key> identity) {
        return next(candidates, identity, false);
    }

    /** A completed continuation gets an addressed turn without making discovery
     * depend on the completion stream becoming quiet. Each lane keeps its cursor. */
    <Value> Optional<Value> nextReady(Collection<Value> candidates, Function<Value, Key> identity,
                                     Predicate<Value> ready) {
        if (!ordinaryNext) {
            var completed = candidates.stream().filter(ready).toList();
            if (!completed.isEmpty()) {
                ordinaryNext = true;
                return next(completed, identity, true);
            }
        }
        ordinaryNext = false;
        return next(candidates, identity);
    }

    private <Value> Optional<Value> next(Collection<Value> candidates, Function<Value, Key> identity, boolean resumed) {
        Key prior = resumed ? readyPrevious : previous;
        Value first = null;
        Value after = null;
        Key firstKey = null;
        Key afterKey = null;
        for (Value candidate : candidates) {
            Key key = java.util.Objects.requireNonNull(identity.apply(candidate));
            if (firstKey == null || key.compareTo(firstKey) < 0) {
                first = candidate;
                firstKey = key;
            }
            if ((prior == null || key.compareTo(prior) > 0)
                    && (afterKey == null || key.compareTo(afterKey) < 0)) {
                after = candidate;
                afterKey = key;
            }
        }
        Value selected = after != null ? after : first;
        if (selected == null) return Optional.empty();
        if (resumed) readyPrevious = after != null ? afterKey : firstKey;
        else previous = after != null ? afterKey : firstKey;
        return Optional.of(selected);
    }

    /**
     * Alternate active work and admission attempts. A false admission result must mean no
     * attempt/mutation, so falling through may execute one active item within the same budget.
     */
    <Value> boolean run(Collection<Value> active, Function<Value, Key> identity,
                        Consumer<Value> execute, BooleanSupplier admit) {
        if (admissionNext || active.isEmpty()) {
            admissionNext = false;
            if (admit.getAsBoolean()) return true;
        }
        Optional<Value> selected = next(active, identity);
        if (selected.isEmpty()) return false;
        admissionNext = true;
        execute.accept(selected.orElseThrow());
        return true;
    }
}
