# Archived continuity before R157 economy repair (2026-10-15)

Updated 2026-10-15. Main alone; Terra stopped; NO SUBAGENTS.
User requested commit/deploy; completed2026-10-15~09:00(+05), R156.
Source commit6a299664f7e3a05e163a59091a6873df07e17c77; NOT pushed.
Implementation and detached release checkouts clean. Pack tracked clean;
unrelated.f0v-baseline and historical governance WIP preserved, not committed.
Clean detached release built/package verified PASS6s; focused test evidence
below reused, no new full-suite or graphical acceptance claim. Pack validation
and deployment preflight PASS. Hosted PM updated; Visuals unchanged.
Runtime same world frontier-v3-market-r154-20261014, schema287 unchanged.
New invocation1b8634873fc44db788c3d684454eaad9, wrapper3888804/JVM3888866;
start08:58:36, dedicated ready08:58:46, v3 runtime started08:58:48(+05).
Installed/hosted SHA512=e4e4dc989bc2e0136eed9113311f440ba08da8733b7dea8aabf2e395f868aa7cb3b918b92aeaa1899def08e65e9d73a25b8ada8eda0588bd2627fba09facc954.
Old JAR archived by shared pack installer; no world reset or inventory mutation.
Deploy verifier PASS(port25565, current checksum, fresh startup,no quarantine).
Live summary at738021 green/requiredConflicts0/inventoryConflicts0,424residents.
Redwillow live supplyPlan now recoveryProduction119bread and critical coal
deadline0/PRODUCTION_FUEL; affordable bread BUY published at budget cap.
No claim shortages resolved: real supply/delivery/production still must occur.
Early COLD host sample recent64mean17.1ms/max64.4ms; startupmax1.28s,
navigation queues present, not performance acceptance. Evidence ignored
build/r156-release-build.log,r156-live-deploy.jsonl,r156-deploy-epoch.txt.
Predeploy 'list' query timed out only because geometry-rcon.mjs accepts PMV3_DIAG
JSON responses, not vanilla text; it is not evidence server was unresponsive.
No client/fast-forward started. Remaining: observe actual recovery in same world.

Prior implementation handoff (superseded by deployment above):
User authorized systemic supply fix; scoped implementation and local verification
finished2026-10-15~08:07(+05), NOT committed/pushed/deployed. Source WIP19files
in ledger-named pm-f06r3 checkout atop01c4f76d. Server remains R155b unchanged.
SupplyPlanner separates timely production from recoveryProduction: missed
deadline keeps emergency purchase advice AND late recovery dependencies.
Closed SupplyCapacityPort now also declares admitted work dependencies;
BakerySupplyObligations owns pre-load fuel needs independently of new capacity.
Shared ProductionStationEnergy.suppliedHeat counts stored/committed supply,
subtracts retained work before new heat promises; actual start still requires
burned heat. Existing station hauling consumes same forecast. Typed station/
production resume waits are shared by admission and process diagnostics.
Purchase quotes preserve requested volume and cap unit limit by budget; actual
ask and existing financial reservation owner cap binding partial allocations.
No minted cash/free goods/new counterparties or changed physical authority.
Derived-only advice/diagnostics, no durable schema or migration added.
Verification: build/r156-supply-focused.log PASS24s; integration.log49Frontier
checks had2fixture failures (mixed manifest assumed funds sufficient but100
budget bought only urgent bread under actual-price sizing). Corrected only
those2fixtures with finite inter-treasury funding; no relaxed cargo assertions.
Their rerun + affected supply/policy/station tests,37NeoForge diagnostic checks,
guardrails/debt and packaged-JAR verify PASS30s inr156-supply-final.log.
Actual cheap-price partial purchase5@1 with budget5/ceiling10 reserves exactly5,
settles once and leaves0funds; existing walking/animal kernel closure and
recovery cases passed initial integration run (not rerun for fixture funding).
Final connected BakerySupplyRecoveryTest uses actual market rules/GoodsParticipantView
and confirms critical coal dependency; PASS10s with7ArchUnit checks in
r156-supply-composition.log. No client/native/world recovery acceptance claimed.
Updated canonical supply-planning doc and architecture amendment. Pack tracked
clean/unrelated.f0v-baseline preserved; governance historical WIP preserved.
Remaining: deploy only when requested, observe real coal supply/production and
starvation recovery; limited counterparties, real poverty and global mining
throughput are not automatically solved by these fixes. No task processes left.
Read-only supply diagnosis07:06–07:19(+05), same R155b/world, no code/world/
deployment changes. Source clean; pack tracked clean/unrelated.f0v-baseline.
Confirmed source path: SupplyPlanner.Stock.deadline becomes0 at0bread;
feasibleBatches requires completion<=deadline, excludes every positive-latency
recipe, and expand emits input/fuel dependencies only for selected production.
Live4/8/9/11 accordingly buy8coal without production-fuel urgency while bread
deadline0. This is missing overdue recovery planning, not proof navigation broke.
BakeryStockSupply.pending counts active job output regardless fuel readiness;
SettlementSupplyPlanning subtracts promised bread but receives no active-job
fuel obligation. Southgate target140/purchase119 retains21bread promise although
stationheat0/coal0. ProductionServiceAccess.mayResumeWork delegates STATION_LOAD
to canStart(storedHeat>=required), explaining resource-gated resume; jobs4/9/11
also unchanged during WORK at608822, so not solely nighttime. Diagnostic
coldBlockerNONE/ROUTE_NOT_CALCULATED omits this earlier execution/resource gate;
do not label it a proven route deadlock or propose bypassing fuel checks.
At613557 Southgate knows onlyIronmeadow, both0bread/0coal, no contracts;
Ironmeadow balance7518802raw vs bread bid8339566raw yields zero BUY quantity via
GoodsParticipantPolicies money/bid (NO_FUNDS). This can suppress affordable
lower-price offers generally; no currently executable cheaper bread sale proved.
Known-peer restriction and noncrossing prices constrain recovery; not an engine
halt. ProcurementSelection already supports earliest recovery after missed
deadline, unlike SupplyPlanner. Quotes preserve age across repricing; no reset
bug established. Exact coal extraction/supply throughput and all route-tail
causes remain outside this diagnosis, not claimed resolved. Evidence source
build/r155b-supply-analysis-{current,followup}.jsonl; source anchors SupplyPlanner,
BakeryStockSupply,SettlementSupplyPlanning,ProductionServiceAccess,
GoodsParticipantPolicies/GoodsTripPlanning/GoodsOrderMatching. Next proposed work:
separate deadline feasibility from recovery plans; convey pending production's
unmet dependencies; preserve budget with affordable offer selection; expose
actual resource/execution wait. No implementation authority inferred from review.
Read-only server health check06:59–07:03(+05), R155b same invocation/world:
no restart/client/fast-forward/source changes. Summarygreen/conflicts0,416residents.
All COLD during samples (0managed HOTactors):52s window20.005hostTPS/19.986simTPS,
recent64mean5.68–7.39ms/max20.6–21.4ms; JVM4.8GiBRSS,no fullGC,totalGC6.05s/7h.
Host~96%idle,44GiBavailable,no active swapping. Navigation initiallyempty, later
8active/17deferred/oldest1197planning turns; throughput healthy but far-route
latency remains. Not loaded HOT/chunk-sending acceptance.
Economy has real shortages: Redwillow35,Ironmeadow40,Southgate35,Westhaven34
hungry/starving (140 STARVING+4 HUNGRY total). Each has0bread/0coal,
wheat167/134/129/128; stationheat0,fuelReadyfalse,operationnull,revision1,
UNMATERIALIZED. Supply plans buy8coal as STOCK_REPLENISHMENT/no deadline while
bread deadline0. Jobs4/9/11 remain STATION_LOAD at same body over inspection,
coldBlockerNONE,ROUTE_NOT_CALCULATED; FREE schedule currently. Exact cause of
failure to supply/start production not yet fully traced; do not attribute all
non-motion to fuel or declare permanent route deadlock. Southgate knows only
Ironmeadow trading endpoint; no active contracts in four shortage settlements.
Three caravan groups moved61–71blocks/1066simticks; another LOADING transitioned
to CARRYING/OUTBOUND (no permanent loading hang established). Retained sales
include bread,wheat,coal,cobblestone,not necessarily new trades in short window.
Six observed farm jobs advanced5–6cells; Northwatch52initiallyAWAITING_HOT_OUTPUT
later retired workerassignment, so initial snapshot alone was not a stuck proof.
Hearthvale feeding continues:6-8HUNGRY MOVE->NOURISHED/NONE, food51->46, later
2active meals/2hungry/0starving. No demonstrated recurrence of prior4stuck actors.
Evidence ignored build/r155b-health-20261015-{first,economy1,economy2,progress1,
progress2,residents1,waits,final,production2}.jsonl. Priority next diagnosis:
production/supply chain in four starvation settlements; residual far-route latency.
Geometry-preparation1–5 implementation, commit and deployment COMPLETE;
user also reported Hearthvale5hungry with food. Source changes implemented in
pm-f06r3-facility-lane-recovery/pale-mirror, committed a7e1339a and deployed R155
23:57(+05), same R154 world/schema287. Follow-up01c4f76d verified/deployed00:04
2026-10-15(+05), same world. Main source and detached release CLEAN; no push.
Regional immutable block/support snapshots, independent producer contributions,
bounded permission overlays, cheap exact regional tokens and service-local
cache dependencies replace whole-obstacle copying/comparison. Extraction caches
each deposit projection. Captured ground epochs survive derived task views.
Known producer snapshot projection and regional-directory iteration remain;
do not claim all updates are O(1) or20–30x total capacity.
Evidence build/r155-release-check.log: guardrails/package PASS; Frontier85tests,
NeoForge6tests, native local-navigation36tests all PASS40s. Old nine baseline
failures remain open; no full matrix rerun. Equal-input Java21 probe median
27.322->1.243ms (~22x component-only), p95 31.075->2.148ms, samechecksum121950;
build/GeometryPreparationProbe.java,r155-geometry-{baseline,candidate-final}.log.
Hearthvale retained4 hungry6-15,6-24,6-born-2,6-born-3: PREPARED/BLOCKED,
bread48/claimed4. ActorBodyController.reconstructionContact unconditionally
replaced exact support64 with natural63 below a known road/floor. All4coordinates
confirmed have BOTH levels63/64 with pose65 in unchanged baseline geometry.
Fixed common reconstruction to preserve known exact contact; physical checks
remain. Existing carrier-composition test extended, PASS. R155 live ordinary
PMTestPilot visit admitted all4 bodies HOT;6-15 ate, other3 waited for navigation.
Exact second defect: synchronizeScope removed/reinserted deferred requests at
queue tail across scopes. Recurring geometry refresh could starve older waiters.
New deterministic worker test FAILED baseline10s, passes with FIFO-preserving
rebase and deferred admission before new requests/after invalidation. Existing
worker/regional/wake/incremental/hierarchical checks+guardrails/package PASS14s,
build/r155-admission-{reproduction,fix}.log,49tests passed. Committed01c4f76d;
ordinary live nutrition recheck: ALL4 previous stuck IDs NOURISHED/mealNONE,
last6-born-3 ate99680; at99727 settlement25nourished/2hungry/0starving,29bread,
2active meals. No claim all residents always fed or all backlog eliminated.
Evidence build/r155b-{first-live,hot-followup}.log. No food/settlement priority.
Native exploratory client privateXvfb158/20FPS and client stopped; no visual
acceptance claimed. R155 HOT28actors recent64turn means11.06/9.26ms,max43.9/46.1ms;
vs R15419–23.5ms, but world state/time differ so not controlled TPS benchmark.
Navigation105–128deferred/oldest647–950turns persisted; FIFO fix targets this
confirmed starvation, not a guarantee that all route workload disappears.
Evidence build/r155-{after-live,hot-actors,hot-followup}.log; detached build/
r155-hearthvale-probe.{json,log}. No new quarantine. R155 install/start verifier
PASS; old invocation21692b31c99c4786b5fb07ab7bb47a0a.
R155b clean detached01c4f76d build/package/guardrails PASS11s; preflight/install/
fresh-start verifier PASS (build/r155b-{preflight,install-server,deploy-verify}.log).
Current invocation55e2a9e5052b429db5493e46ec7d459f, wrapper2971799,Java22,
same frontier-v3-market-r154-20261014. Installed/published SHA512
60a6a4ce82cf94446cd3d8ad9071d7875d6856c6d7a43ce5ebab34cc1307caac78f1e2a42fa118ecd05de1df49389c586f17d6f71c08da2f7a41a08a724ab2d0.
Visuals unchanged. Pack tracked CLEAN/unrelated.f0v-baseline preserved; canonical
governance retains historical WIP and this task's scoped architecture/performance
documentation, not swept into source commit. Final live sample still8active,
101deferred/oldest907turns (long searches), host recent64 mean21.36ms/max88.6ms;
prior same-build window14.65ms/max25.8ms. Not total-world22x acceleration.
R155b exploratory full-pack probe completed11actions00:05:21; exact4residents
rechecked100537 allNOURISHED/mealNONE, summarygreen/requiredConflicts0.
Final settlement read:26nourished/1hungry/0starving,1active meal,27bread,
build/r155b-final-settlement.log. The remaining meal is not declared terminal.
Client2972891/privateXvfb2971811 stopped after probe; server remains ACTIVE.
No formal HUMAN_CANDIDATE or all-feature acceptance claim. Next work is by user
direction; residual global navigation demand/tails remain visible, not hidden.
Queue status source-checked: ScheduledActionQueue delegates execution readiness
to ScheduleExecutionIndex; InMemoryFrontierEngine selects firstReady and uses
separate classification/execution admission budgets. FUTURE/CHECKING/WAITING/READY
separation is wired, canonical pending registry and sequential WAL remain shared.
This does not establish complete independent budgeting of all presentation,
physical-recovery and simulation pipelines or eliminate navigation backlogs.
R154 trade inspection23:01–23:02 (+05), read-only/no source changes:12participant
diagnostics, summary green/requiredConflicts0. Three active provisioned walking
caravans; all three COLD projected bodies advance14blocks in12s in two captures
(resident:1-12,1-24,10-30). Seller delivery6->5 coal8 fulfilled/accepted, balances
115200000/84800000 raw; buyer collection10<-1 coal3 paid/accepted at pickup and
still returning with owned cargo. Two seller1->10 missions carry coal3and2.
Retained market history contains coal only in this cut; no confirmed bread/stone
sale. Not full caravan lifecycle/HOT visual acceptance. Evidence source build/
r154-trade-check-20261014.log and r154-caravan-motion-check-20261014.log.
R154 performance inspection22:58–22:59 (+05), read-only; no fixes/restart/client.
NeoForge reports20TPS/2.112ms overall, but PM-inclusive recent64host turns average
19.0/23.5/21.1ms, maxima194/340/135ms. Two10s windows:19.36/20.59host ticks/s,
17.19/16.81canonical ticks/s (no fast-forward). Navigation8active,24->128->114
deferred; completed14976->15185, oldest403->746planning turns. Not total deadlock,
but significant calculation waits remain.27HOTmanaged actors, no new quarantine,
ready execution lag0. Host90–95%idle,45GiBavailable/no active swap,296Gdiskfree;
no fullGC.20sJFR shows substantial main-thread geometry preparation, set hashing/
copying, KnownPedestrianGeometryScopes.revision/changedBlocks and route-knowledge
construction; navigation worker CPU is small in this sample. Do not equate native
TPS's narrower timer with complete PM host cost. Evidence source build/
r154-performance-check-20261014.log and r154-performance-20261014{.jfr,-samples.json}.
Cause of every tail/wait is not yet established; geometry preparation is a
confirmed candidate for the next scoped optimization, not an implemented fix.

R154 DEPLOYED 2026-10-14 at22:30–22:31 (+05), user requested commit/deploy.
Source bc32ca82307652b8b501061db10899f01200b1d5, main implementation checkout
CLEAN; no push. Clean detached build/guardrails/packaged-JAR PASS11s in
/home/rd/proj/pm-release-runtime-costs.S2znkt/source/pale-mirror,
build/r154-clean-release-package.log. Pack validate PASS; tracked pack clean,
unrelated .f0v-baseline preserved. Canonical governance retains prior WIP.
Installed/published/downloaded SHA512:
97aa831ca6e64a295751c4b930c7b89a7782486a554fda898990e25bbe74e344f744bf4fb52b975334de937f7dd193a422e230cc95d130ce5af1479d0d414ee0.
Installer and preflight/post-start verifier PASS, source build/r154-{install-server,
preflight,deploy-verify}.log. Fresh selected disposable world
/home/rd/far-frontier-server/frontier-v3-market-r154-20261014, seed20260918065,
schema287/rules frontier-v3-quarry-graybox-r13. R153 world retained, not deleted.
far-frontier-v3-live.service invocation a140b72825bb4dc3a0f3d3f9f0b9aab9,
wrapper2796852/JVM2796876, Java22, game25565/RCON25575. Ready22:30:58,
Frontier runtime started22:31:00; no new quarantine. Read-only RCON status
revision1262/tick961,366residents/12sites, ACTIVE/statusok. First performance
cut tick962:101completed navigation searches/no queued requests, ready lag0,
recent64host ticks max3.10ms (no players/HOT bodies; not loaded-world TPS gain).
build/r154-runtime-status.log. Visuals unchanged. Hosted artifact updated;
client updater installs the matching JAR. No task-owned client started; no
HUMAN_CANDIDATE/full graphical acceptance claimed.

NAVIGATION SCALING GOAL: implementation1–5 and scoped verification complete;
main alone, no subagents. Committed/deployed as R154 above. Full
integration is NOT wholly green: nine unchanged baseline failures are recorded
below and in docs/performance-operations.md. No live TPS/product acceptance or
20–30x population capacity claim. Source comparison baseline5d0f5dfb.
User accepted recording navigation scaling directions 1–5 in
docs/performance-operations.md#navigation-scaling-accepted-directions-15-2026-10-14:
shared geometry/local invalidation; multilevel routing/lazy refinement; shared
corridors/common-goal searches; segment/event COLD travel; bounded immutable
off-thread calculations with server-owned acceptance. Delivery order1+3,2,4+5.
Implementation after5d0f5dfb, deployed as R154. Explicit geometryScope separates
shared compatible regional facts from exact task/query permission identity;
profiles and all local passage/overlay tokens remain binding. Bounded shared
corridors connect nearby exact endpoints and erase geometric join loops through
the shared incremental path compositor. Peer searches can adopt a new trunk.
Compact portal itineraries are retained independently of cell-level output;
typed detail horizon and SEGMENT_READY distinguish a bounded leg from FOUND.
Shared movement requests bounded detail for shipment/group travel, preserving
formation hints and all existing custody/access/goal receipt checks. Full-route
consumers retain their complete contract. Upper-level A* joins intersecting
proven trunks using component nodes and sixteen-region macro edges; unknown or
invalidated hints fall back to ordinary regional search, not NO_PATH. Two bounded
adapter workers build/search immutable geometry; server publishes slices in
submission order after dependency checks. Independent regional builders no longer
share a long global lock. Chunk candidate index covers entire retained COLD
movement/meal segments, then existing exact as-of projection filters demand.
Worker/invalidation/spatial tests pass. Adapter restart now reaches actual
OUTBOUND/TRAVELLING with supplies loaded: build/nav-scaling-recovery-worker-boundary.log
PASS9s. Fixed reachable assembly deadlock: provisioned escorts must clear/assemble
while cargo remains unloaded, independently of far-journey forecast readiness.
Harness fixes: reopen closed file store; supply operational budget explicitly;
wait for actual worker publication before unpaced simulation clock advance.
An apparent bakery freeze was disproved by retained position history: continuous
40-cell approach, followed by far-route calculation. No service/bakery production
logic changed for that hypothesis. Removed temporary verbose diagnostic history.
24,000-block segmented navigation and crossing-trunk reuse PASS10s:
build/nav-scaling-long-distance-check.log. No raised physical limits.
Whole-trip provisioning now retains a compact exact run-length proof (65534
edges) with independent codec/schema287; timed movement remains4096surfaces.
Full forecast is still required for actual round-trip food admission. Fresh
disposable world required on delivery; no old-format decoder added.
Integrated focused run111tests:109PASS/2failures (3m40s). Wake test decorator
was dropping the new detail extent; forwarding it fixes exact wait identity.
Retirement assertion found a legitimate RESIDENT_MEAL claim after return, not
orphan cargo; now permits only the exact current meal, never cargo/orphan claims.
No production inventory behavior changed for this assertion. Macro hint queue
has an explicit cap; exhausted hints fall back to regional search, not NO_PATH.
Full guardrails/check finished16m15s; local-navigation36/36 PASS. Core native
369tests:367PASS/2failures, both test preconditions corrected: following peer
needs an actual unfinished native route (velocity alone may be a collision
impulse); fall/disconnect assertion must count continuous absence of96-block
admission demand, not only64-block drain safety demand from neighbouring tests.
Affected ambient-physics10/10 and build/packagedJar PASS38s
build/nav-scaling-ambient-correction.log. No production traffic/drain rule changed.
NeoForge734tests:732PASS/1skipped/1failure: CalendarRuntimeTest reused its closed
store after shutdown; fixed to reopen, focused3/3 PASS. BuyerCollection
fixture assumed an empty chest still retained a resource account; now creates
its ordinary provisions account when the last stock's account has retired.
Focused buyer/catalog/architecture33/33 PASS; combined correction run1m51s,
build/nav-scaling-fixture-correction.log. Full Frontier suite1532/1543 PASS:
two failures were the corrected buyer fixture/catalog; the other nine reproduce
identically on clean5d0f5dfb (80tests/9fails49s,
/tmp/pm-navigation-baseline-affected.log). PopulationMigrationProcessTest3,
ResourceSiteColdHarvestReceiptTest1, ResourceSiteHarvestProcessTest1,
RouteConstructionTaskProcessTest1, RouteMaintenanceProcessTest2,
FrontierProcessSceneSdkTest1. Not navigation regressions; underlying production
versus fixture causes remain unclassified, not waived/fixed. Separate baseline
repair is needed before a wholly green release claim. Final guardrails PASS12s,
build/nav-scaling-final-guardrails.log; source/governance diff-check clean.
Expensive test stacks were ServiceDestinationClaims/ResidentMealOpportunity
through repeated held checks, not navigation; no unrelated optimization added.
Do not repeat whole passing families for these method corrections.
Same-input pressure probe300simultaneous requests drains on both versions:
R15335295597work/2147turns vs2749254work/251turns; peaks7active/128deferred
both. Warm100queries11104889->122648work; local change100queries11341835->
2208574work, only256geometrysamples reread on both. Paths validated, peakqueue
bounded. build/NavigationPressureProbe.java and nav-scaling-pressure-{baseline,
current}.log are ignored evidence. Wall times are shared-host measurements,
not server TPS. Current full source is committed/deployed as R154 above.
Focused navigation/layered/invalidation/incremental/ActorMovementProcess checks
PASS17s build/nav-scaling-incremental-check.log (includes6000-block segmented
journey and far obstruction invalidation). Earlier39 checks PASS9s. No native
or throughput claim. Disposable same-input30-query960-block probe against the
unchanged R153 detached jar: work3920895->438772 (~8.94x reduction), geometry
reads31232both, edges29232->29328 (+0.33%) after loop erasure. Latest candidate
build/nav-scaling-reuse-current.log. Logs/probe are ignored
build/nav-scaling-reuse-{baseline,candidate}.log and NavigationReuseProbe.java.
Timing trends include JIT warmup, so do not claim measured4.85x server speedup.
No measured20–30x capacity claim. Subsequent authorized R154 delivery is above.
PREVIOUS GOAL (cleared, not declared complete): structural scheduler adoption. Implement ready-set
admission per docs/performance-operations.md#ready-set-scheduler-adoption-october14:
canonical registry separate from FUTURE/CHECKING/WAITING/READY derived index;
fair checking, reserved execution validation, addressed waits/audits, no global
commit-head or consumption scan; exact generations, domain guards, WAL/recovery
remain. Main implements alone, then verified deploy/live progression. Source
now5d0f5dfbd048e3f2940dd832db7b983e33cae980/tree0f31dbf9a2d9418b17d5363bc056d0c3908657c9,
committed/CLEAN/not pushed. R151 normally saved/stopped/all dimensions for
delivery. Detached r153-clean-release-package.log building at that exact commit.
Saved R150 counterexample: original0tx, partial R15111tx, structural R152143tx
over the same6 advances (616073->616216), ACTIVE. Isolated calculation/recovery,
not native acceptance. Final affected checks/guardrails/JAR/package PASS4m34s
build/r152-final-affected-verification.log. Removed dead head-ack API and moved
the changed performance-pressure test into its own test class (old file hit1001
lines; guardrail preserved). Final API/diagnostic/package check had stale-input
failure during a concurrent test-source edit; corrected frozen input then the
single diagnostic check PASS7s build/r152-pressure-diagnostic-final.log. Do not
repeat unaffected family runs. R152 was installed/started, but failed at237146:
READY progression filled4096 retained transactions before the200-tick save.
Quarantine reporting bypassed the cap and appended a4097th transaction, leaving
this disposable world's recovery tail outside its declared bound. Server saved
all dimensions/stopped, client launched after failed verification was stopped
and no task-owned client/display remains. Not a successful deployment.
Current follow-up repairs host capacity-aware pre-turn checkpointing (including
full recovered tails and budgets larger than retention), command headroom and
the common commit cap for diagnostic producers. Focused live/recovery/failing-
snapshot checks plus guardrails/JAR/package PASS18s build/r153-capacity-aware-
runtime.log. Do not relax replay bounds or introduce oldworld salvage heuristics;
keep original failure evidence; fresh same-seed disposable world installed under
standing user authority. R153 preflight/publish/install/post-start verifier PASS,
start1791990000/invocation7b8ff4a024164b279ec7037a57852738/wrapper2501089.
Runtime worldfrontier-v3-market-r153-20261014, unchanged seed/schema286/rulesR13.
Installed/hosted SHA512a3bc8e2af0fe11ec58bb0337df44e1b099da0ba1e02e3bfff55752e266cdff6416871597b09c1a29d7ff93ab8f27196a9c0bae54873a6c9010d6b65b5dc559e6.
Detached guardrails/JAR/package PASS11s r153-clean-release-package.log.
Live HOT initial revision910->3589, queue ready0/lag0/planner drained, no conflict.
Exploratory client first declaration FAILED visit at120s: targety68 but the player
naturally fell to64; chunk was received/compiled. Harness position error, not
server non-progress; runner/client/display finished. Fixed ignored declaration
to actual feet64, not production code or timeout. Operator relative request1
24000ticks queued3945->27945 to activate actual food/work, not wait20minutes for
first hunger. At24807/rev40549 still ACTIVE/ready0/lag0, conflicts0; target
processing underway. Actual field work active,3farmers,9meals admitted/9bread
reserved. Planning pressure265waiters/8active/128deferred and151ready-deferred
remains visible: distinct bounded geometry workload, not global schedule freeze.
After completion, one corrected HOT exploratory visit and saved restart will
check actual progress; do not claim M3/native causal acceptance from this probe.
Relative request1 COMPLETED27945, live later28868/rev61026 ACTIVE/ready0/lag0,
food190 (previous192),24active meals/25hungry; no false feeding completion claim.
Heavy separate route calculation persists194waiters/8active/127deferred,
oldest1524planning turns; READY scheduler work progresses nevertheless.
Corrected native exploratory result pathr153-hot-ready-scheduler-verified-result
and logr153-hot-ready-scheduler-verified.log, private Xvfb158/FPS20, no DISPLAY0.
R151 froze again at623580 while time reached234873: a cache was not structural
closure. New ScheduleExecutionIndex implements fair checking, separate READY
selection/validation and bounded addressed/unaddressed waits; global head checks
removed from live execution and exact consumption. Live/replay share exact
subject/time validation, no readiness authority is persisted. Awake/audited
tasks retain a not-before admission instant; transaction publication time is
monotone even if an older task becomes READY inside the current turn.
67 Frontier +NeoForge diagnostic focused checks/guardrails/JAR/package PASS13s
before final subject/replay guard and diagnostic refinements. Final affected run
completed successfully build/r152-final-affected-verification.log.
83 active-family checks:81PASS,2previously recorded failures (obstructed field
preparation and UnitGroupTransport personal-claims retirement assertion), not
waived or relabelled as green. Expensive5m48s run traced to GrayboxQuarryPlan's
repeated SetN coordinate-column construction, not scheduler waiting. Hoisted one
ephemeral hashed occupied-column index without changing geometry/selection.
The attempted TERM found worker already finished; no process was actually killed.
Source/governance architecture and contract/performance/execution semantics
amended under accepted READY-order contract; unrelated governance WIP preserved.
Do not resume the previously proposed
meal-only hold-proof patch: no such patch was written. The goal is structural.
Current turn: resource priorities implemented3ad01ebd; latest sourcefa1b29d2,
CLEAN/not pushed. R151 RUNNING after normal saved R150 shutdown/all dimensions.
Detached package/guardrails PASS12s, preflight/publish/install/post-start verifier
PASS. Same R141 world/schema286/rulesR13/seed20260918065, no reset/push.
Sourcefa1b29d2cd97eed4e1c9d304fa58e91fb215610c/tree5d3c466449bf3cfaa2ac83275249fb3ffceed197.
SHA5123b3da1d6cf2d523c6fda016ffbf278c32e018874199b86281e837918d0fc88e57ab45e8c429cd3d80b87877cbb68cf3f8d33df2447e04b792043716506344d83.
Start1791985166/invocationd95e8f714c5f446d9a189d19d71e0746/wrapper1875816.
LIVE actual progress: prior frozen616073 ->623270 at180480; queue READY275+ /
lag2871+ ->65/88 at180482. Last64 host-through-PM-Post mean11.04ms/max36.33ms
(no loaded client; not comparable HOT speedup). Stock103->102, meal access now
turns; Theo6-11 at waiting pocket held for SERVICE, not dead calculation. Feeding
NOT fully closed; inspect actual consumed outcomes and remaining access waits.
No new quarantine/crash, same3retained incidents. No client/display tasks remain.

R150 saved restart/install/verify PASS (9ac9e1f3); planner actually drained to0
pending/deferred/waiters, BUT revision616073 then froze while time advanced and
275+ READY actions accumulated. First READY in saved616073 is rank646 behind
645held predecessors, budget64actions/128weight (=384assessment allowance).
Canonical commit-head reconciliation rescans parked predecessors, consuming the
same calculation budget repeatedly. Independent queue work never commits.
R151fa1b29d2 reuses pure refusal within ONE pass/exact immutable state/action;
new state/generation/new host turn needs reevaluation or the owner's proof.
Diagnostic budget fence no longer disappears merely because predecessor held.
47 kernel/admission/queue tests +guardrails/JAR/package PASS13s. Exact immutable
build/r150-scheduler-stall-input.bin: six advances on old R150 ->0transactions/
same616073; on R151 ->11transactions/revision616084, no quarantine. Pure isolated
counterexample, not live nutrition or M3 acceptance. build/r151-admission-pass-
verified.log; detached r151-clean-release-package.log.

R148c2e5139e preserves equality/stable ordering of composed wide-profile region
tokens (old identity checks forced repeated replanning). Added read-only
mealKnownRoute availability diagnostic. R1498b8d06f0 reconstructs unchanged
regional facts after bounded view eviction without manufacturing a new epoch;
real support/obstacle/world changes still invalidate. Added mealScheduledHeld
and executionColdAvailable diagnostic fields. R149 saved restart/install/verify
PASS, retained same world. R1509ac9e1f3 preserves queue rotation when rebasing
compatible searches: old remove/addLast reset round robin on every immutable
view refresh, starving later searches under host yield. Actual R149 diagnostics
showed admitted searches waiting109–110turns with0work. Regression rebuilds views
each turn under bounded yield; short path must finish and both long peers must
receive work. Focused hierarchical/wake tests +guardrails/JAR/package PASS15s.
R149 focused scope/knowledge/profile/hierarchical/wake checks PASS22s; diagnostic
package PASS; detached PASS11s. Logs build/r{148,149,150}-*-verified.log and
detached build/r{148,149,150}-clean-release-package.log.

Food NOT CLOSED: R149161556 Theo6-11 MOVE had retained travel arriving161558,
executionColdAvailable=true, mealScheduledHeld=false (previously no route).
At163452 settlement6 stock103/unclaimed78,25active meals,1nourished/1hungry/
24starving. Route availability alone is NOT a confirmed fed resident. No new
quarantine;3 retained conflicts include old kernel incidents and R146 scene
recovery unknown/entity census concurrent IO (not a new R147/R149 crash).
R147 full-pack exploratory91c93a0b PASS8actions, mean35.6/43.6ms with26bodies;
queue135/oldest947 ->29/oldest27, but only1fed. Client/Xvfb158 stopped and checked;
no client/display task processes remain. No M3/native acceptance claimed.

Urgency/deadlines/relative deficits reuse supply planning; extraction translates
to source/prerequisite ranking, considers only other retained sources' exact
yield (not imaginary batches; prepared BlockWork already counted), extends
important material fronts and switches product only after settled block/storage.
Generic scope: no coal/bakery special case or new stock/execution authority.
Normative docs amended; governance WIP preserved. Initial1hungry Hearthvale meal
finished naturally at84753; later runtime's route backlog stranded new hunger.

R145 watchdog16:58:33 in ProfiledGeometry/RegionBuild; last64ticks459ms.
Immediate9c634efb restored SAME world with sparse site support index and a
cooperative runtime.softBudgetMillis fence reaching builds/refinement. Native
full-pack exploratoryfc8138f5 PASS8actions (26/5bodies, mean33.2/29.9ms), but
backlog140/128deferred/oldest28899turns remained. Not a successful food repair.
4e6e2fd3 fixes connected calculation cost: bounded positive local proof (failed
proof retains complete regional search), one local slot among8 so far requests
cannot exclude it, captured immutable body-volume reuse, and cooperative incoming
goal-component isolation proof instead of a whole-world flood. Unknown knowledge
and directed edges remain conservative; no radius-limited NO_PATH/teleport.

Previous R147 deployment, same R141 world/schema286/rulesR13/seed20260918065. Source
3ad01ebdf0587e3f6dad427e5706a82f1ae665f8/tree2e84a3881585a7840380adde12db68aff9a3baef.
ArtifactSHA512e1dcd39e18defd10eefc5e12bf7bd1c27ba13e1c4d1ef114b01ff05bf18727d04b452edd84e9a14ea824d038a289140902654b5325dff84c70e999fbb4b95b5a.
Start1791982174/invocation10290bd633bf44d7943b27ee9cc2811a/wrapper1427462.
Normal saved shutdown/all dimensions, clean detached build11s, publish/install,
preflight/post-start verifier PASS. Visuals unchanged. No reset/push.
Focused priority/navigation42 PASS26s; extraction/area/intervention integration
PASS93s; assigned-source final PASS20s; final connectivity/profile/layered
PASS12s; guardrails/JAR/package PASS. Logs build/r147-{priority-navigation,
extraction-integration,final-assigned,connectivity}-verified.log; detached
build/r147-clean-release-package.log. One old dense-builder assertion of mandatory
pending removed: a valid earlier local completion is allowed, route proof retained.
Two failed new stock fixtures corrected for actual recipe/export demand, not by
weakening production. No full-suite/M3 or complete latency closure claimed.

Previous exploratory full-pack client execsession8800 on privateXvfb158,
20FPS. Scenario/result/log in clean detached build/r147-hot-priority-probe*;
two bounded20s HOT windows at Hearthvale, no fixture/forced ticks. Finished and
client/display stopped.132306:26hungry/11
active meals/105bread, no quarantine; this is progress in admission, NOT fed.
Crash report retained at /home/rd/far-frontier-server/crash-reports/crash-2026-10-14_16.58.33-server.txt.
Canonical governance: /home/rd/proj/pm-governance/pale-mirror.
Sole workflow: docs/engineering-agent-protocol.md.
Full previous ledger, evidence identities and historical receipts:
docs/archive/continuity-2026-10-14-before-r138-compact.md.
Preserve that archive and unrelated governance WIP; do not stage them wholesale.

## Assignment and checkout

Current assignment: carefully inspect and repair desynchronization in active v3
(farming, bakery, nutrition, extraction, hauling/caravans); main alone. Connected
Hearthvale repairs R143223c3279/R1445fd24fff/R145c277e6a8 committed, clean, not pushed.
Historical R145 in the same R141 world; retained field delivery recovered,
Theo6-11 fed in real HOT and resumed extraction. R145 fixes the two remaining
COLD meals' exit cycle: Rosa6-19 and Owen6-10 completed without any player;
Owen consumed at72119, mealNONE/NOURISHED and returning to original extraction3.
Original player returned online; old exact ingress progressed, but a later
FUNGIBLE_LAYOUT_MISMATCH click has not been proven persistently broken.
User clarified100000tick coal reserve must be IN MINEABLE VEINS, not initial
warehouse stock. Corrected/committed/deployed R141. R140 worker hunger repair
retained; its added coal warehouse grant/raised targets were a misunderstanding
and are superseded. No push requested/performed. Birth roster R139/production R138.
Full loaded paused-bakery native acceptance is NOT claimed. A separate physical
placement BLOCKED finding below is unresolved; do not turn another client run
into a substitute for diagnosing its specific cause.
Implementation: /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror,
Git root /home/rd/proj/pm-f06r3-facility-lane-recovery,
branch feat/baker-carry-orders-20260926, origin
git@github.com:RidiculousCircumstances/pale_mirror.git.
Historical R145 HEADc277e6a8bfa4d1a3ff8bb3b06323901481d3f036; current source named above.
Pack/deployment remains independent /home/rd/proj/minecraft: tracked clean,
unrelated untracked .f0v-baseline/ preserved. Governance main435544d8 has substantial
pre-existing WIP; this turn changed only the live ledger/archive.
No explicit goal was created for this repair. SA audit remains paused.
Existing target features: farming, bakery/station fuel, hunger, extraction,
internal hauling and commercial caravans; no hive/medical/combat expansion.

## Latest R141 finite coal-deposit correction

### R143/R144/R145 selected-storage contract repair (current)

R143223c3279 removes original-depot assumptions from terminal/intermediate
harvest delivery validation, deferred receipt validation and its owner reducer.
The declared intent destination account must match EVERY actual container stack;
deferred container/account/provenance must match that exact intent/lineage.
Current owner/job/body/resource epochs, conservation and full-image confirmation
remain unchanged. Historical receipt checking does not rediscover a current
warehouse or depend on stock that may already have been consumed.
Settlement diagnostics now distinguish usable unclaimed HOT/COLD food from
COLD-only unbound food and aggregate held bread across eligible warehouses;
an original retired depot cannot falsely mark all current food CONFLICT.

20 focused tests PASS33s and guardrails/package PASS; clean detached PASS14s.
build/r143-affected-checks-verified.log, detached build/r143-clean-release-package.log.
Initial broad targeted class also encountered the previously recorded obstructed
preparation baseline failure; not waived/relabelled or re-proved on another baseline.
Exploratory full-pack runf4f3ff07-c57e-4211-a5d4-74284303a8b6 PASS7 actions.
Old job6-wheat-field-1 receipt physically confirmed/resolved, selected destination
container:observed--99_64_8, old job gone and successor admitted. No new quarantine;
two retained old failure incidents remain. Frame reviewed (night, partial scene),
NOT formal M3/complete causal-progress acceptance. Files
build/r143-hearthvale-storage-recovery{.log,-result.json,-result.pmv3.jsonl}.
Client/private Xvfb158 stopped after that check.

Remaining no-food cause proved on immutable snapshot173676/tick45594:
Theo6-11 cheap assessment EAT, actual assessment WORK, sourceNONE; adopted chest
-103/65/14 declares facility structure:6-depot, station -104/64/14. This is the
authored threshold/foundation with clear feet/head and no physical delta, but
StorageShipmentEndpointPort declared only PUBLIC_ACCESS, excluding threshold/
interior. STATIONS knowledge makes the same exact point traversable. mayPlan
also invited planning from a known blocked origin while actual selection returned
none, parking work behind impossible food. R1445fd24fff gives an in-building
storage capability its declared STATIONS walking passage; no resource/machine
permit or clearance of physical deltas. Common ServiceClearanceTargets checks
the same known blocked station for eligibility and actual planning; unknown
geometry still enters normal planning. Resident diagnostics add whole-settlement
food stock/usable values while preserving explicitly old-depot fields.
38 focused navigation/service/storage/portion tests PASS31s, guardrails/package
PASS; diagnostic package PASS13s, clean detached PASS14s.
build/r144-storage-passage-verified.log, build/r144-diagnostic-package.log,
detached build/r144-clean-release-package.log. Exploratory full-pack probe
e322117b-f86e-4bf9-957b-66c9809fe3b4 PASS7 actions. Exact Theo6-11 HOT arrival,
take and consume observed16:21:51–53; NOURISHED. Same extraction9 resumed
generation6/revision112/batch18, laterrevision120/carried8/labour107100 at56443.
Hearthvale22hungry->2, other24nourished. Client/Xvfb158 stopped after check.
Frame reviewed but building OCCLUDES the chest; not visual/M3 or formal causal
acceptance. Two remaining meals were genuinely stuck, not presumed ordinary waits.

R145: immutable snapshots57183 onward identify Owen6-10 MOVE and6-19 CLEAR_ACCESS
without bindings/pending effects, bothCOLD. Only egress-105/64/14 held by
Mila6-12 courier of coal shipment07c70530-e4e0-3244-9430-8fb82df9e442 and
Iris6-15 DEPOT_DELIVERY. Both active inbound owners wait for that incumbent;
ServiceDestinationClaims incorrectly made their intermediate COLD positions
exclusive exit destinations, forming a cycle. A point-explicit immediate-exit
query now uses registered nonoccupied/nonphysical incoming demand plus existing
COLD authority to distinguish transit from occupants. Parking still excludes
all bodies; HOT/unresolved custody, idle bodies and committed final destinations
remain exclusive. Known exit planning/replay, bakery exit validation and meal
immediate passage use the same query. No family/job switch, teleport, permit,
resource change, alternate movement owner or extra waiting sockets.
43 focused navigation/service/meal/portion tests PASS24s, guardrails/package PASS;
clean detached PASS11s. build/r145-cold-service-transit-final.log, detached
build/r145-clean-release-package.log. Existing incoming-COLD exclusivity assertion
updated deliberately to transit semantics; negative stationary/physical-owner
and committed-destination coverage preserved. Pure exact saved counterexample
at68183 now produces threshold->sole-egress instead of NO_PATH.

CURRENT runtime /home/rd/far-frontier-server, worldfrontier-v3-market-r141-20261014,
unchanged schema286/rulesR13/seed20260918065. Detached release directory below at
 c277e6a8/tree156f304efd97965b1578e319e778a8dd26f1d6c6. Installed/hosted SHA512:
30f883ee030c09e85e4898b7f74604b8b729c162e1d2418bb9028a28dddd98b9d9edce90a7bc04953c7fc34d1a3c6ceced974c3fdf8508e6abbf0fa579e52d98.
Start1791977875/invocation5c54a122ab3a4a739a5a7dc74b9ec68e/wrapper1046643.
Normal saved stop/publish/install/preflight/post-start verifier PASS; no world
reset/deletion/push. Visuals unchanged. Probe evidence
build/r144-hearthvale-replacement-meal{.json,.log,-result.json,-result.pmv3.jsonl}.
No task-owned graphical client/display remains. IncidentIndex3 consists of two
old kernel failures plus ordinary PRODUCTION_BLOCKED/WAIT_OR_BLOCKED/RETRY;
not a new fatal error. Baseline unrelated test debt remains open.
Source/pack tracked clean; pack .f0v-baseline/ and unrelated governance WIP retained.

Final R145 live COLD evidence: source feeding and bakery progressed (bread88->108),
Rosa6-19 NOURISHED/mealNONE, Owen6-10 NOURISHED/mealNONE after consumption72119,
same extraction3 resumed. No client/display/forced tick command or world reset
was used to finish these two actors. Source-selected warehouse and service
access recovered in the original intervention world. Post-start verifier PASS;
no new quarantine/scene/inventory/replica conflicts. Two historical kernel
failure reports remain retained, so the summary is NOT falsely called globally
green. New residents/next natural hunger thresholds can create new ordinary
meal demand; a single hungry count is not proof of a stuck meal.

### Historical Hearthvale stop / confirmed source contradiction (repaired above)

Before15:55:44 live time advanced41270->44066, ready lag0, recent64 mean host-through-
PM27.2ms; not a global pause or established TPS cause. At15:55:44 command
executor:field-delivery-r155623 failed INVARIANT_FAILURE:
"field delivery receipt has a foreign intent, account or depot surface".
ResourceSitePhysicalIntentStateSupport.validateHarvestDeliveryReceipt still
requires bootstrap container:6-depot/account/stack addresses. Shared storage
selection legitimately assigned farmer6-13/Mila West to replacement
container:observed--99_64_8, confirmed in immutable snapshot154631/tick44125
(63/64 progress, carried63, delivered0). Physical delivery producer uses that
job-selected account; validator hardcodes the original retired depot. This is a
confirmed destination-contract contradiction. Deferred/exact harvest receipt
validators nearby also hardcode the depot; inspect affected lifecycle before fix.
Server saved all dimensions normally; JVM689086 gone, RCON refused, unit absent.
No new start attempted. Preserve this world/evidence for repair.

Before stop Hearthvale12hungry/112bread/no meals. Settlement diagnostic CONFLICT
comes from original retired depot, while available0 is explicitly COLD-unbound
stock, NOT proof that HOT replacement bread is unusable. New chest -103/65/14
was ACTIVE, OBSERVED_CURRENT/ACQUIRED epoch8,112bread+11coal+4exact pickaxes;
physical socket CURRENT. Do not misclassify diagnostic labels as actual food
admission cause. Saved Theo6-11 activity chooser EAT/retained extraction9,
Mila6-13 WORK. Independent no-meal admission and15:51:24 FUNGIBLE_LAYOUT_MISMATCH
remain unresolved. Same crop35 lease log is not proof of same crop forever:
later process read had63/64 complete and projected work on next cell53.

### R142 repair / verification / same-world deployment

Source8bf81ca5/tree08be824ba2088f642ab05d230d689c220ddfe76e.
Owner-planned transitions use exact-execution interruption without a second owner
wake (shipment and mining retarget); default activity interruption is unchanged.
No kernel deduplication or weakened invariant. Shared native path clearance
validates actual body/block sweeps in graph expansion, acceptance and nearby
revalidation. Unsafe native node skips are undone before move/jump actuation;
no teleport, canonical cursor, task change, niche fill or pedestrian-as-terrain.
Shared exact-container ingress handles the witnessed player-owned tagged item
before fungible classification, checking identity/count/custody/empty predecessor
and absence in player inventories/cursors; no item recreation or tag removal.
Same handler serves composed inventories. Unknown modified incoming items are
rejected before physical mutation, rather than permanently stranding a receipt.
No-op clicks preserve current custody; real exact changes close the full physical
image. Replayed closure recognizes only that exact released epoch's immediate
emitted successor plus current canonical/physical/provenance equality.
Offline original player evidence remains WAITING, never guessed.

36 native navigation cases PASS (build/r142-integrated-fixes.log), including
physical low-roof exit/climb.38 native economy cases PASS (final exact-tool return,
receipt retirement/reacquisition/next bread deposit),24 Frontier and7 NeoForge
focused tests PASS; guardrails/JAR/package PASS (build/r142-final-focused.log).
Fixture-only corrections: full canonical bootstrap translation to random GameTest
coordinates, native jump volume in hard scope, lawful initial tool custody and
actual acquired-custody readiness, not a fixed sleep. New inventory fixture is
pilot-only. Two UnitGroupTransport assertions fail unchanged on clean old9d4389b7
(build/r142-old-source-group-baseline.log in detached checkout); unrelated open
debt, not waived or fixed here. No full-suite/native M3 claim.
Clean detached package/guardrails PASS18s (build/r142-clean-release-package.log).
Same-world deployed via preflight/publish/installer/verify, no reset/deletion.
Runtime level-namefrontier-v3-market-r141-20261014, start1791974472,
invocationd6b8baf7b52842cd84545cb9bc41b8fc/wrapper689001/JVM689086.
Installed/hosted SHA512:
41abdffb0ae5a51a6a0c6e9ecd8d6f306f98c13ca11175bdde07da7d176134fb576b6ec94da7527e46bb4525edaf5dcfe1c6cdae95c195b58ad2b81619baaa3f.
Visuals unchanged. Private full-pack client visited Hearthvale; actual problematic
35stone shipment retargeted, HOT transfer prepared/observed15:45:09–10, then
DELIVERED revision5. Read-only receiver account confirms all FIVE original lots
8+7+7+7+6=35 in container:observed--99_64_8 plus a subsequent10stone shipment.
Previously stuck c32d9c68 body moved through61/62/63/64/65 from quarry to settlement
instead of repeating the -78.3/61.05 niche jump. Captured/reviewed quarry frame
also shows real coal-ore material and two miners. Runtime remains active, no new
quarantine/scene/inventory conflicts. RequiredConflicts1 is the retained original
kernel failure report, not a new crash; not deleted or falsely called green.

Exploratory runb0e0fb11-1dd8-42b4-abcf-ce0ed7ad26b5 manifest FAIL is an oracle error:
it required receptionQuantity35 alongside terminalDELIVERED, but internal receipt
acknowledgement clears that temporary reception. Logs/terminal state/exact source
lots independently establish delivered35. Private declaration corrected for future
use, no confidence rerun; not formal M3/complete native acceptance. Evidence
build/r142-hearthvale-observe{.log,-result.json,-result.pmv3.jsonl}, linked frame
build/frontier-v3-scenarios/r142_exploratory_hearthvale_recovery-b0e0fb11-1dd8-42b4-abcf-ce0ed7ad26b5-hearthvale-quarry-after-navigation-fix.png.
Original container:observed--103_65_14 remains ACQUIRED epoch3 with durable pending
click while original player is offline. Its tagged tool was not guessed/recreated;
their login plus natural source loading supplies the missing observation. Client
and Xvfb:157 stopped; private client options pinned20FPS for future visits (previous
file was120; do not claim an unverified in-memory20FPS for the completed probe).
Source/pack tracked clean; pack .f0v-baseline/ and governance unrelated WIP preserved.

### New live findings after R141 (diagnosis only, no repair/restart yet)

User reports recurring niche stalls near -78/64/-1 and a broken/replaced chest
accepting bread, coal and a pickaxe, then rejecting all further edits. Logs and
saved physical data identify Hearthvale/settlement:6. Mila Vale/resident:6-12
stalled at physical -78.3/61.05/-1.499; another body repeats the same jump.
Actual saved geometry: feet cell -79/61/-2 is air, support -79/60/-2 stone,
ceiling -79/63/-2 concrete, adjacent -78/61/-2 stone. Standing clearance exists,
but the attempted step-up hits the ceiling; exit via z=-1 is open. Shared native
path acceptance/inspection checks scope/chunks/fluids, not swept body clearance;
PATH_STALLED retries are observed. Exact initial path/node-skip cause not yet
isolated; existing restricted descent GameTest is not proof of this live route.

At14:41:26 container:6-depot was retired; new container:observed--103_65_14
adopted empty at14:41:46. At14:41:56 click0805daae-c0dd-4b21-a957-185f2d00bea9
became unresolved with "foreign or changed exact chest components"; further clicks
CONTAINER_CLICK_PENDING and other chests PLAYER_CLICK_PENDING. Read-only region
NBT confirms64bread,11coal and exact tagged iron_pickaxe
item:bootstrap-6-engineering-tool-2 in slot18. Snapshot31000/rev56091 still declares
that tool custody Player/ad89af27-6b1d-3aa4-8d65-34e196913703. Generic fungible click
reconcile rejects the tagged item instead of completing its exact-item ingress;
the retained witness permanently blocks edits. This is not a full chest.

Server stopped itself normally at14:46:43 after quarantine atinstant31125:
"due action emits multiple completion effects" for internal shipment
d6d0e9ae-ae9c-312a-829a-90f4b5dc5af6 (Mila's35cobblestone delivery to retired depot).
Pure ShipmentProcess.plan on immutable snapshot31000 reproduces TWO identical
Rescheduled effects for that shipment: interruption calls
ShipmentMovementProvider.interrupted -> wake, then storage-retarget branch appends
another wake. Kernel invariant is correct; composition duplicates continuation.
Alternative destination container:observed--99_64_8 is already selected.
Saved all dimensions, RCON refused, transient service absent. No automatic restart,
world reset, source changes, tests or deployment performed for these findings.
Coal rendering declaration is minecraft:coal_ore, not minecraft:coal_block.

Source9d4389b7/tree7f31f608cc3a855d904202ae0788e6a691fccd50. Active R13 derives from
unchanged R11 supply/market policy, removes ALL initial coal (including original4),
restores coal stock target8/preferred lot4/trip8, declares bounded32x21 two-block-
high inclusions starting row2 in3of6 exterior mines. Fixed infrastructure/air
remains untouched:1336real coal-ore blocks each,4008total, standard yield1.
This exceeds the existing maximum bakery fuel quantity bound for12single-station
settlements over100000ticks. Quantity coverage is not timely delivery acceptance.
No free replenishment, yield multiplier, infinite ore or post-depletion respawn.
R12 remains only an exact historical selector; active runtime uses R13.

GrayboxQuarryPlan declares the extended seam as existing NATURAL_TERRAIN, not
thousands of work cells. Initial work remains64cells/site; existing bounded
geometry/excavation/physical reclassification admits neighbouring sources.
ExtractionStockDemand derives undeveloped products from the exact immutable
deposits/geological-exclusion inputs (one cached read-only view); demand survives
initial-face depletion. ExtractionAreaPlanning's existing executable-before-quota
predicate selects cuts containing currently wanted outputs, commodity-neutral.
Confirmed test distinguishes coal demand with ALL stone reserves full, depletes
the initial face, recovers, admits neighbouring coal and credits no inventory.
27 focused geology/stock/area/custody/fuel/architecture tests PASS40s,8 NeoForge
worksite-witness/extraction-codec tests PASS15s; guardrails/package PASS. Clean
detached guardrails/JAR/package PASS. build/r141-finite-coal-deposits.log,
build/r141-worksite-boundary-check.log, detached build/r141-clean-release-package.log.
Block-extraction doc includes the accepted reservoir distinction (governance WIP).

CURRENT /home/rd/far-frontier-server level-namefrontier-v3-market-r141-20261014,
fresh seed20260918065/schema286/rules frontier-v3-quarry-graybox-r13/schema27.
Original r140 warehouse-grant world is no longer active; retained at its old path.
Normal saved stop, exact new datapack installed, explicit JVM selector updated.
Same clean detached release now9d4389b7. Published/installed SHA512:
0d019f37354efc714373e373afe2a5f9842deb75cd9e2aec5f3de6648469f28ab7cbdc4e794aa1a84c721cccf963f183dd49971a2953d073d61b33a5226e9fbe.
Fresh start1791969519/invocation9d9cbd7882f9420f98292a9eb427910b/wrapper271784.
Preflight require-world-absent/post-start verifier PASS, game25565/RCON25575.
Read-only summary1159/rev1417 green/conflicts0/incidentIndex0; ALL12warehouse
accounts coal0, not320. No new client,100000tick runtime or whole-trade-chain
acceptance claimed for this correction. Only production server remains running;
source/pack tracked clean, pack .f0v-baseline/ and unrelated governance WIP preserved.

## Historical R140 repair and deployment (coal-stock part superseded)

Source4dbd96c9/tree7782bedff9400f7a1e54b6dfb0e6de088fefd6ac repairs current-versus-
suspended readiness in shared ActivityExecutionCapabilities.retainedCheckpoint,
used by ExtractionAssignmentCapability and delegated assignment adapters.
ActorActivityCheckpoint.validateRetained checks the same immutable basis and
exact current OR suspended ID. Existing validate still requires current authority;
readiness grants no motion/effect ownership. Lifecycle actual resume still checks
exact suspended generation, releasable current owner and family references.
Normative distinction added to execution-semantics (local governance WIP preserved).
Regression covers real extraction admission, suspended PRESENCE, hungry selection,
meal consumption, same-job/new-generation resume, snapshot and forged checkpoint.

New pure ProductionFuelReserve computes an upper bound from recipe batch energy,
fuel heat, max input/output portion, work units, max speed, concurrent stations,
horizon and one boundary operation. R12 graybox has one shared baking station per
settlement:100000ticks at4000permille =>264coal; rounded to320initial finite items.
Coal public stock target320, preferred lot32/trip64. R11 remains content-stable;
new profile only, no injection into recovered inventory or changed fuel properties.
Fresh stock supports100000ticks of maximum normal bakery throughput absent player
loss/extra stations; no guarantee against theft/destruction or added consumers.

40 focused tests PASS42s;25 additional lifecycle/internal-hauling/extraction tests
PASS29s (7 architecture tests overlap those runs). Guardrails/package PASS;
clean detached guardrails/JAR/package PASS11s. build/r140-work-resumption-fuel.log,
build/r140-retained-owner-regressions.log, detached build/r140-clean-release-package.log.
No unchanged full suite/native campaign; baseline8 unrelated failures still open.

First deployed onto original R139 world and ordinary full-pack client visited
Hearthvale. Exact Owen Wood/resident:6-10 and Theo Wells/resident:6-11 ate to
NOURISHED/mealNONE. Original extraction work:extraction-3/-9 resumed generation6,
waitJOURNEY/dispositionELIGIBLE, same cargo7/0; actual COLD positions advanced
after client departure. runb4a4d911-4423-48c7-9a86-77474615ecc6 PASS6 actions,
build/r140-hearthvale-suspended-miners{.json,-result.json,.log}. Private exploratory
declaration/no frames: targeted live recovery evidence, not formal M3 acceptance.
Client/Xvfb:157 stopped. Original world preserved at its prior exact r135 path.

CURRENT runtime /home/rd/far-frontier-server; level-name
frontier-v3-market-r140-20261014, fresh seed20260918065/schema286,
rules frontier-v3-quarry-graybox-r12/schema27 (user_jvm_args.txt updated explicitly).
Same clean detached release directory below now4dbd96c9. Installed/hosted SHA512:
fbe85be9eb806c67b15cb77b3657b076be41c7d3bbdf0d488acc6d7542b5f21ca45d7c4b9f0b9901027a82d660a46b16dcb5c06df335cd6bb9543e1b01e16dbf.
Fresh start1791967728, invocation20ef7e404ea9488b9a4f7bdee2ee7df7, wrapper127368.
Preflight require-world-absent and post-start verifier PASS; game25565/RCON25575.
Visuals unchanged. Fresh summary370/rev916 green/conflicts0/incidentIndex0.
Read-only resource inspection of all12 warehouse accounts confirmed320coal or
317with early fuel transfers to their station; Hearthvale320. Only live production
service remains; source/pack tracked clean, pack .f0v-baseline/ and governance WIP
preserved. Nothing deleted; old JAR recoverably archived by normal installer.

## Historical R139 repair and deployment

Subsequent user report: Hearthvale still has2 hungry residents. Read-only diagnosis
identified different actors: Owen Wood/resident:6-10 and Theo Wells/resident:6-11,
both EXTRACTION jobs work:extraction-3/-9 waiting HIGHER_PRIORITY_ACTIVITY.
Immutable live snapshot101301/rev173174 confirms currentPRESENCE generation4,
suspended exactEXTRACTION generation2 for both, OWNER_NOT_CURRENT/mayResumefalse.
ExtractionAssignmentCapability.checkpoint accepts only current job execution;
its mayResumeWork plus shared mayResumeWork ready gate therefore reject the very
suspended continuation they must resume. Food chooser also treats that already
yielded assignment as requiring another safe checkpoint. Both residents have no
meal/movement; at101439 bothSTARVING despite111bread/normal runtime. This is an
independent suspended-work admission contradiction, not recurrence of frozen
birth roster. Repaired/verified as R140 above.

Hearthvale settlement:6 resident:6-born-2 Nora Baker was HUNGRY, no ambient lease,
meal TAKE claim:resident-meal-6-born-2-28857, due29577 held against physically
owned depot; stock165/service available. ActorProbeSchedule.Cursor froze its
actor list on first runtime observation, excluding all later canonical births.
The shared volatile cursor now synchronizes canonical actorLocations membership
before both demanded and background selection. Unchanged map is O(1); changed
positions compare membership without sorting/resetting; actual roster changes
rebuild sorted IDs while preserving the next existing actor and pending queues.
Retired IDs leave demand/deferred queues. This is an observation index, not new
birth, identity, execution or physical permission authority; schemas/rules unchanged.

Source3a56acd9/tree59ad7750a24171587f67f2b5b21f228d2a1a21d9: one production file,
two existing test extensions.22 focused probe/birth/runtime/first-admission tests,
guardrails and packaged JAR PASS13s; clean detached package PASS11s.
Evidence build/r139-dynamic-actor-roster-check.log and detached
build/r139-clean-release-package.log. No unchanged full aggregate rerun.

Existing world preserved, ordinary saved stop; no reset. Same detached release
directory below now at3a56acd9. Published/installed SHA512:
8d62c00f5beb9154d23510c2fbe751ce53db268ca2987ae81c7ce72a71c4ec8616fa4ed97ce5b340cb415f8bcce747594b7442befa85c0291f754bfa61ee3f55.
Fresh start1791963959, invocationf034cc88042d40059bec6fa4f335e1a1, wrapper3942642.
Preflight/post-start verifier PASS, ports25565/25575; Visuals unchanged.
Bounded full-pack exploratory client visited Hearthvale: Nora became INDEXED/HOT,
NOURISHED, meal NONE at50749/rev92439, exact UUIDecb490ea-3812-31e7-b651-b7117e579f89;
pilot run6c15c5a0-02cd-4cc3-a7b6-45cf0a9db351 PASS4 actions.
build/r139-hearthvale-born-meal{.json,-result.json,.log}; private declaration, no
frames/progress-receipt; targeted live recovery evidence, NOT full M3 or formal
native acceptance. Unit runtime regression separately proves birth joins an
already-running cursor without restart (restart alone would hide the original bug).
Client and Xvfb:157 stopped. Final51174/rev93286 green/conflicts0/incidentIndex0.
Other residents' current hunger is not proven stuck by a single observation.
Only production server remains task-owned/running. Source/pack tracked clean;
pack's unrelated .f0v-baseline/ and governance WIP preserved.

## Confirmed cause and repair

On R1376bb2aae4, user entry at Clearwater140.5/68/-1.5 triggered quarantine at
11:39:48.912, revision2791596, production_work_scene_lease_prepared for
job:production-settlement-7-settlement_produce_bread-364.
ProductionJourneyKnowledge.atScopeAdmission rejected missing current PRODUCTION.
Read-only full disk recovery confirmed workerresident:7-15, STATION_LOAD,
currentempty/suspendedPRODUCTION generation20823, no movement, and two CLOSED
leases previously admitted through unchecked ambient handoff.
The scene candidate used retained job/custody/geometry but not current UAE
ownership. New owner-controlled resource-aware resumption exposed this old seam;
this was not a WAL writer or host-exhaustion failure.

FrontierProductionWorkSceneSupport owns the family declaration and uses the
shared ActorExecutionState.owns predicate. Candidate filtering, direct preparation
and ambient handoff require the same explicit current actor/kind/job tuple.
Command prevalidation rejects unsafe input before emitting an event. The strict
mutation/replay invariant remains; no forced resume, inferred owner, fallback or
recipe logic in the generic execution coordinator. No payload/rules changes.
Source788d6184:4 production source files, existing energy regression extension,
one exact retained-world scenario declaration.45 focused production/energy/body/
handoff cases, guardrails/JAR/package PASS34s (build/r137-scene-ownership-fix.log).
Regression covers suspended work with vacant/PRESENCE current, both commands
rejected with ACTIVE engine/unchanged revision, and restored candidacy after
fuel and actual owner resumption. These are modeled, not native work evidence.

## Historical R138 delivery (superseded by R139 above)

Clean detached release:
 /home/rd/proj/pm-release-runtime-costs.S2znkt/source/pale-mirror
source788d6184, tree787e4e1f1c3df4c451e1630c51b81a5e1da0e26a,
guardrails/package PASS11s (build/r138-clean-release-package.log).
Installed/hosted SHA512:
a704aeb0a9111ff108758eabde3a4cd1eef9a583cfaffce6455c4a04e379845cd4ed144bf41c6dbfd9dba950188f8db695871bff806b98288814c118539fd31f.
Visuals unchanged (previously verified2fd468cb... artifact).
Runtime /home/rd/far-frontier-server; transient user unit
far-frontier-v3-live.service. Fresh R138 start1791961446,
invocationa04daccad3714f87800a66f2e20ee332, wrapper3697620.
Game25565/RCON25575; Java22 wrapper scripts/run-server-java22.sh.
Current level-name frontier-v3-market-r135-20261014 is a NEW world,
seed20260918065/schema286/rules frontier-v3-quarry-graybox-r11 (rules schema27).

First attempt to reuse old R137 world failed replay of previously accepted
unsafe ambient handoffs. It was not waived as compatibility or silently repaired.
After ordinary saved shutdown/inactive service/closed sockets, old world MOVED
intact to:
 /home/rd/far-frontier-server/frontier-v3-market-r135-20261014-r137-incident-20261014
No old-world deletion. Fresh selected world contains checked pack graybox datapack.
Preflight/fresh deployment verifier PASS (build/r138-fresh-{preflight,deploy-verify}.log).
At final19044/rev27782: runtimegreen,377 residents/conflicts0/incidentIndex0,
ready lag0, WAL buffered0/awaitingfalse. Recent64 host-through-PM mean4.261ms;
not a controlled full-server speedup. No fresh quarantine, exact production-scope
failure or overload since fresh start. build/r138-final-{summary,performance}.log.

## Native scope / unresolved finding

Checked-in live-clearwater-suspended-baker-ingress.json declares the OLD exact
paused job fixture. It cannot claim acceptance against the fresh world, where
that job does not exist. Initial private client encountered connection refusal
after retained-world startup failed and was stopped; no native acceptance.
Bounded full-pack private exploration used PMTestPilot, Xvfb:157,20FPS.
First visit targeted y68 but gravity placed actual feet at y64; chunks received/
compiled and runtime remained green. Corrected visit at140/64/-2 completed.
Next step failed because Owen Moss/resident:7-15 stayed ambientPREPARED,
physicalAdmissionBLOCKED, canonical body150/65/-20, selected placement150/63/-20.
This is not evidence of the repaired production-scope crash. Root placement
cause is UNLOCALIZED: BLOCKED alone cannot distinguish geometry, occupancy or
body-permit rejection. No complete HOT/COLD or native paused-bakery proof,
no accepted frame. Do not increase a timeout or rerun unchanged to hide it.
Evidence build/r138-fresh-native-smoke{,-corrected}.{json,log},
build/r138-baker-admission.log. All task-owned clients/private display stopped;
only the authorized production service remains. Do not attach to unrelated JVMs.

## Retained optimization baseline and remaining debt

Source6bb2aae4 (prior R137) implements immutable hashed read maps, exact
owner-issued schedule hold proofs with deterministic admission budget/canonical
missed-wake guard, owned incremental invariant/reference checks retaining full
recovery and incoming retirement validation, and shared bounded ordered WAL I/O.
Pending prefix gates the next ordinary PM turn, not Minecraft host ticks.
Required effects/commands/snapshot/close still await exact preceding durability.
Production/harvest owners separately declare executable resumption and wake keys;
safe interruption alone is not executable work. Docs amendment on main435544d8,
execution-semantics section6 and architecture runtime_cost_boundary.
109 targeted cases+guardrails/package and10 private native projection tests passed;
native projection evidence is narrower than loaded bakery/player acceptance.
Pinned saved-input pure probe23.695ms ->2.883ms includes removal of two bakers'
redundant interrupt/resume loops, not equal-work whole-server/TPS measurement.
See archived ledger and build/systematic-cost-* evidence.
Eight separately reproduced baseline Frontier failures remain open; do not
relabel the full check green or run another broad unchanged confidence campaign.
Historical10–15s overload warnings remain unattributed outside matching capture.
