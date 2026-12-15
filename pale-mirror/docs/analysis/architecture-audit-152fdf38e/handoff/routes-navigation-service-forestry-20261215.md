# ROUTE-01, ROUTE-02, NAV-02, SERVICE-01, FOR-01

15 December 2026. Source base a076c809a; implementation commits c70d41279 and
fb7229f0c, with unavailable-receiver coverage5564717e0. Original audit matrix152fdf38e is unchanged.

## Decisions and active paths

| Card / findings | Consolidation | Preserved obligations |
|---|---|---|
| ROUTE-01 / D030 | PhysicalDelta.isKnownRouteLoss replaces model/process copies | Exact loss kind, typed network owner, surface/foundation. Single and atomic observations use the same classification. |
| ROUTE-02 / D038 | Package RouteMaterialSource.matches replaces construction/maintenance copies | Exact stack identity/count; zero means absent; positive requires shared container with ACTIVE surface. |
| NAV-02 / S3516,H01 | One private damaged predicate for scan and DamagedTree | Shortcut covered/affected test, directed canTraverse(exit,entrance), both complete scans, work increment, refused handling, budget and continuation cursors. |
| SERVICE-01 / D060,D061 | Existing DecontaminationPolicy owns pendingTask and nearby | Lowest eligible task ID, exact kind/status, squared horizontal distance with inclusive radius. |
| FOR-01 / H05 | Package ForestryRanking holds unchanged sourceUsable/rankTrees; two real callers; direct test without reflection | HOT/COLD/loading gates, demand, tool capacity, available receivers, ceilDiv travel cost and TreeId tie break. |

Route observation first validates/records physical facts and invalidates prior
navigation images, then changes affected topology. The process emits the same
reconsiderations and wakeups after that transition. No mutation moved into the
shared classification. Unknown/missing/foreign target evidence cannot acquire
network-loss authority.

Route material matching is only the pre-load branch of recovery. Once exact COLD
cargo exists, later legitimate source changes remain historical. Confirmed
consumption still closes the operation without recreating cargo. Construction
and maintenance keep their own effect, debit, receipt and replanning protocols.
Any slot of the shared container remains acceptable when it holds the exact
source identity; neither old method checked a separately expected slot number.

SERVICE-01 intentionally uses the existing domain policy rather than adding a
process helper. min(ID) replaces sorted(ID).findFirst() on unique task IDs. No
process-to-process dependency, cache or copied state is introduced. Planning,
work admission, events and physical effects remain separate.

Forestry ranking is an independently computable candidate policy used both for
initial admission and retained-job continuation. It takes the same immutable
inputs, introduces no cache or state copy, and leaves timberNeeded, route
preparation, scheduling and limits in the owning adapter. Missing available
receivers retain the prior outward-distance fallback, not a new rejection.

## Verification and limitations

New checks exercise both route layers; foreign network/target kind/part, missing
target and unknown loss; exact/missing/wrong-count/wrong-container/inactive source;
valid source in different slots; no/two pending tasks in reversed insertion order;
active-task exclusion and radius-1/radius/radius+1; forestry equal-cost TreeId
ordering, absent demand and HOT/COLD/loading predecessor gates.
Existing continuation, invalidation, contact and owner-recovery tests are reused.

Read-only independent reviewer /root/eco_independent_review found no semantic
change or unnecessary mechanism in the production diff. No approval gate or
new game experiment follows from that review.

Initial route series33 tests had16 failures, including a new fixture that omitted
its second container surface. That fixture is corrected. Initial connected
series54 frontier tests had12 failures, and12 forestry tests passed. Native cargo
is unavailable; the accidental buildNativeNavigation attempt removed its output,
so later staging briefly lacked the kernel. The known deployed release kernel
was restored to the expected ignored build path before final comparisons.
SHA256 c3b8d3d1bde78133bdd7d05a80cd06c626f82ecaaa004df302b4157205995928,
582016 bytes, matches the retained release-build output exactly. Native sources
are unchanged. This is reuse of verified native output, not a fresh Rust build.

To distinguish regressions, the same frontier suite is run against the seven
original active consumer implementations from a076c809a, then against the current
implementations, using that identical kernel. New shared APIs/direct tests remain
present in both runs to avoid changing the test set. This is an active-path
comparison, not a pristine historical-checkout acceptance claim.
Ignored build/architecture-audit/local-series-{baseline,current}.log and XML/JSON
outcomes retain the result; the comparison lists any changed failure verdict.

## Final source comparison

Both runs execute75 frontier cases:48 PASS,27 FAIL, identical case names and
failure messages. local-series-comparison.json is empty. All new checks pass.
Breakdown of remaining failures:15 route cases,11 service-work cases,1 regional
invalidation case. There are23 NoSuchElementException fixtures,2 fairness-fixture
admission failures, and2 assertion mismatches. The last two remain active test
debt rather than being labelled obsolete or deleted:

- SettlementServiceWorkProcessTest.cooperativeWarehouseAdmissionDefersAndReplaysItsSelectedRoutesWithoutReranking
  expects1 pending event, observes2.
- PedestrianRegionalInvalidationTest.remoteChangesReuseFoundResultAndComponentsWithoutAnotherSurveyButChangedRouteDoesNot
  fails the assertion that using an existing region costs less than rebuilding it.

These failures predate this consolidation and are not hidden by changing
expectations. They still limit full project acceptance. Detailed XML and JSON
snapshots retain exact names, stack traces and messages. Source paths are restored
to the committed versions after the comparison.

Production Java diff for this series:109 added/101 deleted, net+8 lines. Tests:
113 added/6 deleted, net+107. Two package-private types added, no files or classes
removed. The benefit is removal of duplicated rules and reflection, not a claimed
line-count or measured performance reduction. No architecture/API migration,
new mutable owner, timer, queue or storage schema was introduced.

## Package and delivery

local-series-package.log PASS, all12 selected forestry checks pass including the
unavailable receiving store. jar/verifyPackagedJar PASS. Both new package classes
are present, packaged native kernel has the exact retained checksum above.
Preflight and183-file pack index verification PASS. Pack-owned publication/install
scripts used; Visuals unchanged. No source/config SSH, push or pack-code changes.

Normal save confirmed all dimensions at16:10:31 local time. Compatible resume from
SHA2565b3911aafd... with the same world/database, without rollback.
local-series-deployment-verify.log PASS, notBefore1797333055.
Installed SHA256 `07587e629e295207f1af6988c6469690607c9c5c61a2d50316cfc13a562299b1`.
Service far-frontier-v3-live.service, MainPID734422, Java734447, process
b6c179c3-fd70-4132-9072-d212496882f4. Runtime /home/rd/far-frontier-server;
world natural-causal-handoff-seed140-20261214;
DB pm_main_causal_handoff_20261214; worldInstance3b6f6706-4880-47a0-be14-44ab30f5b3d1.
Fresh status REGISTERED at167344:330 residents recovered, failed0/conflicted0;
12 security owners recovered, failed0. local-series-runtime-status.json retains
actual status. Normal20ticks/s,20GiB cgroup. No task client or game experiment.

Source and pack tracked clean, existing pack .f0v-baseline untracked preserved.
Governance unrelated protocol/material-flow WIP and original untracked audit
artifacts preserved. Prior general guardrail failures remain as recorded in
rec-host report. No full-suite/product-acceptance claim.

These five cards are processed. New TEST-05 tracks the30 baseline failures found
in selected slices, including the3 earlier recovery/worksite cases. Start its
triage with the two substantive assertion mismatches; do not presume all failures
are obsolete fixtures. Other original audit cards, reinventory and final metrics
remain open.
