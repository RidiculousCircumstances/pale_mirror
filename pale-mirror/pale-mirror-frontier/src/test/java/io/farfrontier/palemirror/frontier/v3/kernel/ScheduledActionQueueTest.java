package io.farfrontier.palemirror.frontier.v3.kernel;

import io.farfrontier.palemirror.frontier.v3.api.ScheduleId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;

class ScheduledActionQueueTest {
    @Test void urgentWaitIsAddressedWithoutScanningOrdinaryPopulationAndCancellationDropsItsCallback() {
        var queue = new ScheduledActionQueue(); var now = new SimInstant(10); var ordinaryChecks = new AtomicInteger();
        for (int index = 0; index < 1000; index++) {
            var value = action("schedule:ordinary-" + index, 1, 0, "resident:" + index, 1); queue.schedule(value);
            queue.holdForCalculation(value, Optional.of(() -> { ordinaryChecks.incrementAndGet(); return false; }), now);
        }
        var urgent = action("schedule:responsive", 2, 0, "resident:safety", 1); queue.schedule(urgent);
        queue.holdForCalculation(urgent, Optional.of(() -> true), ScheduledAdviceService.RESPONSIVE, now);
        assertEquals(urgent, queue.firstAvailableAdviceCapacityWait(now, 1)); assertEquals(0, ordinaryChecks.get());
        queue.cancel(urgent.id());
        var replacement = action(urgent.id().value(), 20, 0, "resident:safety", 2); queue.schedule(replacement);
        queue.holdForCalculation(replacement, Optional.of(() -> { throw new AssertionError("future replacement"); }),
                ScheduledAdviceService.RESPONSIVE, now);
        assertNull(queue.firstAvailableAdviceCapacityWait(now, 2)); assertEquals(1, ordinaryChecks.get());
        queue.cancel(replacement.id()); assertNull(queue.firstAvailableAdviceCapacityWait(now, 1));
    }
    @Test void blockedResponsiveOwnersCannotStarveOrdinaryWorkWithOneCapacityCheckPerTurn() {
        var queue = new ScheduledActionQueue(); var now = new SimInstant(10); var checks = new AtomicInteger();
        for (int index = 0; index < 20; index++) {
            var value = action("schedule:blocked-responsive-" + index, 1, 0, "resident:" + index, 1); queue.schedule(value);
            queue.holdForCalculation(value, Optional.of(() -> { checks.incrementAndGet(); return false; }), ScheduledAdviceService.RESPONSIVE, now);
        }
        var ready = action("schedule:ordinary-ready", 1, 0, "resident:ordinary", 1); queue.schedule(ready);
        queue.holdForCalculation(ready, Optional.of(() -> true), now);
        assertNull(queue.firstAvailableAdviceCapacityWait(now, 1)); assertEquals(1, checks.get());
        assertEquals(ready, queue.firstAvailableAdviceCapacityWait(now, 1)); assertEquals(1, checks.get());
    }
    @Test void boundedCapacityInspectionCannotHideAFreeLaneOrReserveWithdrawnFutureWork() {
        var queue=new ScheduledActionQueue();var checks=new AtomicInteger();
        var now=new SimInstant(10);
        for(int index=0;index<5;index++) {
            var value=action("schedule:full-owner-"+index,1,0,"resident:"+index,1);
            queue.schedule(value);
            queue.holdForCalculation(value,Optional.of(()->{checks.incrementAndGet();return false;}),now);
        }
        var future=action("schedule:previous-horizon",20,0,"resident:future",1);
        queue.schedule(future);queue.holdForCalculation(future,Optional.of(()->{
            throw new AssertionError("a withdrawn future action cannot reserve current capacity");
        }),now);
        var free=action("schedule:free-lane",2,0,"resident:free",1);
        queue.schedule(free);queue.holdForCalculation(free,Optional.of(()->true),now);
        ScheduledAction selected=null;
        for(int round=0;round<7 && selected==null;round++) {
            int before=checks.get();selected=queue.firstAvailableAdviceCapacityWait(now,1);
            assertTrue(checks.get()-before<=1,"one check allowance cannot scan a saturated population");
        }
        assertEquals(free,selected,"blocked lanes and future work cannot starve another owner's free slot");
        queue.cancel(free.id());
        assertNull(queue.firstAvailableAdviceCapacityWait(now,16),"retired generations retain no capacity callback");
        assertTrue(queue.containsExact(future));
    }
    @Test void shorterExecutionHorizonCannotRunPreviouslyPromotedFutureWork() {
        var queue = new ScheduledActionQueue();
        var early = action("schedule:early", 10, 0, "resident:a", 1);
        var later = action("schedule:later", 20, 0, "resident:b", 1);
        queue.schedule(early); queue.schedule(later);
        assertEquals(List.of(early), queue.selectDue(new SimInstant(30), new WorkBudget(1, 1)).admitted());
        queue.cancel(early.id());
        assertTrue(queue.selectDue(new SimInstant(11), new WorkBudget(1, 1)).admitted().isEmpty());
        assertNull(queue.firstReady());
        assertTrue(queue.containsExact(later), "horizon withdrawal never drops canonical work");
        assertEquals(List.of(later), queue.selectDue(new SimInstant(20), new WorkBudget(1, 1)).admitted());
    }

    @Test void addressedTransactionViewRetainsFutureActionsAndReplacesExactSubjectMembership() {
        var queue = new ScheduledActionQueue();
        var a = action("schedule:subject-a", 500, 0, "resident:a", 1);
        var b = action("schedule:subject-b", 800, 0, "resident:b", 1);
        queue.schedule(a); queue.schedule(b);
        var replacement = action(a.id().value(), 900, 0, "resident:c", 1);
        var edit = queue.beginMutation(); edit.cancel(a.id()); edit.schedule(replacement);
        var subjects = Set.of(a.subject(), b.subject());
        assertEquals(List.of(a, b), queue.forSubjects(subjects));
        assertEquals(List.of(b), edit.forSubjects(subjects));
        assertEquals(List.of(replacement), edit.forSubjects(Set.of(replacement.subject())));
        assertEquals(Optional.of(replacement), edit.action(a.id()));
        assertEquals(Optional.of(a), queue.action(a.id()), "uncommitted membership cannot escape");
        edit.cancel(b.id());
        assertTrue(edit.forSubjects(subjects).isEmpty());
        edit.commit();
        assertEquals(List.of(replacement), queue.forSubjects(Set.of(a.subject(), b.subject(), replacement.subject())));
        assertTrue(queue.action(b.id()).isEmpty());
        assertThrows(IllegalStateException.class, () -> edit.forSubjects(subjects));
        assertThrows(IllegalStateException.class, () -> edit.action(a.id()));
        queue.cancel(replacement.id());
        assertTrue(queue.forSubjects(Set.of(replacement.subject())).isEmpty());
    }

    @Test void cooperativeSlicesFinishOneKeylessPollingRoundBeforeStartingAnother() {
        var queue = new ScheduledActionQueue();
        for (int i = 0; i < 13; i++) queue.schedule(action("schedule:poll-" + i, 1, 0, "resident:poll-" + i, 1));
        var now = new SimInstant(1);
        queue.selectDue(now, new WorkBudget(64, 64), ignored -> false);
        var checks = new AtomicInteger();
        for (int i = 0; i < 8; i++) {
            queue.beginExecutionPass(now, 8, io.farfrontier.palemirror.frontier.v3.api.Revision.ZERO);
            queue.refreshReadiness(now, 8, ignored -> {
                checks.incrementAndGet(); return ScheduleAdmissionIndex.Decision.HELD;
            }, ignored -> Set.of(), ignored -> Optional.empty());
        }
        assertEquals(13, checks.get(), "unchanged refusals are assessed once across continuations");
        assertEquals(0, queue.pressure(now).checking(), "refilled waiters cannot prevent time advancement");
        queue.beginExecutionPass(now, 8, new io.farfrontier.palemirror.frontier.v3.api.Revision(1));
        queue.refreshReadiness(now, 8, ignored -> ScheduleAdmissionIndex.Decision.READY, ignored -> Set.of(), ignored -> Optional.empty());
        assertEquals(8, queue.pressure(now).ready(), "a changed canonical state reopens keyless checks at the same tick");
        queue.beginExecutionPass(new SimInstant(2), 8, new io.farfrontier.palemirror.frontier.v3.api.Revision(1));
        queue.refreshReadiness(new SimInstant(2), 8, ignored -> ScheduleAdmissionIndex.Decision.READY, ignored -> Set.of(), ignored -> Optional.empty());
        assertEquals(13, queue.pressure(new SimInstant(2)).ready(), "advancing time also reopens waiting predicates");
    }

    @Test void untouchedTransactionReusesSnapshotButQueueChangesNeverMutateAPublishedView() {
        var queue = new ScheduledActionQueue();
        var first = action("schedule:first-snapshot", 20, 0, "resident:a", 1);
        var second = action("schedule:second-snapshot", 10, 0, "resident:b", 1);
        queue.schedule(first);
        var before = queue.snapshot();
        org.junit.jupiter.api.Assertions.assertSame(before, queue.beginMutation().snapshot());
        var edit = queue.beginMutation(); edit.schedule(second);
        assertEquals(List.of(second, first), edit.snapshot());
        assertEquals(List.of(first), before);
        edit.commit();
        var after = queue.snapshot();
        assertEquals(List.of(second, first), after);
        org.junit.jupiter.api.Assertions.assertSame(after, queue.beginMutation().snapshot());
        assertEquals(List.of(first), before);
        var remove = queue.beginMutation(); remove.cancel(second.id()); remove.commit();
        assertEquals(List.of(first), queue.beginMutation().snapshot());
    }
    @Test void transactionSnapshotMergesReplacementsAndEqualDeadlinesInCanonicalOrder() {
        var queue = new ScheduledActionQueue();
        var early = action("schedule:early-merge", 1, 0, "resident:a", 1);
        var removed = action("schedule:replaced-merge", 10, 0, "resident:b", 1);
        var retained = action("schedule:retained-merge", 10, 0, "resident:c", 1);
        var late = action("schedule:late-merge", 20, 0, "resident:d", 1);
        for (var value : List.of(late, retained, removed, early)) queue.schedule(value);
        var previous = queue.snapshot(); var edit = queue.beginMutation();
        edit.cancel(removed.id()); edit.cancel(early.id());
        var replacement = action(removed.id().value(), 10, 1, "resident:b", 1);
        var before = action("schedule:before-merge", 2, 0, "resident:e", 1);
        var after = action("schedule:after-merge", 30, 0, "resident:f", 1);
        edit.schedule(after); edit.schedule(replacement); edit.schedule(before);
        var pending = edit.snapshot();
        assertEquals(List.of(before, replacement, retained, late, after), pending);
        assertEquals(List.of(early, removed, retained, late), previous);
        edit.commit(); assertEquals(pending, queue.snapshot());
        assertEquals(List.of(early, removed, retained, late), previous);
    }
    @Test void aKnownReadyActionIsNotFencedByNewUncheckedOrUnaddressedWaiters() {
        var queue = new ScheduledActionQueue();
        var ready = action("schedule:known-ready", 2, 0, "resident:ready", 1);
        queue.schedule(ready);
        queue.selectDue(new SimInstant(2), new WorkBudget(1, 1));
        for (int index = 0; index < 1_000; index++)
            queue.schedule(action("schedule:held-" + index, 1, 0, "resident:held-" + index, 1));
        var checks = new AtomicInteger();
        var budget = new WorkBudget(1, 1);
        var work = queue.selectDue(new SimInstant(2), budget, candidate -> {
            checks.incrementAndGet(); return candidate.equals(ready);
        });
        assertEquals(List.of(ready), work.admitted());
        assertTrue(checks.get() <= budget.maxAdmissionEvaluations() + 1);
        var pressure = queue.pressure(new SimInstant(2));
        assertEquals(1, pressure.ready()); assertTrue(pressure.checking() > 0); assertTrue(pressure.held() > 0);
        assertEquals(1_001, queue.size(), "classification is not canonical completion");
    }

    @Test void waitingCancellationAndReplacementRemoveEveryStaleWakeAddress() {
        var queue = new ScheduledActionQueue();
        var old = action("schedule:replace", 1, 0, "resident:a", 1);
        queue.schedule(old);
        queue.selectDue(new SimInstant(1), new WorkBudget(1, 1), candidate -> false, candidate -> Set.of(old.subject()));
        var next = action("schedule:replace", 20, 0, "resident:a", 1);
        var mutation = queue.beginMutation(); mutation.cancel(old.id()); mutation.schedule(next); mutation.commit();
        queue.wake(Set.of(old.subject()), 10);
        assertTrue(queue.selectDue(new SimInstant(10), new WorkBudget(1, 1)).admitted().isEmpty());
        assertFalse(queue.containsExact(old)); assertTrue(queue.containsExact(next));
        assertEquals(List.of(next), queue.selectDue(new SimInstant(20), new WorkBudget(1, 1)).admitted());
    }
    @Test void explicitHintsCoalesceByOwnerAndKindWithoutLosingASuccessorOrExactFacts() {
        var queue = new ScheduledActionQueue();
        var first = action("schedule:hint-first", 20, 0, "settlement:a", 1);
        var mutation = queue.beginMutation();
        for (int i = 0; i < 100; i++) mutation.requestReconsideration(
                action("schedule:hint-" + i, 20 + i, 0, "settlement:a", 1));
        assertEquals(1, mutation.projectedSize());
        assertEquals(0, queue.size(), "uncommitted hints cannot alter the canonical queue");
        mutation.commit();
        var retained = queue.snapshot().getFirst();
        var earlier = queue.beginMutation(); earlier.requestReconsideration(first);
        earlier.requestReconsideration(action("schedule:earlier", 10, 0, "settlement:a", 1));
        earlier.requestReconsideration(action("schedule:another-owner", 10, 0, "settlement:b", 1));
        earlier.schedule(new ScheduledAction(new ScheduleId("schedule:receipt"), new SimInstant(10), 0,
                first.subject(), "effect.confirmation", 1));
        earlier.commit();
        assertEquals(3, queue.size());
        assertFalse(queue.containsExact(retained));
        assertTrue(queue.snapshot().stream().anyMatch(value -> value.kind().equals("effect.confirmation")));
        var next = queue.beginMutation();
        next.cancel(new ScheduleId("schedule:earlier"));
        var successor = action("schedule:successor", 11, 0, "settlement:a", 1);
        next.requestReconsideration(successor); next.commit();
        assertTrue(queue.containsExact(successor), "a change after consumption must get its own pending review");
        var invalid = queue.beginMutation();
        assertThrows(IllegalArgumentException.class, () -> invalid.requestReconsideration(
                action("schedule:conflicting-cost", 12, 0, "settlement:a", 2)));
        assertThrows(IllegalArgumentException.class, () -> invalid.requestReconsideration(
                action("schedule:successor", 11, 0, "settlement:foreign", 1)));
    }

    @Test void stableReviewAddressKeepsEarliestDeadlineWithoutChangingItsOwnerOrCost() {
        var queue = new ScheduledActionQueue();
        var original = action("schedule:stable-review", 100, 0, "settlement:a", 1);
        queue.schedule(original);
        var later = queue.beginMutation();
        later.requestReconsideration(action("schedule:stable-review", 150, 0, "settlement:a", 1));
        later.commit();
        assertEquals(List.of(original), queue.snapshot());
        var requested = action("schedule:stable-review", 20, 0, "settlement:a", 1);
        var earlier = queue.beginMutation(); earlier.requestReconsideration(requested);
        assertTrue(queue.containsExact(original), "pending transaction cannot mutate the live deadline");
        earlier.commit();
        assertEquals(List.of(requested), queue.snapshot());
        var invalid = queue.beginMutation();
        assertThrows(IllegalArgumentException.class, () -> invalid.requestReconsideration(
                action("schedule:stable-review", 10, 0, "settlement:foreign", 1)));
        assertThrows(IllegalArgumentException.class, () -> invalid.requestReconsideration(
                new ScheduledAction(requested.id(), new SimInstant(10), 0, requested.subject(), "foreign.kind", 1)));
        assertThrows(IllegalArgumentException.class, () -> invalid.requestReconsideration(
                action("schedule:stable-review", 10, 1, "settlement:a", 1)));
        assertThrows(IllegalArgumentException.class, () -> invalid.requestReconsideration(
                action("schedule:stable-review", 10, 0, "settlement:a", 2)));
        assertEquals(List.of(requested), queue.snapshot());
    }

    @Test void pressureSeparatesReadyHeldFutureAndExcludesParkedTimeAfterWake() {
        var queue = new ScheduledActionQueue();
        var held = action("schedule:held-pressure", 1, 0, "resident:a", 1);
        var ready = action("schedule:ready-pressure", 2, 0, "resident:b", 1);
        var future = action("schedule:future-pressure", 200, 0, "resident:c", 1);
        queue.schedule(held); queue.schedule(ready); queue.schedule(future);
        queue.selectDue(new SimInstant(10), new WorkBudget(1, 1), value -> !value.equals(held), value -> Set.of(held.subject()));
        var before = queue.pressure(new SimInstant(100));
        assertEquals(1, before.ready()); assertEquals(1, before.held()); assertEquals(1, before.future());
        queue.cancel(ready.id()); queue.wake(Set.of(held.subject()), 100);
        assertEquals(1, queue.pressure(new SimInstant(103)).checking(), "wake requests a recheck, not an execution grant");
        queue.selectDue(new SimInstant(103), new WorkBudget(1, 1), value -> true);
        var after = queue.pressure(new SimInstant(103));
        assertEquals(3, after.oldestReadyLagTicks());
        assertEquals(102, after.oldestDeadlineLagTicks(), "held time is semantic deadline lateness, not ready service delay");
        assertEquals(0, after.held());
    }

    @Test void pressureRemainsExactAcrossQueueMutationsAndHistoricalReadTimes() {
        var queue = new ScheduledActionQueue();
        queue.schedule(action("schedule:early", 10, 0, "settlement:a", 1));
        var later = action("schedule:later", 50, 0, "settlement:a", 1);
        queue.schedule(later);
        assertEquals(1, queue.pressure(new SimInstant(20)).future());
        var mutation = queue.beginMutation(); mutation.cancel(later.id());
        mutation.schedule(action("schedule:later", 15, 0, "settlement:a", 1));
        assertEquals(1, queue.pressure(new SimInstant(20)).future());
        mutation.commit();
        queue.schedule(action("schedule:future", 40, 0, "settlement:a", 1));
        assertEquals(1, queue.pressure(new SimInstant(20)).future());
        assertEquals(0, queue.pressure(new SimInstant(40)).future());
        queue.cancel(new ScheduleId("schedule:early"));
        var snapshot = queue.snapshot();
        assertEquals(2, queue.pressure(new SimInstant(5)).future());
        assertEquals(1, queue.pressure(new SimInstant(15)).future());
        assertEquals(0, queue.pressure(new SimInstant(40)).future());
        assertEquals(snapshot, queue.snapshot(), "diagnostic time does not alter canonical deadlines");
        assertEquals(Optional.of(new SimInstant(40)), queue.nextDueAfter(new SimInstant(15)));
        assertEquals(Optional.empty(), queue.nextDueAfter(new SimInstant(40)));
    }

    @Test void registeredAdmissionCostBoundsTheSameStableDueOrder() {
        var queue = new ScheduledActionQueue();
        for (int i = 0; i < 20; i++) queue.schedule(action("schedule:policy-" + i, 1, 0, "settlement:a", 1));
        var work = queue.selectDue(new SimInstant(1), new WorkBudget(64, 128), value -> true,
                value -> Set.of(), value -> 8);
        assertEquals(16, work.admitted().size());
        assertEquals(queue.snapshot().subList(0, 16), work.admitted());
        assertEquals(queue.snapshot().get(16), work.blockedAction());
    }
    @Test
    void parkedWaitersAreNotReevaluatedEachTickAndWakeInTheirOriginalDueOrder() {
        ScheduledActionQueue queue = new ScheduledActionQueue();
        ScheduledAction waiting = action("schedule:waiting", 1L, 0, "resident:a", 1);
        ScheduledAction ready = action("schedule:ready", 2L, 0, "resident:b", 1);
        SubjectId depot = new SubjectId("container:depot-a");
        queue.schedule(waiting);
        queue.schedule(ready);
        AtomicInteger checks = new AtomicInteger();
        java.util.function.Predicate<ScheduledAction> eligible = action -> {
            if (action.equals(waiting)) { checks.incrementAndGet(); return false; }
            return true;
        };
        var keys = (java.util.function.Function<ScheduledAction, Set<SubjectId>>) action ->
                action.equals(waiting) ? Set.of(waiting.subject(), depot) : Set.of();
        assertEquals(List.of(ready), queue.selectDue(new SimInstant(2), new WorkBudget(2, 2), eligible, keys).admitted());
        assertEquals(List.of(ready), queue.selectDue(new SimInstant(20), new WorkBudget(2, 2), eligible, keys).admitted());
        assertEquals(1, checks.get(), "unchanged held resident must not be re-planned each tick");
        assertEquals(List.of(waiting, ready), queue.snapshot(), "parking does not change canonical membership");

        queue.wake(Set.of(depot));
        assertEquals(List.of(ready), queue.selectDue(new SimInstant(20), new WorkBudget(2, 2), eligible, keys).admitted());
        assertEquals(2, checks.get(), "one exact depot change rechecks its waiter");
        assertEquals(List.of(ready), queue.selectDue(new SimInstant(1_220), new WorkBudget(2, 2), eligible, keys).admitted());
        assertEquals(3, checks.get(), "bounded audit rechecks a missed wake without a WAL retry");
        assertEquals(0L, queue.auditReadyWithoutWake(), "still-blocked audit is not a missed wake");
        queue.cancel(waiting.id());
        queue.wake(Set.of(depot));
        assertEquals(List.of(ready), queue.snapshot());
    }

    @Test
    void auditReportsAnEligibleWaiterWhoseOwnerSignalWasMissed() {
        ScheduledActionQueue queue = new ScheduledActionQueue();
        ScheduledAction waiter = action("schedule:audit-ready", 1L, 0, "resident:a", 1);
        SubjectId source = new SubjectId("container:audit-source");
        java.util.concurrent.atomic.AtomicBoolean available = new java.util.concurrent.atomic.AtomicBoolean();
        queue.schedule(waiter);
        var eligible = (java.util.function.Predicate<ScheduledAction>) action -> available.get();
        var keys = (java.util.function.Function<ScheduledAction, Set<SubjectId>>) action -> Set.of(source);
        assertTrue(queue.selectDue(new SimInstant(1L), new WorkBudget(1, 1), eligible, keys).admitted().isEmpty());
        available.set(true);
        assertTrue(queue.selectDue(new SimInstant(1_200L), new WorkBudget(1, 1), eligible, keys).admitted().isEmpty());
        assertEquals(List.of(waiter), queue.selectDue(new SimInstant(1_201L),
                new WorkBudget(1, 1), eligible, keys).admitted());
        assertEquals(1L, queue.auditReadyWithoutWake());
    }

    @Test
    void addressedWakeReadmitsAnEarlierDueActionAheadOfAnAlreadySelectedLaterOne() {
        ScheduledActionQueue queue = new ScheduledActionQueue();
        ScheduledAction first = action("schedule:first", 1L, 0, "resident:a", 1);
        ScheduledAction later = action("schedule:later", 2L, 0, "resident:b", 1);
        queue.schedule(first); queue.schedule(later);
        SubjectId source = new SubjectId("container:depot-a");
        java.util.concurrent.atomic.AtomicBoolean available = new java.util.concurrent.atomic.AtomicBoolean();
        var eligible = (java.util.function.Predicate<ScheduledAction>) action -> !action.equals(first) || available.get();
        var keys = (java.util.function.Function<ScheduledAction, Set<SubjectId>>) action ->
                action.equals(first) ? Set.of(source) : Set.of();
        assertEquals(List.of(later), queue.selectDue(new SimInstant(2), new WorkBudget(2, 2), eligible, keys).admitted());
        available.set(true);
        queue.wake(Set.of(source));
        assertEquals(List.of(first, later), queue.selectDue(new SimInstant(2), new WorkBudget(2, 2), eligible, keys).admitted());
    }
    @Test
    void equalDueActionsUseStablePrioritySubjectAndIdOrder() {
        ScheduledActionQueue queue = new ScheduledActionQueue();
        queue.schedule(action("schedule:c", 10L, 1, "settlement:b", 1));
        queue.schedule(action("schedule:b", 10L, 2, "settlement:c", 1));
        queue.schedule(action("schedule:a", 10L, 2, "settlement:a", 1));

        ScheduledWork work = queue.selectDue(new SimInstant(10L), new WorkBudget(3, 3));

        assertEquals(List.of("schedule:a", "schedule:b", "schedule:c"),
                work.admitted().stream().map(value -> value.id().value()).toList());
        assertFalse(work.dueWorkDeferred());
    }

    @Test
    void budgetDefersTheFirstUnadmittedActionWithoutReorderingOrLoss() {
        ScheduledActionQueue queue = new ScheduledActionQueue();
        queue.schedule(action("schedule:a", 10L, 0, "settlement:a", 2));
        queue.schedule(action("schedule:b", 10L, 0, "settlement:b", 2));

        ScheduledWork first = queue.selectDue(new SimInstant(10L), new WorkBudget(2, 3));
        assertTrue(queue.cancel(first.admitted().getFirst().id()));
        ScheduledWork second = queue.selectDue(new SimInstant(10L), new WorkBudget(2, 3));

        assertEquals(List.of("schedule:a"), first.admitted().stream().map(value -> value.id().value()).toList());
        assertTrue(first.dueWorkDeferred());
        assertEquals(List.of("schedule:b"), second.admitted().stream().map(value -> value.id().value()).toList());
        assertFalse(second.dueWorkDeferred());
    }

    @Test
    void duplicateAndCancelledActionsAreExplicit() {
        ScheduledActionQueue queue = new ScheduledActionQueue();
        ScheduledAction action = action("schedule:a", 10L, 0, "settlement:a", 1);
        queue.schedule(action);
        assertThrows(IllegalArgumentException.class, () -> queue.schedule(action));
        assertTrue(queue.cancel(action.id()));
        assertFalse(queue.cancel(action.id()));
        assertEquals(0, queue.size());
    }

    @Test
    void eligibleHeadStillFencesEarlierWorkCreatedAfterBatchAdmission() {
        ScheduledActionQueue queue = new ScheduledActionQueue();
        ScheduledAction held = action("schedule:held", 1L, 0, "settlement:a", 1);
        ScheduledAction later = action("schedule:later", 10L, 0, "settlement:b", 1);
        ScheduledAction inserted = action("schedule:inserted", 5L, 0, "settlement:c", 1);
        java.util.function.Predicate<ScheduledAction> eligible = action -> !action.equals(held);
        queue.schedule(held); queue.schedule(later);
        assertEquals(List.of(later), queue.selectDue(new SimInstant(10L), new WorkBudget(1, 1), eligible).admitted());
        queue.schedule(inserted);
        assertEquals(inserted, queue.selectDue(new SimInstant(10), new WorkBudget(1, 1), eligible).admitted().getFirst(),
                "a newly READY earlier action precedes a formerly selected later candidate");
        queue.cancel(inserted.id());
        queue.cancel(later.id());
        assertFalse(queue.containsExact(later), "cancelled snapshot entries cannot run");
        assertEquals(List.of(held), queue.snapshot());
    }

    @Test
    void transactionOverlayLeavesFutureWorkUntouchedUntilItsCanonicalCommit() {
        ScheduledActionQueue queue = new ScheduledActionQueue();
        ScheduledAction first = action("schedule:first", 10L, 0, "settlement:a", 1);
        ScheduledAction second = action("schedule:second", 20L, 0, "settlement:b", 1);
        ScheduledAction replacement = action("schedule:replacement", 15L, 0, "settlement:c", 1);
        queue.schedule(first); queue.schedule(second);

        ScheduledActionQueue.Mutation mutation = queue.beginMutation();
        assertTrue(mutation.cancel(first.id()));
        mutation.schedule(replacement);

        assertEquals(List.of(first, second), queue.snapshot(), "a failed WAL append must leave canonical future work unchanged");
        assertEquals(replacement, mutation.head(), "the pending transaction still validates its own effective queue");

        mutation.commit();
        assertEquals(List.of(replacement, second), queue.snapshot());
        assertThrows(IllegalStateException.class, () -> mutation.schedule(first));
    }

    private static ScheduledAction action(String id, long dueAt, int priority, String subject, int weight) {
        return new ScheduledAction(new ScheduleId(id), new SimInstant(dueAt), priority,
                new SubjectId(subject), "process.tick", weight);
    }

    @Test
    void referenceDeltaContainsOnlyFinalRetainedCreationsAndReplacements() {
        ScheduledActionQueue queue = new ScheduledActionQueue();
        ScheduledAction original = action("schedule:original", 10L, 0, "settlement:a", 1);
        ScheduledAction transientAction = action("schedule:temporary", 20L, 0, "settlement:b", 1);
        ScheduledAction replacement = action("schedule:original", 30L, 0, "settlement:c", 1);
        queue.schedule(original);
        var mutation = queue.beginMutation();
        mutation.schedule(transientAction);
        mutation.cancel(transientAction.id());
        mutation.cancel(original.id());
        mutation.schedule(replacement);
        assertEquals(List.of(replacement), mutation.retainedChanges());
        assertEquals(List.of(original), queue.snapshot());
        mutation.commit();
        assertEquals(List.of(replacement), queue.snapshot());
    }
}
