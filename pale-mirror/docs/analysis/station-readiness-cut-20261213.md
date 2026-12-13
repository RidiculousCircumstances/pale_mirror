# E1 station decision → continuation cut

Mapped at source5b9e626bf;implemented in573e41241. Deployment/native proof in progress.
Goal/ordering authority remains economy-causality-migration.md and CONTINUITY.md.

## Actual path and defect

- F=model ownership/ProductionStationReview.java:review23–110,pending162–196.
  Same reducer knows source usability,fuel,output capacity,attendance and exact
  repair target;it returns Optional<Changed>,not why the resulting state waits.
- N=ownership/PersistentProductionStation.java:Review149–154 collapses this to
  Receipt(accepted,state,observedStockRevision). Empty change also loses cause.
- N=FrontierV3OwnedProductionStations.Entry.adoptCompleted237–260 reconstructs
  STATION_CLOCK_OR_INPUT using possibly NEWER handle.state and old replyFacts.
- Concrete reachable defect: completed work with full OUTPUT cannot emit recipe
  effect,falls into nextReview107–115 and receives tick+20 despite needing stock
  publication. This is unnecessary polling,not proof of current lost bread.
- Existing OwnerReviewDependency/OwnerResultDependency,ReviewContinuation and
  currentReviews/ownerDeadlines already provide execution/wakeup. Reuse them.

## Connected implementation

1. The SAME domain review returns optional Changed AND typed next gate. A change
   can coexist with awaiting fuel:do not force Changed versus Awaiting as exclusive
   outcomes. Candidate Gate contains domain reasons/blocking facts and optional
   next deadline;support simultaneous conditions when they genuinely block.
   Existing state-only review convenience callers may delegate to this ONE logic;
   no old algorithm/fallback or second evaluator. Inspect real callers before API
   changes,including automatic start and pending helper paths.
2. Review receipt carries the actual gate bound to committed station revision and
   observed stock revision. No persistent field/save schema change. Non-Review
   receipts/Read reconciliation must not pretend to contain a reviewed gate.
3. Native adoption arms existing continuation using this outcome and captured
   producer versions. If current station already overtook reviewed revision,request
   bounded fresh review rather than applying old cause to newer machine. Preserve
   exact effect result/release contracts;do not turn ready wake into effect authority.
4. Await public data instead of repeated tick+20 for full output,missing fuel,
   unavailable source,confirmed-away worker and exact repair progress. Keep actual
   work clock/presence-lease deadlines. Capture invalidations as well as readiness:
   waiting fuel must still notice worker release/death. Broad version wake can
   remain ANY-change revalidation;typed gate explains the actual blocking branch.
5. Repair needs a REAL exact-item publication subscription. Current capture and
   publicationSequence know only station/stock/resident. Add target EXact custody
   from RepairInput/outputId to version lookup/capture and subscribe before read.
   Reuse EquipmentHandle.onChange;permit precise deregistration when target changes
   through domain-neutral listener API,not station-specific equipment ownership.
   An old callback must be only an ignored wake hint,never change new target state.
   Missing handle needs honest unresolved/discovery handling;do not remove fallback
   unless there is an actual creation/recovery wake. Manufactured output is not a
   repair target;do not subscribe every individual-production output prematurely.
6. Graph continues projecting actual armed OwnerWait. Cause comes from reducer,
   not graph reimplementation. Keep capture revision/time provenance and ready
   revalidation meaning. More descriptive labels alone do not migrate execution.

## Gate cases to map before editing returns

- No operation/no relevant automatic order:idle/runnable admission,not fictitious wait.
- Automatic order supplied/input claimed/missing:respect StationSupplyPlanning
  and resource allocation. Manual first-worker admission is a separate pre-start
  gate;do not claim it migrated by changing the operation review.
- Running work:current nextReview attendance renewal/completion/fuel-expiry deadlines.
- Missing usable fuel:pause once,no work/lease renewal;stock publication plus actual
  cancellation invalidations. Available fuel still requires manual attendance.
- Completed operation:source usability,OUTPUT room and exact repair preparation
  must be checked by SAME owner decision. A completed clock need not tick-poll room.
- Transformed output:wait actual dispatch/removal or individual birth/repair release;
  preserve queued successor supply. Changed has5/6arg overloads:check supply retention
  rather than mechanically replacing constructors/clearing a future order.
- Pending COLD effect:existing exact operation result. Pending HOT effect:existing
  terminal/released response. Adopted HOT repair can additionally await exact-item
  maintenance release;subscribe the real target and keep conjunction/recheck meaning.

## Native-contact boundary (do not break it)

Entry.reviewCurrent329–408 already explicitly rechecks invalid native binding or
unconfirmed absence/vacancy. Another case needs attention before eliminating idle
attendance polling:valid HOT binding + logical body at assigned support +
SemanticMovement.arrived=false currently reaches reducer with arrived=false and
gets tick+20. Actual entity may finish its fractional contact without a new logical
body revision. Preserve an explicit native contact recheck for this case;do not
park it indefinitely on body/stock publication or claim a physical arrival.
No attendance still permits consuming known pending resource effects.

## Focused verification obligations

Use existing ProductionStationOwnerTest/continuation fixtures;add only missing
reachable cases:full OUTPUT produces a publication wait and resumes exactly once
on room;fuel wait still reacts to cancellation;exact target changes wake at
UNCHANGED stock revision;result/publication before arm and overtaken review do not
strand/relabel another operation. Preserve automatic progress/manual absence and
native contact recheck. Do not bootstrap a new world/full crop cycle for pure
owner gates. Native targeted proof follows actual retained station/subject;compatible
current world restart is enough because no persisted schema changes.

## Remaining beyond this cut

E1 also needs explicit pre-start worker/admission/native boundary coverage and
business-root traversal beyond per-wait frontier. E2–E5 recurrence/other chains/
regional trade remain open. First correlated COLD batch is retained in
build/economy-causality-migration/e1-supply-output-live/joined-proof.json.

## Implemented and verified boundary

573e41241 carries actual Decision(change,Gate) through reviewed Receipt bound to
committed station and observed stock revisions. Native adapter arms SAME gate;
overtaken/non-review replies request a real current review. Exact repair changes
subscribe before capture,remove the previous exact callback,and revalidate without
stock change;missing owner retains explicit20tick recovery discovery. Existing
resident subscriptions preserve release/death invalidations. Native fractional
contact/vacancy keeps its own actual-contact deadline. Pending adopted repair now
uses addressed current review;no blanket skip before its exact-item continuation.
OUTPUT_CREATION remains the real adapter-owned creation future/OutputCreated path,
not a stock publication gate. This cut does not claim migration of its future.

Full OUTPUT waits without clock/event churn and resumes exactly one real recipe
after room appears;completed labour preserves its settled clock rather than
renewing attendance during a room wait. Meaningful tests cover cancelled fuel wait,
no remote work/fuel ignition,repair target readiness,existing automatic/individual
manufacture/recovery and exact-result/publication-before-arm continuation.
59focused checks passed(station31+architecture10+continuation3+graph15);final package
and isolated runtime PASS. No schema change. Clean identified artifact is being
installed through pack scripts;no new world/resources/jobs.
