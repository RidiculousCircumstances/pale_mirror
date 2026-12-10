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


## Bounded correction

Source `8acc77da6` separates renewal of finite local work from unfinished optional
trade enumeration. It uses the existing bounded forecast dispatcher and the same
CP-SAT domestic baseline, with current incoming commitments, active consumptions
and resource requirements. It does not enumerate new journeys or consult
unresolved optional market prices.

An exhausted/expired relevant recipe with unmet current demand and an available
station can request a fresh local calculation. Existing physical work continues.
The proposal passes current-input validation, execution projection and ordinary
resource-owner admission. Only an accepted plan supersedes the old DOMESTIC tail;
its identity is removed and the choice generation advances. An empty, stale or
rejected local proposal leaves the previous plan/search intact. Retries require
changed physical inputs and use the existing review cadence.

Two meaningful checks passed: replenished grain permits additional finite work
while optional market suppliers throw if accessed, including another renewal
following execution projection that omits diagnostic coverage; committed road
food remains reserved and planning does not spend stock. Packaged JAR verification
passed. This is not a claim of regional food balance or completed trade. Frequent
local renewals may discard unfinished optional comparisons; this bounded change
prioritizes executable local work and does not solve trade-search throughput.

Native deployment: source `8acc77da6`, installed SHA256
`e0f62fe226d0f0c9b8e1e7aaddd0b206c777103b92d5bfea2ae94096fe4a478d`,
process `0f946f5f-5112-4286-b029-6644b1b1872a`, same world/DB and330residents.
Bounded probe:195.5s at60TPS,2493767→2504994, restored20TPS; trace closed/errors0.
Westhaven produced54bread across13 distinct recipe output receipts. Its old
bread allowance did not exhaust (63remaining at the later trace end), so this is
regression evidence, not causal proof of accepted local renewal. Ten settlements
launched LOCAL_ALLOWANCE_RENEWAL; none accepted one during the window. Some were
still calculating; ordinary new DOMESTIC choices superseded others. The trigger
also considers nonfood recipes with unmet targets, so launches alone do not prove
that a new bread order was physically feasible.

Read-only source review found no adoption blocker for the original condition:
a ready local result is selected ahead of the tail, uses the same admission,
and only an accepted receipt removes the old identity. Native acceptance of this
specific new path remains unproved. A decisive future sample must simultaneously
have exhausted bread allowance, an unfinished old tail and a physically feasible
new bread order. No additional blind waiting or artificial bread was used.
Evidence: implementation `build/local-renewal-fix-20261210/native-summary.json`,
`renewal-timeline.json`, final town snapshots and Westhaven trace.
