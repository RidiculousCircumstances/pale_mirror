# Continuity Ledger

## Assignment and authority
Latest user: «Приступай к системному фиксу» hunger/economic/logistics deadlock R242.
Main alone, no subagents, no push. Fix proved causes, commit and deploy verified scoped repairs.
Need actual production, meals and trade in HOT/COLD; conflict-only green is insufficient.
Old R241 world preserved; fresh R241i operational baseline live. No body recreation from absence or cash/food injections.
Worlds disposable per user, but do not reset to hide an unresolved defect. Russian updates ~60s.
Skills retained read: server ops, release, performance, engine source, client investigation.
Prior evidence: implementation docs/world-recovery-r241.md; governance
 docs/archive/continuity-r241-before-economy-continuation.md.

## Checkouts / runtime
IMPL /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror (parent Git root),
branch feat/baker-carry-orders-20260926, HEAD7442b7a24 with R242 WIP; deployed code73ee3131f.
RELEASE /home/rd/proj/pm-r229-analytics-release/pale-mirror detached73ee3131f clean, built.
PACK /home/rd/proj/minecraft HEADf631234 trackedclean; preserve untracked.f0v-baseline/.
Do not edit stale PACK/pale-mirror. Separate histories; no push. Governance substantial priorWIP;
our execution-semantics paragraph+ledger uncommitted, do notstageall.
Runtime /home/rd/far-frontier-server, unit far-frontier-v3-live.service, actual JVM2291285.
Invocation bcc0b6a0ade44181b57b6b25ecf30fae started13:48:01+05 on2026-10-24.
Fresh verify PASS build/r241i-deploy-verify.log, artifact hash build/r241h-sha512.
World frontier-v3-r241i-clean-20261024 seed126/rulesetr26,
analyticsUUID a99aa331-c807-4e41-86fb-e94dd9680c3f. Old R241 and R232 preserved.

## Implemented / verified repairs
2fbd73766(A): canonical-only advance omitted commonbody/player authority, advancing hunger while
physical meals/work froze. Sharedboundary nowrejects unsafe advance. HOTrejection + COLDadmission
proved; Ada6-3 fed37836, all12towns0hungry44422. No forcibleunload.
4627aaae6(B): analytics omitted workerstation RECIPE; now actualinventorydeltas, no historicalbackfill.
165d32966(C diagnostics), a2d00c3a6(D): scenes closed physical hand binding while commonbody stayed.
Common releaseWithRetainedHand preserves exactbinding untilbodyretirement; station/harvest migrated.
Narrow historical recovery requires exact retiredworkreceipt/job/site/layout/epoch/lastordinal,
actor/UUID/cargo/closedscene/nopendingeffect. Not countmatching alone.
MayaBaker6-25 sameUUID e8f84460-050c-33e3-acb2-cfcc078c341b recovered harvest6-7,
completed137822/confirmedphysicalreceipt; IDLE/NOURISHED138127. Dnative6→7→6 final140722zero conflicts.
4f2388049(E): idle forge/smeltery eachburned1coal/1600heat, bakery0withacceptedwheat (snapshot175251).
Fuel demand AND burning now bounded by accessible ingredients/admitted shipment/acceptedworkerinput;
closedcapabilityproviders, commonenergy nojobinspection; supply byoutputdeadline thenID.
21focusedtests+7architecture+guardrails/build/packagePASS. LiveSouthgate baked5bread189744.
No refund or pricechanges. Initialemptyforge tests now provideactualinputs.
14e2fbbb4(F), ba0956784(G): exactsaveddeparture wakes boundedActorProbeSchedule; pendingjournal,
savedpositioncheckpoint andambientdrain/release retain continuation instead ofanotherrostersweep.
41Ffocusedtests, Gdeparture/queue/lifetime checks+guardrails PASS.
G native10→6 final261932 zero conflicts; same10-30 epoch5 unload13:30:44, BODYnull/ambientCLOSED
snapshot261717 observed13:31:27 (~43sec sampledcompletion; Ehad>2min). Noinstantallbodyclaim.
73ee3131f(H): Gearlydisconnect left6-19 PREPARED epoch7 thoughresidence10 insertedandsaved.
Admission requiredliveMob; departure only RUNNING/AMBIGUOUS. Copiedactorrow hasexactbodydeparture,
savedmarker+body-admission-v1 outbox. Bodyoperationowner nowconfirms already-savedinsertion using
exactnative savedparticipant/ticket/declaration/UUID/epoch/residence, thennormaldeparture.
No entitycreation orguardbypass. 27focusedbody/admission/confirmation/queuetests+guardrailsPASS;
cleanreleasebuild/package/preflight/deployPASS. LiveLena6-19 CLOSED/NOURISHED266786 afterrestart.
COLDrequest100 then COMPLETED266949. Evidencebuild/r241h-lena2.txt andadmission-performance.json.
Allnativechecks exploratory; notM3/fullnativeacceptance. Clientsclosedbetweenchecks/20FPS.

## Final operational checkpoint (14:04)
Code A–H committed/deployed. Evidence docs committed7442b7a24; no push.
Retained old world stopped normally at300270:89settled sales but Southgate40,
Mossbrook25, Sunreach24 hungry. Preserved intact, not economic recovery.
Fresh baseline excludes historical fuel/admission losses, same seed/rules/binary,
no resource/cash injections. Reset does NOT prove market equilibrium.

Fresh native Southgate→Hearthvale run c238fbe7-0866-4b0e-8fec-97d051b51c9b
completed2697, frames viewed, zero retained conflicts. All bindings closed after
client departure; COLD advance admitted3168. Native revisit Southgate run
00f9d98c-e84a-4d20-bca8-2c7d44c8343f completed43765 zero conflicts,41nourished,
150availablebread; night/occludedframes do NOT prove continuous HOT harvesting.
Preceding field-camera attempt invalid (boardheight vs lowerroof), method timeout,
not productfailure. Ground-level scenario corrected without changing product.

Final COLD monitor completed70500, no fastforward outstanding. At70550:
2036wheat harvested,128coal mined,116bread baked,745bread consumed,4settledsales.
All12towns0hungry at63643; final0–2hungry/town, repeated consumption confirmed.
Production is operating, but bootstrapfood remains part of consumption;
self-sustaining long-term economy not yet proved. Summary70180 zero required,
scene/inventoryconflicts; no new invariant/quarantine. No accumulatedroutequeue.
Evidence build/r241i-final-{economy,performance}.json, final-summary.txt,
final-cold-observation.jsonl, hot-result.json, farming-ground-result.json.
Test client CLOSED, all monitoring/acceleration helpers ended. Native tickrate20
confirmed server log14:03:19. Server remains on, normal speed, no active test run.

Performance still OPEN: final64 COLDticks mean0.777ms/max4.602ms, but freshnative
firstvisit peak1701.770ms. 80ms bound NOT achieved. OldH JFR transitionvalidation
169/595samples; policyvalidation12, reportJoin via getNow notblocking.
FreshI HOT JFR17 real mainthread WALwaits total225ms/max23.109ms:
vanillagrass randomTick→setBlock→ExtractionBlockWrites.observe→
ExtractionGeologyInvalidated→FrontierFileStore.append/flushPendingBlocking.
External before-writefences outsideasyncpersistence turn confirmed blocking;
not proved cause of1.7secpeak. Preserve durablebeforeeffect protocol iffixing.
JFR build/r241i-hot-runtime.jfr and hot-{blocking,samples}.json.
OldH fullJFRJSON2.3GB, avoid dumping/reparsing unnecessarily.

## New hunger investigation R242 (18:07–18:16 Oct24)
Latest user asks why many hungry again; read-only diagnosis, no new code/deploy/reset.
Same fresh R241i world at365464:9Southgate41/41,10Mossbrook39/39,12Sunreach24/24,
4Redwillow36/40,8Ironmeadow28/35 hungry. Runtime active, no retained conflicts at365762.
9/10/12 have zero bread/coal but201/946/1333wheat respectively. Cash45.840016/29.545352/0.
Sunreach completed only purchase2coal for100coins at64108, zero realized exports.
Southgate bought9coal total, spent99.999999, later earned45.840015 fromgrain; nofuelnow.
Other settlements own plentifulcoal:8has120,11has111,4has82. Not globalcoalexhaustion.

Exact copied snapshot365627 build/r242-hunger-snapshot.bin. Offline traced copies of
GoodsTripPlanning/Assembly/DeliveryPricing in build/R242*.java (not production edits),
build/r242-trip9-with-cost.txt: Southgate coal matches15–24units possible at~1.89–3.06coins,
but ALL buyercollection candidates fail ExpeditionCrewAdmission.canFeedBeforeTravel.
ALL sellerdelivery candidates fail INSUFFICIENT_PROCUREMENT_FUNDS: provisions valuation
alone165.696316–579.937106coins vs45.840016available. GoodsTransportValuation uses global
historicalbreadreference41.424079each;4–14bread forjourney. Last1bread traded41.708030
at311088. This is concrete hunger→nojourneyprovisions + unaffordableexternaldelivery trap.
Price math: GoodsEconomicPricing caps per-unit willingness by whole purchasebudget;
SellerPriceDiscovery maximizes proceeds over quantity/price breakpoints and prefers
fewer sold on equalgain. Matchingexecutesask, no forced lowprice. No pricingchange yet.
Crew selection additionally always uses first eligible prefix;4-11 and8-14 canfeed but
first4-36/8-30 cannot in same snapshot. Necessaryeligibility defect, not proof later
fulljourneywouldsucceed. No workaround toskipprovisioning authorized/implemented.

4/8 are not same emptyfuelcase: bakeryactuallyproduced17/15bread between365464and367094;
8job903 progressedPROCESSING→DEPOT_DELIVERY, actor1605→1609 by368239, no route/bodyblock;
4jobchangedto914.8-27 lifeWAIT FOOD_STOCK while continueswork; breadnot yetavailablewarehouse.
Do notclaimeveryhungrytownexplainedbybankruptcy or oldHOTbug. Outputs/transport insufficient.
Evidence build/r242-hunger-{view,perf,later,final}.json, process9/process8, hunger-read,
life8-27/job8/summary.txt. No testclient/acceleration used. Sourceclean7442b7a24.

## R242 implementation and verification (18:46 Oct24)
IMPL clean commits58448ffc6 + f2d802fe5. Shared GoodsProcurementTransport compares both modes;
GoodsResourceValuation uses physical capacity ports, independent of historical output price;
actual acquisition bounds bids; provision-aware eligible crew selection excludes work cargo.
No schema/world reset or economic injection. docs/economic-logistics-recovery-r242.md.
Actual GoodsTripPlanning on copied365627 admits7coal seller6→9 for14.933429+19.979078freight,
4coal6→10 for8.533388+14.984304. Offline admission only, not receipt evidence.
Latest4056279/10 waittransport/provisions; diagnostics build/r242-current-crews.txt:
most suppliers eligible but insufficientjourneyfood,7 has suppliedcrew. Need observe recovery.
Finalfocused pricing/crew/source suitePASS, build/r242-final-focused.log.
RELEASE old /home/rd/proj/pm-r229-analytics-release/pale-mirror detached58448:
full verification session25905 stillfrontiertests; adapter858/domain324/visuals79PASS.
Native406:404PASS,2FAILcombat/patrol (documented exactnames in sourcedoc); fullgateRED,
not waived. OldIMPLaggregate40798 superseded and oldworker2874985 intentionallyterminated.
FINAL RELEASE /home/rd/proj/pm-r242-economic-release/pale-mirror clean detachedf2d802fe5:
build/guardrails/package session45689, log IMPL/build/r242-final-build.log.
f2d802fe5 DEPLOYED18:47:29 to sameR241iworld; verifyPASS PID2914870,
invocationc331d15f1cf7495aa4d0f8d4a7c5e1aa, hash5d530e72...d45a529c.
Observe session80410 target575000, hostacceleration41682 until18:53:52 restores20.
Additional PROVED live service head-of-line bug: Ashcross donkey5 carries192wheat,
approach since349549; snapshot417668 exact two-surface path clipped byavailable=false.
Far provisioning claim5-6 wins lexicalownerID ahead of3nearbycouriers. IMPLpending
ServiceAccessCoordinator common workordering: occupied/committedentry, then distance,
requesttime andstableID; boundary.distanceFrom; focusednegative ServiceAccessCapabilitiesTest.
Offline samecopy nowavailable=true/full2step path (build/r242-access5-fixed.txt).
Focused access/meal/trade suite59801 running, guardrails72102PASS. Oldfullfrontier
worker2883823 explicitlyterminated as superseded after18min inExtractionSiteTest;
its fullresultNOTPASS. Nativeold2failuresremain, no fakegreen. No client.
Next finish affectedverification; finalpreflight/publish/normalstop/install/start/verify,
then build/r242-observe.mjs TARGET_TICK bounded COLDadvance (max24keach, max30min)
retains receipts/flows. Need coalreceipt→bread→meals, not justadmittedtrade. No push.

## Economy / remaining limitations
At266941 73settledsales/20missions;27215776sales/22missions. Mosttowns0–3hungry, but9Southgate40/41,
4Redwillow35/40,10Mossbrook23/39,12Sunreach5/24. Not balanced, nofullrecoveryclaim.
Southgate initiallycash0/wheat~765/coal0. Its first4coal:2idlemetalbeforeE,2bakery→5bread.
4remainingpersonalbread wasunclaimedonfed9-30, notblockedwarehouse. Nowactualgrainexports:
54wheat251422 earned1.943622; later40wheat brought cash19.220262 by268k. Additionalbuyer4collection
for157wheat (64+64+29) travelling. Forecast revenue is notspendablecash.
Mossbrook received6coal248358,1coal267173; realbaking/meals continue, hunger38→23.
Latestread-onlysnapshot build/r241h-economy-snapshot.bin, economicread.txt.
Do NOT speculatepricing/crewfix: no neweconomicpolicyedits. Previousofflinereads213135:
travel uses sameExpeditionRules.ticksPerRouteEdge as actualgroupmovement; no inflatedtime mismatch.
EligibleSouthgate firstcrew9-30fed/personalbread, sofirsthungryselectionnotthiscause.
Exportblocked-by-reserve disproved (9saleable771/10saleable924at175251).
Owncost→inputpricefeedback considered, notproved; no change. Existing acquisitionquotes handleactual
stock/freight; do notremove simplybecausequotes differfromhistoricalsaleprices.

## Tools / deployment
JDK21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2.
Runtime22 /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java.
RCON sequential: nodebuild/r232-rcon.mjs pale_mirror v3 inspect VIEW ID (spacesafter node);
replystderrREPLY PMV3_DIAG; join split newlineREPLY beforeJSONdecode.
Genericnodebuild/r229-rcon-command.mjs COMMAND; advancebuild/r241-advance.mjs N<=24000,
inspectactualruntime receipt, notexitcode. Observatory http://100.100.78.29:8093/api/view?from=0
and/api/performance; salesnewestfirst, flowscumulative (productiononlysinceB).
Copycanonical snapshot first WORLD/frontier-v3/frontier_graybox/snapshot*.bin.
StandalonejavaCP build/r212-classpath.txt:build; helpersR241EconomyRead/FuelRead/AfterHotRead.java.
CarrierRead inbuild/r241diagnostic readsCOPIEDnativejournal only (pathrequires/build/), never liveopen.
Nativeexistingpilot fullpack/privateXvfb/20FPS, examplesbuild/r241g-hot.json; PACK_DIRECTORY runtime,
PORT25565, NATIVE_PROCESS_ROOT build/r241-native, disabledmodscatalog PACK/config/graybox-disabled-mods.txt.
DeploycleanRELEASE build+verifyPackagedJar, focusedchecks separately. PACKpreflight+publish,
normalRCONstop waitinactive+All dimensionssaved; install_hosted_pale_mirror pinnedhash;
systemd-run userunit workingdirruntime scripts/run-server-java22.sh; freshverify --not-beforeepoch.

## R242B service access correction (18:58)
IMPL clean commitsd6e900622 servicework spatialordering +4f65cfa8f testfixturecorrection.
Finalfocused RELEASE98? (readreportcounts) gate build/r242-access-final.logPASS;
prior102tests101PASS plusinvalidnewfixture nowfixed (not productfailure).
55/55 economyGameTestsPASS onunchangedproductiond6e; otherfullnative2failuresremain.
RELEASE /home/rd/proj/pm-r242-economic-release/pale-mirror clean detached4f65cfa8f.
R242B published/installed SHA96bd5b3b...4d0a1bfe, normalstopAllDimensionsSaved,
start18:58:36 invocationf8b1ec0c195c4c0d9373abfd68830725. FreshverifyNEXT.
Previousobserve80410 deliberatelyended beforedeploy; pendingCOLDadvance clearedbyrestart.
Nativeaccel41682finished and restored20; no client. Beforeviewbuild/r242b-before.json435937.
Need sameAshcrossmission unload→wheatavailable→bread/meals proof,then9/10importrecovery.

## R242C in progress (19:09 Oct24)
R242B deployed4f65cfa8f and freshverifyPASS; sameworld/noinjection. Observe49000
build/r242b-observe.mjs target500k, current~450k. Nativeacceleration65165finished,
restored20. No clients. Sunreach real210wheatsales436076–436194 earn153.270890;
contracts5coal2→12,3coal5→9 nowactive; nofuelreceiptyet. Ashcrossoldmissioncompleted
BEFORE Bdeploy435937, notcausalBproof. Itsbakery/mealsnowrun; nofullrecovery.
Newprovedbugcopiedbuild/r242b-snapshot.bin:6-6 provisioningroute3167surfaces endsdepot,
378217→441537. It monopolizescommitment despite221blocksaway; courier6-2threecellsaway
cannotenter. ExpeditionSupplyMovementProvider lackedserviceApproach entirely.
IMPL WIP sharedServiceApproachSegments alwaysstageoutsidebeforeentry; onlyfirstEntry==1
retainsentryturn; shipmentreuseshelper; provisioning/refillwired,assemblyhasnoaccess.
Mobilepack replenishmentkeepsno fixedserviceboundary throughowningAuthority.serviceAccess.
ActorMovementProcess checkpointsoldunsplitroutesbeforedomainentrance. Offline6-2nowavailable,
old6-6actual438400positioncheckpoint(-586,64,172), noarrival/teleport. build/r242c-*.txt.
Initialfocused84236 failed3: segmenthelper mistakenlyclippedsecondinsidecell(fixed);
mobilepackwaswronglytreatedasfixedpoint(fixed); unitassumedoneCOLDleg(testnowloopsuntilsemanticarrival).
Finalfocused+guardrails session33788 running build/r242c-tests-final.log, includescashlessseller
fullkernel/recovery andactualdonkeyload/meal/return. Need inspectresult, commitreviewedWIP,
RELEASEswitchcleanrefbuild/pack/economy55, normaldeploysameworld, observefuel→bread→meals.
R242B hash96bd5b3b...4d0a1bfe current. Fullnative2combat/patrolfailuresstillnotresolved,
fullfrontierpreviousabortednotgreen. No newgoal, noagents, nopush.
