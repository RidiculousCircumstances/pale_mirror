# Continuity Ledger

## Active task
R239: eliminate evidenced main-thread blocking/redundant scans. User requires tick
peaks <=80ms, authorizes fundamental/elegant redesign. NOT ACHIEVED. Main alone,
no subagents. Commit/deploy coherent verified changes, no push. Preserve current
world for comparison; worlds otherwise disposable. No new goal requested.
Russian meaningful commentary ~60s; continue, no premature completion claim.
Canonical AGENTS read; retained skills worldgen-performance, release-verification,
test-server-ops/refs, pm-client-investigation, pm-engine-source already read.

Implementation /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror
(parent Git root, branch feat/baker-carry-orders-20260926), HEAD485ff5cf4 clean.
Detached release /home/rd/proj/pm-r229-analytics-release/pale-mirror clean485ff5cf4.
Pack /home/rd/proj/minecraft HEADf631234 tracked clean; preexisting .f0v-baseline/
untracked. Preserve both histories.

## LIVE and current work
LIVE485ff5cf4 R239ad, invocation3280813e300b4e4da60cbd369716f989,
started05:20:12+05Oct24, wrapper1072858/Java1072882.
InstalledafteroldACallworldssaved05:20:03.
Package/preflight/freshverifyPASS build/r239ad-*.log.
Normal Java22/ZGC launch without profiler. Extended pilot ea8f9108-65ec-4994-ab3e-5f722bca152c PASS, exited05:27:48; scene/inventory0, oldincidentunchanged.
BUT targetFAILED: fullnativeautosave tick6000 05:25:25.774=109.907710ms,
longestPMstage2.336ms. EarlierHOTtransitionmax54.30ms/READY35.22; debt drains0.
Later291.82/189.87/108.66ms at05:26:26 are attached async-profiler startup:
wall stacks prove CompileBroker mutex/deoptimization; don'tpresenttheseasordinary
productpeaks, don'terase109autosave. build/r239ad-throughput.log40samples ends05:30:35.
BoundedJFR r239ad_save finished05:28:25, build/r239ad-save.jfr+tsv.
Wall build/r239ad-save-wall.tsv, profile /home/rd/.local/state/pale-mirror/profiles/r239ad-save-wall.jfr.
Manual ordinarysave-all05:26:45 captured ~22ms nativelevel.dat syncFileWrites:
NbtIo.writeCompressed(Path) uses SYNC_OUTPUT_OPTIONS, gzip emits multipleflushes.
level.datonly2.4KB. Main-threadmetadata/player/entityserializationalsoinpath.
No PMjournalstallproveninmanualsample, don'tblindlyasyncsavedata/barriers.
JFR name r239ad_autosave110s attached05:29 (~to05:31), sameJava1072882,
filebuild/r239ad-autosave.jfr capturesactualnextCOLDautosave~05:30:25.
Next: identifyfullcost, repairnativeautosavepath withorder/recoverypreserved,
focusedchecks/commit/deploy then actualHOT+COLDautosave verification. NoGradlewhilemeasuring.

R239ad485ff5cf4: staticclosurecorrected autoSave partialsuccess admission to
storedAny||completePass, retainingoldpositiveperchunkproofonceperbatch; wholly
pendingpassstillfailsclosed, noabsenceproof. compile+guardrailsPASS r239ad-gates.
EarlierR239ac d2d5cd843 native25body-lifetimePASS/allworldssaved; sixfocusedunit
classes+guardrailsPASS; journal10withUTFkeys+actualbytecountPASS. No timingtests.
R239ac probe b6f5ece6-cc86-4ad4-9bca-b971391f8f47PASS, exited05:18:29:
completehostmax45.82ms, ready37.42ms, priorrepeattransition<=45.82ms.
HOTdebt110→0stillconnected,COLD0–4. JFR+monitorstopped05:18:49 beforeadGradle.
No client now untilfinalprobe starts. Do not resetworld oreraseoldincident.

R239ac d2d5cd843: repeat80.174248ms fulltick at05:08:57.572. Wallprofile
/home/rd/.local/state/pale-mirror/profiles/r239ab-transition-wall.jfr captures
CarrierJournalImage.encode→rawdeparturepersist inside per-chunk store callback.
Staticproof: eachchunk completed3growing savebatches, departureproof scannedall
lifetimehistories. Fix movescomplete after nativeprocessUnloads/autoSave/saveAll
passes, keepsnative per-writejournalprerequisites. Exactpositiveproof indexes
savedactor thenmatchesallUUID/epoch/residence/body/health/hands/duplicateUUID.
Genericjournaladmission calculatesexactmodifiedUTFframesize, removessecondfull
serialization/copy solelyforlength. Immutableownedbytes/singlewriterunchanged.
Focused6classes+guardrailsPASS r239ac-gates.log. Journal10testswithnonASCII/null/
surrogatekey+actualappendedbytesPASS. Native25body-lifetimePASS+allworldssaved
r239ac-native-final.log. Firstattemptinvalidscene-body-lifetimeslice, notaccepted
(despiteGradleexit0), correctrunabove. Package session70671 pending. Needpreflight/
publish/gracefulstop/install/startsameworld, thenHOT/COLD/5minautosavemeasure.
ABpilotpassed; peak80.17/ready32.11, HOTdebt332→COLD4. Monitor1038918+JFR1037731
stoppedbeforeacGradle (~05:12). No client now. Oldsinglehistoricincidentretained.

Sameworldfrontier-v3-r232-distant-20261023. Package/preflight/freshverifyPASS
build/r239aa-*.log. Oldz shutdown04:59:45 all dimensionssaved.
R239aa commonproductionstart detached viaexistingimmutableworker/advice/exact
completionprotocol. Gates41production/kernelchecks+guardrailsPASS. Committed,
packaged,published,installed. No push. Pilot build/r239aa-hot-result.json active
session34686; monitor24samples session73667 build/r239aa-throughput.log. Startup
JFRr239aa_short_waits duration720s onliveJava (findexactPID beforedump/stop).
aa pilotd93a3776-e10d-4d65-a6a6-b7193d437886PASS exited05:05:31. One86.632462ms
transitiontick05:03:16.778; noCPUstackinsideexactinterval/noGC/longparkproven.
JFRbuild/r239aa-transition.jfr+tsv; VMbinarywindowreceiptnoGC/safepoint. Needwall
profileduringNEXT transition. aa90swallonlylateridleinterval, no newpeak.
HOTdebt888,COLD678then717; longerdrainnotyetproven. Profile+monitor1022263stopped
05:06beforeabGradle. build/r239aa-short-waits.jfr41MB. Noisolatedperfclaimafterstop.
Oldz pilot424bdb6b-0a6e-436a-b3b2-fe44d1fb3d4dPASS; tailoverlapGradle,semanticsonly.

R239ab777cf19cb: complete tick measurement viaMixinWrapMethod instead ofNeoForgePre/
ourPost. NativeMCtickring actuallyrecordsBEFOREPost; previousPMspanmissedlater
listeners. Newdiagnostic`hostTick`, observatoryconsumerupdated. CanonicalResumption
ownsindependentnative-reentryscope (telemetrymustnotcontroladmission). No behavior
budget/order/clockchange. compile/guardrails/ReadyTurn+PerformanceDiagnosticPASS r239ab-gates.log;
observatory2testsPASS. Package session81789 ongoing; thenpreflight/publish/deploy
and installobservatory via root script fornewhostTickkey. No new timingtests.
80mstargetNOTcomplete: aa measurementongoing; earlierz86msreadyproductionfixedaa.

R239z a9a570d56 optionalZeta initialization:onepinnedpublicrecipeowner atServerStarted
withgetServercontext(ProxyABI), noeventbus/fakeworldtick/clockadvance/forcedflags/
privateaccess/copieddigest. Ownermutex/readiness/reloadretained. Absentnoop,
unknownversionwarnsnativefallback. Actualinstalledbytecodebuild/r239y-zeta-bytecode.txt,
ModLenssnapshot lacksZeta. compile+guardrailsPASSbuild/r239z-gates.log.
PreviousY666dd63b7 firstlive host75.42/ready55.69, HOTdebt549→COLD2, pilot
48f4b754-98d7-401a-8eb4-163b6fcb3fabPASS. Savedall04:51:13. Samebuildrestartpilot
12f112dc-a2ec-4ce4-beeb-93af5fa5f6c1PASS,no newconflicts, butfirsttick102.498ms
ZetaRecipeCrawlHandler.load/onTick; no longGC/safepoint/park. Fixedzstartup.
Yshutdown04:55:59 allsaved. Noreset. Nettyconnectionresetonlypilotexit, notsimerror.

R239y committed666dd63b7:
- Shared bounded immutable protectionviews withcompletekeys; worker/reducerreuse.
- Asyncjoinpublication +generic orderednativeEntityStorage submissions. Actor
inspection/admission exactJOINprefix retained inexistingweakresidencyrecord.
Nativewrites waitactorjournalprefix; reads/sync/flush/close cannotbypassheldwrites.
Sequenceadmission, notIOcompletion; Minecraftretainsbatching. No servercallback
fordrain. Failedjournal failsdependentstorage, nofalseabsence.
50focusedchecks+guardrailsPASS r239y-final-gates.log;25nativebodylifetime+guardrails
PASS r239y-native-final.log. Firstnativefailed4checksfromoverbroadgateawaiting
laterownermetadata; correctedexactjoinreceipt, keptthoseassertionsunchanged.
Nativebodyreturn nowawaitsdurableRUNNING. Initialgate1009linefacadefailed;
prerequisiteowner movedtoexistingPersistenceObservers,facade1000lines,finalPASS.

PreviousXpilot PASS71021f98-5c14-4540-b02b-7785e6256448, exited04:37:22.
Sourcecustody2liveRegions→0afterreturn; no newconflict. workersColdtrue throughout,
notactualminingprogressproof. LastXdebt0–11 after329peak. Max147.219694ms
HOTreturn04:36:33.081822/sample3326 preciselyserial4–6ms observeJoin WALwaits
(r239x-mid.tsv). Readyturn81.005502ms04:34:07.889 extraction_area_extended.v3
mainrebuildsprotection alreadycomputedworker(early.tsv). Bothaddressedy.
Xgracefulstop04:45:06 all dimensionssaved. Noreset.

R239x0220876aa delivered:
- GoodsSaleQuotes exact immutable orderindexperbuyer; logistics+sourcing avoid
fullmarket scans. SourcingMarket separates observedquotes fromcapacityvaluation,
sharesonlysamefullstate+buyer+instant. Negativewithdrawal/changedcapacitytestPASS.
- ProcurementTravelForecast.between exactbootstrap/missions/groups/surfaces/
actorlocations acrossstockdrafts. MobilecontainerchangedpositiontestPASS (initial
outofboundsfixturecorrected). Receivingcapacity stillfullstate.
- Nativeworksiteunload capturesphysicalwitnesses+asyncpersistonly; existing
beforeTurn whole-regiondurabilitygate ownsRELEASE forloaded/unloaded/recovery.
ExactcurrentSETTLEDwitness withactualmismatch becomesEXTERNAL, survivesrecovery;
unresolvedeffectreceiptneveroverwritten. Same releasepath forinactivecachedchunks.
Focused semanticgatesPASS r239x-gates.log (initialfixturefailureonly) +r239x-final-
gates.log: sourcing,toolpurchase,11consolidatedtrade/recovery,7worksitewitness,
9blockjournalasyncreceipts/failure +guardrails. No extra timingtests.

R239w2a134f658 previouslivepilotd98cca8d-c16e-4704-ba05-a1032a46b55b PASS,
ended04:28. Hostmax69.29 beforelogout82.074298ms04:28:00.695/sample5240;
JFR shows4nativeextractionRELEASE waits4–6ms forWAL. Fixedx. Debt0→241HOT→0,
COLD0–68. Profilesstopped04:30 beforeGradle. 116.64msreadyturn04:23:46.514
coincidesJFRstart04:23:46.494; originUNCONFIRMED, don'terase. Retainedworld
shutdownsavedalldimensions04:33:23. No newincidents. build/r239w-* receipts.

R239u03e796cda delivered queue dueprefixindex, exactsavedbodyadoptionlookup,
deferredsinglecellgrowth withdurablefieldadmission. Focusedgates+20nativefield
turntestsPASS. Pilot max70.14 over3341ticks butdebt90→944→1075, notcomplete.
R239vfeba97f41 delivered exactidentityhash scopedmemo, perbuyer marketindex,
protectedlandcolumns exactdependencies, removedthreadlocal-onlygloballocks.
40focusedtests+guardrailsPASS. Live120msstartupSceneBehaviorRegistry lazyload;
HOTdebt645,COLDfluctuated630–865. R239w2a134f658 resolves actualclosedscene
compositionduringstartup; physicaltests+guardrails r239w-gates.log andactual
ResourceSiteHarvestSceneExecutorTest r239w-registry-gates.log PASS.

Fullworkerprofiles MUST use binaryR239WorkerJfr parser or jfrprint --stack-depth128;
defaultjfrprint truncates5frames. r239v-worker.tsv proves GoodsParticipantProcess
3164/4000samples, TripPlanning3019, OrderMatching1519, TripAssembly949,
Sourcing584, GroupRendezvous430. InitialMinimum reserve calculation dominates
GoodsParticipantView: EquipmentReserveSupply→EquipmentRecipeValuation→sourcing
andLogisticsReserveSupply→ProcurementTravelForecast. NO speculation freezingdraft
consent. Rendezvous cache geometry identity maythrash; notchanged.

R239t profiling/pilot finished04:03:38. Pilot fa6e8173-ec92-431f-8be7-286e7c4e737d
passed bounded observational assertions, retained exact R239r incident unchanged;
instant619506. Firstlogin max76.98ms; later90.91/96.59ms transitions fail80ms goal.
JFR proves globalfirstAdmissions scan atnativechunksave and~50ms synchronoussingle
cellfieldprojection waits. Profiles stopped04:04 beforeGradle.

R239u committed03e796cda, implementationclean. Detachedreleaseclean03e796cda, deployed asabove.
- queue dueprefix incremental; nextdeadline existingindex.
- adoption observesactualsavedbody declarations+exactindexedlookup, notworldhistory.
- production singlecellgrowth usescommondeferredoperation; fieldadmissionawaits
exactdurablereceipt, interruptionhandleswaiting aspending.
Focusedqueue/kernel/adoption/composition/firstadmission+guardrailsPASS.
20nativefieldturntestsPASS, splitbatchrecovery+deferredsinglecell resultincluded;
GameTestshutdowncomplete/GradleBUILD SUCCESSFUL r239u-native.log.
Next: package/preflight/gracefuldeploy sameworld, freshverify, pilot+JFR sameflow;
continueidentifiedsources until80ms target. No goalcompletion/no push.

R239r f8eefeb40 failed03:53:10+05: `review ID collision`, first COLD extraction
instant609746. Queue rejected different deadline at same stableID beforecommit;
all dimensionssaved. b34e0b388 R239s fixes genericcoalescing: sameowner/kind stable
address accepts earliestdeadline; foreignowner/kind/priority/cost stillreject.
Queue/kernel WALreplay/extractiontests+guardrailsPASS. R239s live progressed to
613128/debt5; peaks136.9msfirsttick(vanillaRaids→DebugPackets classloading),89.1ms
firstlogin(objectboards46.8ms). TwoHOTtransitions no>80ms. Pilot e3344c26 failed
zero-conflict assertion solely retainedR239r incident revision2257046, oneoccurrence
at609746. Receipt build/r239s-conflict.txt. DO NOT ERASE. Current tpilot explicitly
checks sameexactincident unchanged andsummaryconflicts1, no new failure.

R239t b1751af88: boardgeometry usedto compile allworldstructurecells onfirstlogin.
Now declarationindex, lazily derive onlyrequestedowner's exactfootprint through
sharedgrayboxgrammar. Bounded pergeometrycache, scars/contaminationreadfresh.
39readability/graybox+7architecture +guardrailsPASS r239t-gates.log. Initialtest
invalidlossmissingsemanticpart corrected fromactualplan. Clientnochanges.


COMMITTED R239r a1360c496 +f8eefeb40 (registry declaration) plusR239s above:
- Exact96ms path: ExtractionHotObserved command planner called
  ExtractionDevelopmentContinuation.appendAfterObservation -> demanded -> full
  production/economic supply/forecast. Physical fact confirmation must not plan
  future development. Now requestAfterObservation emits existing coalesced
  ScheduleEffect.ReconsiderationRequested for detached settlement extraction review
  at tick+1; exactfact/job continuation unchanged. Registered payload. Existing
  ExtractionDevelopmentReplayTest now proves command does NO pathfinding, review
  owns requests/recovery. COLD block extraction uses same wake.
- Immutable terminal route/itinerary dependency proofs cached per search and
  prepared on worker calculation side. Itinerary hint publishes once rather than
  every refinement slice. Compatible rebase preserves exact surveyed tokens.
- Graybox Cursor chunk lookup indexed, shared across overlay/staging replacements;
  no repeated whole-plan linear lookup on chunk send/load. Ordered traversal kept.
- Navigation service composition moved to startup, async recovery preserved.
  PhysicalTurn.beginRecovery validates registry and hydrates field owner before
  ordinary ticks. JFR firsttick107ms was ASM classload planner;123ms physical
  registry classload+geometry;83ms fieldwitness hydration/classload. This moves
  initialization to real startup, no fake world tick/warmup/outcome.
- Gate first attempt onlyfailed guardrail1000lines/style. Fixed by grouping physical
  startup in existing PhysicalTurn and removing redundant indexed-lookup helper.
Verification complete:46focused frontier/adapter +guardrails,2native block
extraction PASS; packagePASS. f8eefeb40 additionally declares coalescible review
capability in closedregistry and tests it. R239s fixes same-ID queueintegration
missed by those tests; deployment rejection above, no performanceclaim.

## Delivered recent fixes / lessons
052a324da R239p: cooperative polling starvationfixed. Earlier oneaction quanta
promoted8heldpolls everycontinuation whileclassifying8 => neverdrained. Pollround
now exactcanonicalRevision+targetInstant, capturedcount/cursor. Changedrevision/time
reopens; timelesspublicpredicate selectionfresh. Native entity return reads await
async journal onEntityStorage's own mailbox (nativeflush candrain), reservation
retained,failedreceipt blocksdeserialize. Player basephysics waitscompletedterrain
bbox+1 usinggetChunkNow, network/inventorycontinue.25nativebody+focusedtestsPASS.

R239p live205.8mslogin source preciselypacketlistener.tick→absMoveTo→setPosRaw→
NeoForge unconditionalgetChunk→managedBlock. Sameposition reset requestschunk!
a524afc0f R239q: stationary reset preserves interpolation/rotation withoutsetPosRaw
ifterrainnotready, actualmovesstillnative. Also rawentitydeparture prefixand
NativeOperationSaves acknowledgement async; saveddeparture publication/peractor
releasefence/native markerpruning stilldurabilitygated. Transitionold128.6ms
contained30.17ms repeatedrawdeparturefsync. Focusedledger+25nativebodyPASS, safe
shutdown. Invalid extraGameTest required PMdimension absentfocusedfixture; removed
invalidtest, livepacketpilot isactualclaimtest. No40testritual.

b797746e6: oneaction readiness quantum, ordinaryBoundary preserved acrossyields;
common per-recorddurability receipts, actor checkpoint/discardawaitexactprefix.
e4631e445: scene reclaimer nowusescommonbodyexecutionreadygate; fixedrestartcrash.
Settlementvisibility fixedowner/chunkindex andfixedhalo (oldgrowingroadset
accidentallyincludedtransitivefarroads).
Earlier fixes+failures in implementation docs/server-thread-latency-r239.md and
archive docs/archive/continuity-r239-before-20261024-0350.md.
NEVER restore rejected wallclock kernelcut (changedcanonical instants127vs123).
Greenconflicts/quietticks alone neverproveprogress; comparetime debt too.

## Remaining leads
- Native adoption/saveddeparture publish still sync barriers; observeJoin fixedy; musttraceauthority/recovery beforechanging, notblindasyncswap.
- Economicworker GoodsParticipantProcess heavy; evidence from older profiles,
remeasure aftercurrentchanges. No speculativecaching with incompletekeys.
- Old8 FIELD_PROJECTION ambiguouspreparedrecords Stonefieldsource2081274 cells33–40:
no effectSaved/ownerClosedfalse, retainedconflictsgreenmissesit. Neverreplayuncertain
preparedtickets/resetworldtohide. No repair yet.
- Pilotinitial ReceivingLevelScreen30s ataircamera80; chunkreceivedbutsectionnot
compiled. LaterClearwatervisit2–4s rendered. Separatepresentationuncertainty.

## Tools/receipts
JDK21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 forGradle/jcmd.
RuntimeJava22 /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java.
JFRcustom absolute build/r239n-short-waits.jfc (relativepathfailsdespiteexit0).
Java22 -cp build R239ShortWaitsJfr file.jfr >tsv2>counts. CPUserveronly,WAITall,
stackssemicolonseparated. R239Wall supportsprofiler.WallClockSample weighted
samples/timeSpan. OnlyprofileexplicitownedJavaPID, <=120swall viaexistingwrapper.
RCON node build/r232-rcon.mjs pale_mirror v3 inspect performance > /dev/null2>file.
Repliesstderr, remove newlineREPLY thenparseJSON. No secrets inoutputs.
Journal timestamps via journalctl -ojson __REALTIME_TIMESTAMP for exactpeakwindows.
Pilot existing build/r239b-hot.json,20FPS, privateXvfb, packprofile, exitsbetweenchecks.
Deploy clean detachedrelease, build+verifyPackagedJar(-xtest), rootpreflight exact
sha/source/world, publish existingvisuals, gracefulRCONstop, waitinactive+all saved,
install via rootlib, systemd-run sameunit, freshverifyafterDone/socket. Full args
in prior archive/transcript and build/r239q-*. Standingnopush.
