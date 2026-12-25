package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.FieldWorkRules;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3FieldSelectionAttemptTest {
    private static final WorldId WORLD = new WorldId("test:field-parts");
    private static final SubjectId HOME = new SubjectId("settlement:field-parts");
    private static final SurfaceAnchor ORIGIN = SurfaceAnchor.at(0, 63, 0);
    private static final CanonicalOwnerId OWNER = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.CULTIVATION, HOME);
    private static final ResourceFieldCycle CYCLE = ResourceFieldCycle.seeded(new SubjectId("site:field-parts"),
            new ResourceFieldLayout(1, 2, List.of(new ResourceFieldLayout.Cell(new ResourceFieldLayout.CellId(1),
                    ORIGIN.support().offset(0, 1, 0), ORIGIN, ORIGIN)), List.of()), 1);

    private static CultivationJob job(String suffix, long generation) {
        var actor = new SubjectId("resident:" + suffix); var box = new SubjectId("container:tools");
        var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                new OwnerOperationId(OWNER, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, generation + 1), generation, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.FIELD_HARVEST, new SubjectId("field-work:" + suffix), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var tool = new ExactItemStack(new SubjectId("tool:" + suffix), HOME, "minecraft:stone_hoe", 1, new InventoryCustody.ContainerSlot(box, 0), new ItemCondition(131, 0));
        var endpoint = new ShipmentEndpoint.Depot(HOME, new SubjectId("facility:tools"), box, ORIGIN);
        var claim = new ExactEquipmentChange.Reserve(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.EXACT_CUSTODY, tool.id()),
                new OwnerOperationId(OWNER, OwnerOperationId.Kind.EQUIPMENT_RESERVE, generation + 1), 0, tool, acquire, endpoint);
        return new CultivationJob(acquire, CYCLE.siteId(), CultivationJob.Phase.SELECT_CELL, claim,
                new CultivationJob.ToolReturn(endpoint, (InventoryCustody.ContainerSlot) tool.custody()), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), ORIGIN, Optional.empty(), 0);
    }
    private static FrontierV3FieldSelectionAttempt.Expected expected(CultivationJob job) {
        return new FrontierV3FieldSelectionAttempt.Expected(job, CYCLE, ORIGIN, 1);
    }
    private static FrontierV3FieldSelections.Choice choice(CultivationJob job) {
        return new FrontierV3FieldSelections.Choice(new FrontierV3FieldSelections.Request(job.actor(), CYCLE, ORIGIN,
                new FieldWorkRules.Demand(3, 3, 0, 100, 3, 30, 0, 0, 0), Set.of(), false, Set.of(), 0), Optional.empty(), 0, 0, 0, 0, "EMPTY");
    }
    private static FrontierV3CalculationFuture<Integer> future(long sequence) {
        return new FrontierV3CalculationFuture<>(new OwnerCalculationDependency("test:field-parts", sequence,
                new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, HOME), Optional.of(new CommandId("field:cell-selection"))));
    }
    @Test void earlyChildIsDeliverableBeforeParentAndSurvivesLaterSiblingFailure() {
        for (boolean failureBeforeDrain : List.of(false, true)) {
            var first = job("first", 0); var second = job("second", 0); var wakes = new AtomicInteger();
            var attempt = new FrontierV3FieldSelectionAttempt(1, 10, Map.of(first.actor(), expected(first), second.actor(), expected(second)), wakes::incrementAndGet);
            attempt.computed(choice(first)); // Producer can run before admission returns its future.
            var future = future(1); attempt.bind(future);
            assertEquals("PART_READY", attempt.phase(first.actor())); assertFalse(attempt.delivered(first.actor()));
            if (failureBeforeDrain) future.completeExceptionally(new IllegalStateException("second choice failed"));
            var ready = attempt.drain(); assertEquals(List.of(first.actor()), ready.ready().stream().map(FrontierV3FieldSelectionAttempt.Part::actor).toList());
            assertEquals(attempt.condition(first.actor()).dependency(), ready.ready().getFirst().dependency());
            assertTrue(attempt.delivered(first.actor()));
            if (!failureBeforeDrain) { assertFalse(ready.terminal()); future.completeExceptionally(new IllegalStateException("second choice failed")); ready = attempt.drain(); }
            assertTrue(ready.terminal()); assertEquals(Set.of(second.actor()), ready.missing());
            assertEquals("FAILED", ready.failure().orElseThrow().state()); assertTrue(attempt.drain().ready().isEmpty());
            assertFalse(attempt.dependency(first.actor()).equals(attempt.dependency(second.actor())));
        }
    }
    @Test void retirementRejectsLateOrDuplicateChildAndCancellationIsNotNoPath() {
        var first = job("first", 0); var second = job("second", 0); var wakes = new AtomicInteger();
        var attempt = new FrontierV3FieldSelectionAttempt(1, 10, Map.of(first.actor(), expected(first), second.actor(), expected(second)), wakes::incrementAndGet);
        var future = future(1); attempt.bind(future); attempt.computed(choice(first)); attempt.computed(choice(first));
        assertEquals(1, attempt.drain().ready().size()); assertEquals(1, wakes.get());
        future.cancel(false); var done = attempt.drain(); assertEquals("CANCELLED", done.failure().orElseThrow().state());
        assertEquals(Set.of(second.actor()), done.missing()); attempt.retire(); int before = wakes.get();
        attempt.computed(choice(second)); assertTrue(attempt.drain().ready().isEmpty()); assertEquals(before, wakes.get());
        var replacement = new FrontierV3FieldSelectionAttempt(2, 20, Map.of(first.actor(), expected(job("first", 1))), wakes::incrementAndGet);
        replacement.bind(future(2)); assertNotEquals(attempt.condition(first.actor()).dependency(), replacement.condition(first.actor()).dependency()); replacement.retire();
    }
    @Test void cancellationDuringConcurrentPublicationAccountsEveryChildExactlyOnce() throws Exception {
        var job = job("first", 0);
        for (int n = 0; n < 32; n++) {
            var attempt = new FrontierV3FieldSelectionAttempt(n, 10, Map.of(job.actor(), expected(job)), () -> {});
            var future = future(n + 1); attempt.bind(future);
            var start = new java.util.concurrent.CountDownLatch(1);
            var producer = new Thread(() -> { try { start.await(); attempt.computed(choice(job)); }
                    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); } });
            producer.start(); start.countDown(); future.cancel(false);
            var completion = attempt.drain(); producer.join(2000); assertFalse(producer.isAlive());
            assertTrue(completion.terminal());
            assertEquals(1, completion.ready().size() + completion.missing().size(), "cancellation must not strand a published but undelivered part");
            assertTrue(attempt.drain().ready().isEmpty(), "no late part may appear after terminal adoption");
        }
    }
    @Test void absentOutputIsExplicitAndAdviceCannotFollowAnotherExecutionOrChangedSelectionInputs() {
        var job = job("first", 0); var expected = expected(job);
        var attempt = new FrontierV3FieldSelectionAttempt(1, 10, Map.of(job.actor(), expected), () -> {});
        var future = future(1); future.complete(0); attempt.bind(future); var done = attempt.drain();
        assertTrue(done.terminal()); assertEquals(Set.of(job.actor()), done.missing()); assertTrue(done.failure().isEmpty());
        assertTrue(expected.current(job, CYCLE, ORIGIN, 1));
        assertFalse(expected.current(job("first", 1), CYCLE, ORIGIN, 1));
        assertFalse(expected.current(job, CYCLE, ORIGIN.offset(1, 0, 0), 1));
        assertFalse(expected.current(job, CYCLE, ORIGIN, 2));
        assertFalse(expected.adviceCurrent(job, 2), "a late successful empty choice cannot undo a tool-capacity invalidation");
        assertFalse(expected.current(job, CYCLE.advanceGrowthStage(), ORIGIN, 1));
        assertTrue(FrontierV3FieldSelectionAttempt.applies(job, job));
        assertFalse(FrontierV3FieldSelectionAttempt.applies(job, job("first", 1)));
    }
}
