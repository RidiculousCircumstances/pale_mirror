package io.farfrontier.palemirror.internal.frontier.v3;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3LocalReadyTest {
    @Test void routingKeepsLocalOrderAndAgeAndActivatesOnlyNonemptyAreas() {
        var ingress = new FrontierV3ReadySignalQueue<String>(() -> 1L);
        var ready = new FrontierV3LocalReady<String,String>();
        var active = new ArrayList<String>();
        ingress.offer("a1"); ingress.offer("b1"); ingress.offer("a2");
        ready.routeBatch(ingress::route,key -> key.substring(0,1),active::add, 64);
        assertEquals(3,ingress.pending()); assertEquals(List.of("a","b"),active);
        assertFalse(ingress.offer("b1"));
        assertEquals("b1",ingress.begin(ready.poll("b")));
        assertEquals("a1",ingress.begin(ready.poll("a")));
        assertEquals("a2",ingress.begin(ready.poll("a")));
        assertEquals(0,ingress.pending()); assertEquals(Set.of(),ready.activeAreas());
        ingress.offer("a1"); ready.routeBatch(ingress::route,key->key.substring(0,1),active::add, 64);
        assertEquals(List.of("a","b","a"),active);
    }
    @Test void callbackWakeCannotConsumeTheInitialCutOfAnotherArea() {
        var ingress = new FrontierV3ReadySignalQueue<String>(() -> 1L);
        var ready = new FrontierV3LocalReady<String,String>();
        ingress.offer("a"); ingress.offer("b");
        int remaining = ingress.pending() - ready.size();
        remaining -= ready.routeBatch(ingress::route,key -> key, ignored -> {}, remaining);
        assertEquals("a", ingress.begin(ready.poll("a")));
        assertTrue(ingress.offer("a"));
        remaining -= ready.routeBatch(ingress::route,key -> key, ignored -> {}, remaining);
        assertEquals(0, remaining); assertFalse(ready.ready("a"));
        assertEquals("b", ingress.begin(ready.poll("b")));
        assertEquals(1, ingress.pending());
        assertEquals(1, ready.routeBatch(ingress::route,key -> key, ignored -> {}, ingress.pending()-ready.size()));
        assertEquals("a", ingress.begin(ready.poll("a")));
    }
    @Test void boundedRoutingRetainsTheRemainingIngressForTheNextBatch() {
        var ingress = new FrontierV3ReadySignalQueue<Integer>(() -> 1L);
        var ready = new FrontierV3LocalReady<Integer,Integer>();
        for (int i=0;i<75;i++) ingress.offer(i);
        ready.routeBatch(ingress::route,key->key%3, ignored -> {}, 64);
        assertEquals(64,ready.size()); assertEquals(75,ingress.pending());
        ready.routeBatch(ingress::route,key->key%3, ignored -> {}, 64);
        for (int area=0;area<3;area++) for (int i=area;i<75;i+=3)
            assertEquals(Integer.valueOf(i),ingress.begin(ready.poll(area)));
        assertEquals(0,ingress.pending());
    }
}
