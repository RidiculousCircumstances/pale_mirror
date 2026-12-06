# Active continuity — scalable simulation and graybox, 2026-10-27

## Assignment

User resumed (“продолжить”) the accepted throughput/graybox goal:100k-square world,
100towns×20–40people,5players. Main alone; no agents/Terra or auto push. Scoped
commit/deploy/disposable-world authority continues. Do not stop at source checkpoints.
System goal1793080174 previously reported BLOCKED; user explicitly resumed work,
but tool cannot set active. Do not create overlapping goal or claim completion.
Plan IMPL/docs/frontier-v3-simulation-throughput-and-graybox-plan.md. A–F source
implemented, G native sustained throughput/late100/HOT acceptance and delivery OPEN.
Hive implementation excluded. Old detail: docs/archive/
continuity-20261027-before-schema310-throughput.md and source plan evidence notes.

## Exact repositories / running checks

IMPL /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror (Git root parent),
branch feat/baker-carry-orders-20260926, HEAD27d2a9225 plus3file collections WIP. Fresh100town COLD
30000tick audit CURRENT0406 runs session27822,PID2692134 (resolve live),2GBheap;
log build/simulation-throughput/scale-runtime-current-plan.log. Started~16:43;
last12000/rev18897 at~26minutes; CPU active, not30kpass. NEVER compile/change its classes while running.
RELEASE /home/rd/proj/pm-r242-economic-release/pale-mirror, clean detached27d2.
0406full scoped guardrails/check/build/packagedJar PASS12m21, Frontier1964/392suites
and NeoForge878/199, zero fail/error/skip. Log release-current-plan-integration.log.
27d2affected fullNeoForge check/build/guardrails/packaged gate runs session44653,
cooperative-wal-release.log. Only
unchanged inactive hive retained-parent method excluded through existing
build/wood-demand-and-latency/active-scope.init.gradle. Do not call unfiltered green.
VERIFIER /home/rd/proj/pm-r31-index-verification/pale-mirror detached0406 with reviewed
27d2WAL +3file collections WIP copied for tests.
All22former task-WIP files verified equal to commit (one whitespace-only delta),
patch preserved verified-source-patch-before-detach.diff, then task tree reset.
0406native economy55 PASS and station2 PASS, native-{economy,station}-current-plan.log.
Correct slice production-work; initial unsupported station-work ran0 and is NOT
acceptance (native-station-invalid-slice.log). Focused collections checks session24757
scale-collections-focused.log.
PACK /home/rd/proj/minecraft HEADf727133 tracked clean; unrelated .f0v-baseline/
retained.158indexed files, terrain-r31 selected; indexSHA256
418bd9099c6117f6a9ad11ecc7125c1cfbbe174eaef892f7b82f42cfc5101cc0.
Governance architecture.yml has2task-owned added scalars amid unrelated WIP;
updated those only, never stage entire governance.

## Actual servers

Main /home/rd/far-frontier-server, service far-frontier-v3-live active,
world frontier-v3-r278-scalable-terrain-20261027,seed126,terrain-r31,schema310,
source0406c9ca4. Private full-pack100stand IMPL/build/simulation-throughput/scale-server,
service far-frontier-r31-scale-audit active,loopback25579/RCON25580, world
scale-r31-schema310-seed126,source0406,schema310. Private heap2–8GB,
analytics=false (no collector), authoredEnabled=false matches main.
Actual public/installed SHA512
bf830992676a2638f8cca1f4462f067756a8467eb6b36a4a7dcb0ef1cc97017eff6d1be8c03f6ac81206d37a5eef6e0e24f7bd7729020bd09100ec7644a875d8.
Receipts deploy-r278-current-plan/ and deploy-scale310-current-plan-diagnostic/.
27d2not deployed. Same310world update appropriate: preserve causal comparison.
Identity-bound helper deploy-r278-advice-poll.py can be copied with new receipt
name; same-world native RCONstop/save/exit then root preflight/publish/install/verify.
Private helper deploy-scale310-advice-poll.py uses pinned shared artifact installer,
retains scale config/world/8GB; main root full installer writes terrain selected pack.
Candidate loopbackHTTP18092 PID1676028/session62692 serves RELEASE/build/libs;
resolve and stop when finished. No task client/display or observer script running.

0406latest: main50345/rev278315,debt0;100stand23644/rev698434,debt18413.
Statusok, no100throughput closure. current-plan-native-samples.jsonl proves
100stand debt224->4523 over333seconds then18413 later; forcedGroups18070
in333seconds. Native JFR confirms many tiny forced groups; computation CPU in
exact/advice/server persists. Main debt0 is phase-dependent, not scale acceptance. Before latest source changes f5main
336s22604->24003,debt788->6110. Rejections mostly buyer plan, some own hard input.
These are live ordinary samples, not fake canonical outcomes. New0406needs native
measurement after full checks, not another assumption from focused green tests.

## Main implementation and integration fixes

Afd33 shares cheap ready/WAL prefixes and original host allowance. Bf829/schema309
moves all station COLD travel to typed ActorMovement StationWorkLeg/common clock;
station scenes own local effects. C8dc local regional read witnesses. D064 owner
ScheduledAdvisory detached forecast then fresh exact publication; generic kernel,
no economic branches. E2e37/F853 baseline12/terrain12/100town3029residents seed126,
~40kirregular span, one GrayboxTerrainPlan native/COLD terrain incl.bridge/tunnel.

df94 fixed ready-advice eviction starvation (native5251completed/9accepted/
5235cancelledReady at tick2); shares immutable per-site extraction geometry.
117limits peer publication dependencies to actual quoted buyers. a9 fixes heap-
proven global protected-column retention (273MBfield +320MB32full sets) with shared
regional parts/local permission witnesses.2c69 indexes local population membership
and stations; canonical lifecycle shares512/aggregate8192 cover300farmers, HOT
budgets unchanged. Requires fresh schema310, no conversion.909dates external peer
price/stock observations;8ee replaces repeated nested global pending-order scans
with one exact local quote-key set. No stock/cash/access/eligibility cached.

af6 cheap ready prefixes use2ms host slice under same original structural budget,
not fixed4; required fences still stop immediately. Existing WAL/recovery test
uses controlled host clock, no real-time assertion. Adds bounded rejection reason
telemetry, not policy.9e/dec0forward diagnostics through all actual decorators;
initial UNSPECIFIED was my instrumentation adapter omission, repaired via actual
runtime-configuration fixture. f5/eb allow MARKET-only generation shifts only with
same accepted plan + accumulated MARKET-only dirty-cause proof; own publication/
quote source generations rebind together, buyers keep exact accepted plan. Cash/
stock/capacity/need/commitment changes still reject.5124 fresh advice admission pays
full cost; pending/busy poll pays1 plus original action/check allowance, not full
compute cost again. Kernel and host shared-budget/recovery PASS18s/40s.

93aaa separates bounded exact-predecessor worker from independent forecast/
checkpoint worker. Exact work cannot queue behind a slow forecast while freezing
the canonical predecessor. Publication/completion stays sole-owner. Deterministic
blocked-forecast + independently completing exact job test/runtime/guardrails PASS39s.
794aa fixes the full-review market cascade: quote OPPORTUNITY has distinct coalesced
schedule; current-plan quote/matching neither solves economics nor renews prices/
plans/reviewRevision/deadline. MARKET retains normal full-review deadline; hard
urgent causes still wake promptly. Fresh quote IDs include action/time generation.
Typed trip navigation-wait result retains opportunity successor through common
route waits. No-business completion uses declared Cancelled, not illegal Consumed.
Connected expiry/partial funds/conditional-offer/mixed-trip in-flight recovery and
return passed. Bootstrap fixture now skips held schedules instead of relying on
removed REVIEW alias. Current trading/runtime/publication-recovery PASS31s.
0406 removes full state encode after EACH recovered WAL record: every envelope,
transaction/transition/schedule still validated, final output encoded once before
exposure. Actual publication-recovery stack proved this work. Kernel corrupt-history,
scheduled/economic recovery PASS13s; broader connected recovery PASS31s.

## Remaining evidence and operating notes

Old2c fresh100COLD audit intentionally stopped after62m36, last progress18000/
rev145685, no memory/capacity quarantine.30000not proved. It still executed the
superseded market cascade; retain scale-runtime-schema310.log and twoJFRs, do not
wait on/recompile those dead classes. Current0406fresh run above replaces it.
Earlier full affected a9 Frontier gate10m59; a40full14m11 Frontier1960/NeoForge878.
Native0406economy55/station2green; 27d2hostWALneeds affected native measurement. Old broad native smoke3inactive/obsolete failures stay explicit.
909full-pack grounded terrain pilot PASS27actions/6frames, all inspected:
tunnel/bridge/narrow/niche visible, field view obstructed by smeltery. Not full
work/visual acceptance. Manifest terrain-grounded-909.json. Need actual useful
work/HOT-COLD story, five independent demand footprints, sustained ordinary clock,
long100 completion and final artifact/world proof before closing G/system goal.

Normal stop RCONstop -> All dimensions are saved + JVM/ports exited -> wrapper
cleanup. systemctlstop alone insufficient. Java21build /home/rd/.gradle/jdks/
eclipse_adoptium-21-amd64-linux.2; production22JRE /home/rd/.local/share/far-frontier/
java/temurin-22.0.2+9/bin/java. JDK21jcmd attaches; Java22JREhas no jcmd.
RCON node build/forestry-native/query-runtime.mjs <properties> '<command>'. Parse
individual PMV3_DIAG lines by requested kind; observatory players may interleave.
Never dump secrets. Client on-demand20FPS, one task Xvfb:1107, stop after check.
Skills release/serverops/performance/client/engine read, reuse unchanged. ModLens
available. Task raw~11GB<64GB; MATdump/reports retained, no activeMAT. No source or
user files lost; old root workspace moved to build/simulation-throughput/mat-workspace.

27d2shares BATCHABLE WAL across cooperative callbacks,50ms operational deadline
plus original64record/64MiB bounds. Timer only notifies owner. Required physical
effect immediately forces complete prefix; save/close explicit. Removed4test-only
old turn APIs, migrated negative/backpressure/failure/recovery tests. Focused
store/runtime/durability/guardrails PASS45s cooperative-wal-groups-final.log.
Collections3file WIP: actual pureJFR MapN.probe208samples plus globalqueue
TimSort79samples. GoodsTradeState uses existing immutable hashed lookup map; queue
merges sorted small overlay into unchanged sorted base. No policy/cap changes.
One ordering/replace snapshot regression; own priority sign fixture corrected
before compilation. No performance claim until measured.
