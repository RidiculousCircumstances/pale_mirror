# M2A selected production witness

Baseline7f2e20715. Part of economy-causality-migration M2, not full M2 completion.

## Actual path and mismatch

OwnedProductionDemand.calculate selects finite exact RepairService tokens through
ScopedAllocation.withServices and the common CP portfolio. That selection contains
station aliases, exact item/condition, actual material/fuel mix and release dates.
ScopedAllocation.workplaces explicitly excludes services. Result keeps the repair
Request but loses its selected station/material witness. StationSupplyPlanning
allows repair to bypass workplace matching and selected-material restriction.
SettlementWorkAllocation has another no-workplace ingredient expansion path.
projectExecution cancels repair input roots by a fresh reference-material choice.
Thus repair and ordinary manufacture represent the same economic selection through
different execution contracts. This is a concrete source mismatch, not a measured
claim that every native repair fails.

## Connected replacement

- Extract nested OwnedProductionDemand.Workplace/WorkplaceRelease into neutral
  ProductionWorkplace/Release. Key is station + recipe + optional exact maintenance
  target. An exact repair is distinct from another target with the same recipe.
- ScopedAllocation retains service metadata and projects ordinary/repair selected
  processes through the SAME workplace witness. Keep public service-token exclusion
  from fungible recipe output; a hypothetical service never becomes inventory.
- projectExecution retains exact selected repair mix/target/station, drops obsolete
  forecast dates and removes cancelled repair's actual input quantities. No CP
  solve or ingredient reselection is added during ordinary projection.
- StationSupplyPlanning requires the matching selected witness for NEW work and
  restricts material selection for repair too. Current stock can reduce the next
  physical batch but cannot substitute another unfunded ingredient/station/target.
- SettlementWorkAllocation uses the same key and removes no-witness ingredient
  expansion. Already admitted orders retain their own exact inputs/continuation.
- SettlementProductionPlanning uses exact target-aware lookups for materials/fuel.
  Existing owners, stock admission, custody/native effects and generation checks
  remain canonical. Values are transient, not a persisted second execution state.

## References and checks

Production callers: ScopedAllocation.workplaces(all three forms), execution
projection, SettlementProductionPlanning.choose/step, StationSupplyPlanning.prepare,
SettlementWorkAllocation constructor/workplace/prepare. Existing direct tests mostly
OwnedProductionDemandTest; one dated WorkPlace fixture there. Search must show no
remaining retired nested types or deleted fallback after the cut.

Meaningful connected edges: selected repair at one of two capable stations must
stay there; exact target and selected available plank survive projection despite a
cheaper alternative appearing; disappearance does not authorize substitution;
two targets cannot share a repair witness; partial selected material supports a
smaller valid batch; cancelled exact repair frees its selected input obligation.
Reuse existing finite service, repair/custody, ordinary heat/material and projection
checks. Update old handwritten unwitnessed fixtures to the new selection contract
rather than restore a legacy runtime bypass. No natural repair-choice quota.

This cut alone does not add source/shipment/meal commitment references or complete
causal diagnosis. Those remain M2B/M3–M6 in the full active goal.

## Delivered M2A

Source f44087357b403d3ce7ba8fa4887d520d1c763f87, tree997b25640132fc293854b2071300c5c57533cc37.
101 checks pass:77OwnedProductionDemand,14EconomicResourceAllocation,
10FrontierArchitecture. Existing split-warehouse fixture now supplies a selected
workplace. Finite-output admission fixture explicitly captures two selected batches
and admits against one actual remaining load; it is not a solver selection proof.
New connected repair regression covers selected station among two, exact target,
alternative appearance/disappearance, no optimizer in projection, condition change
cancelling selected inputs, and recovery after stock admission before station or
economy publication. jar/verifyPackagedJar and clean identified rebuild pass.

Compatible native joint stop/save/restart kept world
natural-tool-service-seed140-20261212, DBpm_main_tool_service_20261212,
namespace684adae0-3a16-4f6f-b0fc-cd11b6c1142b. Installed SHA256
f22c12b23681751d996cf4ce3dc9c17b62fbac1711ff07df15b0e15973b84921.
Fresh process410961cd-21d3-444b-938d-239ea0874fdb REGISTERED330/recovered330/
failed0/bodyConflicts0 at165516. All12 production models became ok by166928;
all12 trade diagnostics expose real selected production workplaces at167196..167220.
No repair was selected in that snapshot; this proves ordinary native adoption and
recovery, not natural repair execution or sustainable food/trade. No food/resources,
assignments, rollback, HOT loading or acceleration were introduced.20TPS restored/
retained. Receipt/logs in implementation build/economy-causality-migration/m2a-*.

## M2B inventory started: source/shipment/consumption joins

Keep these existing identities instead of introducing another execution store:

| Boundary | Current authoritative value / consumer | Remaining gap to map/replace |
|---|---|---|
| Accepted station request | SettlementProductionPlan.Step.id + producer; stock Allocation; StationSupplyOrder.output | M2A fixes selection handoff. Existing order remains authoritative after admission. |
| Delivery | EconomicResourceUse(step, producer, destination, item); LogisticsJob.economicUse; CargoDeliveryNeed | Preserve/extend actual causal links, not a second shipment phase record. Read request readiness/cancellation before changing protocol. |
| Meal/other consumption | ResourceConsumptionCommitment(id, justification, consumer, sources, executionPurpose); Slice | Existing accepted use can precede physical activity. Link planned source/output to actual use; do not duplicate carried portions or consumption receipts. |
| Selected source | Result.chain PlannedProcess(process/product/batches/inputs/fuels), Definition.sources; Input.Prepared.sourceUses | SourceUse supports captured-source validity but does not name a physical accepted source job. Field sources group by crop; live OwnedForestrySupplyCapacity groups virtual serial visits by product and exact axe, with worker-specific labour; mining opportunities preserve project ID. Do not pretend every forecast selects exact cells/trees. |
| Fields | FrontierV3OwnedCropDemand.Advice and FrontierV3OwnedCultivation.advanceHome read economy plan.shortfalls/supply plus HouseholdFoodDemand; staffing has another read | Need one agreed request/coverage view with retained current work and explicit unmet part. Preserve urgent food policy/import safety; do not replace it with selected-only quantities that erase unmet needs. |
| Forestry | FrontierV3OwnedForestryWork.timberNeeded/rankTrees read stock.allocations.rawRequirements, forestry prospecting reads same + FuelProspect | Aggregate raw need is not proof of a specific selected or funded source project. Follow source admission, job continuation, stock arrival and retirement before connecting typed references. |
| Mining | FrontierV3OwnedMining.Preparation preferred mining-opportunity process from plan.chain; otherwise shortfalls/FuelProspect | Retain chosen project identity and distinguish preview/opportunity from admitted extraction. Reuse current MiningSourceOpportunity. |
| Recovery | SettlementProductionPlanCodec shared by economic/stock states; source/job codecs own phases | M2A values transient, no schema change. Persist only missing accepted causal links in the sole plan/owner state when required; do not retain a transient forecast as current physical authority. |

Next connected cut must cover accepted need -> source-owner request -> retained
work/result -> stock publication/wakeup, including independent sibling progress and
rejection/review. Finish the caller/resource/continuation map before selecting a
schema change. Do not start by creating a generic workflow engine or unconsumed IDs.

### Publication boundary to resolve in M2B

Current source consumers do not all read the same plan publication:
- crop Advice, land development, agricultural staffing and mining read the economic
  owner's production proposal;
- forestry work/prospecting/staffing read the stock owner's admitted allocation plan.
This is an actual source difference, not yet proof of a particular native stall.
Source intentions (unfunded exploration/renewal) must stay distinct from admitted
work/resource obligations. A fix must preserve that distinction, not impose a new
all-owner barrier or erase unmet grain needs by keeping only selected capacity.

Live timber path is Input.prepare -> timberCapacity -> OwnedForestrySupplyCapacity.
Its process is forestry-capacity:<home>/<product>/<exact axe>, labour keyed to virtual
worker; dated serial visits carry quantity/work/after but not tree identity. The
old ForestrySupplyCapacity class is not this live forecasting path. Exact tree work
still belongs to ForestryOwnerState/ForestryJob; don't treat forecast as a tree
assignment or reproduce job phase in the economic plan.

### Reviewed next connected implementation: forestry source/result

The read-only adviser confirmed a concrete M2B cut: live selected
OwnedForestrySupplyCapacity process -> ordinary ForestryJob -> existing
OwnedWorkEffect/ResourceExtractionAccrued stock receipt. These already join effect,
activity, operation and actual lot; reuse them instead of a second receipt machine.

Carry the existing source witness metadata (economic/source owner, process, exact
axe/virtual worker, visit/source identities and finite work/release prefixes) next
to capacity processes. Project only the selected tranche into accepted source
requests. The source owner binds its ordinary admitted job to that request; phase,
routes, cargo, tool wear and completion stay with its current canonical state.
Different worker/tool/source needs an explicit cost/capacity-equivalence decision or
review result; matching commodity alone is insufficient. Requests grant no tool,
worker authority, native break or stock.

Persist the accepted request and live job's causal reference. Stable identity must
survive supply projections: plan.sequence changes during physical refresh, while
ProductionExecutionProgramme generation is currently disposable across restart.
Resolve this identity/progress boundary from current owner/receipt state BEFORE
choosing a new persisted format. Completed source work must not be charged twice
or reset by refresh/recovery. Do not impose selected-source admission on legal
resowing/land preparation; preserve unmet need separately from funded capacity.
Fields/mining then use the same source-result join at their actual witness detail.

This is the next implementation assignment, not a delivered M2B claim. Required
map completion: ForestryJob/owner admission, retained-work capture, extraction stock
receipt and exact codec callers, including interruption with cargo and joint restart.

## M2B implementation (recorded before delivery at18:09UTC)

Historical pre-delivery inventory; the delivery section below supersedes runtime
and remaining-build statements here. Implemented selected-source pipeline:
- ProductionSourceWitness sealed contract with TimberProductionWitness leaf:
  producer/process/product/capture, quoted worker and exact axe, work kind/rate,
  dated tree-generation visits and extraction baseline. SourceProductionRequest
  keeps a stable immutable selected prefix; supply projection preserves it.
- Native Input.Prepared supplies actual source metadata; Definition keeps selected
  requests, SettlementProductionPlan publishes them. Shared codecs persist them;
  ForestryJob.sourceUse preserves the reference through all continuations.
- Native new/next forestry work uses one per-preparation source index and bounds
  felling to selected remaining logs. Source owner revalidates actual work prefix
  against current selected request before a new tree. Existing authority/tool/
  custody/effect ownership remains authoritative.
- Worker is a quotation basis, not a permanent reservation. Owner may admit a
  vacant permitted equivalent worker with the same tool/source and no worse
  productive rate; actual assignment requests bounded local renewal to reprice
  future shared labour. Shared staffing offers compatible workers, keeping the
  quoted worker preferred and counting actual selected tool positions.
- Source progress is derived from ForestTree extraction operations plus current
  ledger-confirmed pending child. Reuse ForestrySupplyContinuation.credited;
  captured Cut carries that offset into future visit baseline. Foreign loss is
  unavailable capacity, never completed production. No second progress ledger.
- Constrain execution's old source allowance by actual finite remainder; depleted/
  unavailable source with unmet need triggers existing bounded local renewal.
  Source-only changed witness can be admitted without another station order;
  capture-clock churn alone is not new work. Retained station obligations stay.
- Prepared forestry routes compare semantic source work (not full capture revision)
  and retire obsolete source selections; concrete work is checked again on adoption.
- A new forecast's retained visit references the already admitted source use;
  replacing a quotation cannot orphan the physical job it expects to finish.
- production_model/trade expose bounded source rows (count/truncation), remaining,
  physically available amount, review/produced/publication-pending state and prior
  source references. Existing forestry job/effect traces join source request,
  resource operation and actual lot.

Format changes: Frontier371, ForestryOwner5, ResourceStock31, SettlementEconomy10.
Fresh paired world/DB required; current runtime is STILL deployed f440/schema370.
Do not resume that old save under new formats. Proposed fresh world
natural-source-contract-seed140-20261212, DBpm_main_source_contract_20261212;
confirm absent and exact current runtime before use. Existing fresh-world pipeline
build/tool-renewal-20261212/deploy-fresh.py provides schema-only DB/bootstrap/joint
initial-save procedure; reuse pack publish/install/preflight/verify and adapt facts.

Checks so far: connected set153passed (frontier114 incl77production/18departure/
7source-capacity/2source-owner/10architecture, native39 crop/renewal), packaging pass.
Later source-equivalence test and continued-reference edge passed in focused
source/departure checks (8+18), with packaging. Last semantic selection helper needs
final compile/package before clean-ref build. No native M2B proof or sustainability
claim. Tests cover selected prefix projection/recovery, exhausted physical allowance,
foreign loss, pending-child ack, equivalent/foreign tool/unskilled worker, interrupted
job cause, source-only renewal and clock-churn rejection. Original fixtures retain
physical authority and custody obligations; no game resources were injected.

Remaining before connected M2B acceptance: inspect final diff, commit/rebuild exact
clean ref, fresh paired deployment and accelerated bounded native source trace.
Check selected request -> actual job -> resource operation/lot -> warehouse delivery
and renewed source request. Do not infer it from startup/source rows alone.


## M2B delivery 18:23UTC

Committed6e28778a18a3f0fb38ecbadc9c72d43266e5230f/tree742bae3745a997a44fee3a932f254f557ced23b6;
final semantic helper compiled, packaged and clean identified rebuild passed.
Installed SHA256ac1e411ad96a00fed1b91b0be76b37cd00b6cd2982c8d479200fc4c026391e4a.
Fresh schema371 geographic world natural-source-contract-seed140-20261212 and
schema-only DBpm_main_source_contract_20261212, no old owner/resource state imported.
Initial native joint save/restart verified; ordinary player access restored.
Namespace56caa1fc-fabd-4526-9397-708964aba837, process e3cca79b-ede9-4b8a-9bbf-c371b36d50b2;
330 registered/recovered,0failed; all12 production_model source rows exposed.
Initial4880..4902 all requests empty; no native forestry proof from startup.
Bounded COLD100TPS trace settlement:1 underway using established recorder/helper,
no gifts/forced assignments. Graph8078 has wheat64ABSENT/nojob and cotton2GROWING;
follow source selection prerequisite before claiming actual selected forestry work.
Receipt/evidence in build/economy-causality-migration/m2b-fresh/ and m2b-native/.
