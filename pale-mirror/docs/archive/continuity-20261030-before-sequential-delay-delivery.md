# Active continuity — 2026-10-30

## Active task — full delay attribution followed by sequential optimization
User now requests fresh complete delay tracing, then fixes/optimization of measured
costs in sequence. Main alone/noagents/autopush/newgoal; paused20goal unchanged.
MAIN+SCALE startcbeb as deliveredbelow. IMPL eab8497d2 with WIP tracingonly;
no productionoptimization yet. PreserveMAINworld; SCALEresetonlyforpairedcomparison.

Fresh60s ordinary matureSCALE JFR COMPLETE, current-mature/report under IMPL/build/
simulation-throughput/causal-sequential-optimization. Clock451121→451642,8.68615/s
INPROFILE only; ownerCPU26.029s; ownerstage25.978,EXACTrunning14.225,WALrunning9.761,
owneruninstrumented6.281s,unknown10.795%.593631events/0loss;graphreferencesclosedTRUE,
dependencyclosureFALSE. Mainbucket due-actions4.214s,owned-state3.319s,harvestcold
1.810s,reference-schedule-subjects1.424s,ambient1.199s,mealplan1.003s. DoNOTcall
profileTPSordinarythroughput oralltracecausalitycomplete. Raw64MiB JFR; report280MiB,
normalizer331MiB; avoid rereading partiallywritten outputs. Pipeline60544 COMPLETE.

Detailproducer committed6e05ab181,57Frontier+1NeoForge+guardrailsPASS,frozenJAR/
packagePASS12s. SCALEretainedmatureworlddeployed;MAINstillcbeb.30sdetailcapture
COMPLETE detailed-mature/report: profile6.21544/s,unknown6.8045%,closurepartial.
owned-stateunlabelled1.210s;harvestheld.554s,activityheld.506s,extractionheld.406s;
navhostretention/advance/wake.298/.646/.249s;wakekeys.601s;schedulesubjectrefs.536s.
detailed-summary.json holdscompact exactbuckets. Otherunknownsremainexplicit.

Firstoptimization committed260f61a5b, IMPLclean: ScheduledSubjectExistence separates
stationID publication+per-site nestedIDfacts fromprogress; ServiceDestinationClaims
uses sharedImmutableRegistryView/GroupView forchangedspatialmemberships (oldimmutable
readimages, co-locatedactors/incomingvsmealpreferred semantics unchanged). New
EconomicAccountReferences addresses accountdeclared-kind→company/resident existence
insteadofunconditionalall-accountloop. No personalmoney/accounts introduced; actual
accountrowcountNOTmeasured, doNOTclaim3000financialaccounts. Source-proven fullscans,
notnewbusinessrules. Firsttwochanges66focused+55nativeeconomyPASS; afteraccounthelper,
24focusedcomposed/negativePASS13s. Accountfixtureinitiallyassumedresidentfinancial
accountexists; correctedtoexplicitzero-moneytitleaccount fixture. Checksnotweakened.

Maturecheckpointcreatedafterdetailedcapture bynativeall-dimensionssave/exit,109files
manifest+args/config/source6e05 identity. Receipts checkpoint/,manifest.json,
identity.json. SCALEONLY;MAINworldretained. Baseline24851 COMPLETE:590ticks/
61.880576s=9.534494/s,debt1185→1833,all7OK/noFF/recovery. Noownbuild/profile/client
overlap duringordinarywindow. Existingprofile6.215/s is separate attributionONLY.

NOW final260f deploy+ordinaryobserve+30sdetailcapture running session45830:
paired-final-{deployment,observation}.log andoptimized-detail.log. deploy-paired.py
restores SAMEnewmaturecheckpoint andrecordsindependentdeploy-final receipts.
RELEASEclean detached260f, guardrails/JAR/package PASS22s. DoNOTcheckout/build/
profile/client duringordinaryobserve; finalcapture startsAFTERordinarywindow.
Waitcompletion,comparewholeTPS andexactphasecosts honestly, proceednextconfirmed
causeifnecessary. MAINstillcbeb, no update this taskyet. Finalverifiedsource must
becommitted/deployedMAINvia existing reviewedhelper(retainworld), finalidentity/
logs/nativechecks, docsresultscommit andledger. NoautoPush/newgoal/subagents.
Report IMPL/docs/frontier-v3-sequential-delay-optimization.md. Old20goalpaused.

## Latest scoped delivery COMPLETE: owner-thread optimization
User authorized all four owner-thread directions together: fine-grained validation,
expensive pure planning through existing preparation, addressed native custody/
projection maintenance, and admission reuse. Main alone; no agents/Terra/autopush/
newgoal. Implemented, verified, committed, measured and MAIN+SCALE deployed; stop
and report this cut. Whole-scale20TPS/no-growing-debt remains OPEN/UNMET. Old goal
1793160688 stays API-paused; do not resume, duplicate or complete it. No further
optimization breadth started. Protocol: docs/engineering-agent-protocol.md.

## Source and exact installed identity
IMPL /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror (Gitroot parent),
branch feat/baker-carry-orders-20260926 CLEAN HEAD eab8497d2a2650f9e449aee7a4dbfb1deaff4941
(results-only). Production cbeb1f6e3c704e4ea0bfa16e4863ed6a85939dfb; preceding260c0abe7
and4bd5f7146. Start70e4b15cf/produceraf28fd3ad. RELEASE /home/rd/proj/pm-r242-economic-
release/pale-mirror CLEAN detachedcbeb. PACK /home/rd/proj/minecraft trackedCLEAN
f72713382957f1ee1f814165aa3025bc83edbc66; unrelated.f0v-baseline/ preserved.
Governance pre-existingWIP preserved; this task changed ledger/archive and one
architecture boundary clause only. Never bulk-stage governance. No push performed.
Java21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2;
runtime22 /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java.
FrozenHTTP18092 serves RELEASE JAR.

MAIN /home/rd/far-frontier-server,far-frontier-v3-live.service active,actualJava3185448
(resolve again before ops),25565/RCON25575. World frontier-v3-r281-cold-atomic-20261028
RETAINED,seed126,12townterrain-r31,2advice/2nav,4G/12GZGC. Final3samplesstatusOK,
instant1990861→1991284,pendingOrdinaryTicks0,noFF/recovery. No freshERROR/quarantine.
SCALE IMPL/build/simulation-throughput/scale-server,far-frontier-r31-scale-audit.service
active,actualJava3167783,25579/RCON25580. World scale-r31-schema313-seed126,100towns/
~3031residents,2advice/2nav,2G/8GZGC,analytics/authored disabled. Final3samplesOK,
instant442327→442541,debt3342→3551,noFF/recovery. No freshERROR/quarantine.
Both installed+frozenartifact SHA512:
4ba6dcf82a1be219d336de63636df4234debfd42092bf2474652b167cf80151cabe1794a3d4e44648c926c0d7ffcd281e2541b85e9bec9e6b73e7753051f1b61
Native all-dimensions save/exit, clean ref/runtime/profile/checksum, existing root
publish/install/preflight/verify and freshstart/ports verified. MAIN never reset or
checkpoint-restored. No task client running. No active observer/build/capture sessions.

## Implemented boundaries and verification
Existing ImmutableReferenceIndex now addresses group/mission/supply/shipment
relationships; missionport declares complete row reads including absence. Full
diagnostics/recovery use sameownerhelpers. FungibleBindingReadIndex/commonGroupView
reuses23 account-filter queries, preserving order/epochs/branches; private mutational
ledger scans deliberately outside scope. Worksite custody selection joins declared
scopes to live/PREPARING obligations; stable listidentity/order retained, changed
selection resets departurecursor. AdmissionHELD wakeevidence reuses exact pass/
state/action or owner-issued proof; budgets, READYchecks and ownership unchanged.

HarvestContainerReservations projects complete reservation/accountfacts separately
fromprogress/time through existingregistry/group/referenceviews. Changed exact
accounts/containers invalidate checks including absence. Six physicalclaimports use
complete immutable publicationcutoff. Generic32-pair per-thread weak immutable-map
fallbackdifferences share fullcomparisons; cheap producerlineage first, mutable
input excluded, traversalorder retained. GoodsTradeParticipantValidation separates
legalidentity/knownhomes fromquotes andaccountkinds frombalances, addresses changed
readers withsameownerchecks. Engineeringdistinctness avoids gathering unrelated
workers onlywhen noengineering/activemedicalcrew exists; originalassertions unchanged.

Additional exactoffload ofharvestCOLDprogress andtransportprogress was tried then
WITHDRAWN after nativecomparison showed nooverallgain and extra workerhandoffs.
Existing expensive harveststart/extraction/activity/navigation preparation remains;
canonicalpredecessor/order/publication/WAL fences preserved. Do NOT claim newparallel
clockprogress or forcedoffload as a deliveredbenefit. No Reactor/newframework/schema/
businessformula/workerlimit/detailreduction or authorityrelaxation.

160focusedFrontier+17adapter+55nativeeconomy+4nativeblock-extraction PASS on260c.
4bd5 focused186Frontier+23nativefield-turns+guardrails PASS59s; economy55 passed
beforemapdifferencefollowup. Finalcbeb:117trade/engineering checks17classes passed
acrossmainrun+correctedregistryfixture rerun,55nativeeconomy PASS. Newfixture first
incorrectlyexpected valueupdate toexecutepublicationaudit; correctedtoinvokeactual
validationboundary/fullaudit/validpredecessorrecovery. No productioncheck weakened.
Frozenfinal guardrails/JAR/packagedverification PASS9s. FullunfilteredFrontier run
cancelled earlier inunchangednon-target coldBomber/settlementAssault fixture; retained
stack. NO fullsuitegreenclaim, no hive changes. Two oldunrelated NeoForgefailures
remain; do not blindly rerun allcheck orhide them.

## Comparable native measurements and limits
Report IMPL/docs/frontier-v3-owner-thread-optimization.md. Receipts IMPL/build/
simulation-throughput/owner-thread-optimization/{measured-summary.json,native-*,
deploy-r3,deploy-main-final,final-runtime-check.log,frozen-r3-build.log}.
Each leg restored SAME109-file native-saved primitive-spatial-paired/checkpoint,
filemanifest/config/args/seed checked, recovery then60swarm+7x10ssamples. Noown
build/profile/client overlappedordinarywindow. Separate30sJFR afterordinarysamples.
MAINworld untouched; SCALEdisposablecheckpoint restore only.

Baselineaf28:610ticks/61.731112s=9.881565/s,debt1279→1904.
First260c:597/61.708944=9.674448,debt973→1610 (-2.10%);nooverallgain.
Second4bd5:559/61.775587=9.048882,debt1061→1738 (-8.43%);nooverallgain.
Finalcbeb:694/61.724780=11.243458,debt938→1479 (+13.78%vsbaseline).
This is a boundedsharedhost/samecheckpointcomparison, different advancingcanonical
start/asyncworkmix; notisolatedcontribution/confidenceinterval/HOT/fiveplayerproof.
Debt stillgrows;20/no-debt NOTachieved. Firsttwocandidates wereSCALE-only, neverMAIN.

Separateprofile baseline→final:6.065905→6.306271ticks/s,ownerCPU12.474→11.315s.
Exclusiveobservedstagewallseconds:groups.577910→.021747; worksiteprojection.855195→
.106717;owned-state2.291891→1.772225;relations-trade.518072→.339266. DoNOTturn
these different-workmixwindows into universalCPUpercentages. FinalEXACTrunningwait
6.989s,WALrunning4.634s,owneruninstrumented3.004s remain. Profilemissingcaptureedge/
causalreferences and unexplainedtime explicit;0JFRdataloss butcausalclosureINCOMPLETE.
AllordinarysamplesOK/noFF/recovery;5sampledtowns0starving,2townsactivehunger/mealwork.
No newterminalharvest/fulfilledcontract inthosefiveviews; notwholeeconomy/HOT/M3proof.
R2helper accidentallyreused R1deploymentlogpath; finalR2receipts movedto deploy-final/
receipt-path-correction.txt. Overlapping R1deploylogs lost; itsnative/JFR/capture
identity intact. FinalR3 andMAIN receipts independent/noambiguity.

## Retained tracing and earlier context
Produceraf28fd3ad/analyzer70e4b15cf optionalread-only JFR turn→attempt→action→task→
coalescedready→observation andtransaction→WALreceipt links. SingleboundedcaptureCLI,
streamingJavanormalizer/Pythonanalyzer/localHTML+Perfetto; noalternativescheduler.
Navigationevents are slices, notwhole-routeIDs. CPU separatefromwall/stack samples;
unknowns/captureedges explicit. CLI capture-simulation-delay.py checks exactservice
Java/cwd/processbirth/source/artifact,10–120s/max128MiB. report/status/timeline in
trace/report/.47Java+11Python+actualChromeCDPUI checks previouslyPASS; MCPbrowser
executablemissing,installedChrome fallbackworked/closed. No MCclient needed here.
Reactor remains experiment-only, no production dependency. Earlierdelivery details,
sourceidentities andoldgoalcontext archived unchanged:
[prior ledger](docs/archive/continuity-20261030-before-owner-thread-r2.md).
