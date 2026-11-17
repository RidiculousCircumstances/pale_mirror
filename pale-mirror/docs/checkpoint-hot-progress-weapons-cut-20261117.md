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
