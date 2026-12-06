# Active continuity — 2026-10-29

## Objective / authority
Main alone implements scale simulation: 100k² world, 100 settlements / 2–4k residents,
up to five independent player footprints, ordinary 20 canonical ticks/sec with no growing
debt plus terminal production/food/trade, HOT↔COLD and restart. **G OPEN / NOT achieved.**
Goal1793160688 API is old paused; user explicitly resumed it, API cannot resume. Do not duplicate
or complete. No subagents/Terra, auto-push or new hive business. Source-first, evidenced fixes;
focused semantic checks, no speculative or timing-test campaigns. Commit coherent verified
changes and deploy. Disposable worlds authorized; keep current worlds for this comparison.
Latest user: backward compatibility is unnecessary. No compatibility/migration code added.
Commentary≤60s; do not stop at a partial helper fix. Protocol/performance/release/serverops/
execution semantics/operations map already read. Preserve unrelated governance changes.

## Working repositories / services
IMPL /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror (git root parent),
branch feat/baker-carry-orders-20260926, HEADabe7b2f84, clean; technical queue diagnostic verified/deployed.
RELEASE /home/rd/proj/pm-r242-economic-release/pale-mirror, clean detachedabe7b2f84, frozen artifact verified.
PACK /home/rd/proj/minecraft, HEADf727133 tracked clean; unrelated .f0v-baseline/ preserved.
Separate histories/staging. Never switch/rebuild frozen RELEASE during installer consumption.
MAIN /home/rd/far-frontier-server, far-frontier-v3-live.service,25565/25575,
world frontier-v3-r281-cold-atomic-20261028,seed126,terrain-r31 (12 towns).
PRIVATE IMPL/build/simulation-throughput/scale-server, far-frontier-r31-scale-audit.service,
25579/25580 loopback, world scale-r31-schema313-seed126,seed126,scale-r31 (100 towns/3029 residents).
Both VERIFIEDabe7b2f84; SHA512
0ba98a1d63f57a020b234ec7f194f614d3bfdc85f81edcaf1eb0466873083f149d74f26feb36161df5fa9e7dffd9e4ffc3408bbdbd965cc2ef3b5349f49753f9.
Java21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2;
runtime22 /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java.
Task HTTP18092 serves RELEASE/build/libs. Artifact pale-mirror-neoforge/build/libs/pale_mirror-0.3.0-SNAPSHOT.jar.
RCON node build/forestry-native/query-runtime.mjs <runtime/server.properties> 'command'. Never print secrets.
Deploy templates IMPL/build/simulation-throughput/deploy-staffing-peer-facts-{scale,main}.py <exactref>:
normal stop→saved dimensions+closed ports→systemd stop→pinned installer→verify source/SHA/profile/world/fresh log/no quarantine.
No clients/captures/observers active; both latest observational windows complete. Verify actual Java PID via cgroup/cwd/exe, never wrapper PID.

## Completed observation and confirmed problem
06be ten-minute ordinary observation COMPLETE, no overlapping builds/client/reset:
608.373861s ticks131799→138568=11.126382/s,debt1011→6409.
Predeclared late half304.146724s=11.958044/s,debt3963→6409. Warmup does not solve deficit.
JFR after≥5min:44.869644s134949→135300=7.822661/s,debt3986→4538;
owner52.89%,exact30.63%,WAL7.67%,zeroDataLoss. Nested stage times not additive.
Advice4058 completed/2189accepted/1869rejected (~46%): BUYER_INPUT808,OWNER_INPUT457,
CHANGED_EMPTY_MARKET592,BUYER_PLAN8,EXPIRED4. No GEOMETRY rejection observed.
Evidence build/simulation-throughput/staffing-peer-facts-current-ordinary100-{report,cpu}.txt,
staffing-peer-facts-current-thread-cpu.json,observe-staffing-peer-facts-ordinary.log and its
before/after five-town snapshots. No causal speedup/regression inference across changing workloads.
Town35 at~138k: bread0,wheat225,coal65,unclaimed all; starving10,hungry13; all32 ALIVE.
Plan85 input6678 vs current6772,review135504 overdue>3000; whole CAPACITY/COMMITMENT,
NEEDbread and other causes block new production. Cumulative causes cannot identify exact earlier
producer; no speculative narrowing performed. Legitimate capacity changes request urgent review.
New terminal harvests town1/7 and town100/5; no new retained completed sales in five samples.
Trade output explicitly omits most contracts/orders/expeditions: omission is NOT no trade.

## ACTIVE coherent source cut — committed and VERIFIED both fad251d59
1. SettlementEconomicPlanningState record→immutable class; same three canonical fields and codec.
Private rebuildable nonMarketBasis identity survives only MARKET invalidation; all other changes,
acceptance and hydration start new proof. No predecessor chain. EMPTY singleton.
Fixes old dirty STOCK before capture falsely rejecting later MARKET-only changes. Branch/equal-value,
repeated same STOCK, reconstruction/recovery and codec bytes checked; focus42sPASS before nextcut.
2. Source-confirmed coupling: GoodsParticipantReviewAdvice computes forecast AND full dry-run trip
before publishing. Routing can delay publication, increase stale rejection, and keep production blocked.
NOW review advice prepares forecast only. GoodsParticipantProcess REVIEW publishes prices/plan,
maintains current obligations/quotes, schedules coalesced existing OPPORTUNITY, and never routes or
admits a caravan. OPPORTUNITY retains existing exact current consent/cash/stock/crew/path admission.
No second process/payload/schema introduced. The complete direct planner follows same split.
New connected test holds route PLANNING: plan publication invokes zero routes, roundtrips recovery,
then real successor owns routing and cannot reserve/dispatch while pending.
Initial focus stopped on confirmed fixture failures: old helpers expected direct REVIEW to trade.
Adapted isolated fixture helpers in AutonomousGoodsTradeTest/ConsolidatedGoodsTradeTest/
ExpeditionIndependentStorageTest to explicitly execute both due phases; kept title/payment/expiry checks.
Periodic expiry test now distinguishes no matching on REVIEW from expiry checks on OPPORTUNITY.
economic-review-publication-focus.log:102tests,100PASS,2fixture NPEs because the explicit second phase
retired a completed contract. Title/payment assertions preserved; corrected AutonomousGoodsTradeTest12PASS
plus guardrails23s (economic-review-terminal-focus.log). Frozen economic-review-publication-release.log PASS103s:102tests,0fail/error/skip,guardrails,JAR/package.
Both deploy-economic-review-publication-{scale,main}.py VERIFIED retained worlds. No resets/client.
ACTIVE observer observe-economic-review-publication-ordinary.py →samebasename.log,16samples20sapart≈5min.
Do not overlap build/client/newdeploy while measuring. No profile active. Read log before starting anything else. Complete diff/callers reviewed, plan and architecture updated. Verify frozen build,
deploy both retained worlds, then measure. Same-world predeploy at150166: town35plan85 stilloverdue
from135504,food0/hungry21/starving10,wheat293,coal67. Evidence review-split-before-*.txt.

## Retained implementation / evidence and limits
Prior commits ac9c0efee,5f6b3a2f5,700840c5d,1ecfe5d8f,f8fa5f02c,a61300edb,06be7151d
remove proven full scans/cache invalidations; see previous ledger archive and plan receipts.
06be focus87 freshPASS99s/frozen18s; physical-effects native55 evidence reused from700 (unchanged).
No full-suite, feature-complete, M3, co-op or sustained20 claim. Prior fixed unstarted harvest scenes
closed and exact two residents fed, but those original whole jobs not proven terminal.
Still need ordinary/accelerated terminal food/work/trade and HOT/COLD/restart/five footprints.
No client active; current pilot pack stale3e99 must pin current JAR before next run.
DISPLAY:0 unavailable; private Xvfb is not human acceptance. One client is not five real players.
Older d9f navigation-restart READY/zero-work and six native failures remain unclassified/unwaived.
Do not repeat rejected shortcuts: scheduled holds can depend on external/time facts; snapshot identity
alone is insufficient. No accepted equipment portfolio exists; preserve make/buy and funding/food/route
feasibility. UnitInventory.personalAccounts excludes work cargo. No GEOMETRY optimization without evidence.
History: docs/archive/continuity-20261029-before-review-publication-split.md and its linked archives.


## ACTIVE next cut — advisory starvation, committed4ee404bff, VERIFIED both retained worlds
fad251d59 ordinary16samples COMPLETE:15.946284/s,debt870→2103; afterwarm45s14.034019/s,
debt2143→2417,owner49.60%,exact31.24%,WAL9.65%,zeroDataLoss. Zero ADVICE lifecycle events,
4536 EXACT completions. Advice counters froze590, running/queued0 while exactcompletions keptgrowing.
Town35plan85→87 butbread0/hungry21/starving10. All5sampleplans publishinitially thenstall again.
Confirmedsource: refreshAdviceWaits reserved capacity only at entry when pendingCalculation==null.
A continuously refilled asynchronous exactlane has no such entry gap. Free adviceworkers starve.
4ee removes that guard ONLY for derived readiness reservation. No advice starts/publishes/releases
an exact predecessor; normal subsequent selection and current input validation remain mandatory.
New controlled exact-chain kernel regression REDbefore(expectedbegin1 actual0),GREENafter;
82kernel/queue/readiness/economicadvice tests+guardrailsPASS28s. Includes stale/cancel/recoveryexisting.
Frozen advice-capacity-starvation-release.log PASS94s:119tests0fail/error/skip,guardrails,JAR/package.
deploy-advice-capacity-starvation-{scale,main}.py exact4ee404bff bothVERIFIED, retainedworlds.
ACTIVE observe-advice-capacity-starvation-ordinary.py→samebasename.log,16samples20sapart≈5min
withper-sample advicecounters. No builds/client/profile/deploy during this window. No profile active.
Monitor advicecontinues, planfreshness, town35food and ordinaryclock. No20/sclaim.
Town35lifeprobe~159k:26IDLE,2EXTRACTION,2FIELD_HARVEST,1PRODUCTION,1GROUP_MEMBER,allcold.
Production resident35-15 owns job:production-settlement-35-settlement_maintain_equipment-375,
forgeSTATION_LOAD,noeffect/custody/block,ROUTE_NOT_CALCULATED at160536. Noassumedbakerycause.
Rawreview-split-town35-{life/all.json,production.txt,management.txt}. Do notweaken buyer/owner
hardinputchecks or conditionalquoteenvelopes from speculation; no such policychange implemented.


## ACTIVE diagnostic cut — abe7b2f84, NOT deployed
4ee observer COMPLETE304.166914s,4722ticks=15.524371/s,debt866→2228.
Advice counters stall again750/accepted526/rejected224 for>3500canonicalticks.
No claim the full live stall is fixed. No observer/profile/client/build overlap in timed window.
Current source confirmed first starvation is repaired, but remaining block unknown.
Added read-only FrontierAdvisoryStatus from kernel's existing execution metadata; bounded inFlight/ready,
capacityWaiters/hostAvailable, reserved exactaction+derivedreadiness andFIFOcapacitywaiter.
Wired to performance.scheduledPreparation.advisoryQueue; no taskpoll/start/canonical/queuechanges.
Existing controlledkernel test asserts these facts without releasing its predecessor.
Focuskernel6+guardrails+adaptercompile PASS21s. Complete source diff reviewed; no schema changes.
ACTIVE frozenGradle session25201,
advisory-queue-diagnostic-release.log:kernel6+NeoForgeScheduledPreparationTest/ServerRuntimeTest,
guardrails/JAR/package. Needresultbeforedeploy-advisory-queue-diagnostic-{scale,main}.py exactabe7b2f84.
Then takebounded performancecuts duringstableexact/advice stall toidentify actualqueueblock;
do not start another blindoptimization/profilecampaign or redesignbuyerpolicy fromguesswork.
Equipment portfolio considered conceptually but NOT implemented; acceptedplanhasno suchfield.
Do not reset these worlds to hidefailure. No automaticpush.


Diagnostic cut abe7 frozen PASS45s:14frontier+31NeoForge tests0failure/error/skip,guardrails,JAR/package.
Both deploy-advisory-queue-diagnostic-{scale,main}.py VERIFIED retainedworlds, noreset.
Session94790 bounded30cuts5sapart COMPLETE (firstcutrecoverytrue, so not ordinaryspeedbenchmark).
advisory-queue-live/samples.jsonl: advice0→1779, accepted1252,rejected527; capacity192→88,
reservation movesREADY/CHECKING acrossactualowners. Hostavailabilitysometimestrue,sometimesbusy.
No750freeze inthis150sdiagnosticwindow; remainingpriorstallnotyetreproduced/explained.
Don't weaken dependencychecks onthatassumption. No profile/build overlapped.
At173008 town35plan95 review173262 (FRESH), dirtySTOCK/MARKET only,awaitingTrade[], so
publicationblockiscurrentlycleared. Breadstill0/hungry21/starving10 withwheat352. Needtrace
actualbakeryadmission/worker/stationandacceptedproductionintent, notassume oldoverdueplancausesit.
Rawadvisory-queue-town35-{settlement,process}.txt. No newsourceWIP or clients.
Potential optimization source lead (NOTimplemented): GoodsProcurementTransport outerquantityloop
startsnominalmax beforeFundedCargoLot capsit; lowfunding repeatsidenticalfundedquantities.
Startingatgoods-onlyfundedmax preservesalluniqueparcelbreakpoints; housingpeople/crewAt lists are
also rebuiltperquantitythoughinputsconstant. Auditwholeloop beforechange, proveexistingfunding/
partiallot/deadline/crew behavior. Equipmentacceptedportfolio conceptNOTimplemented, no schema314.

## Current source cut — funded transport and actual service departure
IMPL abe7b2f84 has GoodsProcurementTransport + test WIP; focus transport/trade/fleet/selection/quote/dispatch +guardrails PASS81s. Goods-funded cap removes repeated identical parcel evaluations; quote-invariant crew/forecast contexts computed once, all existing inner feasibility fences retained. Not committed/deployed yet.
Town35 plan fresh at173008; actual bread job production-settlement-35-settlement_produce_bread-417 reached DEPOT_DELIVERY, then DEPOT_SERVICE_WAIT at175594. Blocker resident35-27 body(-3143,65,-7366), exact depot station; it has active COLD depot→forge journey arrival176629. Confirmed shared defect: actorLocations stays at departure until whole COLD segment endpoint; service arbitration correctly treats that body as incumbent. Need common first-service-exit route-clock checkpoint, independent of work family and without per-cell position history. Full owner route receipt must still validate; common movement may time its causal prefix. No new baseline/profile campaign until connected source repair. No schema314/equipment portfolio. Latest user: compatibility optional/unneeded; no migration ceremony.

Departure/transport committed9ca38deb8, focused49existing+corrected4new/recovery PASS. Frozen9ca candidate packaging verification running session43831; NOT deployed. Before deploy town35 already hasbread3/activeMeals3/nourished19, so don't attribute first food to departurecut. Economic plan97 again overdue173907 at181295.
NEW diagnostic proof: adviceCompleted2875 frozen at181286 and182144; inFlight/ready0, capacity169,hostAvailabletrue, reservation settlement62 readinessCALCULATION due173504. Source confirmed ticket retained when capacity becomes unavailable after reservation but before planning selection. Added controlledrace test RED17s at exact retained-ticket assertion. WIP kernel consumes ticket on selected planning turn regardless of subsequent admission; focused kernel/queue/advice verification session94302. Do not deploy9ca alone before this connected starvationcut is verified/committed.

Shareddeparture/transport frozen9ca38deb8 PASS140s:78tests0failure/error/skip +guardrails/JAR/package. Kernelrace committedbc844af0e; focused37PASS24s. RELEASE nowcleandetachedbc844af0e. Firstfinalverification command accidentally applied --tests only to the last Gradle task, leaving frontierunfiltered; identified from task-ownedworkerstack and cancelled exact Gradle invocation (exit143); no acceptanceclaimfromthatinterruptedrun. Correctly scoped finalcommand interleaves each :test withitsown --tests; session53633, advice-reservation-race-bounded-release.log. No deployyet. Source unchanged/clean.

Finalbc844af0e boundedfrozen PASS41s:41frontier+31NeoForge=72tests0failure/error/skip,guardrails,JAR/package. It includes the simplified equivalent ticket clear/nullcheck. Deployment started exactbc844af0e onretainedscale session21432 via deploy-service-departure-scale.py, mainnext. No native/fullsuite/M3 claim.

Bothserversbc844af0e VERIFIED retainedworlds; SHA5124af85ea953e1e305a787e80424b00b18c61f96ea7dfd713dd0437c111c65610126352a9fd00d90e64d69e003bafdf381944c829353d837c06a5cada41575dacd. Source/releaseclean, packtrackedclean with unrelated.f0v-baseline retained. Packpublisher verified158indexedchecksums. ACTIVE ordinaryobserver session70797, observe-service-departure-ordinary.py/log; firstwaitsforpedestrianrecovery then16samples20sapart. No build/client/profile/deploy duringwindow. No20/sclaim. Nextinspectadvicecounters+reservationthroughout, planfreshness andtown35food. Capture-service-departure-current.py prepared for45swarmJFR afterordinarywindow only ifneeded. Do not stopatstartupverification.

bc844af0e ordinary16cuts COMPLETE:186532→189163 over304.3s≈8.646045/s,debt969→4424. Advice131→3572,accepted75→2579,queuekeepsmoving (no frozenreservation), fiveplans88→97/99→110/97→105/88→97/103→113 allfresh ataftercuts. Foodtown1 96→94,hungry0;7 128→148,hungry0;35 0→0,hungry3/starving7;68 0→0,hungry17;100 3→1,hungry0. RetainedacceptedtradecountsareUNCHANGEDbetweenbefore/after; noNEWterminaltradeproven. Initialcommentaryoverstatednewacceptance; correctedimmediately. Donotattributeoriginalfirstfoodto9ca. No20/sclaim or causalcomparisonofspeedacrossformerlystalledworkloads. ACTIVE45swarmJFR session52837 capture-service-departure-current.py/log; no builds/clients/deploy overlapping. Nextread measuredgates/CPUcallerowners andtracecurrenttown35productionblock.

WarmJFR session52837 COMPLETE:44.802973s245ticks=5.468387/s,debt4665→5315,owner50.06%,exact36.03%,WAL7.65%,zeroDataLoss. Advice275completed187accepted88rejected (not frozen). JfrLookupOwners.java postprocesses existingrecording; service-departure-current-lookup-callers.txt saved. Largest exact objective/hauling reviews; actual globalcontainer/account scans inlocalhauling andfixedsurfaceloop onnormalvalidation confirmedsource.
ACTIVE WIP3sourcecuts: ResourceSourceDiscovery usesexistingStorageSelection.declaredContainers(home,LOCAL_BUFFER); InternalShipmentPlanning usesexistingaccountsAt(custody) preservingfirstatcustodyorder; FrontierWorldState cachesfixedcontainerboundscheck onexactbounds+surfaces, fullauditbypasses. NewWorldStateUpdate negativechangedoutofbounds/fork/recovery test, existinghaulgroundloss/custody/capacity/recovery retained. Focus session43669 local-haul-read-boundaries-focus.log. Notcommitted/deployedyet. No newprofile/observeractive; do NOT blindly rerunbaseline. Remaininglargercosts includeequipmentacquisition/crew population repetition anddeepgeomvalueequality; don't claim orfixwithoutconnectedsourceproof.

Localhaulcut committed219ea842b, frozen48tests+guardrails/JAR/package PASS31s, notdeployedseparately. Addedsharedstorageownerindex usingImmutableGroupView (replacesfullownerdirectory rebuildonlayoutedits); rolechange/predecessorbranch test27focusPASS28s. Original34focus33passed,correctedfalsefixtureidentityassert4PASS18s.
ACTIVEgeometryWIP: ImmutableRegionalValue extracts existingRegionalBlockMap's exactweakpositivepairproof into blocks/supportcolumnstoo (measured243blockequalleafsamples inadvice0). ImmutableRegionMap exactlastpage volatiletuple avoidsperlocalreadpagekeyallocation. Notsemanticgeometrycache, nohashonlyequality, noauthority/schema changes. Focusregional/scope/invalidation/extraction+guardrailsPASS34s. Extraexistingtest assertionsforcollidingBlockPosition-settokens andchangedsupportheight addedaftercompile; MUSTruninfrozenfinal. Needreview/commit/frozenverifycombined/deployboth beforemoremeasurement. No newobserver/profileactive. bc844livecurrent; sourcebranch219ea+dirtygeometry.

67582c0dc frozen83PASS50s+guardrails/JAR/package includingnewblockcollision/supportheightnegative. BOTH67582c0dc VERIFIED retainedworlds, SHA5123d00580cf4a0226043ef57af4d203df433766350e54a8b87f6241a3a7798de2c72315d8feaebc502dd6baa6176dc284e2520ed72254d1375752b42f37375a9e6. Source/releaseclean; noautopush. ACTIVE provisional4cuts20sapart observer observe-regional-provisional.py/log, NOTsustained20acceptance. No builds/profiles/client/deployduringthis~60swindow; staticread/editokay. Newsourcelead confirmed: ActorMovementProcess stillcopiescompleteactorMovementsforeachsingleactorupdate; FungibleResourceLedger.withAccount andmultiplecommontransferpathscopyallaccounts beforeone/tworowedit, discardingdeltaevidence andforcingfullfallbackread-index/validationdiffs. ExistingImmutableLookupMap supportsboundedwithEntry/withoutEntry; nextsourcecutshouldmigrateconnectedmovement+allnormalactorresourcehandoffs/releasewithsharedhelper, preservingexactchecks andcodec. Nocodeyetforthislead. Do notintroducegenericdraftAPIwithoutneed.

67582 provisional4cuts COMPLETE60.85s=8.528551/s,debt2485→3183, advice1312→2000, queuecontinuing. Thisisnotwarm/sustainedcapacityacceptance,andnoperformancegainproven. No newprofile/observeractive.
ACTIVE WIP sparsemutationadoption: ActorMovementProcess allstart/retire/COLD/HOT-ack pathsuseexistingImmutableLookupMap single-rowupdates/removal instead offullLinkedHashMapcopies. FungibleResourceLedger.withAccount/releaseClaim/transferClaimOwner useexistingtypedimmutableupdates; normalCOLD/nonactor/actor/newaccount andbothobservedtransferbranches sharetransferredAccounts(source,remainingLots,remainingClaims,destination), changingonlytwoaccounts. No newdraftAPI, noquantity/authority/clock/codec changes. ExistingfullHashMapcopies discardedexactdelta evidenceandforcedread-index/validator fallbackscans; mappedsourceconfirmed. Otherdestruction/batch/retitle pathsstillfullcopy: doNOTclaimallledgeradopted. No newtests; reuseexistingresource,mutablealias/branch, HOT/COLDmovement,meal,shipmentrecovery/negative cases. Focus session97161, sparse-movement-custody-focus.log. Needresult/fullsource/stagedreview/commit/frozenverify/deployboth. SourceHEAD67582+2dirtyfiles.

Sparsemovement/custodyfocus session97161 PASS65s; needXMLcountfromearlierlogorfinalunion (overwrittenbynexttest). Fullreview2filediffcomplete. Addedconnected3rdsourcecut GoodsTradeState: constructorformerlyrescannedallorderkeys+contractclaims/receipt/holduniquenessonEVERYparticipant/price/demand update, evenidenticaltables (realJFRGoodsTradeState.admit/constructor+EconomicInputChangePort.difference costs). ReusesexistingImmutableInvariantCheck perimmutableorder/contracttables, fullauditbypassesandchangedrootsrunalloriginalchecks. place/admit/withdraw/putuseexistingImmutableLookupMap single/tworowupdates preservingdeltaevidence; retirementbulkpathstillfullcopy intentionallyunchanged. NewGoodsTradeTest warmsvalidtables, thenrejectschangedforeignorderkey/duplicateclaim/duplicatemoneyhold onnormal+fullaudit,retestsvalidpredecessor+codec. Focus sparse-commercial-tables-focus.log started (getsessionIDfromcurrenttoolreturn). Needallsource/callers/recoveryreview+resultthencommitcoherent3sourcefiles+test/docs,freezeverifyanddeployboth. No newgeometry/schema/actorbusiness policy.67582currentlyliveboth.
