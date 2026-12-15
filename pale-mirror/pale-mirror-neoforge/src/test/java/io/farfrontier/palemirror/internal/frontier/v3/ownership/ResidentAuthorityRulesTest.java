package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityCapability.Interruption;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ResidentAuthorityCodec;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Domain ownership and checkpoint races, not a mock of Drools or a claimed native-body test. */
class ResidentAuthorityRulesTest {
    private static final WorldId WORLD = new WorldId("test:resident-authority");
    private static final SubjectId PERSON = new SubjectId("test:person"), HOME = new SubjectId("test:home");
    private static final CanonicalOwnerId AUTHORITY = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, PERSON);
    private static final CanonicalOwnerId WORK = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
    private static final CanonicalOwnerId SECURITY = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME);
    private static final CanonicalOwnerId COMBAT = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.COMBAT, PERSON);
    private static final CanonicalOwnerId PHYSICAL = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, PERSON);
    private static final ResidentAuthorityRules RULES = new ResidentAuthorityRules(1);
    @AfterAll static void closeRules() { RULES.close(); }

    @Test void registeredControllerCannotAcquireAnotherFamilysActivityBeforeOrAfterRecovery() {
        var state = initial();
        for (var snapshot : java.util.List.of(state, ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(state)))) {
            var wrongWork = acquire(snapshot, SECURITY, 1, ActorActivityKind.PRODUCTION, "work", Interruption.RETAIN_CONTINUATION,
                    ResidentAuthorityChange.Admission.VACANT);
            var wrongGuard = acquire(snapshot, WORK, 1, ActorActivityKind.GUARD, "guard", Interruption.RETAIN_CONTINUATION,
                    ResidentAuthorityChange.Admission.VACANT);
            for (var wrong : java.util.List.of(wrongWork, wrongGuard)) {
                assertFalse(RULES.admits(snapshot, wrong), "registration is not permission to act for every family");
                var event = new ResidentAuthorityEvent.Opened(wrong);
                assertThrows(IllegalArgumentException.class, () -> ResidentAuthorityCodec.event(ResidentAuthorityCodec.event(event)).apply(snapshot),
                        "replay must reject the same undeclared producer/family relationship");
            }
            assertTrue(RULES.admits(snapshot, acquire(snapshot, SECURITY, 1, ActorActivityKind.GUARD, "guard",
                    Interruption.RETAIN_CONTINUATION, ResidentAuthorityChange.Admission.VACANT)));
            assertTrue(RULES.admits(snapshot, acquire(snapshot, WORK, 1, ActorActivityKind.PRODUCTION, "work",
                    Interruption.RETAIN_CONTINUATION, ResidentAuthorityChange.Admission.VACANT)));
        }
        var oldFormat = ResidentAuthorityCodec.snapshot(state); oldFormat[0] = 2;
        assertThrows(RuntimeException.class, () -> ResidentAuthorityCodec.snapshot(oldFormat), "no implicit permission expansion for old saves");
    }
    @Test void bootstrapPermissionInputsCannotBeChangedBehindTheOwner() {
        var families = new java.util.HashSet<>(Set.of(ActorActivityKind.GUARD));
        var permissions = new java.util.HashMap<CanonicalOwnerId, Set<ActorActivityKind>>(); permissions.put(SECURITY, families);
        var state = ResidentAuthorityState.vacant(AUTHORITY, permissions);
        families.add(ActorActivityKind.PRODUCTION); permissions.clear();
        assertEquals(java.util.Map.of(SECURITY, Set.of(ActorActivityKind.GUARD)), state.permittedActivities());
        assertFalse(RULES.admits(state, acquire(state, SECURITY, 1, ActorActivityKind.PRODUCTION, "work",
                Interruption.RETAIN_CONTINUATION, ResidentAuthorityChange.Admission.VACANT)));
        assertThrows(IllegalArgumentException.class, () -> ResidentAuthorityState.vacant(AUTHORITY, java.util.Map.of(SECURITY, Set.of())));
    }

    @Test void competingVacantAssignmentsCannotBothAcquireAndOldOperationCannotBeReused() {
        var initial = initial();
        var worker = acquire(initial, WORK, 1, ActorActivityKind.PRODUCTION, "work", Interruption.RETAIN_CONTINUATION,
                ResidentAuthorityChange.Admission.VACANT);
        var guard = acquire(initial, SECURITY, 1, ActorActivityKind.GUARD, "guard", Interruption.RETAIN_CONTINUATION,
                ResidentAuthorityChange.Admission.VACANT);
        assertTrue(RULES.admits(initial, worker)); assertTrue(RULES.admits(initial, guard));
        var active = completed(initial, worker);
        assertFalse(RULES.admits(active, guard));
        var release = new ResidentAuthorityChange.Release(AUTHORITY, new OwnerOperationId(WORK, OwnerOperationId.Kind.ACTIVITY_RELEASE, 2),
                active.generation(), active.current().orElseThrow().execution());
        assertTrue(RULES.admits(active, release));
        var waiting = active.opened(release);
        var vacant = closeCheckpoints(waiting, WORK);
        var reused = acquire(vacant, WORK, 1, ActorActivityKind.PRODUCTION, "another-work", Interruption.RETAIN_CONTINUATION,
                ResidentAuthorityChange.Admission.VACANT);
        assertFalse(RULES.admits(vacant, reused), "operation identity cannot be reused with a different predecessor/payload");
    }

    @Test void interruptionFencesOldExecutionUntilBothExactOwnersAcknowledge() {
        var working = working(); var old = working.current().orElseThrow().execution();
        var safety = acquire(working, COMBAT, 1, ActorActivityKind.SAFETY, "safety", Interruption.TERMINAL_ONLY,
                ResidentAuthorityChange.Admission.SUSPEND);
        assertTrue(RULES.admits(working, safety)); assertTrue(working.permitsActuation(old));
        var waiting = working.opened(safety);
        assertFalse(waiting.permitsActuation(old)); assertFalse(RULES.completes(waiting));
        var foreign = new ResidentAuthorityChange.Checkpoint(safety, ResidentAuthorityChange.Party.ACTIVITY, SECURITY);
        assertFalse(RULES.admits(waiting, foreign));
        waiting = checkpoint(waiting, ResidentAuthorityChange.Party.PHYSICAL, PHYSICAL);
        assertFalse(RULES.completes(waiting), "a closed physical fence alone does not settle the work owner's checkpoint");
        waiting = checkpoint(waiting, ResidentAuthorityChange.Party.ACTIVITY, WORK);
        assertTrue(RULES.completes(waiting));
        var active = waiting.completed();
        assertEquals(old, active.continuations().getFirst().execution());
        assertFalse(active.permitsActuation(old)); assertTrue(active.permitsActuation(active.current().orElseThrow().execution()));
        assertFalse(RULES.admits(active, foreign), "late checkpoint cannot reopen a completed transfer");
    }

    @Test void workerPreparedAdmissionRejectsDeathBeforeCommitAndAfterRecovery() throws Exception {
        var initial = initial();
        var preparation = new java.util.concurrent.FutureTask<ResidentAuthorityChange.Acquire>(() ->
                acquire(initial, WORK, 1, ActorActivityKind.PRODUCTION, "prepared-work",
                        Interruption.RETAIN_CONTINUATION, ResidentAuthorityChange.Admission.VACANT));
        var thread = new Thread(preparation);
        thread.start();
        var request = preparation.get();
        thread.join();
        assertTrue(RULES.admits(initial, request));
        var dead = initial.died(new ResidentDeathNotice(AUTHORITY, PHYSICAL, 1,
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(PERSON, 1)));
        for (var state : java.util.List.of(dead, ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(dead)))) {
            assertFalse(RULES.admits(state, request));
            assertThrows(IllegalArgumentException.class, () -> new ResidentAuthorityEvent.Opened(request).apply(state));
        }
    }
    @Test void deathWhileAwaitingCheckpointRetractsPermissionAndCannotResumeOldWork() {
        var working = working();
        var safety = acquire(working, COMBAT, 1, ActorActivityKind.SAFETY, "safety", Interruption.TERMINAL_ONLY,
                ResidentAuthorityChange.Admission.SUSPEND);
        var waiting = working.opened(safety);
        var foreignPerson = new SubjectId("test:other-person");
        var foreignNotice = new ResidentDeathNotice(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, foreignPerson),
                new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, foreignPerson), 1,
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(foreignPerson, 1));
        assertThrows(IllegalArgumentException.class, () -> waiting.died(foreignNotice));
        var dead = waiting.died(new ResidentDeathNotice(AUTHORITY, PHYSICAL, 1,
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(PERSON, 1)));
        assertFalse(RULES.admits(dead, new ResidentAuthorityChange.Checkpoint(safety, ResidentAuthorityChange.Party.ACTIVITY, WORK)));
        assertFalse(RULES.completes(dead)); assertTrue(dead.current().isEmpty()); assertTrue(dead.continuations().isEmpty());
        assertFalse(RULES.admits(dead, acquire(dead, SECURITY, 1, ActorActivityKind.GUARD, "guard",
                Interruption.RETAIN_CONTINUATION, ResidentAuthorityChange.Admission.VACANT)));
        assertTrue(RULES.admits(initial(), acquire(initial(), SECURITY, 1, ActorActivityKind.GUARD, "guard",
                Interruption.RETAIN_CONTINUATION, ResidentAuthorityChange.Admission.VACANT)), "pooled session must not leak the dead resident fact");
    }

    @Test void resumeRequiresImmediateContinuationAndNewOwnerReferenceBeforeActivation() {
        var working = working(); var work = working.current().orElseThrow();
        var safety = acquire(working, COMBAT, 1, ActorActivityKind.SAFETY, "safety", Interruption.TERMINAL_ONLY,
                ResidentAuthorityChange.Admission.SUSPEND);
        var fleeing = closeCheckpoints(working.opened(safety), WORK);
        var release = new ResidentAuthorityChange.Release(AUTHORITY, new OwnerOperationId(COMBAT, OwnerOperationId.Kind.ACTIVITY_RELEASE, 2),
                fleeing.generation(), fleeing.current().orElseThrow().execution());
        assertTrue(RULES.admits(fleeing, release));
        var released = closeCheckpoints(fleeing.opened(release), COMBAT);
        var resume = new ResidentAuthorityChange.Acquire(AUTHORITY, new OwnerOperationId(WORK, OwnerOperationId.Kind.ACTIVITY_RESUME, 2),
                released.generation(), Optional.empty(), work.request().activity(),
                ResidentAuthorityChange.Admission.RESUME, Optional.of(work.execution()));
        assertTrue(RULES.admits(released, resume));
        var waiting = released.opened(resume);
        assertFalse(RULES.completes(waiting), "resumption cannot leave the family record pointing at its obsolete execution generation");
        waiting = checkpoint(waiting, ResidentAuthorityChange.Party.RESUMING_ACTIVITY, WORK);
        var resumed = waiting.completed();
        assertEquals(work.execution().activityOwnerId(), resumed.current().orElseThrow().execution().activityOwnerId());
        assertEquals(3, resumed.generation()); assertTrue(resumed.continuations().isEmpty());
        assertFalse(resumed.permitsActuation(work.execution()));
    }

    @Test void aNewThreatCanInterruptTheVacancyBeforeWorkResumes() {
        var working = working();
        var first = acquire(working, COMBAT, 1, ActorActivityKind.SAFETY, "first", Interruption.TERMINAL_ONLY,
                ResidentAuthorityChange.Admission.SUSPEND);
        var active = closeCheckpoints(working.opened(first), WORK);
        var release = new ResidentAuthorityChange.Release(AUTHORITY, new OwnerOperationId(COMBAT, OwnerOperationId.Kind.ACTIVITY_RELEASE, 2),
                active.generation(), first.successor());
        var vacant = closeCheckpoints(active.opened(release), COMBAT);
        var next = acquire(vacant, COMBAT, 3, ActorActivityKind.SAFETY, "next", Interruption.TERMINAL_ONLY,
                ResidentAuthorityChange.Admission.VACANT);
        assertTrue(RULES.admits(vacant, next));
        assertTrue(vacant.acquired(working.current().orElseThrow().request()));
        assertFalse(vacant.permitsActuation(working.current().orElseThrow().execution()));
        assertFalse(vacant.acquired(next));
        var unrelated = acquire(vacant, WORK, 2, ActorActivityKind.PRODUCTION, "another-job", Interruption.RETAIN_CONTINUATION,
                ResidentAuthorityChange.Admission.VACANT);
        assertFalse(RULES.admits(vacant, unrelated));
        assertEquals(vacant.continuations(), vacant.opened(next).completed().continuations());
    }

    @Test void continuationBoundAndTerminalOnlyActivityCannotBeBypassed() {
        var state = working();
        for (int index = 0; index < 4; index++) {
            var interrupt = acquire(state, SECURITY, index + 1, ActorActivityKind.GUARD, "guard-" + index,
                    Interruption.RETAIN_CONTINUATION, ResidentAuthorityChange.Admission.SUSPEND);
            assertTrue(RULES.admits(state, interrupt));
            state = closeCheckpoints(state.opened(interrupt), state.current().orElseThrow().controller());
        }
        assertFalse(RULES.admits(state, acquire(state, SECURITY, 5, ActorActivityKind.GUARD, "fifth",
                Interruption.RETAIN_CONTINUATION, ResidentAuthorityChange.Admission.SUSPEND)));
        var terminal = completed(initial(), acquire(initial(), WORK, 1, ActorActivityKind.TRANSIT, "terminal",
                Interruption.TERMINAL_ONLY, ResidentAuthorityChange.Admission.VACANT));
        assertFalse(RULES.admits(terminal, acquire(terminal, COMBAT, 1, ActorActivityKind.SAFETY, "safety",
                Interruption.RELEASE, ResidentAuthorityChange.Admission.SUSPEND)));
    }

    @Test void foreignControllerAndReusedOrForeignCheckpointAreRejectedWithoutGlobalRevision() {
        var working = working();
        var initial = initial();
        var local = acquire(initial, SECURITY, 1, ActorActivityKind.GUARD, "guard", Interruption.RETAIN_CONTINUATION,
                ResidentAuthorityChange.Admission.VACANT);
        var otherTarget = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, new SubjectId("test:other-person"));
        var misdelivered = new ResidentAuthorityChange.Acquire(otherTarget, local.operation(), local.expectedGeneration(),
                local.predecessor(), local.activity(), local.admission(), local.continuation());
        assertFalse(RULES.admits(initial, misdelivered), "vacant generations alone cannot identify the receiving resident");
        var weakenedPolicy = new ResidentAuthorityChange.Acquire(AUTHORITY, local.operation(), local.expectedGeneration(),
                local.predecessor(), new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD, local.activity().owner(),
                        Interruption.RELEASE), local.admission(), local.continuation());
        assertFalse(RULES.admits(initial, weakenedPolicy), "a request cannot weaken the activity's registered interruption policy");
        var foreign = new CanonicalOwnerId(new WorldId("test:foreign"), CanonicalOwnerId.Kind.COMBAT, PERSON);
        assertFalse(RULES.admits(working, acquire(working, foreign, 1, ActorActivityKind.SAFETY, "safety",
                Interruption.RELEASE, ResidentAuthorityChange.Admission.SUSPEND)));
        var undeclared = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, new SubjectId("test:other-home"));
        assertFalse(RULES.admits(working, acquire(working, undeclared, 1, ActorActivityKind.SAFETY, "safety",
                Interruption.RELEASE, ResidentAuthorityChange.Admission.SUSPEND)));
        var release = new ResidentAuthorityChange.Release(AUTHORITY, new OwnerOperationId(SECURITY, OwnerOperationId.Kind.ACTIVITY_RELEASE, 1),
                working.generation(), working.current().orElseThrow().execution());
        assertFalse(RULES.admits(working, release));
        var first = acquire(working, COMBAT, 1, ActorActivityKind.SAFETY, "first", Interruption.TERMINAL_ONLY,
                ResidentAuthorityChange.Admission.SUSPEND);
        var other = acquire(working, COMBAT, 2, ActorActivityKind.SAFETY, "other", Interruption.TERMINAL_ONLY,
                ResidentAuthorityChange.Admission.SUSPEND);
        var waiting = working.opened(first);
        assertFalse(RULES.admits(waiting, new ResidentAuthorityChange.Checkpoint(other, ResidentAuthorityChange.Party.ACTIVITY, WORK)));
        assertFalse(RULES.admits(waiting, other));
    }

    @Test void unfinishedHandoffRoundTripsWithEveryFenceAndRejectsMalformedBytes() {
        var working = working();
        var safety = acquire(working, COMBAT, 1, ActorActivityKind.SAFETY, "safety", Interruption.TERMINAL_ONLY,
                ResidentAuthorityChange.Admission.SUSPEND);
        var waiting = checkpoint(working.opened(safety), ResidentAuthorityChange.Party.ACTIVITY, WORK);
        var bytes = ResidentAuthorityCodec.snapshot(waiting);
        var restored = ResidentAuthorityCodec.snapshot(bytes);
        assertEquals(waiting, restored); assertFalse(RULES.completes(restored));
        var acknowledged = checkpoint(restored, ResidentAuthorityChange.Party.PHYSICAL, PHYSICAL);
        var event = new ResidentAuthorityEvent.Completed(safety);
        assertEquals(acknowledged.completed(), ResidentAuthorityCodec.event(ResidentAuthorityCodec.event(event)).apply(acknowledged));
        assertThrows(RuntimeException.class, () -> ResidentAuthorityCodec.snapshot(Arrays.copyOf(bytes, bytes.length - 1)));
        assertThrows(RuntimeException.class, () -> ResidentAuthorityCodec.snapshot(Arrays.copyOf(bytes, bytes.length + 1)));
        var changedFormat = bytes.clone(); changedFormat[0] = 127;
        assertThrows(RuntimeException.class, () -> ResidentAuthorityCodec.snapshot(changedFormat));
    }

    @Test void pausedFamilyCanRetireWithoutStealingOrStoppingTheCurrentActivity() {
        var working = working(); var old = working.current().orElseThrow().execution();
        var safety = acquire(working, COMBAT, 1, ActorActivityKind.SAFETY, "safety", Interruption.TERMINAL_ONLY,
                ResidentAuthorityChange.Admission.SUSPEND);
        var fleeing = closeCheckpoints(working.opened(safety), WORK);
        var foreign = new ResidentAuthorityChange.Retire(AUTHORITY,
                new OwnerOperationId(SECURITY, OwnerOperationId.Kind.ACTIVITY_RETIRE, 1), fleeing.generation(),
                fleeing.current().map(ResidentAuthorityState.Grant::execution), old);
        assertFalse(RULES.admits(fleeing, foreign));
        var retirement = new ResidentAuthorityChange.Retire(AUTHORITY,
                new OwnerOperationId(WORK, OwnerOperationId.Kind.ACTIVITY_RETIRE, 2), fleeing.generation(),
                fleeing.current().map(ResidentAuthorityState.Grant::execution), old);
        assertTrue(RULES.admits(fleeing, retirement));
        var event = new ResidentAuthorityEvent.Retired(retirement);
        var retired = ResidentAuthorityCodec.event(ResidentAuthorityCodec.event(event)).apply(fleeing);
        assertTrue(retired.continuations().isEmpty()); assertEquals(fleeing.current(), retired.current());
        assertEquals(fleeing.generation(), retired.generation());
        assertTrue(retired.permitsActuation(fleeing.current().orElseThrow().execution()));
        assertEquals(retired, ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(retired)));
        assertFalse(RULES.admits(retired, retirement));
    }

    private static ResidentAuthorityState initial() {
        return ResidentAuthorityState.vacant(AUTHORITY, java.util.Map.of(
                WORK, Set.of(ActorActivityKind.PRODUCTION, ActorActivityKind.PRESENCE, ActorActivityKind.TRANSIT),
                SECURITY, Set.of(ActorActivityKind.GUARD), COMBAT, Set.of(ActorActivityKind.SAFETY)));
    }
    private static ResidentAuthorityState working() {
        var state = initial();
        return completed(state, acquire(state, WORK, 1, ActorActivityKind.PRODUCTION, "work", Interruption.RETAIN_CONTINUATION,
                ResidentAuthorityChange.Admission.VACANT));
    }
    private static ResidentAuthorityChange.Acquire acquire(ResidentAuthorityState state, CanonicalOwnerId controller, long sequence,
            ActorActivityKind kind, String activity, Interruption interruption, ResidentAuthorityChange.Admission admission) {
        return new ResidentAuthorityChange.Acquire(AUTHORITY, new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, sequence),
                state.generation(), state.current().map(ResidentAuthorityState.Grant::execution),
                new ResidentAuthorityChange.Activity(kind, new SubjectId("test:" + activity), interruption), admission, Optional.empty());
    }
    private static ResidentAuthorityState completed(ResidentAuthorityState state, ResidentAuthorityChange change) {
        assertTrue(RULES.admits(state, change)); var opened = state.opened(change);
        assertTrue(RULES.completes(opened)); return opened.completed();
    }
    private static ResidentAuthorityState checkpoint(ResidentAuthorityState state, ResidentAuthorityChange.Party party, CanonicalOwnerId owner) {
        var checkpoint = new ResidentAuthorityChange.Checkpoint(state.pending().orElseThrow().change(), party, owner);
        assertTrue(RULES.admits(state, checkpoint)); return state.checkpointed(checkpoint);
    }
    private static ResidentAuthorityState closeCheckpoints(ResidentAuthorityState state, CanonicalOwnerId predecessor) {
        state = checkpoint(state, ResidentAuthorityChange.Party.ACTIVITY, predecessor);
        state = checkpoint(state, ResidentAuthorityChange.Party.PHYSICAL, PHYSICAL);
        assertTrue(RULES.completes(state)); return state.completed();
    }
}
