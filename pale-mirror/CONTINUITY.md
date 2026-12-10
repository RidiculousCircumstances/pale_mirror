# Pale Mirror continuity

Implementation: /home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror

## Assignment / authority

Latest user asks diagnose WHY CURRENT BREAD OUTPUT IS SLOW; explicitly defer
insufficient wheat harvest. Diagnosis only in this turn, no code fix/deployment,
new goal or push. Older regional viable-economy/trade objective paused/unproved.
Canonical rules/protocol, Serena manual and release/server skills retained.
Sole authorized read-only adviser /root/db_retention_review (Sol/high) reviewed
cargo search, now done/idle. No other agents. Separate histories, no SSH.

## Current diagnosis / next action

Full qualified findings and claim limits:
[docs/analysis/bakery-throughput-20261210.md](docs/analysis/bakery-throughput-20261210.md).
Raw data implementation/build/economy-next-step-20261210 and
build/bakery-throughput-20261210. Source clean bb0e4077a throughout; no newgamecode.

Window2763175..2787142 registered388bread/1164wheatinbaking; wheatstock2672.
Atworking snapshot~2788461,36ovens/2unfinishedoperations/8supplyorders. Positive
proof of underloading, NOT proof26permanentbugs. Accepted finite programmes
and remainingbread allowances exist. Lackofdemand/globaladmissiondenial excluded.
Main nearest restriction is actual fuel/material delivery before executablebatch;
Sunreachmain has63wheat/noFUEL/noheat. North13logsowned/2stored;11heldbyforester.
Other towns have storedplanks and supply awaitingstart: notallregionexplained
by nofuelanywhere. No full timebreakdown yet; notclaim recipe itselfslow.

NoraFox resident1-10/jobforest-work:settlement-1-62/gen341/DRAINchanged2072403,
at2794880+2801436 still11birchlogs/exactwoodenaxe5512(damage38/max59)/authorityACTIVE,
noactivetravel. Trace95s60TPS COLD/0players (~2795989..28018xx), almostallFREEafter
2796000: validforloadedcargo cleanup, invalidfornewbakery staffingclaim.
15612events/2producererrors/0seqgaps;66cargoCALCULATING/1WAITING_ROUTE,230stores.
Otherforesterfoundreceiverfromdifferentorigin. SHARED_CLOSED_COMPONENT iscached
negativeconnectivityproof, NOT expensivefreshsearchorproofcachewrong.

Confirmed reachable sourcebug: FrontierV3OwnedCargo.Plan.advance92–96 refreshes
alternative descriptions onglobalgeometryidentity changes (forest/containers/etc).
PedestrianAlternativeRoutes.advance111–115 thenflattensnestedOptional: bothpending
outerempty andterminalinnerempty satisfyisEmpty; refreshPendingcanrestartMetadata
BEFOREcurrentsearchfinishes. Fix sharedpending/terminalcontract +scopeddependencies,
notforestry-specifictimeout. Reviewerconfirmed. BUT trace28→0canbeNORMAL
finishSharedCatalog; noattributionofallNoraDRAINtothisbugyet. Origincomponentmay
actuallybeisolated. Cheapestnextdiscriminatorlabelsnormalmergevsrestart/refreshcause.

Second code-level livenessgap: Cargo.contact hides exhausted search behindsame
Optional<Order> as pending and retries; ForestryWorkReview.DRAIN retainsjob/worker/
cargo withnoexactdeposit. Needtypedterminalfailure→domainreconsideration alongside
pending+addressedwake. CurrenttraceNOTproofNoraexhaustedall230contacts.

Clearwatermodel2811748/seq4038 bread38 withbirchplanks38; nochosenbirchproducer,
currentplanks0. At2812781 NEWseq4039 bread58/coal11 pluscoalextraction2; ovensempty.
DoNOTdeclare phantom supply/inconsistentCP-SATfromthis: diagnosticiscurrentreconciled
advice, notoriginalfullwitness/chargehistory. Couldbeconsumedallowance/changedstock.
Nexttraceboundaryisoriginalacceptedchain→charges/liveupstreamorder→realETA→physical
supply. requests.inputsReady onlychecksrecipematerials, NOTfuel/readiness.
OlderfoodOutlookandcurrentfuelchoicearedifferentframes, notproofcontradiction.

Suggestednextconnectedfix ifauthorized: sharedsearchretainsprogressonpending;
domainsreceiveunreachableoutcome; inspectacceptedprogrammeinputswithactualcharges/
upstreamorders beforealteringeconomicchoices. Harvest/fieldbalanceexcluded.
Latestsubstantiveupdate08:16UTC; finalscopedreportnext. GeneralgoalETAunknown;
needsresolutionoftheaboveboundaries, notanotherunrelatedlongwait.

## Last delivered code slice

bb0e4077ad6ea5b27f9fb7b26a3d64a9ae601a7b fix(mining): retain required cuts across
byproduct delivery. Pure OwnedMiningWork shares currentrequired/toolcompatible
successor choice with adapter, retains samejob/unpaidwork/exacttool acrossDRAIN.
ConnectedtestscoverSTONE→COAL/codecrestore/typedtransfer/separatelots/wrongtool/
withdrawndemand. check+NeoForgecompile andcleanpackagePASS.
Map docs/analysis/mining-project-continuation-20261210.md.
Native~222s60TPS2759964..2771220 (3producererrors), sameSunreachjob514/gen412:
COAL16+17→deposit2coal→samejobSTONE18→effect; exactcoal lot...514-6 burned1600heat
thencreated5breadat2770377. No globalsteadybalance/HOTclaim. Alreadydeployed;
doNOTredeliverorretakeacceptancejustbecauseuseraskswhyoveralloutputslow.

## Prior useful corrections

8acc77da6: freshlocalfinite renewal independent ofunfinished optionaltradetail.
NativeSunreachPlan1702/eastorder28919 produced3bread; oldbreadremaining3, not0.
Zero casepuretest only. Map docs/analysis/local-food-renewal-20261210.md;
proof build/local-renewal-acceptance-20261210/causal-summary.json.
12eff36b3+6e894a4c4: refreshinput ofretainedwork withoutidlemachine/newrecipecharge,
ignoreburn-clock-onlychurn;32acceptedSunreachreceipts/all12townsexercised.
Map docs/analysis/fuel-continuation-20261210.md.
d8fd8c76d: forecast/miningadmission shareprojectrank/travel/exactwearbudget;
e1ec5c423: fastcargo review reads actualworkgate instead ofdefaultfalse;
map docs/analysis/fuel-forecast-alignment-20261210.md. Oldunfinishedbyproductlimit
there is historical and resolved bycurrentincrement. ETA stillapproximate.

Earliercb45b819b releases completedoptimizer/obsoleteancestorretention. Longrun
memory stability unproved. Prior7ccf JavaheapOOM atCpSolver differs from later
systemd-oomd soft18GiB/PSIkill. Onlysoftthrottle removed; hard20/heap12retained.
OldDec4dump isnotnewcrash. Retainedheap/MAT inbuild/trade-actual-cycle-20261210;
superseded/derivedheaps alreadyremoved.

## Runtime / resources / tools

Runtime/home/rd/far-frontier-server; servicefar-frontier-v3-live.service;
25565/admin8093/artifact8092. Worldnatural-joint-food-seed140-20261208;
DBpm_main_joint_food_20261208/PGcontainerpm-persistent-owner-combined-20261112/userprobe.
Namespace7248c987-6f98-4b2e-9dd4-b6070124a6ed/process2d64d79d-ba76-4e06-b630-eaaa0a320149.
Installedbb0e SHA25630d23f0965c986829d95b36aac471d9b667727dbf30f14fa888a5bf07239a3af.
Java22/RustABI6/GenZGC12GiB/MemoryHigh=infinity/hard20GiB. Java2355024 reverifybefore
attach/MainPIDwrapper. HeapDumpPathbuild/mining-project-continuation-20261210/runtime-oom.hprof.
Lastread2830040 REGISTERED330/12towns/20TPS; traceclosed, noHOT/client/JFR/
acceleration/observer/indexjobremains. Disk~158GiBfree; rawproofcap64/freefloor64.
Warmimages/home/rd/proj/pale-mirror-work/main-joint-food-checkpoints-20261208~22GiB/cap24.

Reusebuild/hunger-live-20261127/observe.py via runpy, redirectsaveevidence.
Diagnosticsstatus/trade/production_model/actor, graph/view; tracestopfinally.
CodebaseMemorycurrentbb0e(Javafullycovered,7nonJavapartial/0unusable); Serena
implementationbound. RuntimeContextwhyunavailable(scan_partial,candidatelimit),
directsavedfilesused; notproofabsence. SourcecleanintentionaldetachedHEAD.
Packtrackedclean/preexisting.f0v-baseline/untouched. Governanceonlynewdiagnosismap/
ledger; separatecommit. No push.
TownIDs1Northwatch2Stonefield3Dawnbridge4Redwillow5Ashcross6Hearthvale7Clearwater
8Ironmeadow9Southgate10Mossbrook11Westhaven12Sunreach.
