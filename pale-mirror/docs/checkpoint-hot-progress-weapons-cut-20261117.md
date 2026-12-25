# HOT progress and guard weapon self-supply (2026-11-17)

User scope: audit analogous HOT movement waits, repair the shared causes, then
connect economic self-supply of guard weapons. Hive, scheduler replacement and
trade remain excluded. No new inventory, movement or production authority.

## Retained counterexample and connected source map

R73 capture `7b980337-4368-4d29-9ad3-8bce1f22a430`, events at
`build/ammunition-r73-20261117/runtime/debug/pale-mirror/activities/activity-82bc0113-e482-4f05-93dd-311c3992b4f3.jfr.events.jsonl`:
guards resident:1-16/22/28 repeatedly approach4096 visited nodes and start over
without body displacement. Actor22 stays3570.5,72,2313.5 while seeking equipment
at3558,69,2342. Repeated native searches also appear for meals (1-8/19/21/36)
and production (1-9); the sample alone does not establish the cause of every
wait. Field workers1-7/25 move, including after recorded courtesy waits.

Reachable shared boundary:

1. `OwnedGuard.navigate` and `OwnedActivityNavigation` (meal, production,
   cultivation, forestry, extraction, clinical) capture their own admitted
   activity/body and pass its goal through `GoalNavigation`.
2. `RouteNavigation` selects known route detail and local legs. Previously every
   destination inside the54-node query radius was attempted directly first,
   even across floors or where the actual building detour was longer.
3. `MinecraftGoalNavigation` retains service-station selection across pending
   native queries. `NativePathPreparations` fairly advances discardable searches;
   `PedestrianTraffic.progressQuery` consumes a finished result.
4. On failure, `retry` initially hid the finished result as IN_PROGRESS. After
   the20-tick backoff the next cooperative query started before BLOCKED was
   returned. A slow negative query could therefore restart indefinitely without
   notifying `RouteNavigation.refineLocalRefusal` or the goal owner.
5. Courtesy uses an independent probe purpose and retained selected candidate;
   pending is not a negative result. Current endpoint occupancy and block
   clearance are rechecked before movement. Those mechanisms remain shared.
   The unused parking probe entry has no reachable production caller; it is
   not evidence of another observed resident stall.

Correction: finished native failures return their typed BLOCKED outcome
immediately; retry backoff throttles another query, not outcome delivery.
Known route detail supplies local legs for approaches longer than12 Manhattan
blocks. Short probes and physical-only callers keep direct native navigation.
No teleport, invented arrival, relaxed collision or task-specific mover.

## Weapon dependency and return boundary

`OwnedGuardEquipmentDemand` reads independent economy/security publications.
Funded guard places (bounded by security policy) and retained non-returning
appointments declare MELEE/CROSSBOW capability requirements. Vacancies generate
demand before a weapon exists. This adapter owns no stock target or work order.

`OwnedManufacturing.Input.calculate` includes those needs alongside field,
forestry and mining tools in both passes of the existing production calculation.
`OwnedProductionDemand` accounts for exact stored/carried items and retained
production promises once; chooses existing manufacture or free same-item repair;
and propagates metal/timber/textile/fuel shortfalls to existing resource owners.
Station completion creates an exact equipment owner with existing security
permission. Household output transport returns it to declared storage before
ordinary economic recruitment/pickup. No fabricated guard or production result.

Security recall previously considered staffing/source loss but not a settled
unserviceable weapon. The same return/release chain now accepts that reason.
It requires the exact current loan and no pending native consequence. Current
response and retirement checks remain. A security change reconsiders a retained
maintenance need; no new timer, stock owner or equipment-service domain.
Existing production repairs only an available free target, never a guard loan.

The economy graph exports `need:guard-weapons`; missing security/economy
publications remain UNKNOWN. It remains advisory, not a second demand solver.

## Verification boundary

`build/hot-progress-weapons-20261117/navigation-check.log`: focused native-search
and route unit checks plus compilation/style passed. `native-navigation.log`:
three actual GameTests passed, including immediate negative-result delivery,
cooperative wall/rise traversal and changed-endpoint/current-pedestrian checks.
These are component checks, not geographic resident acceptance.

`weapons-check.log`: missing funded weapons, stored/carried coverage without
duplicate equipment, and repair of an unserviceable returned exact sword passed
with existing demand/graph checks. `weapon-return-check.log` checks the actual
Drools admission of last-use withdrawal after native closure, unknown resource
refusal, retained loan/return and existing source-egress cases.

Native candidate and ordinary MAIN deployment remain to be recorded below.
Pilot-only `weapon_supply_input` declares finite ingots16/cotton32/log32/coal32,
arrows32 and one249-damage sword. It supplies no usable weapon, appointment,
worker, manufacture/repair outcome or journey. This basis isolates downstream
weapon integration; earlier actual mining/smelting provenance is retained in
the self-supply cut, not reproved by injected ingots.

R74 source8cc061520/fresh namespace de4f8e33-6804-4e63-afff-03c71c49f146:
initial HOT ran42seconds, then stopped deliberately because the new graph facts
contained EquipmentDemand.Optional, which Gson cannot reflect through Java's
module boundary. This was an export failure, not a resident failure. Preserve
capture233601fe-423e-439b-a563-4bf691d796a4 and early actor under
build/weapons-r74-20261117. RegionSTOPPED/tickets0/bodies0/SAVED; native stop
saved all dimensions/quiescedpending0/JVM0; eight frozen roots unchanged.
Use plain diagnostic rows and test the actual file writer with a published,
nonempty guard need. No opening java.util, generic serializer or runtime patch.

## R75 second counterexample: decision preparation, not physical walking

Sourceae792d437, freshweapons-r75/namespace6c3b7ea6-c429-4676-8a9f-ba4857d2bc5e.
HOT capture dc5c298d-5b3b-4402-9bde-7b97fc0abed2 lasted492s/11842events.
Cotton-thread production and actual worker/farmer/forester walking were observed;
no guard weapon completion or pickup was proved. Production9/27 remained in
material-route preparation while native geometry publications kept changing.
Snapshots/current-resident files and graphs are under build/weapons-r75-20261117.
The read-only observer initially read an asynchronous export directory too soon;
it was resumed after waiting for the actual file, without changing simulation.
RegionSTOPPED/tickets0/bodies0/SAVED, all native dimensions saved/quiescedpending0,
JVM exited11:04:38UTC, pairedcapturestop-1794913479-8a91a3f9. An exit-root rehash
was not recorded before the subsequent intended build; no R75 exit-hash claim.

Connected audit found global-observation cancellation in positive preparation:
production, common supply, fuel, meals, cargo, patrol/search/ranged/melee advice,
and guard exit/courtesy. Forestry reset its contact index; field work rewound its
candidate prefix; mining retired still-valid completed route reads. These are
reachable source-level progress defects beyond the earlier native-result bug.

Corrections retain the business cursor and wait identity while existing CPU
slices adopt the latest immutable geometry. The same regional route planner and
calculation-memory fences decide route reuse/rebase; no new scheduler, persistence
format, global revision or reactive manager. Contact algorithms rebase their view
without rewinding columns/candidates, and recheck a chosen contact. Negative
results still expire on changed inputs. Supply selection does not cancel for an
unrelated actor's stock change; before returning advice it checks the selected
source/account/lots and actual free pocket against the current owner publication.

These preparations select work/endpoints; they grant no movement or resource
consequence. Existing independent-owner ingress, native collision and COLD
trajectory preparation remain the effect boundaries. In particular,
OwnedBodyTravel's fresh-route checks are retained. Body placement already adopts
completed advice before refreshing and rechecks the actual native path; it needed
no change. Guard employment already retains its private candidate cursor while
refreshing geometry; the audit reused that pattern.

New interaction-scan regression replaces the immutable view between every small
slice, checks an obstacle introduced ahead, and verifies no scanned column is
replayed. Existing cooperative route/read-memory, preparation-phase, route,
post-rotation, architecture/style/compile/package checks passed in
preparation-refresh-check.log. Complete native progression remains to be checked
on the corrected fresh candidate; the above R75 result is a counterexample, not
weapon self-supply acceptance.


## R76: preparation now advances; weapon recipe seam remains

Sourcebb4561769, fresh namespace158d4b0c-302b-4dc4-a753-69958b269687.
Capture9fe71a67-86cf-410f-b52c-5ca7c23ef734 covers296s HOT/5764events.
Both formerly unassigned production workers9/27 obtained ordinary jobs, took
materials and walked to their workshops. All8 actors with native body samples
changed position; this does not measure every idle resident. Confirmed14resource
transfers,13felled logs,17tilled/16planted cells and2station transformations.
No holes/JFRloss/producer errors/duplicate or conflicting effects. Retained route
waiting still takes noticeable cumulative time; this run is evidence of progress,
not a claim of uniformly fast movement or completed guard equipment approach.
No usable weapon/pickup was produced before the deliberate stop.

Actual recipe graph/source exposed another blocker: crossbows accepted only oak
planks, while this settlement has spruce. Natural timber content now declares an
explicit native-backed crossbow variant per supported non-oak species, matching
its existing plank/stick family. Native compiler restrictions remain unchanged.
Equipment choice must use the same admitted production alternatives as its chain
allocator; otherwise it compared an excluded recipe's absent valuation. The
parameterized demand regression supplies only each of7species and requires a
ready weapon request; it found and now covers that genuine null-cost defect.

Focused demand/ranged-manufacture/style/main+pilot/JAR/package checks passed in
native-timber-final-check.log. The broader NaturalWorldProfileTest run also hit
its old fixed base-r38 SHA assertion (expected82324e..., actual20eea...); neither
base-r38 declarations nor that historical test were changed by this timber cut.
Do not claim that broader suite green or refresh its literal as a feature test.

RegionSTOPPED/tickets0/bodies0/SAVED; saved all dimensions/quiescedpending0/JVM0
11:34:36UTC, pairedstop-1794915277-149a7eed. Eight frozen roots rehashed unchanged
BEFORE further edits/builds. Receipt build/weapons-r76-20261117/evidence.json.

Next pilot basis isolates weapon execution using finite iron16, sticks16,
spruce-planks4, string4, coal32 and arrows128, alongside cotton32/logs32 and the
same unserviceable sword249. Existing timber/textile/ammunition provenance is
reused rather than replayed. No usable weapon, appointment, job, route or output
is forced. MAIN gets none of these pilot additions.

## R77: species-backed weapon job, remaining route wait needs attribution

Source34ab2fa4f, fresh namespace and capture in build/weapons-r77-20261117.
The600sHOTwindow created an ordinary make_crossbow_spruce job without weapon
injection or forced worker/appointment; it did not finish a weapon/pickup.
It also made textile intermediates/bandages. Offline read-only demand probe
with2/4/6funded guards returns the expected1+1/3+1/4+2ready melee/ranged orders.
The earlier textile choices are not evidence of a permanent weapon-demand break.

Region expired normallySTOPPED0tickets0bodies/SAVED, native save/quiesced0/JVM0
11:53:54UTC; pairedstop-1794916434-8ece9f8f, eight frozen roots unchanged before
further edits. The unchanged world must not be reused on changed code.

R76 queued-phase totals include actual continuous spans: resident27 ticks1349
to2933(79.2s), resident13 ticks828to2287(72.95s), resident10 ticks3574to4453
(43.95s). This remains an unacceptable delay needing attribution. The common
PLANNING_QUEUED reason covers active computation and buffered publication.
There is a source-reachable backward-view invalidation in synchronizeScope:
an older adopted knowledge view may rebase/cancel another demand on a newer
view; current trace does not prove it caused the measured span.

The existing inspect planning vocabulary now exposes the existing cooperative
planner's bounded active/waiting/work/restart/publication counters plus8recent
incompatible-view invalidations (diagnostic version hashes, never authority).
It performs no route query or wake and introduces no second scheduler/trace.
Use two cuts to distinguish computation from cancellation/publication pressure
before choosing the remaining repair.

## R78: exact remaining boundary and shared delivery correction

Sourced07597a37, captureee71bd5d-b19d-48ef-88b1-3f745052c0ba,283sHOT.
The new planner cut at tick2300 shows resident27 WAITING/PLANNING while
pending/inFlight/deferred/awaitingPublication are all0:170completed searches,
148ready-result invalidations,0search invalidations,0protected results.
This discriminates lost ready-cache delivery from slow or cancelled pending
calculation in this run. Backward-view search cancellation remains reachable
but was NOT the observed cause (0search invalidations).
RegionSTOPPED0tickets0bodies/SAVED, all dimensions saved/quiesced0/JVM0 at
12:04:06UTC, pairedstop-1794917046-1af64b51, frozen8exitPASSbeforefurtherbuilds.

HOT RouteNavigation previously performed unretained queries and applied the
same20tick retry timer to PLANNING. Other geometry publications could evict a
completed result before its caller polled again. It now reuses the existing
PedestrianPreparationWaitIndex/read-memory/ready continuation: BODY is an
explicit volatile execution address; key includes world, physical incarnation,
activity generation and exact MovementOrder. Current origin/knowledge and body
permission still gate consumption; completed route advice still faces native
collision and semantic arrival. No new movement executor or persistent state.
Goal/body release removes the subscription; short direct-native attempts retire
an obsolete route wait. Only actual completed negative results keep retry backoff.

The existing wait index now addresses subscribers by PedestrianDemandKey rather
than scanning all waiters per change, and its bound scales with declared actor
capacity (4slots/actor) rather than crashing at64waiters for an entire world.
Existing regional-read/cancellation/shared-result tests are reused; added actual
128physical subscriber retirement/replacement case and body/generation/world-key
counterexamples. Focused checks passed in hot-route-delivery-final-check.log.
Native progression and guard weapon pickup still need the corrected candidate.

## R79 accepted HOT delivery and weapon supply cut

Mechanicalsourcee31677235, freshnamespace89bf6fbc-8910-4aa6-a339-1ecf85bb9c0e,
captureff5211c1-d394-479b-b677-81e2e9de91b0/14739events/1127.8sHOT.
Longest completed continuous routePLANNINGinterval22ticks(1.1s), compared
with79.2s/72.95s/43.95s inR76. Intermediate nativepathwait maximum24ticks.
The capture has no sequence holes/JFRloss/producer errors/duplicate/conflicting
effects. This is the bounded geographic cut, not a universal latency orscale SLA.

At tick19839 the real HOT forge emitted STATION_MANUFACTURE/APPLIED,
operationproduction:owned-resident-1-15-5, recipepale_mirror:make_crossbow_spruce,
outputlot:production-resident-1-15-5. Inputs were2iron,1spruceplank,4sticks and
2string from actually produced lot:production-resident-1-27-1 (so textile output,
not just the arranged string, entered the weapon). Ordinary output transport
returned the exact weapon to depot slot20. Security economically appointed
resident:1-16, reserved that exact weapon and performed its native approach.
At tick22448 the recipient is ON_DUTY/WATCHING with guardMethodCROSSBOW,
guardNativeWeaponCurrenttrue, inputEquipmentCustodyACTOR,
inputEquipmentNativeBorrowerHandCount1, no transfer pending, and the exact
manufactured ID. It reached its post and continued patrol. Entire approach and
production ran HOT20TPS; no COLD-arranged arrival or player/actor teleport.

This accepts the shared weapon manufacture->storage->economicappointment->
HOTapproach->nativehand chain. Melee manufacture and returned-weapon repair use
the same existing exact output/maintenance owners and have focused demand/last-use
recall checks; this run is NOT a native claim for every weapon/repair branch.
Earlier ore/smelting/timber/clinical/ammunition cuts supply unchanged upstream
evidence; finite fixture inputs are explicitly not proof of raw-input production.

RegionSTOPPED/tickets0/bodies0/SAVED, all native dimensions saved, quiescedpending0,
JVM0at12:33:22UTC, eight frozen roots rehashedPASSbefore further edits/builds.
Pairedstop name and exact hashes/events/recipient snapshot are in
build/weapons-r79-20261117/evidence.json. No gameplay source changes after this
accepted candidate; subsequent documentation only preserves the result.

## Ordinary MAIN adoption

Published/installed PM SHA5127a52fa11fd2f465c1d9db80da0015492aa44e57e89d9e486d3ed71e3e1e056c6cd26b11b6395adaec6673e3fecf92f490a404c9e87073115fab97a09a36f188f.
Visuals byte-identical2fd468cb...; pack181indexedfiles verified.
Freshnatural-weapons-seed140-20261117/freshDBpm_main_weapons_20261117,
ordinary full-packJava22/heap2..6GiB/MemoryMax9GiB; no pilot inputs/flags.
Initial prehook rejected an open-access bootstrap before JVM start; existing
checkpoint.py requires closed empty-whitelist genesis. The normal closed first
startup then saved all worlds/quiescedpending0/JVM0 and pairedcapture
stop-1794919213-74ed92ebPASS. Original access restored; final ExecStartPre restored
that pair, actualDone/REGISTERED/listening25565/JARchecksum/deployverifyPASS.
Finalserviceinvocation2d9f07bf35694f27be09accb1065beb4,59independentresidentowners
recovered/failed0; homeStockReadytrue; ordinary fresh graph need:guard-weapons
CONNECTED4melee2crossbow. No artificially stocked or appointed guards in MAIN.

build/main-weapons-20261117/deployment-receipt.json owns exact startup, source,
artifact, checkpoint, access, graph and service facts. Final documentation-only
descendants change no loaded or packaged gameplay bytes. Source checkout clean;
outer pack retains its pre-existing index.toml/pack.toml/deploy-verify.sh changes
and.f0v-baseline, with no new tracked task edit. Both Git histories preserved.
