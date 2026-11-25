package io.farfrontier.palemirror.temporal;

import io.temporal.workflow.*;
import io.farfrontier.palemirror.frontier.v3.process.temporal.BreadWorkflowProtocol.*;

@WorkflowInterface
public interface BreadWorkflow {
    @WorkflowMethod State fulfill(Order order);
    @SignalMethod void observed(Observation observation);
    @SignalMethod void progress(Progress progress);
    @QueryMethod State state();
}
