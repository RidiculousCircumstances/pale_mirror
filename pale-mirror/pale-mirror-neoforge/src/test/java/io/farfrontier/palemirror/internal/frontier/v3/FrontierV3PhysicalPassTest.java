package io.farfrontier.palemirror.internal.frontier.v3;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3PhysicalPassTest {
    @Test void nestedOwnerWorkUsesRemainingParentTimeWithoutRenewingItAcrossCallbacks() {
        var clock = new AtomicLong(); var pass = new FrontierV3PhysicalPass(clock::get); pass.begin(60);
        var owners = new ArrayList<Integer>();
        pass.run(1, () -> pass.elapsed() < 10, stage -> {
            clock.addAndGet(3); // Other work in the same native pass.
            var budget = FrontierV3PhysicalTransitionBudget.shared(10, pass::elapsed);
            for (int owner = 0; owner < 20 && budget.tryStart(); owner++) { owners.add(owner); clock.addAndGet(2); }
        });
        assertEquals(List.of(0, 1, 2, 3), owners, "all remaining headroom is useful; only a started transition can overrun");
        assertEquals(11, pass.elapsed());
        pass.continueReady(1, () -> true, () -> assertFalse(FrontierV3PhysicalTransitionBudget.shared(10, pass::elapsed).tryStart(),
                "a new child view cannot reset the exhausted parent clock"));
        pass.begin(61);
        pass.run(1, () -> true, stage -> assertTrue(FrontierV3PhysicalTransitionBudget.shared(10, pass::elapsed).tryStart()));
    }

    @Test void completedReplyDoesNotWaitForOrdinarySuffixAndCannotRenewItsShareOnEveryWake() {
        var clock = new AtomicLong(); var pass = new FrontierV3PhysicalPass(clock::get);
        var ordinary = new ArrayList<Integer>(); var replies = new ArrayList<String>();
        pass.begin(50);
        pass.run(3, () -> ordinary.isEmpty(), stage -> { ordinary.add(stage); clock.incrementAndGet(); });
        pass.completeReady(() -> pass.elapsed() < 3, () -> { replies.add("adopted"); clock.addAndGet(2); });
        assertEquals(List.of("adopted"), replies, "a finished answer must not wait for all ordinary services");
        for (int wake = 0; wake < 10; wake++) {
            assertFalse(pass.begin(50));
            pass.completeReady(() -> true, () -> fail("callbacks cannot renew the reserved adoption turn"));
        }
        pass.run(3, () -> pass.elapsed() < 5, stage -> { ordinary.add(stage); clock.incrementAndGet(); });
        assertEquals(List.of(0, 1, 2), ordinary, "ordinary progress keeps the remainder of the same budget");
        assertEquals(5, pass.elapsed());
        pass.begin(51);
        pass.completeReady(() -> true, () -> replies.add("next tick"));
        assertEquals(List.of("adopted", "next tick"), replies);
    }
    @Test void addressedContinuationsUseHeadroomAcrossWakesWithoutOvertakingTheOrdinaryRoundOrRenewingItsBudget() {
        var clock = new AtomicLong(); var pass = new FrontierV3PhysicalPass(clock::get);
        var seen = new ArrayList<Integer>(); pass.begin(40);
        pass.run(2, () -> seen.isEmpty(), stage -> { seen.add(stage); clock.incrementAndGet(); });
        pass.continueReady(2, () -> true, () -> fail("ordinary suffix retains its turn"));
        pass.run(2, () -> true, stage -> { seen.add(stage); clock.incrementAndGet(); });
        pass.continueReady(2, () -> pass.elapsed() < 5, () -> clock.addAndGet(2));
        clock.addAndGet(1000); // An idle wait cannot renew or consume the remaining allowance.
        assertFalse(pass.begin(40));
        pass.continueReady(2, () -> pass.elapsed() < 5, clock::incrementAndGet);
        pass.continueReady(2, () -> pass.elapsed() < 5, () -> fail("all ready callbacks share the same budget"));
        pass.run(2, () -> true, stage -> fail("continuations never replay ordinary effects"));
        assertEquals(List.of(0, 1), seen); assertEquals(5, pass.elapsed());
        pass.begin(41);
        pass.continueReady(2, () -> true, () -> fail("new tick must first service the ordinary round"));
        pass.run(2, () -> true, seen::add);
        assertEquals(List.of(0, 1, 0, 1), seen);
    }
    @Test void durabilityWakeFinishesTheSuffixWithoutReplayingActorsOrChargingIdleTime() {
        var clock = new AtomicLong();
        var pass = new FrontierV3PhysicalPass(clock::get);
        var ready = new AtomicBoolean(true);
        var seen = new ArrayList<Integer>();
        pass.begin(10);
        pass.run(3, ready::get, stage -> {
            seen.add(stage); clock.addAndGet(2); ready.set(false);
        });
        assertEquals(List.of(0), seen);
        clock.addAndGet(1000); // No physical work while the real journal is pending.
        ready.set(true);
        pass.run(3, ready::get, stage -> { seen.add(stage); clock.incrementAndGet(); });
        pass.run(3, ready::get, stage -> fail("a completed round cannot actuate twice"));
        assertEquals(List.of(0, 1, 2), seen);
        assertEquals(4, pass.elapsed());
        assertFalse(pass.begin(10), "a wake does not open another native tick");
        assertTrue(pass.begin(11));
        pass.run(3, ready::get, seen::add);
        assertEquals(List.of(0, 1, 2, 0, 1, 2), seen);
    }
    @Test void spentPreparationBudgetCannotSkipAnAdmittedEffectWindow() {
        var clock = new AtomicLong(); var pass = new FrontierV3PhysicalPass(clock::get);
        var ready = new AtomicBoolean(true); var seen = new ArrayList<Integer>();
        var preparation = new FrontierV3PreparationAdmission(List.of("terrain", "worksite"));
        pass.begin(20); var admission = preparation.begin(5, pass::elapsed);
        pass.run(4, ready::get, stage -> {
            seen.add(stage);
            if(stage==0) { assertTrue(admission.admit("terrain")); clock.addAndGet(6); ready.set(false); }
        });
        assertEquals(List.of(0),seen);
        clock.addAndGet(1000); ready.set(true);
        pass.run(4, ready::get, stage -> {
            seen.add(stage);
            if(stage==1) assertFalse(admission.admit("worksite"),"new preparation remains budgeted after a durability wake");
            if(stage==2) clock.incrementAndGet(); // an exact pending effect's finite window
        });
        assertEquals(List.of(0,1,2,3),seen,"effect continuation is not deferred for a background preparation overrun");
        assertEquals(7,pass.elapsed(),"idle durability time grants neither new budget nor measured work");
        pass.run(4,ready::get,stage->fail("an admitted effect cannot be attempted twice in one native tick"));
        pass.begin(21);pass.run(4,ready::get,seen::add);
        assertEquals(List.of(0,1,2,3,0,1,2,3),seen);
    }
    @Test void recoveredHeadroomRestoresCadenceWithoutChangingDependencyOrderOrRenewingAWakeBudget() {
        var clock = new AtomicLong(); var pass = new FrontierV3PhysicalPass(clock::get);
        var ready = new AtomicBoolean(true); var seen = new ArrayList<Integer>();
        pass.begin(30);
        pass.run(4, ready::get, stage -> { seen.add(stage); clock.addAndGet(6); ready.set(false); });
        assertEquals(List.of(0), seen);
        pass.begin(31);
        ready.set(false);
        pass.run(4, ready::get, stage -> fail("a new tick cannot bypass an unpublished predecessor"));
        ready.set(true);
        pass.run(4, ready::get, stage -> { seen.add(stage); clock.incrementAndGet(); });
        assertEquals(List.of(0, 1, 2, 3, 0), seen);
        pass.run(4, ready::get, stage -> fail("durability wake cannot repeat an executor"));
        pass.begin(32);
        pass.run(4, ready::get, stage -> { seen.add(stage); clock.incrementAndGet(); });
        assertEquals(List.of(0, 1, 2, 3, 0, 1, 2, 3, 0), seen,
                "cheap effects resume on successive native ticks, without an empty tail-only round");
    }
}
