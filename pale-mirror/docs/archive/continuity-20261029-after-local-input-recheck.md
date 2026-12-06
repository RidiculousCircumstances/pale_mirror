# Active continuity — 2026-10-29

## Objective and authority
Main alone implements sustainable scale:100k² world,100 settlements/2–4k residents,
up to5 independent player footprints, ordinary20 canonical ticks/sec without growing
debt, terminal production/meals/trade, HOT↔COLD and recovery. **G OPEN, NOT achieved.**
Goal1793160688 API remains old paused; user explicitly resumed; API cannot resume.
Do not duplicate or mark complete. No subagents/Terra, automatic push or new hive work.
Standing: commit coherent verified work and deploy both disposable test servers.
Latest user explicitly says backward compatibility is unnecessary. Worlds may be
recreated when genuinely needed; current retained worlds serve this comparison.
Source-first concrete contradictions, connected lifecycle fixes, focused meaningful
negative/recovery checks; no speculative bugs, timing-test campaigns or resets hiding
debt. Commentary≤60s. Protocol/performance/release/serverops/execution-semantics/map
already read; reuse retained context. Preserve unrelated governance WIP.

## Repositories and exact live identity
IMPL /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror, git root parent,
branch feat/baker-carry-orders-20260926, HEAD6b55c2ae0 clean.
RELEASE /home/rd/proj/pm-r242-economic-release/pale-mirror, clean detached6b55c2ae0; frozen verified70checks/package.
PACK /home/rd/proj/minecraft HEADf727133 tracked clean; unrelated.f0v-baseline/ retained.
Keep histories/staging separate. No installer active; frozen release may change only
when no build/installer consumes it. No automatic push.
Both servers VERIFIED6b55c2ae0, SHA512:
afac827f5e376868e326ce2ce22aff046014e498013459381815236d661584cf8d20dd3b824b102e3c0ceb53c997086004829f3b01f7647cc60dc46e6ce6e006.
MAIN /home/rd/far-frontier-server, far-frontier-v3-live.service,25565/25575,
world frontier-v3-r281-cold-atomic-20261028,seed126,terrain-r31 (12towns).
SCALE IMPL/build/simulation-throughput/scale-server,far-frontier-r31-scale-audit.service,
loopback25579/25580, world scale-r31-schema313-seed126,seed126,scale-r31
(100towns/3029 genesis residents),8GBmax,analytics/authored disabled.
Java21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2;
runtime22 /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java.
HTTP18092 serves RELEASE/pale-mirror-neoforge/build/libs;
artifact pale_mirror-0.3.0-SNAPSHOT.jar. Resolve actual JVM via service cgroup+exe+cwd,
never wrapper/stalePID. RCON: node build/forestry-native/query-runtime.mjs
<runtime/server.properties> 'pale_mirror v3 inspect ...'. Never print secrets.
Deploy templates build/simulation-throughput/deploy-regional-exact-equality-{scale,main}.py
<exactref>: normal RCONstop→all-dimensions saved+closed ports→systemdstop→pinned
installer→exactref/SHA/profile/world/freshlog/noquarantine verify. Main publishes via
root script;158 indexed pack hashes passed. No format/rules change required reset.

## Current cut and observations
IMPL HEAD6b55c2ae0 with7file market-read/population-notification WIP; RELEASE clean
detachedsame. Frozen73299 COMPLETE56s,70checks/0failures fresh+guardrails/JAR/package.
Both retaineddeploymentsVERIFIED6b55 via deploy-local-input-recheck-{scale,main}/.
Ordinaryobserver89185 ACTIVE observe-local-input-recheck-ordinary.py/log and
local-input-recheck-ordinary/. No builds/profile/client overlap. Noinstalleractive.
Root tracked clean,.f0v-baseline retained. NO automatic push.

NEW WIP(untested): GoodsMarketInterest uses sharedgroupedrows for explicitcommodity/
side,thenoriginalpartyexpiry/mutualknowledge checks instead of full2korderregroup.
MarketOfferBook stores assessedAt/validThrough exact nearestliveexpiry; GoodsOrderMatching
reuses onebook untilactualexpiry/orderrootchange (older timebranchrebuilds). Selected
seller lookup indexes its ownsortedasks,notallworldsellers. Existing expiry/order tests
expanded;new realregisteredparty interest test covers duplicateexpiries,withdrawal,
undatednotifications andoldbranch. PopulationEconomicInputChanges still scannedall
nutritionrows afteroneperson's hunger update,despite shared ImmutableMapChanges; now
useschangedkeys fornutrition/schedules andchangedactorrows underoriginaltombstoneguard.
Existing publication test expanded for a real individualmetabolism hunger threshold,
onlyhome invalidation,codec recovery andconsumption. Wait observercompletionbefore
focused compile. No gainclaim orschema change.

6b55 source: current lookup attribution proves full order-ID checks afteronechange,
per-lot capacity input vector rebuilt on every repeat againstSAMEimmutableinventory,
station ingredients scanning allshipments, field pending equipment scanningallfields
although it has exact typed FIELD_HARVEST activityowner. Shared ImmutableEntryInvariantCheck
checks key/value-only predicates with exactdeltas,fullaudits,mutablecopy/failedreset;
GoodsTradeState applies only toorderIDs,not crosscontractexclusivity. ContainerStockIndex
adds weak successfulwholeinventory check before localvector reconstruction; anychanged
snapshot stillchecks originalexactlot/kind/slot tuple. Shared ShipmentState.receiving
index suppliesexplicitcontainer/kind candidates tointernalincomingANDstationmaterial;
consumers keepdistinctgrant/title/status/port rules;privateinternaldirectoryremoved.
FieldEquipment usesexisting ResourceSiteState.harvestJob(id) withsameworker/pending
checks,no newregistry. Newgenericnegative/delta/branch/fullaudit test;existing real
shipment/packingreclassification/fuel/fieldfence/abort/wear cases in70union.
No schema/business/compatibility changes. No speedgain claim untilmeasurement.

28fcc52ee completed79checks124s+guardrails; frozen27s package with79 FROM-CACHE.
Both retaineddeployments verified deploy-local-commercial-rows-{scale,main}/.
Added shared ImmutableGroupView.rows currentvalueimages; ownvaluechangesinvalidate
old/newgroups evenwithstablemembership,orderchangesclearrows,unknownqueriesretainnone,
nohistorychain. GoodsTradeState.purchases/sales useexactnominalparties; participant
projection no longer allworldcontracts percommodity. Realpartialacceptance/recovery
andinternalhaulreceipt/foreignrow/branch/removal checks expanded. No newstockauthority.

Current JFR capture2871 COMPLETE capture-local-commercial-current.py/log, actualJVM
2187145(STALEafterdeploy;mustreverify).45sJFR zeroDataLoss,completedowner44.780576s
258861→259185=7.235280/s,debt687→1260. Exclusiveowner52.19%,exact32.50%,WAL6.99%,
readyexactwaitingowner5.06%; nestedcanonicalvalidation6.0149s,schedule3.0602s notadditive.
Matched47.846795sCPUadvice37.49/37.30,server21.72,exact14.87,nav14.20/13.98,C2compiler18.85.
Immediatepostrestart attribution,notwarmisolatedgain/regression. Navigation nowmaterial;
do notrepeatoldtiny-nav fraction ascurrent. Files local-commercial-current-ordinary100.jfr,
{report,cpu}.txt,thread-cpu.json. Offline JfrLocalLookupCallers.java22462 COMPLETE output
local-commercial-current-lookup-callers.txt identifiesaboveplusMarketOfferBook construction/
GoodsMarketInterest regrouping. No speculativecachecap increase fromthese alone.

6900b1952 frozen28focusedresults FROM-CACHE+freshpackage23s, bothretaineddeployments
verified. Ordinary83194 COMPLETE16cuts304.296749s253741→256859=10.246577/s,debt508→3476.
Town1hungry1→0,35:3→0,100:2→0;68bread0/hungry1→7. No newterminalharvest orretained
accepted-salesincrement in5towns. Nooverlapbuild/profile/client. Evidence local-field-
valuation-ordinary/. Different evolvingworkloads do notisolate gain/regression. Not20.
Localfieldvaluation exacthome/labour/storescut documented below andsourceplan.

Completed3dce ordinary observer87627:16cuts304.187344551s,245060→249002,
12.959119012ticks/s,debt1014→3156; last5intervals13.464,13.214,12.429,12.379,12.720.
All5sample plans renewed. Foods1:142→137/0hungry,7:300→292/0,35:100→97/1,
68:3→0/3,100:54→50/0. Zero starving in these5only. New terminal COLD harvest
job:site-harvest-35-wheat-field-11 proved by before/after retained history. No new
accepted trade proved in these5returned histories. G stillOPEN,not20.
Evidence local-population-packing-ordinary/,observe-local-population-packing-ordinary.log.

6900 local field valuation: removed whole sites/all actor positions/all market
participants from FieldSupplyCapacity input tuple. Uses explicit home membership,
local lifecycle/cycle, existing potential labour inputs and actual eligible warehouse
positions. Both pending mutation maps remain conservative. Generic GoodsParticipantStorage
positions reuses current owner/filter/role/custody eligibility; fixed/mobile positions
are observed anew, grant no authority. Cached potential workers use complete existing
potentialInputs (resident/migration/schedule/life), not position/activity. Existing field
negative/recovery case adds foreign movement reuse assertion. Existing destruction,
predecessor restoration,codec recovery remain. No schema/business/compatibility change.
Current JFR attributes FieldWorkForecast.travel/valueInstalled via equipment valuation;
this source cut repairs its demonstrably overbroad invalidation. No gain claim yet.

Saved current attribution remains capture-scan-resistant-current.py12412 COMPLETE:
scan-resistant-current-ordinary100.jfr,{report,cpu}.txt,thread-cpu.json,
allocation-callers.txt,owned-validation.txt. OLDactualJVM1785057 mustreverify beforeattach.
45sJFR zeroDataLoss,44.799193s completedowner405ticks=9.040341/s,debt3586→4084.
Exclusive owner52.69%,exact30.40%,WAL8.33%,readyexactwaitingowner6.30%; nestedvalidation
6.48s/scheduleallocation3.35s notadditive. 47.25sCPU nav~0.65each,advice41.15/40.03,
server22.67,C2compiler19.75. Actualalloc advice36.21/37.35GB,server10.17,exact8.67,
nav0.389/0.363. Weighted allocation samples are NOT exactbytes. No overlapping builds.
Do not assume fullywarm JIT merely from304s. Reuse attribution rather than repeat campaign.

Recent delivered cuts (full details in linked archive and source plan):
-add5894f0 exact item claims/one container-slot-image per search;97PASS116s, bothverified.
-0937bd62c same2048/524288/64 regional cache budgets; probation/reuse queues protect
second-use regions from one-use layered scans. Controlled RED/GREEN and late worker/
scopeclear negatives.61PASS39s,bothverified. Ordinary10.5363/s,debt579→3458.
-e9440cc5c local container backing uses only complete local claims and exact packing
budget; foreign stock cannot force all backing checks. Shared empty incoming stock,
checked quantity loops,lazy missing-price error; narrow harvest validator readsets.
106PASS119s,bothverified. Provisional60.86s9.4476/s,notwarm/sustainable.
-3dce2dbef population validator uses exact changed-row union of residents/nutrition/
health; fullaudit stillall,failedpartialclearsimage. Local ContainerStockIndex retains
local lot itemKinds rather than invalidating everycontainer on foreign lotcreation.
52PASS32s,bothverified. Existing malformed/reclassified/overflow recovery negatives.
No newhive business; tiny shared bioform resolver allocation correction only.

Remaining leads, NOT implemented:
-EquipmentProductionPlanning.ready/planned still constructs complete current market
acquisition during worker/fuel readiness. Accepted equipment intentions not designed,
no schema314. Need real material/deficit/current ownership checks and finite production
budgets; do not reuse stale intent to mint unlimitedjobs. Forecast acquisition and
current execution have distinct jobs; do not add permissive fallback.
-ResourceStorageSelection ELIGIBLE512 inputs global actors/container/surface/custody;
notfixed. Local field tuple captures actual returned positions; residual adds querycost.
Do not merely increase cap without workset evidence. ExactItemReadIndex stillregroups
all items on anyedit; shared group rows extension onlyconsidered,notimplemented.
-Farmer COLD travel remains one edge per coldProgress in ResourceSiteHarvestPlanning;
no HarvestLeg in common timed ActorMovement. Migrating would touch UAE/HOT/custody/
interrupt/recovery; no private second route. Warm navCPU tiny,notmain bottleneck.
-ScheduledActionQueue alreadyoverlay/lazysnapshot/mutableindices; no new queue rewrite.
-ImmutableResultView uses multi-key BoundedValueMemo,not singleimage; no false thrashfix.
Next: finish frozen6900checks, deploy BOTH exact JAR/retained worlds, ordinary observation;
then follow measured remaining economics/owner cost. No reset hiding debt or generic
state-identity holds; time,expiry,external facts and exact admission remain mandatory.

## Completed connected cuts this turn
- fad251d59: economic REVIEW publishes forecast/prices/current quotes without caravan
routing/admission; existing OPPORTUNITY owns actual matching. Market-only proof uses
private non-market basis identity, independent of old dirty flags; any non-market
change/hydration breaks it. Same3 canonical fields/codec. Connected pending-route
publication/recovery and current title/payment tests. Frozen102PASS103s.
-4ee404bff: reserve advisory readiness even with a pending exact predecessor;
controlled exact-chain regression RED/GREEN, no early advice/state publication.
The remaining live stall was NOT solved by this alone. Frozen119PASS94s.
-abe7b2f84: bounded operator-only advisory queue diagnostic:inFlight/ready,capacity,
host availability,reserved exact action/readiness andFIFO waiter. No poll/start or
canonical mutation. Frozen45PASS45s, both retained worlds deployed for diagnosis.
-9ca38deb8: common first service EXIT clock checkpoint. Confirmed depot incumbent
resident35-27 already travelling depot→forge but stored body stayed at depot until
full journey arrival. Validate full owner route receipt, time prefix through first
exit of any operational footprint occupied at departure, checkpoint real body,
wake released point, continue same goal/cargo/UAE. No per-cell history or family
phase dispatch. Removed private ServiceExit slicing. Connected loaded worker
negative/recovery/unchanged cargo/terminal station fixture. Also capped transport
quantity loop at goods-funded max (keeps all unique lower breakpoints), shared
quote-invariant mode/forecast/people contexts. Frozen78PASS140s.
-bc844af0e: exact second queue stall caught live:advice2875 frozen,inFlight/ready0,
capacity169,hostAvailabletrue,reservation settlement62 CALCULATION,due173504 while
clock181286→182420. Reservation survived losing host capacity before its planning
turn. Consume ticket when selected planning actually begins, regardless of whether
host can start. No new queue/poll/state mutation. Controlled race RED17s/GREEN37
checks24s. Frozen41frontier+31NeoForge=72PASS41s. Initial final command accidentally
left frontier unfiltered; identified/cancelled exact task-owned Gradle invocation;
correct command interleaves each :test with its own --tests. No full-suite claim.
-219ea842b: local hauling uses existing owner/role storage index and exact custody
account index. Storage owner directory now uses shared ImmutableGroupView deltas,
resolves current role/filter rows, preserves producer order/independent branches.
Fixed-container bounds check reuses exact surfaces/bounds evidence; changed inputs
and full audit still fail. Frozen48PASS31s; not deployed separately.
-67582c0dc CURRENT LIVE: ImmutableRegionalValue extracts existing RegionalBlockMap
exact weak symmetric proven-pair algorithm for blocks/support columns too. Hash
collision alone never equality; nominal types preserved; no strong old-fact chain.
ImmutableRegionMap retains one exact volatile immutable last-read page tuple to
avoid per-local-read page-key construction; no geometry/permission result cache.
Updated existing collision/changed-support-height/independent snapshot assertions.
Frozen83PASS50s,guardrails/JAR/package. Both retained worlds verified.

## Measured results — G still OPEN
Before this turn06be ordinary608.37s=11.1264/s,debt1011→6409; late half11.958/s.
fad ordinary304s15.9463/s,debt870→2103; afterwarm45s14.034/s. Advice froze590;
zeroADVICE lifecycle while4536EXACT completions advanced. 4ee ordinary304s15.524/s,
debt866→2228; later advice froze750. None establishes sustainable20.
bc844 ordinary16cuts304.3s ticks186532→189163=8.646045/s,debt969→4424.
Advice131→3572,accepted75→2579; reservations keep moving; all5 sampled plans renew
and are fresh at end (town1/7/35/68/100 revisions97/110/105/97/113).
Food:town1 96→94,hungry0;7 128→148,hungry0;35 0→0,hungry3/starving7;
68 0→0,hungry17;100 3→1,hungry0. Existing retained accepted-trade counts unchanged;
no NEW terminal trade proven by that window. Initial commentary overstated new
acceptance; immediately corrected. Town35 already bread3/activeMeals3 before bc;
do not attribute original first recovery to departure cut. At192430 later town35
bread6/usable3; resident35-15 has a retained MOVE meal arriving194593, not an overdue
step. Its old bread job completed; now owns equipment work453. No assumed new bug.
Afterwarm bc trace44.802973s245ticks=5.468387/s,debt4665→5315,zeroDataLoss:
exclusive owner50.06%,exact36.03%,WAL7.65%; advice275completed187accepted88rejected.
Actual concurrent workers and nested stage durations are not additive wall gates.
Top exact waits objective/hauling reviews. CPU/alloc source leads: repeated crew
population/nutrition scans, equipment acquisition/market valuation, deep block and
column equality, full table copies and validators. Do not weaken feasibility/input
fences or add accepted equipment portfolio from speculation. Geometry fixes above
address measured equality/allocation paths; no live speedup claim yet.
67582 provisional4cuts60.85s=8.528551/s,debt2485→3183,advice1312→2000. Not a warm or
sustained capacity acceptance; no causal speed comparison across changing work.
Evidence build/simulation-throughput/service-departure-ordinary/,service-departure-
current-ordinary100-{report,cpu}.txt,service-departure-current-thread-cpu.json,
service-departure-current-lookup-callers.txt,regional-provisional/. All windows
complete; no overlapping candidate build/profile/client in ordinary measurements.

## Remaining acceptance / limits
Need sustainable ordinary20 with no growing debt plus terminal work/food/trade,
accelerated/intervention checks,HOT↔COLD/restart/five footprints. No full-suite,
feature-complete,M3,co-op or sustainable20 claim. No native client active; pilot pack
stale3e99 must pin actual currentJAR before native. DISPLAY:0 unavailable; task-private
Xvfb is not human visual acceptance; oneclient≠fiveplayers. Older d9f navigation-
restart READY/zero-work and6 native failures remain unclassified/unwaived. Physical
operation55 native evidence from700 reused only for unchanged dependencies.
Do not repeat rejected shortcuts: generic hold memo by world identity ignores time/
external facts; unknown terrain is not known; fake custody/arrival/reservation is not
progress. No schema314/accepted equipment portfolio implemented. Actor personal
inventory excludes work cargo. Current peer/owner hard inputs and eligibility remain.

History and detailed receipts: docs/frontier-v3-simulation-throughput-and-graybox-plan.md
in IMPL; governance docs/archive/continuity-20261029-before-sparse-commercial-tables.md
and its linked prior archives. Archive is history, not alternative execution authority.
