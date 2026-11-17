# Internal settlement logistics: warehouse → forge → warehouse

## Outcome and authority

Accepted 2026-11-17: deliveries follow actual production demand and economic
staffing. A courier can carry a bounded mixture in existing personal slots;
the master attends a supplied station instead of fetching its ingredients.
Finished fungible and exact equipment output returns through logistics.
Hive, trade, vehicle fleets and scheduler replacement are excluded. The full
migration Goal API remains paused; this directly authorized slice proceeds.
Fresh worlds only, no recovery compatibility with old schemas.

## Reachable dependency map

| Boundary | Existing source / required change |
| --- | --- |
| Demand / promise | `OwnedProductionDemand.collectCoverage`, `FrontierV3OwnedManufacturing`: include retained pre-worker station orders, deduplicated against the started operation. Recipe choice stays production-owned. |
| Station preparation | `ProductionStationOwnerState`, `ProductionStationOwnerCodec`, `PersistentProductionStation`: retain explicit supply order before admitting a master. Current station only retains an operation after a worker is acquired. |
| Personal production hauling | `FrontierV3OwnedProductionPlanning`, `HouseholdProductionJob`, `SettlementProductionReview`, `ProductionEquipmentReview`: current master fetches every input, fuel and exact repair target, then returns output. New integration must not race a courier against these trips. |
| Delivery ownership | Add independent settlement logistics owner, codec and Typed behavior. Durable actor jobs/manifests and selected lots belong here; no legacy aggregate writer. |
| Common custody | `ResourceStockChange`, `ResourceStockTransferScope`, stock genesis and Drools: register exact LOGISTICS/COURIER tuple for warehouse and explicit station ports. Keep short borrow/transfer/release, no inventory loan while walking. |
| Exact custody | `ExactEquipmentGenesis`, exact transport permissions, `FrontierV3OwnedEquipmentTransactions`: register courier, reuse native/COLD exact transport and return. Do not impersonate guard or producer. |
| Cargo / capacity | `FrontierV3OwnedCargo`, personal `SupplyPlanningRules.workCargoSlots`, existing material source/receiving selection: one-kind accounts mapped to actual pockets; compatible goods may share a trip within those pockets. |
| Staffing | `FrontierV3ResidentStaffing`, `SettlementStaffingPolicy`: LOGISTICS permission from available delivery work; production staffing must wait for actual supplied stations. A single resident must not be reserved as a waiting master. |
| Registration / persistence | `CanonicalOwnerId.Kind` currently ends CLINICAL(18), `OwnerPersistenceIds`, `FrontierV3SecurityOwners`: explicit kind/handle/publication/genesis/stop membership, no ad hoc tick loop. |
| HOT/COLD body | `FrontierV3ResidentBodyActivities`, existing goal providers, body-stock retirement, birth/departure/courtesy/presentation, staged economy registration: declare the courier family and use retained semantic goals / observed arrival. |
| Wake / recovery | Existing ready callbacks, stock and authority publications; sleeping route and persistence operations retain exact job/cursor. Joint checkpoint includes new owner through existing registration/stop protocol. |
| Output completion | `FrontierV3OwnedProductionStations` already creates exact output and calls `OutputDeparted` after the item leaves its port. No requirement that the master be the collector. Fungible output release follows stock account departure. |
| Diagnostics | Existing economy graph plus `activity_trace`: link production order, delivery job, lots/exact item, actual effects and staffing. No second planner or tracing subsystem. |

## Reuse and exclusions

`ResourceHaulingPolicy`, `InternalShipmentPlanning`, `ProductionStationSupply`
contain useful pure policy but their aggregate mutation path is not admissible.
`InternalTransportPlanning` selects guides/animals, minimum 64-item and long-distance
fleet manifests; do not pull in fleet/group/expedition state for a pedestrian.
Shared resource and exact executors already implement native preimages, COLD
vacancy and confirmation. Retain those instead of adding another journal.

## Selected progression

1. Retain production supply order without reserving a worker. Publish neutral
   item/quantity/endpoint needs and expected output coverage.
2. Independent logistics owner appoints economically permitted available
   couriers and retains bounded cargo manifests. Competing jobs exclude already
   promised lots; current custody remains final authority at pickup.
3. Delivered station inputs admit a master. Processing remains station-owned.
   Couriers remove output; masters do not acquire cargo work as a fallback.
4. Interruption retains the carried goods; changed destinations use existing
   receiving/recovery policy. No deletion, synthetic delivery or teleport.

## Evidence to add

Meaningful focused edges: competing source selection, rejected/disappeared
receiver, interruption with cargo, mixed-slot bound, one-worker progression.
One integrated geographical HOT/COLD trace should prove the new appointments
and actual finite supply/output effects; reuse unchanged upstream resource,
weapon manufacture and physical navigation acceptance. Then scoped source
commit and ordinary fresh-world/fresh-DB MAIN deployment.

## Implementation status

Connected draft: LOGISTICS(19) with Typed/Persistence codec, neutral cargo needs
and trips, retained station supply orders, economy staffing, HOT/COLD body
capabilities, existing material/exact physical executors, route continuations,
warehouse reselection and graph/trace links. The master planner now accepts
supplied station orders only; output is explicitly station-owned.

Actual policy has `workCargoSlots == 1`. Preserve one real stack per courier
trip, possibly comprising compatible lots of the same material. No extra
pockets or simultaneous mixed-kind cargo are invented.

One read-only Sol/high reviewer identified a supported slow-worker fuel deadlock:
pre-appointment supply used1000 but the master checked actual speed. Provisioning
and staffing now use the minimum current effective speed among eligible living
masters; actual assigned attendance uses that worker. Focused pure counterexample
covers missing extra fuel before appointment. No additional reviewer loop needed.

Focused connected checks passed (46 frontier checks in that selected execution,
plus economy graph, compilation and style). The release/resumption counterexample plus six focused new edge checks, final
compilation, pilot compilation, isolated runtime/JAR/package and style checks PASS
(30s, build/logistics-candidate-check-20261117.log). Native execution remains
unverified at this private source checkpoint. Full architecture
contract PASS; architecture debt task still cannot read the previously deleted
`FrontierV3SceneExecutor.java` (pre-existing fork policy debt, not a new source
failure). No full guardrails-green claim.

Native scope: economically appointed couriers must perform actual finite inputs,
fuel/exact target if selected, then independent master work and actual output
return. Existing upstream mining/forestry/textile/weapon evidence is retained.
The pilot's existing weapon-input fixture adds four finite bandages to avoid
replaying accepted textile prerequisites; no usable weapons, workers, jobs,
results or journeys are forced. This fixture is absent from ordinary deployment.

Remaining: final focused counterexample / package checks, native HOT/COLD trace,
normal frozen-root exit, scoped mechanical commit and ordinary fresh MAIN world
and database deployment. No changed gameplay bytes deployed yet.

## R80 observation and corrections

Source58443c469, fresh natural seed140 world/DB, namespace
e4fcb03d-def2-42d6-9cc6-5c834d0249bd. Actual bootstrap completed; HOT region ran
477.417s with6889traceevents/errors0. Read-only PG receipts show the forge's
make_crossbow_spruce supply order and five economical courier permissions; no
courier job had yet been retained. This is not accepted delivery evidence.

The nonempty graph writer failed on newly supplied raw records containing
Optional. Facts now use explicit primitive rows. The actual writer regression
uses nonempty station supply and both material/exact cargo; PASS with
compile/pilot/JAR/isolated-runtime/package/style (8s,
build/logistics-native-corrections-20261117.log).

Source inspection also found excessive delivery preparation granularity: one
contact per portion while visiting one actor from the full37-person roster.
Preparation now batches with existing PreparationSliceBudget128, preserving the
candidate on a real route wait. Processing visits active/permitted couriers and
addresses the current short stock borrower directly. An unrelated courier's
phase publication no longer invalidates the whole preparation. Warehouse reads
use actual custody accounts through existing accountsAt, not assumed account
names. New logistics-selection traces expose the existing cursor without
advancing it. The next native run must establish actual progress and locate any
remaining gate; R80 did not capture those internal cursor values.

R80 normal exit14:15:15UTC: regionSTOPPED/zero tickets/bodies, traceSAVED, all
worlds saved, pending0/JVM0 and pairedcheckpointstop-1794924915-2e5bf33bPASS.
All eight frozen roots rehashed unchanged before corrective edits. MAIN remains
on the previous weapons artifact. R81 must use a fresh world and DB.
