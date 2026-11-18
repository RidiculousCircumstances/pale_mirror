package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;
import java.util.function.Predicate;

/** Main-thread due residents, shared by activity adapters. Not a CPU scheduler.
 * At most one entry per resident; only taking it starts a new waiting interval. */
final class FrontierV3ResidentDueQueue {
    private record Entry(SubjectId actor, long tick) implements Comparable<Entry> {
        public int compareTo(Entry other) { int c = Long.compare(tick, other.tick); return c != 0 ? c : actor.compareTo(other.actor); }
    }
    private final NavigableSet<Entry> due = new TreeSet<>();
    private final Map<SubjectId, Entry> scheduled = new HashMap<>();
    void schedule(SubjectId actor, long tick) {
        if (tick < 0) throw new IllegalArgumentException("negative resident due time");
        var previous = scheduled.get(actor);
        if (previous != null && previous.tick() <= tick) return;
        var next = new Entry(actor, tick); scheduled.put(actor, next);
        if (previous != null) due.remove(previous);
        due.add(next);
    }
    OptionalLong deadline(SubjectId actor) {
        var entry = scheduled.get(actor); return entry == null ? OptionalLong.empty() : OptionalLong.of(entry.tick());
    }
    boolean ready(long tick) { return !due.isEmpty() && due.first().tick() <= tick; }
    Optional<SubjectId> poll(long tick) { return ready(tick) ? Optional.of(take(due.first())) : Optional.empty(); }
    Optional<SubjectId> poll(long tick, Predicate<SubjectId> preferred) {
        if (!ready(tick)) return Optional.empty();
        var selected = due.stream().takeWhile(entry -> entry.tick() <= tick).filter(entry -> preferred.test(entry.actor())).findFirst().orElse(due.first());
        return Optional.of(take(selected));
    }
    private SubjectId take(Entry entry) { due.remove(entry); scheduled.remove(entry.actor()); return entry.actor(); }
}
