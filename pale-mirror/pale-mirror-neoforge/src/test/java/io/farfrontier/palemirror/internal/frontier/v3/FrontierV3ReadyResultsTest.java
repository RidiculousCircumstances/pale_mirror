package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ReadyResultsTest {
    @Test void aLongContinuationCannotDelayAnotherOwnersAlreadyFinishedAnswer() {
        var clock = new AtomicLong();
        var delivery = new FrontierV3ReadyResults<>(Set.of("first", "second"), Set.of("first", "second"));
        var incoming = new ArrayDeque<>(List.of("first", "second"));
        var accepted = new ArrayList<String>(); var work = new ArrayList<String>();
        delivery.adopt(incoming.size(), incoming::pollFirst, owner -> { accepted.add(owner); clock.incrementAndGet(); },
                new FrontierV3PhysicalTransitionBudget(10, clock::get));
        assertEquals(List.of("first", "second"), accepted);
        delivery.resume((owner, budget) -> { work.add(owner); clock.addAndGet(20); },
                FrontierV3PhysicalTransitionBudget.shared(10, clock::get));
        assertEquals(List.of("first"), work, "one soft overrun cannot discard the other continuation");
        assertEquals(1, delivery.pending());
        clock.set(0);
        delivery.resume((owner, budget) -> work.add(owner), FrontierV3PhysicalTransitionBudget.shared(10, clock::get));
        assertEquals(List.of("first", "second"), work);
    }

    @Test void anOvershootingAdoptionRetainsItsWorkAndLeavesUnreceivedAnswersInTheirQueue() {
        var clock = new AtomicLong();
        var delivery = new FrontierV3ReadyResults<>(Set.of("first", "second"), Set.of("first", "second"));
        var incoming = new ArrayDeque<>(List.of("first", "second"));
        delivery.adopt(incoming.size(), incoming::pollFirst, owner -> clock.addAndGet(20),
                new FrontierV3PhysicalTransitionBudget(10, clock::get));
        assertEquals(List.of("second"), new ArrayList<>(incoming));
        assertEquals(1, delivery.pending());
        delivery.resume((owner, budget) -> fail("another guaranteed-first would create a new tick budget"),
                FrontierV3PhysicalTransitionBudget.shared(10, clock::get));
        assertEquals(1, delivery.pending());
    }

    @Test void duplicateWakesCoalesceAndNewAnswersCannotEnlargeTheCapturedDeliveryCohort() {
        var clock = new AtomicLong(); var delivery = new FrontierV3ReadyResults<>(Set.of("first", "second"), Set.of("first", "second"));
        var incoming = new ArrayDeque<>(List.of("first", "first")); var accepted = new ArrayList<String>();
        delivery.adopt(incoming.size(), incoming::pollFirst, owner -> { accepted.add(owner); incoming.addLast("second"); },
                new FrontierV3PhysicalTransitionBudget(10, clock::get));
        assertEquals(List.of("first", "first"), accepted, "upstream owns receipt coalescing; neither actual answer is discarded");
        assertEquals(List.of("second", "second"), new ArrayList<>(incoming));
        assertEquals(1, delivery.pending(), "adoption duplicates cannot create duplicate physical service keys");
    }

    @Test void theExistingHostRotationServicesCurrentWorkAndOrdinaryWorkDespiteContinuousResults() {
        var clock = new AtomicLong(); var pass = new FrontierV3PhysicalPass(clock::get);
        var delivery = new FrontierV3ReadyResults<>(Set.of("first"), Set.of("first")); var visits = new ArrayList<Integer>();
        for (int tick = 0; tick < 4; tick++) {
            clock.set(0); pass.begin(tick);
            pass.completeReady(() -> pass.elapsed() < 2, () -> delivery.adopt(1, () -> "first", owner -> clock.incrementAndGet(),
                    new FrontierV3PhysicalTransitionBudget(2, clock::get)));
            pass.run(2, () -> pass.elapsed() < 10, stage -> {
                if (stage == 0) delivery.resume((owner, budget) -> { visits.add(0); clock.addAndGet(20); },
                        FrontierV3PhysicalTransitionBudget.shared(10, pass::elapsed));
                else { visits.add(1); clock.addAndGet(20); }
            });
        }
        assertEquals(List.of(0, 1, 0, 1), visits, "the ordinary suffix survives a current-work overrun and vice versa");
    }

    @Test void aDueActivityRunsWithoutWaitingForAnotherReplyAndAnAdopterOnlyOwnerKeepsItsOwnPort() {
        var delivery = new FrontierV3ReadyResults<>(Set.of("clock"), Set.of("worker")); var work = new ArrayList<String>();
        assertFalse(delivery.requestCurrent("clock"));
        assertTrue(delivery.requestCurrent("worker"));
        assertTrue(delivery.requestCurrent("worker"), "already queued is still serviceable, not a failed readiness request");
        delivery.resume((owner, budget) -> work.add(owner), new FrontierV3PhysicalTransitionBudget(10, () -> 0));
        assertEquals(List.of("worker"), work);
        assertEquals(0, delivery.pending());
    }
}
