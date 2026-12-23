package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Persistent equal-share service order for a fixed registry of independent areas.
 * Credits are elapsed server-thread nanoseconds, never a separate tick allowance. */
final class FrontierV3DeficitTurn<Area> {
    private final long quantum;
    private final Map<Area, State> states = new HashMap<>();
    private ArrayDeque<State> active = new ArrayDeque<>();
    private ArrayDeque<State> visited = new ArrayDeque<>();
    private long round = 1;
    private final class State {
        final Area area;
        long credit, lastGrant, lastVisit, chargedNanos, attempts;
        boolean queued;
        State(Area area) { this.area = area; }
    }

    FrontierV3DeficitTurn(Collection<Area> registered, long quantum) {
        if (quantum <= 0 || quantum > Long.MAX_VALUE / 3) throw new IllegalArgumentException("invalid service quantum");
        this.quantum = quantum;
        for (var area : registered) {
            Objects.requireNonNull(area);
            if (states.putIfAbsent(area, new State(area)) != null) throw new IllegalArgumentException("duplicate area");
        }
    }

    void activate(Area area) {
        var state = require(area);
        if (state.queued) return;
        state.queued = true;
        if (state.lastVisit == round) visited.addLast(state);
        else active.addLast(state);
    }

    /** Ineligible work remains a retained debt/cursor. Only genuinely idle work
     * discards a positive balance; no inactive area earns skipped quanta. */
    void deactivate(Area area, boolean idle) {
        var state = require(area);
        if (idle) state.credit = Math.min(0L, state.credit);
        if (!state.queued) return;
        if (state.lastVisit == round) visited.remove(state);
        else active.remove(state);
        state.queued = false;
    }

    Optional<Area> next() {
        while (!active.isEmpty() || !visited.isEmpty()) {
            if (active.isEmpty()) nextRound();
            var state = active.getFirst();
            if (state.lastGrant != round) {
                state.credit = Math.min(2 * quantum, state.credit + quantum);
                state.lastGrant = round;
            }
            if (state.credit > 0) return Optional.of(state.area);
            finishVisit(state, true);
        }
        return Optional.empty();
    }

    /** Invoke only after the parent admitted and actually attempted this step.
     * If the budget is exhausted, the selected head and its one grant stay put. */
    void complete(Area area, long nanos, boolean stillReady) { complete(area, nanos, stillReady, !stillReady); }

    void complete(Area area, long nanos, boolean stillReady, boolean idle) {
        var state = require(area);
        if (nanos < 0 || active.peekFirst() != state || state.lastVisit == round || state.lastGrant != round || state.credit <= 0)
            throw new IllegalStateException("unselected economic area: " + area);
        long charged = Math.max(1L, nanos);
        state.credit -= charged;
        state.chargedNanos = Math.addExact(state.chargedNanos, charged);
        state.attempts = Math.incrementExact(state.attempts);
        if (stillReady && state.credit > 0) {
            // Advance the cursor after every actual bounded callback. A cheap
            // area can spend the remainder of its single grant after peers
            // have had their next opportunity; it does not need another grant.
            active.removeFirst();
            active.addLast(state);
        } else finishVisit(state, stillReady, idle);
    }

    private void finishVisit(State state, boolean stillReady) { finishVisit(state, stillReady, !stillReady); }

    private void finishVisit(State state, boolean stillReady, boolean idle) {
        state.lastVisit = round;
        active.removeFirst();
        if (stillReady) visited.addLast(state);
        else { state.queued = false; if (idle) state.credit = Math.min(0L, state.credit); }
    }

    private void nextRound() {
        // If all visited areas have debt, skip only the rounds in which no
        // active area could afford even one step. No work or time is invented.
        long jump = Long.MAX_VALUE;
        for (var state : visited) {
            long required = state.credit > 0 ? 1L : -state.credit / quantum + 1L;
            jump = Math.min(jump, required);
        }
        if (jump > 1) {
            long skippedCredit = Math.multiplyExact(jump - 1L, quantum);
            for (var state : visited) state.credit += skippedCredit;
        }
        round = Math.addExact(round, jump);
        var previous = active;
        active = visited;
        visited = previous;
    }

    Set<Area> activeAreas() {
        return java.util.stream.Stream.concat(active.stream(), visited.stream())
                .map(state -> state.area).collect(Collectors.toUnmodifiableSet());
    }
    long credit(Area area) { return require(area).credit; }
    long chargedNanos(Area area) { return require(area).chargedNanos; }
    long attempts(Area area) { return require(area).attempts; }
    long round() { return round; }
    private State require(Area area) {
        var state = states.get(area);
        if (state == null) throw new IllegalArgumentException("unregistered economic area: " + area);
        return state;
    }
}
