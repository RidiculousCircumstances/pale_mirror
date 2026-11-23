package io.farfrontier.palemirror.temporal;

import io.temporal.workflow.Workflow;
import io.farfrontier.palemirror.frontier.v3.process.temporal.BreadWorkflowProtocol.*;
import java.util.*;

/** The sole stage coordinator. Physical executors report facts, not the next stage. */
public final class BreadWorkflowImpl implements BreadWorkflow {
    private Order order;
    private Stage stage = Stage.SUPPLY;
    private final List<Observation> evidence = new ArrayList<>();
    private Observation completion;
    @Override public State fulfill(Order order) {
        this.order = Objects.requireNonNull(order);
        for (var next : List.of(Stage.SUPPLY, Stage.BAKE, Stage.STORE)) {
            stage = next;
            completion = null;
            Workflow.upsertMemo(Map.of("settlement", order.home(), "station", order.station(), "stage", stage.name(), "outputLot", order.output()));
            Workflow.await(() -> completion != null);
            evidence.add(completion);
        }
        stage = evidence.getLast().quantity() == 0 ? Stage.NO_DELIVERY : Stage.DONE;
        Workflow.upsertMemo(Map.of("stage", stage.name()));
        return state();
    }
    @Override public void observed(Observation observation) {
        if (order != null && order.workflowId().equals(observation.workflowId()) && stage == observation.stage() && completion == null) completion = observation;
    }
    @Override public State state() { return order == null ? null : new State(order, stage, evidence); }
}
