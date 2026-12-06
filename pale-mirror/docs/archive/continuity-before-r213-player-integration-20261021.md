# Continuity Ledger

## R213 active: bounded storage and unified Minecraft operations

User accepted all four storage improvements plus unified physical integration;
explicit goal created Oct21. Main alone, no subagents, commit+deploy required,
no automatic push. Implementation remains pm-f06r3-facility-lane-recovery/pale-mirror
at 3572c87a (storage slice committed), operation WIP dirty; pack tracked clean previously, governance WIP preserve.
Plan: docs/frontier-v3-storage-operation-integration.md (scope/exit conditions).
Latest continuation (Oct21): no new operation commit/deploy; server remainsR212.
Shipment ground/container/mobile transfers now use common operation+canonical
confirmation; shipment/supply container closure is in the same canonical command.
Ground's last-item deletion stores receipt in actual entity-column NBT, including
vanilla empty-column writes (not terrain). Native42tests PASS57s in
build/r213-native-empty-column.log. Block-entity destruction now retains old
incarnation receipts in the same native terrain chunk and confirms only absence
of that incarnation; native read/write/destruction42tests+guardrails PASS58s
build/r213-native-removal2.log. Separate private native region directory used;
no test wrote live server files. Added explicit owner-recovery confirmation:
check pinned prior canonical receipt before replacing unaccepted payload binding;
no native replay. Field delivery revision now stable from exact container lease.
build/r213-integrated-followup.log PASS23s: common operation/recovery/census tests,
both harvest test classes, guardrails/19architecture checks. All six old harvest
failures resolved in TEST HELPERS ONLY: they ignored WorkSuspended, which also
settles the completed labour clock before crop receipt (not hunger/production bug).
Trade fixture now tests complete command and current dependency-held wait/physical
fence rather than obsolete timer/free-slot assumptions; focusedtrade PASS12s
build/r213-removal-compile.log. No claim full native farmer/trade lifecycle yet.
Latest WIP generalizes native removal receipt collection and adds Entity.setRemoved
death/discard bridge (normal unload retains original entity receipt). Entity-column
cache bounded by admitted native participants; rare destruction cache miss performs
ordered I/O read only, no fsync/chunk load. Ordinary column initialization now uses
ordered read instead of unnecessary sync; existing census still syncs explicitly.
This latest removal change compiling/testing session29740,
build/r213-native-retirement-compile.log; new native deletion assertion NOT yet run.
Operation owner metrics expose pending/native/owner counts and current-process age;
bounded WAIT/WAIT_ENDED logs explain pre-effect save backpressure. Architecture map
now declares native-operation ownership (active-correction, not completeconformance).
Next: native entity deletion check; continue remaining projection/player/body admission
and mixed-save recovery adoption; review coherent WIP checkpoint; no half-migration deploy.
R212 delivered, current live identity below; no further R212 work required.
Read source: BlockJournal eagerly opens/merges all sections; JournaledSavedData
hydrates/validates/re-encodes full rows and attach calls image again. GrayboxLedger
retains all decoded rows. BlockJournal append calls global pressure aggregation.
Need lazy integration through actual tables, not storage-only LRU; externalWorksites
and staging indexes must survive without omitting unloaded causal obligations.
Existing JournalStore checksummed WAL/checkpoint and PhysicalStores composition
reused, not replaced. WIP implements bounded64-section LRU (minimum8 to preserve
checkpoint writer lifetime), paged live BLOCKS tables with512-row decode cache,
point reads, conservative durable query index for staging/external obligations.
Index additions force before child writes, removals after; candidate membership
never grants effect authority. Legacy index conversion is one-time full read.
No ordinary mutation pressure scan; pressure diagnostics label observed-only scope.
47 focused storage/recovery tests PASS incl follow-ups, guardrails PASS
(build/r213-storage-gates.log). Storage slice COMMITTED3572c87a; live unchangedR212.
Current operation WIP compiles, focused kernel/operation/entity-save tests+guardrails
PASS(build/r213-operations-gates.log). Not deployed and NOT full protocol adoption.
New OperationReceipt/Codec/Ledger use shared storekind12; immutable explicit native
participants, prepared randomticket+monotonic sequence, applied/saved/ownerClosed
states, positive per-participant retirement frontiers (absence/TTL never prunes).
Same-object native markers, one-shot in-process attempt permission; restart/mixed
evidence cannot replay by preimage counts. OperationConfirmation binds exact canonical
command before submission; kernel CommandReceiptRetention now supports host pins.
Startup restores pins and checks exact accepted receipt before any startup commands.
After durable physical owner closure, pins release; after all native saves, rows retire.
Existing EntityStorage bridge composed through EntityPersistenceObservers (extracted
from near1000-line ServerLifecycle), OperationEntitySaves awaits actual write+sync.
Real consumers wired in CURRENT WIP: meal TAKE+CONSUME, bakery physical effects,
station fuel/recipe, extraction block/equipment/cargo. Compilation passed before
latest diagnostic/pruning and native-test additions; latest focused cycle running.
TAKE, bakery, station and extraction container closure now SAME canonical command,
via ConfirmedContainerMutationPlan; producer declares exact changed containers.
Command emission descriptors updated (prior meal helper test bypassed registry;
its assertion now goes through real FrontierWorldCommandPlanner/registry).
Confirmed meal/bakery payloads force canonical WAL; submitOperation rejects any
non-durable closure payload. No physical-journal close ahead of canonical force.
PhysicalContainer providers explicitly supply persistence ports for chest/bench/
donkey; no job/provider inference in generic operation coordinator.
Terrain native write/sync mixins added, common NativeOperationSaves shared with
entity observer. One in-flight synchronization per lane, no flush-per-tick retry.
Full native chunks have lazy receipt bags, strict ChunkSerializer read/write
mixins; operation terrain receipt co-saved with actual palette. Proto/worldgen
chunks cannot accept operations. Plain chunk + BE parsers separate typed mediums.
Native shared-storage41tests PASS(build/r213-native-storage-roundtrip.log), including
actual chunk serialization/deserialization with both container and terrain receipts.
Harness fixed: full wrapped chunk + runPostLoad, not unsaveable ImposterProtoChunk.
Runtime mixins loaded. This is NOT full native disk-crash acceptance.
OperationConfirmationTest PASS actual two-journal forced canonical receipt/recovery
after injected physical-owner-closure force failure; no duplicate domain revision.
Current additional WIP wires expedition supplies/replenishment and farmer delivery.
Field crop/soil/hand now common paired operation; scene uses exact bound confirmation.
Typed closed operation Protocol keys replace strings; immutable native witness digest
sorts compound keys. Save batching changed to per-unit current write confirmation so
unrelated busy chunks cannot starve saved receipts; duplicate copies remain tracked.
Pre-effect backlog/marker capacity now explicit WAITING_DURABILITY, no post-mutation
overflow exception. These latest edits are compiling/testing, not yet accepted.
build/r213-transfer-integration.log:64tests58PASS6FAIL, all expedition checks pass;
six harvest failures share old fixture assumptions (work suspension/cargo timing),
need inspect/fix actual preconditions, not weaken production. ExpeditionSupplyFlow
alone149s; do not rerun broad *Expedition* unnecessarily. Latest focused common
operation build/r213-common-integration.log/session73587 pending at this update.
Retired history changed BEFORE RELEASE to format2 compressed positive sequence
intervals; at most pendingCount+1 ranges, no permanent per-native-lifetime map.
New interval regression covers10k operations/holes/corrupt coverage. No TTL.
OperationDiagnostics bounded suppression logs exact ambiguous owner/ticket/ports;
no automatic replay from equal counts. It is diagnostic only, never retirement.
Remaining: finish farmer recovery/field projection wiring, hauling/trade, ground/player, body integration,
mixed native save recovery/participant death or container destruction, common
canonical confirmation crash-cut test, native test/release/delivery. No blanketclaim.
Entity participant has a native lifetime nonce distinct from changing domain authority
epoch; same-body handoff preserves receipts, freshly constructed body must not inherit
proof without explicit recovery. Native confirmation rejects duplicate persisted bodies.
Important next review: full canonical-confirmation crash recovery integration test;
terrain/container save bridge; integrate transfers with exact owner consequences;
explicit local ambiguous-operation recovery/diagnostics and epoch-fence retention;
avoid extra per-operation forced writes where adjacent stages can safely co-publish.
No operation-WIP commit or deploy. Live remainsR212. Main alone, goalACTIVE.
ActorItemTransfer uses pre/post counts but no general native-participant receipt;
ground pickup retires its handoff after canonical closure, independently of native
save. Existing EntityStorageMixin actual write/synchronize bridge MUST be reused;
body departure already has exact save protocols. No fictional cross-file atomicity.
Minecraft compile source1.21.1/NeoForge21.1.248 inspected via pm-engine-source:
ServerLevel.save separate level/chunks/entities; player save separate; attachments
co-serialized in chunk but ChunkSerializer catches serialization exceptions.
Co-serialization not cross-participant atomicity. No full-ACID promise.

## R212 current: HOT mine shutdown, Oct21

User reported server stopped while in a HOT mine. Main alone. Same implementation/release
paths and standing commit+deploy authority below; no new goal and no world reset.
R211 service stopped normally after fatal guard at18:29:05+05, NOT watchdog/OOM.
Exact cause: GrayboxLedger.worksite -> WorksiteProjection.tick exceeded global65536
block provenance quota. Read-only checkpoint+tail count:65536 =20209claims +45327
worksite witnesses across524sections. Roots/roads alone11158; several mines~6k each.
Installeda8a9b77f, worldr204-r22 retained. Service currently inactive.

R212 commit a856dbcafdd2f449776c8071b77eac1480b7d930, source/releaseclean.
BLOCKS selects spatial FrontierV3PhysicalJournal implementation, one bounded
16³ section journal per4096unique positions (plus binding,8MiB). Shared underlying
checksummed journal, global root section manifest, independent cell forces before any
physical action. Existing format6 converts byte-for-byte, children first/root commit last;
interrupted conversion resumes only from exact old authoritative rows. Missing sections,
bad binding/collision fail closed. No witness eviction, no increase of actor/scene limits.
Normal writes validate changed addresses only; shared async Health avoids scanning every
section per lookup. Full hydration still retains world records in memory (not lazy paging).
Also confirmed existing bytewise NBT recovery comparison wrongly rejects semantically
equal compounds with different field ordering on actual data. Generic JournalNbt uses
exact typed compound equality; still rejects changed/missing values/types/trailing bytes.

Verification:46focused NeoForge tests passed, guardrails/19architecturedebt checks passed,
compileJava/compileTestJava. build/r212-final-tests.log. Old-cap regression65537cells,
recovery/tombstones/collision, interrupted conversion, missing manifest/section, failed
force/dirty retention, NBTordering negatives. Copied real closed-server physical checkpoint
AND tail to build/r212-live-provenance-copy; conversion524sections16.5s, exact byte equality;
subsequent full family hydration/key/content validation PASS. Original world unmodified.
build/r212-real-migration.log and r212-real-hydration-final.log. No native claim yet.
Detached jar+verifyPackagedJar passed; preflight/publish/install SAMEWORLD, startupverifyOK.
MainSHA512:7b69041c24ff6f0e2fb390d60a3048db504a023b9c1c2b63af374f76120bf7457b0e302640c0d433cfaa0614a3d88e13d8948812c28cb9df1a95930685d8b86c.
Firststart1792590545 invocation462af420199940f19080c74a245f873b; pilot628056db visited
(-130,70,-295),(-80,70,-338), lefttoCOLD. All9actionscompleted, summary0conflicts,
but exploratoryscenario assertion mistakenlypointedafter8instead9, so runner awaited
missingresponse; stopped exactclient1264282 withSIGINT, exit130 classifiedharnessfailure.
No product acceptance claim from that result. Corrected ignoredscenario after9.
Actualfirstwrite convertedoldregistry withone-time15.6sserverpause. Subsequent recent64
throughPMmean9.83/max69.6ms; notfullTPS. build/r212-after-hot.jsonl.
Servicecontrolledstop via systemctl (NO normalMinecraft shutdownlines, do not claimgraceful).
Closed-server fullcheckpoint+tail+familyhydrate:66570records=20218claims+46352worksite,
537sections, noexternalpending; build/r212-post-hot-records.log. Old65536barrierpassed.
Secondstart1792590825 invocation7f81af0f1ff04498b789c5509116f5c7,pid1274086,
Java1274110; sameartifact/world,deployverifyOK. Correctedpilot
build/r212-mine-restart-result.json PASS run8bdb8334-3897-4244-bb74-1da63a7e8210,
finished13:55:34UTC; clientSTOPPED,serverdisconnect18:55:35+05. Bothminevisits+leave
completed afterrestart withoutthe15.6smigrationpause; onlystartup3.975swarning.
Final build/r212-final-live.jsonl tick1334252:required/scene/inventoryconflicts0,
preparingScopes0,readyqueue0/overdue0,planningoldest1turn. Recent64throughPM
mean16.82/max168.2ms, notfullTPS or proofalllatencyresolved. Source/releaseclean;
packtrackedclean, onlypreexisting.f0v-baseline/. GovernancepriorWIPpreserved.
Currentcrashfix delivered, no automaticpush. No remainingR212deployment/testaction.
Relevant work773/774 belongssettlement2. Nativevisits exploratory, not fullacceptance.
Otherobservedcontext: settlement2food0/starving6, not a provennewmechanicaldefect.
No whole-economy or latency-closure claim. Preserveoriginalclosedphysicalcopy forevidence.
Architecture shared-physical-storage spatial-layout amendment recorded in governance WIP.

## R211 active assignment, Oct21

User: check server/economy, then fix found problems. Main alone, no subagents.
Standing: commit reviewed coherent fixes and deploy verified build; no automatic push.
No goal created this request. Do not reset current world to conceal unresolved obligations.
Previous full ledger preserved at docs/archive/continuity-before-r211-fixes-20261021.md.

Implementation /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror,
branch feat/baker-carry-orders-20260926, currenta8a9b77f (three R211 fixes committed), clean.
Release /home/rd/proj/pm-r192-release.2FdYbP/source/pale-mirror detacheda8a9b77f, clean.
Pack /home/rd/proj/minecraft trackedclean, preexisting .f0v-baseline/ preserve.
Governance has preexistingWIP, no blanketcommit.

## Live identity

Runtime /home/rd/far-frontier-server; far-frontier-v3-live.service;
Thirddeploy startOct21 15:03:34+05 (epoch1792577014),
invocation578da067868d4ec781bf880835e05c68; postverifyOK,wrapper813093,active.
World frontier-v3-r204-r22-20261020, seed125/r22.
a8a9b77f mainSHA512:
5b718b522e37228b342b041681cb827c304999cc52f5cbd603e158d9c546b66308984af94639d48f3211b9f329c95e287bf74e318cabec04955ad27e15808f28.
Visuals unchanged. Same-world third deploy verified; BOTH pilots STOPPED.
BuildJava21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2/bin/java.
RuntimeJava22 /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java.

## Confirmed findings

At1040597:404residents/12towns, required/inventoryconflicts0, sceneConflicts1,
incidents7(notyetinspected), nonewcrash/quarantine. Readyqueue0,4activeroutes,
2workerinflight/nodeferred/oldest4turns. Recent64throughPMmean36.3/max298ms,
NOT full TPS. Prior ingress2.049/3.861s lag, exactpacketdelayuncaptured.

Redwillow4:54bread/allreserved,14meals,39STARVING.
Clearwater7:46bread/11usable,30meals,31STARVING. Ironmeadow8:0bread,41STARVING.
Do not call this natural bankruptcy or tuneprices beforemechanicalflowfixed.

1. Redwillow40bread in4x10contracts toIronmeadow, buyercollection mission
transport-mission:goods-trip/buyer_collection/48c4ec96d2552247ff3d91eac78d5a17
PREPARING since653489, parcelsAWAITING_LOAD/noeffect. Trade review sees
LOCAL_RESERVE_REQUIRED but cannot canceldelegatedclaims. PreparationRecovery
excludesremote/buyercollection. Initialoverselling NOTproven: admission protectsneeds.
Quoteexpiry isnotcontracttimeout.
2. Resident4-34RobinWood TAKEprepared878827,sourceCounts{6=14},container4-depot
epoch185/bodyambient5. Logprepare12:12:26.936,unload12:12:27.337 before nexttick.
Stillpending1044905: holdsHOT/container/service. Neverfabricatereceiptorclearclaim.
3. Residents7-2/7-9 portableCONSUMEsince701022/705266,no pendingmeal, unloadedHOT.
SuspendedgroupparcelsCARRYING1/64bread, missionLOADING/suppliesincomplete.
Actual requireReleaseEligible throws boundcargo/effect.
ShipmentPhysicalExecutor checks complete supplies BEFOREsavedDeparture: cycle
cargo cannotrelease -> body/meal cannotenterCOLD -> provisioningcannotcomplete.
4. R21040sJFR afteringress905samples:110grassrandomTick->geologyinvalidation,
93apply includesallsource scan/ExtractionSiteState uniqueness.173domesticeconomy.
245planningcontinuationisinclusivewrapper,NOT245pathsearch. Not sole spikeproof.

## R211 WIP implementation

ExtractionGeometryIndex.forDeposits caches exactimmutablesitedeclarations using
boundedImmutableInputView; chunkHashSetownership sources/fixedblocks, validates
sourceuniqueness onceperview. ExtractionSiteState/GeologyInvalidated useindex.
Incrementaltests extendedreuse/extension; existingnegativeownedpointtestretained.

Typed ShipmentAuthorizationPort.withdrawalRequired, commercialowner usesexisting
reservepolicy. Goodsrecall permits unpaidAWAITING_LOADbuyercollection, notloaded.
PreparationRecovery remoteunloadedsource +issuerwithdrawal/unavailableprovisions.
StillonlypreparingSupplies phases; mayReconsider mayblockwhileeating/moving,
assessbeforefullclosureclaim. No general TO_SOURCE cancellation yet.

ShipmentPhysicalExecutor.savedDeparture moved BEFOREsuppliesgate, exactproofunchanged.
ResidentMealHotEffectPrepared now requiresDurableBeforeEffect (previousmissing).
Physicaltake/consume now durableprepare+boundedpendingreentry in SAMEservercallback,
removingnormalunloadwindow. Oldpendingeffect stillrequirespositiveloadedparticipants;
noofflinerecoveryinvented. Needtest/review andordinaryclientvisitforoldpendingeffect.

Focused existing transport/geometry/terrain and meal/portable/recovery tests pass;
guardrails/architecturedebt + NeoForge compileJava/compileTestJava pass.
New buyer regression initially invalid: fixture disables seller work and retains
funded provisions, so deleting unclaimed bread cannot cause a recall. Corrected
to re-enable bakery after admission and remove unclaimed input stock. Regression
passes, including codec recovery/duplicate rejection. Final BuyerCollectionTest
run session93121 build/r211-recall-final.log adds exact financial-release assertion.
Readonly build/R211RecallSnapshot.java verified BOTH real pending buyer missions
(25e864...,48c4ec...) recall + full codec on snapshot1053305, no live mutations.
All7incidents historicalPRODUCTION_BLOCKED/awaitingReviewfalse; newest1005991.
First fix committed/deployed565a705a, jar/packaged/preflight/deployverify passed.
BuyerCollectionTest final PASS1m8; no automatic push.

## Second fix / actual recovery outcomes

Pilot exploratory2e6304ba-2f7c-47d4-b558-f4b4bbf77d9a, Redwillow->Clearwater->remote,
privateXvfb/pack20FPS, stopped14:47:50. build/r211-meal-visit-result.json.
Residents7-2/7-9 nowNOURISHED/mealNONE/COLDavailable;4-34 oldpendingTAKE also
completed and released normally. Redwillow buyer mission48c4ec... retired after
scheduled review1067051, not_found1068064 (cancellation, NOT delivery).
Startup5.31s spike; Redwillow chunk arrival ~7sec, Clearwater<1sec. Full delay
closure NOT proven. At1071271 recent64PMmean44.6/max718ms, routeoldest1turn.

Ironmeadow blocker exact: resident8-27 MilaWells, bakeryjob
job:production-food-expansion-95d6f984b62b9734fdf47a7aad9e52b1,
lease:production-work-food-expansion-95d6f984b62b9734fdf47a7aad9e52b1-r2621538.
CONFLICT prepared-body-conflict Oct21 09:42:53.275 after admission/no-demand churn,
empty hands DEPOT_PICKUP, body373,64,24 unloaded. Yet APPPROACH demand won WORK
queue atcontainer8-depot, blocking inbound bread. Saveddeparture09:42:53.298+
exists. Recovery omitted DEPOT_PICKUP in domain/live/saved/restore guards.
WIP: generic service excludes conflict actors' non-OCCUPIED demands, wakes changed
points on conflict transition; preserves actual occupancy. Bakery owner supports
exact empty-hand source checkpoint with unchanged input claim/account, no pending
effects, exact body/fence ->DRAINING. No fabricated resource/body receipt.
Read-only real snapshot1053305 recovery probe validates DRAINING+unchangedinventory.
build/r211-source-recovery.log. New BakerySourceRecoveryTest passes (codec/staleepoch/
pendingeffect/occupancy/release). ExistingBakeryHotVertical tests passed.
ServiceAccessCapabilitiesTest had nullstate invalidfixture, corrected; unrelated
full-harvest helper stalled on workclock, so service test now sets up direct bakery
approach instead of running a whole field. Original harvesthelper NOT changed.
Focused run59043 build/r211-bakery-final.log PASS16s,19focusedJava tests plus
guardrails/architecture,compileNeoForge. af4162c6 committed,detachedjar/packaged
verification/preflight/deployverifyOK. OldIronlease savedreconciled14:55:54.950,
released14:55:55.112; sceneconflicts0,inventoryconflicts0,quarantineNORMAL.
Checkpoint1073568 firstfixoutcomes:UNLOADING53->26,30RETURNING,40DELIVEREDparcels.
Clearwateravailablemoney.2813->209.3400; no mint/pricechange/reset.
At1074308Clearwater31nourished/0starving,106bread/94usable;Redwillow31nourished/
8starving,21breadallusable. Ironinitial0bread41starving;1074977received4bread,
4activemeals. Actor8-15 actuallyleftservice;8-27no longer fenced butwaitingfood.
Recent64throughPM mean40/max243ms, notfullTPS. Startup4.168swarning remains.
Second exploratorypilot r211-iron-visit.json completedOK, STOPPED09:57:37UTC,
runed34115b-889f-4498-aff5-1d97d25a7631,20FPSprivateXvfb.
Ironchunkreceived~1sec;30svisit->remote20s thenconflicts0.
Correction:4bread inIron were BAKED by recovered production, not a provenimport.
All4meals MOVEheld. Further exactblocker resident12-6 FinnMoss at374,65,15,
shipment:goods/claim-goods/5259a38292f3152d3a7fcab0b0dbee24,4bread,
missiongoods-trip/seller_delivery/04b79121a5f9194cbdada89d7cf8623b UNLOADING.
Snapshot1076553:heldFALSE, plan validColdTransferred+receiptReview, but retained
schedule due1080562. ShipmentProcess arrival waits excluded destinationservice/
custody, so unavailabletransfer took6000ticktransportReviewInterval retry. Once
ready,it blocks doorway untilfuturetimer; dependencywake onlyhandlesheldqueue.
FixWIPthird:arrivedshipmentheld iff !coldTransferAvailable; existingexactkeys
plusmobilecontainer. No policycadencechange/globalpolling. TestinInternalShipmentTest
modelsserviceexitblock->exactpointwake->transfer+codecrecovery.
Run7051 BuyerCollection2/ServiceAccess7 pass,guardrails/NeoForgecompilepass;
newfixturefirstinvalidgenerationthenwrongServiceExitkind corrected (no production
changes to fitfixture); InternalShipment9 pass12s build/r211-shipment-wait-final2.log.
Committed a8a9b77f. Detachedbuild43856 build/r211-release3.log jar+packagedPASS7s;
preflightOK,published,normalstop/install/startSAMEWORLD;verifyOK.
At1081255 oldtimerexpired, exactFinnMossmissionRETURNING,Iron11bread/11meals/
1nourished40starving. This directlyconfirms timerstall,not hypotheticalroutefailure.
At1079390summaryconflicts0,incident8(newindexentryneedsclassify),Ironstill4meals/
41starving beforeoldtimerexpires. NewincidentclassifiedPRODUCTION_BLOCKED
structure:2-workshop at1075915 awaitingReviewfalse; no quarantine/custodyconflict.
No fullrecoveryclaim.
At1082495 beforethirdrestart: Clearwater31nourished/0starving,97breadusable;
Redwillow34nourished/5starving,30breadusable;Iron4nourished/37starving,8bread
all8allocatedtomeals. Bothmealconsumptionandactualdeliveryobserved; no claim
allhungerorperformancepeaksresolved. No need repeat unchangednativepilot for
thirdchange (schedulerreadiness),but takepostdeploysummary/food/performance.
No broadgreen/fullnativeacceptance claim.

## Evidence and next steps

Sourceignored build/r211-{initial,towns,population,meals,recovery}.jsonl,
R211MealFacts.java reads latestcheckpointonly/noWAL and printsactualreleaseexception.
R209FoodRead/R209ReservationHistory exactcommercialprobes; R203BalanceFacts
broadeconomyread-onlysnapshot. build/r211-economy.snapshot + economy-facts.log
at1053305:53UNLOADING,12LOADING,3PREPARING,2TO_SOURCE,2OUTBOUND;
73CARRYING/23AWAITING_LOAD. Historicalbaseline; fixes/outcomesabove.
Clearwaterbalance271.129/free.2813,Iron23.7139/free.0102: moneyheldbyobligations.
Totalmoney1200. No naturalbankruptcyconclusion.
Node build/live-r20-read.mjs summary performance 'settlement settlement:4'.
Recovery/transit withresidentID returnsnotfound, not proof ofabsence.
Priorr209/r210diagnostics retained, includingr210-hot-chunks.jfr.

Threecoherentfixes committed/deployed; source/releaseclean,packtrackedclean.
Final build/r211-final-live.jsonl at1083030: scene/inventory/requiredconflicts0,
readyqueue0/nooverdue,routewaiting0. Recent64throughPMmean37/max286ms;
notfullTPS, startup3.673sspike remains. Clearwater0starving,Redwillow5,Iron36
(5nourished7activemeals). Do notcallallbalanced or allchunkdelaysresolved.
Next usefulcheck: sustainedIronfoodreceipt/consumption and remainingRedawayhungry;
if delaysrecur profilefreshspecificspike, notrepeat unaffectedmatrices.
No forcedchunks or diagnosticworldfileedits. Atmostonepilot20FPS,stopaftercheck.

Skills previouslyread retained: serverops/references,worldgenperformance,
releaseverification/gate-matrix,engineeringprotocol,affectedexecutionsemantics.
pm-client-investigation usedfor2boundedexploratoryvisits; bothstopped.
Earlier broad economicwork/accepteddecisions inarchivedledger, notnewmandatorygates.
