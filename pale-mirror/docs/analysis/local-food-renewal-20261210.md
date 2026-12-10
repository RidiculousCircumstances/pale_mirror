# Local food failure, 2026-12-10

User observes265hungry and asks why local economies fail. Read-only investigation; no code/runtime mutation besides a bounded diagnostic trace. Active game source ca7de40e0, process68a01fc4-6b8e-4051-ab47-02938f507665, same330resident world. Evidence implementation build/local-food-cause-20261210.

At2467073freshcollector4.47sage:261/330hungry. Rolling2443073→2467073 (24000ticks, after latestrestart):1494wheat harvested,196bread baked,238bread eaten. Standard2bread/person/day≈660. Fourtowns(2,7,9,11) baked0. Stocks3192wheat/83bread;72bread in fedHearthvale,9Mossbrook,2carriedIronmeadow. This establishes undersupply and use of old reserves, not a stable average field capacity or a new global delivery failure. If all this day's harvest were baked,498bread is still below660; one rolling crop window alone does not prove inadequate field area/staffing.

## Confirmed local admission starvation
Westhaven11 at2467947:189wheat (180storedfree),18oakplanks free,10oaklogs free; all3BAKINGstationsidle/nooperations. Accepted programme breadremaining0; lastDomestic2435044, nextAudit2435044. DOMESTICCURRENT_SUPPLYfuture captured2434533,33414ticksold,546visits/92queries,stillPREPARATION_TRIAL. New local production is not renewed although input exists.

Causal code:
- FrontierV3OwnedProductionAllocation.advance starts anotherDOMESTIC only when no preparation of that purpose exists. Overdue audit/new resources do not bypass that guard.
- adoptCompleted keeps ongoingpreparation after adopting prefix; only fullfuturecompletion removesit.
- Market.calculateSingle publishes DomesticPrefix with publishFirst (OwnedManufacturing~517), onceperinvocation. Capturedprefixdoesnotrenewafternewharvest.
- resumeCurrent can only admit programme.remaining; it correctly forbids expanding exhausted allowance. Therefore existing continuation cannot issue new bread.

RO adviser independently confirmed this path. This is coupling of local replenishment to completion of optional trade search, not missing stock or a path query in this case. Correct direction: a fresh bounded local-only renewal independent of optionaltrade tail, using currentinput and ordinaryowneradmission; preserve generationfence so old late result cannot duplicate consumed localwork. Do not reset allowance or replay oldprefix as newauthority.

## Distinct remaining cases / scope
Clearwater7:946wheat,0fuel,0bread/rollingday,3idleovens. Existingallocation forecasts22bread/forestry12logs/coal1, but none physicallyissued (chargedOrders0); acceptedcapture2443296stillongoing151queries at2467941. ForestryAdaBaker7-12inDRAINwithretainedtreework since2460034.45smaxtrace ended normally:recoverygateRETAINED_TREE_WORK,ordinaryWindowFREE,toolnotretired/pendingfalse. Code intentionallypausesretainedworkoutsideordinarywindow; currentnightDRAINdoesNOTproveforestrydeadlock. Exact day-work interruption/absence of supply remainsunresolved;don'tclaimexhaustedforest(27logsavailable)orsameWesthavenbudget0.

Redwillow4:254wheat/oakplanks31total,9logsfree.51breadallowanceremains. Two5breadoperationscurrentlyWORK/clockadvancing,inputs/fuelinports,westidle. Only5bread/day: needphasehistory beforeclaimingpermanentlyidleorinsufficientbakercapacity. This is a distinct throughput/startlatency problem, not evidencealltownshaveexhaustedallowance.

Lasttrade fixes enabled55offercomparisons but did not close local renewal/admission. Regional food+trade sustainability remainsunproved. No newtests/build/deployment inthisread-onlyinvestigation. No active trace/JFR/client/HOT/acceleration afterprobe;source/pack unchanged.
