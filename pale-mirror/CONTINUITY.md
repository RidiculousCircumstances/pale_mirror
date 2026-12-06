# Pale Mirror continuity

Implementation: /home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror

## Completed increment — native geometry investigation, December 6

Latest request: analyze current CPU and worthwhile Rust candidates. Read-only E11
`build/cpu-native-candidates-20261206` captured90s at17:13–17:15UTC, same deployed
2fdb/process, no players,330residents. /proc CPU7.667cores: navigation2.462,
forecast1.724,GC1.879,server.262,JIT.443,other.896. Aligned JFR allocation counters
58.97GiB/min; sampled navigation16.10/forecast21.58GiB/min. No server allocation
stalls in this window. analysis.json/cpu-groups.json/hotspots.json retain methods
and limits; do not infer matched improvement or HOT performance.
Follow-up: user explicitly requires GC impact in Rust evaluation. Criteria added
to performance-operations.md and E11/analysis.json.gcAssessment. Replay thread CPU
excludes concurrent GC, Java allocation counters exclude native memory; matched
total process CPU/useful work, GC CPU/stalls, allocations/work, heap and native/RSS
cost are needed. Current GC1.879cores is material, but marginal port benefit is
unknown and cannot be scaled linearly from allocation bytes. No new runtime run.

Concrete priorities: HPS.advanceAvailable copies accumulated maps on continuations
(545/3048nav samples in HashMap.putAll, several call sites); economic stock and
repair-station scans repeat during supplier replay; group trade refresh recomputes
terminal formation BFS. Prefer removing redundant work/indexing immutable inputs
before porting it. Rust candidate: whole bounded frontier cursor over compact
immutable geometry/ready component graph, one input/session, typed gaps/proof
output; no callback per edge or reset per batch. Do not repeat rejected whole-region
export pilot. CP-SAT already native. Read-only adviser concurred; retain current
crew/profile/parking and negative-read dependencies. No new implementation, goal,
deployment or push performed for this analysis. Capture finished; source clean.

Earlier user resumed navigation work after commit/push. Investigation and the useful
retained increment are tested, committed and deployed. **Whole-server CPU reduction
is not achieved/proven.** Broad autonomous-economy goal remains paused; do not
resume it or start a full native rewrite automatically. No new goal was created.

Source clean/detached **2fdbdeb493c29d16bd2dfff52bd6bf22cfca8aba**. Local branch
feat/checkpoint-resident-fork-20261114 was fast-forwarded to the same ref without
checking it out (release preflight requires detached source). Remote branch remains
**ee55a468b**. Earlier push authorization was fulfilled; new commits are not pushed.
Governance main's prior pushed ref bdae639af; this update records final delivery.
Pack /home/rd/proj/minecraft **8c9b0b0**, tracked clean; preexisting private
.f0v-baseline338MiB remains untracked. Separate worktrees/histories preserved.

## Decision and retained behavior

E10 = implementation `build/navigation-native-hierarchy-20261206`.
Profiling selected regional/frontier geometry. f3ac/ee55 introduced native
SUPPORT/EDGE/ENVELOPE batches;6c8 fixed repeated World/Policy creation using a
builder Session. Warmed frozen requests improved but first-use preparation became
expensive. Real simulation continued building thousands of regions and exporting
facts; it did not establish a CPU win. No extra ready-only fallback was added.

**2fdb removes the experimental Java/Rust batch consumer and its new tests/reset
ABI; six region/cache/frontier/column/HPS files are exactly installed1a96.** No
independent regional semantic fix was lost; read-only adviser confirmed the map.
Experimental commits remain in history. High-level search/graphs stay Java.

Retained for the already-live native local search and selected-route witness:
- Shared NativePedestrianGeometryFeed and existing bounded immutable facts.
- Uniform encoding only when the final wire palette has one exact entry; all
  known/unknown, occupancy, permission and collision flags preserved.
- Separate detailed-column metadata (32-bitset bytes) from complete support/
  penalty catalogue; metadata absence is NEED, never UNKNOWN or an empty catalogue.
  Full data is still requested on real use. ABI6 coherent Java/Rust.
- Guava cache telemetry;64MiB weighted cache with minimum1024 per entry prevents
  compression from allowing unbounded keys. No pool/save-format/domain change.

## Evidence and limits

8 native-local/FFM checks +3 existing region-fact checks PASS, including actual
witness progress while support catalogue is unavailable but collision facts are
ready. Architecture, Java22, isolated runtime and packaged JAR PASS. Removed batch
class absent from JAR. No full-style/full-suite, new HOT or visual claim.

Exact frozen input tick3921235/surveys14163,8requests/two passes:
- Generic public-route mode roughly unchanged: first CPU+6%, repeat-2.6%, near
  unchanged allocation; no meaningful general speedup claimed.
- Actual localPlaceRequest authored-place composition: first4977.122->4309.764ms
  CPU(-13.4%), allocation932658600->934315688(~same); repeat2295.021->1818.630ms
  CPU(-20.8%), allocation368978304->306840176(-16.8%). All16 answers match and
  positive routes independently Java-validated. Same harness, inputs and JDK22.

places-comparison.json/logs and retained-result.json are authoritative. Exact
inputs are now archived in E10/input (hash-checked); original mutable E7 input
root had changed since older reports. Do not mix old tick4261890 receipts.
Reusable lesson: [performance-operations.md](docs/performance-operations.md#native-geometry-preparation-first-use-versus-reuse-december-6).
Applied pm-field-notes; pinned UM KB searched, no relevant duplicate/public upload.

Rejected pilots:6c8 warm CPU-23.5% but first+72.9%;5b0 warm-31.6% but first+64.4%.
Real90s6c8:8.88cores/70.1GiBmin/2736graphs.5b0:9.39cores/73.8GiBmin/2781graphs;
41,328misses/39,107evictions/52MBexports,24newVersionMisses,0recentEvictedGraphRebuilds.
Volume/evictions alone do not prove repeated misses for identical facts. Baseline
1a96 later90s:6.55cores/GC4.15/nav.86,21.7GiBmin,912graphs,TPS16.45,59.24s server
allocation stalls versus pilots20.4TPS/zero stalls. Restart/heap/JIT/queue/geography
confound global comparisons. Initial baseline profile had9.53cores/46.77GiBmin;
neither is a fixed workload target. JFR first allocation sample per thread is a
lifetime counter: use1970cutoff or aligned thread allocation stats before rates.

## Actual final runtime — verified17:00UTC

Runtime /home/rd/far-frontier-server, unit far-frontier-v3-live.service.
Java **1151184**, wrapperMainPID1151158; verified exe
/home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java and runtime cwd.
Source2fdb installed/published through pack scripts; preflight/post-start verify PASS.
SHA512aa7ee6a53fad3a9ee77812f6359be5dd76632bb02256b1d35093aa862a8177edf40534fe954918c0ab5dc5beebcce5333d50b289e7266690e34ba37f20c083d8;
SHA256a44f86a82f2fa4956f376515798877341fea59254b07b440adf90b353b8023fd.
Unchanged Visuals reused; explicit Rust backend retained; Java22/12GiB GenZGC,
MemoryHigh18G/Max20G/watchdog60s unchanged.

Process73001240-43d0-48b1-a197-ad3d092ff13d;
world28134562-83e7-4339-b3b6-c116e3cf9029;
level natural-regional-freight-seed140-20261202;330residents/12economic+security
owners recovered, failed0, nativeBodies0/conflicts0.30s health advanced603ticks
(~20.1TPS), native638exports/2.85MB, zero fact evictions; selected place corridors
35->41, requests57->103. No new ABI/native panic/quarantine/OOME/watchdog records.
CPU10.79cores in this brief post-start window: **still high, not a steady-state
before/after proof**. Do not report the host optimization complete.

E10/final-runtime.json, deploy-verify.log, health-before/after-planning.json retain
actual identity/progress. All build/replay/profile/health/deploy sessions finished;
no owned client, profiler or background monitoring remains. Service/admin/artifact
host left active. Third native stop/save/joint capture and compatible clean resume
completed;23GB database logical dump takes~7–8min (already zstd:1), not a route hang.
Current checkpoint pointer compatible-1796576239-f788b7f0. Read fresh pointer and
unit before future operations; after crash use joint restore, not clean resume.
PG pm_main_regional_freight_20261202/probe/container
pm-persistent-owner-combined-20261112; images under
/home/rd/proj/pale-mirror-work/main-freight-checkpoints-20261202.
Unit's compatible-previous hash is ac48f21c41f84e3a026f2787450286e0df6d9bd4c9e2ee2039800dacae9ff4b4.

Last substantive report17:21UTC: fresh CPU breakdown and concrete Java/Rust priority
analysis complete; source/server unchanged, no further code or long tests running.
E11~125MiB includes bounded original JFR, derived TSV and JSON. E10~422MiB, including
frozen inputs and exact1a96 baseline JAR. Deleted422,270,119 regenerable TSV bytes;
original bounded JFRs and summaries retained, cleanup.json gives regeneration.
Disk177GiBfree, RAM~16GiBavailable when live; reserve64GiB/rawproofcap64GiB.

## Reusable prior evidence/tools

E9=build/crash-root-20261206:8f080 indexes mining field-footprint validation;
1a96 weak-interns exact immutable NavigationCell descriptors. Same8.44M-block
checkpoint post-GC4.637GB->1.648GB;65536 sampled identities->104 exact values.
Watchdog's absurd60000004s was upstream formatting; actual bound60s. Raw fresh
hprof/indexes22.67GB deleted after analysis; E9~549MiB retained. This does not prove
indefinite runtime stability. E7/E8 unchanged HOT/custody/ordinary bakery supply
proof reused; no new physical/food-balance claims made for this codec work.

Serena precise symbols and Codebase Memory used; final index current2fdb at16:49,
7non-Java partials/0unusable. Read-only adviser GPT6.1Sol/high reviewed meaningful
premises/boundaries, no approval loop. Release/ops/field-notes skills read. No push.
Build JDK /home/rd/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2, Gradle4GiB/workers2
or replay6GiB. Rust toolchains under /home/rd/proj/pale-mirror-work/toolchains/
{cargo,rustup}; GCC linker sibling gcc-local/usr/bin/x86_64-linux-gnu-gcc-15.
