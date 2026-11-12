package io.farfrontier.palemirror.frontier.v3.kernel;

import io.farfrontier.palemirror.frontier.v3.api.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ScheduleAdmissionIndexTest {
    private static final ScheduledAction FIRST = action("first", 1);
    private static final ScheduledAction SECOND = action("second", 2);
    private record State(Object stock, boolean hasStock, Object unrelated) { }
    private static ScheduledAction action(String id, long tick) {
        return new ScheduledAction(new ScheduleId("schedule:" + id), new SimInstant(tick), 1,
                new SubjectId("subject:" + id), "test.review", 1);
    }
    @Test void theSamePassCannotReuseAHoldPastItsDeclaredTimeBoundary() {
        var index = new ScheduleAdmissionIndex<Integer>(new ScheduledActionPlanner<>() {
            public List<ProposedEvent> plan(Integer state, ScheduledAction action) { return List.of(); }
            public boolean admissionInPreparation(ScheduledAction action) { return true; }
        }, 8);
        var end = new SimInstant(3); index.begin(new WorkBudget(4, 4));
        assertTrue(index.acceptPreparedHold(0, FIRST, ScheduledHold.until(FIRST, Set.of(FIRST.subject()), end, value -> true), FIRST.dueAt()));
        assertEquals(ScheduleAdmissionIndex.Decision.HELD, index.recheckSelected(0, FIRST, new SimInstant(2)));
        assertEquals(ScheduleAdmissionIndex.Decision.READY, index.recheckSelected(0, FIRST, end));
        assertTrue(index.recheckAt(FIRST).isEmpty());
    }
    @Test void classificationExhaustionCannotConsumeReadyValidationAndBothAreBounded() {
        var index = new ScheduleAdmissionIndex<Integer>((s, a) -> List.of(), 8);
        var budget = new WorkBudget(1, 1); index.begin(budget);
        for (int i = 0; i < budget.maxClassificationEvaluations(); i++)
            assertEquals(ScheduleAdmissionIndex.Decision.READY, index.assess(0, FIRST, FIRST.dueAt()));
        assertEquals(ScheduleAdmissionIndex.Decision.DEFERRED, index.assess(0, FIRST, FIRST.dueAt()));
        assertEquals(ScheduleAdmissionIndex.Decision.READY, index.recheckSelected(0, SECOND, SECOND.dueAt()));
        assertEquals(ScheduleAdmissionIndex.Decision.DEFERRED, index.recheckSelected(0, SECOND, SECOND.dueAt()));
        assertEquals(budget.maxAdmissionEvaluations(), budget.maxClassificationEvaluations() + budget.maxExecutionEvaluations());
        var executionOnly = new WorkConsumption(0, 0, budget.maxClassificationEvaluations(), 0).remaining(budget).orElseThrow();
        assertEquals(0, executionOnly.maxClassificationEvaluations());
        assertEquals(budget.maxExecutionEvaluations(), executionOnly.maxExecutionEvaluations(),
                "consumption cannot discard the independent READY allowance");
    }
    @Test void samePassRefusalRequiresExactStateAndNewTurnsStillNeedOwnerProof() {
        var checks = new AtomicInteger();
        var index = new ScheduleAdmissionIndex<State>(new ScheduledActionPlanner<>() {
            public List<ProposedEvent> plan(State s, ScheduledAction a) { return List.of(); }
            public boolean held(State s, ScheduledAction a) { checks.incrementAndGet(); return !s.hasStock(); }
        }, 8);
        var old = new State(new Object(), false, new Object()); index.begin(new WorkBudget(4, 4));
        assertEquals(ScheduleAdmissionIndex.Decision.HELD, index.assess(old, FIRST, FIRST.dueAt()));
        assertEquals(ScheduleAdmissionIndex.Decision.HELD, index.recheckSelected(old, FIRST, FIRST.dueAt()));
        assertEquals(1, checks.get());
        var changed = new State(new Object(), true, old.unrelated());
        assertEquals(ScheduleAdmissionIndex.Decision.READY, index.recheckSelected(changed, FIRST, FIRST.dueAt()));
        index.begin(new WorkBudget(4, 4)); index.assess(old, FIRST, FIRST.dueAt());
        assertEquals(3, checks.get(), "a new pass cannot reuse an unproved refusal");
    }
    @Test void completeOwnerProofAvoidsBusinessChecksAndChangedDependencyInvalidatesIt() {
        var checks = new AtomicInteger();
        var index = new ScheduleAdmissionIndex<State>(new ScheduledActionPlanner<>() {
            public List<ProposedEvent> plan(State s, ScheduledAction a) { return List.of(); }
            public boolean held(State s, ScheduledAction a) { checks.incrementAndGet(); return !s.hasStock(); }
            public Optional<ScheduledHold<State>> holdProof(State s, ScheduledAction a) {
                return Optional.of(ScheduledHold.untimed(a, Set.of(a.subject()), next -> next.stock() == s.stock()));
            }
        }, 8);
        var old = new State(new Object(), false, new Object()); index.begin(new WorkBudget(1, 1));
        index.assess(old, FIRST, FIRST.dueAt());
        for (int i = 0; i < 100; i++) {
            index.begin(new WorkBudget(1, 1));
            assertEquals(ScheduleAdmissionIndex.Decision.HELD, index.assess(new State(old.stock(), false, new Object()), FIRST, FIRST.dueAt()));
        }
        assertEquals(1, checks.get());
        index.begin(new WorkBudget(1, 1));
        assertEquals(ScheduleAdmissionIndex.Decision.READY, index.recheckSelected(new State(new Object(), true, new Object()), FIRST, FIRST.dueAt()));
        assertEquals(2, checks.get());
    }
    @Test void confirmedRefusalSharesItsWakeKeysWithinOneExactPassButChangedStateIsReevaluated() {
        var validity = new AtomicInteger(); var keys = new AtomicInteger();
        var index = new ScheduleAdmissionIndex<State>(new ScheduledActionPlanner<>() {
            public List<ProposedEvent> plan(State s, ScheduledAction a) { return List.of(); }
            public boolean held(State s, ScheduledAction a) { return !s.hasStock(); }
            public Optional<ScheduledHold<State>> holdProof(State s, ScheduledAction a) {
                return Optional.of(ScheduledHold.untimed(a, Set.of(a.subject()), next -> { validity.incrementAndGet(); return next.stock() == s.stock(); }));
            }
            public Set<SubjectId> holdWakeKeys(State s, ScheduledAction a) { keys.incrementAndGet(); return Set.of(SECOND.subject()); }
        }, 8);
        var state = new State(new Object(), false, new Object()); index.begin(new WorkBudget(4, 4));
        assertEquals(ScheduleAdmissionIndex.Decision.HELD, index.assess(state, FIRST, FIRST.dueAt()));
        assertEquals(Set.of(FIRST.subject()), index.wakeKeys(state, FIRST, FIRST.dueAt()));
        assertEquals(Set.of(FIRST.subject()), index.wakeKeys(state, FIRST, FIRST.dueAt()));
        assertEquals(1, validity.get()); assertEquals(0, keys.get());
        index.begin(new WorkBudget(4, 4)); index.assess(state, FIRST, FIRST.dueAt()); index.wakeKeys(state, FIRST, FIRST.dueAt());
        assertEquals(2, validity.get(), "a new pass revalidates owner proof");
        var changed = new State(new Object(), true, new Object());
        assertEquals(ScheduleAdmissionIndex.Decision.READY, index.recheckSelected(changed, FIRST, FIRST.dueAt()));
        assertEquals(Set.of(SECOND.subject()), index.wakeKeys(changed, FIRST, FIRST.dueAt())); assertEquals(1, keys.get());
    }

}
