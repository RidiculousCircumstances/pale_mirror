# CP-SAT economic planning migration

Current regression inventory: [Dec3 audit](cp-sat-regression-audit-20261203.md).
The six reproduced model losses are addressed by the
[batch-event model](cp-sat-batch-events-20261203.md). Forecast/admission progress
remains open. Component checks do not establish sustainable regional food/trade.

Accepted: replace production choice across all settlement chains with OR-Tools CP-SAT. Towns remain independent; no central redistribution, fictional stocks, credits or mandated trades. Physical resource owners and execution stay authoritative.

## Mapped replacement boundary

* `EconomicPlanner.evaluateDomestic` chooses local/import portfolios; `SupplyPlanner.assess/expand` chooses roots, recipes, purchases and fuel using `SupplyResources`.
* `OwnedProductionDemand` separately chooses manufacture/repair and then repeats material allocation using `ProductionChainAllocation` (PCA).
* `EconomicExportPlanning` chooses conditional exports with finite budgets. Native `FrontierV3OwnedManufacturing.Market.calculate` compares portfolios again.
* Station aliases preserve scoped inputs/heat/calendar in hypothetical PCA, but `ScopedAllocation.recipes` aggregates station identity; `SettlementProductionPlanning.choose` selects physical stations again.
* Eight native Drools classes implement mostly execution admission/derived local advice. No central Drools economic optimizer exists. Removing Drools cannot substitute for moving the actual Java choices.

## Delivery sequence and invariants

1. Replace recursive PCA branch selection with a bounded common CP-SAT material-flow model through its real consumers. Keep accepted quantities, causal dates, stock scope, heat, calendars, cumulative work/tool limits, and immutable failed trials. Reoptimize hypothetical earlier choices together rather than freezing a greedy prefix. Expose timeout separately from proven shortage. This is the first connected increment, not complete migration.
2. Pass all domestic targets to that model jointly with explicit policy priorities. Remove duplicate feasible branch selection in requests. Bring recipe/material alternatives and equipment manufacture/repair into the same candidate model.
3. Add funded purchase choices, conditional sale decisions and real dated cash constraints to the same solve. Remove old portfolio comparisons; keep actual quote/consent/funding validation.
4. Preserve selected station and project identity through accepted plan to physical admission. Shared extraction work is one operation with multiple outputs, explicit prerequisites and conflicts; compatible shared access is not a blanket slot exclusion.
5. Convert any remaining economic rule logic to typed model construction. Delete Drools only when all consumers have replacements; ownership/combat rules are not automatically replaced by an optimizer.

Pure solver runs off the Minecraft thread, one native search worker per solve, bounded global owner preparation admission. Limit model and search cost; record status, objective/bound, dimensions and duration. Keep accepted plan on incomplete preparation, never report solver timeout as zero capability. Future forecasts never become physical inventory.

Verification targets competing chains, shared and overlapping resources, scoped stock/heat, dated input/output, alternative fuel mixtures, invalidated acceptance and useful successor work. Use existing geographic composition for adoption; no food grants to prove production.

## First increment limits

The model uses separate variable-size batch events, expanding a compact model
when its production falls short of an optimistic material bound. A source's
explicit release curve remains authoritative; parallel harvests are not serialized
again. Event/flow capacity limits retain a feasible lower bound and mark incomplete
coverage. Accepted goals retain sufficient event layout independently of surplus.
Previously produced surplus keeps its origin event and release bound, rather than
becoming free stock. Hypothetical fuel/worker allocations remain replaceable.
Current accepted export release dates and existing-stock attribution are pinned
across later solves. Scoped single-slot workstations select one new external fuel
kind per batch; already local fuel is separate. Station heat remainders expire
during gaps. Physical admission retains chosen ingredients/fuel limits through
SettlementWorkAllocation; already accepted work/pickups remain obligations.

JFR event `io.farfrontier.palemirror.ProductionPlanSolve` records phase/status, model size, branches/conflicts, objective/bound and duration. The existing activity recorder enables it in the raw capture. A feasible result is not a proof of maximal capacity. UNKNOWN before any useful witness retains the prior accepted plan. A later unfinished priority retains the already backed witness and reports incomplete coverage; weighted objective optimality is not an individual item's maximum-capacity proof.

Policy for the first domestic solve is explicit: food, then restoration of currently missing productive capacity, then other targets. Within a tier the objective approximates relative target coverage, not an incomparable sum of raw item counts. Cost refinement follows feasible coverage; this is not yet the full financial objective.

The private runtime packages upstream OR-Tools v9.15 `Loader.java` under Apache-2.0 with one adaptation: reuse an already mounted resource filesystem before creating one. A fresh-JVM test solves against the actual shaded artifact through SecureJarHandler3.0.8's real union provider; normal Maven tests cannot establish this mod-loader boundary.

Native adoption exposed excessive Boolean expansion of cumulative source releases,
labour and tool wear: a captured 2790-variable/6930-constraint model spent its
200ms slice in probing without entering search. Exact plateau/affine-run encoding
halved full solve time on that captured model (about0.93s to0.43s, same optimum),
where element/table alternatives did not improve this case. Curves now share an
expression for identical count/data and omit quantities beyond the actual dated
horizon. No interpolation across a step, timeout increase or extra worker pool.
The regression checks finite wear and release boundaries through actual output.

Execution progress and forecast knowledge are separate. `Selection` and joint
allocation expose coverage optimality. `OwnedProductionDemand.Result` retains
explicit pending assessment purposes; independent capacity maps omit unknown
entries, source/export/sensitivity probes cannot veto the backed domestic plan,
and optional exchange comparison retains the usable decision on an incomplete
alternative. Existing stock owners still admit only real backed quantities.
Native trade diagnostics expose `pendingProductionAssessments`. A deterministic
regression expires the later tier and verifies the first food batch survives;
expiration before any witness still publishes no plan. Normal presolve remains,
but CP-SAT probing is disabled for the short search slices: the second captured
native model starts search after300ms with default probing versus a complete
optimum in183ms without it. This is measured on captured problems, not a claim
of universal solver speedup.

## Next economic Assessment replacement boundary

Replace the complete `SupplyPlanner.Assessment` decision, not only offer
variables inside PCA. Its consumer contract includes exact economic selections,
READY physical quantities, backed recipes, protected input dependencies,
late-recovery intent and complete restart bundles. `Demand.purchase` overlaps
unsecured recovery intent; it is not an independently purchased quantity.
`EconomicRestartFunding` must project the solver witness, rather than selecting
missing bundle parts after the solve. Retire the no-import comparison in
`EconomicPlanner.evaluateDomestic` when the common model owns that choice.

Important actual inputs: incoming already includes dated arrivals; undated
incoming/promised quantities may reduce replenishment intent but cannot fund a
dated process. Retain admitted dependencies before new work and do not duplicate
an unsecured existing order. `requiredInput` is one finite owner requirement,
including an already admitted late delivery. Scoped native input has no explicit
commitments: occupied stock/heat and promised output are captured separately in
`collectCoverage`/`localStock`; do not retain them twice. Keep consumption-prefix
deadlines via `DatedStockCoverage`, not just a terminal stock target.

Purchases need shared cash, offer quantities, aggregate-lot tariff alternatives,
shared preparation capacity and exact READY offer lines. Deferred intent remains
possible without becoming executable supply. Reconcile stays inside the selected
portfolio and does not invent a new supplier, cash or ETA. Fixed transport cost
belongs to the whole offer lot, not each consumer. Conditional export proceeds
remain distinct from settled cash.

`SourcingMarket.readyArrivals` now makes the READY projection before aggregating
by item: an earlier DEFERRED line cannot consume a later READY line's quota and
fabricate early material availability. Its regression follows the resulting
supply through dated production, in addition to checking the selected line.

Execution dispatch must remain independent from economic advice. The actual
cargo request, supplied station order and admitted meal already have stable
preparation keys; their delivery/attendance/dining preparation uses the existing
assigned-action scheduler with those keys and settlement CPU accounting. They
must not serialize behind this settlement's complete economic optimization.
This changes no worker acquisition, resource rights or result validation. Broad
forecast, market and unassigned employment decisions stay owner preparation.
Native evidence: an allocated wheat delivery had eight vacant couriers yet its
endpoint catalog stayed unstarted~60s on the shared settlement advice address;
JFR sampled heavy CP-SAT/protobuf work on all four owner dispatcher threads.
Partial supply itself already supports a smaller executable batch; do not add a
second station-order resize protocol based on its upper-bound batch count.

## Forecast isolation and useful execution (Dec3)

The native stack capture `build/cp-sat/dispatch/current-threads.txt` found all four
owner-preparation threads spending1130CPU seconds in1137elapsed seconds inside
repeated CP-SAT assessments.200ms per solve did not bound a Market invocation:
independent source, food and exchange probes ran many solves in one owner visit.
A short staffing cursor on the same address could therefore take minutes to finish.

* Heavy economic and purchase-quote preparation uses Pekko's separate bounded
  `pm-forecast-dispatcher` (two workers). Existing CPU accounting still charges
  settlement owners and rotates their queued continuations. Control/worker
  selection stays on owner preparation; admitted operations use assigned actions.
  There is no new scheduler or canonical owner.
* A `ProductionPlanningContinuation` captures one pure invocation. A typed exact
  query includes process/stock/scope basis, accepted/requested goals, priorities,
  arrivals and reservations. The retained optimizer advances one priority or
  refinement phase per visit. Completed results and UNKNOWN knowledge replay;
  a separate yield signal cannot be swallowed as an optional unknown. Completed
  models are released; bounded history never evicts the prefix and repeats it.
  Building a model plus one bounded native search remains the indivisible visit.
* `Purpose.DOMESTIC` finishes all local production, tool-demand refinement,
  sourced inputs and preparation-consumption reconciliation before normal owner
  acceptance. `PORTFOLIO_OUTLOOK` means those additional estimates are pending,
  not known zero. A later `Purpose.PORTFOLIO` calculation captures the current
  state and proposes a complete amendment through the same owner admission.
  Export extension changes execution, so it is never pasted onto an unrelated
  accepted plan as independent advice. Existing reservations/jobs remain with
  their actual owners throughout both passes.
* Each home has one active forecast/reply, rather than a request for each stock
  event. Changes accumulate in current owner publications and the successor
  captures their latest state. Food demand is an explicit basis dependency.
  Audit timing starts at accepted completion. An identical incomplete basis is
  not rerun indefinitely with the same seed/time bound; changed demand, material,
  capacity or market facts permit a new invocation.

This addresses orchestration, not the remaining financial CP-SAT migration or
proof of regional sustainable output. Forecast capacity from an earlier plan is
not automatically current after a domestic revision. The origin plan binding
in EconomyHandle remains authoritative; no stale stock or forecast grants work.

## Corrective controller boundary (Dec3)

The first phased integration still had one high-level starvation path: the
single active PORTFOLIO slot returned before reading fresh mandatory inputs.
A courier/consumption mismatch rejected it but left PORTFOLIO selected again.
Separate dispatchers and bounded solve phases alone could not close this hole.

Control now observes current inputs while an optional forecast is active. A
changed basis cancels that pure invocation after its running phase returns and
admits a fresh DOMESTIC successor under the same serialized settlement key.
Mandatory invocations coalesce further changes until their result. Rejected or
incomplete optional work returns control to DOMESTIC; incomplete suppression is
indexed by purpose as well as basis. Existing obligation checks remain intact.
This conservative invalidation may reduce optional forecast completion under
continuous change; it is not a claim that the financial/trade migration is done.

`inspect trade settlement:N` exposes `productionPreparation`: invocation,
purpose/captured tick, last accepted domestic tick, preemption/rejection counts,
outcome and continuation visits/query completions/cache hits/current phase.
These are disposable diagnostics, not canonical economic state. They distinguish
long live computation, stale adoption, unresolved search and missing wakeups.
