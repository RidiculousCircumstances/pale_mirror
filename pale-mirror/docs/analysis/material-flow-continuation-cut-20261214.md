# E2 material-flow support versus present readiness

Implementation predecessor edfedc621. Goal remains active E2–E5. Source evidence
justifies this connected correction; home3 alone does not prove all remaining
support sufficient. Do not deploy a suppression guard before the bindings work.

## Actual boundary map

- CP-SAT `Source`, `Need`, positive `Flow` and dated `Work` establish exact
  resource→input/fuel/root links. `connect` conserves quantities; ranks prevent
  manufacturing inputs from a cycle. `connectHeat` separately links physical
  station heat/remainders and expiry. Initial seed, scopes and dates matter.
- `Outcome.read` retains processes/releases and aggregate accounting. Its
  `Footprint` is optional JFR diagnostics and lacks exact dependency edges.
  `JointSelection`/`ScopedAllocation` project station aliases, source requests,
  workplaces and actual completion identities into `OwnedProductionDemand`.
  Exact material/heat links are lost at this projection boundary.
- `Definition.sourceRequests` preserve finite permits; `ProductionCompletion`
  follows an existing preparation→operation under the same real output identity.
  `ProductionWorkplace` preserves station/recipe/repair target and release dates.
  None alone states which source quantity funds each later input.
- `ProductionExecutionProgramme` preserves generation/ceilings and charged
  physical order IDs. Charges currently identify station/recipe/batches, not a
  material-event slice. CP event ordinals may change during refinement: do not
  equate them across generations or subtract physical consumption twice.
- `projectExecution` runs `SupplyPlanner.reconcileScoped` over current facts;
  `SupplyResources.available` is initialized from stock/dated arrivals. Newly
  planned outputs are NOT added as present/datelyconfirmed stock. Thus
  `backedRecipes` is an execution-readiness measure. Its absence is expected for
  downstream work waiting on a selected source/producer.
- `Execution.unbackedProcesses` subtracts backedRecipes; `needsLocalRenewal`
  unconditionally treats its positive result as lost backing. `hasUnbackedWork`
  similarly tests INPUT/heat at the station even while supply is underway.
  A fresh valid prefix can immediately start a second full CP computation.
- Stock remains sole resource authority: `EconomicResourceUse`, allocation
  remaining/grants and actual transfers bind canonical consumption. Parent
  intention is not another ledger. Source owners retain physical progress and
  sourceUse, station owners retain preparation/operation/output, logistics owns
  actual cargo, acknowledgements and transport outcomes.

## Missing bindings / constraints to preserve

The neutral witness needs ordinary immutable positive material+heat edges and
producer/consumer event references. Bind through ScopedAllocation's existing
alias→recipe/workplace/completion maps. Shared/local stock, dated incoming,
conditional purchases and selected source events must remain distinct. Current
Arrival carries quantity/time only; unresolved incoming identity is UNKNOWN,
never a nominal confirmed producer. Real purchase/completion identities must be
carried rather than guessed by equal quantity/date.

Retain partial-operation progress/charges, source outputPerBatch conversion,
actual custody/allocations, startup seed, tool backing, heat expiry and actual
recipient constraints. A produced intermediate replaces its predecessor through
an acknowledged existing identity, not by adding both to available resources.
Do not authorize another fuel mix merely because it is on hand if it consumes
another chosen step's support. The new projector interprets an already chosen
finite programme; economic alternatives remain CP-SAT's responsibility.

Do not extend the station-only Step into a union of unrelated optional domains.
Use a neutral immutable programme/reference contract, with bindings supplied by
the existing owners. Persist only selected-plan/real-order data that requires
recovery; no second event log or continuous journal. Disposable schema changes
need a fresh joint world/DB, not a save migration.

## Evidence and exit

`e2-value-checkpoint-native/experiment.json`:home3acceptedgen1 at311805,
result551098/.../443 still first-event jointvaluepending; stockadopted116grain/
22logs. Immediately LOCAL_RENEWAL311785 reasonUNBACKED_REMAINDER; unbacked70bread/
18planks. Independent model/publication quantities are not a new quota bug proof.

`e2-value-checkpoint-work-window/finding.json`:320698→324571,3873ticks/54.94s,
COLD100/restored20,no gifts/jobs/HOT/reset;152wheat/28logs extracted,53bread
output/30MEAL,hungry262→274,sales0,no flow gaps. Positive execution, not full
biology, ordinary throughput or sustainable regional service.

Exit cases: chosen source→intermediate→bread awaits its producer without false
renewal; disappearance of the only seed/tool/producer triggers review; the real
intermediate receipt substitutes once; stale/duplicate/refined results cannot
mint a second resource grant; independent ready sibling work continues. Graph
uses these same references/statuses and exposes incomplete evidence. Existing
12wheat-disappeared renewal regression remains true. No long acceptance run
before the fixed-chain interpreter and actual receipts are connected.

## Current implementation checkpoint (01:16 UTC; not delivered)

Positive CP material/dated-heat witness now follows Outcome→ChainAllocation→
Definition→SettlementProductionPlan. Source bindings carry exact selected Use and
bounded explicit old-Use continuations; station bindings preserve actual current
completion where selected. Stock-owned ProductionMaterialProgress acknowledges
actual extraction output (not cumulative carried part) and fungible Recipe output
(actual operation quantity, not staged cap). Hooks run after COLD apply or HOT
Observed(APPLIED), never native preview. No new inventory/permissions/executor.

Adviser found two concrete losses before deployment: expanded PortfolioCalculation
changes query UUID, and legal retained jobs carry older Use. The witness now has
an inherited physical invocation identity independent of query IDs; source
continuation aliases come from the selected witness prefix. Same-invocation
refinement rebinds physical receipts to current event slices; a new invocation
does not inherit completed work as new output. Bounded acknowledgement overflow
marks evidence incomplete rather than granting fictional fulfillment.

Current grammar is disposable schema376/resource35/economy14/extraction8/
cultivation13/forestry6. New fields are serialized through existing joint
checkpoint grammar; NO backward migration. Live remains edfed/schema375.
Graph projects selected edges and stock-applied receipts directly, explicitly
not current inventory or readiness. The fixed-programme support interpreter and
renewal consumer remain next: this checkpoint does NOT yet fix false renewal.

Checkpoint **3efef8370** retains exact actual ingredient mix with each stock
recipe effect. Receipt→event assignment checks that mix, so a same-product
alternative cannot silently retire a different selected input. Graph edges link
each acknowledgement to its current event slice; this is not inventory proof.

Checks:73340 PASS portfolio/chain+2existing projection cases before receipts.
80204 FAILED private helper access;24658 FAILED guessed MiningJob.sourceUse;
53471 frontier29tests PASS, NeoForge FAILED overbroad replacement in unrelated
ifPresent. All corrected from current source; failure logs retained.46948
source regression+NeoForge compilation PASS;8727 graph compile PASS.
**42613 PASS/collected** latest3connected boundary regressions incl actual
partial station output/recovery/refinement/new invocation, native preview/
ambiguous/APPLIED/unused, old explicit source Use versus unrelated Use and new
extraction amount versus cumulative cargo. No full-suite/package/native claim.

Next: validate the residual fixed witness against actual current shared/local/
held/in-transit resource pools and live predecessors. Reuse current completion
normalization and exact input custody/remaining heat; no duplicated fuel debt.
SharedCapacityAllocation can resolve overlapping eligible pools. READY, expected
predecessor wait, known support loss and missing evidence must remain distinct.
Timber's rate-only supportChange is not a positive validity proof. Retain true
missing seed/tool/source renewal and remove migrated re-selection paths.

## Recording-dependent production facts removed

New source-proven defect: SupplyPlanner.describeSelected reads stockDraw and
localDraw from optional JFR Footprint; OwnedProductionDemand uses its
unallocatedSharedSupply for open-source needs. With recording disabled that
footprint is absent. A selected local input was counted as another warehouse
requirement, and free residual supply disappeared from open-needs assessment.

**a564450ea** makes the immutable material witness retain all positive available
sources, including sources with no outgoing selected edge. Its balance derives
stock/local draw and shared residue from the same selected quantities. Both
production consumers now use that ordinary execution data; optional Footprint
remains diagnostic. **29176 PASS/collected**36chain cases+existing projection
case, two extended: local-station input/fuel is not reordered, plan equality
with actual JFR capture off/on, and unused7units remain visible despite no
outgoing flow. No native/deployment/balance claim. Still live edfed.

Minor following WIP removes an unused Definition builder and hoists repeated
input/arrival/fulfillment projections outside nested graph/receipt loops. It
changes no execution authority; batch compile with the residual consumer.

### Next implementation boundary from current source

OwnedProductionDemand.Input currently has captured source witnesses/processes,
not source-owner states or a positive current backing verdict. Add a bounded
neutral source-support publication from the existing field/forest/mine adapters
if the fixed interpreter needs it; do not smuggle domain owners into the
programme or read missing data as valid. NeoForge Manufacturing.Input already
has those current independent owner captures.

A pure residual support check can use the existing integral shared allocator:
actual unclaimed/held/local/delivery pools first, then finite remaining selected
producer output (as hypothetical capacity, never ledger stock). Include all
remaining predecessor input requirements, so an unsupported producer cannot
cover a downstream deficit merely by its nominal output. Original ranks exclude
cycles. Normalize active operations/heat via the existing completion path.
Root consumption and already charged physical orders must not become new work.

SupplyPlanner.describeSelected is an aggregate descriptor, not this proof. It
can be factored to describe fixed residual stages without a new selection;
current projectExecution instead calls reconcileScoped and independently
reselects the branch/fuel mix. Its existing remaining allowance and exact
currentCompletion/effectiveOrder hooks remain useful and should be preserved.
