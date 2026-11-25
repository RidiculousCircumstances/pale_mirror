package io.farfrontier.palemirror.temporal;

import io.farfrontier.palemirror.frontier.v3.process.temporal.BreadWorkflowProtocol.*;
import io.temporal.client.*;
import io.temporal.testing.*;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BreadWorkflowTest {
    @Test void allocationProgressCannotInventSupplyAndCancelledUnstartedWorkReplays() throws Exception {
        try (var environment = TestWorkflowEnvironment.newInstance()) {
            environment.newWorker("food").registerWorkflowImplementationTypes(BreadWorkflowImpl.class);
            environment.start();
            var order = new Order("world", "settlement:1", "station:mill", 3, "lot:planks", "accepted-economic-step");
            var workflow = environment.getWorkflowClient().newWorkflowStub(BreadWorkflow.class,
                    WorkflowOptions.newBuilder().setWorkflowId(order.workflowId()).setTaskQueue("food").build());
            WorkflowClient.start(workflow::fulfill, order); awaitStage(workflow, Stage.SUPPLY);
            workflow.progress(new Progress(order.workflowId(), 8, 10, ProgressKind.WAITING_RESOURCES, "awaiting timber"));
            workflow.progress(new Progress(order.workflowId(), 9, 20, ProgressKind.ALLOCATED, "timber assigned, not delivered"));
            workflow.progress(new Progress(order.workflowId(), 8, 30, ProgressKind.WAITING_RESOURCES, "late old reply"));
            workflow.progress(new Progress("another-order", 10, 40, ProgressKind.CANCELLED, "foreign cancellation"));
            assertEquals(Stage.SUPPLY, workflow.state().stage());
            assertEquals(ProgressKind.ALLOCATED, workflow.state().progress().kind());
            assertTrue(workflow.state().evidence().isEmpty());
            workflow.progress(new Progress(order.workflowId(), 10, 50, ProgressKind.CANCELLED, "step withdrawn; no retained physical work"));
            var result = WorkflowStub.fromTyped(workflow).getResult(10, java.util.concurrent.TimeUnit.SECONDS, State.class);
            assertEquals(Stage.CANCELLED, result.stage()); assertTrue(result.evidence().isEmpty());
            WorkflowReplayer.replayWorkflowExecution(environment.getWorkflowClient().fetchHistory(order.workflowId()), BreadWorkflowImpl.class);
        }
    }
    @Test void duplicateAndPrematureEvidenceCannotSkipPhysicalStagesAndCompletedHistoryReplays() throws Exception {
        try (var environment = TestWorkflowEnvironment.newInstance()) {
            environment.newWorker("food").registerWorkflowImplementationTypes(BreadWorkflowImpl.class);
            environment.start();
            var order = new Order("world", "settlement:1", "station:1", 1, "lot:bread", "opaque-plan");
            var workflow = environment.getWorkflowClient().newWorkflowStub(BreadWorkflow.class,
                    WorkflowOptions.newBuilder().setWorkflowId(order.workflowId()).setTaskQueue("food").build());
            WorkflowClient.start(workflow::fulfill, order);
            assertEquals(Stage.SUPPLY, workflow.state().stage());
            workflow.observed(new Observation(order.workflowId(), Stage.STORE, 10, 8, "premature deposit"));
            workflow.observed(new Observation("different-order", Stage.SUPPLY, 11, 8, "foreign"));
            assertEquals(Stage.SUPPLY, workflow.state().stage());
            var supplied = new Observation(order.workflowId(), Stage.SUPPLY, 20, 8, "station input");
            workflow.observed(supplied);
            awaitStage(workflow, Stage.BAKE);
            workflow.observed(supplied); // delayed retry cannot satisfy the new wait
            assertEquals(Stage.BAKE, workflow.state().stage());
            workflow.observed(new Observation(order.workflowId(), Stage.BAKE, 40, 8, "actual recipe output"));
            awaitStage(workflow, Stage.STORE);
            assertEquals(2, workflow.state().evidence().size());
            workflow.observed(new Observation(order.workflowId(), Stage.STORE, 70, 8, "accepted warehouse PLACE"));
            var result = WorkflowStub.fromTyped(workflow).getResult(10, java.util.concurrent.TimeUnit.SECONDS, State.class);
            assertEquals(Stage.DONE, result.stage());
            assertEquals(3, result.evidence().size());
            WorkflowReplayer.replayWorkflowExecution(environment.getWorkflowClient().fetchHistory(order.workflowId()), BreadWorkflowImpl.class);
        }
    }
    @Test void exhaustedDomesticCargoClosesWithoutInventingAWarehouseDelivery() throws Exception {
        try (var environment = TestWorkflowEnvironment.newInstance()) {
            environment.newWorker("food").registerWorkflowImplementationTypes(BreadWorkflowImpl.class);
            environment.start();
            var order = new Order("world", "settlement:1", "station:1", 2, "lot:single-loaf", "opaque-plan");
            var workflow = environment.getWorkflowClient().newWorkflowStub(BreadWorkflow.class,
                    WorkflowOptions.newBuilder().setWorkflowId(order.workflowId()).setTaskQueue("food").build());
            WorkflowClient.start(workflow::fulfill, order);
            awaitStage(workflow, Stage.SUPPLY);
            workflow.observed(new Observation(order.workflowId(), Stage.SUPPLY, 1, 1, "actual input"));
            awaitStage(workflow, Stage.BAKE);
            workflow.observed(new Observation(order.workflowId(), Stage.BAKE, 2, 1, "one loaf produced"));
            awaitStage(workflow, Stage.STORE);
            workflow.observed(new Observation(order.workflowId(), Stage.STORE, 3, 0, "no remaining output or courier; placed=0"));
            var result = WorkflowStub.fromTyped(workflow).getResult(10, java.util.concurrent.TimeUnit.SECONDS, State.class);
            assertEquals(Stage.NO_DELIVERY, result.stage());
            assertEquals(0, result.evidence().getLast().quantity());
        }
    }
    private static void awaitStage(BreadWorkflow workflow, Stage expected) {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (System.nanoTime() < deadline) { if (workflow.state().stage() == expected) return; Thread.yield(); }
        fail("workflow did not reach " + expected);
    }
}
