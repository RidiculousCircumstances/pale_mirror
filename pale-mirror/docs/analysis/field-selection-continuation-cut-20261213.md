# E2 field selection continuation cut — 0b1216980 delivered / positive native adoption

Outcome: the actual selection of a worker's next cell and its explanation share
one real preparation/result lifecycle. Keep independent workers advancing as each
choice is available; a slow sibling must not become a cohort completion barrier.
Previous native trace already measures median2.477ms choices; this is migration
and fault/causality consistency,not a claim of current normal selection stalls.

## Current producer / consumer / state

N=neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3 (module prefix
pale-mirror-neoforge). FrontierV3OwnedFieldWork.prepareSelections captures immutable
finite cohort of SELECT_CELL jobs (and one ACKNOWLEDGE lookahead), each with cycle,
origin, actual crop demand/admission, occupied/rejected cells and tool capacity.
It builds FrontierV3FieldSelections on assigned-action sliced executor, using shared
serial Sessions/Drools and per-cohort tentative target exclusions. Callback emits
Choice as soon as each worker finishes; computedSelections is an existing bounded-
by-cohort concurrent result queue. Main adoptSelections drains results and wakes
specific actors before the cohortfuture finishes. The final future means batch
retirement/completion,not readiness of every individual actor's next choice.

Home currently retains raw selectingfuture/selectingActors, selectionJobs,
selectionCohorts/maps and results. adoptSelections invokes completedfuture.join()
unchecked: cancellation/calculationfault escapes rather than becoming an explicit
preparation outcome. Home.currentReady is addressed delivery. Main adoption validates
selectionApplies(expectedJob,currentJob), Choice.rejection(actualcycle/origin/harvest
scope/occupied),then actual CultivationWorkReview independently proves authority,
tool backing, legalcell/generation before committing TO_CELL. ACKNOWLEDGE lookahead
may continue into SAMEexecution SELECT_CELL. Choices are advice,not reservations.
LocalRenewal can bypass a distant selection while already at admitted seedbed.

No throwing/repeated lost-result failure was observed in normaltrace; this is a
reachable error-path and unlinked execution-dependency boundary. Do not claim
normal fieldproduction solved merely by catching its futureexception.

## Proposed integration / questions to resolve before code

Reuse FrontierV3PreparationContinuation(actual FrontierV3CalculationFuture identity,
arm-before-immediate callback, explicit completed/failed/cancelled and retirement).
Do NOT wait for batchfuture.done to adopt already-computed valid childchoices.
A computed child must retain its parent calculation/result identity plus immutable
expectedjob/execution and cohort token. Late result after retirement/newcohort cannot
overwrite newer advice. Trace computation readiness/adoption with same bound key;
graph uses actual retained condition and ready child evidence,not field rules anew.

One batch computation has several separately ready outputs. Parentfuture completion
is not equivalent to child readiness: either reuse an existing partial-result
contract if present or add a small neutral keyed part dependency around SAME parent
calculation,with domain-supplied part identity. No new scheduler,workflow engine,
canonical jobstore or actor-owned resultcache. The current queue/maps are transport
advice and remain bounded by finite cohort,cleared on retirement/close.

Failure: retain valid already-computed/adopted advice; expose exact failed attempt
and cause,not NO_PATH. Unfinished children need explicit failure or a retry after
meaningful captured inputs changed. No unchanged-input spin;LinkageError requires
controller restart as existing preparationhelper. Common fatalVM errors propagate.
Define meaningful selection basis from already-captured inputs,not a full world
revision/stock tick that invalidates independent progress. It must include tool/
admission/field/occupation/departure facts actually used by this algorithm.

Interruption: retirement unregisters exact callback/wake,discards unadmitted stale
parts,but does not remove the actor's cargo/tool/job. Recovery recomputes disposable
advice from canonical jobs;producer identity is process-local,never persisted as
business authority. releaseNativeSources closes Sessions;no old callback startsnew
work after that lifecycle ends.

Meaningful checks: first childready while siblingstillrunning,readybeforearm,
partialsuccess followed bybatchfailure,stale/duplicate output afterretirement,
ACK→SELECTvalidcontinuation versus differentexecution,shutdown/recovery retirement.
Use existing field/preparation fixtures;no game run to induce an arbitraryworkerfault.
Graph partial/unknown/failure labels must agree with actual execution,not imply that
a wholebatchcompleted or that an absent worker is technicallystuck.


## Implemented cut / verification 2026-12-13 21:00UTC

Home now retains one actual admitted FrontierV3FieldSelectionAttempt and bounded
per-actor Part advice/failure instead of raw future/cohort/result maps. Child
OwnerCalculationPartDependency wraps the actual shared CalculationFuture identity;
CALCULATION_PART is separate from parent completion. Common PreparationContinuation
owns terminal outcome/callback retirement. Children may arrive before binding and
are adopted progressively while siblings compute. Missing terminal outputs are
explicit, never NO_PATH. Previously accepted advice survives sibling failure.
Canonical jobs/tools/cells/resources and domain admission remain with their owners.

Publication, drain and retirement share a small bounded critical section because
cancel(false) does not fence a running worker. Terminal missing uses delivered
children, not a pre-enqueue published flag. VM-fatal errors still propagate.
Shared adviser found that cancellation race and the late-empty-advice input edge;
both corrected. Successful adoption/consumption checks the captured capacity
invalidation revision plus existing job/cell/origin/scope guards; a discarded
obsolete answer returns its worker to ready. Failure retries only after actual
captured job/cycle/origin/capacity changes; LinkageError requires runtime restart.
Shutdown retires attempt before closing shared Sessions; queued callbacks cannot
republish another execution's advice. No save schema change: preparation is ephemeral.

CultivationHandle exposes immutable selection observations to graph snapshot.
Graph shows actual child readiness/failure AND the distinct parent's actual future
phase. Same child key joins PART_READY and CHOICE_USED. No graph queries routes,
world or Drools and no diagnostic write changes gameplay. Pending computed child
is visible before native drain; consumed advice does not remain a phantom wait.

Focused final check e2-field-selection-tests-final.log PASS:4 attempt cases,
3 existing chooser cases,3 shared preparation cases,16 graph cases =26. Includes
pre-bind result, partial success + later/earlier sibling failure, duplicate/retired
result, cancellation/concurrent publication, missing output, changed inputs and
parent-failed/child-ready graph distinction. Initial compile missed one old
adoptCompleted caller signature; fixed. These are component/fault/causality checks,
not new native production throughput or sustainable balance evidence. Package,
deployment and actual native adoption remain next, not implied by passing checks.


## Delivery / native adoption

0b1216980d5338fce66f0aa5167e231b970fa1c4,treebc714619b3d79bb85f0675f8cd9991878a31f30d,
package+isolatedruntime PASS. Installed sha256
fb5d7a68e3cbcf08b6e307b23cf031bd2e5099796fa1ace9deefba19f3a2f771;
process58c0802d-a53d-4dfb-8d36-a5aa9469f2f5,330recovered/0failed/no bodyconflicts.
Same jointworld/DB at clean18243,no grants/reset. First launch was rejected by
checkpoint identity gate before JVM because standalone capture had blocked the
ordinary after-stop marker under its lock; normal compatible clean resume passed.
Operational ordering clarified; no pack code or game state fabricated.

Native e2-field-selection-live capture82d7ec85-873b-4f0e-8c30-34062194fba0:
ordinary20TPS,24085–248xx,750events,START/END/no gaps/errors/data loss,complete.
NextWORK reached with100TPS then restored20 beforecapture.5 PART_READY,4 CHOICE_USED
join exactsamechild keys/execution/generation;ready→used0/1/5ticks (not workerCPU
latency);3till4sow. Fifthchoice is interval-censored,not established loss. No ripe
harvest at this early world stage. This proves actual adoption/recovery of
disposable advice,not nativefault injection,HOT,throughput comparison or foodbalance.
Evidence e2-field-selection-live/finding.json and exactdeploymentreceipt/logs.

Next mapped boundary: initial farmer admission remains a raw future withunchecked
join BEFORE current worker reviews. This is separate from selecting the next
cell; inspect failure/retirement/stale offer and reuse common preparation helper.
Normal selection evidence does not establish this as the underproduction cause.
