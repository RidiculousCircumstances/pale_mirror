package io.farfrontier.palemirror.frontier.v3.kernel;

import io.farfrontier.palemirror.frontier.v3.api.*;
import java.util.*;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ScheduledAdvisoryKernelTest {
    @Test void timedOwnerWaitReopensWithoutAWorldEventAndRecoveryKeepsTheOriginalDueAction() {
        for (var keys : List.of(Set.<SubjectId>of(), Set.of(SUBJECT))) {
            var action = scheduled("schedule:timed-owner-wait", SUBJECT.value(), 1, 1);
            var deadline = new SimInstant(5); var prepared = new AtomicInteger();
            var planner = new ScheduledActionPlanner<Counter>() {
                public boolean admissionInPreparation(ScheduledAction value) { return true; }
                public boolean held(Counter state, ScheduledAction value) { throw new AssertionError("timed wait reran host admission"); }
                public List<ProposedEvent> plan(Counter state, ScheduledAction value) { throw new AssertionError("timed wait entered exact preparation"); }
                public Optional<ScheduledAdvisory<Counter>> advice(Counter state, ScheduledAction value, SimInstant at) {
                    return Optional.of(ScheduledAdvisory.owned(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, value.subject()), () -> {
                        prepared.incrementAndGet();
                        if (at.compareTo(deadline) < 0) return ScheduledAdvisory.Completion.waiting(
                                ScheduledHold.until(value, keys, deadline, current -> current.value() == 0));
                        return (current, now) -> Optional.of(new ScheduledPreparation.Ready(() -> List.of(new ProposedEvent(value.subject(), new Delta(1)))));
                    }));
                }
            };
            var engine = schedulingEngine(planner, List.of(action)); var budget = new WorkBudget(16, 16);
            engine.advanceTo(new SimInstant(1), budget);
            assertEquals(List.of(action), engine.scheduledActions()); assertTrue(engine.transactions().isEmpty());
            engine.advanceTo(new SimInstant(4), budget);
            assertEquals(1, prepared.get(), "a declared time boundary must not become per-tick polling");
            var recovered = FrontierEngines.recoverCanonicalStateAccess(schedulingConfiguration(planner, List.of(action)),
                    new io.farfrontier.palemirror.frontier.v3.persistence.RecoveryImage(WORLD,
                            Optional.of(new io.farfrontier.palemirror.frontier.v3.persistence.SnapshotRecord(engine.checkpoint(), 20)), List.of()));
            assertTrue(recovered.retainsScheduledAction(action), "the disposable wait never replaces its durable action");
            var result = engine.advanceTo(deadline, budget);
            assertEquals(EngineStatus.Kind.ACTIVE, result.status().kind(), result.status().toString());
            recovered.advanceTo(deadline, budget);
            assertEquals(new Counter(1), engine.canonicalState().state());
            assertEquals(engine.canonicalState().state(), recovered.canonicalState().state());
            assertTrue(engine.scheduledActions().isEmpty()); assertFalse(recovered.retainsScheduledAction(action));
            assertEquals(1, engine.transactions().size(), "expiry is a readiness transition, not a retry WAL entry");
            assertEquals(1, recovered.canonicalState().revision().value());
            var fastForward = schedulingEngine(planner, List.of(action));
            var advanced = fastForward.advanceTo(new SimInstant(10), budget);
            assertEquals(EngineStatus.Kind.ACTIVE, advanced.status().kind(), advanced.status().toString());
            assertEquals(new Counter(1), fastForward.canonicalState().state(), "a long horizon cannot park a proof which expires within it");
            assertTrue(fastForward.scheduledActions().isEmpty());
        }
    }
    @Test void checkedReadyOwnerCanPublishWhileAnUnpublishedExactCalculationIsBlocked() {
        for (var outcome : List.of("READY", "STALE", "EXACT_REQUIRED", "NO_NEW_ADMISSION", "NO_WEIGHT", "PENDING_WAL")) {
            var advice = scheduled("schedule:responsive", "subject:responsive", 1, outcome.equals("NO_WEIGHT") ? 2 : 1);
            var exact = scheduled("schedule:blocked", "subject:blocked", 2, 1);
            var adviceReady = new AtomicBoolean(); var exactReady = new AtomicBoolean();
            var cancelled = new AtomicInteger(); var exactInputs = new ArrayList<Counter>();
            var fallbackInputs = new ArrayList<Counter>();
            var planner = new ScheduledActionPlanner<Counter>() {
                public boolean arbitratesApplications() { return true; }
                public List<ProposedEvent> plan(Counter state, ScheduledAction action) { throw new AssertionError("preparation bypass"); }
                public Optional<ScheduledAdvisory<Counter>> advice(Counter snapshot, ScheduledAction action, SimInstant at) {
                    if (!action.equals(advice)) return Optional.empty();
                    return Optional.of(ScheduledAdvisory.owned(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, advice.subject()),
                            ScheduledAdviceService.RESPONSIVE, ScheduledExecutionUrgency.COMBAT, () -> (current, now) -> {
                        if (outcome.equals("STALE") || !snapshot.equals(current)) return Optional.empty();
                        if (outcome.equals("EXACT_REQUIRED")) return Optional.of(() -> {
                            fallbackInputs.add(current);
                            return () -> List.of(new ProposedEvent(advice.subject(), new Delta(10)));
                        });
                        return Optional.of(new ScheduledPreparation.Ready(() -> List.of(new ProposedEvent(advice.subject(), new Delta(10)))));
                    }));
                }
                public Optional<ScheduledAdviceCalculation<Counter>> beginAdvice(ScheduledAdvisory<Counter> work) {
                    var result = work.prepare();
                    return Optional.of(new ScheduledAdviceCalculation<>() {
                        public boolean ready() { return adviceReady.get(); }
                        public Optional<ScheduledAdvisory.Completion<Counter>> poll() { return ready() ? Optional.of(result) : Optional.empty(); }
                    });
                }
                public ScheduledCalculation begin(Counter state, ScheduledAction action, SimInstant at) {
                    assertEquals(exact, action); exactInputs.add(state);
                    return new ScheduledCalculation() {
                        public Optional<List<ProposedEvent>> poll() {
                            return exactReady.get() ? Optional.of(List.of(new ProposedEvent(exact.subject(), new Delta(1)))) : Optional.empty();
                        }
                        public void cancel() { cancelled.incrementAndGet(); }
                    };
                }
            };
            var walReady = new AtomicBoolean(!outcome.equals("PENDING_WAL")); var writes = new AtomicInteger();
            var records = new ArrayList<TransactionRecord>();
            FrontierCanonicalStateAccess<Counter, CounterProjection> recovered = null;
            var disk = new TransactionCommitter() {
                public void commit(TransactionRecord transaction, io.farfrontier.palemirror.frontier.v3.persistence.Durability durability) {
                    throw new AssertionError("blocking WAL bypass");
                }
                public Confirmation prepare(TransactionRecord transaction, io.farfrontier.palemirror.frontier.v3.persistence.Durability durability) {
                    writes.incrementAndGet(); records.add(transaction); return walReady::get;
                }
            };
            var engine = FrontierEngines.createCanonicalStateAccess(schedulingConfiguration(planner, List.of(advice, exact)).withTransactionCommitter(disk));
            engine.advanceTo(new SimInstant(3), new WorkBudget(16, 16));
            assertTrue(engine.hasPendingCalculation()); assertEquals(List.of(new Counter(0)), exactInputs);
            assertEquals(new Counter(0), engine.canonicalState().state(), "unready advice cannot interrupt another owner");
            adviceReady.set(true);
            if (outcome.equals("NO_NEW_ADMISSION") || outcome.equals("NO_WEIGHT")) {
                exactReady.set(true);
                engine.advanceTo(new SimInstant(4), new WorkBudget(1, 1, 8, outcome.equals("NO_NEW_ADMISSION") ? 0 : 1, 2));
                assertEquals(new Counter(1), engine.canonicalState().state(), "unadmittable advice cannot fence an already-admitted completion: " + outcome);
                assertEquals(0, cancelled.get()); assertFalse(engine.hasPendingCalculation());
                assertEquals(List.of(advice), engine.checkpoint().schedules()); continue;
            }
            var applied = engine.advanceTo(new SimInstant(4), new WorkBudget(1, 1));
            assertEquals(EngineStatus.Kind.ACTIVE, applied.status().kind(), outcome);
            if (outcome.equals("PENDING_WAL")) {
                assertTrue(engine.hasPendingCommit()); assertFalse(engine.advanceDurability());
                assertEquals(new Counter(0), engine.canonicalState().state(), "Ready grants no publication before the original WAL acknowledgment");
                assertEquals(WorkConsumption.NONE, engine.advanceTo(new SimInstant(5), new WorkBudget(16, 16)).consumed());
                assertEquals(1, writes.get()); assertEquals(List.of(new Counter(0)), exactInputs);
                walReady.set(true); assertTrue(engine.advanceDurability()); assertFalse(engine.hasPendingCommit());
                recovered = FrontierEngines.recoverCanonicalStateAccess(schedulingConfiguration(planner, List.of(advice, exact)),
                        new io.farfrontier.palemirror.frontier.v3.persistence.RecoveryImage(WORLD, Optional.empty(), List.copyOf(records)));
                assertEquals(new Counter(10), recovered.canonicalState().state());
                assertEquals(List.of(exact), recovered.checkpoint().schedules(), "recovery retains the displaced action, not its cancelled computation");
            }
            if (outcome.equals("READY") || outcome.equals("PENDING_WAL")) {
                assertEquals(new Counter(10), engine.canonicalState().state(), "a blocked pure calculation cannot fence checked publication");
                assertEquals(1, cancelled.get()); assertFalse(engine.hasPendingCalculation());
                assertEquals(List.of(exact), engine.checkpoint().schedules(), "cancelling preparation must retain the canonical original action");
                engine.advanceTo(new SimInstant(5), new WorkBudget(1, 1));
                assertEquals(List.of(new Counter(0), new Counter(10)), exactInputs, "the retained action must rebuild against the published state");
            } else {
                assertEquals(new Counter(0), engine.canonicalState().state(), outcome);
                assertEquals(0, cancelled.get(), "rejection or more exact work cannot displace a valid ongoing calculation");
                assertTrue(engine.hasPendingCalculation()); assertTrue(fallbackInputs.isEmpty());
            }
            exactReady.set(true);
            engine.advanceTo(new SimInstant(6), new WorkBudget(16, 16));
            assertEquals(new Counter(outcome.equals("STALE") ? 1 : 11), engine.canonicalState().state(), outcome);
            assertEquals(outcome.equals("EXACT_REQUIRED") ? List.of(new Counter(1)) : List.of(), fallbackInputs);
            assertFalse(engine.checkpoint().schedules().contains(exact), "the original action completes exactly once");
            if (recovered != null) {
                recovered.advanceTo(new SimInstant(7), new WorkBudget(16, 16));
                assertEquals(new Counter(11), recovered.canonicalState().state());
                assertTrue(recovered.checkpoint().schedules().isEmpty(), "restart neither loses the displaced work nor repeats the already published result");
            }
        }
    }

    @Test void writerArbitrationMayChooseAReadyUrgentOwnerButCannotBypassFreshnessOrLoseAnotherAction() {
        var older=scheduled("schedule:older",SUBJECT.value(),1,1);
        var urgent=scheduled("schedule:urgent","subject:guard",2,1);
        var ready=new AtomicBoolean();var returns=new AtomicInteger();var readyHeads=new AtomicInteger();
        var planner=new ScheduledActionPlanner<Counter>() {
            public boolean arbitratesApplications(){return true;}
            public ScheduledApplicationTurn applicationTurn(List<ScheduledApplicationTurn.Candidate> candidates) {
                readyHeads.set((int)candidates.stream().filter(ScheduledApplicationTurn.Prepared.class::isInstance).count());
                var selected=candidates.stream().filter(value->value instanceof ScheduledApplicationTurn.Prepared prepared
                        && prepared.urgency()==ScheduledExecutionUrgency.COMBAT).findFirst().orElse(candidates.getFirst());
                return new ScheduledApplicationTurn() {
                    public Candidate selected(){return selected;}
                    public void close(){returns.incrementAndGet();}
                };
            }
            public List<ProposedEvent> plan(Counter state,ScheduledAction action){throw new AssertionError("owner bypass");}
            public Optional<ScheduledAdvisory<Counter>> advice(Counter state,ScheduledAction action,SimInstant at) {
                var owner=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,action.subject());
                return Optional.of(ScheduledAdvisory.owned(owner,action.equals(urgent)?ScheduledAdviceService.RESPONSIVE:ScheduledAdviceService.ORDINARY,
                        action.equals(urgent)?ScheduledExecutionUrgency.COMBAT:ScheduledExecutionUrgency.ORDINARY,
                        ()->(current,now)->current.equals(state)?Optional.of(new ScheduledPreparation.Ready(()->List.of(
                                new ProposedEvent(action.subject(),new Delta(action.equals(urgent)?100:1))))):Optional.empty()));
            }
            public Optional<ScheduledAdviceCalculation<Counter>> beginAdvice(ScheduledAdvisory<Counter> advice) {
                var result=advice.prepare();
                return Optional.of(new ScheduledAdviceCalculation<>() {
                    public boolean ready(){return ready.get();}
                    public Optional<ScheduledAdvisory.Completion<Counter>> poll(){return ready.get()?Optional.of(result):Optional.empty();}
                });
            }
        };
        var engine=schedulingEngine(planner,List.of(older,urgent));
        engine.advanceTo(new SimInstant(2),new WorkBudget(2,2));
        assertEquals(2,returns.get());assertEquals(new Counter(0),engine.canonicalState().state());
        ready.set(true);var published=engine.advanceTo(new SimInstant(3),new WorkBudget(1,1));
        assertEquals(EngineStatus.Kind.ACTIVE,published.status().kind());assertEquals(2,readyHeads.get());
        assertEquals(new Counter(100),engine.canonicalState().state());assertEquals(List.of(older),engine.scheduledActions());
        assertEquals(3,returns.get());
        engine.advanceTo(new SimInstant(4),new WorkBudget(1,1));
        assertEquals(new Counter(100),engine.canonicalState().state(),"the older result must fail its original dependency proof");
        assertEquals(List.of(older),engine.scheduledActions());assertEquals(4,returns.get());
        engine.advanceTo(new SimInstant(5),new WorkBudget(2,2));
        assertEquals(new Counter(101),engine.canonicalState().state());assertTrue(engine.scheduledActions().isEmpty());
    }

    @Test void workerWaitParksWithoutHostBusinessAdmissionOrWalAndWakesOnItsActualInput() {
        var waiting = scheduled("schedule:owner-wait", SUBJECT.value(), 1, 1);
        var other = scheduled("schedule:other-owner-ready", "subject:other-owner", 2, 1);
        var prepared = new AtomicInteger(); var activated = new AtomicInteger();
        var planner = new ScheduledActionPlanner<Counter>() {
            public boolean admissionInPreparation(ScheduledAction action) { return true; }
            public boolean held(Counter state, ScheduledAction action) { throw new AssertionError("business admission ran on the host"); }
            public List<ProposedEvent> plan(Counter state, ScheduledAction action) { throw new AssertionError("owner preparation bypass"); }
            public Set<SubjectId> wakeKeys(Counter before, Counter after, FrontierEvent event) { return Set.of(SUBJECT); }
            public Optional<ScheduledAdvisory<Counter>> advice(Counter snapshot, ScheduledAction action, SimInstant at) {
                var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, action.subject());
                return Optional.of(ScheduledAdvisory.owned(owner, () -> {
                    prepared.incrementAndGet();
                    if (action.equals(waiting) && snapshot.value() < 100) return new ScheduledAdvisory.Completion<>() {
                        public Optional<ScheduledWait<Counter>> hold(Counter current, SimInstant now) {
                            return Optional.of(new ScheduledWait<>(ScheduledHold.untimed(action, Set.of(SUBJECT),
                                    value -> value.value() < 100), activated::incrementAndGet));
                        }
                        public Optional<ScheduledPreparation> revalidate(Counter current, SimInstant now) {
                            throw new AssertionError("a valid owner wait is not an event preparation");
                        }
                    };
                    return (current, now) -> Optional.of(new ScheduledPreparation.Ready(() ->
                            List.of(new ProposedEvent(action.subject(), new Delta(action.equals(waiting) ? 10 : 1)))));
                }));
            }
        };
        var engine = schedulingEngine(planner, List.of(waiting, other)); var budget = new WorkBudget(16, 16);
        engine.advanceTo(new SimInstant(2), budget);
        assertEquals(new Counter(1), engine.canonicalState().state());
        assertEquals(1, engine.transactions().size(), "parking does not invent a retry transaction");
        assertFalse(engine.hasPendingCalculation()); assertEquals(1, activated.get()); assertEquals(2, prepared.get());
        for (int tick = 3; tick <= 20; tick++) engine.advanceTo(new SimInstant(tick), budget);
        assertEquals(2, prepared.get(), "unchanged business wait keeps its validated proof");
        var id = new CommandId("test:owner-input-arrived");
        assertInstanceOf(CommandResult.Accepted.class, engine.submit(new FrontierCommand(FrontierCommand.SCHEMA_VERSION, id, WORLD,
                engine.canonicalState().revision(), engine.canonicalState().instant(), SUBJECT, CauseChain.root(id), new Delta(99))));
        engine.advanceTo(new SimInstant(21), budget);
        assertEquals(new Counter(110), engine.canonicalState().state());
        assertTrue(engine.scheduledActions().isEmpty()); assertEquals(1, activated.get()); assertEquals(3, prepared.get());
    }

    @Test void aForeignWaitCannotActivateSubscriptionsOrConsumeTheRetainedAction() {
        var action = scheduled("schedule:held-here", SUBJECT.value(), 1, 1);
        var foreign = scheduled("schedule:held-elsewhere", "subject:foreign", 1, 1);
        var activated = new AtomicInteger();
        var planner = new ScheduledActionPlanner<Counter>() {
            public List<ProposedEvent> plan(Counter state, ScheduledAction due) { throw new AssertionError("owner bypass"); }
            public Optional<ScheduledAdvisory<Counter>> advice(Counter state, ScheduledAction due, SimInstant at) {
                return Optional.of(() -> new ScheduledAdvisory.Completion<>() {
                    public Optional<ScheduledPreparation> revalidate(Counter current, SimInstant now) { throw new AssertionError("foreign publication"); }
                    public Optional<ScheduledWait<Counter>> hold(Counter current, SimInstant now) {
                        return Optional.of(new ScheduledWait<>(ScheduledHold.untimed(foreign, Set.of(), ignored -> true), activated::incrementAndGet));
                    }
                });
            }
        };
        var engine = schedulingEngine(planner, List.of(action));
        var result = engine.advanceTo(new SimInstant(1), new WorkBudget(8, 8));
        assertEquals(EngineStatus.Kind.QUARANTINED, result.status().kind());
        assertEquals(0, activated.get()); assertEquals(new Counter(0), engine.canonicalState().state());
        assertEquals(List.of(action), engine.scheduledActions());
    }

    @Test void lateWaitForAnAlreadyChangedConditionIsDiscardedWithoutActivationOrLostWork() {
        var first = scheduled("schedule:late-owner-wait", SUBJECT.value(), 1, 1);
        var other = scheduled("schedule:late-other-owner", "subject:late-other", 2, 1);
        var released = new AtomicBoolean(); var activated = new AtomicInteger();
        var planner = new ScheduledActionPlanner<Counter>() {
            public boolean admissionInPreparation(ScheduledAction action) { return true; }
            public boolean held(Counter state, ScheduledAction action) { throw new AssertionError("host admission"); }
            public List<ProposedEvent> plan(Counter state, ScheduledAction action) { throw new AssertionError("owner bypass"); }
            public Optional<ScheduledAdvisory<Counter>> advice(Counter snapshot, ScheduledAction action, SimInstant at) {
                return Optional.of(ScheduledAdvisory.owned(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, action.subject()), () -> {
                    if (action.equals(first) && snapshot.value() == 0) return new ScheduledAdvisory.Completion<>() {
                        public Optional<ScheduledWait<Counter>> hold(Counter current, SimInstant now) {
                            return Optional.of(new ScheduledWait<>(ScheduledHold.untimed(action, Set.of(SUBJECT), value -> value.value() == 0),
                                    activated::incrementAndGet));
                        }
                        public Optional<ScheduledPreparation> revalidate(Counter current, SimInstant now) {
                            throw new AssertionError("stale refusal cannot become a publication");
                        }
                    };
                    return (current, now) -> Optional.of(new ScheduledPreparation.Ready(() ->
                            List.of(new ProposedEvent(action.subject(), new Delta(action.equals(first) ? 10 : 1)))));
                }));
            }
            public Optional<ScheduledAdviceCalculation<Counter>> beginAdvice(ScheduledAdvisory<Counter> work) {
                if (!work.executionOwner().subject().equals(first.subject()) || released.get())
                    return ScheduledActionPlanner.super.beginAdvice(work);
                var result = work.prepare();
                return Optional.of(new ScheduledAdviceCalculation<>() {
                    public boolean ready() { return released.get(); }
                    public Optional<ScheduledAdvisory.Completion<Counter>> poll() { return released.get() ? Optional.of(result) : Optional.empty(); }
                });
            }
        };
        var engine = schedulingEngine(planner, List.of(first, other)); var budget = new WorkBudget(16, 16);
        engine.advanceTo(new SimInstant(2), budget);
        assertEquals(new Counter(1), engine.canonicalState().state(), "the other owner publishes while the first prepares");
        released.set(true); engine.advanceTo(new SimInstant(3), budget);
        assertEquals(new Counter(1), engine.canonicalState().state()); assertEquals(0, activated.get());
        assertEquals(List.of(first), engine.scheduledActions());
        engine.advanceTo(new SimInstant(4), budget);
        assertEquals(new Counter(11), engine.canonicalState().state()); assertTrue(engine.scheduledActions().isEmpty());
        assertEquals(0, activated.get());
    }

    @Test void declaredWorkerAdmissionCannotFallThroughToOwnerlessInlinePolicy() {
        var action = scheduled("schedule:missing-owner-capability", SUBJECT.value(), 1, 1);
        var planner = new ScheduledActionPlanner<Counter>() {
            public boolean admissionInPreparation(ScheduledAction due) { return true; }
            public boolean held(Counter state, ScheduledAction due) { throw new AssertionError("host business admission"); }
            public List<ProposedEvent> plan(Counter state, ScheduledAction due) { throw new AssertionError("ownerless inline policy"); }
        };
        var engine = schedulingEngine(planner, List.of(action));
        var result = engine.advanceTo(new SimInstant(1), new WorkBudget(8, 8));
        assertEquals(EngineStatus.Kind.QUARANTINED, result.status().kind());
        assertEquals(new Counter(0), engine.canonicalState().state()); assertEquals(List.of(action), engine.scheduledActions());
    }

    @Test void recoveryRebuildsAnOwnerWaitWithoutPersistingItsSubscriptionsOrExecutingItTwice() {
        var action = scheduled("schedule:recovered-owner-wait", SUBJECT.value(), 1, 1);
        var activated = new AtomicInteger(); var prepared = new AtomicInteger();
        var planner = new ScheduledActionPlanner<Counter>() {
            public boolean admissionInPreparation(ScheduledAction due) { return true; }
            public boolean held(Counter state, ScheduledAction due) { throw new AssertionError("host business admission"); }
            public List<ProposedEvent> plan(Counter state, ScheduledAction due) { throw new AssertionError("owner bypass"); }
            public Set<SubjectId> wakeKeys(Counter before, Counter after, FrontierEvent event) { return Set.of(SUBJECT); }
            public Optional<ScheduledAdvisory<Counter>> advice(Counter state, ScheduledAction due, SimInstant at) {
                return Optional.of(ScheduledAdvisory.owned(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, SUBJECT), () -> {
                    prepared.incrementAndGet();
                    if (state.value() == 0) return new ScheduledAdvisory.Completion<>() {
                        public Optional<ScheduledPreparation> revalidate(Counter current, SimInstant now) { return Optional.empty(); }
                        public Optional<ScheduledWait<Counter>> hold(Counter current, SimInstant now) {
                            return Optional.of(new ScheduledWait<>(ScheduledHold.untimed(due, Set.of(SUBJECT), value -> value.value() == 0),
                                    activated::incrementAndGet));
                        }
                    };
                    return (current, now) -> Optional.of(new ScheduledPreparation.Ready(() -> List.of(new ProposedEvent(SUBJECT, new Delta(10)))));
                }));
            }
        };
        var config = schedulingConfiguration(planner, List.of(action));
        var original = FrontierEngines.createCanonicalStateAccess(config);
        assertTrue(original.advanceTo(new SimInstant(1), new WorkBudget(16, 16)).transactions().isEmpty());
        var saved = original.checkpoint(); assertEquals(List.of(action), saved.schedules());
        assertEquals(1, activated.get()); assertEquals(1, prepared.get());
        var recovered = FrontierEngines.recoverCanonicalStateAccess(config,
                new io.farfrontier.palemirror.frontier.v3.persistence.RecoveryImage(WORLD,
                        Optional.of(new io.farfrontier.palemirror.frontier.v3.persistence.SnapshotRecord(saved, 0)), List.of()));
        assertEquals(1, activated.get(), "hydration never activates an old mailbox or replays a native effect");
        assertTrue(recovered.advanceTo(new SimInstant(2), new WorkBudget(16, 16)).transactions().isEmpty());
        assertEquals(2, prepared.get()); assertEquals(2, activated.get());
        var id = new CommandId("test:recovered-wait-input");
        assertInstanceOf(CommandResult.Accepted.class, recovered.submit(new FrontierCommand(FrontierCommand.SCHEMA_VERSION, id, WORLD,
                recovered.canonicalState().revision(), recovered.canonicalState().instant(), SUBJECT, CauseChain.root(id), new Delta(1))));
        assertEquals(1, recovered.advanceTo(new SimInstant(3), new WorkBudget(16, 16)).transactions().size());
        assertEquals(new Counter(11), recovered.canonicalState().state());
        assertTrue(recovered.checkpoint().schedules().isEmpty());
        assertTrue(recovered.advanceTo(new SimInstant(4), new WorkBudget(16, 16)).transactions().isEmpty());
        assertEquals(new Counter(11), recovered.canonicalState().state());
    }

    @Test void unfinishedOrdinaryAdviceCannotConsumeTheResponsiveKernelReserve() {
        var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, new SubjectId("settlement:saturated"));
        var ordinaryStarts = new AtomicInteger(); var urgentStarts = new AtomicInteger();
        var actions = new ArrayList<ScheduledAction>();
        for (int index = 0; index < 10; index++) actions.add(scheduled("schedule:ordinary-"+index,"resident:ordinary-"+index,1,1));
        var urgent = scheduled("schedule:responsive", "resident:safety", 2, 1); actions.add(urgent);
        var planner = new ScheduledActionPlanner<Counter>() {
            public List<ProposedEvent> plan(Counter state, ScheduledAction action) { throw new AssertionError("advice bypass"); }
            public Optional<ScheduledAdvisory<Counter>> advice(Counter state, ScheduledAction action, SimInstant at) {
                var service = action.equals(urgent) ? ScheduledAdviceService.RESPONSIVE : ScheduledAdviceService.ORDINARY;
                return Optional.of(ScheduledAdvisory.owned(owner, service, () -> (current, now) -> Optional.of(
                        new ScheduledPreparation.Ready(() -> List.of(new ProposedEvent(action.subject(), new Delta(1)))))));
            }
            public Optional<ScheduledAdviceCalculation<Counter>> beginAdvice(ScheduledAdvisory<Counter> work) {
                if (work.executionService() == ScheduledAdviceService.RESPONSIVE) {
                    urgentStarts.incrementAndGet(); return ScheduledActionPlanner.super.beginAdvice(work);
                }
                ordinaryStarts.incrementAndGet(); return Optional.of(new ScheduledAdviceCalculation<>() {
                    public Optional<ScheduledAdvisory.Completion<Counter>> poll() { return Optional.empty(); }
                    public boolean ready() { return false; }
                    public void cancel() { }
                });
            }
        };
        var engine = schedulingEngine(planner, actions);
        engine.advanceTo(new SimInstant(2), new WorkBudget(64,64));
        assertEquals(7, ordinaryStarts.get()); assertEquals(1, urgentStarts.get());
        assertEquals(new Counter(1), engine.canonicalState().state());
        assertFalse(engine.hasPendingCalculation()); assertEquals(7, engine.advisoryStatus().inFlight());
        assertEquals(10, engine.scheduledActions().size());
    }
    @Test void fullOwnerWithFreeGlobalCapacityStaysParkedWhileAnotherOwnerPublishes() {
        var full = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, new SubjectId("settlement:full"));
        var foreign = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.HIVE, full.subject());
        var local = scheduled("schedule:local-capacity", "resident:waiting", 1, 1);
        var other = scheduled("schedule:foreign-capacity", "bioform:ready", 2, 1);
        var freed = new AtomicBoolean(); var attempts = new ArrayList<ScheduledExecutionOwner>();
        var planner = new ScheduledActionPlanner<Counter>() {
            public List<ProposedEvent> plan(Counter state, ScheduledAction action) { throw new AssertionError("advice bypass"); }
            public Optional<ScheduledAdvisory<Counter>> advice(Counter state, ScheduledAction action, SimInstant at) {
                return Optional.of(ScheduledAdvisory.owned(action.equals(local) ? full : foreign,
                        () -> (current, now) -> Optional.of(new ScheduledPreparation.Ready(
                                () -> List.of(new ProposedEvent(action.subject(), new Delta(1)))))));
            }
            public java.util.function.BooleanSupplier adviceCapacity(ScheduledAdvisory<Counter> work) {
                var owner = work.executionOwner();
                return () -> !owner.equals(full) || freed.get();
            }
            public Optional<ScheduledAdviceCalculation<Counter>> beginAdvice(ScheduledAdvisory<Counter> work) {
                attempts.add(work.executionOwner());
                assertTrue(adviceCapacity(work).getAsBoolean(), "global room cannot admit a full owner");
                return ScheduledActionPlanner.super.beginAdvice(work);
            }
        };
        var engine = schedulingEngine(planner,List.of(local,other)); var budget = new WorkBudget(16,16);
        engine.advanceTo(new SimInstant(2),budget);
        assertEquals(new Counter(1),engine.canonicalState().state());
        assertEquals(List.of(foreign),attempts,"the same subject text cannot merge HIVE and SETTLEMENT lanes");
        for(int round=0;round<20;round++) {
            var id=new CommandId("test:capacity-interference-"+round);
            assertInstanceOf(CommandResult.Accepted.class,engine.submit(new FrontierCommand(FrontierCommand.SCHEMA_VERSION,
                    id,WORLD,engine.checkpoint().revision(),engine.checkpoint().instant(),SUBJECT,CauseChain.root(id),new Delta(1))));
            assertEquals(WorkConsumption.NONE,engine.advanceTo(new SimInstant(round+3),budget).consumed(),
                    "world changes do not free the full execution owner");
        }
        assertEquals(List.of(foreign),attempts); assertEquals(List.of(local),engine.checkpoint().schedules());
        assertTrue(engine.advisoryStatus().reservation().isEmpty());
        freed.set(true); engine.advanceTo(new SimInstant(23),budget);
        assertEquals(new Counter(22),engine.canonicalState().state());
        assertEquals(List.of(foreign,full),attempts); assertTrue(engine.scheduledActions().isEmpty());
    }
    @Test void capacityLostAfterReservationReleasesItsTicketAndRetriesWithoutBlockingOtherOwners() {
        var advice = scheduled("schedule:capacity-race", "settlement:advice", 1, 1);
        var exact = scheduled("schedule:capacity-predecessor", "settlement:exact", 2, 1);
        var available = new AtomicBoolean(); var exactReady = new AtomicBoolean(); var begun = new AtomicInteger();
        var planner = new ScheduledActionPlanner<Counter>() {
            public List<ProposedEvent> plan(Counter state, ScheduledAction action) { throw new AssertionError("exact preparation bypass"); }
            public boolean adviceAvailable() { return available.get(); }
            public Optional<ScheduledAdvisory<Counter>> advice(Counter state, ScheduledAction action, SimInstant at) {
                return action.equals(advice) ? Optional.of(() -> (current, now) -> Optional.of(
                        () -> () -> List.of(new ProposedEvent(action.subject(), new Delta(10))))) : Optional.empty();
            }
            public Optional<ScheduledAdviceCalculation<Counter>> beginAdvice(ScheduledAdvisory<Counter> work) {
                begun.incrementAndGet(); return ScheduledActionPlanner.super.beginAdvice(work);
            }
            public ScheduledCalculation begin(Counter state, ScheduledAction action, SimInstant at) {
                return () -> exactReady.get() ? Optional.of(List.of(new ProposedEvent(action.subject(), new Delta(1)))) : Optional.empty();
            }
        };
        var engine = schedulingEngine(planner, List.of(advice, exact)); var at = new SimInstant(5);
        var budget = new WorkBudget(16, 16);
        engine.advanceTo(at, budget);
        available.set(true); engine.advanceTo(at, budget);
        assertEquals(Optional.of(advice), engine.advisoryStatus().reservation());
        // A reserved ticket is not a guaranteed worker slot. Another user of the
        // shared host may fill it before the exact predecessor commits.
        available.set(false); exactReady.set(true); engine.advanceTo(at, budget);
        assertEquals(new Counter(1), engine.canonicalState().state());
        assertEquals(0, begun.get()); assertEquals(List.of(advice), engine.checkpoint().schedules());
        assertEquals(1, engine.advisoryStatus().capacityWaiters());
        assertTrue(engine.advisoryStatus().capacityHead().isPresent());
        assertTrue(engine.advisoryStatus().capacityHeadSince().isPresent());
        assertTrue(engine.advisoryStatus().reservation().isEmpty(), "a parked owner cannot retain the runnable capacity ticket");
        available.set(true); engine.advanceTo(at, budget);
        assertEquals(1, begun.get()); assertEquals(new Counter(11), engine.canonicalState().state());
        assertTrue(engine.scheduledActions().isEmpty()); assertTrue(engine.advisoryStatus().reservation().isEmpty());
    }
    @Test void freeAdviceLaneIsReservedDuringAnExactPredecessorWithoutExecutingBeforeIt() {
        var advice = scheduled("schedule:starved-advice", "settlement:advice", 1, 1);
        var first = scheduled("schedule:exact-first", "settlement:first", 2, 1);
        var next = scheduled("schedule:exact-next", "settlement:next", 3, 1);
        var available = new AtomicBoolean(); var exactReady = new AtomicBoolean();
        var begun = new AtomicInteger(); var exactInputs = new ArrayList<Counter>();
        var planner = new ScheduledActionPlanner<Counter>() {
            public List<ProposedEvent> plan(Counter state, ScheduledAction action) { throw new AssertionError("exact preparation bypass"); }
            public boolean adviceAvailable() { return available.get(); }
            public Optional<ScheduledAdvisory<Counter>> advice(Counter state, ScheduledAction action, SimInstant at) {
                if (!action.equals(advice)) return Optional.empty();
                return Optional.of(() -> {
                    assertEquals(new Counter(1), state, "admitted advice uses its committed exact predecessor");
                    return (current, now) -> Optional.of(() -> () -> List.of(new ProposedEvent(action.subject(), new Delta(10))));
                });
            }
            public Optional<ScheduledAdviceCalculation<Counter>> beginAdvice(ScheduledAdvisory<Counter> work) {
                begun.incrementAndGet(); return ScheduledActionPlanner.super.beginAdvice(work);
            }
            public ScheduledCalculation begin(Counter state, ScheduledAction action, SimInstant at) {
                exactInputs.add(state);
                return () -> exactReady.getAndSet(false)
                        ? Optional.of(List.of(new ProposedEvent(action.subject(), new Delta(1)))) : Optional.empty();
            }
        };
        var engine = schedulingEngine(planner, List.of(advice, first, next)); var at = new SimInstant(5);
        var budget = new WorkBudget(16, 16);
        // Busy advice admission must not start its calculation yet.
        // The exact predecessor remains independently runnable.
        engine.advanceTo(at, budget); assertTrue(engine.hasPendingCalculation());
        assertEquals(1, engine.advisoryStatus().capacityWaiters());
        assertTrue(engine.advisoryStatus().capacityHead().isPresent());
        assertTrue(engine.advisoryStatus().capacityHeadSince().isPresent());
        assertTrue(engine.advisoryStatus().reservation().isEmpty());
        available.set(true); engine.advanceTo(at, budget);
        assertEquals(0, begun.get()); assertEquals(new Counter(0), engine.canonicalState().state());
        assertEquals(Optional.of(advice), engine.advisoryStatus().reservation());
        assertEquals(FrontierAdvisoryStatus.Readiness.CHECKING, engine.advisoryStatus().reservationReadiness());
        assertEquals(0, engine.advisoryStatus().inFlight());
        assertTrue(engine.advisoryStatus().capacityHeadSince().isEmpty());
        exactReady.set(true); engine.advanceTo(at, budget);
        assertEquals(1, begun.get(), "continuous asynchronous exact work must not starve an idle advice lane");
        assertEquals(new Counter(11), engine.canonicalState().state());
        assertEquals(List.of(new Counter(0), new Counter(11)), exactInputs);
        assertTrue(engine.hasPendingCalculation(), "the next exact operation keeps its exclusive predecessor");
        assertEquals(List.of(next), engine.checkpoint().schedules());
        assertTrue(engine.advisoryStatus().reservation().isEmpty());
    }
    @Test void slowAdviceDoesNotBlockExactWorkAndObsoleteResultsCannotPublish() {
        var advisory = scheduled("schedule:advice", "settlement:advice", 1, 1);
        var exact = scheduled("schedule:exact", "settlement:exact", 2, 1);
        var ready = new java.util.concurrent.atomic.AtomicBoolean(); var begun = new AtomicInteger();
        var completedAt = new AtomicReference<SimInstant>();
        var planner = new ScheduledActionPlanner<Counter>() {
            public List<ProposedEvent> plan(Counter state, ScheduledAction action) {
                assertEquals(exact, action); return List.of(new ProposedEvent(action.subject(), new Delta(1)));
            }
            public Optional<ScheduledAdvisory<Counter>> advice(Counter state, ScheduledAction action, SimInstant at) {
                if (!action.equals(advisory)) return Optional.empty();
                return Optional.of(() -> (current, now) -> {
                    if (!current.equals(state)) return Optional.empty();
                    completedAt.set(now);
                    return Optional.of(() -> () -> List.of(new ProposedEvent(action.subject(), new Delta(10))));
                });
            }
            public Optional<ScheduledAdviceCalculation<Counter>> beginAdvice(ScheduledAdvisory<Counter> advice) {
                begun.incrementAndGet(); var result = advice.prepare();
                return Optional.of(new ScheduledAdviceCalculation<>() {
                    public boolean ready() { return ready.get(); }
                    public Optional<ScheduledAdvisory.Completion<Counter>> poll() { return ready.get() ? Optional.of(result) : Optional.empty(); }
                });
            }
        };
        var engine = schedulingEngine(planner, List.of(advisory, exact));
        var first = engine.advanceTo(new SimInstant(2), new WorkBudget(8, 8));
        assertEquals(new Counter(1), engine.canonicalState().state());
        assertEquals(List.of(advisory), engine.checkpoint().schedules(), "recovery must retain the original unconsumed advice action");
        assertEquals(1, first.transactions().size()); assertTrue(!engine.hasPendingCalculation());
        ready.set(true);
        var obsolete = engine.advanceTo(new SimInstant(3), new WorkBudget(8, 8));
        assertEquals(0, obsolete.transactions().size(), "obsolete forecast has no publication or retry WAL");
        assertEquals(new Counter(1), engine.canonicalState().state());
        engine.advanceTo(new SimInstant(4), new WorkBudget(8, 8));
        assertEquals(new Counter(11), engine.canonicalState().state());
        assertEquals(2, begun.get()); assertEquals(new SimInstant(4), completedAt.get());
        assertTrue(engine.scheduledActions().isEmpty());
    }

    @Test void pendingAdviceChargesTheOriginalAllowanceAndCanBeCancelledWithoutLosingItsAction() {
        var action = scheduled("schedule:bounded-advice", SUBJECT.value(), 1, 7);
        var cancelled = new AtomicInteger();
        var planner = new ScheduledActionPlanner<Counter>() {
            public List<ProposedEvent> plan(Counter state, ScheduledAction ignored) { throw new AssertionError("advice bypass"); }
            public Optional<ScheduledAdvisory<Counter>> advice(Counter state, ScheduledAction ignored, SimInstant at) {
                return Optional.of(() -> (current, now) -> Optional.empty());
            }
            public Optional<ScheduledAdviceCalculation<Counter>> beginAdvice(ScheduledAdvisory<Counter> advice) {
                return Optional.of(new ScheduledAdviceCalculation<>() {
                    public boolean ready() { return false; }
                    public Optional<ScheduledAdvisory.Completion<Counter>> poll() { return Optional.empty(); }
                    public void cancel() { cancelled.incrementAndGet(); }
                });
            }
        };
        var engine = schedulingEngine(planner, List.of(action)); var budget = new WorkBudget(1, 7);
        var waiting = engine.advanceTo(new SimInstant(1), budget);
        assertEquals(1, waiting.consumed().actions()); assertEquals(7, waiting.consumed().weight());
        assertTrue(waiting.consumed().remaining(budget).isEmpty());
        var polled = engine.advanceTo(new SimInstant(2), budget);
        assertEquals(WorkConsumption.NONE, polled.consumed(),
                "a pending computation is not runnable work and cannot repeatedly consume the allowance");
        engine.cancelPendingCalculation();
        assertEquals(1, cancelled.get()); assertEquals(List.of(action), engine.checkpoint().schedules());
        assertEquals(new Counter(0), engine.canonicalState().state()); assertTrue(engine.transactions().isEmpty());
    }

    @Test void boundedAdviceRetainsCompletedWorkAndReleasesAnOwnerWhichBecomesHeld() {
        var actions = java.util.stream.IntStream.range(0, 20).mapToObj(i ->
                scheduled("schedule:advice-" + i, "subject:advice-" + i, 1, 1)).toList();
        var ready = new AtomicBoolean(); var hold = new AtomicBoolean(); var begun = new AtomicInteger(); var cancelled = new AtomicInteger();
        var planner = new ScheduledActionPlanner<Counter>() {
            public List<ProposedEvent> plan(Counter state, ScheduledAction action) { throw new AssertionError("advice bypass"); }
            public boolean held(Counter state, ScheduledAction action) { return hold.get() && action.equals(actions.getFirst()); }
            public Optional<ScheduledAdvisory<Counter>> advice(Counter state, ScheduledAction action, SimInstant at) {
                return Optional.of(() -> (current, now) -> Optional.of(() -> () -> List.of(new ProposedEvent(action.subject(), new Delta(1)))));
            }
            public Optional<ScheduledAdviceCalculation<Counter>> beginAdvice(ScheduledAdvisory<Counter> advice) {
                begun.incrementAndGet(); var result = advice.prepare();
                return Optional.of(new ScheduledAdviceCalculation<>() {
                    public boolean ready() { return ready.get(); }
                    public Optional<ScheduledAdvisory.Completion<Counter>> poll() { return ready.get() ? Optional.of(result) : Optional.empty(); }
                    public void cancel() { cancelled.incrementAndGet(); }
                });
            }
        };
        var engine = schedulingEngine(planner, actions); var budget = new WorkBudget(64, 64);
        engine.advanceTo(new SimInstant(1), budget); int admitted = begun.get();
        assertTrue(admitted > 0 && admitted < actions.size());
        engine.advanceTo(new SimInstant(2), budget);
        assertEquals(admitted, begun.get(), "capacity pressure must not discard existing work and recompute it");
        assertEquals(0, cancelled.get()); assertTrue(engine.transactions().isEmpty());
        hold.set(true); ready.set(true); engine.advanceTo(new SimInstant(3), budget);
        assertEquals(1, cancelled.get(), "a completed calculation must recheck its actual owner and cannot grant a held owner execution");
        for (int i = 4; i < 32 && engine.scheduledActions().size() > 1; i++) engine.advanceTo(new SimInstant(i), budget);
        assertEquals(new Counter(19), engine.canonicalState().state());
        assertEquals(List.of(actions.getFirst()), engine.scheduledActions());
        assertEquals(20, begun.get(), "every independently admissible owner computes once");
        hold.set(false); engine.advanceTo(new SimInstant(32), budget);
        assertEquals(new Counter(20), engine.canonicalState().state()); assertTrue(engine.scheduledActions().isEmpty());
    }


    @Test void busyHostCapacityIsNotRepolledByUnrelatedWorldMutationsAndWakeRemainsFair() {
        var actions = List.of(scheduled("schedule:capacity-a", SUBJECT.value(), 1, 1),
                scheduled("schedule:capacity-b", "subject:second", 1, 1));
        var available = new AtomicBoolean(); var begun = new AtomicInteger();
        var planner = new ScheduledActionPlanner<Counter>() {
            public boolean adviceAvailable() { return available.get(); }
            public List<ProposedEvent> plan(Counter state, ScheduledAction action) { throw new AssertionError("advice bypass"); }
            public Optional<ScheduledAdvisory<Counter>> advice(Counter state, ScheduledAction action, SimInstant at) {
                return Optional.of(() -> (current, now) -> Optional.of(() -> () -> List.of(new ProposedEvent(action.subject(), new Delta(1)))));
            }
            public Optional<ScheduledAdviceCalculation<Counter>> beginAdvice(ScheduledAdvisory<Counter> advice) {
                assertTrue(available.get()); begun.incrementAndGet(); return ScheduledActionPlanner.super.beginAdvice(advice);
            }
        };
        var engine = schedulingEngine(planner, actions); var budget = new WorkBudget(64, 64);
        engine.advanceTo(new SimInstant(1), budget);
        for (int i = 1; i <= 20; i++) {
            var id = new CommandId("test:unrelated-" + i);
            assertInstanceOf(CommandResult.Accepted.class, engine.submit(new FrontierCommand(FrontierCommand.SCHEMA_VERSION,
                    id, WORLD, engine.checkpoint().revision(), engine.checkpoint().instant(), SUBJECT, CauseChain.root(id), new Delta(1))));
            assertEquals(WorkConsumption.NONE, engine.advanceTo(new SimInstant(i + 1), budget).consumed());
        }
        assertEquals(0, begun.get()); assertEquals(20, engine.canonicalState().state().value());
        assertEquals(actions, engine.checkpoint().schedules());
        // Recovery retains canonical actions, not technical wait tickets or worker results.
        var recovered = FrontierEngines.recoverCanonicalStateAccess(new FrontierEngineConfiguration<>(WORLD, new Counter(0), SimInstant.ZERO,
                (Counter state, FrontierCommand command) -> new CommandPlan.Accepted(List.of(new ProposedEvent(SUBJECT, command.payload()))),
                planner, (state, event) -> new Counter(state.value() + ((Delta)event.payload()).value()),
                new StateCodec<Counter>() {
                    public byte[] encode(Counter state) { return ByteBuffer.allocate(4).putInt(state.value()).array(); }
                    public Counter decode(byte[] bytes) { return new Counter(ByteBuffer.wrap(bytes).getInt()); }
                }, (state, world, revision, instant, query) -> new CounterProjection(world, revision, instant, state.value()),
                new EngineLimits(64,100,64,64), actions, TransactionCommitter.noOp()),
                new io.farfrontier.palemirror.frontier.v3.persistence.RecoveryImage(WORLD,
                    Optional.of(new io.farfrontier.palemirror.frontier.v3.persistence.SnapshotRecord(engine.checkpoint(),20)), List.of()));
        available.set(true);
        engine.advanceTo(new SimInstant(22), budget); engine.advanceTo(new SimInstant(23), budget);
        recovered.advanceTo(new SimInstant(23), budget);
        assertEquals(new Counter(22), engine.canonicalState().state());
        assertEquals(engine.canonicalState().state(), recovered.canonicalState().state());
        assertTrue(engine.scheduledActions().isEmpty());
        assertEquals(4, begun.get(), "both original and recovered actions complete once; no hidden retry execution");
    }

    private static final WorldId WORLD = new WorldId("frontier:advice-kernel");
    private static final SubjectId SUBJECT = new SubjectId("subject:advice");
    private record Counter(int value) { }
    private record Delta(int value) implements FrontierPayload { public String type() { return "test.delta"; } }
    private record CounterProjection(WorldId worldId, Revision revision, SimInstant instant, int value) implements FrontierProjection { }
    private static ScheduledAction scheduled(String id, String subject, long at, int weight) {
        return new ScheduledAction(new ScheduleId(id), new SimInstant(at), 0, new SubjectId(subject), "test.advice", weight);
    }
    private static InMemoryFrontierEngine<Counter, CounterProjection> schedulingEngine(ScheduledActionPlanner<Counter> planner, List<ScheduledAction> actions) {
        return new InMemoryFrontierEngine<>(WORLD, new Counter(0), SimInstant.ZERO,
                (state, command) -> new CommandPlan.Accepted(List.of(new ProposedEvent(SUBJECT, command.payload()))),
                planner, (state, event) -> new Counter(state.value() + ((Delta)event.payload()).value()),
                state -> ByteBuffer.allocate(4).putInt(state.value()).array(),
                (state, world, revision, instant, query) -> new CounterProjection(world, revision, instant, state.value()),
                new EngineLimits(64, 100, 64, 64), actions);
    }
    private static FrontierEngineConfiguration<Counter, CounterProjection> schedulingConfiguration(
            ScheduledActionPlanner<Counter> planner, List<ScheduledAction> actions) {
        return new FrontierEngineConfiguration<>(WORLD, new Counter(0), SimInstant.ZERO,
                (state, command) -> new CommandPlan.Accepted(List.of(new ProposedEvent(SUBJECT, command.payload()))),
                planner, (state, event) -> new Counter(state.value() + ((Delta)event.payload()).value()),
                new StateCodec<>() {
                    public byte[] encode(Counter state) { return ByteBuffer.allocate(4).putInt(state.value()).array(); }
                    public Counter decode(byte[] bytes) { return new Counter(ByteBuffer.wrap(bytes).getInt()); }
                }, (state, world, revision, instant, query) -> new CounterProjection(world, revision, instant, state.value()),
                new EngineLimits(64, 100, 64, 64), actions, TransactionCommitter.noOp());
    }
}
