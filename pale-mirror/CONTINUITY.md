# Pale Mirror continuity

Implementation: /home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror

## Completed bakery publication slice — 2026-12-10 12:42 UTC

User approved remaining bakery technical idle stages across all settlements:
allocation→delivery→staffing→work→output→next batch. Wheat yields/field area and
balance excluded. No new goal/push; broader viable regional economy/trade goal
remains paused and unproved. Main implements; only authorized read-only adviser
`/root/db_retention_review` is idle. Canonical rules/protocol/Serena manual and
release/server skills read. Source detached HEAD intentional.

## Implemented and delivered

Clean source `cc1367c1a82d0c13410b3fdcbe318364103e401b`, following ccc7fe0d5
and73077ac56. All three fix common production-station boundaries, not town policy:

- Resource owner can authorize an exact physically backed successor before the
  station acknowledges Prepare. nextAttendance formerly released the incumbent.
  nextAttendance/AwaitingSupply now preserve that exact promise and admission;
  only actual station acknowledgement permits material binding. Withdrawal,
  changed/missing inputs, permission loss and a ready meal still release.
- Directory.StationPublished now compares monotonic last-notified state rather
  than an already adopted handle, preserving lifecycle notifications across reply
  adoption. Clocks/attendance renewals do not count as lifecycle changes.
- StationHandle lifecycle subscriptions relay only current immutable published
  appointments to existing wake(actor). advanceReady/revisitAfterReview preserves
  wakeups arriving during an in-flight review. Reviewer found owner-only wake in
  intermediate73077 insufficient; finalcc1367 addresses the exact actor instead.
  No new queue/thread/framework/schema or canonical store. New trace
  production-continuation explains the same pure continuation decision.

100 focused ProductionStationOwner/OwnedProductionDemand checks passed, including
pre-ack retention, repeat waiting, exact withdrawal, lost physical grain, meal,
real ack and same-admission progress. NeoForge compilation/JAR verification passed
from clean refs for each delivered increment. Unrelated known full guardrail and
NeoForge-fixture failures were not rerun or called green. Codebase Memory current
cc1367 (Java covered,7 non-Java partial/0unusable); Serena correctly bound.

## Runtime / observation

Runtime `/home/rd/far-frontier-server`, transient user service
`far-frontier-v3-live.service`;25565/admin192.168.0.103:8093/artifact8092.
World `natural-joint-food-seed140-20261208`; DB `pm_main_joint_food_20261208`,
PG container `pm-persistent-owner-combined-20261112`, userprobe.
Namespace7248c987-6f98-4b2e-9dd4-b6070124a6ed,330 residents/12 towns.
Finalcc1367 process `2a292420-45d4-44b6-b796-52fa84152f8f`, REGISTERED3176709.
Exact checksums/source/tree and fresh process verification:
`build/bakery-idle-stages-20261210/addressed/turn-deployment.json`, deploy-verify.log.
Pack scripts published/installed, normal joint native saves/compatible resumes;
no redundant archives/reset. Java22/RustABI6/GenZGC heap12GiB/hard20GiB/high=infinity.

Final probe finished: `addressed/{probe.log,native-analysis.json,final-runtime.json}`.
COLD60TPS,19942events,2bread operations/8bread,0 sequence gaps/JFRloss and1producer
error (not complete-capture proof). No unpublished handoff occurred in this final
window; don't claim a measured reduction of that rare race or general latency.
The same-execution native evidence from ccc7 remains valid for unchanged retention.
First preparation sprint hit60s bound before trace, stopped cleanly3188641;
`addressed/preparation-timeout/` retains it. Then observed actual working oven
without further preparation. No players/HOT/resource/assignment/route injections.
Final REGISTERED3198142/330/failed0, normal20TPS/no sprint, traceSAVED,0players.
Installed SHA256b1f252395c1c63d154f60e94ac933722fcb1e78bd3688e83440b3d3e0e754243.
No task observer/client/accelerator/index job remains. Last substantive report
12:36UTC, final result update12:42UTC. RAM21GiB available/disk152GiB free;
proof cap64GiB/free floor64GiB retained. This connected common handoff slice is
implemented/delivered; no blanket all-delay or regional balance claim. No active
new goal; broader economic goal remains paused. Await user direction.

## Evidence and limits

Proofroot `build/bakery-idle-stages-20261210`; analysis in governance
`docs/analysis/bakery-throughput-20261210.md`. Initial all36 oven snapshots did
not prove persistent failure: ready town9 snapshot was obsolete before its short
trace; later3/4 bake and10 clears output. Do not revive those false causal claims.

ccc7 native trace:22447events,0 errors/gaps/JFRloss,6 unique bread operations/12
bread. Two exact unpublished successors119974/98726 preserve execution and really
bake; sampled wait→published review122/40ticks,→attendance138/43. Not a20TPS
latency promise. Admin3150955..3157965 reports87 bread from11 towns; Stonefield
had1wheat. Final snapshot7 working/1output-pending/9await-heat/19no-order is not
an absence/deadlock proof. Most long courier425 leg was actual movement:
63*10+109*10=1720ticks,30start/29between segments, rather than CPU search.
Intermediate73077 capture:2bread,1unique continued order(two observations),
10509events/1producer error. Positive effects valid; complete-capture claim false.
Finalcc1367 positive effects are above. No balanced regional output or HOT proof.

Previous delivered supply/forestry/mining findings and native causal receipts are
retained in the same analysis document and `build/bakery-supply-cycle-20261210/`
and `build/bakery-receiving-fix-20261210/`. 9736 finite fuel prefix plus retained
recovery proved new timber→planks→fuel→bread,15 operations42bread across windows.
Keep these unchanged results; do not repeat their campaigns. Source clean; pack
tracked clean with pre-existing untracked `.f0v-baseline/` untouched. Governance
analysis/ledger record this completed slice in their own scoped commit. No push.
