# Continuity Ledger

## Assignment
R241: USER REQUIRES WORKING WORLD, not another partial report. Continue until real production, meals and trade run. R240 repaired two blockers; current world had irrecoverably ambiguous old effects. User explicitly
says proceed to repair once causes established. Main alone; no subagents, no push.
Commit/deploy coherent verified repairs. Old world retained untouched for causal evidence; new test world allowed and now created.
Do not recreate residents from absence or clear ambiguous physical operations.
Russian progress updates ~60s. No new goal requested.
Skills already read: performance, release, server ops, engine source, client investigation.
Historical details: docs/archive/continuity-r240-before-storage-recovery.md.

## Working copies / live server
Implementation /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror (parent Git root),
branch feat/baker-carry-orders-20260926 HEADa2d00c3a6 clean.
Release /home/rd/proj/pm-r229-analytics-release/pale-mirror detacheda2d00c3a6 clean.
Pack /home/rd/proj/minecraft HEADf631234 tracked clean; preserve .f0v-baseline/.
Do not edit stale /minecraft/pale-mirror. Separate histories/commits.
Runtime /home/rd/far-frontier-server, unit far-frontier-v3-live.service.
Invocationaa1e206b80a142d68df017e185695754, started12:40:12Oct24 on a2d00c3a6.
Fresh verify PASS build/r241d-deploy-verify.log, SHA build/r241d-sha512.
World frontier-v3-r241-working-20261024, UUID24fce6f0-5dae-4e87-b199-7e2aa1656382,
seed126/rulesetr26. Old frontier-v3-r232-distant-20261023 retained untouched;
graceful save11:49:03, evidencebuild/r241-old-world-final.log. No old state copied.

## R241 confirmed acceleration defect / deployed repair
Real fullpack HOT visit at24524–31919: Hearthvale27hungry/30 with187bread.
Relative advance skips PhysicalTurn; FastForwardSafety checked legacy scenes/intents but
omitted common UAEbody custody. Ambient PREPARED bodies and meals froze while nutrition advanced.
Ada6-3 MOVE/bodycustody, native firstadmission never_created. Conflict-only pilot PASS was insufficient.
2fbd73766 adds shared-body physical boundary and ordinary player demand before admission using
existing actor spatial index/body projection/SceneDemand. Existing operator REJECTED receipt
stops COLD acceleration and returns to normal physical execution. No recreatedbody/resource.
Focused15 tests PASS, guardrails PASS, detached build/package PASS, sameworld deploy PASS.
Doc docs/world-recovery-r241.md. R241a native fullpack scenario build/r241a-hot.json/result.json
PASS: exact Ada6-3 NOURISHED1000/mealNONE at37836; onward activity independent.
DuringHOT advance100 REJECTED at37305 actor:pack/settlement-6 PREPARED epoch2, tick unchanged.
Client exited12:07:16; its Netty connection reset is not a server crash. COLD advance admitted
after drain at40118. Hearthvale hunger27→0; all12towns0hungry at44422. Later transient hunger
cycles resolve. No new quarantine or conflicts. HostTickmax58.7ms since this deployment.

## Current validation / automation
R241a COLD monitor completed target120000 at120455 (logCOLD_TARGET_REACHED); no monitorrunning.
11 settledsales, 14activemissions, all12townsfood, repeatedmeals/harvest/extraction, maxhost58.7ms.
Evidence build/r241a-cold-observe.log/observation.jsonl/latest.json.
All six bounded native tickrate100 helpers finished and restored20. No acceleration running.
Gracefulstop12:25:17 allworldssaved; build/r241a-final-server.log. Sameworld retained.
R241b native packprofile20FPS/privateXvfb exploratoryvisit6→7→6 FAILED final sceneConflicts1; client exited. No client or acceleration.
Exact6-25 MayaBaker jobsiteharvest6-7 leasecrop52-r412109 CONFLICT, bodyepoch3RUNNING,19wheat.
Departure123255/residence2 then native return/residence3 proves body survives; reason unretained
as async DiagnosticTrace.Pending isdebug-only. DoNOTreset world or recreatebody.
165d32966 diagnostic-only change compilingdetachedrelease R241c, deploymentnext.
Copiedcanonical build/r241b-conflict-snapshot.bin, nativeledger build/r241b-carrier25.json andfields.json.
Current scene investigation, thenlongrun economy240000 afternativebugresolved.
scenario build/r241b-hot.json, log r241b-hot.log, result r241b-hot-result.json; 45spervisit+frames.
No formalM3claim. Need inspect progress/frames and continued economy after starterfood phase.
Native oldR241a-hot proved exact Ada meal completion; reuse unchangedbodyboundaryevidence.

## R241b observability correction, DEPLOYED
4627aaae6: analytics omitted BakeryColdStep.RECIPE which applies common station transformation
inside worker reducer. At71210 Clearwater7-9 PROCESSING, later jobcompleted but no flowrow.
Added explicit COLDrecipe / HOTprocessing / appliedretiredprocessing categories; existingactual
inventorydelta calculation still suppresses transfers/unapplied/unchangedstock. Fourfocused
economyprojectiontests PASS + guardrails PASS. Initialtestfixture duplicatecontaineraccount
corrected to existing account. Source/RELEASEclean, detachedbuild/packagePASS, preflightPASS,
publishedhostedartifact; sameworlddeploy freshverifyPASS. Runtime4627aaae6.
Evidence build/r241b-focused.log,guardrails.log,preflight.log,publish.log,sha512,deploy-verify.log;
RELEASEbuild/r241b-release.log. No newquarantine. Need postrestartHOT andeconomycontinuation.


## R241d root correction DEPLOYED, native targeted proof complete
R241d a2d00c3a6 deployed12:40:12 sameworld, invocationaa1e206b80a142d68df017e185695754.
Build/package/preflight/install/freshverifyPASS. Source+releaseclean,packcleanexceptbaseline.
R241c diagnostic165d32966 previoussameworld, freshverifyPASS. Nativeprobe6→7→6 done,
no acceleration/clientnow; exact6-25 stillCONFLICT. Logs confirm unbound-hand-without-settled-projection.
Root: ResourceSiteHarvestProcess.reduceHandRelease and StationWorkProcess.releaseHotHand
unbind actualworkcargo on sceneclosure despite BODYRUNNING. Post-commandcarrytag callback
cannot tag already-saved/unloadedbody. Commonbodypersists butresourceproof islost.
WIP: typedfamily release validateshandthen common releaseWithRetainedHand retainsbinding;
onlybodydeparture releasesphysicalinventory. Coversharvest+stationwork. 4focusedfrontiertest
classesPASS (r241d-focused.log). Addedregressionassertions; movedone52linetest to
SceneHandContinuityTest because priorfileat1000linecap. Newfocused/guardrailsPASS r241d-native-focused.log (4nativeunit+1moveddomain).
Initialtestfixture usedunpreparedjob, fixedtoexplicitprepare thenconfirm.
Existingworld recovery: FrontierV3HarvestRetainedHandEvidence usesexactretiredphysical
fieldreceipt(lastordinal21/hand19/workerUUID/layout/epoch/job)+CLOSEDoldscope404164;
notmatchingcountsalone, no replay/mint. Integratedonly existingreconciliationunboundproof.
Nativeoldledgerbuild/r241b-fields.json includesexactcell60 lastaccepted21 hand19.
Newneoforgetestcoverslastcheckpoint/wrongbody/count PASS.
Native fullpack r241d-hot.json / result/log running session42880, same6→7→6; two60swaits.
No acceleration. SAME6-25 recovered at137~k viaretiredreceipt; job7 PHYSICALLYCONFIRMED
terminal at137822, actorNOURISHED/IDLE sameUUIDat138127, depot(-586,65,15).
Evidence r241d-maya-progress.txt(notfoundcompleted), maya-actor.txt, maya-terminal.txt
terminalphysicalReceiptResolved=true/Confirmed=true/intentCONFIRMED. Finalrevisit PASS tick140722 zero scene/required/inventory conflicts. Clientclosed12:43:23.
COLDadvance rejected141237actor6-born-2 and141843actor7-born-4 while normalbodydrain;
thirdrequestadmitted144776 afterdrain, no bypass. Monitorbuild/r241d-cold-observe.mjs
running target240000, session50272/logr241d-cold-observe2.log, ignoresonlyknownoldrequests1/2.
Ordinarynative tickrate200 boundedhelper session68494 restores20~12:48:35.
At150300Mossbrookincomingcoal2delivered, baker10-15STATION_LOADatstation/noheatblocker.
Southgatecourier9-12timedCOLDarrival148120; followactualunload/bake/meals.
Economy stillnotaccepted: Southgate36hungry,Mossbrook23at147970. Firstcoalbought20–54/unit
andsmalllots, initialcashnearlyspent; currentcoal3.6–4/grain0.5–0.65, newgrainexport10→8contract33.
No inferredrebalance implemented. Needobserveactualproductionandrecurringcashcirculation.
Economy13730015sales,15missions; Southgate15hungry+0storedbread, Mossbrook14hungry+0storedbread.
Bothhaveincomingcoal OUTBOUND, bakerSTATION_LOAD carrying3wheat. No completedbreadrecordyet
for9/10; initialstockusedup. Needactualarrival/resumeflowbeforedeclareeconomyworking.
Cash9=32reservedall,10=2micro; cashaccumulatedminersafterfirstcoalexpensive20–54ea, current
coalprice3.6–4 andgrain0.65. Minersbuyinggrain29/31etc, notyetevidencecodebug.
Currentmaxhost72msduringnative; no newerrors.
Doc docs/world-recovery-r241.md andgovernanceexecutionsemanticsupdated. Mainalone,no push.

## R241e additional exact starvation cause, deployed
4f2388049 clean implementation/release. Same world. Runtime invocation009ab3f0d8334aee9f2d70e67d4a62d9
started12:55:59, Done12:56:13, fresh verifyPASS build/r241e-deploy-verify.log, SHA r241e-sha512.
21 focused station/worker/automatic/lifecycle domain tests PASS, guardrails including7architecturePASS;
detached build/packagePASS. No push. Pack trackedclean + preexisting .f0v-baseline.
Causal evidence copied snapshot175251: Southgate forge1600heat/smeltery1600heat with noinputs/operation,
bakery0heat+accepted3wheatorder. First2coal consumedbyidlemetalstations. SupplysortedcontainerIDs;
energy preheatedmaxrecipewithoutmaterialbacking. Fix demand AND burn boundedbyavailableingredients,
admittedinputshipments or exactacceptedworkerinput; closedcapabilityprovider owns familyrules.
Supplysorts by owner economicoutputdeadline, IDs onlytie. No refundedcoal/newmoney/pricechange.
Newautomaticnegative/recoverytest+3fixture adjustments (actualinputs beforefuelburn) PASS.
Read-onlyprobe build/r241e-fuel-proof.txt: idlemetalrequests0; bakery13440deadline0.
At181775 LIVE bakery9 now3200heat, fuel4consumedtotals, nooperationyet; ordinarydayFREEwindow.
Southgate39/41hungry, Mossbrook32/39; otherstownstransient0–6 withfood. Needactualbake/meals.
Readonlyexportprobe175251:9saleablewheat771, conditional45sale/39.14revenue;10saleable924,
conditional34sale/39.92revenue. Not a protection embargo, neither isfutureincomespendable.
Current COLD monitor session74518 build/r241e-cold-observe.mjs target240000, logsameprefix;
newrequestsrejectguardallids>0, firstadmitted181312. Previousmonitor50272 killedexplicitlybeforedeploy.
Ordinarynative rate200 helper session27410 bounded300seconds started12:56:30approx, restores20~13:01:30.
Previousratehelpersallrestored20. Clientoff. R241e maxhost52msstartup sofar. Noerrors/quarantine.
Do NOT claim balanced/stableeconomyyet; do notresetthisworldtohidedepletion. Continueactualflowproof.

## Historical R240 economy blockers (old world only)
At tick1097073 fresh analytics322hungry/359. Last24000ticks no productionOUTPUT/trades.
Clearwater1064wheat/0coal; Stonefield483wheat/83coal; Hearthvale400wheat/58coal.
Bakers STATION_LOAD/INSUFFICIENT_HEAT; pendingincomingfuel suppressesreplacement.
Hearthvale port(-613,64,-22) occupied by FinnVale resident6-24 coal1, COLDavailable,
shipment shipment:internal/0d3378b8-5fd0-37ba-97a4-5857e010a5d1 CARRYING ENDPOINT_HANDOFF
since464584. Othercouriers/miners andbuyercollectioncaravan5-6 waitsameport.
Newdiagnostic shows short route available:2:service=false. Not a pathfailure.
Destinationcontainer:structure-6-smeltery-metals PREPARINGepoch5, replica9, unloaded.
Native savedchest(-613,65,-23) contains53coal withcorrectidentity/provenance.
Evidence build/r240a-metal6.txt,r240a-shipment-holder.txt,r240-metal6-saved.json.
R240b adds one boundedasyncflushed no-loadfixedcontainerread, no loading/unloadingholders,
interveningwriteepoch+exactlease checks, existingproviderdecode,fingerprint/provenanceproof.
Matchingimage completesexistingprojection; missing/foreign/mismatchneverrelease.
Currentruntime didnotinspectfixedsavedcontainers, so recovery dependedonplayervisit.
Also ActorStorageApproach nowusesregionalestimate forendpointadmission insteadoffullcells.
Separate ExpeditionJourneyProof stillfullplannedBetween roundtrip: nextinspectiftradeblocks.
31earlierR240agates+25bodylifetimetests; R240b17/18tradecases initiallypassed, changedold
endpointdetailassertion focusedPASS; guardrailsPASS;14nativeprojectionPASS inclnegativeproof.
OneinitialnewnativefixtureincorrectlyACTIVEwasfixedtoUNMATERIALIZEDbeforePASS.

## Other unresolved physical cases
SevenStonefield2-17,18,19,21,4,6,9 pendingbodyadoptions UNKNOWN_AFTER_RESTART,
all7breadclaimedformeals. R240acommoncensus reportsSAVED_BODY_ABSENT all7inphysicaldimension.
Noautomaticresurrection. Existingfirstadmissionphysicalhistory; resident2-6 pending
INACTIVEepoch7→LIVEepoch8, residence11, no departure. Need exactcause/recovery.
Courier2-8 IrisWood hasshipment shipment:internal/0ee62939-abad-3f48-972c-9fc3f2c5bf91
AWAITING_LOAD rev1 pendingphysicalstep since627887. Ledger shows savedbodydepartureepoch26,
residence43, emptyhands, sameCOURIERexecutiongeneration41; canonical HOT/receiptpending.
ShipmentPhysicalExecutor returns savedDeparture on absentbody; that explicitly skips
pendingeffects. Need examine commonoperationjournal and typed preimage/aftermath recovery.
No blind cancellation/replay. Savedledger.readonly evidencebuild/r240-body-2-6-8.jsonl
contains encodedNBT perrow; helperbuild/r240-read-nbt.py.

## Latest results / next
R240c exactnativepreimage53coal differedfromtarget51coal: typedReferenceProjectionDeferred
withdrawsPREPARINGprojectiononly, retainscanonicalstockandphysicalpredecessor. Native15PASS,
focusedguardrailsPASS. Sameworldmetal6RELEASEDat1124617, 6-24shipmentgone, caravan5-6OUTBOUND
and28.554570paidtoHearthvale. Courier6-12delivered8coalbakery; baker6-15DEPOT_DELIVERY1129809,
noheatblocker. Still327hungry/359tick1132183; donotclaimfullrecovery.
R240d offlinecopysnapshot1125214 tradeClearwater made55regionalrequests(ESTIMATEDresults)
beforerejectingunfeedablecrew. AddedExpeditionCrewAdmission.canFeedBeforeTravel checksminimum
currentfoodbeforepathqueries. Sameexactstate nowzeroqueriesandWAITING_FOR_AVAILABLE_TRANSPORT_OR_PROVISIONS.
Fullroute/provisioningstillrequired. Verification/deploymentcompleteabove. ChecklivequeueafterD, foodandtrade. Hearthvale
hungry30→23at1136945, resident6-27NOURISHEDandnewjobaftermeal1134559,14breadreservedformeals.
Read-onlyofflineprobe sourcebuild/r240-offline/.../process/R240TripRead.java, stopped.
Nativeallentityregionsscanfor7Stonefieldactors MATCHES0; doNOTrecreatefromabsence.
Iris2-8journalab0c25d7-f9f8-4a97-a6b5-37f43b296474seq5784shipment-transfer-v1 applied/savedempty,
notcancelled/notclosed. ExistingpendingeffectsavedDeparture skipped; needspositivejointnative
preimage/aftermathownerrecovery; cannotcancelmerelybecausejournalempty.

## Tools / commands
JDK21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 builds.
RuntimeJava22 /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java.
RCON strictlysequential: node build/r232-rcon.mjs pale_mirror v3 inspect VIEW ID.
JSONmaystderrREPLY PMV3_DIAG andtimeoutdespitevalidreply; parsebykind.
observatory http://100.100.78.29:8093/api/view (/api/performance), objectlatest.
Deploymentroot scripts preflight,publish,lib/install-hosted-pale-mirror.sh function
install_hosted_pale_mirror(runtime,http://127.0.0.1:8092/hosted/pale_mirror-current.jar,sha,cache).
systemd-run --user --unit=far-frontier-v3-live --collect --working-directory=runtime
runtime/scripts/run-server-java22.sh. freshverify --not-before EPOCH afterDone.
Native slice reference-projection14; body-lifetime25; requireactualPASS+savedshutdown.
Localbuild/r240* evidenceignored. No credentials inoutputs.

## Retained limitations
Historicalincidentdiagnostic:v2:504:6:14:16:frontier:graybox:15:16:frontier:graybox:5
revision2257046instant609746occurrence1 unchanged. EightoldambiguousStonefieldFIELD_PROJECTION
records2081274cells33–40 not repaired;neverreplayuncertain tickets.
R239ae bounded10minuteHOT/COLD test≤80ms passed, notuniversalguarantee.
R240longrun priornative150/ready174ms, R240astartup120ms; recent16ms/debt1.
DetailedR239history docs/server-thread-latency-r239.md. No M3/fullcycleclaimyet.

## Remaining exact limit
Commonnativeledger unattemptedpermission is volatile; recovered PREPARED lacks proof
that mutation never ran. HOTIris2-8confirmedthisgate, notcurrentnavigationfailure.
Do not weaken it using matching counts/absentmarkers. A future repair needs explicit
recoverable execution/effect evidence; currenthistoricalticketcannotbeautomatically
classifiedfromretaineddata. SevenmissingStonefieldbodiesalsohavepositivelyabsentnative
records, notproofdeath orauthoritytorecreate. Stillnoglobalfood/economyrecoveryclaim.
