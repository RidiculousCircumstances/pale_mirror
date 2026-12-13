# E1/E2 queued continuation observation

Source27ba9827e native root graph170513 joins exact bakery orders to7couriers,
but none had retained OwnerWait in that capture. Later actor9-14 had newexecution
and actual COLD travel;UNKNOWN was not stagnation. Actual common ActivityContinuations
pending map can contain signal/requestService with no Waiting record,while
observations() copies only waiting. Diagnostics therefore discard real queue phase.

Expose the same registry as Observation(execution,Optional<OwnerWait>,phase).
Empty condition is legal only for an actually queued service,never a fabricated
wait. Copy existing pending/waiting maps without evaluating predicates or consuming
a turn. Correlate by full execution/generation;old queued generations cannot become
a current job's service evidence. Adapt stock-only trace consumer and graph to
include queued service identity/phase separately from dependency waits. Preserve
existing exact result/arm-before-callback/cancellation/recovery semantics and fair
queue behavior;no new queue,roster or business state.

Consumers:ActivityContinuations local observer factory and observations;
OwnedLogistics.traceContinuation;EconomyGraph.continuationDependencies and
root frontier. Snapshot stores the same Observation list already. Tests consume
condition directly in3locations plus observer assertion;adapt them and extend
existing queue-generation/inspection tests to cover signal without await.

A pending Pekko Review future has already consumed its queue entry and may still
need separate response instrumentation. Do not label that unknown gap queued or
waiting unless actual registry evidence exists. Native check is one read-only
current bakery graph;no long trace/crop window is warranted for this boundary.

## Implemented52c6dd33b

Observation now permits an absent prerequisite only for actual QUEUED_FOR_REVIEW.
Snapshot copies SAME pending and waiting maps,retains exact execution/generation,
does not evaluate predicates/consume service. Signal/consume observer records actual
queue transitions,with optional observer failure unable to block execution. Graph
projects OWNER_SERVICE and includes it in exact commitment frontier;no fabricated
wait,upstream producer,age or world tick. Authoritative Review in flight may remain
UNKNOWN until its own response instrumentation. Existing10continuation+15graph
checks passed,including parked ready turn,generationreplacement,no-wait queue,
read-only inspection and partial remainder. Package/isolatedruntimePASS. Compatible delivery complete,330recovered/0failed. Native ONEsaved graph at181288
(e1-queued-continuation-live/finding.json) has no bare queued entry at that instant;
no native positive claim for that transient phase. It DOES link exact bakery output
5284 through a courier to real MOVEMENT/WAITING_SUPPORTED. Unsupported/inflight
branches remainUNKNOWN. No repeat run to manufacture queued-phase evidence.
