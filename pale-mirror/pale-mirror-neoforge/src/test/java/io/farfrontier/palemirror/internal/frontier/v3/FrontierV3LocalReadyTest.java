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
        ready.routeBatch(ingress::route,key -> key.substring(0,1),active::add);
        assertEquals(3,ingress.pending()); assertEquals(List.of("a","b"),active);
        assertFalse(ingress.offer("b1"));
        assertEquals("b1",ingress.begin(ready.poll("b")));
        assertEquals("a1",ingress.begin(ready.poll("a")));
        assertEquals("a2",ingress.begin(ready.poll("a")));
        assertEquals(0,ingress.pending()); assertEquals(Set.of(),ready.activeAreas());
        ingress.offer("a1"); ready.routeBatch(ingress::route,key->key.substring(0,1),active::add);
        assertEquals(List.of("a","b","a"),active);
    }
    @Test void boundedRoutingRetainsTheRemainingIngressForTheNextBatch() {
        var ingress = new FrontierV3ReadySignalQueue<Integer>(() -> 1L);
        var ready = new FrontierV3LocalReady<Integer,Integer>();
        for (int i=0;i<75;i++) ingress.offer(i);
        ready.routeBatch(ingress::route,key->key%3, ignored -> {});
        assertEquals(64,ready.size()); assertEquals(75,ingress.pending());
        ready.routeBatch(ingress::route,key->key%3, ignored -> {});
        for (int area=0;area<3;area++) for (int i=area;i<75;i+=3)
            assertEquals(Integer.valueOf(i),ingress.begin(ready.poll(area)));
        assertEquals(0,ingress.pending());
    }
}
