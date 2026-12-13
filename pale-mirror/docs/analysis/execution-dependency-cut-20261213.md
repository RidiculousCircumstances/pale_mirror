# E0/E1 execution-owned dependency boundary

Goal1797168277; source baseline01a3edbac. The current E0–E5 order is in
../economy-causality-migration.md. This is the concrete first-slice map, not an
assertion of full bakery adoption or regional food balance.

## Current chain and references

| Boundary | Actual execution / state | Wait, producer and continuation | Replacement in this cut |
|---|---|---|---|
| Economic decision | OwnedManufacturing, OwnedProductionAllocation, OwnedProductionDemand; SettlementProductionPlan | Same selected station/material/heat witness; domestic/local prefix ready wakes economic owner | Retain delivered prefix/witness work. Do not add another solve/decision in adoption. |
| Stock admission | ResourceAllocationState, PersistentResourceStock | Actual allocation sequence, exact EconomicResourceUse; stock response operation | Reuse canonical admission and ResourceStockResponses. Hypothetical supply is not stock. |
| Station supply | OwnedProductionStations.Entry, ProductionStationOwnerState, StationSupplyOrder | Entry separately retains reviewed stock/authority/body revisions, reply and clock deadline | Later E1 connect explicit stock/attendance/deadline waits. Existing nextReviewTick remains authoritative. |
| Delivery preparation | OwnedLogisticsPlanning RequestKey/Key/tasks/completions | Independent request cursors and async ready callbacks; no ActorExecutionId until admitted | Later E1 bind existing task/route keys. Do not turn reason-only preparation into invented result producer. |
| Admitted courier | LogisticsOwnerState/LogisticsJob, LogisticsReview, OwnedLogistics.Home | Exact operation dependency; publication dependency producer set; Preparation(reason) lacks result key | First increment migrates actual operation/publication waits into immutable conditions used by runtime. |
| Wake delivery | ActivityContinuations.await/published/signal/next, ReadyResults | await arms before reread; signal removes wait metadata; next consumes before reviewJob can reject missing input | Keep same wait through queued service; select without consumption, consume at actual review start or explicitly defer on missing publications. |
| Actual transfer | ResourceStockResponses, stock cold transfer / native Closed, LogisticsReview.transferred | Prepared pending is NOT ready; exact close/unattempted/refusal resumes courier | Preserve exact expectation and existing readiness calculation. No weakening of custody checks. |
| Work/output | ProductionStationReview, WorkProgress/clock/attendance, StationStockUse, stock effect | Real burn/input/output receipts, current worker/body permissions | Later E1 publish the same effective waits and exact output result; no completion from phase alone. |
| Diagnosis | EconomyGraphSnapshot/Graph, ActivityTraceOwners/JFR | Graph mostly derives edges from domain publications; actual wait registry not captured | Project actual runtime wait records. Catalog topology remains separately useful. No new diagnostic business store. |

## First increment contract

- Extend existing OwnerDependency with versioned publication expectation; captured
  revisions become immutable data and drive the existing readiness evaluation.
- A neutral wait descriptor records dependency, expected response class, reason,
  and first wait tick. ActivityContinuations retains it with the existing exact
  ActorExecutionId; no second generation counter or job registry.
- Operation response semantics remain ResourceStockResponses; prepared effect
  readiness requires terminal close/unattempted or refusal, not pending admission.
- WAITING -> QUEUED_FOR_REVIEW retains dependency. Repeated signals coalesce. Same
  wait does not acquire a new sinceTick on repeated registration.
- Selecting a ready courier does not consume its wake. Actual review starts only
  after authority/body/actuation input exists. Missing input explicitly re-arms
  against the corresponding publication; no silent loss after dequeue.
- Diagnostic snapshot copies immutable records without running readiness predicates
  or native world queries. It may report queued review, not claim successful result
  merely from a generic signal. Operation/world incarnation remains in snapshot
  scope; existing execution/operation IDs remain the authority identifiers.

Meaningful checks: real stock publication before/after registration, prepared effect
not ready at pending, preserved wait until actual review, stale generation,
coalesced wakes, unchanged sinceTick, publication condition after result-before-
registration, no predicate evaluation on inspect. Reuse existing relevant tests.

Exit of first increment is actual stock/publication continuation + graph projection,
not full E1. Route/preparation identity, station conditions/deadline, complete
batch/result explanation and remaining contours are explicit next boundaries.


## First implementation checkpoint — 55ed8c1f5

OwnerVersionDependency owns captured producer versions and the actual changed()
condition. OwnerWait holds dependency, expected OWNER_RESPONSE/EFFECT_TERMINAL/
PUBLICATION_CHANGE, reason and first tick. ResourceStockResponses.expectedResult
is also used by the existing real readiness branch; pending Prepared is not ready.
Actual Logistics.Home uses these registrations. ActivityContinuations preserves
the descriptor through signal/coalescing/selection, consumes at real review start,
and explicitly defers missing body/authority publication. Graph snapshot captures
actual scheduling records and projects exact result/producer or versioned fact
edges without invoking predicates. A queued review is not a successful effect.

Independent review caught an implementation race: absence checked before version
capture could absorb an intervening publication and park an already-ready actor.
Capture now precedes absence check; arm->reread sees the newer result. Check
covers arrival before defer as well as after. No blind timeout/queue-size change.
21focused checks PASS:ActivityContinuations8,StockSourceReply4,EconomyGraph9.
Packaged JAR and isolated runtime verification PASS. No persistent schema change.
Compatible deployment completed: clean55ed8c1f5, installed checksum/process in
continuity;330 residents recovered/0failed/bodyConflicts0. Native snapshots at
256466..256477 expose2/2/7 actual movement/publication waits in homes1/9/11,
all graph endpoints closed. No exact stock-terminal wait in those instantaneous
samples; focused stock response checks, not these samples, cover that interleaving.

Still not E1 exit: concrete preparation/route producer identity, station input/
attendance/deadline waits, complete root/result history and automated first-blocker
explanation remain. Current generic projection covers actual admitted courier waits.
Catalog graph/old indirect edges remain for not-yet-migrated participants only.

## Next boundary: preparation is not one undifferentiated result

Source55 static inventory, confirmed against current source/index:

- Home.receivingApproach can wait before starting any calculation: a declared
  receiver source publication is missing. This is a fact wait, not a route result.
- FollowingApproach owns the admitted ActorExecutionId, immutable Endpoints,
  existing PedestrianPreparationWaitIndex.Key, future, retained native reads and
  geometry footprint. The key is reused across changes; exact result identity
  therefore also needs the actual execution/endpoints/attempt, not just key text.
- Its async future completion wakes the courier. A completed WAITING observation
  arms ResidentNavigation.awaitNative with the same preparation key. These are
  two different stages: assigned calculation completion, then missing native
  reads; successful read does not itself prove a reachable or applied movement.
- Optional lookahead may be deliberately deferred without a future/native wait.
  It must not be reported as a producer already computing a mandatory result.
- Receiver/source changes, activity replacement and geometry invalidation clear
  or invalidate the preparation. Late completion may request revalidation but
  cannot become the current departure merely because the key text matches.
- LogisticsReview.Dependency.Preparation currently carries only WaitReason.
  AdoptReviewOutcome handles Operation and Publication, not Preparation. Existing
  preparation callbacks remain the actual continuation; adding a graph-only key
  would not unify execution. Migrate the typed observation and real callback
  lifecycle together, preserving existing cursor, fairness and ahead preparation.

Station input/body/authority revisions and nextReviewTick remain the next mapped
consumer. Deadlines are clock conditions; do not invent async operations for them.
This inventory chooses the next implementation cut; it is not a claim that every
listed waiting branch is currently a measured economic stall.
