package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.io.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SavedStateTest {
    private record Fact(SubjectId id, long quantity, Optional<String> note) { }
    private record Genesis(Fact sealed, Map<String, Fact> index) { }
    private static final Fact NONE = new Fact(new SubjectId("fact:none"), 0, Optional.empty());

    /** A host with a mutable owner, a scheduled delivery that points back to it and a callback into itself. */
    private static final class Host {
        final TurnQueue queue = new TurnQueue(0, 16, 4);
        final Map<SubjectId, Fact> facts = new TreeMap<>();
        final List<String> log = new ArrayList<>();
        final TurnQueue.Delivery changed = this::note;
        Fact current = NONE;
        Fact sealed;
        Object foreign;
        volatile Object cache = new Object();

        void note() { log.add("changed at " + queue.dispatch().tick()); }
        void plan(Fact fact) {
            queue.post(5, TurnQueue.Lane.REVIEW, "deliver", () -> {
                facts.put(fact.id(), fact);
                changed.run();
                queue.post(7, TurnQueue.Lane.REVIEW, "again", this::note);
            });
        }
        void run(long from, long to) { for (long tick = from; tick < to; tick++) queue.closeTurn(tick, 16); }
    }

    private static Genesis genesis() {
        var fact = new Fact(new SubjectId("fact:sealed"), 3, Optional.of("genesis"));
        return new Genesis(fact, Map.of("indexed", new Fact(new SubjectId("fact:indexed"), 4, Optional.empty())));
    }
    private static byte[] save(Object root, Genesis genesis) throws IOException {
        var bytes = new ByteArrayOutputStream();
        SavedState.write(bytes, "world", genesis, root);
        return bytes.toByteArray();
    }
    private static Host load(byte[] saved, String world, Genesis genesis) throws IOException {
        return (Host) SavedState.read(new ByteArrayInputStream(saved), world, genesis, Map.of());
    }

    @Test void aPausedQueueDeliversTheSameCommandsAfterRestoring() throws Exception {
        var genesis = genesis();
        var host = new Host();
        host.plan(new Fact(new SubjectId("fact:one"), 9, Optional.of("carried")));
        host.sealed = genesis.index().get("indexed");
        host.run(0, 3);
        var saved = save(host, genesis);
        var again = genesis();
        var restored = load(saved, "world", again);
        var second = load(saved, "world", again);
        host.run(3, 10);
        restored.run(3, 10);
        assertEquals(List.of("changed at 5", "changed at 7"), restored.log);
        assertEquals(host.log, restored.log);
        assertEquals(host.facts, restored.facts);
        assertEquals(host.queue.frontier(), restored.queue.frontier());
        assertSame(NONE, restored.current, "a shared sentinel keeps its identity");
        assertSame(again.index().get("indexed"), restored.sealed, "sealed facts come from the foundation");
        assertNull(restored.cache, "a reading cache is not state");
        assertTrue(second.log.isEmpty(), "two restored runs share nothing mutable");
    }

    @Test void anUnfinishedCalculationIsNotAPlaceToSave() {
        var queue = new TurnQueue(0, 16, 1);
        queue.post(0, TurnQueue.Lane.REVIEW, "start", () -> queue.resume("calculation", () -> { }));
        queue.closeTurn(0, 16);
        assertFalse(queue.quiet());
        queue.closeTurn(1, 16);
        assertTrue(queue.quiet());
        queue.post(3, TurnQueue.Lane.PUBLISH, "result", () -> { });
        assertFalse(queue.quiet());
    }

    @Test void everyCatalogSoilKeepsItsIdentity() throws Exception {
        for (var soil : io.farfrontier.palemirror.frontier.v3.model.ResourceFieldCycle.Soil.values()) {
            var host = new Host();
            host.foreign = List.of(soil, soil);
            var restored = (List<?>) load(save(host, genesis()), "world", genesis()).foreign;
            assertSame(soil, restored.getFirst(), soil.name());
            assertSame(soil, restored.getLast(), soil.name());
        }
    }

    @Test void unknownContentAndAForeignFoundationAreRefused() throws Exception {
        var host = new Host();
        host.foreign = new java.util.concurrent.locks.ReentrantLock();
        var refused = assertThrows(IllegalStateException.class, () -> save(host, genesis()));
        assertTrue(refused.getMessage().contains("ReentrantLock") && refused.getMessage().contains("foreign"), refused.getMessage());
        host.foreign = (Runnable) () -> { };
        assertThrows(IllegalStateException.class, () -> save(host, genesis()), "an ordinary callback cannot be stored");
        host.foreign = null;
        var saved = save(host, genesis());
        assertThrows(IOException.class, () -> load(saved, "another", genesis()));
    }
}
