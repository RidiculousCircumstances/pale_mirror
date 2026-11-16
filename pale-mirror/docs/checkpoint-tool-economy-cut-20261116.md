# Working-tool renewal and its material chain

Active user slice: worn farm tools cause economic replenishment; timber,
material production, native mineral extraction, smelting and the miners'/loggers'
own tools participate. No manually issued replacement, artificial production
orders, legacy engine fallback or save compatibility. Hive remains off.

Starting identity: source `b8be819cf`; actual R37 economy graph
`build/natural-food-r37-20261116/runtime/debug/pale-mirror/economy/economy-2f36b9c3-bb12-4d79-86a2-7cbaf31450ac.json`.
That startup snapshot has 39 recipes but only bread has a registered planner.
Compatible stations are present; this is not evidence that other chains run.

## Dependency map before implementation

| Boundary | Current actual path | Treatment in this slice |
| --- | --- | --- |
| Recipe, work, fuel and tool definitions | `ProductionCatalog`, `ProductionRecipe`, `WorkCatalog`, `ToolCatalog`, installed natural-resource ruleset | Keep. Derive quantities and alternatives; do not retype recipes. |
| Productive tool need and finite coverage | `FieldEquipmentDemand`, `ForestryEquipmentDemand`, `ExtractionEquipmentDemand`, `EquipmentStockProjection`, `EquipmentProductionPlanning` currently consume aggregate-owned inventory/population/economy | Adapt pure coverage/valuation to explicit independent-owner inputs; no aggregate-state shadow owner. Domains supply need; shared equipment economy chooses fulfillment. |
| Material cost and upstream production | `SourcingValuation`, `ProductionCost`, `ProductionChainAllocation`, supply policies | Reuse platform-neutral arithmetic; connect to actual local stock, capabilities and work demand. Missing or unready source is not free stock. |
| Actual job selection | `FrontierV3OwnedProductionPlanning.RECIPE` selects only bread; `FrontierV3ResidentStaffing` derives production staffing only from bread | Adapt shared production selection/transport and staffing to registered demand providers. Tool production must not depend on hunger or an available bakery. |
| Operation and fuel/work clocks | `ProductionStationOwnerState`, `PersistentProductionStation`, `ProductionStationReview` | Keep owners; honor AUTOMATIC processing after input delivery rather than requiring a worker for the complete burn. |
| Fungible station effects | `StationStockUse.Recipe`, `StationStockCold`, `StationStockNative`, existing resource/native owners | Keep short resource ownership and exact native material observations. Current recipe validator explicitly rejects equipment results; add the individual-output boundary deliberately. |
| Individual birth | `ExactEquipmentOrigin`, `PersistentExactEquipment`, discovery and admission in `FrontierV3SecurityOwners` | Keep independent current-item owner and source-local identity. Existing `ManufacturedEquipmentOrigin` belongs to the old station-completion protocol; adapt origin to the owned station consequence, not a fabricated legacy event. |
| Output delivery | `FrontierV3ProductionOutputDelivery` is currently only an unused pending-map stub | Missing active continuation. New output stays with its station until acknowledged by its exact owner; station vacancy follows actual custody. |
| Taking and returning tools | `EquipmentContainerMove.Source`, `StationOutput`, `Storage`, common exact equipment executor; field/forest adapters currently select warehouse-only source/return | Adapt shared source access for workshop output and ordinary warehouse return. Do not make farming/forestry depend on a food/guard assignment. |
| Tool wear | Existing `ToolUse`, `ColdEquipmentUse`, `OwnedWorkEffect`, `ExactEquipmentChange.WorkUsed` | Keep actual wear and once-only completion. Return below maintenance reserve creates demand; never restore condition by inspection. |
| Mineral knowledge/admission | `NativeMineralProspects`, `NativeMiningBlueprint`, `NativeExtractionAdmission`, finite `ExtractionDeposit` use surveyed native blocks and old aggregate site/land collections | Adapt finite geometry/land inputs to independent owner publications. Preserve access prerequisites, depletion and real loot. No generated ore patch or unlimited abstract deposit. |
| Mineral execution | Old extraction processes/worksite observer have no independent producer registered in `FrontierV3ResidentEconomy`; RESOURCE_CUSTODY currently admits field/forest controllers only | Missing owned extraction continuation, source lifecycle, staffing and resource/tool permissions. Reuse common body/navigation/exact tool/stock/effect boundaries. |
| Debugging | Economy graph, `activity_trace`, bounded player-free HOT demand | Extend the existing producer facts and registrations. Keep described, connected, waiting and actual progress distinct. |

## Connected implementation order

1. Shared demand/coverage and manufacturing: actual work creates finite tool
   requirements; recipe/material selection and staffing share the same inputs.
   Connect fungible intermediates and exact output before calling a recipe live.
2. Source and workshop custody: a produced tool is available through its real
   output port; acquisition/return and wear use the existing common owners.
3. Independent finite mining and its material demand: source admission,
   prerequisites, movement/work, stock deposit and tool turnover form one chain.
4. Run the connected chain on a fresh geographic world. Confirm a produced tool
   is used, then cover resource deficit/recovery and repeat tool demand. Reuse
   existing food/forest evidence unless a changed boundary needs revalidation.

## Required evidence and limits

Use static connected-path analysis first. Permanent checks target distinct
counterexamples: double-counting a shared/pending tool; consuming the same input
for competing recipes; material starvation preventing upstream work; unavailable
source or tool busy-loop; duplicate birth/wear after a publication retry; and
false progress after HOT/COLD interruption. Select focused checks as those
boundaries are implemented, not one test per helper.

A native check must identify actual source depletion, input transfers,
transformation, unique equipment owner, consumer acquisition and later work.
Arranged finite start conditions remain separate from automatic continuation.
Bounded acceleration is permitted for lifecycle evidence, not performance claims.
Changed deployments always use fresh world and database. No source/build/fixture
edits while any task game/client JVM is alive.

Status: dependency map recorded; implementation not yet accepted. This document
does not complete the full migration or broaden scope to weapons/textiles/care.

## Component checkpoint: exact station output (not a native chain receipt)

The installed station now accepts fungible and individual manufacture, with
AUTOMATIC clocks independent of worker attendance. `StationStockUse.Manufacture`
consumes actual input lots without creating a fungible tool; its completed
station retains `StationEquipmentOrigin` and the existing directory admits the
independent exact owner. Native output is tagged with the same item/owner.
Source loading retains an adopted birth during the directory publication gap;
a HOT material intention is released only after the exact child acknowledgement.
The household job declares either a resource delivery or an exact birth and
finishes the latter only from that child's published immutable origin.

The neutral equipment source/access port now admits only a workshop's declared
output for pickup; field and forest consumers retain an ordinary warehouse
return. Removed the unused output-delivery stub rather than adding another
coordinator. Existing common body, stock, equipment, navigation and checkpoint
mechanisms remain the owners. No physical per-effect WAL was introduced.

Local evidence: `build/tactical-fork/tool-output-chain-check2.log` passed the
station/individual lifecycle tests, main+pilot compilation, `verifyJavaStyle`
and `verifyArchitecture`. New cases exercise material debit retry/recovery,
exact-child acknowledgement versus mere completed work, no fungible tool,
finite-fuel unattended smelting, and wrong-home/input-slot/return rejection.
Earlier source-access check found and corrected a missing endpoint-home check.
This is component evidence, not native HOT/COLD acquisition or economic adoption.

Remaining: shared demand and production/staffing wiring, native finite mining,
and connected fresh-world consumption/deficit recovery. Bread remains the only
registered planner; do not advertise other recipes as connected yet. The first
unwired demand draft is abandoned in favour of existing supply/chain allocation.
Shared `SupplyPlanner` currently rounds a positive sub-batch requirement down;
fix that arithmetic before integrating four-plank/four-stick upstream recipes.
