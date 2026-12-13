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

## Calculation and navigation continuation checkpoint — 3d3def147

The executor now gives the existing future an OwnerCalculationDependency before
trace construction. The previous process/sequence allocator was extracted from
DelayTrace into neutral ExecutionIds; tracing consumes the same identity. There
is no second counter, task registry, persistence format or scheduling queue.

FollowingApproach retains that actual attempt and distinguishes calculation
completion from native-input delivery. Its Active reference/stage gates late
callbacks after replacement or clear. At required TAKE, the real courier wait
registers through ActivityContinuations.awaitCompletion or a typed navigation
subscription; optional TO_SOURCE lookahead retains existing movement waiting.
Completion before registration is caught by arm->reread. Receiver source absence
is returned with the observed classification and waits on stock publication.
An unadmitted future or deliberately deferred lookahead is not invented as a
running producer; those remain existing admission/review paths.

OwnerNavigationDependency holds the actual preparation key and exact requests
from Prepared. Runtime readiness also checks their equality against the current
native wait registry. Graph projection exposes these same requested read nodes,
their endpoints/extent and attempt; READ_NOT_CAPTURED does not claim a route or
arrival. A generic queued wake remains a request for bounded revalidation.

22focused checks PASS:continuations9,graph9,actual retained preparation/JFR3,
actual logistics source/approach reducer1. The JFR checks prove the identity
exists before recording and matches its later events. Compilation of main,
pilot and tests PASS; packaged JAR/isolated runtime PASS. Adviser found no
material progress/authority defect in final source. Compatible deployment
completed,330 recovered/0failed/bodyConflicts0. Instantaneous native exports for
all12 homes273928..273962:48actualwaits=46MOVEMENT/2AUTHORITY,all publications
ready and graph endpointsclosed. No calculation/native-input wait in those
instantaneous samples; they do not prove those native transitions, throughput
improvement or regional balance. Receipt/identity in continuity.

## Station continuation boundary to implement next

Actual Entry retains stockRevision/authorityRevision/bodyRevision/reviewed and
startRevision, owner reply/creation futures, and due-queue nextReviewTick.
adoptCompleted publishes the owner result and schedules the next machine clock.
pending stock with unchanged stockRevision is already deliberately parked; do
not label it a lost wake from the guard alone. Current resumeCurrentReviews
services each station once per pass under the existing physical budget.

waitForCurrentInput currently reschedules an active operation at max(deadline,
now+1). It is used for missing authority/body publications AND unresolved native
actuation/vacancy. These are not equivalent signals: native saved-body custody,
ledger operations and insertion/adoption permits may change without a new worker
body revision. BodyVacancy.read checks this actor's own custody, not foreign
occupancy of a chair or cell. The replacement must retain
the actual publication/contact condition and a justified clock recheck, preserving
clock progress/attendance expiry when inventory work is pending. A publication-
only park without checking these producers could strand an active operation.
Output creation/departure is a separate acknowledged equipment protocol; ordinary
bread output remains a canonical stock receipt. This was the pre8d inventory;
review/clock waits are now migrated as described below.

Remaining E1 failure boundary: FollowingApproach still joins an exceptional
future through the existing error path; exact callback identity is not explicit
domain refusal/failure handling. Include terminal failure/cancellation explanation
and current-participant revalidation when completing the first slice. Do not
claim those outcomes migrated merely because completion now requests service.


## Station review/clock checkpoint — 8d016ed8e

OwnerReviewDependency captures ANY changed publication OR the declared game-time
boundary. ReviewContinuation is one actual volatile slot backed by the two existing
station/owner deadline indexes; no new queue or business registry. Arm removes old
keys (including overdue clocks before a publication-only wait), preserves age for
the same condition, and scheduling/skip/graph use this same descriptor.

Station Entry removed parallel stock/authority/body/reviewed/start revision guards.
Actual Review captures publication facts before missing-input/contact checks and
before the owner Ask. Receipt adoption keeps the received own revision, observed
stock revision and original worker versions. A monotone handle may already have a
NEWER station publication; that publication is not marked reviewed by rebasing to
current.revision. Arm->reread requests current bounded service. Pending material
state retains station+stock producers only, excluding unrelated worker changes.
An advanced receipt preserves the canonical machine clock; an unchanged overdue
review uses the next tick rather than a same-turn Ask loop. Native custody/contact
rechecks keep their own deadline, including when body position is unchanged.

scheduleCurrent, resumeCurrentReviews and outward owner deadline registration now
respect the effective retained condition. Canonical future clocks cannot block an
earlier contact recheck; publication-only waiting cannot inherit a stale overdue
key. Reply adoption owns the next deadline. Existing home resident listeners fan
out publication readiness; no per-station resident listener violates controller
home identity or listener bounds. Publisher callbacks enqueue bounded service only;
they neither alter due queues nor inspect Minecraft off-thread.

Graph snapshot copies StationHandle's actual review wait. Alternative fact and clock
edges expose captured versions/game-time deadlines and do not claim queued service
or realized output. Missing stock captures -1 from the absence observation, never
a newer revision read after it. COLD BodyVacancy probes use this resident's native
custody/adoption bookkeeping, not a scan for nearby blocking citizens.

41focused checks PASS:ReviewContinuation2,EconomyGraph10,ProductionStationOwner29.
The new scheduling checks exercise both existing queues, overdue->publication-only
replacement, sibling progress, early contact deadline and publication-before-arm;
graph checks show the same alternative condition. Adviser caught the own-revision
absorption race; final source corrected it and narrowed stock-stage producers.
Packaged JAR/isolated runtime PASS. Compatible deployment complete,330 recovered,
0failed/bodyConflicts0; receipt in continuity. Native home9main292338 op6245 had
actual stock-effect wait with station/stock only and no overdue clock.293620 had
main revision6279, no current operation, new supply6278; the wait is gone. This
is progress, not proof6245 succeeded (refusal/cancellation were not distinguished).
All12 instant graph snapshots had ready publications/closed endpoints; none caught
a running bread clock. No native clock-transition/steady-balance claim.

Still E1-open: actual station effect/terminal receipt keys across HOT/COLD,
owner-Ask pending/completed phases, bounded transition history and automatic first
supported blocker through the complete selected batch. Machinery output is not
proved by the existence of a clock/wait node. Recurrence and regional balance are
later E2/E4 requirements, not satisfied by this increment.


## Exact stock outcome and shared trace key checkpoint — d09521f0e

OwnerResultDependency is an exact result OR changed consumer context, not another
operation. Consumer revision is the received revision; refusal/cancellation/new
work can request revalidation without pretending the former result succeeded.
The existing ReviewContinuation slot has a result predicate over authoritative
stock publications. Unrelated stock changes do not resume the parent Ask. No new
queue, resource ledger, result retention store or persistence schema was added.

COLD uses the actual StationStockCold operation address and exact stock.accepted
request. A higher sequence is not evidence an old request succeeded. HOT uses
OwnerNativeEffectDependency(intent UUID, exact effect, TERMINAL/RELEASED).
ResourceStockNativeResponses is shared by actual ProductionStationReview.pending,
continuation and graph. Missing/admitted/AMBIGUOUS are not terminal. Closed APPLIED
and resolved NOT_APPLIED both resume review; only APPLIED transforms the machine.
RELEASED is armed only after canonical effect.adopted and means reply removal,
not material application. Changed payload under the same intention is a conflict.

Adoption handles pending effects independently of untransformed operation. The
first review missed this connection: an ordinary HOT bakery is already transformed
while it still retains acknowledged pending effect. Final code includes that
RELEASED branch (also manufacture). Adopted native repair retains its old separate
exact-item maintenance path explicitly; that additional domain condition is not
silently treated as a ready native release or as fully migrated.

The same typed resultKey is used by graph and existing ActivityTraceOwners actual
stock events. COLD APPLIED and HOT Closed/Unused carry canonical operation/intent.
REFUSED is recorded only from PersistentProductionStation.Delivered's real stock
refusal after its corresponding owner transition, with the exact receipt reason;
timeouts, absent history and changed phases are not refusals. Existing slot emits
ARMED, RESULT_READY/RECONSIDERATION_READY/PUBLICATION_READY/DEADLINE_READY,
REVIEWING and CLEARED into the bounded JFR activity recorder. Readiness requests
bounded review; it is not an application event. Publisher events use tick=-1 when
no current game tick was sampled, retaining their real JFR time. Disabled recording
has no execution role. An observer exception logs once and cannot park execution.

42focused checks PASS:ProductionStationOwner29 (real native ambiguous->closed,
unused, adoption->acknowledgement and changed payload cases),ReviewContinuation3
(exact result vs unrelated stock/context change, early result, diagnostic failure),
EconomyGraph10 (exact wrapper keys/current canonical receipt boundaries). Initial
failures were test setup's wrong producer for UnusedBeforeNative and a JUnit
overloaded method reference; corrected without weakening runtime checks. Package/
isolated runtime PASS. Source committed; deployment/native receipt in continuity.

Full E1 still needs admitted decision/input/worker witness to completed batch,
owner-Ask phases, automatic first supported blocker and full bounded causal
history adoption. A successful result-key join is not regional balance. Follow
actual selected operation identities; no substitution if the pinned party changes.


## First shared-key native evidence and ready-service correction — 049e51ea3

Native d095 home9 capture606bc2df:75s/4496events,completeCapture=true. No bread
operation started to pin. Actual woodshop585 applied1log->4planks under exact cold
station-use591. Same resultKey links resource APPLIED14:38:06.995869085Z,
ARMED14:38:07.005166984Z,RESULT_READY14:38:07.005208912Z and REVIEWING14:38:08.810322651Z.
This proves real response-before-registration and shared producer/continuation
identity, including actual material result. It is not a bakery or balance proof.
Ready->review delayed1.805114s; analysis changed next action rather than another
blind growth wait. Proof e1-exact-effect-live/finding.json.

Static delivery map established the registration gap: stations existed in
completionSteps but not currentSteps. ReadyResults.adopt could accept their
reply but not retain the next short activity; result-only waits have no due clock,
so service fell to the ordinary economic owner queue.049 registers all stations
in the existing bounded current adapter registry and adds short resumeCurrent.
It reuses the reply fence and physical budget, with no supply choice, staffing,
new route query, output-owner creation or additional queue. Actual accepted AUTO
supply may start through its owner Review.

Transformed fungible output waits on stock/self publication with no worker/clock;
otherwise accepted unchanged reply -> retained service -> unchanged reply would
loop while output remains in port. Actual collection then wakes/reviews release.
Transformed Individual creation and adopted native repair are excluded from this
short path. Result release/completed fungible cleanup does not require worker
attendance; exact target state is still sent to the pure reducer. A material
result can be consumed with missing body publication using no attendance, which
earns no worker time, rather than inventing current physical permission.

47focused checks PASS:ReadyResults5,ReviewContinuation3,EconomyGraph10,
ProductionStationOwner29. Main/pilot/test compilation and packaged/isolatedruntime
PASS. Deployment/post-latency observation must be verified from its own receipt;
one old1.8s trace does not prove an after-fix latency or aggregate CPU saving.


## Post-current-adapter native proof

049 deployment verified,330 recovered/0failed/bodyConflicts0. Home9 capture67c4b874,
ordinary20TPS/no players/HOT/gifts/jobs. Complete2864events, no window truncation,
sequence gaps,JFR loss,producer errors,cache evictions or conflicting effects.
Pinned bakery7461 at326641 (output lot7461,5bread) and kept that identity through
completion. Actual stock STATION_RECIPE APPLIED327824 consumed15wheat and emitted
5bread under exact station-use7625. Canonical APPLIED14:48:04.717585453Z ->
ARMED14:48:04.761019854Z ->RESULT_READY14:48:04.761072252Z ->REVIEWING14:48:04.763266691Z.
Ready->review2.194ms; physical publication->registration43.4ms is a separate span.
Four actual spruce-plank fuel debits (300burn ticks each) joined station-use7499,
7528,7569,7608. Their ready->review delays were745.539,104.195,106.731,6.731ms.
All five result spans median104.195ms, max745.539ms. Small different-case samples
before/after do NOT establish a global speedup, CPU saving or steady performance.
The residual745ms has not been attributed to exact queue/adoption/budget stage.

Proof e1-station-current-live/finding.json and activity.events.jsonl/summary.json.
The exporter may enumerate thread chunks out of chronological order; use sequence/
timestamps when correlating. Publication can also see an armed slot before its
ARMED observation hook emits, so marker order alone is not a registration failure.
The selected party was already running when pinned: initial plan/material/worker
admission is not claimed as fully captured. Full E1 explanation/first-blocker,
remaining food/tool/fuel recurrence, HOT physical handoff and regional balance
remain unproven. Both observation processes/captures are closed; normal20TPS retained.

## E1 aligned service attribution and short-lane correction (13 December)

39bf optional ExecutionStage owner-service spans cover actual adoption, current
service and station due-review, with canonical owner/world/tick and wall/CPU time.
Disabled recording changes no execution; close-on-failure is covered. No new queue
or gameplay state was introduced. Native capture1b4b696b recorded a new home9 bakery
operation8368,4bread from12wheat, exact stock-use8507 APPLIED348306. Capture contains
no matching production-release event for8368: a new operation/output is not proof
of a captured full economic admission. This is a real trace coverage gap.

Aligned JFR e1-owner-service-profile/service-analysis.json (no DataLoss) distinguishes
the residual waits from the earlier unaligned733ms maximum. Fuel8410/8441/8484 and
output8507 ready->review602.040/307.816/647.214/205.988ms. During8410's602ms, six
native economy/current passes ran. This station got adoption at+139/+189ms but no
current-service visit before its review. This proves delayed dispatch after the
actual ready result, not a missing result or an expensive stock mutation. In120s,
SETTLEMENT_ECONOMY current handlers consumed8031ms across2436calls; all station
current handlers consumed143ms across9135calls. Longest economic current99.9ms
wall/29msCPU; adoption123mswall/44.7msCPU. These are instrumented workloads, not a
regional throughput comparison or proof that733ms was the same cause.

Source boundary: currentSteps invoked allocation.resumeCurrent(capture ->
projectExecution -> SettlementProductionPlanning.choose), and completionSteps
invoked allocation.adoptCompleted, which can likewise rebuild a projection. The
real short station continuation entered the same FIFO behind that reconstruction.
Also completeReady reserved only adoption; its queued continuation still waited
for the ordinary physical suffix. Read-only adviser confirms this concrete cut.

0f6c3a05d preserves ordinary economic registration and wakes it via economyReady;
removes the economic current adapter and its unused wrapper. Ordinary
allocation.advance still adopts answers and reconciles accepted finite programmes.
Existing completeReady now services the SAME ReadyResults FIFO after adoption.
Adoption gets at most min(half quarter,remaining quarter); current service sees
shared nativePass.elapsed against that same quarter, no guaranteed-first reset.
Ordinary current/clock service remains, as does ordinary suffix headroom. Individual
handlers still have a soft pre-call limit, not preemption. Trace label becomes
economy/ready-results because that span now contains adoption plus current service.

Committed Prepare/Start/Review transitions now emit station-order ADMITTED and
station-operation STARTED using real order/output/operation/worker references and
observed stock-plan correspondence. Recovery publications cannot emit new admission.
Rejected/no-change commands emit none. The observer has no authority; failures log
and publish/resume continues. Existing resource APPLIED events retain the same output
and exact result keys, allowing admission/start/output joins without a guessed
planner-release event. Full producer/consumer graph/admission/history still must be
verified from the next actual capture, not inferred from these hooks.

Focused ReadyResults5/PhysicalPass6/ReviewContinuation3/DelayTrace5 and
ProductionStationOwner29 PASS; main/pilot/test compile and packaged/isolated runtime
PASS. Existing four trade failures remain outside this passing scoped claim.
0f deployment and post-change capture receipts own their runtime/result claims.

### Post-short-lane native result

0f deployment verified330recovered/0failed/bodyConflicts0, same namespace/world/DB,
compatible joint save/restart, no gifts/forced work, normal20TPS/no HOT/player.
Process5d7c7230-c96b-45e3-8456-786a9f39e52e; installedSHA256
8b6996373d3ff3ae8dbd1307e68c8be74dd5cff56e1264704209d9817bfda500.
Capture d4912e9b pinned NEW home9 output9077 (absent initial output set),1bread.
Stock plan6954 ADMITTED revision21040 and exact STEP9077 at15:17:58.732Z ->
canonical station order9077 ADMITTED15:17:58.765Z (stockAdmitsOrder=true, matching
plan/step) -> actual operation9077 STARTED361883 at15:18:06.470Z -> canonical stock
STATION_RECIPE APPLIED362156 at15:18:20.110Z,3wheat->1bread,exact station-use9169.
This is now a positive admitted-plan/order/start/output join, not merely a planner
proposal. It does not by itself explain all intermediate logistics or food balance.

Exact fuel9079 ready->review0.567ms; output9169 ready->review0.599ms. The broader
actual APPLIED->review spans are32.290/44.089ms, including publication/registration;
do not quote0.6ms as whole stock-effect delivery. Two exact operations, different
batches/startup conditions: no global CPU/throughput/sustainable balance claim.
Profile107985owner spans/0DataLoss, ZERO economic-current handlers. Ordinary
economic reconciliation remains registered; all other current families still
run. Largest captured owner service22.66ms household,17.29ms cultivation,
14.52ms logistics adoption. Soft handlers can still overrun; source metrics retain
a startup653ms aggregate ready-results maximum predating this profile, not
attributed by it. Do not claim all server pauses fixed.

IMPORTANT trace quality: Activity32MiB JFR tail lost capture START under simultaneous
profiling;4690events,END present,no inside-window gaps/loss/producerErrors/evictions/
conflictingEffects, but completeCapture=false. Entire retained plan/order/start/
output sequence is positive evidence inside that tail, not a complete-session
claim. Do not rerun to manufacture a green quality stamp. Preserve stage/quality
limits; if an earlier boundary is the next question, configure the existing
recorder/profiler to avoid losing that boundary. Detailed proof
 e1-short-service-live/{finding,committed-party-history,effect-delivery-timing}.json
and e1-short-service-profile/service-analysis.json. Both observers/captures closed;
regenerable timeline copies removed, raw/normalized/findings retained.

Next E1: link exact supply-route/stock handoff and worker admission through the
same retained dependencies; automatic first-supported-blocker and bounded history
must explain a real stopped/deferred case. Native adopted repair additional target
condition and exceptional FollowingApproach future remain unmigrated. Then E2–E5;
no full bakery slice or regional balance completion claim.

## E1 courier stock-result boundary (next connected cut)

Source0f: logistics waitForStock stores only OwnerOperationDependency(stock,op).
Actual predicate ResourceStockResponses.ready also reads owner.refusedStock.
PersistentLogistics.StockDelivered REFUSED changes refusedStock and publishes the
SAME LogisticsOwnerState revision. LogisticsHandle.published notifies listeners on
changed Projection even at equal revision. Home subscribes to that owner, but the
wait's producers contain only stock, so continuations.published(logistics) skips
this exact refusal; ordinary polling can eventually mask the missing addressed
wake. A version-only dependency cannot fix equal-revision refusal delivery.

Graph currently interprets every OwnerOperationDependency through stock.stationUses;
that is valid for station cold effects, insufficient for courier borrow/transfer/
release. Producer transfer trace also lacks the consumer's shared resultKey and
EconomicResourceUse, and HOT close uses a different close-operation reference.
This is a real contract/diagnosis gap, not proof of failed physical transfer.

Cut: retain the exact immutable ResourceStockChange plus real reply-forwarding
owner in a neutral owner dependency; ResourceStockResponses supplies one observed
status consumed by execution and graph. Refusal producer is explicit, replacement of the exact retained
consumer request requests reconsideration (not every sibling-job owner revision);
terminal native result stays distinct from
admitted pending. Snapshot logistics state/refusal from ONE immutable Projection.
Add same request resultKey/economicUse to actual transfer/borrow/release/refusal
producer events and consuming wait. No new business state/history authority.
Verify equal-revision refusal before/after registration, wrong/late request,
prepared-not-terminal, and graph unknown-vs-refused from shared semantics.

### Courier-result implementation80ba24832

The exact-stock dependency carries the existing request and its actual forwarding
owner, not a second operation. ResourceStockResponses.observe is now the shared
readiness/status authority: waiting owner,admitted awaiting effect,ambiguous,
observed awaiting close,accepted,APPLIED,UNUSED,REFUSED. Pending/ambiguous/unclosed
observation never unlock terminal consumption. Exact payload matching retained;
foreign stock rejected. Graph snapshot freezes logistics state+refusal from ONE
immutable projection. The result and consumerContext are separate: changed/absent
retained request requests review, does not mean success. Replaced exact request
wakes through the declared consumer publication. No broad logistics revision
fence, so sibling transitions preserve wait identity/age.

Shared ActivityContinuations emits optional ARMED/CONDITION_READY/REVIEWING and
replacement/superseded observations from its actual retained records. Observer
failure disables it once and cannot stall service; callbacks/serialization run
outside concurrent-map atomic updates. Logistics uses immutable trace scope off
thread, never reads native level from a publisher. Removed the old bespoke
logistics-wait WAITING marker (it could still call a queued ready result waiting).
Actual consumer resource-result OBSERVED is emitted from the same observer even
when a reply arrived before any wait was necessary. No fictitious wait is created.

Transfer,borrow/release and real refusal producer events share the consumer's
original resultKey. HOT close keeps its separate close-operation reference while
facts name the original prepared request. Transfer copies its existing exact
EconomicResourceUse; current station/recipe is not used to reconstruct it.
No schema or persistence change.31focused checks PASS (stockreply5,graph11,
continuations10,stockrecovery5),main/pilot/test compile,packaged/isolatedruntimePASS.
Read-only adviser found no additional material contradiction in the mapped cut.
Native deployment/result must be read from e1-courier-result-* receipts; native
probe has no concurrent CPU profile, no gifts/jobs/HOT and stops on an exact
APPLIED→OBSERVED courier join or finite hang bound. E1 full first-blocker and
initial logistics/worker preparation remain open; this cut isn't full migration.

### Courier-result native evidence and observation boundary

80ba deployed via pack scripts,330recovered/0failed/bodyConflicts0; compatible same
world/database,process985c60b7-25d2-45e0-81d0-8782d2cc1199,installedSHA256
0da0600823e892cf9fad2f3a2b2909267ae53ae95ff80e57dde7f6450528b160.
Receipt e1-courier-result-deployment.json / deploy-verify.log.

First native60s capture43e3d1cc was COMPLETE3750events/no loss/errors/conflicts but
had no courier terminal event. This was NOT a product-failure proof: body samples
showed interpolated movement on actual timed routes, arrivals389591/388593 after
capture endpoint388467. The556-edge route genuinely extended beyond the window;
calling that a stall was premature. Retained observation-analysis.json identifies
the invalid scope and measured progress. Do not retry an unchanged window or call
this a missing stock response. Body arrival information needs graph projection so
that an ordinary travel wait is directly distinguishable from a technical stall.

A new current snapshot/preflight then found an active bakery courier close to
arrival. Second capture10dacfd7 COMPLETED on exact actual transfer-consumption join
(3snapshots,686events,containsSTART/END,no gaps/JFRloss/errors/evictions/conflicts).
Actual resident9-20 courier work108/generation110 took15wheat from warehouse for
EconomicResourceUse east-bakery order4772. Canonical COLD transfer1536 APPLIED
15:43:44.766092527Z,stockrevision22592; logistics observed SAME original request
key/sameactor/execution/generation15:43:44.791076507Z,24.984mslater. This result was
ready before a wait was necessary; no fictitious wait is inferred. This is TAKE,
not completed PLACE/delivery. The earlier preflight job106 isn't substituted into
this claim: the observation criterion was any exact courier handoff; actual
matched subject is explicitly108. No forced jobs/resources/HOT/CPUprofile,normal20TPS
retained. Proof e1-courier-result-handoff-live/finding.json and native events/summary.
Both captures closed; no task-owned observers remain.

Current index80ba1797176330,78608nodes/865994edges,7nonJava partial/0unusable. Serena
references confirm the same response observer is consumed by runtime/graph, not
a separate diagnostic readiness rule. Full E1 remains OPEN: initial courier/worker
preparation subscriptions, exact route handoff/whole delivery and automatic first
supported blocker/history. Station-order withdrawal trace is also not yet complete;
Prepare/Start/Review are observed but stock-driven withdrawal has its existing
untagged publication. Carry these as mapped work, not a new green completion claim.

## E1 initial preparation and movement cut inventory (source80ba)

Logistics preparation is per RequestKey(route+requester+ID+payload kind)+navigation
profile, then worker matching. Planning.future is the actual assigned future;
waiting gates nativeReady(key), waitingForWorker gates eligible-worker profiles,
and prepared offer gates canAdmit before current-state validation. Existing
future.whenComplete unconditionally signals even after cursor retirement. Native
subscriptions retain exact requested reads but initial graph lacks these cursor
waits (only last observation map). Production initial planning has the same future/
waiting native pattern; FollowingApproach already retains a typed Active record.
A helper must own only the technical wait/address/identity,not offers/workers/stock.
Domain selection, policy and failure/retry remain in these cursors. Calculation
identity must come from actual FrontierV3CalculationFuture before optional tracing;
input dependency must retain same attempt+exact requests. Retire invalidates callback
before cancelling/releasing inputs. Queued grant refusal isn't a calculation result.

Movement already has body-owned ActorBodyTravel(grant,BodyJourney,coldAuthority).
BodyJourney exposes order,departedAtTick,arrivalTick,pointAt,waypointCount. Snapshot
capture already reads each body projection once for revision/publication metadata;
project that same immutable state,not a new native read. Match travel execution to
waiting job; report current-journey target/arrival as a segment wake,not delivery or
work completion. This directly addresses the invalid60s probe recorded above.


## Initial preparation, body clocks and execution frontier — dc170d7 / 1aa4707 / 50c1b0e

Neutral FrontierV3PreparationContinuation owns only the actual assigned future's
OwnerCalculationDependency, the same attempt's exact OwnerNavigationDependency,
arm-before-callback and callback retirement. It has no queue, worker/stock policy
or canonical job. Logistics initial request/profile cursors use it; retired/replaced
attempts cannot schedule their replacement. Exceptional/cancelled futures are
explicit terminal faults, never NO_PATH. The poisoned full cursor is released;
a bounded minimal failure remains until request/profile replacement or owner
restart. Independent requests/profiles continue. Quantity/date changes deliberately
retain existing RequestKey and are not an automatic retry for an internal fault.

50c1b0e connects initial production-worker preparation to the same helper, preserving
its current supplied-station, authority/body, geometry and order-change reviews.
A fault releases the full cursor; the failure witness names the actual calculation
and its own participant/offered-order basis, not newer input received after it.
A changed participant/order or controller restart permits a clean new attempt.
No new queue or changed scheduler/budget. Existing periodic domain revalidation
remains: initial domain gates/admission refusal are not all typed yet.

Graph captures ALL retained logistics preparation cursors/faults/retry deadlines,
not merely last selected; production workers expose their own owner provider.
The graph projects the SAME immutable condition. Speculative nonblocking reads do
not park runnable work. No live readiness/native/route query runs during export.
A future only proves QUEUED_OR_COMPUTING (fixed initial CALCULATING wording),not
an actual running CPU slice. DelayTrace remains the queue/compute timing source.

Snapshot now retains the same already-read body publication. BODY_JOURNEY reports
actual execution/grant, segment clock, projected pose and native/COLD authority;
paused geographic clock is explicit. Only exact execution receives the journey
edge. Segment deadline is not final delivery or HOT contact. No journey alone
proves neither arrival nor lack of movement. Native preflight showed an old
courier-generation wait while that body was under a newer meal generation;
joining by resident alone would have falsely attributed movement to the courier.

executionFrontier is a pure per-retained-wait reducer, not catalogue traversal or
another readiness manager. READY_FOR_REVIEW,WAITING_SUPPORTED,FAILED,UNKNOWN;
shared stock/native response interpreters and OwnerVersionDependency comparisons.
Any proven ready OR trigger wins,missing alternative evidence remains visible;
missing reads/receipts are UNKNOWN,not searching/unreachable. Queued review is not
applied effect. Preparation failure is distinct from route refusal. Exact result
observations are not overwritten by later generic calculation references.
Scope FIRST_RETAINED_EXECUTION_DEPENDENCY_NOT_FULL_BUSINESS_ROOT is explicit.
Domain gates without a common wait remain marked,not inferred as migrated.

32 focused checks passed (preparation2,logistics demand17,graph13); main/pilot/test
compile and packaged/isolated runtime checks passed. dc170d7 and 1aa4707 deployed
same world+DB without resources/jobs/HOT. 1aa native frontier finding under
build/economy-causality-migration/e1-frontier-live: five settlement9 courier waits
had EXACT matching COLD segment clocks185–638ticks in the future,not stalled
searches; settlement1 another554ticks. Actual frontier exposes responsible producer,
wait identity/age,clock/result/source and missing data. E1-worker deployment50c1b0e
is the next native verification. Full E1 still requires connected whole delivery/
output,FollowingApproach exceptional/cancel handling,station withdrawal history
and remaining admission/wake edges. E2–E5 recurrence/balance remain unproved.


### Native verification interruption and first-plan visibility — 2be25b5 / e316029

50c deployed/recovered330 residents,then production allocation's first portfolio
future failed with UnsatisfiedLinkError mainJNI.new_Domain__SWIG_1. Exact source:
CpSatProductionPlanning.Native called existing adapted OR-Tools9.15 Loader,which
silently returned after every load/extraction strategy failed. Its class-init guard
therefore falsely succeeded;later Domain JNI erased the PRIMARY load cause.
2be makes exhausted strategies throw with original suppressed causes;regression
repeats a failed extraction and verifies cause preservation;real packaged union
CP-SAT solve still passes. This fixes hidden failure/false readiness,NOT proof of
the lost original environment cause. e1-worker-native-failure/failed-runtime.log.
Selected joint restore stop-1797144488-2375b021 PASS2.819s rolled~431k→~2917;
new interval. Existing archive/source compatibility preserved;no supplied jobs/food.

During the next diagnostic Main incorrectly used service MainPID for jcmd. Launcher
execs run.sh whose MainPID is a shell;attach sent SIGQUIT to it and systemd stopped
the JVM. This was AGENT DIAGNOSTIC ERROR,not recurrence of the OR-Tools fault.
Exact clean owner stop succeeded;restarted same2be artifact/current pair,not archive
rollback. User informed plainly. Reuse tools/performance/capture-simulation-delay.py
PID selection(cgroup+exe==java+exact cwd);never attach to MainPID blindly. No standing
rule missing here;existing exact-JVM requirement already applied. Further native
mapping check used read-only /proc/PID/maps,no attach. Exact JVM1140375 mapped the
packaged libjniortools.so and libortools.so.9;library mapping alone is not proof of
all calls or original failure's cause. Process53080115...,330/0failed,tick5763,
initialized3/no conflicts. No active observer/trace. Restart receipt and maps under
e1-native-loader-restart/;fresh graph e1-worker-live/after-native-load.json.

E316 fixes a source-proven initial-visibility gap: economicPreparations was called
only inside stock.allocations.plan.ifPresent,so first pending economic calculation
was hidden before its first successful stock admission. Capture still belongs to
the economic owner;graph now projects it independently from accepted stock plan.
Regression covers absent admitted stock plan with a real published preparation.
These legacy economic preparation fields remain labelled LAST_PUBLISHED_PREPARATION_STATUS,
not falsely claimed as migrated typed execution waits. Initial native graph had no
active bakery orders,so no full supply/output test was attempted on invalid setup.

Additional mapped E1 fault isolation: OwnedProductionAllocation.adoptCompleted
portfolio.future.join(line235 at2be) can escape into resident-native/economy and
terminate the whole world host. Completing the fault contract must isolate/report
a failed owner's preparation without treating it as infeasibility or erasing a
still accepted programme,while preserving fatal JVM errors. Native loader visibility
alone does not migrate this boundary. Do not claim first E1 slice/balance complete.


E316 deployed clean via pack scripts;receipt e1-first-plan-deployment.json,
installedSHA256baee1ff6693d9a85640790f5c4a2ce2699dd0f71787252738c2590489dd05a63,
processed5ab596-c40e-4538-b74b-8964480f3855,330/0failed/no body conflicts. Fresh
native e1-first-plan-live/finding.json at10566 includes DOMESTIC(visits5,queries1/
completed0,release-refinement),LOCAL_RENEWAL(queued,visits0),PORTFOLIO(visits16,
queries4/completed3,material-bound),plus actual woodshop delivery preparation.
This is positive current publication/visibility evidence,NOT full bakery execution
or food balance. Owner statuses/progress are kept as observations with their own
captured ticks,not upgraded to execution-owned typed continuation readiness.
Codebase e316 content current1797179747,7nonJava partial/0unusable;all task tool
sessions complete,no active trace/client/observer. Source and pack tracked clean;
preexisting pack.f0v-baseline preserved. Six private source commits since80ba,no push.


### Economic preparation and exact-plan results — eccf98506

The neutral preparation continuation now reads the retained exact future as a
Completed/Failed outcome. Completion/ExecutionException wrappers preserve the
actual cause; cancellation/runtime/Linkage failures are explicit bounded faults,
not infeasibility/NO_PATH. VirtualMachineError/ThreadDeath still propagate. A
failed calculation retires only its own cursor; accepted programme/advice and
other owners continue. Stable original scope and shared accepted-choice generation
survive local→ordinary promotion. Unchanged generation does not spin retries;
Linkage faults require restart. Prefix publication before subscription is replayed.

Plan delivery retains its exact immutable command/witness. Lost/failed Plan replies
reconcile with actual owner publication/Read. Only the same full plan confirms it;
an older Read replays the same command, newer plan supersedes, same sequence with
different payload conflicts. Read.accepted is not Plan acceptance. A failed Read
waits for a new actual publication, including same-revision owner recovery; view
identity is retained rather than a fabricated wrapper. Prepared advice survives
uncertain delivery; stock admission remains separate. Graph projects these SAME
typed preparation/delivery records and result keys instead of the former status
maps. No second workflow, inventory, polling scheduler or graph business authority.
41 focused checks plus changed recovery/helper checks, compile and package passed.
Deployment receipt e1-calculation-failure-deployment.json binds source/tree/checksum.
Native e1-calculation-failure-live shows accepted programme generations3/6 and
continuing plan admission in homes9/1,not a whole delivery/output proof. No bakery
party existed: grain had not yet been harvested. Home9 had313GROWING/71ABSENT wheat
cells,3active field jobs; declared3000tick stage ×7stages ×climate1–3periods means
21k–63k ticks after planting. Zero harvest at an arbitrary tick is not a growth bug.
No food/resources/jobs supplied. Current native interval ended in following crash.

### Shared exact-inventory capacity — 014d36ca2

Native22:16:24local process507f7797 stopped at ContainerColdLease.Claim21 from
EquipmentTransactions.receiverAvailable158/logistics.reviewJob642. Failed log:
build/economy-causality-migration/e1-container-snapshot-failure/failed-runtime.log.
Reachable source contradiction: captureExact counted only recovered container
owners, while currentExact also counted accepted manufactured outputs awaiting
registration. Claim requires identical occupied slots, so a normal birth can throw
out of the global native turn. This is independent of terrain/route cost.

ColdStorageCapacity now captures one Snapshot(capacity,exact) from the SAME full
image, including accepted births from the same resource publication. Courier
advice/preparation and field/forestry/mining handoffs all consume that snapshot;
fungible capacity derives its occupied slots by the same path. Each manufacture ID
uses one captured current exact state; recovered current custody/retirement wins
over historical birth even if recovery changed the container index during reading.
Missing/failed owners and source fences retain their prior policy; conflicting
slots/payloads are not converted to free capacity. No resource/custody mutation in
capture. Two meaningful regressions cover birth before registration and recovered
birth moved to another occupied port; five receiver checks and24continuation/
assessment/graph checks PASS. One attempted extra fungible check required Minecraft
registry bootstrap and was removed: the shared construction is statically covered,
not worth a new game bootstrap just to assert the same occupied set.
Packaging passed; 014d deployment/recovery verified330 residents/0failed/no body conflicts.
Receipt e1-container-snapshot-deployment.json,installedSHA256d18db463...,process
c2fcd936-a06c-4d8c-9472-72436c4e7168,initialtick2930. No clean owner stop from this crash,
so recovery must restore the selected joint pair, not reuse the crashed live save.
E1 root-to-output/recurrence acceptance remains OPEN.


### Following approach and committed withdrawal — e7dca0b9f / 8b4860fd1

FollowingApproach now uses the SAME neutral continuation for assigned future,
exact native-input wait, early completion and retirement. Its unchecked future.join
is removed. Failed/cancelled preparation retains the exact attempt, releases its
native reads and exposes a bounded fault,not unreachable receiver. Unchanged
request+geometry does not resubmit a poisoned calculation; linkage needs restart.
Changed request/profile/execution resets it; meaningful geometry change can retry
other faults. Optional lookahead remains background and cannot overwrite current
movement's continuation. Await predicates retain the exact registration identity,
so a replacement cannot satisfy its predecessor. No new dispatcher or business
owner. Graph snapshots actual following cursor/fault records by SAME execution
and result key,without running readiness functions. Plant stage histogram and last
biological tick are direct immutable owner facts,not a maturity forecast.
34 focused checks PASS(preparation3/graph14/logistics-demand17),package/isolated
runtime PASS. One regression joins a real failed preparation's contract to graph
without treating it as NO_PATH or consuming it. This isn't native fault injection.

StockChanged station-order withdrawal previously persisted/published without trace.
The SAME actual transition now emits WITHDRAWN only in thenRun after commit,with
old order/output/sequence plus observed stock/plan revision. Stock publication has
no game timestamp:tick-1 is explicitly unknown,normal wall time retained. Optional
observation errors cannot block publish/resume; disabled tracing changes no game
state. Existing ActivityTrace checks PASS;not a separate business state machine.
These coherent changes deployed8b4860fd1 via compatible CURRENT save/restart,
no rollback:process0253c565-4342-461b-b8d7-393a1e4f81f1,recovered330/0failed/no
conflicts,tick59438.Receipt e1-following-withdrawal-deployment.json,sha2565df270a4...

Current014d native functional observation uses supported tick rate100,no resources/
assignments/crop maturity/routes supplied,noHOT or player. At53125,grain0/5fieldjobs,
choicegen24 and no observed preparation faults in home9. Earlier comparison had
0fieldjobs temporarily when sowing finished;later sowing resumed after area change.
These statuses alone do not prove a stall or a completed biological cycle. Observer
build/economy-causality-migration/observe-e1-harvest-to-bread.py handle90161 restores20
infinally;bound720wallsecs is a finite interval,not proof the longest63k growth from
late planting elapsed. Reuse achieved state across next compatible deployment and
inspect actual stage histogram before extending the observation. E1 remains OPEN.


### First correlated native harvest/supply/output — 8b4860fd1

Proof build/economy-causality-migration/e1-supply-output-live/joined-proof.json;
raw capture8cec5423-815e-4b2c-9410-5c20c2f714b5,30130events,START/END present,no missing
sequences/truncation/duplicate/conflicting effects. producerErrors1,completeCapture
FALSE: positive correlated events remain evidence,not complete-session acceptance.
Native graph showed wheat maxstage5 atplantTick57000,then6 at63000 and mature at72000;
first actual output accrual at~73026. No resources/food/jobs/maturity/routes supplied.
Supported100TPS functional mode,restored20; no wall-clock performance claim.

Exact order lot:station-station-structure-9-workshop-bakery-1 ADMITTED under stock
plan344(rev1090,stockAdmitsOrdertrue),graph pinned74034. Source accruals12532/13081/
13286 created/increased TWO crop lots later consumed by recipe. Fuel spruce_log1
PLACE25753/stockRESOURCE_TRANSFER114,revision1207;wheat3PLACE27566/operation117,
revision1225,both carry SAME economicUse.step(output/order). Consumers resource-result
OBSERVED25754 and27569 name SAME resultKey/actor/execution/generation as the applied
transfers. Station operation STARTED29162 at81208,then canonical STATION_RECIPE/APPLIED
30012 at81506 consumed exact1+2wheat from those crop lots and created1bread with SAME
output key. Station effect result34 has RESULT_READY/ARMED/REVIEWING with same key;
ready-before-arm is allowed. Different current-plan sequence at later capture is
not a witness for original344's choices. Full chain retained under normal replans.
This establishes one positive COLD batch,not HOT,meals,recurrence or regional balance.
Actual graph also captured QUEUED_OR_COMPUTING following preparations for admitted
couriers9-15gen29 and9-8gen10 with exact execution/calculation identities. Adviser
found no new lost-wake: ordinary review still revisits meaningful changed geometry;
pending receiving releases Borrow,so failed preparation does not monopolize stock.
Unchanged input fault remains diagnosed,not promised automatic healing.

### Trace producer failure provenance — cdf1154f6

The old recorder incremented errors and discarded oversize/serialization failures
without component/reference. The original native producerErrors1 cannot now be
attributed retrospectively;no SAMPLE_FAILED event was recorded. cdf emits bounded
PRODUCER_ERROR(component,phase,reference,factChars,cause) through SAME JFR buffer;
no recursion into failed payload,no canonical callbacks/state,new sidecar or changed
retention. Failure of error observation still cannot escape to gameplay. Existing
negative trace test now distinguishes oversize and serialization error and verifies
a sound sibling event afterward;ActivityTrace suite and package/isolated runtimePASS.
Current cdf compatible deployment handle40380 running,no world reset. This adds
attribution,not proof that the unidentified original producer is fixed.

### Demand producer continuation — 5b9e626bf

OwnedLogistics.adoptDemands now retains the real captured DemandBasis and shared
calculation continuation before any request exists. Failure retains prior accepted
demands/fuel/buffers/jobs;changed meaningful basis authorizes retry,no clock spin.
Graph projects the same preparation. PUBLISHED and each produced REQUEST share
actual resultKey and allocation sequence. Native ordinary20TPS proof
e1-demand-preparation-live/finding.json:2published keys,3requestrows,0unmatched,
0producererrors,completeCapturetrue,START/END/no gaps. No setup/gifts/forcedwork.

### Station decision and continuation — 573e41241

Connected map:station-readiness-cut-20261213.md. Same reducer now returns Changed
and typed Gate;PersistentProductionStation sends actual reviewed gate bound to
committed station/observed stock revisions. Adapter uses this gate,not heuristic
STATION_CLOCK_OR_INPUT from a possibly newer machine. Overtaken/non-review reply
requests current review. Full OUTPUT and confirmed missing input/attendance await
publication;real work/presence/nativecontact clocks stay explicit. Exact repair
subscribes before capture and removes old exact callback;stock unchanged does not
hide maintenance progress. Missing exact owner retains honest recovery discovery.
Completed work does not renew attendance or persist paused-clock polling.
OUTPUT_CREATION remains actual adapter-owned future/OutputCreated,not fake stock
publication wait. Detailed future/admission migration remains a subsequent slice.

Native ordinary20TPS/no setup proof e1-station-gate-live/finding.json,
capture7bfadbf6-edb1-455a-9e8f-7bac351bcfe4:STATION_OUTPUT_DISPATCH from actual reducer
and same retained continuation graph,0producererrors/completeCapturetrue/no gaps.
Actual cause was smelter output;bakery orders had no operation and awaited active
courier supply. Not HOT,exact repair native acceptance,regional service or latency
proof. Broad stock publication wakes still cause conservative revalidation(574
trace transitions over400ticks);not a lost-work claim or claim of polling removal
from every owner.59focused checks PASS(station31/architecture10/continuation3/graph15),
package/isolatedruntime PASS. Compatible joint deployment retained current world
and DB,all330recovered,no body conflicts. Ledger owns current identity.

Full E1 boundary progression is under narrow review against its actual exit.
Pre-start worker/admission/native contact and business-root blocker traversal must
remain explicit work;E2–E5 recurrence and sustainable regional balance are OPEN.
