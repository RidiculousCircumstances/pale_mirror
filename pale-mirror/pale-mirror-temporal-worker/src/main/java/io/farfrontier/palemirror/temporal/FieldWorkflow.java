package io.farfrontier.palemirror.temporal;

import io.temporal.workflow.*;
import io.farfrontier.palemirror.frontier.v3.process.temporal.FieldWorkflowProtocol.*;

@WorkflowInterface
public interface FieldWorkflow {
    @WorkflowMethod State cultivate(Order order);
    @SignalMethod void observed(Observation observation);
    @QueryMethod State state();
}
