package io.farfrontier.palemirror.temporal;

import io.farfrontier.palemirror.frontier.v3.process.temporal.FieldWorkflowProtocol.*;
import io.temporal.client.*;
import io.temporal.testing.*;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FieldWorkflowTest {
    private static final Boundary WORK = new Boundary(true, true, 2, 0, 0, 8);
    private static final Boundary LOAD = new Boundary(true, true, 2, 0, 8, 8);
    private static Observation observation(Order order, State state, Kind kind, Boundary boundary) {
        return new Observation(order.workflowId(), state.step(), state.stage(), kind, state.step(), boundary, "actual owner boundary");
    }
    @Test void repeatedDepositsNeedTheirOwnEvidenceAndCompletedHistoryReplays() throws Exception {
        try (var environment = TestWorkflowEnvironment.newInstance()) {
            environment.newWorker(FoodWorker.TASK_QUEUE).registerWorkflowImplementationTypes(FieldWorkflowImpl.class); environment.start();
            var order = new Order("world@one", "settlement:4", "field-work:one", "resident:one", "site:one", Stage.EQUIP);
            var workflow = environment.getWorkflowClient().newWorkflowStub(FieldWorkflow.class,
                    FoodWorker.orderOptions(order.workflowId()));
            WorkflowClient.start(workflow::cultivate, order);
            var state = await(workflow, Stage.EQUIP, 1);
            workflow.observed(observation(order, state, Kind.EQUIPPED, WORK));
            state = await(workflow, Stage.CULTIVATE, 2);
            var foreign = new Observation("foreign", state.step(), state.stage(), Kind.BOUNDARY, 2, LOAD, "foreign");
            workflow.observed(foreign); assertEquals(2, workflow.state().step());
            workflow.observed(observation(order, state, Kind.BOUNDARY, LOAD));
            state = await(workflow, Stage.DEPOSIT, 3);
            var firstDeposit = observation(order, state, Kind.DEPOSIT_CLOSED, WORK);
            workflow.observed(firstDeposit);
            state = await(workflow, Stage.CULTIVATE, 4);
            workflow.observed(observation(order, state, Kind.BOUNDARY, LOAD));
            state = await(workflow, Stage.DEPOSIT, 5);
            workflow.observed(firstDeposit);
            assertEquals(5, workflow.state().step(), "old DEPOSIT evidence must not complete a later DEPOSIT");
            workflow.observed(observation(order, state, Kind.DEPOSIT_CLOSED, WORK));
            state = await(workflow, Stage.CULTIVATE, 6);
            workflow.observed(observation(order, state, Kind.BOUNDARY, new Boundary(false, true, 2, 0, 0, 8)));
            state = await(workflow, Stage.CLOSE, 7);
            workflow.observed(observation(order, state, Kind.FINISHED, new Boundary(false, true, 0, 0, 0, 8)));
            assertEquals(Stage.DONE, WorkflowStub.fromTyped(workflow).getResult(10, TimeUnit.SECONDS, State.class).stage());
            var retry = environment.getWorkflowClient().newWorkflowStub(FieldWorkflow.class, FoodWorker.orderOptions(order.workflowId()));
            assertThrows(WorkflowExecutionAlreadyStarted.class, () -> WorkflowClient.start(retry::cultivate, order),
                    "recovery retry of an already completed visit must query its history, not start another run");
            assertEquals(Stage.DONE, environment.getWorkflowClient().newWorkflowStub(FieldWorkflow.class, order.workflowId()).state().stage());
            WorkflowReplayer.replayWorkflowExecution(environment.getWorkflowClient().fetchHistory(order.workflowId()), FieldWorkflowImpl.class);
        }
    }
    @Test void occupiedCellsRetainTheirProducerAndExhaustedCargoIsNotAPhantomDeposit() throws Exception {
        try (var environment = TestWorkflowEnvironment.newInstance()) {
            environment.newWorker("fields").registerWorkflowImplementationTypes(FieldWorkflowImpl.class); environment.start();
            var order = new Order("world@two", "settlement:4", "field-work:two", "resident:two", "site:one", Stage.CULTIVATE);
            var workflow = environment.getWorkflowClient().newWorkflowStub(FieldWorkflow.class,
                    WorkflowOptions.newBuilder().setWorkflowId(order.workflowId()).setTaskQueue("fields").build());
            WorkflowClient.start(workflow::cultivate, order);
            var state = await(workflow, Stage.CULTIVATE, 1);
            workflow.observed(observation(order, state, Kind.BOUNDARY, new Boundary(true, true, 0, 1, 0, 8)));
            assertEquals(1, workflow.state().step(), "another admitted cell has a completion producer, not permanent exhaustion");
            workflow.observed(observation(order, state, Kind.BOUNDARY, new Boundary(false, true, 0, 0, 1, 8)));
            state = await(workflow, Stage.DEPOSIT, 2);
            var exhausted = observation(order, state, Kind.CARGO_EXHAUSTED, new Boundary(false, true, 0, 0, 0, 8));
            workflow.observed(exhausted);
            state = await(workflow, Stage.CLOSE, 3);
            assertEquals(Kind.CARGO_EXHAUSTED, state.last().kind());
            workflow.observed(observation(order, state, Kind.FINISHED, exhausted.boundary()));
            assertEquals(Stage.DONE, WorkflowStub.fromTyped(workflow).getResult(10, TimeUnit.SECONDS, State.class).stage());
        }
    }
    private static State await(FieldWorkflow workflow, Stage expected, long step) {
        long until = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (System.nanoTime() < until) {
            var state = workflow.state();
            if (state != null && state.stage() == expected && state.step() == step) return state;
            Thread.yield();
        }
        throw new AssertionError("field stage did not reach " + expected + "/" + step);
    }
}
