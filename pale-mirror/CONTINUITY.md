# Pale Mirror continuity

Implementation: /home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror

## Active — native geometry batches for regional compilation

User accepted navigation plan then explicitly asked commit all accumulated diff.
Current native task remains active; old broad economy goal stays paused.
User explicitly authorized push on Dec6. Atomic fast-forward push completed:
source ee55a468b -> origin/feat/checkpoint-resident-fork-20261114; governance
002eb72db -> origin/main, followed by this delivery-note commit. Implementation
checkout remains detached intentionally; the remote branch retains the source.
No force push, merge or runtime deployment. Pack has no remote/new commits.
Committedsource WIP **f3ac3e707** (feed extraction+initial batch kernel, NOTready)
and governanceall accumulatedchanges **81cdc392c** (356docs/skills/archivefiles).
Packtrackedclean; preexisting.f0v-baseline privateevidence keptoutsideGit.
Source checkpoint ee55 adds consumers/lifecycle; comparison still open. Do not deploy f3ac alone.

E10=build/navigation-native-hierarchy-20261206. Fresh90s JFR+threadCPU completed,
no profileractive.9.53cores: GC4.22/navigation2.45/forecast1.46/server.19. Ruststep
elapsed3.23s/export.105s only.2727/5714CPU samples includegeometry; regionbuild1228,
frontierBuild783,sectorBuild1589 inclusiveoverlap. Actualalloc46.77GiB/min, server
allocationstalls18s/90s. Initial sampleweights included lifetimecounter; corrected
JfrSummary invocation uses1970cutoff toskipfirstallocationperthread. Corrected
profile.tsv/profile.json/breakdown.json authoritative. Do notclaim sampled2TB.

Chosen nextslice basedonprofile: commonNativePedestrianGeometryBatch withSUPPORT
(known+admissible separately), EDGE, ENVELOPE (range+unknown-column), sharedfeed
extractedfromNativeLocalSearch, RustexistingPolicy/World, ABI2 coherentbothends.
JavaRegionBuild andRegionFrontiers preserveowncursors/budgets/publication; not
wholehierarchymigration. MutableUNKNOWNscratchclearedperentry/eachenvelopepoint;
NEED leavesentryuncommitted. Buriedrawsupports do notconsumelimit64 admitted.
Regioncache/frontier entries retireviaflag+nonblockingtryLease; runningproducer
closesnativeinfinally. Unregisteredretired bucket yields; privatefrontierCursor
closeswithHPS reset/close, sharedbuilder stayscacheowned. Adviserreadonly review
finishedandtheseedgecases incorporated. No otherdelegation.

Source **ee55a468b** checkpoints connected native consumers and bounded lifecycle;
source tracked/untracked clean. Initial WIP f3ac is its parent. Focused Java/FFM
checks NativePedestrianRegionBuildTest, NativePedestrianLocalSearchTest and
PedestrianRegionFactsTest PASS (native-parity-2.log, session62716 collected).
Rust3unit checks +compile PASS. First new buried-support fixture needed a known
collision halo; corrected fixture, no product parity defect found. No profiler, build or replay active; session29042 matched replay completed.
Same exact input tick3921235/surveys14163, eight public requests/two passes,
baseline installed1a96 SHA512 verified, candidateee55 classes/nativeABI2 first.
All16 answers identical and positive paths independently Java-validated. Candidate
regressed: cold CPU3623.663->5555.229ms (+53.3%), allocation1211461224->2148684176
(+77.4%); warm2536.381->2689.982ms (+6.1%),766157144->875386024B (+14.3%).
No deployment. Counters isolate a major new transport cost: shared fact attaches
733->1536166 hits; each tiny batch starts a fresh World/Policy, so facts must be
reattached repeatedly. Cache immutable facts is shared but query attachment and
memo lifetime are too short. Next investigate/reuse one bounded immutable-input
native evaluation context per region/frontier builder, sequential batches; release
under existing owner lease. Do not deploy merely because parity checks pass.
E10/replay-comparison.json retains actual input hashes, commands and metrics;
retainedbaseline1a96.jar182MB. Original E7 root was updated since old report;
use actual3921235 identity here, not old4261890. Disk~237Gfree/RAM~23Gavailable.
Lastreport15:27UTC user commit request fulfilled; benchmark regression disclosed,
source/governance committed, pack diff empty/private.f0v-baseline338M leftuntracked.
Next milestone correct context lifetime then remeasure; no honest delivery estimate
until the measured regression is removed. Live server remains1a96.
RAM24GiBavailable/disk237GiBfree beforebuild; reserve64Gdisk/rawproofcap64G.
Serena manual/overviews used; CBM current1a96 nowstaleWIP (7nonJavapartials),
refreshoncecoherentfactsneeded. Do notreindexperedit.

## Current assignment and delivery — 2026-12-06 14:30 UTC

Latest user asked to diagnose and fix repeated server crashes. The confirmed
memory defect and connected main-thread validation cost are fixed, committed,
packaged and installed. The server is active. No new goal was created, no push
was requested/performed. The broad autonomous-economy goal remains **paused**;
do not resume it automatically. Multi-hour stability is not yet established.

Previously delivered source **1a96be041a76c1d81637344f5ded0dd7c81baa95**. Two commits:
- `8f080b6b9`: indexed field-footprint validation for mining, allocation-free
  declaration comparison, selected mining reviews retain only relevant facts.
- `1a96be041`: weak Guava interning of equal immutable collision descriptors
  in NavigationObservation, covering native observation and checkpoint decode.

Pack `/home/rd/proj/minecraft` remains **8c9b0b0**, tracked clean; preexisting
untracked `.f0v-baseline/` preserved. Governance accumulated WIP was explicitly committed at user request as81cdc392c;
subsequent ledger updates are scoped separately.

## Confirmed cause and proof

Evidence E9 = implementation `build/crash-root-20261206`.
Last crash: Dec6 17:19:40 local /12:19:40UTC; former JVM3656112. Java12GiB heap
was almost entirely retained even after major collections (~12.2GiB), allocation
stalls reached14.2s, then watchdog terminated the server. Actual watchdog log
says60s without a completed tick. Absurd60000004 seconds in crash-report is an
upstream NeoForge ServerWatchdog formatting bug (nanoseconds /1000 instead of
1e9); local matching patched dependency source and journal confirmed this.

Fresh unchanged11d live heap (process74f12562/JVM116898) contained9.119GB live,
8.42M NavigationCell/NavigationBlockState,7.49M Box,11.73M strings. Duplicate
collision descriptor graphs under Optional occupied2.925GB. Codec rebuilt the
whole descriptor for each of8.44M observed blocks. Exact immutable descriptors
now share storage; shape, dry, observed state/properties, passage and support
safety all participate in equality. Observation kind and positional/contextual
dependencies remain independent. Weak interner owns no world/history.

Actual same checkpoint comparison, same JDK22/GenZGC12GiB, only original versus
new Observation class: **4,636,803,072 ->1,648,361,472 post-GC bytes**. Cells8442128,
surveys16384, tick4265043 unchanged. Sample65536 known entries: descriptor
identities65536->104, exact values104 in both. Decode21.234->17.897s. This is
codec/geometry evidence, not a whole-server CPU comparison.

Hypotheses NOT confirmed: independent per-thread regional payload duplication
(ImmutableRegionalValue already interns payloads), or planner changes backlog
(fresh dump changes0/pending7/deferred3/results128). Do not implement an extra
regional weak directory for these disproved premises.

Main watchdog stack repeatedly passed through avoidsFields, which scanned all
field slots on each mining validity check. It now intersects immutable regional
column indices. Fixed synthetic100-read fixture:100.84->2.76ms; new allocation
was1.28MB versus old.13MB (old scalar replacement), so no allocation win claimed.

MAT reports, JFR, logs, identity receipts and replay inputs remain in E9.
`diagnosis.json`, `final-runtime.json`, `cleanup.json` are concise receipts.
Raw fresh hprof and derived indexes were removed **after** analysis, freeing
22,674,477,520 logical bytes. E9 now549MiB, including retained compressed actual
`navigation-checkpoint.bin.gz` and baseline Observation class for cheap replay.
Old Dec4 r309 heap outside E9 is historical, not this crash's dump; untouched.

## Checks and current runtime

Focused land/mining checks plus checkpoint descriptor variants, unknown fences,
regional projection and section checks PASS. Architecture, Java22, packaged JAR
and isolated runtime verification PASS. Existing unrelated fullstyle failures
(74 long lines/45files) were not fixed; no full-suite claim. Sole authorized
read-only reviewer `/root/sector_architecture_review` GPT6.1Sol/high finished:
no substantive finding in descriptor fix; no additional review pending.

Pack-owned publish/preflight/install/post-start verify PASS, exact source above.
Main JAR181780240B; SHA512:
`0bff5ece9c8d4373dea4fab04cb60282a95601170c028d9c059aa15238f2e634add2044b5db196448840b9d28df76ce3ee042fe74ae4265816f935ac8698cebc`.
Unchanged Visuals binary deliberately reused. Java22,12GiB GenZGC and watchdog60s
unchanged; Rust backend still opt-in via JAVA_TOOL_OPTIONS. No heap/timeouts raised.

Runtime `/home/rd/far-frontier-server`; unit `far-frontier-v3-live.service`.
Actual JVM **259434**, wrapperMainPID259409; Javaexe
`/home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java`.
Process **c89cfc38-a940-49b5-9f0b-613eb397a737**; world
**28134562-83e7-4339-b3b6-c116e3cf9029**; level
`natural-regional-freight-seed140-20261202`. PG
`pm_main_regional_freight_20261202` /probe/container
`pm-persistent-owner-combined-20261112`; checkpoints under
`/home/rd/proj/pale-mirror-work/main-freight-checkpoints-20261202`.

Baseline native RCONstop14:00:11, all dimensions saved, joint capture succeeded.
New launch14:15 used normal hook --resume-clean with verified previousSHA256
`d9591766a03745d4fdc0e600280737347bf022e01140f36d2a3cf30ffa3af7a8`.
Read current pointer before future operations. Service retains compatible-resume
hook; after a crash use joint restore, not an invalid clean resume. Preserve exact
world/DB pair. Native stop and joint checkpoint hooks remain necessary.

Fixed run registered14:15:53,330residents/12economic/security owners, no failures
or conflicts. Ten-minute ordinary-time observation advanced11874 ticks; zero
allocation-stall events, no watchdog/OOME. Full live histogram7,622,692,592B
(~7.1GiB), versus effectively full12GiB in failed run. Old live warmed from2.8G
to7.1G, with fluctuations; do not claim strict6.2G plateau or multi-hour proof.
Final14:29 receipt stillREGISTERED/tick4280817, owners healthy. Native bodies0:
this is COLD ordinary workload, not a new HOT/visual acceptance run.

All task-owned JFR/MAT/probe/index/build/watchers completed; **no background
monitoring left running**. Service25565, admin8093 and artifacts8092 left active.
Last substantive report14:28UTC: installed fix, completed bounded live check,
cleanup and explicit multi-hour verification limit. Last237GiB disk free;
reserve64GiB, raw proof cap64GiB. No more tests required for the completed slice.

## Tools and retained prior work

Serena manual and precise model overview used. CodebaseMemory incremental index
current at1a96,14:17:13,7nonJava partials/0unusable. ModLens CLI still has a stale
old project-key path; engine timing was resolved from actual cached NeoForge
sources instead. Do not re-export solely for this resolved formatting question.
Release/ops/engine skills read; retain unchanged context.

Prior compact geometry delivery11d: shared16x4x16 immutable raw palette input
for Java/Rust; E8 `build/shared-geometry-20261206`. Same frozen8queries/2passes:
Rust2615/1015ms versus2935/1187 old; Java2936/1582 versus2862/1649. No whole-server
CPU target claimed. Rust regional hierarchy remains Java/JGraphT; no full native
migration. E7/E8 contain prior HOT/custody and actual ordinary bakery supply proof;
unchanged boundaries need no repeat campaign for this constructor fix.

Build JDK `/home/rd/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2`; one4GiB Gradle,
workers2, or bounded replay. Rust toolchain CARGO_HOME under
`/home/rd/proj/pale-mirror-work/toolchains/cargo`, RUSTUP_HOME siblingrustup;
GCC linker under siblinggcc-local/usr/bin/x86_64-linux-gnu-gcc-15.
