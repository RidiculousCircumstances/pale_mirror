# E2 farmer admission preparation — mapped at0b1216980

Scope: choosing a NEW farmer/tool/site. Separate from the delivered independently
ready next-cell choices. No normal throughput bottleneck is established here.
Retained trace gives admission intervals24–258ticks,not workerCPU attribution.

## Actual flow and failure

FrontierV3OwnedFieldWork.advance (510–568) runs before existing-worker reviews.
Finite Preparation captures current field/economy/stock, household, people/body/
vacancy, equipment/source availability, crop demand and tick. It filters ordinary
work readiness + vacant unsuspended authority + permission, groups actual tools by
pickup contact and crop, then PedestrianRouteCandidates advances across bounded
candidates. Existing NativeNavigation captureStep owns actual route read identity.
No worker/tool is claimed during preparation. Actual CultivationWorkReview accepts
only the exact current authority generation, actual toolrevision/custody/reservation,
permission, admitted field and available work. Submission discards consumed advice;
owner ReviewWorks performs admission. Existing jobs still settle cargo/tools outside
WORK. No changes to physical authority or resource ownership are needed.

Home retains raw planningfuture, Preparation cursor and waitingboolean.
Completed planningfuture.join is unchecked BEFORE existing-worker reviews. A worker
fault/cancel can therefore throw out of the owner adapter and prevent unrelated
current jobs reaching this pass. This is a source-reachable failure,not a measured
current normal stall. PLANNING preserves algorithmcursor but waits/readycallback
have no common result identity/retirement/fault projection. Successful result is
retained until that actor can actually be submitted; do not clear it merely because
another current worker gets the fair turn first. Source inspection does NOT prove
that every stale successful offer sticks forever: a submitted refusal also consumes
it. Don't invent that as a separate observed bug.

## Integration

Reuse actual CalculationFuture + PreparationContinuation. Bind before callback,
read explicit failure without aborting current jobs; keep completed ready offer
until consumed, consume exact attempt when awaiting captured routeinputs, and use
common awaitInputs registration instead of waitingboolean. Retirement on calendar
close/shutdown removes native wait and callback BEFORE cancelling the unused future.
No second task queue/workflow/store or new canonical grant.

Failed attempt retains exact error/condition and retry basis of its captured owner
publications (field/economy/stock/household, resident authority/body and equipment),
plus captured geometry input. Retry only when those real inputs change or a new
WORK window starts; LinkageError needs runtime restart. These versions are retry
facts ONLY,not an exact-global-revision acceptance barrier on independent successful
work. Added/removed pool members must be compared,not only old map values. Actual
successful admission still uses existing per-resource checks.

Expose retained failure/result/navigation wait directly through CultivationHandle
and immutable graph snapshot. Domain-neutral calculation/navigation dependencies
already supported; parent readiness is not farmer admission. Trace actual condition
key and current stage; graph never reruns filtering/routes/Drools.

Checks: existing common continuation fault/early/retirement checks apply. Add only
boundary-specific failure-isolation/ready-offer-retention and graph provenance if
not already observed by an existing fixture. No native fault injection campaign;
ordinary resumed field work confirms integration,not regional food sufficiency.


## Implemented / delivered64c302af0

Field Home reuses shared PreparationContinuation and exact assigned command for
worker-admission slices. Parentfuture/routeinput ready wakes addressed owner;
successful offer remains retained until its actor is submitted. Failure retains
actual condition/error/retry publications and returns to current-job review.
New/removed pool members count as changed inputs. Ordinary fault can be retried
after a new WORK window; runtimeRestartRequired fence survives calendar retirement.
Shutdown retires native callback beforecancel; recovery recomputes pure advice.
Failure retry basis is not an exact-global-revision acceptance requirement.

CultivationHandle and snapshot expose actual worker-admission preparation alongside
independent cell parts. Graph uses common typed calculation/navigation wait and
explicit failure. Existing field-selection algorithm trace remains; its legacy
`selection` alias has not yet been replaced by exact calculation keys in history.
Current graph has the exact retained result identity. No throughput claim.

Adviser caught command-less prepareOwnerSlices incompatibility with navigation
result identity and calendar removal of Linkage fence. Both corrected precommit.
Focused26PASS before finalreview;final19sharedpreparation/graph checksPASS after
corrections (graphfixture extended rather than another parallelharness). Package
andisolatedruntimePASS. Current commit64c302af0;normalcompatible native save/restart,
330recovered/0failed,no bodyconflicts. Evidence e2-field-admission-deployment.json,
verifylog andafter-status.

Native capture6e197854-41d0-460d-a5e0-a844f3c8a02c atordinary20TPS after100TPSpreparation
toWORK48000:593events/complete/noerrors/gaps. Three new ADMITTING jobs resident11-7,
11-1,11-15 at48112/48195/48382 andtwoactualtill effects. Beforegraph capturesactual
FIELD_WORKER_PREPARATION RESULT_READY commoncondition;aftergraph captures a cell
PART_READY. e2-field-admission-live/finding.json. No injectedfault/nativefault-path
proof,HOT,ratecomparison or sustainablefoodbalance claim. Allcapture/tools terminal.
