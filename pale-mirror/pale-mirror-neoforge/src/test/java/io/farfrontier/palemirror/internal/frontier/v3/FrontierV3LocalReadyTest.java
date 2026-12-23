package io.farfrontier.palemirror.internal.frontier.v3;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3LocalReadyTest {
    @Test void routingPreservesIngressOrderAndOutstandingAgeUntilServiceBegins() {
        var ingress = new FrontierV3ReadySignalQueue<String>(() -> 1L);
        var ready = new FrontierV3LocalReady<String,String>();
        ingress.offer("a1"); ingress.offer("b1"); ingress.offer("a2");
        ready.routeBatch(ingress::route,key -> key.substring(0,1));
        assertEquals(3,ingress.pending()); assertEquals(Set.of("a","b"),ready.activeAreas());
        assertFalse(ingress.offer("b1"));
        assertEquals("a1",ingress.begin(ready.pollFirst(ingress::route,key->key.substring(0,1))));
        assertEquals("b1",ingress.begin(ready.pollFirst(ingress::route,key->key.substring(0,1))));
        assertEquals("a2",ingress.begin(ready.pollFirst(ingress::route,key->key.substring(0,1))));
        assertEquals(0,ingress.pending()); assertEquals(Set.of(),ready.activeAreas());
    }
    @Test void boundedRoutingRetainsTheRemainingIngressForTheNextBatch() {
        var ingress = new FrontierV3ReadySignalQueue<Integer>(() -> 1L);
        var ready = new FrontierV3LocalReady<Integer,Integer>();
        for (int i=0;i<75;i++) ingress.offer(i);
        ready.routeBatch(ingress::route,key->key%3);
        assertEquals(64,ready.size()); assertEquals(75,ingress.pending());
        for (int i=0;i<75;i++) assertEquals(Integer.valueOf(i),ingress.begin(ready.pollFirst(ingress::route,key->key%3)));
        assertEquals(0,ingress.pending());
    }
}
