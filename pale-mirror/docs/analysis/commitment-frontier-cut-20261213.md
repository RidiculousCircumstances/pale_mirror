# E1 exact commitment → execution frontier

Mapped source573e41241. Current selected bakery step can be joined by exact
EconomicResourceUse.step/producer/port to admitted couriers,then actual OwnerWait.
Existing executionFrontier lists each wait without its originating commitment.
An unrelated smelter wait does not explain a bakery order with no operation.

Reuse graph edges already constructed from actual allocation/request/job identity.
Add forward commitment→delivery only for active manifests retained by current
allocation;old/abandoned cargo remains visible but must not become current supply.
Station continuation belongs to a commitment only when operation output+recipe
match;the same station can still retain an older compatible output.

Index only execution relationships,not catalogue inputs/owners/recipe reachability.
For a current matching operation follow its real wait;port delivery at this point
can be lookahead and must not be called a prerequisite to current output. Before
operation follow current allocated deliveries and port requests into actual retained
preparation/continuations. Follow contributions using actual remainingAfter
coverage,not same request ID alone. Report every unsupported leaf as UNKNOWN with
its responsible owner/reference;do not guess admission,completion or a root cause.
Independent publications stay labelled. The graph invokes no readiness supplier,
native/route inspection or gameplay transition and holds no business state.

Reuse existing graph cases for obsolete assignment,abandoned cargo,request
retirement/replacement,missing owner and partial coverage. Extend with a real
retained exact stock wait so root attribution must reach its producer/result,
including a ready result and a missing sibling rather than aggregating success.
Inspect one existing captured bakery graph after delivery;no new growth window
or setup is needed. This completes root attribution scope,not regional acceptance.

## Delivered27ba9827e

Graph indexes exact current manifest and operation joins. Preparation identity edge
alone is deliberately not traversed:RequestKey omits quantity and retains cursor
on quantity changes. Only exact captured remaining request(route,payload,timing,
priority) adds CURRENT_REMAINDER_PREPARATION;stale or partially relevant advice
cannot hide UNKNOWN remainder. Existing6stage test adds this reachable stale3 vs
current1case and exact remaining1case,ready partial sibling and old/abandoned
manifest.15graph checks/package/isolatedruntimePASS. Current-world deployment
preserved state. Native e1-commitment-frontier-live/finding.json at170513:2bread
commitments join7active couriers;their retained wait missing in that capture is
explicitUNKNOWN,not a stagnation claim. Exact unknown locations now motivate
queued-continuation-cut-20261213.md. No new crop-cycle/trace was run for this proof.
