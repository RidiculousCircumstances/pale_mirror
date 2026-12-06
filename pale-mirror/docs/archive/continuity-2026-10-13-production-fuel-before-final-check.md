# Continuity Ledger

Updated 2026-10-13. Main alone; Terra stopped; NO SUBAGENTS.
Canonical governance: /home/rd/proj/pm-governance/pale-mirror.
Sole workflow: docs/engineering-agent-protocol.md; preserve AGENTS.md constraints.
Previous detailed state and deployment/test receipts:
docs/archive/continuity-2026-10-12-before-available-front-closure.md.

## Assignment and working copies

Latest assignment: implement the accepted production-stations/coal/settlement
specialization cut under an explicit active tool goal, main alone, no subagents.
Order: docs/frontier-v3-production-fuel-specialization.md. Shared recipes and
station-owned processing/energy with an actual player-usable mod block first;
then finite mixed coal extraction, protected fuel reserves, smaller mining
fields and stock-driven wheat/bread trade. Reuse all existing resource, transfer,
movement, UAE and commerce owners. No NPC construction or arbitrary mod-machine
compatibility. Current R126 remains live; new work is not deployed or accepted.
Source review begins at ProductionStationRecipe/Spec and BakeryProcess plus its
physical/container adapters. No commit/push/deploy implied by starting this goal.
First connected increment implemented: immutable ProductionRecipe/ProductionCatalog
with explicit ingredient membership, batch ratios, processing mode and fuel
properties; FrontierRuleset pins nonhistorical catalogs starting schema25.
BakeryWorkState producer and snapshot/start-event codecs retain exact recipe ID;
world validation rejects unknown/foreign recipe, schema281 rejects old worlds.
Existing COLD/HOT station transformations now validate catalog data rather than
wheat/bread switches; generic ledger conserves input/output deltas without the
incorrect equal-count invariant. Current installed profiles keep exact old
unheated1:1 content/digests. Station runtime now owns operation/progress and stored
energy independently of the bakery job. A registered production bench replaces
the chest machine; INPUT/OUTPUT/FUEL ports, BE inventory/menu/screen and common
physical-provider, mutation/drop/custody seams are wired. Generic native recipe
effects consume catalog quantities; shared logistics can supply a machine port.
Fuel owner/module/codecs and HOT durable prepare -> physical decrement -> observed
consumption plus COLD exclusive consumption are implemented. Installed r9/schema25
pins heated3wheat ->1bread (80heat/batch), coal1600heat, connected finite coal
pockets in3of6 quarries, fields8x8 for mining homes/16x16 otherwise, bootstrap
food/fuel, protected fuel buffer and wheat-vs-bread buying advice. Mining demand
selects desired mixed cells plus real resource-bearing access prerequisites.
Generic station clock separates supplied manual attendance from automatic work;
frozen input lot/claim maps belong to the operation. Shared machine recipe
prepare/receipt, native executor and completion port acknowledge bakery output
atomically, independently of its NPC body. Player start/attendance/pause commands
use the same clock/ledger; menu button, progress/heat and craftable bench item are
wired. Input/output claims have STATION_PROCESSING/STATION_OUTPUT owners until
confirmed collection. Partial player output loss cancels the affected order,
keeps remaining stock/spent fuel/body, and passes domain snapshot/replay checks.
Replacement admission reuses fixed-container adoption, fresh instance identity,
zero inherited heat and removal of old service boundaries. Prepared old pickups
settle before retargeting at their exact checkpoint. ProductionOrderKind is an
explicit durable dispatch key; the closed registry validates both directions of
the machine/order relation. Generic processing never interprets bakery phases.
Fuel-waiting bakers release station service eligibility, admitting the common
fuel hauler. Grain-buying advice checks available permitted operators and time
against food coverage, not equipment/fuel alone. The existing process endpoint
now reports machine identity/heat/stock/operation with read-only progress duty.
Normal r9 fixture and ordinary menu/attendance/COLD/restart scenario are wired.
Native player coal ingress and actual burn to1600heat pass. Wheat refusal was
the ordinary transient RELEASED custody interval after fuel receipt, not an
empty-account defect (hypothesis disproved; speculative edit reverted). Scenario
now waits for exact ACQUIRED/OBSERVED_CURRENT container evidence before its
ordinary clicks. Attempt7 PASS, manifest
implementation/build/frontier-v3-scenarios/production-fuel-player-check-7.json:
3wheat/1coal ordinary menu -> start -> paused unchanged in COLD after2000ticks ->
graceful restart -> resume -> actual1bread -> ordinary player collection, final
no inventory/scene conflicts. Both real UI frames inspected; heat label overlap
corrected and unavailable custody now displays Blocked/disabled start button
(subsequent UI changes compiled by aggregate2). Pilot/server/private Xvfb stopped.
Node scenario53checks PASS before the new connected scenario. Mixed-source
diagnostic reports each declared output kind separately, distinguishing initial
coal from mined coal. Critical aggregate2 FAIL13m50s:
implementation/build/production-fuel-critical-check-2.log. Adapter723 cases:
one new diagnostic assertion incorrectly expected24coal per deposit instead of8
(24 across3 deposits); corrected. Frontier aggregate: one old board assertion
expected DEPOT FULL instead of the common-storage STORAGE UNAVAILABLE; corrected,
capacity/restart semantic assertions retained. Native aggregate: only the
retired inferred-player-withdrawal test failed. Its attempted external-drop
conversion was not a valid ordinary causal fixture; removed that retired method,
not the production observer or domain claim-forfeiture coverage. Focused
rerun66536 PASS33s covers these assertions and extraction demand/specialization.
Source/jcmd established avoidable demand cost: a boolean admission built every
required cell/prerequisite and consulted unrelated commodities. Layout now retains
immutable derived outputKinds; boolean requested short-circuits actual product
demand, full prerequisite closure stays in actual target selection. This edit
postdates aggregate2 and passed focused validation; no measured speedup claim.
Native/package aggregate89638: adapter723cases PASS(1skip), packaged JAR/preparation
pass; full native362cases had one unrelated physics fixture failure. Source:
terminal callback assumed200tick demand-loss hysteresis had elapsed after a
variable admission/landing/disconnect, ignoring neighbouring mock demand. Test
now requires closure only after that actual safety bound and absence of any real
observer; physics/canonical landing/body-custody assertions remain unchanged.
Focused ambient-physics10cases/package/preparation PASS38s (24791); reuse unaffected
full native cases, not a confidence rerun. No changed physical release policy.
New checked-in disposable-fuelled-quarry-production-restart scenario FAIL42979:
implementation/build/production-fuel-chain-check-1.log; manifest
implementation/build/frontier-v3-scenarios/production-fuel-chain-check-1.json.
Actual HOT miners extracted22stone+1coal; coal8->7 remaining. Station operation
wait timed out: heat0, no operation, baker resident:1-9 retained63wheat/STATION_LOAD
at source depot; fuel couriers retained traffic/courtesy waits nearby. Source
establishes HOT bakery service-wait branch stops at every current position, even
outside destination boundary; fuel waiting can pin pickup cargo at its source.
Fix in progress reuses shared outside-service approach: travel until destination
boundary is legal; service entry remains fenced and temporary arrival is not work
completion. No blanket traffic rewrite. Runner saved/stopped all owned native
server/client/Xvfb. Existing unrelated Gradle daemon not touched. Validation53checks PASS;
Approach correction + focused station/navigation tests/preparation PASS17s (86032).
Connected attempt2 FAIL83143 re-proved actual coal mining but retained
resident:1-9 under ambient HOT after pickup, with no production scene. Source/
trace establishes the adjacent cause: waitingForServiceResource reported station
fuel absence while occupying the unrelated source depot; generic yield released
production and then rejected its readmission. Owner now declares turnover only
at its actual current service point; field capability follows the same boundary.
Focused station/activity/navigation/task diagnostics PASS22s (55022); guards,
package/preparation and updated station selection PASS21s (76356). Task diagnostics
expose retained exact status: job disappearance alone was an insufficient terminal
oracle. Node53checks PASS after aligning the assertion with its exact task action.
Connected attempt3 FAIL:120s coal deadline expired with21stone cleared and
normally progressing workers; bounded scenario timeout corrected to180s.
Attempt4 FAIL91347 at station wait: actual HOT coal mining passes; baker now
physically approaches its destination, so the source-departure corrections work.
Read-only decode of exact saved snapshot17755 establishes remaining cause:
fuel shipment4998cf61/resident1-30 retains3bootstrapcoal at source, no movement,
next retry12009. ShipmentStorageRetargeted treated every internal delivery as
warehouse storage; a production port has no warehouse policy, so supply entered
replacement search and could neither retain its port nor choose its source depot.
Endpoint providers now explicitly declare storage-replacement permission;
machine ports forbid it, shared shipment execution does not inspect recipes.
Focused internal supply/recovery checks + guards/package/preparation PASS18s (63605).
Connected attempt5 FAIL13170: fuel reaches the real machine but its physical
receipt is rejected as a foreign address. Source: the common observed transfer
accepted only INPUT for station PLACE and could not retain existing stock in
other ports. Installed spec now declares its complete owned slot set; receipt
validation admits the full machine layout while its separate exact-port check
still rejects putting the moved resource in a different port or foreign slot.
Focused ledger/internal shipment/energy checks + prepared native runtime PASS24s
(production-fuel-observed-port-check-2.log). The first new regression fixture
omitted its required processing claim; fixture corrected without changing the
production rule. Connected attempt6 STOPPED/FAIL42682: ordinary exact-instance
stop after source/logs showed the observer missed a completed operation. Bakery
HOT input receipt03:01:23, output pickup03:02:26, storage delivery03:02:38 and
scene release03:02:39 precede quarry coal milestone03:02:51. Station heat3120
and empty completed machine are not stalled work. Corrected observer sequence
captures active bakery first, gracefully restarts that retained chain, then
observes mining and later COLD/storage outcomes. No product change for this
missed-observation failure. Private server/client/Xvfb fully stopped.
Source also establishes incoming fuel's missing retired-machine continuation.
Common safe shipment retarget now dispatches a receiving-owner policy: warehouses
retain storage substitution; machine supply retains any surviving exact instance
(including capacity/custody waits), and accepts only a witnessed new same-facility,
same-capability, same semantic port after retirement. Prepared receipts fence
retargeting. Unpicked/carried fuel, WAL-selected route replay without searching,
same allocation/title and final unload are covered alongside warehouse recovery.
Focused ledger/internal supply/lifecycle/energy checks + prepared runtime PASS29s
(45310, production-fuel-receiver-lifecycle-check.log). Scenario53checks PASS after
the coherent sequence correction. Guards/package PASS11s (70664); ownership maps
declare receiver replacement. Connected native7 STOPPED/FAIL27874 at active-work
observer: real63wheat/21bread operation spends1680heat and runs at1340permille,
but the new machine diagnostic exposed only sparse persisted completedMilliWork,
which remains0 until the next semantic checkpoint. Reading it as continuously
updated progress was an invalid oracle. Exact-instance ordinary stop preserved
the operation and stopped server/client/Xvfb. Diagnostic now separately exposes
elapsedCompletedMilliWork using the existing bounded read-only WorkProgress clock;
scenario observes that field. Extended existing renderer check proves attendance
cap, paused clock and no authoritative mutation; focused adapter/preparation
PASS14s (45917), Node53checks PASS. Native8 STOPPED/FAIL15504: read-only elapsed
progress reaches920580/1600000, but requireIncreaseAt compared against the cached
initial operation:null diagnostic. Source matcher correctly requires both numeric
values; the new scenario failed to establish its baseline. Split creation wait
and fresh numeric progress wait, no matcher/production-policy relaxation. Private
JVMs/Xvfb stopped; native9 FAILED at named-worker visibility after creation and
elapsed-work assertions passed. Local evidence reports the exact worker at4blocks
with LOS=true. Source establishes retained-body scene admission refreshes bioform
configuration but skips the common execution-derived name presentation, preserving
an idle hidden label through production handoff. Common retained admission now
refreshes presentation; bounded failure evidence also reports nameVisible/viewDot.
Focused presentation/carrier checks + native preparation PASS14s (8447,
production-fuel-retained-presentation-check.log); Node53 scenario checks PASS.
Native10 passes creation, elapsed-work and named-worker visibility with the
unchanged camera/predicate. Actual frame reviewed: baker stands beside the real
bench in the workshop, not an ambient substitute. Graceful split now running;
Native10 also passes actual HOT coal after graceful restart and its linked frame;
then FAIL91805: scenario's first COLD target delta27880 exceeds the actual
MAX_FAST_FORWARD_TICKS24000. Static source review corrects all four targets to
30000/54000/78000/96000 (first minimum predecessor6000; gaps<=24000), rather than
changing the production limit. All owned native processes stopped; corrected
Native11 FAIL70465 on the oversized COLD observer window, all physical processes
stopped. Saved27326 state contains actual accepted2coal contracts, not just quotes;
acceptance atomically transfers title/settles payment. Initial bakery task history
already compacted: absence is not a terminal receipt. Source review therefore
moves exact COMPLETED observation before compaction, uses relative2000/12000/12000
advances and west-facing named-miner frame. Native11 advance was progressing,
not quarantined; no confidence rerun or production fast-forward limit change.
Final UI contradictions fixed: clock-backed Processing/Awaiting operator/Finalizing,
opening a menu renews only retained running work, not an explicit pause; insufficient
ingredient count does not display Ready. Focused UI/presentation + preparation
PASS16s79552 (production-fuel-final-menu-check-2.log), Node53 declarations PASS.
Read-only generic acceptedCommodities diagnostic summarizes retained paid contracts,
without new balances or commodity branches; connected scenario requires actual
coal acceptance. Connected12 starts with frozen prepared classpaths; terminal
delivery/trade and valid mining frame remain open until its result. Player8 will
check paused reopening; bench-break/replace negative case remains open. No
acceptance relaxation or deployment; R126 unchanged.
Native12 FAIL76886 only on second12000-tick observer: reached32891, saved32944;
no quarantine, ready/deadline lag0. Actual named miner frame inspected (heads at
working front), exact bakery task COMPLETED at10397, graceful restart succeeded.
Read-only saved-state inspection established paid coal contracts2->3 and6->7;
requiring party1 was an invalid scenario assumption. Terminal observation reused
that exact saved world and unchanged prepared product identity, no stock/outcome
edits. Continued native4 PASS67177: contracts accepted/fulfilled, current physically
loaded bench ACQUIRED/OBSERVED_CURRENT, heat3120, no pending fuel/recipe, final
inventory/scene/custody diagnostics0; actual station frame inspected. Receipt:
implementation/build/frontier-v3-scenarios/production-fuel-chain-terminal-continued.json.
Failed native12 is NOT relabelled PASS. Temporary continuation launch attempts1/2
failed on harness readiness/environment before client; attempt3 exposed a camera
arrival one block above the real floor (chunks loaded/compiled in2s). Only camera
feet corrected for continued4. Checked-in connected case now uses valid floor,
6000-tick COLD windows and declared coal participant2; declarations are checked,
not a claim that the revised full case ran. No reassurance repeat. Remaining:
player8 explicit-pause reopening and ordinary bench destruction/replacement,
final packaging/identity. Current R126 remains unchanged.
Player8 FAIL87029 with a real quarantine at fuel ingress. Read-only WAL recovery
establishes station account coal1, ACQUIRED epoch2, current replica and no physical
bindings: container acquisition precedes resource binding. Fuel preparation wrongly
treated ACQUIRED as a materialization proof. Shared FungibleResourceCustodySupport
now exposes hasCurrentPhysicalPortion, reused by canReserve; station fuel waits for
that exact unclaimed portion, recipe completion waits for its retained claimed
portion, START rejects incomplete binding, UI stays Blocked during this normal
window. No catch/timeout, COLD substitution or weakened conservation. Tests reproduce
ACQUIRED-without-bindings and later exact ready burn, plus completed recipe during
reacquisition; focused energy/operator/shared custody/diagnostics + preparation
PASS26s3829 (production-fuel-binding-readiness-check.log). Player9 failed only
opening the bench after restart: visit checks chunk receipt, not the current
block. Scenario now waits for the actual bench before its one ordinary click.
Player10 restored menu/pause but failed output: exact saved4491 state retains
only480000/1600000work, paused at2546 after normal fuel delivery/reacquisition.
Source establishes that automatic clock expiry withdrew implicit run permission
because the adapter conflated rate0 with explicit user pause. Operation now carries
typed durable PlayerAttendanceIntent independently of the expiring interval;
RESUME has its own command wire tag, ATTEND cannot override PAUSED, restored
physical input renews RUN_REQUESTED without crediting absence. PAUSE can withdraw
consent during an ordinary custody wait, never while a recipe effect is prepared.
Schema282 deliberately rejects earlier disposable worlds; r9/catalog25 unchanged.
Existing operator/recovery/UI tests now cover explicit pause, expiry/reacquisition,
consent persistence and codec tags. Focused/preparation PASS35s75958, invariant
refinement PASS24s51642, read-only intent diagnostic/preparation PASS17s97340;
scenario53 declaration checks PASS. Player11 running on those frozen bytes.
Earlier connected receipts remain facts for unchanged valid
bound paths, not latest native claims; ordinary negative case still pending.
No per-tick
persistence or production-clock change. Live R126 untouched.
Ordinary player bench break/replace scenario written/validated, not yet run.
Manifests3/4: implementation/build/frontier-v3-scenarios/production-fuel-chain-check-{3,4}.json.
No concurrent native preparation/compile; the previous runner fully saved/stopped.
bounded time declarations corrected, longer COLD advance split into<=30000tick
requests under existing180s per-request maximum. Ordinary normalr9 world,
private20FPS pilot, no manufactured outcomes; connected terminal evidence open.
No concurrent native preparation/compile. Connected native mining/fuel/NPC/trade evidence, physical
destruction/replacement coverage and exact candidate remain open. No readiness
claim or deployment; live R126 is unchanged.
Earlier52-case fuel/bakery/hauling/catalog run PASS after restoring explicit
diagnostic/codec owner registrations and removing a stock-policy recursion;
fuel tests include HOT prepare/decrement/replay/snapshot and complete COLD batch.
New specialization3tests PASS. Broader selection found4failures: two stale
bakery per20tick-event assumptions and constructor-side geometry rejection are
updated without weakening semantic assertions; those checks subsequently PASS.
ExtractionSiteTest timeout attributed:5000 internal actions reached only
tick12338/first evening, with50stone already delivered plus retained cargo. Same
64-item semantic delivery assertion now uses two real canonical work windows and
a finite internal hang bound; focused rerun PASS71s. No product stall established.
Latest selected station/stock/catalog/specialization checks PASS23s and both main
modules compiled; these predate the latest claim-owner/cancellation additions.
Latest main module compilation PASS16s after those additions. No native evidence.
Compilation of frontier/adapter main+test/pilot sources PASS19s at that first
checkpoint; later focused frontier82 cases PASS35s (including architecture7,
HOT/COLD bakery, partial batches, labour, ruleset, ledger and new recipe/catalog
negative/ratio checks). No new native/graphical evidence or product-ready claim.
Latest station/stock/relation selection29cases PASS (its old extraction deadline
failure subsequently fixed as above). Adapter/frontier/pilot compilation and
guards PASS15s. Specialization + normal fixture registry + machine diagnostic
checks PASS34s, including no-operator bread advice. Full critical aggregate
first rejected an over1000-line pilot controller; ordinary menu actions/opening
now use the existing inventory helper. Aggregate94636 stopped/FAIL: a concurrent
native preparation recompiled active test classpaths, invalidating its later
NoClassDefFound results. Never compile against a running verification JVM again.
Five earlier native failures were classified: service fixture translated a chest
without its declared geometry; traffic test mutated cached observation within
the same physical turn; legacy withdrawal test inferred player custody without
a causal click witness. Service fixture corrected and all5 native cases PASS;
traffic correction passed aggregate2; retired withdrawal method removed as above.
Bakery empty-hand recovery
also omitted the station pending-effect fence; fixed, migrated retired processing
event tests to the actual station owner, all8 focused bakery cases PASS. Real
courier defect: food intent was filtered by the cargo owner's pre-interruption
safety hold, so movement could never reach its food checkpoint. Shared admission
now asks the exact movement owner first, then checks the retained prospective
checkpoint/meal opportunity. Existing actual-cargo interruption/resume and
ResidentActivity/ProductionStation selection plus guardrails PASS27s. No final
critical aggregate or connected graphical acceptance yet. Live R126 untouched;
goal ACTIVE.

Previous assignment: establish exact causes of Theo Wells/Owen Wood stalls and
repair shared excavation access and spatial courtesy; main alone, no subagents.
Live R125 read-only evidence: resident:6-10 Owen/job4 and6-11 Theo/job10 retain
EXTRACT/JOURNEY, zero labour/cargo/pending effect, native PATH_UNAVAILABLE at
supports(-80,59,-1)/(-80,59,4). Physical columns retain stone atY62 above two air
cells60/61; neighbours have supportY60. Repeated PATH_STALLED and courtesy
PLANNING_QUEUED precede this; one successful courtesy episode does not close it.
Source-proven: available-front wrapper omits clearanceTopY; base/terrace descent
cuts only landing standing volume, not swept step headroom. Known geometry also
omits undeclared step ceilings. Service destination calculation precedes physical/
passage eligibility and needlessly queues a global route for a local sidestep.
Scoped repair implemented and deployed R126: swept headroom/delegation + bounded
shared local route proofs and early eligibility; schema280 uses a fresh test world.
43 focused domain checks,30 actual native navigation GameTests and full adapter
gate721 cases(720 pass/1 skip) PASS; packaged artifact/guards PASS. Ordinary
graphical full-pack diagnostic confirms both named miners mine/unload/resume and
one real courtesy encounter clears without global planning wait. This is bounded
diagnostic evidence, not full deep-quarry lifecycle/HUMAN_CANDIDATE/M3 acceptance.

Previous assignment: triple minimum/target stone reserve. Deployed R125 with r8:64 ->192 items,
shared extraction/public trade target; batches remain64. Previous five accepted
shared navigation improvements remain included from R124 below.
Systemic slow chunk presentation and old Hearthvale stall reports remain context,
not a claim that this navigation cut closes every live report.
Stable container placement/cargo receipts, immutable geometry and batched initial
static/field knowledge fences are deployed as R123. Confirmed first Clearwater
loading improves31.014s ->5.984s in the scoped fresh-world native diagnostic;
remaining ~2s transition spikes and old Hearthvale service/navigation reports
are not thereby closed. Current live identity/receipt is at the end of this ledger.
Main alone implements.
Accepted available-front/mutable-surface mining cut is implemented and deployed.
Its exact Vera mining/unload/meal/resume HOT/COLD/restart cycle now passes the
checked-in native scenario below. Common Iris pose/support reconstruction repair
has native body-lifetime coverage. Tool goal marked COMPLETE after the final audit;
this is NOT whole-v3/M3/clean-room product acceptance or non-target expansion.

Implementation: /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror.
Git root is its parent; branch feat/baker-carry-orders-20260926.
Branch HEAD05868019: `feat: triple graybox stone stock target in pinned r8 profile`;
previous branch checkpoint is pushed. Current repair remains14 modified paths +
one new diagnostic scenario; no branch commit/push requested this turn.
Its prior treee4b2505a3c785e05217e09c73b99cd710c3774f4 was R125 source.
R126 is a private immutable candidate ref7a179f16/treecabf7824, not a branch push;
exact detached source and deployed checksum are recorded below.
Previous HEAD961e436f/tree1347bd957672423f2f89e3e0d1a530e0d972c35a was R124.
Previous HEAD6a31f9a6/R123 tree8ecd171d26ea3f68900a0e502883ab6799113018 is superseded.
Earlier user
checkpoint ba2fd9d5 preserves128 known quarry/custody WIP paths. No
subagents. First-field loading fault is scoped-repaired; remaining native
transition cost and old named worker reports still require source attribution.
Earlier broad tool goal
was cleared; the user also reported clearing this goal, but get_goal remained
ACTIVE and an explicit automatic continuation ordered pursuing its full scope.
Do not autonomously reopen unrelated SA, combat, hive, construction or geology.

Pack /home/rd/proj/minecraft HEAD4d5149973b2563c55deada9fc8c64d157982bfa1:
only unrelated .f0v-baseline/ untracked; unchanged. Original nested pale-mirror
retains23 unrelated WIP paths, untouched. Preserve both Git histories; no migration.
Governance retains its unrelated WIP plus the accepted architecture, extraction
contract and continuity updates. Historical evidence is not assignment authority.

## Implemented ownership and safety

- Shared bounded adjacent block fronts replace mandatory surface-to-floor cuts.
  Candidate interaction feasibility precedes quota. Generic working-surface
  transitions preserve local exit edges and reject removing occupied support.
  Fixed infrastructure and mutable natural terrain have separate stable IDs.
- Source history/depletion overrides old floor declarations. Physical projection
  and COLD knowledge share r7 natural geometry: three stone rises/six quarries.
  Reclassification requires the owner's exact SETTLED predecessor, preserves
  the actual block/preimage and uses one loaded/unloaded journal alignment.
- Ready alternative access proofs are collected independently through common
  PedestrianAccessSelection. No ready result with unresolved calculations means
  WAIT, not depletion; no new movement or planning authority is introduced.
- Independent miners retain exact job/tool/cargo parts through unloading,
  meals and common UAE resumption. Same-region pending block effects serialize
  non-replayable writes only; movement/labour/other regions stay independent.
  mutationAvailable is checked by adapter and reducer; pending receipts settle first.
- Common fenced RECONSTRUCTION accepts an explicitly retained spatial pose,
  not inferred standing support. One known same-column downward settling step
  requires owner permission, hard scope and actual placement clearance.
  Exact UUID survives; absence alone cannot grant birth, duplicates fail closed.

No construction, cave-ins, complex ore geology, forced outputs, silent quarantine
suppression or actor teleport/goal completion was added. Native tests declare
genesis inputs/history, never fabricate a mining/meal outcome.

## Verification and acceptance boundary

R115/R117/R118 focused extraction, geometry, body and witness checks are recorded
in the archive and reused only for unchanged dependencies. Current source review
rechecked their active callers and safety/replay boundaries.
R119 exact-ref XML remains available in its detached checkout:17 frontier cases
(source6/external4/architecture7) and45 adapter cases
(diagnostic36/budget1/witness7/codec1), zero failures/errors. Guards, NeoForge build
and packaged-JAR verification passed. Earlier full adapter gate:714 total,
713 passed/1 skipped; not a new full-gate claim.
Current native body log:
implementation/pale-mirror-neoforge/build/runs/frontier-v3-scene-game-test/logs/latest.log,
2026-10-12 16:11:35: all21 body-lifetime GameTests PASS. The suite includes actual
fenced unsupported-pose reconstruction and duplicate rejection. This repairs the
Iris class of failure, NOT a replay of the discarded old live Iris world.

New test-only quarry-front-vera profile keeps normal r7 genesis inventories,
geometry, actors, clocks and production planners; it declares extraction
permissions for resident:6-23 Vera Wells/resident:6-1 Theo Vale and Vera's
metabolism4000 before work. No jobs, meals, movements or resources are completed
by setup. Its dedicated initial-state/codec audit passed; the catalog's real
seed41 provider check also passed30s. Scenario seed validation now accepts exactly
represented integers (real seed20260918065) and rejects unsafe/fractional values;
one focused Node case PASS56ms. CompileJava/compilePilotJava/guardrails PASS11s.
The test camera's named-entity look now retains its focus through capture like
the existing coordinate look; runtime mining semantics are unchanged.

Latest declarative native receipt:
implementation/build/quarry-front-vera-cycle-current.json and adjacent .pmv3.jsonl.
Scenario tools/frontier-v3-test-pilot/scenarios/disposable-quarry-front-vera-cycle.json,
SHA256a5efc332a7c43cf0f15ffc85c077c2d58c4deb5fa69f38845e5dcf04b41aeb1e.
Working-content hash851ec95c971a1d26d9d8ae72055e8d9bfb1a0777a4093dca5ed5e7fe2f1c8933.
Run22e8b16a-b0ea-4067-b815-15a50c6034e1: PASS22 actions/5 assertions/2 frames,
278s total, ordinary creative client at20FPS on DISPLAY:0.
Disposable world v3-disposable_quarry_front_vera_cycle-3db5ab03; game25645,
graceful restart after action9 with durable-save/closed-port/reconnected-client
barriers. Exact-owned terminal cleanup closed the port; no test JVM remains.

Evidence: before COLD tick1271 Vera's job work:extraction-12 has1 carried stone
and0 delivered batches; peer has its own work6. Both workers/source regions
become COLD. By tick10029 Vera consumed food at7822, stored satiety1000 and mealNONE,
retaining extraction. In HOT her exact UUID4086114e-9c4c-3f6c-982d-ea330709394f/job12
persists: batch4 at10127 increases to5 at10438, then actual EXTRACT/LABOUR at10497.
Native job12 physical effect receipt at revision13838 follows the resumed labour;
peer independently reaches7 delivered batches. Quarry35 extracted/42 developed/
development revision8 shows newly opened fronts mined. Terminal tick10612 has
requiredConflicts0/inventoryConflicts0/sceneConflicts0. Main opened both PNGs:
initial frame is partly roof-occluded, final frame shows both workers and the
current pit/stone rise. Only the latter supports visible HOT-return evidence.
The continuous mandate's monitor is PENDING by design, not terminal mine exhaustion
or a full M2/M3 promotion. Completed cargo/meal/resumption subcycle is the claim.

Earlier native attempt8d5a2189 ended on an INVALID oracle: demanded adjacent-area
mining while only31/64 original blocks were extracted. It is NOT a pass or product
stall. Corrected scenario requires minedOpenedFront and fresh exact-worker batch
increase, never fixed net-stock or another worker's success. No confidence rerun.

## Historical R120b deployment and acceptance boundary

R120b installed/running in fresh frontier-v3-layout-r120-20261012 world,
seed20260918065/schema278/frontier-v3-quarry-graybox-r7.
Frozen source20d215515ea6d454f42eb2440a944c1e02663081,
treee450a13708c118733206d4e992e4440e1ab9cfb6:
 /home/rd/proj/pm-target-r120b.lyIdEw/source/pale-mirror.
Main JAR SHA512 (installed through checksum-pinned pack installer):
cd4626ee26b82584c1bed613155fc69488d5f66e002e09bb36b98863d970aea83f9a95a31a18a707ed1d9b6de49ddd31876dd4ca75c316014526265562baa285.
Visuals unchanged. Exact preflight/publish/install/post-start verification PASS.
MainPID839539/Java839563, startup1791814269,
invocation63de8c13773d4f5d878f73bfd7b30d9e. Artifact HTTP host stays running.
Old R119 world frontier-v3-front-r115-20261012 and frozen source
/home/rd/proj/pm-target-r119-final.wpk8Jz/source/pale-mirror remain for the
unresolved Theo/Iris reports. No world/evidence deletion or push.
Pack unchanged except ignored published artifacts; original nested WIP untouched.

Accepted cut is technically delivered with scoped native/restart evidence.
No user-facing whole-v3 milestone, performance improvement, old-world migration,
manual M3 acceptance or clean full core GameTest gate is claimed. Unrelated
historical hive-test/baseline debt remains outside this goal. Next work requires
a new user assignment, not another automatic proof campaign.

## New live report: slow Clearwater chunk presentation

After goal closure user reported Clearwater not loading, then confirmed it
eventually appeared, noticeably slower than before. The following initial
observations concern the retained R119 JVM585145/service585119, now stopped.
Player rd joined18:18:19, teleported140.5/68/-1.5 at18:18:32 (+05).
Server warnings18:18:55/18:19:23/18:19:50 report accumulated tick lateness
16.098/13.700/12.035s, not one measured single-tick stall. Later all49 checked
columns x5..11/z-3..3 are READY/presentationReady; current field/container checks
READY. Runtime stays ACTIVE, no required conflicts, no pending fast-forward.
This proves admission readiness, not when each packet reached/rendered on rd.

Bounded20s JFR retained at implementation/build/profiles/
clearwater-chunk-20261012-1825.jfr (actual18:22:51..18:23:11 +05).
653 Server-thread execution samples:212 contain regex compilation/execution;
most stacks truncate before caller,16 identify BlockExtraction.requireKey.
Nearest PM frames also identify ExtractionSiteState.validate39 and repeated
resourceSiteIngressMatches32. Read-only stacks confirm complete pre-WAL state
validation reaches geologicalExclusions -> ExtractionTerrainFacts.at -> newly
validated Block declarations; field demand scans retained ingress/cells each turn.
Eight static first-visibility mutations per turn remain the current ceiling.
These are evidenced cost centres/potential latency amplifiers, not complete
attribution of the earlier first-visit window or a measured speedup.
Network connection remains established; sampled GC max50.8ms, not seconds.
JFR recording ended, no extra client/server task launched. Next repair should
target repeated immutable validation/demand discovery and first-visit admission
without bypassing current-owner handoff or physical durability fences.

Source follow-up removes repeated regex compilation, caches exact immutable
terrain declarations/exclusion coverage, indexes field ingress by occupied chunks
and admits initial static mutations under the existing operational budget256/3ms
instead of the extra eight-cell ceiling. Focused terrain/first-visibility/field
and handoff checks plus guardrails PASS; no native latency/speedup claim yet.

New live reports: Theo Wells6-11 waits on a native-unreachable quarry station;
Rosa Baker6-2 escaped a pit near stairs after about a minute; two hungry reported.
At tick153851 Mila West6-13 retains32 wheat in job4 but its scene is CONFLICT:
cold-carried-hand-unwitnessed-item. Native NBT witness retains both wheat32 and
portable bread2; consuming food did not refresh that aggregate witness. Fix now
checks the named cargo account independently and refreshes after confirmed eating.
Iris Reed6-7 waits at a meal pocket for depot service, not lack of bread. Simulation
ticks/revisions continue and requiredConflicts0; not a global quarantine.

Accepted slot-layout repair introduces bounded FungibleContainerLayout preferences
on the exact ContainerRecord. Current confirmed bindings are captured before
container authority release; canonical quantities remain the sole stock truth.
Projection retains sparse placement and allocates only changed/new quantities;
the adapter uses that same domain image, not a second packing algorithm.
Schema278 uses the fresh deployment world above; old diagnostic world unchanged.
Current focused frontier aggregate208 tests PASS, adapter718 cases717PASS/1skipped;
single Gradle run3m33s. The earlier overlapping rebuild invalidated92 cases with
NoClassDefFoundError; the serialized corrected run is the valid result. Actual
body-lifetime22 GameTests PASS, including independent bread/wheat receipts and
body NBT retention. Reference-projection10 GameTests PASS after correcting the
capacity refusal to catch only the named CapacityUnavailable result, never all
IllegalArgumentException. Frozen R120 build/packaging PASS3m18s; R120b differs
only in the declarative withdrawal action, so its dependent implementation
coverage is reused. R120b guardrails/packaged-JAR verification PASS13s.

Native sparse-layout observation is retained under R120b build/
r120b-sparse-layout-restart.pmv3.jsonl and the adjacent failure bundle/world.
Ordinary player inserted bread into slots1/2, removed original wheat0 then bread1.
Remaining bread64 stays in slot2 after actual graceful restart (tick295/rev688);
both pre/post PNGs were personally opened and show empty0/1 with bread2.
This is observed physical/restart evidence, NOT a green aggregate manifest.
First attempt's oracle assumed genesis bread instead of wheat. Second reached
all15 actions/three captures, but terminal assertion15 had no diagnostic response:
open_container emits none. Stopped exact client832706, normal runner cleanup
stopped server835932 and both25645/25646 ports closed. Source oracle now asserts
the actual wait_until_diagnostic at14, preserving its same value and frame15;
no reassurance rerun. Working source differs from deployed snapshot only in
this diagnostic assertion. Do not manufacture a passed terminal receipt.

Graphical full-pack diagnostic11-action HOT/COLD boundary scenario PASS on live
R120b, manifestbuild/r120b-live-boundary-diagnostic.json, run9858f73f-5278-41cd-
942c-884475d09e2b. Terminal tick5211/rev8133 green, required/inventory/scene/
replica-custody diagnostics0. This is a diagnostic visit, not whole-product/M3.
Client20FPS exited; no task-owned client or isolated server remains. An external
exploratory capture occurred after return to overworld, so it proves no settlement
visual claim. User may need the published client update before reconnecting.

IMPORTANT remaining performance contradiction: fresh Clearwater teleport19:14:27
completed client visit19:14:59 (~32s), despite prior regex/terrain/budget patches.
Warnings2002/10980/2050ms are accumulated lateness, not individual tick durations.
Bounded20s live JFR retained at R120b build/profiles/r120b-live-boundary.jfr.
338 Server-thread samples: nearest PM KnownBlockExclusions constructor35,
FrontierRouteNetwork.compileSurfaceCells21, KnownPedestrianGeometryScopes
changedSupports12/refresh9, ExtractionWorkingSurfaces.at9. New native loading
cost remains open: inspect their real repeated immutable geometry composition/
invalidation callers before another client cycle. No measured speedup claimed.
Theo native path mismatch, Rosa trapping and Iris service-incumbent/exit wait
remain separate unclosed faults; a fresh world does not establish their repair.

## R121 loading correction in progress

User authorized checkpoint/continuation: branch commitba2fd9d5 above; no push.
Nine new implementation paths repair profiled repeated immutable geometry work:
one authored road footprint keyed by exact bootstrap/replacement declaration,
independent retained support components, scoped extraction query-footprint
invalidation, and a bounded64-entry append window for geological exclusions.
Exact append coverage checks reuse only the same validated bootstrap/lineage;
compaction and hydration still fully validate. Wire grammar/schema278 unchanged.
No custody, physical fence, unknown-geometry check, route availability or limit
was relaxed.59 focused frontier tests PASS49s; adapter compile/guards PASS.
Two initial added-test assumptions were corrected (detour overlapped an existing
road; initial worksite had no unowned standable contact), not product failures.
Frozen source8b082f03c5d83455b60178739561b851b547e63d,
tree635b0ee83c9c73032f4399030485ef9782a62d1d at
/home/rd/proj/pm-target-r121.XdSRz1/source/pale-mirror.
Frozen build/verifyPackagedJar/guards PASS2m59s; adapter718 total,717PASS/1skip.
Preflight/publish/checksum install PASS. Service restarted1791818759,
invocationa77a9df6bbb04021997cdc5d72c5d1dd into fresh same-seed/profile world
frontier-v3-geometry-r121-20261012 solely for first-visit latency diagnosis;
R120b world preserved. Main JAR SHA512:
f2effabe3b7edec734901d559120dcc6f92a02678036f3853420e8d3be3ceb1e2ff95e1a62de92feab7c9a7d54dedcf630475a38aa651da1eda4a0701e09d8fc.
Post-start verify PASS. Full-pack11-action boundary diagnostic PASS, terminal
tick3099/rev5968, required/inventory/scene/replica diagnostics0; client20FPS exited.
Receipt R121 build/r121-live-boundary-diagnostic.json. Actual first Clearwater
teleport20:27:29.854 completed client visit20:28:01.867 (32.013s); Ironmeadow
20:28:04.970 ->20:28:47.920 (42.950s). No latency improvement or whole-product
closure.20s JFR R121 build/profiles/r121-live-boundary.jfr has337 Server-thread
samples; repeated road compilation/exclusion copying no longer prominent, but
aggregate presence/reference validation and receipt scans remain hot. Source
shows static setBlock ingress submits one full durable canonical knowledge
invalidation transaction per unindexed baseline block, consuming the3ms first
visibility window after approximately one admitted mutation. Native visit PASS
is only the diagnostic boundary story, not process/render/M3 acceptance.

R122 coherent correction now implemented: registered native mutation owners
prepare one retained window of at most256 planned static writes. Geology validates
all exact baseline positions/revisions then forces one batch.v2 WAL intent;
per-block observations, worksite/field witnesses, claims/budgets remain active.
Yield cannot slide preparation one cell and recreate per-block transactions.
Rejected preparation publishes no prepared window/effect; intent gives no stock,
custody or mining permission. Schema279 explicitly rejects the previous fence
protocol; next deployment needs a fresh disposable world, R121 remains retained.
Focused43 cases PASS39s (frontier32 +adapter11), guards PASS. First guard check
found projector1003 lines; factored only the new intent translation into a
separate adapter boundary, guard now PASS. No observed speedup claim yet.
Frozen source4c0c14b0c01acb507e3a81e078b9e61a4154766d,
tree6c950adbdcc0cfd2f2e289d108223267f2fddae8 at
/home/rd/proj/pm-target-r122.KTIsPP/source/pale-mirror. Build/packaging/guards
PASS2m58s; adapter720 cases719PASS/1skip. Current-schema/payload ownership15
focused cases PASS12s. Broader catalog29-case probe found one unrelated existing
fixture gap: everyProcessDescriptorRoundTripsOneOwnedRepresentativePayload lacks
defender-equipment-return-visit representative; untouched source and registration
are already in HEAD. Do not label that broader probe green or expand hive scope.
R122 preflight/publish/checksum install/post-start verify PASS. Current service
invocation2cbaea63072d42f7831381b3f6c4ec79, wrapper1067338/Java1067365,
start1791819833, fresh worldfrontier-v3-fence-r122-20261012, schema279,
same seed/profile. JAR SHA512:
fa4e981d28506ee22e8ae1eac35a90af0fde6f11f2a2190d0d2dfce9997ae39a852b814c8ad7587822366e0b286d9bbf3ae98fd841b19736d2944c9472eb669f.
Full-pack11-action diagnostic PASS, receipt frozen build/r122-live-boundary-
diagnostic.json, run4819308e-8df8-43ac-a245-b25fbdbd7acd; terminalrev2671/tick2032
green, no required/inventory/scene/replica diagnostics; client20FPS exited.
First Clearwater teleport20:45:01.106 ->visit completion20:45:33.125 (32.019s),
but Ironmeadow20:45:36.130 ->20:45:37.138 (1.008s vs prior42.950s).
This is one diagnostic comparison, not an aggregate benchmark/M3 claim.
IMPORTANT correction: visit completion is AFTER ReceivingLevelScreen disappears,
not the timestamp of actual chunk packet receipt. Three virtually exact32s first
dimension visits now suggest loading-UI fallback: inspected vanilla screen has
a30000ms safety-close, while LevelLoadStatusManager waits for load-start game
event and then compiled player section. Do not attribute that interval wholly
to projection or claim first-chunk improvement. R12220s JFR retains223 server
samples with fewer aggregate validation frames; actual first-visit UI state is
the next unknown, not another speculative terrain edit.
Development-only bounded64-record read-only FrontierV3PilotLoadingObserver under
src/pilot separates received chunks, compiled sections, camera and loading UI.
Already-current R122 check PASS: build/r122-ready-world-loading-probe.json,
run72812968-59df-451d-a130-22955c879293; client exited. Clearwater packet arrived
~2s after teleport, but compiled section/UI completion took9.003s overall.

Fresh same-artifact/same-seed R122 probe world frontier-v3-fence-probe-r122-20261012
isolated the cause. Service wrapper1086648/Java1086695, start1791820370,
invocationf884af29cd024af9a26c4856510dd6f7; post-start verification PASS.
Teleport20:54:15.168, centre chunk received20:54:17.217. Three bounded snapshots
at20:54:17/25/32 show adjacent chunks7,-1 and8,-1 STATIC_CURRENT but withheld
specifically by site:7-wheat-field field_initialization. Client neighbour mask502
confirms those exact two chunks missing. Mask511 only20:54:44.181; compilation/UI
complete20:54:46.182 (31.014s). This is field-initialization throughput, not a
Sodium attribution or permission to skip readiness. Manifest implementation/
build/r122-fresh-world-loading-probe.json, runc126292b-fd09-47d8-8022-79ca6b71cca9,
11 actions PASS, terminalrev3023/tick2367 green; client exited.

R123 changes only first field presentation: operational budget capped256/5ms,
not eight-cell growth/work cadence; exact retained predecessor range remains
durable before writes. Both production initial-field callers require registered
cross-owner planned-write preparation, including recovered/failed ranges; no
implicit permissive production fallback. Immutable projection-image proof is
lazy on its exact witness, avoiding a full-field scan on every cursor advance
and avoiding new scans on ordinary growth witness updates. Growth/work/activation
and chunk handoff semantics are unchanged.39 focused adapter checks PASS11s,
compilePilotJava/guards PASS;17 field-turn native GameTests PASS33s, including
failed preparation before any soil/crop effect and persisted recovery.
One initially added JVM-only test attempted Minecraft Blocks before bootstrap;
removed that invalid layer and exercised the real fence in the existing native
case. No product failure or timing assertion was suppressed.
Frozen R123 sourceaa6ce61fac59c9bb3ff76125e289c55d5af459c8,
tree8ecd171d26ea3f68900a0e502883ab6799113018 at
/home/rd/proj/pm-target-r123.S0Jwtl/source/pale-mirror. Build/packaging/guards and
compilePilotJava PASS3m1s; full adapter720 cases719PASS/1skip. Private branch
commit6a31f9a6b4411d8cae433e7cdacf16ec8411bb6f has that exact verified tree.

## R123 loading result and shared navigation implementation

New assignment after R123: main alone implements five accepted shared pedestrian
navigation improvements: scope-aware native search; transient traffic versus
persistent obstruction; bounded reuse of HOT path/nearby-body calculations;
known-geometry edge clearance beyond endpoint grade; actual cache-hit work
accounting and region reuse. No block destruction, new crowd engine, multi-level
world representation, hive breadth or new goal requested. Preserve exact UAE/body,
hard scope, unknown knowledge, receipts and HOT/COLD authority. Source review first,
focused changed-boundary tests then relevant native navigation checks; no repeated
unchanged acceptance campaign or numerical TPS claim without measurement.

Five-point navigation cut implemented, main alone:
- Native scope-constrained fallback searches legal alternatives instead of treating
  one forbidden shortest path as no path. Its result still enters common live-body
  avoidance and retains the54-node/4096-expansion native bounds; no chunk tickets.
- Common traffic observation distinguishes coflow/headway, short crossings and
  persistent/opposing obstacles. Crossing waits are bounded20 physical ticks;
  persistent obstruction retains common replanning/courtesy and no fake progress.
- Volatile per-body path proofs reuse exact coordinates/scope and suffix distance;
  native in-place node edits invalidate them. Next two nodes and destination still
  reobserve loaded chunks/fluids; native collision and exact execution permission
  remain authoritative. Same-turn nearby-body queries are shared across consumers.
  Cache values weakly reference the world; they do not pin discarded worlds/bodies.
- Known geometry has one adult-pedestrian step-edge clearance query, used by region
  components, portals, refinement, hints, retained routes and local placement BFS.
  Independent checkpoint lists are not wrongly reclassified as adjacent routes.
- Regions retain bounded edge bitmasks. Cache-hit work is counted as lookup, not a
  fresh build; construction and refinement have distinct work costs. All admission,
  dependency/revision and memory bounds remain enforced. Added edge checks change
  BUILD_WORK/MIN_SLICE_WORK accounting, not an assertion of unchanged numeric caps.

Verification2026-10-12:67 focused frontier cases PASS;13 focused adapter cases PASS;
29 real Minecraft local-navigation GameTests PASS (21:35:58-59+05), including actual
longer scoped movement and path-edit/fluid invalidation. Native fixture initially
lacked production ground-contact refresh before direct native path creation; fixed
the fixture, not terrain policy. A cache-work assertion exposed conflated refinement
cost; production accounting was corrected, not the assertion weakened.
Final adapter build/packaged-JAR verification/guardrails PASS2m50s;721 adapter cases,
720 passed/1 skipped,0 failures/errors. Canonical architecture validator and
git diff --check PASS. Native runner shut down gracefully; no test JVM remains.
No graphical-client/whole-v3/M3 acceptance or measured TPS improvement asserted.
The initial source checkpoint had no commit/push/deploy; R124 delivery below now
supersedes that state. Pack repository and original nested source remain unchanged
with their existing WIP. Dense-body MAX_BODIES256 behavior under the wider native
query remains untested; do not claim universal absence of navigation regressions.

Preflight/publish/checksum-pinned server/client install/post-start verify PASS.
Live fresh world frontier-v3-field-loading-r123-20261012, seed20260918065,
schema279/profilefrontier-v3-quarry-graybox-r7, Java22/C2ME-disabled/view8/sim6.
Service far-frontier-v3-live.service, wrapper1121459/Java1121483,
start1791821379/invocation5c61626230fa4ff19be466a9c34bc19f. Main JAR SHA512:
aceca1b695f8ab127ad252c8be090deb6e007e29cc898e67e21199a2c7acffefc1e487c5d7531e705b3f57f54ffd8211af01bb7deb0dc8c24d3af4f2c7312391.
Visuals unchanged. Earlier R122/probe/R121/R120b worlds retained; no deletion.

Frozen build/r123-live-boundary-diagnostic.json and linked trace PASS11 actions,
runb9878608-ba03-4bfa-aba4-7d8cfd58f787. Fresh Clearwater teleport21:10:53.947,
all nine near chunks received21:10:56.014, section compiled/UI gone/visit complete
21:10:59.931:5.984s vs prior fresh31.014s. Thus the adjacent field initialization
hold is removed, not merely hidden by a loading-screen change. Remaining ~3.9s
between near-chunk receipt and render/UI compilation is not attributed or closed.
Ironmeadow/return are packet/pose diagnostic evidence only: same-dimension visits
can complete before section compilation, no visual/M3 claim. Terminalrev1625/
tick1608 green, required/inventory/scene/replica diagnostics0. One accumulated
2378ms/47-tick warning occurred during rapid settlement transition; no quarantine.
Later HOST_TICK max909.7ms since start also remains an unresolved peak. A sampled
empty-server tick query0.3ms is NOT a loaded TPS benchmark. Field physical journal
has18 durable sequences/forced groups after both visits, queues0; this is a
current diagnostic observation, not an aggregate I/O speedup benchmark.
Client20FPS exited normally; no task-owned test/client JVM remains. Live server
and artifact host remain running. Pack only unrelated .f0v-baseline/ untracked;
original nested checkout23 unrelated WIP paths untouched. Implementation clean,
governance's existing WIP plus this ledger/performance-note edits retained. No push
at that R123 checkpoint; superseded by the explicit R124 delivery below.

## R124 deployment (2026-10-12, superseded by R125)

User explicitly requested commit, push and deploy. Commit961e436f678e4f74aa86bfd5bcaed8eb49acc54d
is pushed to origin/feat/baker-carry-orders-20260926; ls-remote confirms exact ref.
Frozen clean detached source /home/rd/proj/pm-target-r124.oD4shH/source/pale-mirror,
tree1347bd957672423f2f89e3e0d1a530e0d972c35a. Frozen jar/verifyPackagedJar/guardrails
PASS12s (four compile tasks reused content-addressed Gradle cache); unchanged
source test evidence above reused, not rerun or mislabelled as fresh acceptance.
Pack validation, detached preflight, atomic artifact publication and root
checksum-pinned installer PASS. Main JAR SHA512:
bbccff3271cbfe0036806d42cdd02c5ffe4774b43a4066fec400f8ae3441e441b2c159ed9b31adbd0b680c111262743aca9d91114f05078bb47b1c7e273340e4.
Visuals unchanged. Same schema279/r7 world frontier-v3-field-loading-r123-20261012
retained, seed20260918065; no deletion/reset or datapack/profile changes.
Service far-frontier-v3-live.service stopped via systemd and recreated21:54:44+05;
wrapper1207681/Java1207713, start1791824084,
invocationea45dc46916a48c1a4c51ca3889a8e27. No graceful-save receipt is asserted
for the systemd stop; old process and socket were confirmed absent before install.
Fresh Done21:54:54 and Frontier runtime recovery/start21:54:58; post-start verifier
PASS, port25565 and installed/hosted checksums match. First verifier invocation
preceded socket readiness; rerun after actual listening/startup evidence passed.
Fresh log has no ERROR/new quarantine/keep-up warning at this bounded startup check;
unchanged optional-mixin class warnings remain. No whole-product, loaded-TPS or
graphical acceptance claim. No test client started. Implementation clean; pack
only .f0v-baseline/ untracked; original nested23 WIP paths untouched; canonical
governance pre-existing WIP and current documentation retained separately.

## R125: three-stack stone reserve (2026-10-12, superseded by R126)

Balance-only profile frontier-v3-quarry-graybox-r8 keeps the previous profile
schema24/geometry, worker counts, labour time, haulBatch64 and all non-stone policy.
Extraction reserve and PUBLIC_SETTLEMENT cobblestone target both become192 instead
of64; algorithms unchanged. R7 remains exactly pinned for recovery, never silently
retuned. Same world storage schema279. Generic immutable withReserveItems replaces
only its declared quantity.22 focused ruleset/extraction demand tests PASS33s,
including192 fulfillment/withdrawal, consumption/reopening after codec recovery
and old-profile/digest rejection. Packaging/guards PASS; detached rebuild PASS11s.
Commit05868019d9ec4ce2a1ffde7eb994544bcbb2f9a2 pushed and ls-remote confirms exact ref.
Frozen clean source /home/rd/proj/pm-target-r125.02rehD/source/pale-mirror;
treee4b2505a3c785e05217e09c73b99cd710c3774f4. Main JAR SHA512:
e47018f2771aa90e80bb00eb7ee606ac6c5ad5c45c63393353261dcc8c1be9079caa5bf15566bc3a811a8d343ff35bfe40e248d737a290e4ce2715481f67260a.
Visuals unchanged. RCON save-all flush and stop accepted; final All dimensions are
saved and closed game port confirmed before install. Previous R123-world retained.
New disposable world frontier-v3-stone-reserve-r125-20261012, seed20260918065, with
pack's exact required graybox datapack, JVM selectorr8. No worlds deleted.
Detached preflight/fresh-world check, atomic publication, root checksum installer
and post-start verifier PASS. Service wrapper1250254/Java1250281,
start1791825480 (22:18:00+05), invocation754f9cae14094ae6b67c22bf344ab2ed,
Done22:18:11/runtime started22:18:14. Live read-only operator status:ok/rev703/tick637,
366 residents/12 sites/0 active scenes, calendarMinecraft tick637. No new startup
quarantine/ERROR/keep-up warning; no graphical or loaded performance acceptance.
No test client started. Source clean; pack only unrelated .f0v-baseline/ untracked;
original nested23 WIP paths untouched; governance unrelated WIP retained separately.

## Current R126: excavation access and local courtesy (2026-10-12)

Actual R125 columns(-80,59,-1)/(-80,59,4) retained a stone ceilingY62 above
airY60/61; the neighbouring supportY60 requires this swept headroom. Wrapper
clearance policy was lost, default descent cut only standing volume and known
geometry omitted undeclared step ceilings. Shared planner now enforces minimum
swept adult clearance during admission/replay, propagates strategy policy and
budgets actual added resource cells. Known geometry retains known solid step
ceilings and invalidates their observations; unknown blocks are not invented.
Service destination selection first uses bounded shared known local connectivity
and physical/passage eligibility; wider requests retain serial cooperative waits.
No movement/cargo owner, mining cadence or stall timeout was changed.

Final focused43 domain/replay/negative checks PASS;30 native local-navigation
GameTests PASS including actual refused roofed descent and same-body walk after
clearance. Full adapter721 tests(720 pass/1 skip), build/package/guards PASS3m11s.
Earlier attempts exposed obsolete exact-cut/query-count expectations and a native
fixture scope lacking intermediate descent height; fixed modeled assertions,
not product timeouts. Private exact candidate7a179f16b5915c5e9ca7fc9c4a6c84119e222344,
treecabf7824f0a4f4b6de99797df5ba9ac01bc074bc, detached source:
/home/rd/proj/pm-target-r126.B8OdXs/source/pale-mirror.
Frozen jar/package/guards PASS14s; no source-test rerun for unchanged dependencies.
Main JAR SHA512:
9681e761933952b00dc66e9f463cb499651c976ce277a97dab69eff3ae765b559965fa98c0e8a7bb421479b936454ff40c89162357d19958fc5eb28f6752f97f.
Visuals unchanged. RCON save-all flush/stop and All dimensions saved/closed game
port confirmed before installation. Old R125 world retained for exact diagnosis;
no worlds deleted. Fresh world frontier-v3-quarry-access-r126-20261012,
seed20260918065/schema280/r8, exact required datapack. Preflight/atomic hosted
publication/checksum installer/post-start verifier PASS. Service wrapper1415034,
Java1415063/start1791827544(22:52:24+05),
invocationc14d6de3457043918883700423d57a29; Done22:52:35/runtime22:52:38.

Checked-in live-quarry-miner-access-diagnostic.json passed102s with one ordinary
full-pack graphical client20FPS/privateXvfb:98; receipt
implementation/build/r126-miner-access-diagnostic.json and adjacent trace,
run17b7e84f-8017-44f9-9cba-bd40fcf8e00f. Two linked frames inspected; quarry and
workers visibly present. HOT snapshots tick1148/1564/1971/2374:extracted2/8/13/16,
both exact worker revisions3 ->15, Theo delivered1 batch/Owen2. One route stall
at22:54:09.073 was followed by Theo's YIELD09.228/PARKED09.423,
Owen ARRIVED09.675, release09.723, Theo ARRIVED10.074; no PLANNING_QUEUED.
Final summary green/0 inventory,scene,required,custody conflicts. This diagnostic
has no semantic progress obligations or whole deep-development terminal assertion:
do not promote it to formal HUMAN_CANDIDATE/M3 or no-stall-at-any-scale evidence.
Disconnect produced Connection reset by peer, not server quarantine. Task client
1417012 and private display1416569 confirmed exited; live service remains active.
Pack remains only unrelated .f0v-baseline/ untracked; original nested23 WIP
untouched. Working implementation repair+scenario and unrelated governance WIP
preserved; no user-branch commit/push. Update the ordinary client via updater for
the newly published main JAR before testing this new schema/world.
