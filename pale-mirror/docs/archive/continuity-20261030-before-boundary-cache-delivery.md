# Active continuity — 2026-10-30

## Assignment and authority
Current user accepted implementation of shared inter-region passage facts, local
version invalidation and reuse in the existing navigator. Main implements, tests,
commits/deploys and measures against the same SCALE checkpoint. No subagents.
Main alone; no subagents/Terra or automatic push. Latest user twice requested
fixing measured wasted navigation work. Completed bounded weak sharing of
already-live regional graphs after strong-cache eviction; verified, committed,
deployed MAIN + SCALE and freshly compared the same checkpoint. Sustained
SCALE20ticks/s/no growing debt remains OPEN. One preexisting adapter recovery
failure remains OPEN below; no full-suite/product/HOT acceptance claim.
Old goal1793160688 remains API-paused; do not duplicate/resume/complete it.
Canonical protocol docs/engineering-agent-protocol.md; authority remains here.

## Repositories and exact artifact
IMPL /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror (Gitroot parent),
branch feat/baker-carry-orders-20260926, CLEAN HEAD
 aaf0cc7f2f2a2d72c48b91b459ea3521f241b838 (results-only).
Production4f195546f86704d6ec520af70376ed4671bc306b.
RELEASE /home/rd/proj/pm-r242-economic-release/pale-mirror, CLEAN detached4f195546f.
PACK /home/rd/proj/minecraft, tracked clean f72713382957f1ee1f814165aa3025bc83edbc66;
unrelated untracked .f0v-baseline/ preserved. Separate histories; no push.
Governance has preexisting WIP; do not bulk stage it. This cut changed only this
ledger/archive in governance; no schema/ruleset/ownership contract amendment.
Java21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2.
Runtime22 /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java.
Frozen HTTP18092 serves RELEASE pale-mirror-neoforge/build/libs/
pale_mirror-0.3.0-SNAPSHOT.jar. Both installed/frozen SHA512:
de51e28d82aa918cba72bbf664878b0839955a8706adefd467c2b09c447d6cce8a174e1e336c597ee714f9beb641d16e5c1acc5d72a146da55e6efd071a13faa
Measured JAR retained in ignored receipts; final rebuilt JAR matched byte-for-byte.

## Runtime identity and final health
MAIN /home/rd/far-frontier-server, far-frontier-v3-live.service ACTIVE, actual
Java2717791/birth38024294 (resolve again before ops),25565/RCON25575.
World frontier-v3-r281-cold-atomic-20261028 RETAINED, seed126,12town terrain-r31,
2advice/2nav,4G/12G GenerationalZGC. Never checkpoint-restored.
SCALE IMPL/build/simulation-throughput/scale-server,
far-frontier-r31-scale-audit.service ACTIVE, Java2714602/birth38020191,
25579/RCON25580,world scale-r31-schema313-seed126,100towns/about3031checkpoint
residents,2advice/2nav,2G/8GZGC,analytics/authored disabled.
Existing root preflight/install/publish/verify after normal native saves/exits.
SCALE alone restored identical complete109-file checkpoint for each compared leg
and final candidate restoration. MAIN retained its advancing world.
Final3 samples each explicitly statusOK/noFF/recovering==false:
MAIN2427612→2428036,debt0; SCALE456500→456788,debt841→978.
No fresh ERROR/quarantine. No task observer/build/profiler/client remains active.
RCON may include players envelope: select kind=performance explicitly and require
recovering is False; omitted field is NOT proof. Helper node build/forestry-native/
query-runtime.mjs <runtime/server.properties> 'pale_mirror v3 inspect performance'.

## Delivered change and checks
Source-proven duplicate path: search/corridor/macro readers retain completed
immutable graphs after the shared strong cache evicts them; a peer previously
rebuilt the same exact graph. The existing512-key eviction directory now holds
WeakReference<PedestrianRegion> instead of Boolean history. Exact live hit returns
that object in one work unit before surveying, without strong-cache insertion.
Collected/absent/older unindexed graphs follow ordinary construction. Directory
and strong cache remain bounded; scope retirement/clear severs sharing.
Original scope/profile/local version/body halo/hard bounds remain in cache keys;
unknown/stale geometry cannot borrow a graph. No lower detail, extra worker,
strong capacity increase, new authority, schema or persistence change.
weakGraphHits counts served queries, NOT distinct avoided builds.
Initial49 navigation/architecture checks PASS; guardrails/JAR/package PASS32s.
Final pressure/version/clear checks PASS. Frozen guardrails/JAR/package PASS15s;
final exact JAR restoration PASS16s. Existing unrelated native economy55 evidence
retained; not repeated for this pure graph-result sharing change.
Additional FrontierV3PedestrianPlanningTest selection3PASS/1FAIL. Exact failure:
restartRebindsLostCalculationAndActualServerCompletionWakesWaitingGroup at instant
6005,groupREADY,workerPool/searchWork/regionLookups0. Clean unchanged d8d93de1d
reproduces it identically. Not caused by this graph cut; cause remains OPEN,
not classified as product versus invalid fixture. Test unchanged, not weakened,
removed or reported green. Do not silently omit this evidence in future claims.

## Fresh comparison and limits
Report IMPL/docs/frontier-v3-sequential-delay-optimization.md, sections from line496.
Receipts IMPL/build/simulation-throughput/shared-region-reuse/.
Candidate measured first, then fresh baseline because prior evidence was hours old.
Same complete hashed109-file checkpoint, explicit recovery,60s warmup,7x10s samples,
unchanged config/JVM/rules/two advice/two navigation workers. No task build,
profiler or client overlapped either observation.
Fresh baseline d8d93de1d:964ticks/61.780317s=15.603675/s,debt794→1066,
18945revisions,19.6525/tick,9137layered misses,9134completed layered graphs,
9152evictions,2104recent exact-version evicted rebuilds,653074region lookups.
Candidate4f195546f:994/61.733213s=16.101543/s,debt814→1055,
19483revisions,19.6006/tick,8561misses,8562completed layered graphs,
8574evictions,0recent evicted rebuilds,654836lookups,44126completed hits including
2775weak-sharing queries. Observed rate difference+3.1907%; small, phase mix/JIT/
GC/shared host differ and candidate began339simulation ticks later. Not universal
3% speedup or stable20. Do not compound earlier percentage gains. Counter zero
covers only the bounded512-key history, not every possible older recomputation.
Five candidate-sampled towns0starving before/after, ordinary meals; not100-town
long-term economy, HOT/player or M3 acceptance. Other owner/worker costs remain.

## Receipts and next unresolved work
Current receipts: comparison-summary.json,candidate-summary.json,final-identity.json,
initial-verification-counts.json,verification.log,final-verification.log,
baseline-adapter-check.log,frozen-build.log,final-frozen-build.log,
final-runtime-check.log,native-{candidate,baseline}/,deploy-{candidate,baseline,
candidate-final,main}/ and scoped ignored deploy/observe/final-check helpers.
Do not overwrite old receipts. Deployment requires clean detached source and
exact checksum. Checkpoint build/simulation-throughput/causal-sequential-optimization/
checkpoint with manifest.json/identity.json beside it; helpers guard exact world,
config/JVM/hash. Restore only authorized SCALE after normal native stop; MAIN stays.
Remaining20-tick cost requires current whole-path evidence before new fixes;
connected economic/trip preparation, owner validation/admission/wakes remain leads.
Do not arbitrarily grow caches/quotas or weaken durability. Do not expand beyond
the512-key finding on an unobserved failure story. Adapter failure remains separate.
Previous d8d cut addressed delivery/mission/position facts and wake deltas; cab6
pipelined bounded WAL and reused field/selected storage preparations. Their reports
and incomplete causal trace limits remain in the same report/earlier receipts.
Raw proof below64GiB cap; disk238GiB free before this cut, no evidence deleted.
Preserve unrelated VM/Python services and governance WIP. Historical details:
docs/archive/continuity-20261030-before-live-graph-sharing-delivery.md,
docs/archive/continuity-20261030-before-addressed-forecast-delivery.md and
before-four-gate-delivery archive linked there.

## Read-only follow-up: current remaining costs
Latest user asks which costs remain, no implementation requested by this question.
Fresh live observation after longer uptime: ~65.68s,869canonical ticks=13.23/s,
1314host ticks,debt3406→3851; MAIN debt0. Thus16.10 is not sustained every phase.
SCALE2advice workers,11capacity waiters at end;3565advice completions/430rejects,
382CHANGED_EMPTY_MARKET. Source GoodsParticipantOpportunityAdvice checks whole
order-book identity for NO_PURCHASE; some rejects can be necessary, narrowing
requires exact relevant-dependency analysis rather than disabling freshness.
8active distant searches+1waiting at end. Geometry13,706,744regional computations
from13,812,772regional reads; not CPU attribution or proof all are duplicate.
1804layered misses/459recent evicted rebuilds/1357weak hits in this phase: zero
rebuilds was only the earlier minute, not a permanent guarantee. Weak reuse fixes
still-live copies, not every collected/older graph or retention working-set issue.
Owner counters in same interval: transaction14.681s,validation8.080s,allocation
6.741s; timers may nest, do not add as exclusive clock shares. No new full trace.
Receipts: build/simulation-throughput/post-sharing-costs-20261030T021311Z/. No source/runtime changes; do not
claim the old cab6 JFR CPU shares describe the latest deployed binary.

Read-only clarification of13.7M counter: ProfiledPedestrianGeometry.canTraverse
REGIONAL_COMPUTATIONS increments immediately before traverse(from,to), after
per-view and shared directed-edge caches miss. This counts actual directed
neighbour-transition assessments, not generic block reads or entire routes.
Previous interval14,369,869queries/13,812,772shared reads/13,706,744computations:
shared result reuse~0.77%, per-view shortcuts~3.88% of queries. Shared cache
8192directed-edge results per geometry/profile scope, at most8scopes; no scope
reconstruction occurred in that interval. Callers: RegionBuild.connect (both
directions), HierarchicalSearch boundary/destination portals, LocalSearch and
route validation. A flat16x16 region has960internal directed edges. Regional
graphs cache internal connections; cross-region border enumeration remains
per-search and calls canTraverse. Certified plane shortcuts exist but ordinary
boundary checks still run. Aggregate counters do NOT attribute13.7M by caller;
boundary reuse/certificate fast path is a concrete optimization candidate, not
a measured dominant share. No implementation authorized/inferred from question.

## Active inter-region implementation checkpoint
4a9d6c80dbdae7776439cb42580990c191789326 committed shared directed boundary facts
under the existing region cache lifecycle, for both expansion and incoming goal
checks. Exact paired versions/profile/bounds, cooperative per-key builder and
complete portal publication; union-plane analytical proof bypasses body traversal
without polluting layered retention. Completed facts keep no graph references.
Initial nav/arch/guardrails/JAR PASS43s; final6 boundary checks PASS,55 native
economy PASS59s; focused clear-under-worker check PASS15s. Canonical architecture
adds pedestrian_boundary_publication under existing governance WIP. No schema.
Fresh4f195 baseline same checkpoint measured458107→459219,1112ticks/61.685735s
=18.026858/s,debt1186→1308,9,126,890regional computations. Baseline observer was
started later during source analysis. Candidate observer will wait for matching
canonical start/end, after recovery/60s warmup, rather than compare different
work phases. Receipt helpers/observe-matched.py in region-boundary-reuse/.
Frozen clean RELEASE build in progress at4a9d6c80d; next deploy SCALE candidate
and immediately start matched observation; then retained MAIN deploy/health/results.
IMPL clean except future results docs. No active goal/new subagents.

Final-key follow-up8f57b6a3758ba6fe34047a33cdc18835807ba0a8 committed. Spatial
key hashes no longer deep-hash collision facts; equals retains complete versions
and baseline identity. Seven boundary/key cases plus region/clear/architecture,
guardrails/JAR/package PASS32s. Preliminary4a9d6c80d matched observation preserved
under native-candidate/ but excluded from final performance claim. Final RELEASE
clean build in progress at8f57b6a37; next deploy SCALE as candidate-final and run
observe-matched.py candidate-final immediately, then retained MAIN deploy.
No own build/profile/client overlaps ordinary measurements.

## Active incident / read-phase correction
Final8f57 SCALE observation failed at ~45899x with quarantine: goods opportunity
settlement12 private navigation memory131404>131072. Logs preserved under
region-boundary-reuse/incident-retained-facts/; MAIN unchanged4f195.
Baseline18.0269/s versus incomplete final6samples~16.3/s; no speedup claim.
SCALE restored same checkpoint as candidate-profile8f57; owned Java3183025,
30s pinned async-profiler complete under profile/. CPU shows regional graph
build/connect and geometry memo traffic; it is early warm-up, not final TPS.
Static connected cause: GoodsTripPlanning.Calculation has a persistent candidate
cursor but generic preparation keeps all completed alternatives private reads.
Current uncommitted correction adds explicit retireCompletedReadPhase capability
with retirement carried through immutable memory merges; called only after a
completed alternative, never pending. Existing root replay/data delivery unchanged,
quota unchanged. Initial focused+guardrails/JAR/package PASS36s. Expanded actual
owner checkpoint test plus trade/read/wake checks and55native economy running
exec28421. Next finish checks, commit/freeze, deploy SCALE and matched final
observation before retained MAIN deployment. No goal/subagent/push.
