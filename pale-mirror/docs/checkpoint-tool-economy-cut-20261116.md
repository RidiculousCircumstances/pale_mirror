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

## Component checkpoint: common demand and production wiring

`OwnedProductionDemand` adapts immutable resource/equipment/station/job facts to
`SupplyPlanner`, `SourcingValuation`, `ProductionReachability` and
`ProductionChainAllocation`. The abandoned draft's private recursion is gone.
Actual output/cargo covers demand but cannot fund immediate work; exact tools
and their retained production promises are deduplicated by output identity.
Alternative recipes for the same product prefer chains backed by present raw
stock, then attainable declared sources/cargo. This avoids an unfunded oak-only
stick chain when spruce is actually available. Finite source processes remain
forecasts, never extraction effects or stock.

Shared supply arithmetic now rounds positive sub-batch requirements up to one
whole recipe, shares recovery surplus between consumers and preserves the
purchase fallback without treating that future production as present stock.
Undated fuel can rank alternatives but cannot fund a dated output.

Cultivation and forestry supply separate equipment-demand adapters. The existing
owned production selector now serves manufacturing requests and all non-repair
outputs through the same material/route cursor. Staffing and forest admission
use the same immutable manufacturing inputs; tooling demand does not depend on
hunger. Production admission requires actual local materials and finite heat,
including the selected machine's own input/fuel ports, at the selected worker's
speed. Only real exact-child publication finishes an equipment job.

Local evidence `build/tactical-fork/tool-manufacturing-wiring-check.log`: focused
station, owned production demand and supply tests; main+pilot compile;
JavaStyle/Architecture PASS. `tool-demand-check3.log` specifically covers
spruce/ore upstream selection, carried intermediates, partial batches and the
existing supply cases. No native game run for this batch. The graph registration
now reports the actual generic non-repair planner; registration still does not
prove an executed recipe. Independent mineral ownership/execution and connected
fresh-world/tool-use acceptance remain unfinished.

## Component checkpoint: independent mining path (native result unproved)

Extraction has its own nominal owner and small retained block continuation.
Finite surveyed ramp/source algorithms receive explicit geometry and actual land
rights; no old extraction jobs, replica custody or kernel command loop are used.
The new owner retains prerequisite-aware source depletion, paid work, native or
COLD effect and the two resource consequences before acknowledgement. Compatible
successive cells reuse the same borrowed tool/cargo; another tool or output kind
drains normally. Stock, exact equipment, movement and native operation/checkpoint
ports remain domain-neutral. Native source loading joins the existing
stock/fields/forest before-exposure stage and shares saved palette/fabric codecs.

The geometry carrier contains only derived source declarations and the matching
subset of real land operation grants. Source/load/work scheduling does not create
another resident authority or invalidate geometry on labour-only updates.
Manufacturing forecasts now include finite surveyed minerals; raw shortfalls
survive forecasting and drive land admission/staffing. Mining declares its own
remaining tool demand. Actual graph publications, diagnostics and shared activity
tracing identify the source/job/effect rather than infer progress from registration.

Read-only review found two reachable waiting loops: admission stuck on a stale
UNKNOWN_GEOMETRY snapshot, and external block observation rejected forever while
work remained running. Preparation now refreshes geometry; an external source
observation drains unprepared work atomically, while already prepared effects
retain their existing completion boundary. Source tests found an invalid temporary
empty development frontier in the proposal path; footprint reading now needs only
the layout and the shared pending-source grammar retains valid roots.

`build/tactical-fork/tool-mining-owner-check6.log` PASS: the three source/land/
load counterexamples, main+pilot compilation, JavaStyle/Architecture. Their
arranged depletion tests only the source boundary, not worker scheduling, native
loot, acquisition or the economic chain. Earlier failures include local import/
rename/style errors; they are not evidence of a deployed regression. No game run.

The native site-count/cell policy is now retained. After finite faces are
exhausted, `NativeMiningBlueprint.append` and `ExtractionDeposit.extend` add a
new selected face without renumbering old cells, resetting depletion or losing
unpresented COLD predecessors. New cells require a fresh complete saved capture
before COLD work. Land admission uses the actual union of held grants; source
column routing follows layout changes, not just source count. A work-only
publication does not scan or hash source layouts.

`build/tactical-fork/tool-mining-extension-check.log` PASS: SourceTest4 (including
old virtual cuts/new chunk/new tool frontier), existing economy graph cases,
main+pilot compile, JavaStyle/Architecture. Source owner format2 deliberately
supports only current schema. No game run, physical/performance or full-migration
claim. The next evidence is source→smelting→manufacture→consumer work plus
resource deficit/recovery in a fresh geographic world.

## R38: actual admission, production advancement still blocked

Candidate `bb03c2bab21f63e73389f92cb3ec87112202dbe3`, fresh geographic
world `tools-r38-natural-seed140-20261116`, namespace
`7d9eb7c2-65b4-441d-95e8-b6d69557601b`. Retained basis is explicit finite
24 wheat/4 coal and existing starter tools; no ore, ingots, replacement tool or
forced work was introduced. Player-free bounded 1000-TPS acceleration is lifecycle
evidence only; each window restored20. No HOT or performance acceptance.

Existing trace `build/natural-tools-r38-20261116/runtime/debug/pale-mirror/activities/activity-0907d167-ae3f-4ca0-9b77-785bec1a8001.jfr.summary.json`:
23869 events, completeCapture, START+END, zero missing/lost/conflicting effects;
186TILLED,189PLANTED,84HARVESTED,27spruce+9acacia extraction and actual delivery.
A coal cut with eight declared blocks was independently land-admitted/captured,
but no mining job or new equipment advanced. After four initial loaves and coal
exhaustion, stored grain81 and logs36 did not yield another observed bread job.
Final graph `economy-10415121-ab3e-4bbb-ad8a-b7c11d96e297.json` has breadTarget66;
all37 resident production phases were NONE. This is a retained contradiction,
not a successful tool-chain receipt.

Saved stop16:48:07.324 local/11:48:07.324UTC, quiescedpending0at.561; taskservice
MainPID0, MAIN/client untouched. All eight frozen roots rehashed unchanged.
`bounded-result.json`, operator log, graph, before-stop roster and full trace retain
inputs/outcomes. No source/build/fixture edits while gameJVM alive.

Static analysis could not distinguish missing staffing from pending production
preparation. A focused pure discriminator with grain/wood/no coal and breadTarget66,
including finite coal/timber forecasting with the actual shared work horizon,
still proposed ready bread. Initial source-horizon9000 versus rules horizon was
an invalid fixture, not a product failure. Both discriminators retained under
ignored `build/tactical-fork`; no speculative regression test was added permanently.

The existing production cursor now exposes read-only stage, actual request/ready
counts, whether bread was requested, selected recipe, material cursor, supply gate,
route wait and future readiness. Household inspection reports actual production
and extraction permissions. This observes the existing calculation; it neither
reruns planning nor changes admission. Compile/pilot/style/architecture/package/
nativeprep PASS in `build/tactical-fork/tool-production-admission-diagnostic-check.log`.
Next native discriminator will identify the actual admission gate before any
behavioural repair or longer campaign. Root remains unproved.

### R39: actual admission and retained staffing publication (2026-11-16)

Clean candidate `aba2abfa2`; isolated runtime/DB `natural-tools-r39-20261116` /
`pm_tools_natural_r39_20261116`. Its newly generated level happens to retain the
R38 level-name string; no R38 terrain or database was reused.
The actual producer at tick75551 had permission, five requests (bread included),
one ready request, selected `spruce_planks`, and `WAITING_STOCK_ROUTE`. This is
now an observed source/route continuation, not proof of an economic food deficit.
Before that continuation could be diagnosed further, staffing crashed at17:07:55
local: retained FORESTRY resident:1-10 was busy but the current permission was
absent. Native shutdown saved all dimensions17:07:57.717 and quiesced pending0;
service/JVM gone. The acceleration finally attempted rate20 but RCON was already
closed; do not claim a successful normal final-rate command or complete trace.

Transfer map for the evidenced staffing correction:
- `FrontierV3ResidentStaffing.Preparation`: immutable independent economy,
  authority/body, field/forest/mine/activity publications feed shared allocator.
- `SettlementStaffingPolicy.allocate`: permissions are an offer to start; actual
  domain retained workers must survive publication lag even after permission
  withdrawal. Keep local/known/busy validation; use family priority if the old
  offer no longer exists. Other families cannot allocate a busy retained worker.
- Field/forest/mining ready adapters: plans use a frozen old permission. Recheck
  the actual current permission when taking a completed new offer; existing jobs
  continue through their domain release protocol. Authority still arbitrates the
  single activity; this is no cross-owner transaction or compatibility fallback.
- `SettlementEconomyOfferTest`: exercise permission withdrawal before an admitted
  job's publication, competing family demand, and invalid idle/foreign retention.
The longer material-route wait remains unresolved; do not call this fix its root.

R39 trace finalized by shutdown actually has complete START+END,27,191events,
zero producer errors/loss/gaps/duplicate/conflicting effects;39harvest,162plant,
153till; placed bread8,spruce31,acacia12. This supersedes the initial uncertainty
about capture completeness above; final rate20 still was not acknowledged.

The supply wait address aliases meal and production of the same body/generation:
`executor:carried-supply/<body>/<generation>/<goalRevision>` omits activity/claim
and goalOrdinal. The hungry actor's no-bread search returns no source and calls
`clear()->releaseNative(key)`, which can remove the producer's retained route and
wake. Each planner instance keeps its own waiting=true; no remaining wait can
wake it. Actual R39 producer resident:1-15 at75551 has bread absent and precisely
WAITING_STOCK_ROUTE; ResidentEconomy reviews meal then production on that basis.
Shared wait index and route solver themselves support independent subscribers.
Correction belongs to `OwnedSupplyPlanning` wait identity (entire execution+
material goal), not route algorithms, food policy or artificial retries. One
focused native-adapter unit test retains both actual constructed keys, retires
the meal, and checks production remains; old identity must fail this behavior.
Use JDK name UUID over complete tuple so valid maximum-length SubjectIds cannot
exceed CommandId's bounded namespace:path grammar. Existing route sharing stays.

Local staffing check2: new/independent economy tests pass(3). Seven of nine old
SettlementStaffingPolicyTest cases fail on obsolete monolithic port composition,
removed worker-commit behavior or old field fixture (not the retained roster
branch). Preserve them; no full-test-green claim and no broad legacy rewrite.
First check failed style on the newly lengthened ready-offer line; split it.

Focused before-fix test `tool-supply-wait-collision-before2.log` fails exactly on
retained producer subscription after meal retirement. Initial attempt had a
missing test import, corrected locally. After complete execution/goal identity,
`tool-staffing-supply-check.log` PASS: independent economy3 + wait-index4 + native
supply identity1; main/pilot compile, style/architecture, packagedJar/nativeprep.
No native progress claim yet. No route solver/cost/food-balance relaxation.

### R40 connected progression and remaining source-admission boundary

Clean b6dd95e98, fresh tools-r40-natural-seed140-20261116 / DB
pm_tools_natural_r40_20261116 / namespace3e2281e7-8678-4953-ae8c-f452e988e4e7.
All8class/resource roots rehashed unchanged after saved exit12:24:59.551UTC /
quiescedpending0at.766. MAIN untouched. Three bounded1000TPS windows each
acknowledged rate20 in finally; last actor snapshot world248327. No HOT or
performance acceptance from this acceleration. Finite initial food basis unchanged.

Actual own crops harvested200, planted270, tilled172. Closed PLACE deliveries
include bread34 (beyond initial8), wheat305, oakplanks8/sticks4 and native timber.
These sums include station/warehouse stages: not unique raw production totals.
Producer reached planks/sticks; later resident1-27 resumed bread from own crops
and finite wood after startupcoal. R38-style lost material continuation resolved.
No staffing retained-worker exception. Actual no mining work/new tool: initial
coalcut8cells/rev3 only. Hoes at final trace damage130(PENDING)/123/119 of131;
production cursor requests3,ready1,bread at248327. This is a real renewal/source
boundary, not proof that idle coal itself is wrong. Next actual discriminator is
source planner demand, candidates, blueprint/route gate; no forced mining job,
material/top-up/recipe change, and no more blind accelerated wait.

Capture a8fe5835-fa55-4a63-914e-73f21560798f has83077events/START+END/0gaps,
loss/errors/duplicate/conflicting effects, but statesTruncated=true and therefore
completeCapture=false. Keep this limitation: state summary exceeded aggregation
bound, not missing accepted effect events. bounded-result.json retains status.

Minimal read-only transfer for next diagnostic: existing OwnedMining.Preparation
already owns actual demand result/candidate-direction-distance/departure cursor.
Record these meanings through existing ActivityTrace (like field-selection), not
another economy calculation or main-thread scan. Scope published by main; cursor
facts read on its computing worker; no effects or branching changes. Retain both
actual requested recipes/readiness and raw shortfalls, candidate count and last
blueprint/route reason. Native follow-up must act on that gate before adding any
supply mechanism. Read-only reviewer reused for this bounded source boundary.

Read-only review agrees raw demand→source admission must be discriminated first;
initial coal does not suppress iron/cobble via reservedProducts. It also found
route classification only advances NO_PATH and may poll terminal SAFETY_LIMIT
forever. This is a concrete static defect, but not established R40 cause. Direct
planner.query does acquire a live search; missing awaitNative is not proof of no
search. Native selection diagnostic compile/pilot/style/architecture/package/
nativeprep PASS in tool-mining-selection-check.log. No behavioural change yet.

### R41 root: iron source cursor stalls on non-path status

Fresh56b393829 world/DBr41, namespacee952ff5f-0f72-4340-a70b-49c48a358ffd;
all8roots unchanged after savedexit/quiescedpending0at12:34:09.384UTC/JVM0.
Capture40b0250e-ee7c-410e-9205-e39a70124716 complete28425events, no loss/errors.
Initial raw wheat-only correctly yields NO_NEEDED_UNADMITTED_PROSPECT.
At inputtick84783 actual demand becomes raw_iron2+wheat198, requested planks,
bread, iron_smelting, make_iron_hoe and sticks. Candidate9/256 iron blueprint
accepted after34 rejects; departure14/earlier14NO_PATH then PLANNING followed by
UNKNOWN_GEOMETRY at12:31:59.733; stays there through end, no further candidate.
Thus this is not missing tool demand or coal-worker staffing.

Correction map: KnownPedestrianNavigation.RouteUnavailable currently discards
`PedestrianRouteResult.awaitable` (missing-data distinction), preserving only
status. Carry that existing result classification through its exception, with
explicit PLANNING-only default for manually constructed status failures.
OwnedMining advances alternative for terminal refusal, suspends only actual
awaitable dependency. Wrap existing retained source cursor with existing
PedestrianRoutePlanning.prepare/native wait-index, exactly like supply/production:
main acquires dependencies, delivered reads resume same candidate; release on
finished or rejected preparation. No new solver/persistence/job authority.
Focused edge test distinguishes missing-geometry with/without requested facts,
PLANNING/NO_PATH/SAFETY_LIMIT and tests actual plannedBetween exception+dependency
capture. Native rerun still required to prove source/miner/tool progression.

Local tool-mining-continuation-check.log PASS: classification1+wait-index4,
main/pilot compile/style/architecture/package/nativeprep. Actual classification
is asserted through plannedBetween and its recorded dependency, not a copy of
source branch logic. Added bounded routeReason/routeAwaitable to existing trace
for any remaining native refusal; final packaging check retained separately.

### R42: terminal refusal advances; finished route phases retained too long

Clean277050a86 newworld/DBr42, namespace85c98ff4-b2ab-4f18-b1de-ec37c5d0202b.
Actual iron cursor passes old departure14 and reaches65, proving R41 fixed its
terminal-wait stall. At108884 shutdown: nativeWaitIndex.changed tries to retain
133118 fact units beyond131072; this source cursor retained all rejected route
facts despite retaining the algorithmic departure cursor. No increased-memory
solution: call existing retireCompletedReadPhase when a route is terminally
rejected, a candidate is abandoned, or geometry restarts that phase. Pending
current route retains its reads/wake. Existing shared retirement/late-delivery
tests cover the mechanism; no second memory cache or search/retry loop.
Native saved12:42:07.808/quiescedpending0at.977/JVM0;8roots rehashed unchanged.
Acceleration finally could not restore rate20 after server exit, recordfailure.
Capture hasSTART+END/noerrorsloss but state-summarytruncated =>completefalse.
No iron source/job/material/tool proof yet. Details retained bounded-result.json.

Actual terminal reasons in R42:47NO_CONNECTED_KNOWN_REGION_PATH,
12KNOWN_ISOLATED_TARGET_COMPONENT,8ENDPOINT_KNOWN_BLOCKED_SUPPORT across emitted
cursor changes. Thus rejected geographic alternatives really must be discarded;
not justification to force a path or remove geometry validation.
Shared PedestrianPlanningDemandTest retirement checks/main+pilot/style/architecture/
package/nativeprep PASS tool-mining-read-retirement-check.log. Only three explicit
phase-retirement calls added; no new per-helper test or increased memory cap.

### R43: adapter drops retirement-only slice publication

Sourcee4719713b newworld/DBr43 namespaceeb7e2e2f-3b57-4951-a31c-67146a1169f9.
Same readbudget133118 failure atsourcecandidate9/departure67, nativeallSaved
12:48:59.110/quiescedpending0.283/JVM0;8rootshashesverifiedunchanged. Previous
retire calls were insufficient: callback emits only completed result or route
requests. A terminal rejection's resultempty/requests-empty Prepared carried a
retirement update, but callback discarded it as a CPU yield. Next slice reused
old fixed reads, so later wait publication resurrected rejected-prefix facts.
Primitive memory tests passed without exercising this adapter boundary.

Small coherent correction: native preparation capture publishes retirement-only
steps as well; existing wait-index adopts those updated reads without arming an
external wait. Owner cursor already advanced; next ordinary slice resumes it.
Actual query waits still register/wake, terminal result releases. Shared helper
belongs to native navigation adapter, not extraction business. Focused regression
must invoke actual capture/adoption with a retirement-only Optional.empty result,
verify old reads gone and no wait is armed, then subsequent slice proceeds. No
new cache, scheduler, generation, increased cap or server-before-local-proof.
Read-only evaluator reused due same failure repetition; no new implementation agent.

Actual native capture/adoption regression PASS(tool-native-phase-publication-check.log):
real ResidentCalculations/Pekko future completes retirement-only slice once;
NativeNavigation adopts it through wait-index, deletes old read but preserves a
later-delivered read; no external wait armed; next real future finishes cursor;
terminal release removes key. Ordinary empty CPU yield stays unpublished. Main/
pilot/style/architecture/package/nativeprep PASS. Evaluator confirmed separate
empty-request adoption vs actual waiting; implemented both. No cap increase.

### R44: actual iron source accepted, worker selection is next continuation

Freshf559a4084 / world/DBr44 / namespacea1cd7105-c9cc-49c6-bf01-823d56a8df98.
Native passes all rejected first-target departure legs and reaches candidate32.
Actual iron source selected from demand raw_iron2 (inputtick85227); new admitted/
captured source count2, mineRevision6, remaining34blocks. At~199k native staffing
permits resident1-1 and1-16 to mine. No readbudget error; acknowledged rate20.
BUT no MiningJob at200258 and later. No extraction/smelting/tool claim yet.
Normal savedstop and8rootshashes checked beforeedit; bounded-result retains.
Trace1b093a9c-4029-4ee7-badd-1de43b2e97e4,73637events, no producererrors; retain
actual summary completeness flag rather than assuming full capture.

Follow same family continuation map beforeedit: OwnedMiningWork.Preparation still
polls both worker→tool and tool→face; only NO_PATH advances, reproducing terminal
UNKNOWN/SAFETY wait defect. Existing common capture/adopt helper now proven, so
use it for mining worker selection too: preserve person/tool/face cursors between
prepared route waits and retirement-only CPU checkpoints. Two selected legs are
one phase until a tool/face/person is abandoned; retire only then. New offers
still recheck permission and domain owner validates resident/tool/source state.
Add mining-work-selection meanings to existing ActivityTrace (eligible people,
faces/tools/cursors, actual source and terminal/wait reason). No separate planner,
no forced job/tool/source, no new persistence, no per-domain generic duplication.
Field/forestry terminal-result sweep remains outside this observed mining cut;
their currently exercised positive work is not evidence all their edges migrated.

Worker continuation now reuses common capture/adopt/wait; mining preparation
person/tool/face survives intermediate publications. Actual retry cadence applies
after completed selection, not every continuation. Added worker-selection and
owner-review input observations (PROPOSED/UNCHANGED/OVERTAKEN, never effect proof)
so next native trace covers admission and first block without another observation
restart. No repeated business predicate in trace, actual captured input only.
Common adapter regression/mainpilot/stylearchitecture/package/nativeprep PASS
(tool-mining-worker-continuation-check.log); final instrumentation compile/package
PASS tool-mining-worker-final.log. No native progress claim for worker fix yet.

### R45: worker selection exposes false COLD geometry refusal

Freshfab3c838c world/DBr45 / namespace7886a528-6a26-4267-9b02-68178327c62e.
Actual worker trace at8330/9155: peopleEligible1, faces1, tools6,
SOURCE_UNAVAILABLE before any route or ownerreview. Source hasCOLD capture,
all8resource cells stillPRESENT; that means permitsCold's blocked geometry gate,
not a missing worker/tool/route. Work continuations no longer silently wait here.
Final trace report FAILED at102628events (event bound exceeded); retain last
valid prefix snapshot and raw JFR, do not claim complete end. Normal native save/
quiescedpending0at13:17:42.095/JVM0;8rootsunchangedcheckedBEFOREedit.

Static exact inconsistency: MiningSurface.footprint includes access floors+3
clearance, capture rejects undeclared non-air; NativeMiningBlueprint retains
floor substrate and planned removals only. At final flat work face, intact stone
atfloor+3 is a legal ceiling (adult needsfloor+1/+2), but capture marks it blocked.
Use existing natural-volume declarations for exact known non-air clearance
observations (NATURAL_TERRAIN, not mining cells/protected infrastructure). Keep
implicit AIR/CAVE_AIR capture and actual intrusion rejection. Never clear or
normalize ceiling to AIR. No reduced collision/foreign checks.
Existing deep-ramp parity regression will pass actual surveyed native image to
MiningSurface.capture, check COLD admission and unchanged stone ceiling, and
reject an inserted block at genuine standing headroom. Before-fix failure must
show this model boundary before next native run. No broad primitive test suite.

Before-fix test tool-mining-ceiling-before.log fails exactly on exact native
predecessor COLD admission (line63), not compile or unrelated setup. Fix retains
observed non-air access-volume blocks in existing NATURAL_TERRAIN declarations;
AIR/CAVE_AIR are not fabricated, ceiling is not a removal or output. Actual
intrusion at entrance head still rejects. Deep-ramp capture+two-way traversal/
recovery and4owned-source cases PASS tool-mining-ceiling-check.log (plus build's
existing required smoke cases). Mainpilot/stylearchitecture/package/nativeprep
PASS. Added sourceCold/blocked/saved counts to actual worker selection trace,
O(1)onlywhenrecording, no repeated geometry predicate, finalbuildseparate.
R45 final trace failure(event bound) remains a limitation; no claim of complete
window. Next run should stop acceleration on first actual mining job/effect,
close completed trace stages instead of waiting beyond recorder report bound.

Final ceiling candidate compile/pilot/style/architecture/package/nativeprep PASS
`tool-mining-ceiling-final.log`; source-only diagnostic counts do not rerun COLD
permission predicate. Native run remains next acceptance boundary.

### R46: actual miner tool/presence/labour; stock Drools client declaration missed

Fresh e82d17b35/world+DBr46/namespaceec3de489-69f5-4977-a12d-3009f6bf797e.
COLD geometry passes; actual resident1-1 MiningJob1 admitted28635, reserves tool,
TO_TOOL28665→TAKE_TOOL30264→TO_FACE30270→WORK30481. Real shovel picked and body
at face. Work reaches40000/40000 by30526. No block applied;~735proposed/745unchanged
review cycles until normalworkwindowends36001 and jobdrains/releases37866.
Thus not inadequate skill, lost labour or still-blocked geometry.

Exact static root: ResourceStockGenesis/State/Borrow support EXTRACTION, but native
ResourceStockRules Drools complete-client switch lists only SETTLEMENT_ACTIVITY,
CULTIVATION,FORESTRY. Borrow is REFUSED before any stock-access trace, controller
clears declined loan and repeats. This closed rule was missed during wiring.
Map: actual model admit→native Drools rule→PersistentResourceStock.Change→loan
publication→OwnedMiningWork.cold. Add nominal EXTRACTION to same local-client
branch; keep exact controller, target, activity and loan-replacement conditions.
Native rules sweep found no other FORESTRY-specific closed branch in ownership
*Rules.java. Focused regression must enter actual KIE rule with legal extraction
loan, show model apply succeeds but old Drools rejects, and exercise release/
competing request; no test claiming native effect from model alone.

NativeR46normalstop saved/quiescedpending0/JVM0;8rootsrehashedunchangedBEFOREedit.
Finalcapture48ba304d-7ef7-45b6-85bf-76712d07a7a6/event27354 retained actualsummary
flag in bounded-result. Rate20 acknowledgedbothwindows. No actualore/loot/tool
manufacture yet; source/worker/labour now separately proved. Contextindexrefreshed
e82d17 at13:27UTC67062nodes683890edges/moderate/7knownpartial0unusable.

Before-fix actual KIE regression fails on model-legal extraction loan line25,
not setup/compile (`tool-mining-stock-rule-before.log`). Rule adds EXTRACTION to
same local-controller clause. Afterfix both ResourceStockNativeRules tests PASS,
including competing retained loan/release/new sequence and existing native
resource outcome cases; mainpilot/stylearchitecture/package/nativeprep PASS
`tool-mining-stock-rule-check.log`. No wider permission relaxation or new retry
manager. Next native acceptance remains actual block/resource adoption.

### R47: first finite mineral deliveries and actual smelting; next admission follows need

Clean3ff89bc64, worldtools-r47-natural-seed140-20261116,
DBpm_tools_natural_r47_20261116/namespace634c1dd3-3162-45e7-909e-cf0da738064e.
Stage1 capture14038c56-3859-410f-8a03-cc353f90a18f complete15272events,
START+END/0loss/errors/gaps/conflicts. Five dirt+one coal extracted COLD and
OWNER_CLOSED PLACE into depot; raw records/hash receipts archived before rotation
under build/natural-tools-r47-20261116/completed-stage-coal.
Stage2 capturef052df01-fc2b-4a2f-93e8-1bde40055a00 has94409events/START+END/
0loss/errors/gaps/conflicts, BUT statesTruncatedtrue/completeCapturefalse.
Observed exact effects, not complete-lifecycle acceptance:13dirt/1coal/13stone/
1rawiron; rawiron mining-work:settlement-1-12 at266533, depotPLACE14:00:31UTC.
Production resident1-9 work:production-resident-1-9-31 TAKES same rawiron from
warehouse, PLACES into smeltery14:00:34UTC, TAKES ingot14:00:49, PLACES warehouse
14:01:59UTC. Do not count summary item aggregates as extra independent units:
correlated rawiron is ONE. No manufactured tool observed. COLD effects do not
prove HOT physical mining. Finite initial24wheat4coal basis, no forced ore/tool/jobs.
Native saved14:03:29UTC/quiescedpending0/JVM0;8roots rehashed unchanged BEFORE
source/build changes (immutable-exit-r47.json). All clock windows restored20TPS.

Concrete source-selection defect: generic miner permission was caused by iron
shortage, but FrontierV3OwnedMiningWork enumerated every admitted source ordered
by site ID. Resident1-11 selected leftover coal source1 before needed iron2.
Source admission and staffing already used raw shortages. Fix map:
shared immutable manufacturing capture -> off-thread calculation only for an
eligible worker -> OwnedMiningWork.candidates -> existing retained route scan ->
current permission/authority admission. Use one mining-owned needed(deposit,
missing) predicate for staffing, tool wear and candidates. Do not filter out
soil/stone prerequisites of needed ore; do not mutate retained jobs on changing
forecasts. No alternate solver, inventory, priority or job issuance.

Expanded source-boundary test enters actual candidate function used by native
adapter: iron demand selects soil prerequisite; coal-only/covered demand selects
nothing; externally lost ore cannot justify leftover cover. Existing four source
identity/COLD/exposure/depletion/recovery tests retained. Five tests PASS plus
main/pilot compile/style/architecture/jar/nativeprep in
build/tactical-fork/tool-mining-demand-selection-check.log. These tests prove
selection policy, not subsequent tool manufacture or HOT behavior.

### R48: manufactured iron hoe; COLD output-source lease rejects actual pickup

R48 c94f69465/worldDBr48/namespace2b37e0ec-659e-4907-b2d1-1c6c8dfd8e1a,
17 individually complete captures/293757events/0loss/errors/gaps/conflicts; deliberate
between-capture gaps are not continuous coverage. Actual COLD2rawiron/20stone/
23dirt. Work production-resident-1-15-107 supplied2ingots+2sticks+finitewoodfuel;
new ironhoe lot:production-resident-1-15-107 born forge outputslot9 at14:22:54UTC.
Farmer13 reserves fieldjob76, but COLD pickup repeats:6381equipment publications,
PENDING/SETTLED retains same outputslot, condition250/0. HOT14:24:11 finally
settledActorcustody, then FREE work window drains job and returns depot15at14:27:52.
No tool wear or field effect. HOT480sec released all tickets/bodies, tracecomplete;
normalnativeallSaved14:32:21/quiescedpending0. All8roots rehashed unchanged after
stop before any source edit. analysis-result.json binds exact tool history.

Static connected map BEFORE fix: OwnedFieldEquipmentVisit.coldTransfer ->
ColdEquipmentUse.Prepared -> PersistentExactEquipment.resumeCold -> stock.Change
ColdHeld -> ResourceStockGenesis.admits(sourceChange) -> ResourceStockRules ->
source.apply/hold -> item.Applied -> projectionadopt -> source.release -> item.Closed
-> cultivation advances. Existing EquipmentSourceAccess.permits supports OUTPUT
TAKE and exact slot/home, but Genesis ColdHeld branch requires storage().present;
productionStation has no storage. Thus stock refuses before KIE/model while
unit ColdEquipmentUseTest had bypassed actualgenesis by direct stock.apply.
Genesis is also checked by stock replay handler (Serena verified both callers).

Fix only actualgenesis scope: retain warehouse/localbuffer logic, common exact
compartment/reach checks; station OUTPUT TAKE uses existing EquipmentSourceAccess.
No station input/fuel/maintenance/PLACE admission, no new lease or fallback.
Regression must enter actualgenesis and real stock/item actors, not just primitive
model apply. Preserve existing held-lease/load exclusion/recovery semantics.

Regression before fix fails exactly actualgenesis output-lease assertion153
(tool-output-cold-before.log). Fixed actualgenesis uses common compartment/reach,
existing EquipmentSourceAccess.permits for ProductionPort; original warehouse/
localbuffer branch preserved. Source gate positive+dedup/modelhold/codec and
negative inputport/wrongslot/PLACE/foreignhome/world/outofreach pass. Nine station
tests PASS tool-output-cold-fix-check.log. Existing3ColdEquipmentUse tests including
real stock/item actors held-lease/load exclusion/restart finish PASS,0skipped,
tool-output-cold-actor-check.log. This actor case is warehouse provenance, not
proof of native newly-manufactured output pickup; fresh ordinary world remains
next boundary. First actor invocation used relative configpath, missing journal
plugin; invocation corrected to absolute config without codechange. Mainpilot/
stylearchitecture/jar/nativeprep PASS. No wholemilestone/fullHOT/scale claim.
Next observation ends on exact newtool pickup+wear linked to COLDfield effect;
reuse old HOT pickup proof, don't spend a FREE-only8minute HOT window again.

### R49: actual COLD manufactured-tool pickup and work confirmed

Runtime code777d442d0d4f4a4d51d7786206b7af22c3bd1166, freshworld
 tools-r49-natural-seed140-20261116 / DBpm_tools_natural_r49_20261116,
namespacee5d8aba3-6e28-4d1a-b8c8-b1407b73ebda. Native12individuallycomplete
captures/218153events/0producererrors,loss,gaps,conflictingeffects. Deliberate
between-capture gaps do not establish uninterrupted coverage. No player/HOTregion,
no ore/replacement/tool/job forced; unchanged finite24wheat4coal starter basis.
Actual COLD2rawiron/20cobble/23dirt. Manufacture jobproduction-resident-1-15-71
TAKES2ingots+2sticks+1sprucelog from depot and PLACES forge inputs/fuel; new exact
ironhoe lot:production-resident-1-15-71 born outputslot9at15:02:22.903UTC.
Farmer13's fieldjob66 positively settlesActorcustody revision4at15:02:27.561,
condition250/0. Subsequent farmer25 job67 first WorkUsed wear1 revision13at
15:02:30.126 is followed by samejob COLD HARVESTED at15:02:30.129/world461209,
cell164/output1. Capture60964d08-acee-4319-ba1b-77f9f2fe3bfb/sequence2744+2746.
Thus no inference of use from ownership alone. Same exact tool later used by
farmers25/13/7:39+19+10=68confirmedharvests, plus7planting events under same jobs.
Final damage68/250, unreserved depot slot1 revision100at15:03:01.628.

Observer ended on linked actual newtool wear+field effect (not just wall time),
restored20TPS and normally stopped; nativeallSaved15:03:07.546/quiescedpending0
at.787, taskserver+observerinactive/MainPID0/MAINclientuntouchedinactive.
All8compiledroots rehashed unchanged AFTERstop/BEFOREanyfutureedit.
Retained build/natural-tools-r49-20261116/analysis-result.json contains exact
firstwear/effect/manufacturinginputs/compiledhashes/12capturereceipts; original
first-used-tool.json chooses latest matching use, not chronologically first
(the actual first wear is farmer25job67 as above). Fix's native COLD source scope
and economic first replacement pickup/use are now positive. No fullHOT/visual,
sustainedfoodbalance, all supplier-toolrenewal/scale/fullmigration claim.

## Supplier equipment renewal: mixed-source demand

Static connected path: FrontierV3OwnedManufacturing.Input.calculate reads the
extraction owner's sources plus actual raw shortfalls; OwnedMiningEquipmentDemand
feeds the existing EquipmentStockProjection and OwnedProductionDemand/SupplyPlanner.
Existing production stations create exact equipment; common EquipmentSourceAccess,
ExactEquipment/ToolUse and FrontierV3OwnedMiningWork own pickup/use/cargo. There
is no new mining tool executor, allocator, persistence or cross-domain ownership.

Counterexample: stone MINEgrade0/wear1 and iron MINEgrade1/wear2 have the SAME
supported provider kinds in the installed catalog, but were separate exclusive
equipment demands. One healthy pick could be consumed by stone coverage and
reported missing for iron. Cell count also incorrectly requested multiple picks
for one exclusively worked source. MiningToolRenewalTest failed all three relevant
coverage assertions before the correction (mining-tool-renewal-before.log).

Mining now groups only the same ability and exact admitted provider sets, keeps
max grade/operation wear, sums all actual remaining operation wear, and bounds
concurrent tools by distinct needed sources and capable workers. Empty provider
sets keep unsupported grades distinct. No claim of globally optimal allocation
for partially overlapping heterogeneous provider sets is made. Whole-operation
usable-wear rounding prevents one-wear fragments from funding a two-wear iron cut.
Three mining boundary tests plus four unchanged forestry-capital tests PASS,
0skipped (mining-tool-renewal-check.log). These tests issue no stock/work/output.
Style/architecture/main/pilot/JAR packaging/native launch preparation PASS in
tool-renewal-native-prep-check.log; existing whole-guardrails deleted SceneExecutor
debt remains, not a full-suite claim.

An explicit pilot-only tool_renewal_input setup wears only home's existing axes
(3remaining), picks/shovels(2remaining), removes starting bread and supplies finite
24wheat/1coal/12iron_ingots/4cobble/16sticks to eligible ordinary warehouses.
It supplies no replacement equipment or job. Neutral FrontierV3PilotStockInputs
also serves the preexisting food fixture; generic issuance does not belong to food,
forestry or guards. The setup is solely for new manufacture→pickup→use→return;
it does NOT establish iron/cobble self-supply, sustainable economic balance or HOT.
Actual native supplier adoption remains to be observed after this local gate.

### R57: supplier restart exposed a recipe-choice deadlock

b3151ab2b, namespace1cef2db5-07af-4b5d-8862-a7d430bc6341, fresh
world tools-r57-natural-seed140-20261116. Six complete captures23140events;
only two old-shovel dirt cuts, no new equipment. 2304 TOOL_UNAVAILABLE event
samples are not2304 independent jobs. Final need requested iron_shovel=false,
rawcoal6 while an input-ready noncombustion stone shovel was possible. Main
stopped this discriminator early instead of waiting the rest of its six-minute
real-time bound.20TPS acknowledged, graph exported/currenttrace saved, native
allSaved19:41:48.094/quiesced0at.316/JVM0/eight roots unchanged BEFORE edits.
restart-selection-analysis.json/diagnostic-stop.json/immutable-exit.json retain it.

OwnedProductionDemand considered future coal-source capacity feasible, then
selected the iron tool by cost/wear even when its actual fuel was absent. That
supplier could not restart its own fuel chain. The actual demand regression
fails before the fix:4cobble12ingots16sticks+future coal process requests only
iron_shovel readyfalse/rawcoal1 (tool-restart-recipe-before.log).

For an IMMEDIATE missing working unit, existing actual station/input/fuel-ready
provider recipes now rank before future-feasible alternatives. If no such
provider exists, previous feasible/cost/wear selection remains; advance wear-only
renewal retains it too. No order, resource or output is forced, no physical gate
is weakened, and no second dependency solver is introduced. Three production
checks (including both preexisting upstream/cargo boundaries) plus three mining
coverage checks PASS0skipped; style/architecture/main/pilot/packagedJAR/nativeprep
PASS (tool-restart-recipe-check.log). R58 must use the SAME finite prerequisites;
new equipment COLD/HOT and sustainable raw-material renewal remain unproved.

### R58: actual shovel adoption and remaining setup boundary

5af51bac4, namespacee2df6639-36a5-42a7-b507-c827d450a513, same finite
material/condition basis as R57. Eight complete captures26376events. New stone
shovel lot:production-resident-1-15-3 was born at station output, acquired and
actually worn for four OWNER_APPLIED dirt cuts, then returned unreserved to depot
at a higher revision. adoption-evidence.json owns exact use/effect/return IDs;
this is actual COLD supplier-tool use, not just manufacture/ownership. Overall
six dirt/two coal cuts. New iron axes were made/worn but no forestry-effect was
recorded; no axe-work claim. Both old picks funded those two coal cuts and raw
mineral demand became covered, so no new pick was demanded. Longer waiting
would not establish the intended replacement boundary without a new need.

Stopped early:20TPS ack/currenttrace saved, allSaved19:51:37.083,
quiesced0at.298/JVM0/eightroots unchanged BEFORE edits. native-analysis.json/
diagnostic-stop.json/immutable-exit.json. No product change from this result:
next pilot basis leaves only maintenance reserve(1remaining) in initial mining
tools, forcing actual renewal before this same coal work. SAME finite material
inputs, no replacement/job issued. Observation warmup ends at the next WORK
boundary rather than90k/FREE. This explicit setup adjustment cannot establish
ordinary unarranged replacement timing or sustainable raw-input balance.

## R59 output delivery dependency map (before repair)

Native ab34c7931/8e4e3aea-5693-44b3-b6e0-6837a200b140 manufactured a
stonepick but output remained unreserved forge slot9/damage0. Both old mining
classes were at maintenance reserve. DIG prerequisite prevents using pick, while
occupied forge prevents shovel. Stopped diagnostic early;20TPS/trace saved/native
allSaved20:03:09.102/quiesced0at.311/JVM0/eightcompiledroots rehashed unchanged.
No new pick-use/HOT claim. All later fixes must use existing exact owners, not
resource teleport, forced ordering or mining-owned manufacturing machinery.

Connected repair map: OwnedProductionPlanning returns EquipmentBirth before
receiving-store selection and recovers only transformed fungible outputs;
HouseholdProductionJob only has fungible transport; SettlementProductionReview
clears EquipmentBirth immediately after acknowledged origin; HouseholdProductionCodec
serializes that path. ResidentEconomy.reviewProduction supplies origin but no
exact transfer facts/dispatch; ResidentBodyActivities.production must include exact
receiving storage in passage declarations. Station OutputDeparted already waits
for actual settled custody and needs no invented completion. StationEquipmentOrigin
already grants household PRODUCTION exact use. EquipmentVisit lacks explicit
household/PRODUCTION/PRODUCTION HOT tuple. Reuse Reserve→existing HOT Transfer or
COLD lease→warehouse PLACE→Release, including retained pending requests/recovery,
and shared equipment source/native executor/capacity ports. No new actor, WAL,
solver or guard/forestry-domain dependency. Existing abandoned acknowledged output
must use the same delivery continuation without manufacture repeated.

### Owned producer delivery repair

EquipmentDelivery replaces birth-only completion. The same household production
grant retains source/destination, reservation and one pending exact request;
it reserves actual output, takes it through existing HOT/COLD item ports, walks
to the declared ordinary warehouse, places, waits for settled custody, releases
the reservation, then clears the worker. No resource/physical teleport. Already
collected output is not collected twice. Explicitly refused stale requests
reconsider instead of becoming an invented wait. Interrupted grants resume the
same continuation; dead-body custody remains with the shared death/return paths.

Production planning selects receiving storage for individual outputs and also
picks up abandoned acknowledged output without repeating manufacture. Staffing
counts an existing acknowledged output as delivery work, not only a ready new
recipe/fungible output. The body path declares the receiving warehouse passage.
EquipmentVisit explicitly admits household/PRODUCTION/PRODUCTION. Shared
OwnedEquipmentTransactions relays only the caller's retained request, existing
native executor and COLD capacity/exact-image leases; it allocates no actor,
canonical inventory, scheduling queue or work policy and does not drive another
controller's transfer. Its transient entries are released with the caller's
settled request. Household codec FORMAT7 stores the pending delivery; no old
format reader/migration is added.

Nine actual ProductionStationOwnerTest cases PASS0skipped, including the changed
birth boundary (producer remains ACTIVE with a retained pickup), pending-request
snapshot recovery, refused stale reservation progress and existing station/output
ownership boundaries (production-equipment-delivery-check4.log). Final native-port
compile/pilot/style/architecture/packagedJAR/nativeprep PASS in
production-equipment-delivery-native-prep.log. First local checks found a failed
text test-edit/longline and two constructor/base-type mistakes; these were fixed,
not masked with compatibility overloads. Actual producer→warehouse, new pick-use
and HOT adoption still require fresh R60; source checks alone do not prove them.

R58 axe proof update (no repeat run): axe-adoption-receipt.json binds pristine
birth→damage8 under forest-work:settlement-1-1→COLD FORESTRY OWNER_CLOSED/APPLIED
PLACE8sprucelogs to depot at19:48:53.290→unreservedreturnrev16at.333. Shared child
adoption requires stockoutput+equipment work together. Missing per-log points
may lie in543ms capture gap; absence was not an extraction failure. COLD axe
output/return is positive, HOT/per-log timing remains unproved.

### R60: pending acknowledgement is not a rejected transfer

731841a31/namespace8b4503c7-a119-4822-bf88-3e6773bd091d: producer27 actually
reserved and COLD took stonepick lot:production-resident-1-27-3 at20:31:05.506.
It then stayed at forge3580,72,2296, phaseTAKE/trip1, bodyIDLE/no travel/stockidle
at94752ticks. producer-read.json retains this discriminator. New port incorrectly
classified every reply except COMPLETED as rejection, including legitimate
PersistentExactEquipment.PENDING from a prepared COLD operation. The item owner
completed pickup, but parent returned to the now-empty source while already
holding it. No new nav/source defect is inferred.

Stopped early with20TPSack/currenttrace saved/graph; nativeallSaved20:34:03.566,
quiesced0at.794/JVM0/eightrootsrehashed BEFORE edits. diagnostic-stop.json and
immutable-exit.json. Actual warehouse delivery/newpick work/HOT remain unproved.

Only REJECTED replies are negative now; PENDING keeps the same continuation.
Authoritative matching settled item receipts are adopted before late transport
negative feedback. Added canonical-COLD closure counterexample to existing station
coverage: before fix expectedTO_DESTINATION but gotTO_SOURCE
(production-pending-receipt-before.log). Nine station cases PASS0skipped after
fix, style/architecture/main/pilot/packagedJAR/nativeprep PASS
(production-pending-receipt-check.log). The arranged canonical receipt tests the
consumer, not native leases/actor admission. Fresh R61 must establish the complete
producer delivery and mining continuation with SAME finite setup, not more stock.

### R61: all three manufactured tool classes actually adopted COLD

95fd9096a/namespace9c890e68-f285-4383-a7de-26828069e51a: five completecaptures,
23295events. New stonepick lot:production-resident-1-27-3 and stoneshovel
lot:production-resident-1-27-5 were actually carried by producer to ordinary depot,
then acquired by miners. Six dirt cuts/shovelwear6 and two coal cuts/pickwear2,
subsequent higher-revision unreserveddepot returns. New ironaxe
lot:production-resident-1-27-11 performed13 individual OWNER_APPLIED COLD logcuts,
including confirmed return after the first8; no manufactured tool was fixture-issued.
The initially blocked pick-first forge sequence now advances. adoption-evidence.json
and native-analysis.json own exact birth/use/effect/return identities. Setup is
finitearrangedmaterials, accelerated lifecycle: not rawselfsupply/20TPSperformance/HOT.
NativeallSaved20:43:25.781/quiesced0at26.011/JVM0/eightrootsunchanged before next edit.

Before HOT, static review found another reachable output race: a consumer can
reserve first, while producer still holds noncourteous WORK at the same machine
point. Existing model simply waited for that consumer, blocking its pickup.
The canonical model regression fails before correction
(production-output-consumer-race-before.log). Producer now relinquishes its own
activity immediately when an already reserved/collected output belongs to its
consumer, without touching that claim or requiring a return to the contested
point. Pending own requests first wait for their real acknowledgement; refusal
and positive canonical result remain separate. If the consumer abandons pickup,
existing acknowledged-output planning/staffing will offer delivery again.
Nine station tests PASS0skipped plus main/pilot/style/architecture/packagedJAR/
nativeprep PASS (production-output-consumer-race-check.log). Prior R61 uncontested
COLD chain is unchanged evidence, not a reason for another confidence replay.
Next R62 uses same finite basis, warmup to64k, player-free bounded HOT demand,
then next WORK window at20TPS to observe real physical work with the new tool.

### R62: new tools perform actual native HOT work at20TPS

Current2e73a5dd2, freshworldtools-r62-natural-seed140-20261116,
DBpm_tools_natural_r62_20261116, namespace7795e57e-a6d8-434b-8628-20fdc26cb214.
SAMEfiniteinputbasis; no replacement/job issued. COLDwarmup ended64569ticks;
HOTarea3424,2208..3679,2463 becameACTIVE20:58:54.879 with256core/400FULL.
Only next-WORK preparation was accelerated;20TPSack/real evidence start
20:59:30.880 at72036ticks. HOTregion observed35native residents.

Final completecaptureeea7daa5-9da5-4885-89ef-68758d170d77 contains7310events,
0errors/no state truncation. Newironaxe lot:production-resident-1-27-11 born
pristine20:58:41.845, then resident1-10/forest-work:settlement-1-1 actually
extracted8sprucelogs HOT after20TPSack. First matching itemwear event21:01:05.547,
OWNER_APPLIED nativecutat.551; unreserveddepotreturn21:02:04.690/revafteruse,
damage8. Complete hot-adoption-receipt.json owns exact birth/use/effect/return,
namespace/source/capture. Newstonepick lot:production-resident-1-27-3 also has
actual HOT cobblecut21:02:25.545 under mining-work:settlement-1-6 and matching
Actorwear2→3 at.542; no claim of a complete HOT mining return cycle from this.

Live dump was only an early hint, not terminal evidence. Once positive linked
work/return was visible, main stopped the observer, acknowledged20TPS, stopped
region, waitedSTOPPED/heldTickets0/remainingBodies0, then saved final complete
trace. activeMillis331522; no need to spend the remaining timer for reassurance.
NativeallSaved21:04:31.567/quiescedpending0at.774, alltaskunitsMainPID0;
eightcompiledroots rehashed unchanged BEFORE any later source/doc edit.
hot-stop-receipt.json/immutable-exit.json/observation-result.json retain it.
Tickquery snapshot: target20, average2.9ms/P50.7ms/P956ms/P9943ms over100ticks;
this is not a sustained throughput/scale benchmark. MAIN remained untouched.

This closes the scoped manufactured-tool delivery plus COLD supplier adoption
and new-tool HOT-work boundary. Finite arranged iron/cobble/materials are NOT
full raw-material self-supply or sustainable settlement balance; visual acceptance,
large scale and remaining paused migration families are not established here.
