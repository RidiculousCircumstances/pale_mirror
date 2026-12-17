# Economy causality and execution migration

Initial goal: 12 December 2026; execution-first revision accepted 13 December 2026.
Active goal1797168277. Implementation is selected by CONTINUITY.md.
This is the implementation/migration plan; the ledger alone records current
progress, refs, runtime identity and active processes. Goal scope is the complete
active economic contour, not merely a new model or a successful repair.

## Outcome and boundaries

A demand can be followed through the chosen alternative, dated prerequisites,
stock admission, worker/equipment assignments, physical execution, result and
replanning. Independent ready work progresses while unrelated work waits.
Decision, confirmed commitment, actual custody and realized output stay distinct.

Use existing Pekko owners, bounded assigned-action/forecast dispatchers, Drools
local policy and bounded batch selection under [the current planning contract](economy-planning.md). Owners retain their business state. A common
contract describes commitments and references owner results; it is not a second
stock ledger, worker roster, job state machine or workflow service. Small reusable
execution/diagnostic contracts must have real migrated consumers.

The first connected contour is fields/grain + forestry + tool manufacture/repair
+ fuel + baking + logistics + actual meals. Other current production and trade
follow. Hive implementation is excluded; common contracts must not belong to
food/guard business owners and must admit future consumers without those owners.
Tactical combat remains on its existing fast path, independent of economic solves.

Keep geographical terrain and physical passability. Plan batches, trips and work
areas; local owners retain cells and route details. Cyclic resource reproduction
(e.g. wood/tools/wood) is represented by finite dated batches with real initial
resources; an impossible bootstrap must be reported rather than invented.

## Current execution order — accepted 13 December 2026

Execution and diagnosis migrate together. Existing M0–M6 identifiers below remain
workstream/evidence references; this E0–E5 order supersedes their former execution
order. Retain delivered useful code and factual evidence. New graph-only breadth
is not a milestone without a connected execution consumer and explanation.

### E0 — Concrete dependency inventory and neutral continuation contract

Reuse the existing producer/caller map and inspect the exact first-slice boundary:
economic choice, stock admission, station supply, courier preparation/route,
actual stock transfer, machine attendance/heat and output. Record each wait's
current representation, producer, wake registration, result consumption, successor,
interruption/recovery and graph/trace consumer. Expand this inventory with each
connected cut, not through another open-ended whole-repository discovery pass.

Unify the missing parts of existing OwnerDependency/OwnerOperationDependency,
activity continuation and ready-result delivery. Distinguish one-shot operation
or calculation result, changing owner fact, and clock deadline. Describe consumer
operation/generation, concrete dependency, reason, continuation and outcome from
the data that execution actually retains. Preserve AND/alternative/lookahead
meaning; a wake requests bounded revalidation, not automatic work authority.
Avoid forcing recurring facts into invented one-shot jobs or adding a second
workflow/state owner. Closures/predicates remain executable adapters; diagnosis
needs immutable typed references to the condition they implement.

### E1 — One complete bakery execution and explanation slice

Economic selection -> admitted exact input/fuel/worker witness -> supply request
-> courier/route -> stock-confirmed transfer -> station work -> actual output.
Implement the shared contract through these participants, using real operations
and existing queues/owners. Derive graph edges and bounded transition events from
the same waiting/ready/consumed records. No separate handwritten bakery business
graph. Keep immutable catalog topology separate from observed execution.

Expose the earliest supported blocker(s), responsible producer, current phase,
expected wake and provenance. Missing/mixed evidence is UNKNOWN. Distinguish
queued/computing/ready/received/applied, changed conditions and explicit refusal.
Verify result-before-wait, duplicate/stale reply, cancellation/refusal, recovery,
shared scarce inputs and sibling progress through current production consumers.
Exit: a real completed batch and a concrete stopped/deferred case are explained
by the tool from actual execution dependencies; types/nodes alone do not pass.

### E2 — Complete the recurring food/tool/fuel contour

Extend E1 through fields/grain, wood, tool manufacture/repair, fuel, output removal
and meals. Each connected block includes execution, its explanation and next
iteration. Reconcile selected quantities/capacity/dates with actual allocation,
work and receipts. Fix measured stalls and expose real capacity limits. A carried
portion or hypothetical source is not completed household service.

#### E2 material witness and predecessor continuation

Current fixed-chain cut, detailed in
[material-flow continuation](analysis/material-flow-continuation-cut-20261214.md):

1. Preserve positive material and heat flows from the **same qualified solver
   witness**, including event identity, quantities, dates, scope, stock/arrival/
   purchase provenance. This is ordinary immutable plan data, independent of JFR.
2. Bind those references to existing selected source uses, completion/output
   identities, canonical allocation uses and physical orders. Scope aliases,
   partial batches and later programme refinements must not duplicate funding or
   reinterpret an old order as a different CP event.
3. Project executable work from that selected dependency programme. Distinguish
   ready input, waiting selected predecessor and lost/unknown support. Waiting
   does not create stock permission or trigger another economic choice by itself;
   lost seed/tool/producer, insufficient allowance and forecast drift still do.
   Remove migrated independent recipe/fuel re-selection and readiness-as-loss.
4. Derive graph/trace from the same admitted programme, bindings and receipts.
   Missing/mixed evidence remains unknown; no diagnostic-only business truth.
5. Verify source→intermediate→bread waits without repeated renewal, real seed or
   producer loss causes review, and actual intermediate receipt replaces the
   promised input once. Then check recurring geographic execution and recovery.

Do not replace this cut with an `if (quota > 0)` exemption, add hypothetical
output to spendable stock, or invent another workflow/inventory/coverage owner.
Existing owners retain authority. No new giant station Step union is required.

### E3 — Remaining existing production and regional trade

Migrate mining/metallurgy, textile/medicine, arms/ammunition and remaining active
supply/trade families using the same neutral contract. Preparation, current funds,
provisions, crew absence, dispatch, cargo and payment stay causally connected.
Do not require every settlement to be locally self-sufficient. Four retained
trade failures remain open evidence, not a separate excuse to ignore production.

### E4 — Autonomous regional recurrence and sustainable balance

Use the existing geographic runtime and supported acceleration when faithful.
Observe actual repeat harvests, manufacture/repair, fuel renewal, baking, meals
and economic trade without gifts/forced assignments or consumption of startup
stock masking a deficit. Separate startup investment, biological cycles, capacity,
economic choice and technical waiting. Require explained and adequate sustained
regional service, not a single full store or a transient hunger improvement.

### E5 — Full adoption and removal audit

Remove replaced wait/reselection/indirect execution-graph paths in each migrated
slice; no enduring double execution. The final audit checks all active producers,
consumers, load/recovery paths and diagnostic/admin coverage. Detailed recording
may be disabled without changing gameplay. Preserve bounded CPU/state/storage,
separate tick and wall time, and keep the hive implementation excluded.

## Baseline composition (419f62c8a) and replacement map

Paths below are relative to the implementation. Java package roots:
F = pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3;
N = pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3.

| Boundary | Actual producers/consumers | Migration / removal |
|---|---|---|
| Needs | F/model/ownership/HouseholdFoodDemand, HouseholdFuelDemand, OwnedCropDemand | One quantified root with horizon, urgency and existing coverage; preserve immediate versus reserve demand. |
| Field capacity / tools / labour | F/model/FieldWorkDemand, FieldSupplyCapacity, FieldWorkForecast; F/model/ownership/OwnedFieldEquipmentDemand; N/FrontierV3ResidentStaffing, FrontierV3OwnedManufacturing.Input | One workload assessment for ready and admitted upcoming work; remove independent workforce policy and redundant adapter after all callers move. Actual tools still bound actual dated supply. |
| Equipment alternatives | F/model/ownership/OwnedProductionDemand; F/model/EquipmentStockProjection; F/model/tooling/EquipmentWearValuation | Same selected material/target/wear witness through costing, funding, stock and execution; no independent re-selection of a funded recipe. |
| Common planning | F/model/supply/ProductionChainAllocation, SupplyPlanner, ProductionPlanningContinuation; N/FrontierV3OwnedManufacturing | Retain bounded solver/continuations; separate root/fact construction, alternative evaluation and accepted-plan projection. Remove superseded recursive/partial-policy choices only with migrated consumers. |
| Accepted decision | F/model/ownership/SettlementProductionPlan, SettlementProductionPlanning, SettlementWorkAllocation, ProductionCommitments, ProductionSourceCatalog | Normalize dated commitments and typed dependencies across source/station/transport/consumption. Existing Step accepts only PRODUCTION_STATION; do not extend it into a giant record of unrelated optional fields. |
| Stock / exact tools | N/ownership/PersistentResourceStock, PersistentExactEquipment; F/model/ownership resource and equipment admission | Sole mutation authorities. Consumption/manufacture/repair/trade share admitted quantities; owner receipts reference accepted commitment and exact generation. |
| Sources | N/ownership/PersistentCultivation, PersistentForestry, PersistentExtraction; F/model/ownership/CultivationWorkReview, ForestryWorkReview, MiningWorkReview | Publish real phase, productive result, retained cargo/work and explicit unmet prerequisite. Source exploration/land/tool preparation is linked to its consumer need, not silently discarded. |
| Stations | N/ownership/PersistentProductionStation; F/model/ownership/ProductionStationOwner, ProductionStationOwnerState | Consume selected station/material/heat/target witness; no fresh economic recipe choice during effect admission. Retain attendance and native handoff. |
| Logistics | N/ownership/PersistentLogistics, PersistentTransport; F/model/ownership/LogisticsReview | Publish confirmed pickup/delivery/return and exact waiting dependency. Distinguish proposed supply, reserved load and cargo physically delivered. |
| Staffing / meals | N/FrontierV3ResidentStaffing, ownership/PersistentSettlementActivity; F/model/ownership household jobs | Use common workload/accepted needs; preserve worker calendars and actual meal consumption. A carried portion is not a completed meal. |
| Trade / finance | N/ownership/PersistentTrade, PersistentFinance; N/FrontierV3OwnedTrade | Link preparation, confirmed counterpart/funding, provisions, absence, shipment and payment; speculative offers do not cover demand. |
| Diagnosis | N/FrontierV3EconomyGraph, FrontierV3OwnedTrade.productionModel, activity recorder; pack tools/economy-observatory | Derive cause chains from accepted commitment IDs and actual owner publications. No inspector-triggered simulation work or second canonical graph. |

This map is the replacement boundary, not permission to delete whole named files.
Before each cut enumerate exact active callers, registrations, snapshots/codecs,
fixtures and diagnostic consumers. Unreferenced or replaced paths can then go.
Historical kernel helpers still used by bootstrap/offline tools are not proven dead
from their names. Move a real retained consumer before removing its old path.

## Target contract

- A root records quantity, service horizon/deadline, policy priority and actual
  coverage. Prices/utility and worker opportunity cost retain their current units.
- Essential household service is explicit, distinct from discretionary monetary
  utility. Compare attainable essential coverage before money in the SAME local
  and trade models; retain real cash/material/crew/deadline constraints. The
  current metabolic target names service over the common horizon; early dated
  obligations remain separate. It does not prove continuous timely feeding.
- A selected commitment records stable identity, economic generation, responsible
  owner, intended output and dated input/capacity prerequisites.
- Actual owner results distinguish proposed, admitted, executing, completed,
  invalidated and cancelled work. Waiting records the concrete missing fact,
  authoritative producer, next wake event/time and age. Waiting for preparation
  occupies no CPU worker. A physical job may retain its resident, cargo/tool and
  attendance obligations; this is not freely reusable labour.
- Owners recheck their resources/authority at application. A failed assumption
  reports deviation; the economic owner revises the affected commitment. Delivered
  goods, earned labour and cargo custody survive legal replanning/interruption.
- Independent branches prepare concurrently under existing budgets. Current
  movement has priority over bounded lookahead; no aggregate wait fences a ready
  sibling. No global world-revision equality for unrelated economic advancement.
- The diagnostic view joins these references with source tick/revision. Mixed
  owner publications are labelled; planned readiness and observed readiness are
  separate. Optimizer UNKNOWN/incomplete is not proven absence or unprofitability.

## Workstream contracts and retained evidence identifiers

### M0 — Current map and migration contract

Deliver this plan plus a bounded symbol/caller inventory for the first cut. Route
obsolete normative requirements to history as their live replacements are adopted;
do not silently treat old WAL/kernel contracts as current snapshot-owner rules.
Keep current evidence and distinguish architectural concerns from proved defects.
Exit: affected decisions, owners, waits, effects and successors mapped; no plan-only
claim of completed migration.

### M1 — Common cultivation workload, equipment and staffing facts

Implement a pure common assessment using existing FieldWorkForecast/Agronomy.
Separate actionable labour from admitted upcoming crop work (GROWING still needs
future tool renewal). Use actual home, viable soil/climate, admitted sowing, site
phase, per-crop receiving stores, worker capability/calendar and retained permission
facts. Tool absence must not shrink the demand intended to procure tools.

Connect manufacturing initial/refined needs, field supply candidate workers and
resident staffing to this assessment. Delete OwnedFieldEquipmentDemand's separate
workforce calculation/adapter when its real callers have moved. Preserve physical
supply limits from actual usable tools; a proposed worker/tool is not dated output.
Expose the assessment/deficits through existing production diagnostics as needed.

Verify a ready workload exceeding baseline staffing produces matching equipment
concurrency before grants arrive; no-work/growing-only, invalid/dry/foreign sites,
held tools and finite wear remain meaningful negative cases. Reuse existing land,
forecast and manufacture tests. Exit: one real shared calculation consumed on both
sides, removed duplicate policy, packaged and deployed; not whole food acceptance.

### M2 — Accepted commitments and selected witnesses

Separate model construction, selected economic alternatives and physical projection
in OwnedProductionDemand/FrontierV3OwnedManufacturing. Extend the existing accepted
plan with typed source, station, shipment and consumption references. Preserve
selected material/fuel mix, station/project identity, amounts and causal dates.
Costs, funding and runtime must refer to the same witness.

Connect one full wood/tool/fuel/grain/bread portfolio; then all recipe capabilities.
Delete replaced independent re-selection paths and compatibility modes in the same
cut. Test material alternatives, shared scarce input/worker, timed arrivals,
partial completion, retool before exhaustion, exhausted bootstrap and incomplete
solver results retaining valid work. Exit: an accepted portfolio projects to
consistent owner requests with no extra economic solve during ordinary adoption.

### M3 — Explicit waiting and causal joins

Use existing owner-operation/generation IDs and ready-result delivery to associate
prerequisites with their continuations. Add only the neutral vocabulary missing
from real consumers. Waits identify their producer and wakeup; terminal refusal,
unknown geometry, no current material, resource conflict and calendar wait differ.

Connect source work, stock, station, logistics, staffing and meals. Replanning must
not erase an executable obligation accidentally or retain a permanently invalid
one. Preserve existing exact custody and interruption recovery. Verify result-before-
wait registration, sibling progress, superseded replies, cancellation with cargo,
semantic deadlines and recovery through existing snapshots. Exit: no selected
participant relies on an unaddressed poll as its sole progress mechanism.

#### Causal dependency graph and targeted traces — accepted 2026-12-13

Derive the graph from the same typed dependencies, selected commitments and owner
result references used by execution. Extend the existing economy graph/admin;
do not keep a separate hand-written business graph, mutable operation store or
workflow engine. The vocabulary is domain-neutral; hive implementation is excluded.

Deliver in connected cuts, starting with equipment and the food contour:

1. **Structure before a run.** Expose consumed/produced facts, authority, waits,
   wake producers, failure/cancellation outcomes and successors from actual
   contracts. Check missing producers, unconnected continuations and incompatible
   facts before expensive runs. A Java call graph is not a business dependency map.
2. **Accepted-plan graph.** Join selected roots, concrete commitments,
   preparations/operations, resource/capacity assignments and results by stable
   IDs. Distinguish mandatory prerequisites, alternatives and optional lookahead.
   Check quantities, exact resources, shared capacity and dates of the SAME
   witness. Speculative offers and unfinished solves are not confirmed supply.
   Delivery requests and retained executions are separate nodes. Request identity
   can survive a changed station order: distinguish identity from current manifest
   coverage, current port allocation and the execution's original economic purpose.
   Reuse existing stock/logistics predicates; cleanup is not delivery success.
   Renewal cycles are legal with finite dated stages and real initial resources;
   report an unsupported bootstrap rather than reject every cycle.
3. **Live owner overlay.** Show plan versus fact, stage, missing condition,
   responsible owner, next wake event/time and wait age. Preserve source
   tick/revision/generation and collection completeness. Mixed, stale or absent
   publications mean UNKNOWN, not a proved failed handoff. Inspection schedules
   no business work, loads/reads no native chunks and mutates no gameplay state.
4. **Explain evidenced contradictions.** Surface missing allocations, conflicting
   exact resources, selected/executed witness drift, premature output credit,
   waits without continuations and ready results not adopted. Distinguish queued
   delivery from a genuinely missing wake; age alone does not prove a lost wake.
   Follow the root to its first unsupported prerequisites, preserving independent
   blockers and uncertainty rather than inventing one cause from partial evidence.
5. **Bounded explanation traces.** Record dependency/stage changes and terminal
   receipts, not every movement or repeated poll. Bound current causes and expose
   truncation/coverage. Select a root/operation to correlate existing activity/JFR
   tracing only where a material uncertainty remains. Do not increase limits to
   conceal inadequate instrumentation or infer full timing from a trace tail.

Exit: inspect the connected food/tool contour from demand and selected witness to
actual result or first evidenced blocker. Meaningful existing/new checks cover
missing results, result-before-wait, superseded results, resource conflicts and
successful handoffs through real consumers. Admin reports unknown/truncated
evidence honestly; inspection has no gameplay effects. Extend the same joins with
each M5 family and include them in the M6 audit. A rendered diagram alone is not
completion. Implement alongside migration, not after all other families are done.

### M4 — Complete food contour and readable diagnosis

Carry root/commitment/operation references through fields, logging, tool service,
fuel preparation, baking, delivery and actual meals. Existing admin graph expands
from a food deficit to the earliest evidenced blocker and responsible owner. Show
forecast versus actual output/time, and labour lost to each wait/operation.
Record selected/declined alternatives with known constraints/cost terms and solver
status, never invent a single cause for an unproved optimum.

Use prepared scenarios only to test the selected boundary, then ordinary autonomous
regional operation without food/resources/forced assignments. Accelerate long
functional intervals, retain exact flow endpoints/gaps and restore normal speed.
Observe initial capacity deployment separately from recurring operation. Exit:
completed food/tool/fuel renewal and a causally explained regional balance over a
representative growth/consumption interval; technical stalls are fixed, real
capacity/specialization constraints remain explicit.

#### Connected equipment-selection refinement

The mapped M4 continuation removes preliminary per-candidate equipment funding
solves in OwnedProductionDemand. Prepare bounded manufacture/exact-repair options
and select them jointly with food and other work using the bounded batch planner.
A common service demand caps concurrent units and productive wear across all its
alternatives and prevents one output serving several demand pools. Exact repair
identity remains globally single-use. Project the actual selected recipe/material/
station/target witness; delete the old funding loop rather than retain two paths.
Selected purchases join this same CP choice: fixed arrivals/confirmed obligations
remain fixed, while admissible optional offer quantities and transport tariffs
share the captured cash/crew/preparation constraints. Preserve exact approved lot
terms and ordinary consent for changed quantities. Exact lot tariffs and invoices
are charged once; chosen purchases survive the full witness and refinement.
A selected-result assembler rebuilds public targets/supply/requests/source and
workplace witnesses instead of reusing the preliminary sourcing assessment.
Freeze consumer-pool service prices independently of tool speed/kind; charge
option-specific productive-use work as expense on capped assigned wear. No slow-
tool bonus from adding workPerWear to positive benefit. Remove early per-tool
funding and early hint cash allocation together when all alternatives are exposed.
Do not infer source output from tools that are merely planned. Source/proof map
contains the current caller chain and remaining integration/verification questions.

### M5 — Remaining active economic chains and trade

Apply the same selected-witness/admission/result contract to mining/metallurgy,
textile/medicine, armament/ammunition, other admitted recipes and freight/trade.
Shared access excavation charges once; partial resource outputs and tool wear
remain real. Trade accounts for production preparation, provisions, crew absence,
physical shipment, deadline, price, delivery charge and actual payment. No mandated
trade or omniscient transfer. Different settlements select independently.
Exit: every reachable economic resource-withdrawal/assignment path is accounted
for, no alternative old economic coordinator remains, each migrated family has a
useful terminal/successor check through its real consumer.

### M6 — Legacy removal, operational adoption and goal audit

Delete proven unreachable/replaced orchestration, legacy economic adapters/modes,
obsolete fixtures/commands and stale normative hooks. Keep unique live obligations
through current consumers; no backwards save migration for disposable worlds.
Inventory candidates and actual removals, compile/check registrations/codecs/docs.

Build from clean identified commits; install through pack scripts. Use compatible
joint restart when content/schema permit and fresh paired world/DB when needed.
Keep prepared/steady-state comparisons explicit across resets. Verify installed
hash, source, process, catalog, world, all owners and current admin stream.

Audit original goal against concrete source/runtime evidence: coherent decisions,
parallel sibling progress, bounded work/state, no duplicate mutation authority,
causal diagnosis, legacy removal, recurring regional food/tool/fuel and real trade.
One repair, a green unit suite, an empty exception log or new record types is not
completion. Reuse valid focused evidence rather than rerun reassurance campaigns.

## Execution and estimates

Main implements; canonical read-only progress adviser reviews material design or
experiment uncertainties without edits/approval authority. Commit coherent slices;
no push without separate authority. Each substantial report names current cut,
verified behavior, uncertainty, remaining cuts and nearest milestone estimate.
M1 can be bounded after caller/fixture inspection; whole migration ETA is unknown
until M2's actual replacement/adoption inventory is closed. No fabricated percent
or human-day estimate. Disk/RAM and raw capture budgets remain project-wide rules.
