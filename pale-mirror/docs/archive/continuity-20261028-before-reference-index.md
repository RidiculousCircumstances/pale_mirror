# Active continuity — causal scale optimization, 2026-10-28

## Assignment
User explicitly requested goal and FIRST tracing to establish concrete delay causes.
ACTIVE goal1793160688: finish agreed scale (100k² world,100towns×20–40people,
5 independent player footprints), then terminalwork/food/trade,HOT/COLD/restart.
Main alone. NO subagents/Terra, NO automatic push, hive excluded. Scoped reviewed
commits/verified deployments standing-authorized. Preserve histories/WIP.
A–F source exists; G OPEN/FAILED. No completion claim. Do not stop at helpers or
optimize another leaf without causal evidence. Static connected source first;
focused semantic/negative/recovery checks, no timing-test campaigns. Updates≤60s.
AGENTS/protocol/performance/release/serverops skills fully read; reuse unchanged.

## Workspaces / operation
IMPL=/home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror (Gitrootparent),
branchfeat/baker-carry-orders-20260926, HEAD8529ec66f with current subject-retirement WIP.
RELEASE=/home/rd/proj/pm-r242-economic-release/pale-mirror clean detached8529ec66f.
PACK=/home/rd/proj/minecraft HEADf727133 trackedclean, unrelated.f0v-baseline/.
VERIFIER=/home/rd/proj/pm-r31-index-verification/pale-mirror retained2deb23019WIP inactive.
Governance unrelatedWIP inclarchitecture.yml preserved, do notstagewholefiles.
Plan: IMPL/docs/frontier-v3-simulation-throughput-and-graybox-plan.md (latest sections).

Main=/home/rd/far-frontier-server,far-frontier-v3-live.service --user,
25565/RCON25575,retainedfrontier-v3-r279-public-market-20261027,seed126,terrain-r31.
Private=IMPL/build/simulation-throughput/scale-server,
far-frontier-r31-scale-audit.service --user,loopback25579/RCON25580,
retainedscale-r31-schema311-seed126,seed126,scale-r31,heap2–8GB,
analytics=false/authoredEnabled=false. NO world reset hiding failures.
BOTH8529ec66f deployments VERIFIED, SHA512:
e3e2f8c694bc418ac3d1b8cfa4f0d90fb7ef786d844f512486e7676d70a70ba83d48854bb6ce38cdb81d5a65ce49eb1cf67d12a50cfc5a6c9bb47e5d2595e133.
Receipts build/simulation-throughput/deploy-{scale311,r279}-no-op-world.{py,log}.
Both priorad114deployments verified too; mainfollowup tick738539/rev1529861/debt0/
recoveryfalse. No reset/client/push. Capture45921COMPLETE; privateownedJavaPID at
no-op-world-java-pid.txt; verifyservicecgroup/exe/cwd beforeanynewattach. No running
nativeclient/Xvfb/capture. Latestmainongoing performance notqueried after8529yet.
TaskHTTP18092 Python1676028 serves RELEASE/build/libs; preservewhileconsumed.
Do notrebuild/moveRELEASE whileinstallerconsumesit (none now).
Java21=/home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2;
runtime22=/home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java.
RCON:nodebuild/forestry-native/query-runtime.mjs <properties> '<command>'. NEVERprintsecrets.
Normalstop=RCONstop→AllDimensionsSaved+closedports→wrapperstop. Private singleartifact
installer preservesprofile; fullrootinstaller resetsit. Frozenref/pinnedJAR/freshstartup
mandatory. Server-onlychanges: no clientupdate. Rawproof~31GiB<64cap/free242GiB.

## Measured causal map
Previousd9f ordinary1001.805ticks/s; no establishedscalegain. Detailsarchive/plan.
New1d2b8b78f adds on-demand JFR: exactaction/world/revision passes, async exact/advice/
navslices queue/run/computed/ready/observe/revalidate, transaction/WALmembers/force,
readycallbacks, clockturns/attempts/budgets/queuepressure. No canonical/schema/policy
changes. tools/performance/SimulationDelayReport.java streams≤1Mevents/100ktasks,
unionsnestedownerturns, partitionswallgaps, explicitmissingcoverage; parallelCPU/
inclusivestages NOT additive. JFRDataLoss0 doesnotprovefullsubjectcoverage.

1d2 delay-trace-ordinary100.jfr/report/cpu:44.784682s exactlyaccounted,402130customevents,
noDataLoss; tick51624→51687=1.406731canonicalticks/s,debt1511→2350. OWNER45.26%,
BUDGET30.06%,EXACT_RUNNING17.99%,WAL_RUNNING4.40%,exact-ready1.91%.
Confirmed38787QUEUE_BUSY/39057adviceattempts vs1634PUBLISHED. Pending/full-lane advice
used unaddressed business polling; everychangedworldinput restarted thosepollrounds,
burnedallowance. CPUworkerhotspotsalonewerenotthiscausalproof.

0bda8df97 fixes this inexistingkernel: separate ephemeral capacity/result waits in
ScheduleExecutionIndex; bounded8inflight explicitready checks, one faircapacity
reservation; nativehostdeclaresactualcapacity/readiness. Nofakeownerkeys,timers,
retryWAL,changeddeadlines,pool/budgetraise. Canonicalmembership/order and owner+
completionrevalidationremain. Recovery discards onlytechnicaltickets,retainsactions.
75frontier/45native/guardrails/packagePASS36s; cleanreleasePASS29s.
0bda advice-readiness-ordinary100.jfr/report/cpu:44.840548s exactlyaccounted,
118087events/noDataLoss,tick53096→53205=2.430836/s,debt1085→1875: STILLFAILED.
QUEUE_BUSY=0/330actualadmissions; actionpasses4046vs42439; BUDGET0.12%vs30.06%.
Structuralretryfix confirmed; evolvingworkload means NOT a controlledglobalratio.
Remaining OWNER53.97% (canonicalvalidation11.185438s nested), EXACT_RUNNING36.17%
(movement6.282856s,objective.review4.987001s,stock_reconsider2.685710s), WAL3.61%,
unattributeddispatch5.13%,exact-ready0.88%. Next optimization must targetthesepaths.

## Retained-world failure fixed
Main0bda verifierinitiallyOK, butfollow-upcaught planning-recoveryquarantine+normalexit.
Causeunchangedfield/toolpath: pendingharvestcurrenttargetrequiresservice, butlabourstart
had no normal service disposition. Savedimage1443223/tick698304 namesfield6/job190/
worker6-13, stone_hoe130/131damage, HARVESTED/serviceablefalse. Toolnotdestroyed.
Previouscrop-onlycheckmisses requirementschangedby sow/skip/retarget/regrowth/batch.
48449362f addsFieldEquipment.needsService forCURRENToperation andexplicitunusedwiretag8
SERVICE_REQUIRED inexistingfieldequipmentevent. Ownerprovesexactequipment/execution/
requirement+no pendingphysicaleffect, endsworkoffer,preservingcells/cargo/item. Existing
return/retirement executesnormally. COLD/recoverypreview andHOTequipmentadapter use
sameowner; ToolWorkRate staysstrict. Noexceptionsuppression,worldreset,inventoryrepair.
39frontier/45native+guardrails/package cleanreleasePASS30s; bothdeployed,mainrecovery
nowfalse/debt0 asabove. Sourceplanrecordsproof. NoHOTnew-serviceclaimyet.

## Current increment
14ac76d91 adds a weak complete-snapshot visit to EXISTING ImmutableInvariantRegistry,
with lazy complete dependencies, immediate consumerTransportGroupMissionPort. Skips
only repeatedinputconstruction withinSAME immutableWorldState; newsnapshotstillreads
samefullvector; fullAuditbypassesboth; withdrawal/reuse/failedproof/epoch covered.
No strongoldworldretention. Focus48PASS53s; cleanrelease48+45native/guardrails/package
PASS25s (snapshot-validation-release.log). No controlled aggregate gain; measured next as below.
Completedcapture-snapshot-validation.py (ordinary100,recoveryfalse+warm20s,
45sJFRbounded128MiB,ownedPIDproof,streamreports). Capturecomplete, no nextcaptureyet.
OriginalImmutableLookupMap is hashedLinkedHashMap, NOT64overlaychain; don'tfiximaginedchain.
Additionaloffline0bda costs:926movementEXACT/6.46s;40objective.review/5.022s;
22stock_reconsider/2.645s;1147canonicalvalidation/11.185s. Helpers/output
advice-readiness-{clock-costs,dependency-waits,validation-stacks}.txt. Thresholded
JFR hasnoPMmonitorcontendedsamples; poolparksmostlyidle, cannotcountasworldblocking.
ThreadCPULoad normalizedbyhardware; don'treadsmallfractionsasidlethreads.

14ac snapshot-validation-ordinary100.jfr/report/cpu:89816events/noDataLoss,
44.824867s accounted, ticks60001→60079=1.740106/s,debt1541→2361: STILLFAILED.
OWNER51.37% (validation9.491580s nested), EXACT_RUNNING44.51% (stock_reconsider
11.449246s,movement3.693290s),WAL2.62%,budget0.10%. Evolvingworkload,no controlledratio.
ad114da60 shares completedimmutable staffing/equipment/sourcing results between
exactpreparation and committingowner viaexistingImmutableResultView+snapshotwrapper
(4 exactworldidentities×256queries perproducer). Mutableallocationslocal; changedworld/
home/tick recompute; currentreducervalidationremains. Focus58PASS30s; cleanrelease
58frontier/45native+guardrails/packagePASS. Bothretainedworldsdeployedverified.
ad114 shared-economics-ordinary100:44.737504s,102829events/noDataLoss,tick62599→62736
=3.062308/s,debt998→1764; OWNER52.66%(validation11.090258s),EXACT41.86%(objective
review7.334245s,movement5.980992s). Evolvingworld,no controlledspeedupclaim.
8529ec66f fixesconnected source: withStrategicPlans often receivedSAMEcurrentplans
butwithChangesalwaysconstructednewworld, invalidatingexactviews+auditingnochange.
Nowtypedpatch exhaustivelycompares33explicitcomponentidentities; no-opreturnscurrent
validatedworld. Equaldistinctcandidatevalidatesnormally; fullAuditbypassesfastpath.
Focusedworld/patch/relationship/reference/staffing+guardrailsPASS30s; cleanrelease
+45native/guardrails/packagePASS38s. Bothdeployedasabove.
8529 no-op-world-ordinary100:44.890779s,137627events/noDataLoss,ticks63101→63294
=4.299324/s,debt1010→1716; STILLFAILED20/s. OWNER56.82%(validation12.676877s),
EXACT36.35%(movement7.396031s,objectivereview3.182078s,hauling2.409346s),WAL4.43%,
budget0.13%. No newnativeclientacceptance/terminalfeatureproof.

Current subject-retirement WIP: replacewholeworldsubjectunion/removaldifference in
ScheduledSubjectExistence+FrontierReferenceClosure with SAMEclosedrootmap sources,
fixedbootstrap+nestedIDs, possible-removaldelta+exactmembership. ImmutableMapChanges
forEachRemovedKey useswitnesswhenavailable,fullcomparisonothermaps; novalueequals.
ActualretirementsstillrejectUNCHANGEDincoming schedules; additionsdonotborrowwhole
queue. OldunionAPIremoved/testsupdated, notparallellegacy. Currentfocus15402(after
initialfocusedPASS15s; addedhelpernegativecases) in subject-removal-focus.log.
Sourceplanupdated but WIPnotcommitted/built/deployed; no measuredgain.

## Remaining / next
Continue measured scale optimization (not goalcomplete). Inspect remaining exact
movement/objectivecalculations and canonicalvalidation caller costs fromlatesttrace;
repairconnectedconfirmedpaths, then ordinary100+terminalfeatures,HOT/COLD/restart/
5footprints. Sameworldnativeproof; nofakeclockgain bydroppingduework orreset.
One on-demand20FPSprivateclient onlyduringnamedcheck,stopafter; never:0.

Existing independent failureOPEN: FrontierV3PedestrianPlanningTest.
restartRebindsLostCalculationAndActualServerCompletionWakesWaitingGroup endsfixture
clock6004 READY/onezero-workroute. IDENTICAL failure onclean d9f (delay-trace-navigation-
baseline.log), not introducedbytracing. Notwaived orclassifiedproduct/harnessyet.

Sourceleads (NOT fixes): GroupTravelCohesion.segment clips each memberagainstCURRENT
peerpositions; many9–16surfaceCOLDlegs. Also repeatedlyprojects samecurrentmembers/
policy over fullitinerary for eachcandidate point. ActualordinaryindividualCOLDtravel
alreadyanalyticTimedKnownRoute, notper-cell20tickdiskhistory. Groupredesign must
preservemixedHOT/partialcustody,interruptions/death/food/recovery; cannotjustdropcohesion.
ScheduledSubjectExistence ALREADY checks changedkeysets viaImmutableMapChanges and
reusesunionwhenmembershipunchanged; don't proposeimaginarymissingmembershipcache.
Referenceclosure stillwhole-setremoveddifferencewhenmembershipreallychanges.

Historical details: docs/archive/continuity-20261028-before-causal-clock-map.md and
its linkedarchivechain; sourceplanlatestsections. No push/featurecompletion.
