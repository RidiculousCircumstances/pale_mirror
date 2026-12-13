# E2 field selection continuation cut — mapped at4b50873de, not implemented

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
