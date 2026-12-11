# Pale Mirror continuity

Implementation: /home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror

## Current investigation — 2026-12-11 18:28 UTC

User accepted real production-route delay analysis, then correction of proven
cause. Investigation complete; no gameplay-code change/new defect claim. Source/
runtime remain ee75 as below. Main implemented diagnostics only; read-only reviewer
/root/db_retention_review advised against speculative rejection/negative patches.
No push; broader autonomous-economy goal remains paused.
Report docs/analysis/production-route-latency-20261211.md;
proof build/production-route-20261211 (~54MiB).

First pinned case Dawnbridge courier3-14/job482/gen963 delivered7birch_planks into
bakery3: actual OWNER_CLOSED/APPLIED at18:02:21UTC, then CLEARING/RELEASING and
next job484. Oven worker3-15 baking,30wheat/6planks. Complete activity capture
f04c9205-20d1-4899-9d4c-c7528e09f40f,6554events/0gaps/errors/loss/conflicts.
No source fix caused this success; initial route was already ready/COLD travelling.

Separate morning Southgate forestry operation forest-work:settlement-9-394,
request584956: start1777,80,3140→multi-contact trees1814..1849,65..69,2762..2781,
extent64CELLS. Full REQUESTED→PUBLISHED4.765037s, same-route6058slice CPU4.598682s,
runningwall4.609604s, executorqueue0.119474s, otherwall0.035960s (CPU insidewall;
admission0.366ms includedother). This case overwhelmingly computes, notqueuewait.
2218869work, finalUNKNOWN_GEOMETRY/LOCAL_PLACE_REFINED/REACHABLE_TRANSITION_NEEDS_GEOMETRY,
addressed survey2137,64,2748. Linked exactROUTE_WAIT dependency to394, not assumed
actor. Other earlier cold-route target1769,67,2783 has incomplete lifecycle in
window; don't attribute full timings of584956 to that different query.

Native MCA via officialNbtIo: source1777,80,3140 isgravel naturalhill, notroof/leaves;
1779,71,2986 blackconcrete authoredfloor. Savedterrain shows diagonalriver between
source and goals; shortdrydetour unproved. Existing localA* at1024/8192/32768caps
all unfinished/noFOUND/noNO_PATH (checkpoint5342247/forFrontier, notlivepermissions).
No proven falseprimaryconnectivity. OptionalSector.prepared requires frontiers of
allcomponents/bothdirections, including untouchedcaves; can remainMISS. This loses
acceleration, notprimaryedges. Actual firstMISS forchosenroute notmeasured.

Next separate architecture boundary: cheap geographic corridor as preparation
ORDER, followed by existing exact physical refinement and fullfallback. Reuse
GeographicTravelGraph/GeographicPassageDetour buildingblocks; notdrop-in local API.
No GeographicJourney forworker, no coarseNO_PATH/arrival/resource authority.
Do not invent failurememoization acrossfarshoretargets after mereSAFETY_LIMIT.
E02/E04 remainopen, functionalfix and globalCPU/economy acceptance notclaimed.

DelayJFR32MiB/90s retainedlast12s/238264points. Complete584956 liesinsidewindow;
otherpartiallifecycles unproved. 321navigation samples point to Profiled geometry/
Retained.blockKnown, not exact CPU substage attribution. No hugeJSON export.
TaskJFR ended/JFR.check no recordings; activitytrace saved/closed/errors0.
Brief60TPS alreadyatmorning323→328, restored20; chosenrequestlaterat20TPS,
delivery482beforetogglingat20TPS. No HOT/grants/assignments/worldDBreset/generation.
Final5403211 sameprocess/recovered330/failed0/20TPS. Source/packtrackedclean,
old.f0v-baselinepreserved; no tests/build/deploy/indexrefresh (sourceunchanged).
Last substantive18:22UTC; no active task-owned tools, no idle reports.

## Current delivery — 2026-12-11 17:38 UTC

User accepted point4: repeated compact-proof building/cache pressure. Delivered
weighted retention slice. Broader autonomous-economy goal remains paused. Main
implements; only /root/db_retention_review read-only authorized. No push.
Source clean ee75da092d3772f1b3bc0cf7b91386829bca27fb, tree
58ffadfb55dcfe330c0e83fa0dd519ec779d128c, baseline d91d0e1b5.
Report docs/analysis/proof-retention-20261211.md;
proof build/proof-retention-20261211.

## Cause and implementation

Native before: BoundaryCache counters all0 after previous slice; compact topology
4042entries/23567builds/19525evictions; Frontier4092entries/109381builds. Ratio
alone does not establish exact miss causality. Source and matched replay prove
one specific defect: Frontier16MiB minimum4096weight forced approximately4096
proof ceiling despite smaller payload. A region needs separate outgoing/incoming
component proofs, sometimes profiles.

Existing Guava32.1.2 weighted cache now uses1024+Result.weight without artificial
minimum. SAME16MiB accounting budget; allocated packed-array capacity counted.
1024 metadata allowance is not measured deep heap/shared revision facts. Small
entry count really increases. frontierMaximumEntries replaced with theoretical
frontierEntryUpperBound. Added frontierMaximumBytes, frontierEvictions(SIZE only),
frontierPreparationWork(actual Build only). Exact facts/3x3halo/component/direction
keys, leases, helping, retirement and UNKNOWN unchanged. No Caffeine, new cache,
pool, ABI, schema or byte-budget increase. Reviewer approved seam; entry-count
and heap-accounting caveats incorporated.

## Verification and measured scope

55related checks pass: retention1/component5/continuation10/invalidation13/sector16/
architecture10. Retention warms3000 physical plane regions in both directions;
fresh cursors must reuse proofs without reopening uniformSupport. Original d91d
single-class override fails exactly on unwanted terrain read, not API mismatch.
Logs/XML retained; latest Gradle report contains expected baseline failure.
Clean jar/verifyPackagedJar pass. Old unrelated estimate/full-work, Snapshot
turncap and guardrail failures not fixed; full-suite green not claimed.

Matched actual-algorithm replay:3000 nonplane regions with known isolated
obstacle,2directions, immutable geometry/revision,2passes. Regional preparation
excluded from measurement. First pass both8039872work/383872reads/191936crossings.
Repeat baseline/current:8039872→6000work;383872→0reads;6000→0new builds; SAME191936
physical crossings. Retained entries4096→6000; new0SIZE evictions. Single-fork
repeat CPU290→24ms, not12xserver speedup or quantified GC result.

## Actual runtime

Pack preflight/publish/checksum/native clean-stop/joint compatible resume/install/
fresh deploy-verify succeeded. SAME world natural-joint-food-seed140-20261208,
DB pm_main_joint_food_20261208, namespace7248c987-6f98-4b2e-9dd4-b6070124a6ed.
Installed SHA256 2439292dc5fb1d3cc72aa98c72b5a189b40b66b710841bf4de2e09a453785144.
Process e71df2ae-f565-4f7a-aca6-b0007074d134, JVM1943630/wrapper1943584.
REGISTERED/recovered330/failed0/players0/nativeBodies0/20TPS. Java22/RustABI6,
GenZGC12GiBheap/hard20GiB unchanged.

Nine native snapshots5342961..5343613: entries1473→4230(over old4096 ceiling),
SIZE evictions0, hits3→481, work1638645→4925891; FOUND131→296, segments61→126,
estimates41→70, NO_PATH8→24, pending4→5. Observation stopped on adoption condition.
Restart changed request stream: not paired warmed-runtime CPU, HOT passage,
all-latency or economy acceptance. No grants, assignment changes, reset or
acceleration. Task-owned checks/package/replay/index/deploy/observation ended.

## Remaining boundary

E02 remains open in docs/analysis/economy-obstacle-map-20261211.md. Larger/dense
proofs can still exceed16MiB. First wide search and separate compact-topology
64MiB retention are not fixed by this slice. Positive entry still prepares full
neighbor. Next reassess actual remaining costs; E04 accepted-plan→physical oven
inputs follows navigation in overall map. No stable-economy/global-CPU claim.

## Earlier evidence to reuse

Point3 d91d: docs/analysis/component-boundary-20261211.md. Frontiers retain physical
OPEN crossings; complete closed side skips neighbor, UNKNOWN remains wait.
Truncated4096gap/mapping mismatch uses existing complete-boundary producer;
Sector composes all components. Arrays bounded/weighed; active proof accounted
and released. Direction normalized E,S,W,N vs stored maskE,N,W,S: old Hierarchy
was internally correct. 74related pass. Closed corridor192→65regions,
409500→147648reads, same physical1025node path. Broad fixture298regions unchanged.
Checkpoint5256870 pair bothPLANNING at8Mwork/605vs619regions: no native win.

Point1–2 494f: docs/analysis/regional-window-20261211.md. Immediate physical join,
real child progress, progressive bbox+1window; preserved deferred queues,
refresh and competitive UNKNOWN. Fixture515→298regions. 87/88 checks; original
fac9 reproduces old line52 failure. New4 pass. Earlier native checkpoint5099722:
both341regions/UNKNOWN/same12missing facts, no universal improvement.

fac9 retained directed known-interior proof (59focused pass):
docs/analysis/region-preparation-20261211.md. 64d58 made upper graph optional:
docs/analysis/navigation-demand-20261211.md. E01/E03 9631a2235+fefbd0c6a finished
3old field jobs and forest2-134 with actual11logs/tool return:
docs/analysis/production-progress-20261211.md. Old5day economy mean1081.4grain/
383bread vs~667bread/day; stability unproved. Oldf43c lower-hungry mean75 also
worsened84→178; no single-bad-commit proof.

## Tools and operations

Serena correct root/manual retained. Codebase indexedee75da092, content_current
true/refresh_required false; Java usable/7nonJava partial/0unusable. Source entry
files remain governance redirects.
Runtime /home/rd/far-frontier-server; service far-frontier-v3-live.service;
game25565/admin192.168.0.103:8093/artifact8092. PGcontainer
pm-persistent-owner-combined-20261112/userprobe. FullJDK
/home/rd/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2; runtimeJava22 is JRE.
Use build/hunger-live-20261127/observe.py, exact planning_queue. Use actual JVM,
not wrapper, for jcmd. Native save overwrites knowledge checkpoint: identify tick
before comparisons. Preserve paired experimental inputs where relevant.
Source clean; pack tracked clean, longstanding .f0v-baseline preserved.
New proof~0.8MiB/free123GiB/floor64GiB/raw-proof cap64GiB/RAM available14GiB.
No JFR/large copies. Last material17:36UTC/substantive17:32UTC; no idle reports.
