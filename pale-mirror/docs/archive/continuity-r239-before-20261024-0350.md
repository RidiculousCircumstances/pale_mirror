# Continuity Ledger

## Active task and authority

R239: eliminate evidenced main-thread blocking/redundant scans; user requires
all tick peaks <=80ms, authorizes fundamental/elegant redesign. NOT ACHIEVED.
Main alone; no subagents. Commit and deploy coherent verified changes; no push.
Preserve current world for comparison. Worlds are otherwise disposable.
Canonical AGENTS.md read; skills worldgen-performance, release-verification,
test-server-ops and refs, pm-client-investigation, pm-engine-source already read.
No new goal requested in current turn: do not create one from ordinary task.
Russian concise meaningful commentary ~60s; continue work, not partial finale.

Implementation /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror
(parent Git root, branch feat/baker-carry-orders-20260926), HEAD e4631e445.
Detached release /home/rd/proj/pm-r229-analytics-release/pale-mirror same clean HEAD.
Pack /home/rd/proj/minecraft HEAD f631234 tracked clean, preexisting .f0v-baseline/
untracked. Preserve independent histories.

## Current live measurement and work

LIVE e4631e445, started03:31:40+05 Oct24, Java768825, invocation
8f77f2e565b146138c0e32b0bd34b1e4. Runtime /home/rd/far-frontier-server,
far-frontier-v3-live.service. Same world frontier-v3-r232-distant-20261023 seed126/r26.
Managed Generational ZGC,4–12GiB. SHA512
abc9eb0f27566857e9dc4d530271056523cf2cc74a47e7de471a448d71949ff36aa22f93ef81e8d527e44b374fb5b1910c5b8fe76b8cccfca6ba4d4113fa0478.
Preflight/package/install/freshverify PASS r239o-*. Pilot cb6fb072-525b-4d04-8606-5bc7de3d84f1
finished03:34:32, clientexited. Bothvisits no quarantine, but SIMULATION STALLED:
instant593447,ordinarydebt2537at03:34,ready0/checking5/future606,only9preparations.
This is R239n cooperative slice regression, NOT acceptable performance.
Peaks208.5mslogin,90.7mstransition;no80msacceptance.
JFR r239o-short-waits.jfr complete; r239o-profile.tsv includes allshortwaits.
Wall profiler ownedJava76882560s complete: ~/.local/state/pale-mirror/profiles/r239o-transition-wall.jfr.
Helper R239Wall handles profiler.WallClockSample; field samples/timeSpan needed
for weightedcounts. Initialnative tick waits inside ServerPlayer.doTick→Player.tick→
Entity.updateFluidOnEyes→getChunkBlocking, doing many chunk restore tasks.
Native SectionStorage shortparks9ms only; this is not pure diskdelay.

Delivered b797746e6: oneaction readiness quantum with captured ordinaryBoundary;
recordreceipt helper sharedby JournaledSavedData+carrierledger. Savedbody release
checkpoint+discard await peractorreceipt without ownerblocking.24nativebodytestsPASS.
Delivered e4631e445: fixed live restart crash from scene reclaim bypassing body
executionreadiness, now uses common gate just like firstmaterialization. Keptsame
world. Also indexed settlementvisibilitybyowner andfixedhalo; previous road loop
mutated itsownsearchset causing transitive remoteroad admission/orderdependence.
Tests+guardrailsPASS r239o-scene-gate/local-index. Failure preservedr239n-server-failure.log.
R239n JFRattempt failed(relativeJFCpath); don't useitasevidence.

CURRENTWIP R239p, allinimplementation:
1. Exact starvationcause: every8classification continuation repromoted8 keyless
   heldactions into checking, replenishing the same pollinground forever. New
   index pollinground captures count and retains cursor across same canonical
   Revision+targetInstant; changedrevision/time reopen, no unchangedrefusalrepoll.
   Engine passes revision; publicselectDue predicates withoutrevision stillfresh.
   13keylessheld regression proves rounddrains and revision/time reopen.
2. DepartureReturnReadFence now awaits asyncjournalprefix before completing native
   entityread; both phases onEntityStorage's own mailbox, nativeflush candrainit.
   Readreservationretainedthroughwrite; failure blocksdeserialize. Evenunchanged
   markerawaitspriorpendingprefix. Nativejoin/prelootbarriers unchanged.
3. Player nativephysics uses completedterrain bbox+1 readiness via common
   getChunkNow. New WrapWithCondition on ServerPlayer.doTick→Player.tick only;
   packet/inventory/bookkeeping continuestick, nativeplayer ticketsloadterrain.
   RestrictedtoPMphysicalworld. No fakeair/forceload/teleport. ExactMinecraft
   source receipts build/r239o-server-player-source.txt/entity-readiness-source.txt.
Focusedkernel/runtime/mailbox+guardrails PASS build/r239p-gates.log. Nativebody25
includingno-force readiness test running build/r239p-native.log(exec7408).
Needfinish native, document/commit/detachedbuild/deploy/measure both debt andpeaks.
ImplementationHEAD e4631e445; release samecleanHEAD; packf631234trackedclean.
No client active or profiler active; safe to compile now.

Previous ca12a2ccb readiness change restored throughput(debt0–2 vs2817), but
b797746e6's smallquantum exposedkeylesspollinglivelock. Fixitbeforeanyclaim.
Receiptowners/reservedcheckpointslotfix remainvalid. Runtime denseasync6actions
atinstant1 (observed1/17ticks),WAL/snapshot/restart tests retained.

## Latest delivered changes and evidence

02f23781a: common ExtractionGeometryIndex adds complete worksite-region owner
candidates separately from resource-custody regions. Exact point lookup probes
only regional candidates, preserves overlapchecks, ownercachesdepositsidentity.
Shared immutable bootstrap/topology ROAD_SUPPORTS result (formerlythreadlocal,
94.7ms spike). Ordinary field confirmation+retirement use exact per-field async
receipts. Native pre-loot fatality still forces BOTH effect and retirement before
loot: first nativefailure losteffect, second missed immediate retirement; repaired
realboundary, testsunchanged.20nativefield-turnsPASS r239l-field-final.log,
focusedfrontier/witness/field testsPASS r239l-gates except documentedinitialnative
failure;finalguardrailsPASS r239l-final-guardrails.log. Deployed as above.

9df764619: first geometry use on owner thread was reconstructing everything
although preparation worker already had complete results (356.8ms scenes in r239j).
Thread-local ExtractionKnownGeometry/KnownSiteGeometry builders now fork private
quiescent prepared seeds. Immutable regional facts shared; small mutable indexes
copied via common regional contribution/projection fork methods. Never publish a
live mutable builder. New worker-to-owner branch test proves unchanged remote
regions preserve identity while depleted local cells and rollback remain exact.
ServiceBoundaryComposition all-points geometry computes outside declaration/index
monitor, completed immutable list memoized by captured inputs. Prior58ms lock wait.
Focused geometry/service/clearance tests and guardrailsPASS r239k-gates.log.

2e23e350f: RegionalNavigationProjection inverse block-type/region index invalidates
only changed coarse classifications, not all mines for every palette update.
Detailed shape lineage remains separate. LinearMapCodec replaces GeneratedGeology
Codec.unboundedMap. PinnedDFU8.0.16 BaseMapCodec uses quadratic Object2ObjectArrayMap
insert/find; JFR shows it on first-login chunk attachment deserialize. CompoundListCodec
uses linear builder, then hash-index exact key uniqueness. Same native compound
format. 18geometry+6codec/generated testsPASS incl rollback, unrelated types, NBT
format, malformed values and duplicate decoded addresses. GuardrailsPASS r239j-*.
Live r239j: initial allocation spike absent, but login513.6ms and scene356.8ms;
other95.6/112.5ms host ticks; GCmax88.9ms. Thus target not achieved. Pilot4341554f-8614-474e-9c99-f46a6e020fc6 both visits complete, no retained conflicts.

1eddca26e: exact immutable RegionalBlockMap.Part equality weakly remembers last
proven equal peer symmetrically; hash collision is NOT proof. New-content parts
inherit no proof, weak refs don't retain old worlds. Fixed d9844caa9 regression
where independent thread maps re-compared millions of blocks each scout review:
2.52s peak,298/443CPU samples Part.equals. Next profile one such sample, no seconds
spikes. Existing negative/recovery+algorithmic(no elapsed timer) testPASS.
R239i live startup363ms,login229ms; GCmax52ms. JFR retained savedbodycheckpoint
11waits150.5ms max41.6ms, service monitor58ms, field confirm/ack synchronous waits.

Earlier delivered (details docs/server-thread-latency-r239.md and archive):
33c8bf0f4 lazy per-region worksite facts/point query and layout address index;
ScheduledSubjectExistence avoids full rebuild for value-only changes;
JournaledSavedData resolves filesystem binding only once.17frontier+33adapter,
2native extractionPASS. R239g startup125.8/login222.6/transition160.6ms.
d9844caa9 common FrontierV3LoadedWorld getChunkNow (59active call sites), captured
field crop/soil chunk reads; hasChunkAt only tests holder/ticket and had caused
blocking getBlockState chunk load. Geometry outside global navigation lock with
thread-local mutable builders (subsequent equality/seed fixes above).50geometry,
20native field-turns,43local-navigationPASS. ModLens ServerChunkCache140–207/250–259
snapshotac5901effb63c8add2e7c49e51ec16803ded5b4fa4ce09c982f62b9aa90c1075.
ce475c494 physical registry yields ordered suffix at existing3mssoftbudget;
worksite cell queues lazy; activity review detached; redundant body-admission
link cleanup async AFTER canonical acceptance; empty journal flush reuses prefix.
3f3318c2a common async physical confirmation with exact durable binding/pinnedreceipt;
bounded owner callbacks; startup canonical/physical waits for async nav recovery
while retaining time debt.24native body-lifetime+9physical-turnPASS.
Earlier asynccheckpoint/policy/harvest/extraction preparation and journal admission.
Rejected wallclock kernel budget yield changed canonical event instants127vs123;
do NOT repeat that approach or hide latency by freezing simulation time.

## Remaining confirmed leads / next work

1. Measure current seeds+ZGC. First login native ticket propagation/class loading
and chunk restoration remain; quadratic geology decoder removed, no speed claim
from one different-world-position login. JFR CPU vs pauses vs wait attribution.
2. Saved body checkpoint: ActorBodyController.checkpointSavedDeparture508 calls
AmbientCarrierLedger.persist sync before returningtrue. Must retain durable exact
fence, savedentity read/residence guards. Custom actor journal lacks per-actor
receipt tracking unlike JournaledSavedData.RecordedTable. Async conversion must
also gate discardRetired (fencesBody), insertion/unstarted absence, recovery;
do NOT blindly replace persist with persistAsync. No implementation yet.
3. Ordinary field sync barriers repaired in02f23781a; native pre-loot barriers
intentionally retained. Measure ordinary wait disappearance after deployment.
4. Native extraction departure hooks persist ledger and canonical RELEASE sync.
Cannot merely rely on unloaded withdrawProjection: stale settled witness may
not prove latest physical departure. Need exact captured image/current epoch/
fingerprint, durable completion and revalidation. No change yet.
5. Pointlookup73CPUsamples fixed02f23781a bycompleteworksite-regioncandidates.
6. Readiness throughput fixed ca12a2ccb; R239n bounds per-callback publication.
   Do not claim <=80ms or eliminate remaining economic worker CPU yet.
7. Remaining canonical full validation scans / host forced chunk loads: diagnose
from actual current profile. No speculative rewrites or giant test campaign.

## Commands and receipts

JDK21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 forGradle/jcmd.
Runtime Java22 /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java
(JRE has NO jcmd). scripts/capture-runtime-jfr.sh PID 180s build/name.jfr schedules.
JDK21/bin/jcmd PID JFR.dump name=1 filename=/absolute/build/partial.jfr.
Java22 -cp build R238Jfr file.jfr >file.tsv2>counts (helper already built).
TSVCPU serveronly;WAIT>=10ms filter waitUntilNextTick idle; GC rows pause durations.
Avoid giant full-stack/event dumps; print grouped counts and bounded frames.
Do not run Gradle during claimed isolated runtime measurements. Read/edit okay.
/api/performance at100.100.78.29:8093 has recent64/10s, not absence proof;
/api/view economics. build/r232-rcon.mjs pale_mirror v3 inspect summary.
PMV3_SLOW_TICK logs every>80; HOST_TICK minecraft-through-PMpost, not all laterlisteners.

Pilot same scenario build/r239b-hot.json visitsClearwater440/80/0 andStonefield
-600/80/-1360,45s each; no gameplay-cycle acceptance from aerial frames.
FRONTIER_V3_PILOT_PORT=25117 FRONTIER_V3_NATIVE_PROCESS_ROOT=IMPLEMENTATION/build/r239-native-process
FRONTIER_V3_PILOT_PROFILE=pack FRONTIER_V3_PILOT_PACK_DIRECTORY=/home/rd/proj/pm-r115-client-pack.OWzKjN
scripts/with-private-xvfb.sh node tools/frontier-v3-test-pilot/src/run-scenario.mjs
build/r239b-hot.json build/NAME-hot-result.json >build/NAME-hot.log2>&1
20FPS, privateXvfb, runner exits client. No client running between checks.

Deploy clean detachedrelease, Gradle :pale-mirror-neoforge:build
:pale-mirror-neoforge:verifyPackagedJar -x test with
-PfrontierV3GrayboxDisabledModsCatalog=/home/rd/proj/minecraft/config/graybox-disabled-mods.txt.
Root preflight exactsource/artifact/sha/target/world/Java/service, publish existing
visuals unchanged, RCON graceful requestRconStop (credentials neverprint), wait
inactive+allchunks saved, install_hosted_pale_mirror, systemd-run --user sameunit.
Verify exactsha/world/service/not-before timestamp after Done/socket ready.
Do not systemctlstop wrapper before gracefulRCON. Full command examples in retained
build receipts/previous archive. Required runtime/pack histories unchanged.

Historical detail archived: docs/archive/continuity-r239-before-20261024-0255.md.
