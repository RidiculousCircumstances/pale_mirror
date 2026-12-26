package io.farfrontier.palemirror.frontier.v3.simulation;

import java.util.*;

/** The last wakes of a run. A day has hundreds of thousands of them and only the ones
 * before a stop are ever read, so a long run keeps the tail and the total count. */
final class RecentTurns extends AbstractList<TurnQueue.Wake> {
    private final TurnQueue.Wake[] kept;
    private long total;

    RecentTurns(int limit) {
        if (limit < 1) throw new IllegalArgumentException("invalid turn limit");
        kept = new TurnQueue.Wake[limit];
    }

    long total() { return total; }

    @Override public boolean add(TurnQueue.Wake wake) {
        kept[(int) (total % kept.length)] = Objects.requireNonNull(wake);
        total++;
        return true;
    }

    @Override public TurnQueue.Wake get(int index) {
        Objects.checkIndex(index, size());
        return kept[(int) ((total - size() + index) % kept.length)];
    }

    @Override public int size() { return (int) Math.min(total, kept.length); }
}
