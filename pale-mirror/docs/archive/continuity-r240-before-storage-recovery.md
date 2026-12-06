# Continuity Ledger

## Assignment
R240: investigate and repair widespread starvation/economic stalls. User explicitly
instructs proceeding to fixes once causes established. Main alone, no subagents,
no push. Commit/deploy coherent verified repairs; preserve live world for causal
comparison. No new goal requested. Russian progress updates ~60s.
R239's bounded ten-minute performance scenario passed, not a universal guarantee.
New long-run evidence: native150ms and READY174ms, retained as separate regression.
Canonical skills already read: performance, release, server ops, engine source,
client investigation. Implementation docs/server-thread-latency-r239.md retains
previous evidence; historical ledger docs/archive/continuity-r239-before-20261024-0532.md.

## R240 evidence / next work
Live same e764f89d7 world, ACTIVE, 359 residents; fresh snapshot tick1097073:
322 hungry, no completed trade/production outputs in last24000 analytics ticks.
Wheat abundant at Clearwater1064/Mossbrook1080/Southgate410 but no coal.
Stonefield coal83/wheat483 yet bakery STATION_LOAD/INSUFFICIENT_HEAT.
Hearthvale coal58/wheat400 same; its fuel courier6-6 stuck one block from station
port (-613,65,-22), COLDavailable, no retained route. Buyer-collection caravan5-6
stuck approaching same port; route diagnostic currently hides non-ServiceExit
contexts as other_context. Exact navigation cause remains to establish.
Stonefield seven pending actor-adoption saves/UNKNOWN_AFTER_RESTART retain meals
and claim all7bread. Courier2-6's meal due185253 remains held; fuel2 awaitingpickup.
Courier2-8 pending physical pickup since627887 holds HOT custody though unloaded.
Do not clear claims/replay effects without positive exact recovery evidence.
Incoming shipments count as station heat and suppress replacements; lifecycle
repair must precede balancing prices/reserves. Participant process diagnostic
exceeds8192byte response; need preserve core facts and budget optional sections.
Evidence build/r240-*.json/txt. Last recorded sale612691; historical restart gaps
mean not proof of absence of every unrecorded trade. R240a committed407687236: shared saved-body evidence and bounded async recovery
from existing actor probes; ordinary residents no longer require a scene to
request positive missing-unload-callback disk proof. Read-only movement diagnostic
uses registered providers; economic plan/price/reserve details budgeted.
31focusedchecks+guardrailsPASS, nativebody-lifetime25PASS with allworldssaved.
DetachedreleasepackagePASS. LiveR239stoppedgracefully10:58:35allworldssaved.
R240a installedandstarting10:58:45 invocation931da363424341c78795a01b3cc83106;
earlyverifybeforelistenerfailed, rerunafterDone. Sameworldretained.
No actualeconomyrepairclaimuntilnativeevidence. Remaining exactrouteblocker,
pendingphysicalpickupreceipt andeconomicmatching diagnosis continue.
Next: inspect shared recovery/path/access owners, improve bounded read-only
explanations, repair confirmed causal defects, verify fuel→bread→eating/trade.
RCON queries strictly sequential; concurrent output can interleave. Read PMV3_DIAG
JSON by kind rather than treating timeout as absence. No active test client/profiler.

## Working copies
Implementation /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror
(parent Git root), branch feat/baker-carry-orders-20260926, HEAD19106214f clean (final evidence-only doc commit over deployed e764f89d7).
R239ae native compressed-file output committed and deployed.
Detached release /home/rd/proj/pm-r229-analytics-release/pale-mirror cleane764f89d7.
Pack /home/rd/proj/minecraft HEADf631234 tracked clean; preserve .f0v-baseline/.
Commit each repo separately. Do not modify stale /minecraft/pale-mirror checkout.

## Current live server
LIVE R239ae e764f89d7, started05:32:52+05Oct24, Done05:33:03.
wrapper1104963/Java1104989, invocation5dc5cee8347445509c81af6a6eb7cf78.
OldADstop05:32:44 allworldssaved. Sameworld retained.
Package/preflight/freshverifyPASS build/r239ae-*.log. Normal Java22 launch,no profiler.
Extendedpilot2e4c5776-1aad-4f81-8238-195ab7f60f25PASS,05:33:14–05:40:30.
Client exited05:40:31. Monitor40samples completed05:43:17; no activeprofiler/client.
HOTautosave05:38:05, COLDautosave05:43:05 actuallevel.dat publication.
Finalnative12,324ticks max64.313890ms;107,096readyturns max34.118511ms.
No >80ms log.588.066sec sample interval19.99947TPS, canonical20.0811ticks/s
(catch-up);debtpeaked119,drained0whileHOT;finalCOLDdebt0.
Finalsummary revision2702332/instant729358:sceneConflicts0,inventoryConflicts0,
replicaCustodyDiagnostics0, oldincidentunchanged. Actualsameworld12settlements359residents.
Finalperformance.json/summary.json inbuild/r239ae-*; durable report
`docs/server-thread-latency-r239.md`, committed19106214f (docs only, no newbinary).
13focusedchecks+guardrailsPASS r239ae-final-gates.log;25nativebody-lifetimePASS
allworldssaved/shutdownnormal05:31:49. Package/preflight/freshverifyPASS.
FinalparallelRCONqueriesinterleaved responses: summaryCLItimedout despite valid
summarymessage; selectedJSONbykindexplicitly, do notclaimtransportPASS.
Nettyresetatpilotexit isnotnew simulationerror. No nativefailures/quarantine.
Server remainsactive sameworld; no push. Pack trackedclean, preexistinguntracked
.f0v-baseline/ preserved. Code/releaseclean. No furtherimplementationpendingfor
identified performancecut. Existing unrelated limitations belowremain.

## Previous live evidence (R239ad)
LIVE R239ad485ff5cf4, started05:20:12+05 Oct24.
unit far-frontier-v3-live.service, wrapper1072858/Java1072882,
invocation3280813e300b4e4da60cbd369716f989.
Runtime /home/rd/far-frontier-server; world frontier-v3-r232-distant-20261023,
seed126/r26, UUID2c8d4bfd-ac67-40a5-8f01-4b94c5936a4d. Java22 Generational ZGC4–12GiB.
Normal launch without profiler; package/preflight/freshverifyPASS build/r239ad-*.log.
Extended pilot ea8f9108-65ec-4994-ab3e-5f722bca152c PASS, exited05:27:48.
Clearwater→Stonefield→Clearwater→HOT300s→disconnect;20FPS, client now closed.
Custody/unchanged historical incident checks passed, scene/inventory0.
Transition native peaks54.30ms, READY35.22. HOT debt drained0; COLD0–4.
But native autosave tick6000 at05:25:25.774 took109.907710ms (longestPMstage2.336ms).
Task not complete. Do not report54ms as final max.
Later291.82/189.87/108.66ms ticks05:26:26 coincide async-profiler attach; wall stacks
prove CompileBroker mutex/deoptimization. Preserve but distinguish diagnostic overhead.
Monitor build/r239ad-throughput.log40samples completed05:30:35.
All profilers stopped/expired. JFR build/r239ad-save.jfr+tsv; wallprofile
/home/rd/.local/state/pale-mirror/profiles/r239ad-save-wall.jfr, build/r239ad-save-wall.tsv.
JFR r239ad-autosave.jfr started00:28:56UTC110s; no save stack caught. level.dat
mtime05:30 confirms next COLD save, no >80 log. Do not invent an exact COLD save duration.
No isolated performance claims after Gradle started05:30:56.

## Current repair R239ae
Actual pinned NbtIo.writeCompressed(Path) uses SYNC writes for every gzip flush.
Ordinary save-all reproduction05:26:45 shows2.4KB level.dat spends11.838+10.371ms
in two main-thread FileWrites. Source confirms compressed content + gzip trailer
flushed separately. Generic native compressed-file boundary now substitutes a
bounded stream that force(true)s once on close after full codec output. Caller
native format, temp replacement, backup, player events/receipts, synchronous
completion unchanged. No chunk-region interception or lost durability.
Helper FrontierV3NbtOutput uses FilterOutputStream/Channels and idempotentclose;
explicit byte[]write delegate avoids per-byte FilterOutputStream loop. Native
buffering retained, no whole-file copy. Failure propagates before publication.
NbtOutputTest covers large random compressed image, shorter replacement, closed
stream rejects writes, bad path failure. Existing journal recovery/player
wrong-target/identity/lifetime/corrupt-file tests included. No timing tests.
Final focused+guardrailsPASS build/r239ae-final-gates.log. Native body-lifetime25/25
PASS05:31:33 withallworldssaved/shutdownnormal05:31:49(build/r239ae-native.log).
Nativeintegration ranbeforefinalbuffered→filter streamsimplification; finalunit
checks coverclosed-streamsemantics, mixintarget/codecunchanged. Sameworlddeployed,
fullnativeautosave/performancevalidationabove. No timingtests/no worldreset.

## Earlier fixes and critical invariants
R239ab777cf19cb full native tick metric now wraps completeMinecraftServer.tickServer,
INCLUDING all NeoForgePost (vanilla ring excludesPost!). `hostTick` diagnostics/
observatory installed. Canonical native reentry guard independentoftelemetry.
R239ac d2d5cd843 removes per-chunk repeated save proof/global departure scan;
one final publication per native save/unload pass, exactsavedactor lookup,
UUID/owner/epoch/residence/body/health/items equality+duplicate rejection retained.
Journal admission counts exactmodifiedUTFsize instead of allocating second frame.
Six focused classes+guardrails,10journalUTF/recovery,25nativebody lifetimePASS.
R239ad485ff5cf4 preserves exactpositiveproof when autosave partially pending:
finalcomplete(storedAny||completePass), no globalabsenceproof.
PreviousACpilot PASS, max45.82/ready37.42 but didn'tspanautosave.
R239aa97aa528d1 productionstart calculation detached through existing immutable
worker/advice/exactcompletion;41production/kernelchecksPASS.
Earlier deliveries in linked docs: actorjoin/rawdeparture/worksite WAL async
prefixes; native entity ordered submissions/read/flush/close; exact memo keys;
local plan indices; singlecellgrowth durable operation; readinesspollround fix;
packetstationaryreset avoiding forcedchunk get; startupownercomposition.
Do not blindly change remaining native adoption/receipt barriers toasync.
Never restore rejected wallclock kernelcut (changedcanonicalinstant127vs123).

## Retained limitations
Historical incident diagnostic:v2:504:6:14:16:frontier:graybox:15:16:frontier:graybox:5
first/last revision2257046, occurrence1, instant609746, awaitingReviewtrue.
OldqueueIDcollision fixed; retain explicit unchanged assertion, no reset/erase.
Old8 ambiguousFIELD_PROJECTIONprepared records Stonefieldsource2081274cells33–40:
noeffectSaved/ownerClosedfalse, not repaired. Never replay uncertain tickets.
Pilot workersCold=true is not miningprogressproof. Probe is exploratory performance/
custody, not M3 or full productioncycleacceptance. Nettyreset atpilotexit notsimfailure.
Economicworker heavy but no proven same-inputredundancy: don'tcacheincompletekeys.

## Commands / tools
JDK21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 forGradle/jcmd.
RuntimeJava22 /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java.
Sourcezip /home/rd/.gradle/caches/neoformruntime/intermediate_results/sourcesWithNeoForge_034425471245ef60814fd8a6bacf730e5ebfc891_output.zip.
JFRcustom absolute build/r239n-short-waits.jfc. Binary parser Java22 -cp build
R239ShortWaitsJfr file.jfr >tsv2>counts, R239Wall forwall samples, R239Window VMwindow.
Filter outputs tightly! No giant jfrJSON/dumps of allidle parks. ProfileexplicitownedPID.
Readonly RCON node build/r232-rcon.mjs pale_mirror v3 inspect performance
stderrREPLY framing (remove newlineREPLY). General save/stop use existing
requestRconCommand/requestRconStop frompilot/src/rcon.mjs; propertiesread secretsnotprint.
Read-only diagnostic CLI rejects save-all; proper generalcommand module allowed.
Monitor build/r239-monitor.py PREFIX COUNT every15s; separate benchmarkfrombuild.
Pilot build/r239ad-hot.json17actions, resultJSON/log; packprofile, privateXvfb,
20FPS, ports25117, pack/home/rd/proj/pm-r115-client-pack.OWzKjN;oneclientonly.
Native slice body-lifetime (NOTscene-body-lifetime). Require25PASS+allworldssaved;
invalidslice canexitGradle0 so read receipts.
Deploy fromverifiedclean detachedref; build+verifyPackagedJar(-xtest), rootpreflight
exactsource/sha/world/java/unit, publish existingvisuals, gracefulRCONstop,
inactive+allworldssaved beforeinstall. install_hosted_pale_mirror rootlib; systemd-run
sameunit runtime/scripts/run-server-java22.sh; freshverifyafterDone/socket.
Exact commands in retained transcript/build/r239ad-* logs. No push.
