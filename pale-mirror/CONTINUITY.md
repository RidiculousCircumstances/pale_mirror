# Pale Mirror continuity

Implementation: /home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror

## Completed increment — planning CPU and Rust evaluation, December 6

User accepted1–4: remove repeated navigation proof copies, reuse captured economic
projections, retain caravan terminal preparation, evaluate a whole-frontier Rust
cursor including GC/native memory. Broad autonomous-economy goal remains paused;
no new goal/push requested. Main implements; sole read-only GPT6.1Sol/high adviser.

Source clean/detached **09a238108487a8072b55b7c424c20cc1db4c26d6**; local
feat/checkpoint-resident-fork-20261114 points here. Remote remains **ee55a468b**;
prior push fulfilled, these new commits NOT pushed. Pack /home/rd/proj/minecraft
8c9b0b0 tracked clean; preexisting private .f0v-baseline338MiB remains untracked.
Governance main has current task ledger edits; preserve separate worktrees/history.

**a64c709db** implements retained1–3:
- Sector search writes into its parent search's read journal immediately; removes
  repeated whole-prefix putAll, preserves negative reads before yield/exception.
- Stock and exact-equipment occupancy indexes use typed identity keys in existing
  ProductionPlanningContinuation. Immutable captured inputs only; mutable caller
  lists are copied; one-shot reads retain direct path. No canonical state changes.
- Task-local Guava cache(max4) retains positive staging paths, keyed by exterior,
  ordered crew/profiles/spacing. Directed paths, station clearance and public
  parking permission are rechecked on current facts, not assumed from station.

Focused production-demand/sector-connectivity/formation checks and NeoForge compile
PASS; new mutable-source/conflicting-slot and broken-approach/current-parking
regressions PASS. Adviser found no material1–3 issue. verifyArchitecture,
verifyJava22, verifyIsolatedRuntime and verifyPackagedJar PASS for final clean ref.

Rust pilot checkpoints **cc3e7a9a2**, **4224b382d** implemented whole bounded cursor,
retained World/Policy, shared fact feed, typed catalogue limit and explicit lease
retirement/cancellation; Rust3 and11FFM checks PASS. **09a removes optional pilot**
and restores all affected files exactly to a64c709db; final tree equals a64c709db.
Existing local/witness Rust backend and ABI6 remain. No pilot class in final JAR.
Do not restore experiment just to keep its new tests, or claim Rust generally bad.

## Evidence and decision

E12 = implementation build/planning-cpu-reuse-20261206.
Existing RustReplay extended with full-process CPU, /proc Z-thread CPU(HZ100),
Java allocation and before/end/peak RSS/heap. Same frozen E10/input, Java22,
GenZGC6GiB,4activeprocessors,8requests/two passes, separate baseline/java/rust JVMs.
16 recorded outcomes match(status/regions/routeSize/reason); returned positive
routes independently Java-validated, coordinates not retained, work may differ.
Warm process CPU Java4840ms/Rust4200, GC2060/1440ms; direct queryCPU2051/2000ms,
Java allocation~.519/.575GiB, Rust peak RSS~44MiB higher. First pass includes large
input projection. No convincing aggregate gain: GC phase/variation dominates.
Fixed8 had no native-frontier invocation counter, so exercise volume unknown.
Broad follow-up from live demand stopped after first PLANNING_QUEUED/30s/19Mwork/
0nativefrontier; invalid target exercise, NOT evidence that Rust is slower.
Decision.json/replay-receipts.json/broad-aborted.json retain claims and limits.
Adviser concurred: pilot implemented/evaluated, excluded for unproved usefulness.

E11 = build/cpu-native-candidates-20261206, ordinary90s/no players/330residents
before this deployment: JVM7.667cores, nav2.462,forecast1.724,GC1.879,server.262,
JIT.443,other.896. Allocation58.97GiB/min, sampled nav16.10/forecast21.58; no server
allocation stalls.545/3048nav samples in HPS putAll(several sites). E11 analysis,
hotspots,CPU-group JSON and original JFR retained. Regenerable114430066-byte TSV
removed; cleanup.json has exact regeneration. Do not infer matched global gains.
GC evaluation criteria in docs/performance-operations.md: total CPU/useful work,
collector CPU/stalls, Java allocation/work/lifetime, native allocation/retention,
packing and total RSS; no proportional allocation→GC or RSS−heap native inference.

## Verified runtime and current profile —18:16UTC

**09a238108** published/installed through pack scripts, native joint stop and
compatible same-world restart complete. E12/deployment.json,ready.json and
fresh deploy-verify.log PASS. No profiler/client/test process remains active.
Service far-frontier-v3-live.service active, wrapper1531075, actual Java1531100;
exe/cwd/process checked before JFR. Process6073d913-4807-48c2-9798-466f4966e5c4;
330residents,12economic/security owners recovered,failed0,bodyConflicts0,no players.

Runtime /home/rd/far-frontier-server; level natural-regional-freight-seed140-20261202;
world28134562-83e7-4339-b3b6-c116e3cf9029. PG pm_main_regional_freight_20261202,
userprobe/container pm-persistent-owner-combined-20261112; images
/home/rd/proj/pale-mirror-work/main-freight-checkpoints-20261202.
Current pointer compatible-1796580674-f1786e67. Native stop/world save/joint PG dump
and clean compatible resume verified; logical23GiB dump takes~7–8min, compressed
~6GiB (already zstd1). Not a route hang. Preserve current exact pair on restart.
SHA256 cafb6883317b38cf43c78c53482c6cc74f34b46e609ea5324bc871f077e05684;
SHA5122537ad8497e86dd4e4a2adac1b22db24eb7451b348e1a2d555ad84974272864b6b5ee22506e75d79939ffca9f98e4600195e0285d88dc0c7d5d4e7742aa83472.
Explicit backendrust, Java22/12GiB GenZGC,MemoryHigh18G/Max20G,watchdog60s unchanged.

E12/live-after:90s ordinary time after~2000post-registration ticks,no players.
JVM8.358cores:nav3.289,forecast1.926,GC1.802,server.251,JIT.376,other.714.
Allocation68.97GiB/min,nav~30.8/forecast19.4; no server allocation stalls. CPU load
still high: **no whole-server CPU/GC reduction claimed**. New work mix differs:
nav683completed vs339before,FOUND+SEGMENT_READY364vs232,NO_PATH291vs4;
region builds3007vs1871,pump completions497046vs291847. Do not attribute these
throughput changes causally to the patch or normalize all outcomes as equal work.

Exact old HPS copy line560 had545CPU samples; new has0(copy-sites files).
Forecast stock projection192/1702samples→0/1261,maintenance190→1,
GroupFormation.stations256→57(current path revalidation7). Confirms removed
hotspots, not absence of all remaining necessary calculations. Remaining dominant
cost: regional graph/frontier geometry preparation and its temporary objects.
Fresh log has no quarantine/OOME/native panic/watchdog.2212security stash-full
AuthorityPublished warnings occurred during startup; retain fresh-log-markers.json
as a separate observation, not a claim of combat/HOT/economy-balance acceptance.

Last substantive report18:19UTC:deployment/profile done, concrete repeats removed,
overall CPU remains high; native pilot excluded for unproved benefit. Current task
complete; broad economy goal still paused, no new implementation automatically.
E12decision.json retains full evidence/limits.188MiB retained,E11~16MiB;
regenerable after-profile TSV108723788bytes removed with regeneration instructions.
Disk155GiB free,RAM17GiB available; reserve64GiB/rawproofcap64GiB. All owned
replay/build/deploy/profile sessions complete, no background monitoring promised.

## Retained prior work/tools

2fdbdeb49 retained shared native local/witness input feed, uniform exact palette
encoding and metadata-only column facts; rejected whole-region batch had warm
wins but first-use/export regression. E10=build/navigation-native-hierarchy-20261206
contains exact tick3921235/surveys14163 input, old baseline JAR and receipts. Scoped
place requests CPU−13.4%first/−20.8%repeat, allocation−16.8%repeat; generic routes
roughly unchanged, whole-server CPU reduction unproved. Do not revive full batch.
E9=build/crash-root-20261206: weak exact NavCell interning reduced same-checkpoint
postGC4.637→1.648GB; raw heap/index22.67GB deleted. Not infinite-stability proof.
SectionNavigationCells already holds Scope strongly; old weak-key hypothesis false.

Serena manual read; Codebase Memory index current09a238108 at18:06UTC,7non-Java
partials/0unusable. No per-doc-change reindex. Release/ops skills/references read.
JDK /home/rd/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2, Gradle2–4GiB/workers2,
replay6GiB. Rust toolchains /home/rd/proj/pale-mirror-work/toolchains/{cargo,rustup},
GCC sibling gcc-local/usr/bin/x86_64-linux-gnu-gcc-15. Reuse existing diagnostics,
RustReplay and source facts; no new client, harness, pool or persistence mechanism.
