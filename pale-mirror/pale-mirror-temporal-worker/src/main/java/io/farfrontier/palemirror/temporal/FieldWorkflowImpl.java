package io.farfrontier.palemirror.temporal;

import io.temporal.workflow.Workflow;
import io.farfrontier.palemirror.frontier.v3.process.temporal.FieldWorkflowProtocol.*;
import java.util.*;

/** Macro decisions happen here; ordinary cell operations do not call Temporal. */
public final class FieldWorkflowImpl implements FieldWorkflow {
    private Order order;
    private Stage stage;
    private long step = 1;
    private boolean closingAfterDeposit;
    private Observation completion, last;
    @Override public State cultivate(Order order) {
        this.order = Objects.requireNonNull(order); stage = order.initial();
        while (stage != Stage.DONE) {
            completion = null;
            Workflow.upsertMemo(Map.of("settlement", order.home(), "field", order.field(), "actor", order.actor(), "stage", stage.name(), "step", step));
            Workflow.await(() -> completion != null);
            last = completion;
            if (last.kind() == Kind.ABORTING) stage = Stage.CLOSE;
            else switch (stage) {
                case EQUIP -> stage = Stage.CULTIVATE;
                case CULTIVATE -> {
                    closingAfterDeposit = !last.boundary().canContinue();
                    stage = last.boundary().cargo() > 0 ? Stage.DEPOSIT : closingAfterDeposit ? Stage.CLOSE : Stage.CULTIVATE;
                }
                case DEPOSIT -> stage = closingAfterDeposit || !last.boundary().canContinue() ? Stage.CLOSE : Stage.CULTIVATE;
                case CLOSE -> stage = Stage.DONE;
                case DONE -> throw new IllegalStateException("completed field visit resumed");
            }
            step++;
        }
        Workflow.upsertMemo(Map.of("stage", stage.name(), "step", step));
        return state();
    }
    @Override public void observed(Observation observation) {
        if (order == null || !order.workflowId().equals(observation.workflowId()) || step != observation.step()
                || stage != observation.stage() || completion != null) return;
        boolean valid = observation.kind() == Kind.ABORTING && stage != Stage.CLOSE
                || switch (stage) {
                    case EQUIP -> observation.kind() == Kind.EQUIPPED;
                    case CULTIVATE -> observation.kind() == Kind.BOUNDARY && observation.boundary().coordinatorNeeded();
                    case DEPOSIT -> observation.kind() == Kind.DEPOSIT_CLOSED || observation.kind() == Kind.CARGO_EXHAUSTED;
                    case CLOSE -> observation.kind() == Kind.FINISHED;
                    case DONE -> false;
                };
        if (valid) completion = observation;
    }
    @Override public State state() { return order == null ? null : new State(order, stage, step, closingAfterDeposit, last); }
}
