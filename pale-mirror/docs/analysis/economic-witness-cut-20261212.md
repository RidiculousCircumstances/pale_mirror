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

## Native M2B result and next connected chooser boundary,18:40UTC

Fresh-start settlement1 trace5458..16917 planted25cells but selected no wood.
Its early frozen model05120605 had only cotton, so forcing bread was INFEASIBLE;
that startup frame did not test forestry execution. Do not infer a universal gate.
Home7 later selected050b4680 qty11 (actual compatible worker7-11,quoted7-1) and
produced it before trace. New ordinary renewal5a78e73f selected12 with11already
produced; capturecbeea0ef then observed forest-work:settlement-7-3 offered30232,
EXTRACTED31427 operationFORESTRY/RESOURCE_EXTRACTION_ACCRUED/17, lot timber-f614f1f8-
15e0-300b-82a5-9a6ea30a58e2 quantity1; DRAIN31893 delivered1; tool returned/released.
Request/process reference is the same across admission/effect/delivery. COLD100TPS,
no gifts/assignments; restored20TPS. Isolated lifecycle evidenced, not whole qty11
history or sustainable food. Capture reports6producer errors, so no complete-trace
claim; retained source/effect/delivery events themselves are explicit observations.

Separate proved chooser defect: frozen home8 model5646b8e9-f7f3-4e03-8dcb-4ece752c3b73
native material-bound/joint-value OPTIMAL score0. Offline SAME physical model,
removing only monetary incumbent domains/floor and requiring1bread at its existing
late deadline: OPTIMAL score-29000132 with3wheat/field8:1 +1acacia/exactaxe8-1 +1bread
at bakery8. Source operation is possible but discretionary monetary objective
rejects it. Evidence m2b-native/frozen-home8-food.log and native-solves.json.
No source price/utility coefficients will be raised to conceal the policy boundary.

Connected M2C: carry explicit essential household service target from SAME
metabolism/household root into PortfolioAdvice and every domestic/trip Alternative.
Use existing bounded PortfolioCalculation: maximize achievable essential service,
then money, then dates; missing capacity yields0 and leaves independent work alive.
Target initially names service by planning HORIZON; existing early obligations
still protect their dates. This is not a full dated consumption guarantee.
Preserve lexicographic incumbents for each frame/global choice/expansion/final
selection, not unconditional monetary floors. Score domains derive finite physical
expression bounds. Separate essential and monetary upper bounds/optimality;
restricted-event OPTIMAL cannot establish absence; keep existing event expansion.
Counterfactual monetary refinement retains each captured frame's essential service.
No new actor/store or save format. Map real constructors/copies/diagnostic consumers
before edit. Focus checks: costly-but-possible food, netfood vs cash trade, impossible
food with independent work, and urgent+late release with essential service.


## M2C delivered / native connected result19:12UTC

Commit3cbc0ee32493afa8bc97205b111d186a675e748d/tree6cf46fd7e5bf0402d09f5cebfdbce817a68a8522.
Source clean, same-world compatible deployment verified. SHA2561d55491f39427148d8e2a252b84e8de068802a9d6813df130285d687a6c555f2;
namespace56caa1fc-fabd-4526-9397-708964aba837 unchanged, process7e6f58aa-57f2-4cd4-ae6b-028ed7ee42f5.
Receipt m2c-essential-deployment.json; no gifts/forced assignments/reset.

Implemented explicit essentialServices horizon target in PortfolioAdvice/Alternative;
existing CP lexicographic essential coverage -> money -> dates. Per-frame/global
incumbents, expansion fallback and native3adoption sites use same comparator.
Real cash, materials, fixed load, crew absence and early household deadlines stay.
Finite physical monetary domains allow more essential service at negative score.
Essential and monetary bounds remain separate; restricted events don't prove absence.
Counterfactual refinement keeps both worlds' essential prefix. UNKNOWN after a
feasible primary witness keeps it; child delegation releases ancestor variable handles.
Targets/coverage join ordinary choice diagnostics. No new workflow/state owner/schema.
This is horizon food coverage, not a fully dated consumption guarantee.

12portfolio/3finite-service/10architecture +39nativecomposition pass; earlier77
production demand checks passed. Verified jar +clean identified rebuild pass.
Old expensive-food fixture changed with explicit semantics: essential affordable
food may exceed catalogue utility; over-budget invoice still denied, foreign crew
costs don't become ours. Actual budget remains finite. No production-price inflation.

All12native views64378..64396 inspected;1/3/6 show essential food selected at
negative money. Before/after counts are NOT A/B: crops continued maturing. Home6
trace8bcc2a20 contains selected successors0f241/7ef ->14actuallogs/2deliveries ->
conversion/tool manufacture -> crop lots ->bread at77594/78339 -> meal77961.
Other meal phases disappear after authority release, not permanent waiting; current
actors6-16/18 at93303 each have2meals, home total4. No claim of full original50bread
order or recurrent balance. Trace quality:1producerError,0JFRloss/duplicate/conflict;
individual correlated lifecycle events established, whole capture not complete.
COLD100TPS210s; restored20, no active observer. Detail m2c-native/home6/.

Next mapping before implementation: FieldSupplyCapacity -> RenewableWorkForecast
currently returns only coarse crop process, actual CultivationOwnerState/Job owns
cell generation/output and stock-confirmed CellApplied. Cell.generation changes
for more than harvest; current yielded flag resets; consumed lots disappear;
ResourceStock.extractions retains current child, not lifetime quantities. Do not
infer cumulative crop production from those partial states. Decide source-owned
confirmed result accounting/reference before a selected crop witness. Preserve
sowing/land preparation even without funded future food. Mining follows same
source/result contract with its existing opportunity/project identity. No field
contract implementation yet; full M2–M6 scope remains.

## M2D mapped implementation boundary (cultivation source/result)

Current producer FieldSupplyCapacity.read(bootstrap,home,fields,workers,tools,...)
selects eligible workers/current real tools once per crop, estimates a renewable
release/labour/wear curve; Native Input.cultivationSources keeps only Process.
Cell identity is deliberately not a future work assignment. Capture the SAME
calculation as Process + quoted worker/tool pool and minimum harvest speed; carry
its finite/prefix facts in a cultivation leaf of ProductionSourceWitness. Do not
rerun policy to reconstruct witness after optimization. Selected request uses
current field layout pool/crop, output baseline, same forecast release/work/wear.

Authoritative result point: PersistentCultivation.readyToAdopt checks retained
stock/tool receipts before CellApplied(expectedJob); CellApplied checks exact
job/cell generation/outcome, moves to ACKNOWLEDGE. Add bounded per-crop cumulative
actual output there, using ResourceExtractionAccrued.output.quantity (NOT carried
part quantity, modeled yield or generation count). Every owner state copy/growth/
surface/land transition and snapshot retains totals. No per-request history store.
Counter is a source result; it isn't inventory, executor phase or another owner.

Pending edge: stock can already have accepted the child while CellApplied isn't
published. Both capture baseline and live total add that SAME EFFECT/HARVESTED
confirmed child, never ACKNOWLEDGE. Forecast a pure post-harvest view of that cell
so its old mature crop isn't counted again. Completed pending tool wear can only
tighten the captured actual-tool view, never grant a new tool. State/generation
alone and current remaining lots cannot reconstruct output after consumption.

Bind actual harvested cell work to current stock-admitted crop request; keep
reference through labour/effect/adoption/recovery and trace operation/lot/delivery.
Legal tilling/planting/renewal/land prep remains independent. Native selection must
skip unfunded harvests before expensive route prep; owner revalidates request,
producer/crop/layout/tool pool and productive-equivalent worker at adoption.
A coarse owner output delta is supply since capture, NOT exact attribution to a
request; retain actual cell's sourceUse and prior continuing job refs explicitly.
Different worker substitution triggers bounded forecast renewal for shared labour.
Existing current operation finishes despite a later quotation replacement.

Mapped edits: CultivationOwnerState/ Growth/ OwnerCodec + all40 constructors;
FieldSupplyCapacity/FieldWorkForecast and native Input.Prepared/FieldCapacityKey;
new cultivation witness/progress adapter, SourceProductionRequest sealed switch/
codec; CultivationJob.CellWork/codec/WorkReview SELECT_CELL and native cell-selection
filter; allocation projection/source-only renewal; existing trace/production_model.
Meaningful checks: actual variable yield one-time count, unrelated state changes,
stock-before-owner-ACK continuity, post-harvest forecast excludes original crop,
selected source through job/lot/counter recovery, no quota fences legal resowing,
productive substitution/tool mismatch and consumed goods don't undo progress.
Independent review supports owner result counter and flagged pending mature crop
being counted twice; no extra workflow or stock-owned request-counter registry.

### M2D implementation and edge checks (2026-12-12)

The connected implementation now carries FieldSupplyCapacity.Capacity/Quote from
the same real worker/tool inputs into both initial and refined source witness
maps. Pending confirmed harvest is projected as its post-harvest cell, and its
actual child quantity joins the capture baseline before owner publication.
CultivationOwnerState.produced records actual ResourceExtractionAccrued.output
quantity at exact CellApplied, independent of later consumption; all owner copies,
growth/land/surface updates and codec preserve it. No request-history registry.

New harvest binds the stock-admitted crop request. Actual productive-equivalent
worker substitution is allowed, with bounded economic renewal when outside the
quoted labour pool. Seedbed preparation/resowing remains legal without a harvest
quota. Drools receives explicit HarvestAdmission; changed source admission wakes
SELECT_CELL/ACKNOWLEDGE and invalidates an empty chooser even without crop/body
movement. Pure owner repeats the actual binding check. Current earned operations
retain their source use through replacement, labour, effect and restart.

Independent review found pending work counted cells as1 while a cell can yield3+:
a request3 could admit three cells. Fixed with retained whole-cell expectedOutput,
passed from the same FieldAgronomy/landSurveys basis as physical preparation,
then replaced by prepared actual output for accounting. Partial final-cell excess
is indivisible output, not permission for several extra cells. Meaningful check:
request3 + unprepared harvest3 blocks another harvest, but does not mark3 produced.

Trace fields/effect joins include sourceRequest/process, operation and lot; trade
rows distinguish stock admission, crop output since capture and remaining request.
That cumulative delta is explicitly not exact per-request attribution. Save schema
372, cultivation11, resource32/economy11; fresh paired world is required. Focused
native-composition checks passed71 cases (1 journal-dependent skipped); earlier
77 production-demand checks passed; package/full snapshot codec checks in progress.
No M2D native execution or sustainable balance claim yet.

### Next M2E mining boundary leads (read-only while M2D deploys)

OwnedMiningWork.capacity builds per-material ordered Prospect(Workfront,output
cell,remaining prerequisite cuts,labour), paidCuts by site, finite tool prefixes,
dated output/labour releases, then returns only Capacity(processes,wearExpenses).
This is the matching place to preserve selected source metadata, not a policy
reconstruction after optimization. opportunityCapacity preserves processId plus
shared mineral-admission capacity1, but also discards the actual ordered cut
prefix. Keep that existing project admission and its outputs/costs together.
Actual result is ExtractionOwnerState.ChildApplied after both stock/tool effects:
it calls ExtractionDeposit.extracted(cell,sourceRevision,operationId), then ACK.
Deposit stores EXTRACTED versus EXTERNALLY_CHANGED and exact extractionOperation,
so unlike renewable fields it may already supply bounded persistent progress
without another lifetime counter. Verify pending confirmed child versus source
ACK, prerequisites/shared cuts, chosen development project and worker/tool pool
before implementing. MiningJob.Work owns one exact block and physical continuation.
No M2E implementation or complete dependency-map claim yet.

Static composition follow-up b242ed8c6: preparation and adoption now both mask
harvest admission by current raw crop demand. Without this, an old residual
source request plus newly absent demand could repeatedly invalidate a legal
sowing choice.41focused checks and exact clean package pass. Original166652c36
fresh pair registered330/0failed; final compatible upgrade/native crop proof
in progress. Index refresh retained at final coherent change.

M2D native first observation6a8ab5f5, same final b242 pair:6269->26322 at
COLD100 target, restored20; no gifts, jobs, HOT/force. Accepted crop requests
63/81/75 retained stock admission and3worker/3tool pools.12TILLED/12PLANTED
(first24753) observed;0HARVESTED, all confirmed crop totals0. This proves new
harvest admission does not fence independent sowing; NOT crop result/renewal or
sustainable food.17186events,3producerErrors,0JFRloss/duplicate/conflict:
completeCapture=false, retain individual event scope. Details m2d-native/findings.json.
Ordinary new field preparation missed much of first WORK window; actual sowing
started next WORK. Biological first release forecast far ahead; do not idle-wait
this warm-up trace as a harvest proof. The subsequent bounded COLD observation completed with actual harvests; see below.
No resource/prepared-harvest gifts were used.

### M2D follow-up: shared tool backing before more preparation

Independent read-only review established a reachable contract gap, NOT yet the
cause of this particular native run. CultivationWorkload replenishment demand is
not a confirmed replacement. A selected GROWING crop can need the last available
harvest wear; SELECT_CELL permits another TILL with that same serviceable tool,
then the selected harvest cannot execute. PLANTED itself costs no wear. Current
needsRenewal checks exhausted quantity/unquoted worker, not lost serviceable
capacity at positive remaining output; broad basis review may trail optional work.
Native quoted toolCount grew3->5, but that alone proves neither manufacture nor
this counterexample's absence. Do not infer a live failure from bare first-day land.

Prioritize this backing boundary before mining implementation. Reuse existing
finite shared-capacity matching (SharedCapacityAllocation/JGraphT Dinic) rather
than a second stock store, owner, workflow or matching implementation. Distinguish
known future tool demand from backed wear available after another preparation.
Protect required harvest capacity of the accepted tranche while permitting
independent sowing/preparation from genuinely free capacity; don't require grain
already in stock and don't forbid all soil work. Count whole-cell output and
pending work/tool effects once; actual wear/tool owners stay authoritative.
Publish explicit source deviation/local renewal on lost support, retaining earned
work/held cargo and allowing independent eligible work. Replacement only counts
when actual compatible equipment and accepted source binding support it.

Before coding, finish the exact fact boundary: original crop finite prefix includes
both preparation and harvest, so subtracting all later TILL wear as 'progress'
would wrongly credit unrelated preparation. Conversely protecting its entire
original prefix forever would charge already paid TILL twice. Need an honest
remaining-harvest claim based on same agronomy/output units and exact eligible
pool, plus real/pending wear, without freezing every future cell or adding a
request-history ledger. Carry bounded immutable support facts through existing
field preparation/owner review, keeping expensive matching off Minecraft apply.
Source-proven counterexample allows a pure connected check without waiting for
current native biology: selected growing crop + scarce wear + optional extra TILL
+ unbacked replacement; sowing and valid harvest must still progress. The follow-up now derives support in CultivationToolSupport from existing stock,
owner jobs, exact equipment and accepted source requests. The SAME renewable
forecast supplies a harvest-only wear curve, separate from soil preparation.
Actual output and actual completed harvest count are paired bounded counters
per crop kind, including confirmed pending children once. Output quantity cannot
substitute for harvest count: reordered yields[1,1,3,1,1], first actual3, still
leave four harvests. Until the quota is covered, retain the quoted action budget
minus real/pending harvest wear plus a lower bound for outstanding output. This
can conservatively retain optional preparation wear after better-than-forecast
yield; it does not prevent the finishing harvest or add a yield-history ledger.
Existing shared integral matching checks the exact eligible pools; preparation
and owner review use the same fact. Zero-wear planting remains independent.
Lost serviceable support/layout generates typed local renewal; changes to actual
tool/work/output invalidate and wake affected existing choosers. Prepared advice
is rechecked by the canonical owner. Exact matching stays off Minecraft apply;
its renewal hint uses necessary per-pool/union checks (complete for current two
crop pools; not a general arbitrary-subset Hall test).

Snapshot373/cultivation12/resource33/economy12 intentionally requires a fresh
joint world/database. No old save migration or new canonical budget state.

### M2D native actual source/result evidence (b242 schema372)

COLD observation28903->82528 on world natural-crop-contract-seed140-20261212,
namespace436b8b6b-caa5-4540-90ae-e596d62a5f23, process447fe745-0db3-4ed4-b2f9-7e7857aa2707
completed/stopped,20TPS restored. Capture2eae595d-67b3-47a6-9324-c5778e1ed8da
has seven actual HARVESTED effects/output7, plus287plants/283tills. Retained effect
72f24cbb-3e71-4b17-b249-59dad0293fec links actual crop lot, resource operation and
source-work:5bfdb053-d7d8-3c28-8d63-5df8cc64f4ef. A newer accepted request324
captured77715 reports remaining317 at82528. This is fungible progress since the
capture, not exact attribution of all output to that newer request. Evidence in
build/economy-causality-migration/m2d-native/harvest/crop-handoff-effects.json.
76428events/12producerErrors/0duplicates/conflicts,completeCapture=false: retained
individual handoffs valid, whole execution coverage unproved. No observer active.
Does not establish a recurrent crop cycle, final bread/meal or regional balance.

### M2E exact mining cut inventory (current dedfed392, before implementation)

Confirmed discrepancy: native Input.prepare() adds mineralCapacity.processes and
wearExpenses to the optimizer, but Prepared.sourceWitnesses includes only timber
and crop. SourceProductionRequest.select therefore emits no mineral source
request. Native MiningWork.Preparation instead creates CandidateSelection from
economy.production.shortfalls and independently ranks projects. This is a source
contradiction between selected costs and execution, not proof that every live
mine is currently stalled.

| Cut | Current source / boundary | Required connected change |
|---|---|---|
| Forecast capture | OwnedMiningWork.capacity: Prospect/ordered/newCuts/paidCuts/exact tool assignments; Capacity returns processes+expenses only | Return typed quotes at that SAME successful prospect construction, retaining target blocks, prerequisite cut identity/revision, workfront, selected tool prefixes, dated output/labour. Do not reconstruct a new project after solving. |
| Opportunity | OwnedMiningWork.opportunityCapacity renames process and adds shared mineral-admission capacity1 | Preserve opportunity/project ID and only added target cells together with projected source; pass through existing admission. Pre-admission promise is not ready native stock. |
| Native plan | FrontierV3OwnedManufacturing.Input.mineralCapacity and prepare | Merge captured mineral witnesses into Prepared.sourceWitnesses; refinement preserves them. Enumerated native callers via Serena; tests MiningToolRenewalTest cover tools, shared opening and release semantics. |
| Admission | ProductionSourceWitness sealed types; SourceProductionRequest.sameWorkAs/select; SourceProductionRequestCodec; ResourceStockCodec/SettlementEconomyCodec | Add typed mining witness to existing plan/stock publication, codec and comparison; no new owner or job store. Existing selection quantity is process BATCHES, not universally item units. Mining Process.outputPerBatch comes from coldOutput.quantity; retain that explicit conversion. Current coal/iron native fixture outputs1 does not justify assuming1 everywhere. |
| Selection / continuation | FrontierV3OwnedMiningWork.Preparation; OwnedMiningWork.CandidateSelection; MiningWorkReview | New jobs/next cuts consume stock-admitted chosen projects. Keep bounded existing cursors/assigned queue; ready independent work can proceed. Preserve exact chosen target through access cuts; live paid work/cargo survive legal replanning. Productive replacement must respect quoted tool/worker constraints or request renewal. |
| Retained job | MiningJob.Work, labour/prepare/finish; MiningWorkReview re-probe replacement; MiningJobCodec | Carry existing SourceProductionRequest.Use through every real copy/prepare/child/ACK; fresh format, no unbound runtime fallback. |
| Actual result | ExtractionOwnerState.ChildApplied after both exact stock/tool child receipts; ExtractionDeposit.EXTRACTED/extractionOperation | Count only actual selected target consequence; foreign/external disappearance is deviation, not production. Recognize stock-confirmed pending child once before source ACK. Access-cut coproduct enters actual stock normally and is not silently counted as selected ore target. |
| Renewal / explanation | OwnedProductionAllocation.needsLocalRenewal/startLocalRenewal; OwnedTrade.sourceRequests; mining effect trace | Explicit selected project remaining/available/deviation, wake economic owner on lost source/tool/admission and on completed quota. Join request/process/cut/effect/lot; no diagnostic-triggered planning. |

Shared opening paidCuts is currently scoped per material inside capacity; real
deposit remembers performed cuts. Preserve that paid work across quote renewal;
never charge a cleared passage again. Independently forecast material prefixes
may conservatively repeat a not-yet-paid shared opening; do not hide that model
limitation or treat hypothetical clearing as executed. Cross-material chosen
projects/overlapping targets require one compatible admitted set, not independent
claims on the same block. Do not add another canonical reservation ledger.

Connected verification should distinguish selected versus newly cheaper project,
shared access and coproduct effects, pending stock/source ACK, external depletion,
changed tool and resumed paid work. Reuse existing mining fixture family instead
of replaying the entire biological food cycle to prove these pure boundaries.
No mining code changed yet; finish/verify current schema373 deployment first.

### M2E implementation7285d02c4 (native evidence pending)

The above exact inventory is implemented: same funded Prospect/cut-level item
assignments and ordered target/dependency keys survive as MiningProductionWitness
through existing source requests, stock admission, native preparation and retained
MiningJob.Work.Use/codec. Initial/refined native plans retain mining witnesses.
No raw-shortfall project reranking in native admission. Captured real worker/tool
rates feed the SAME productive-duration helper as execution; partial paid work
retains its item and cannot acquire a fresh tool's faster rate. Whole release
prefix rounds selected minimum up to an existing full contact release. Request
quantity is productive cuts, outputPerBatch converts to item quantity. Source
dependency/coproduct is not a completed ore target.

Pending stock/source ACK credit once; EXTERNALLY_CHANGED without extraction
operation remains a deficit, later observation after real production cannot
erase that output. Actual deposit/operation remains progress authority. No new
completion ledger. Current target precedes other admitted compatible batches;
retool uses normal drain/deposit/return/admission. Conditional project absence
is WAITING_PROJECT_ADMISSION, distinct from depleted known source. Lost source
or exact-tool backing triggers existing local renewal. Stock/source changes wake
and retire speculative preparation; current owner rebinds against current valid
request rather than rejecting capture-only identity churn.

Explicit cumulative labour0 now represents already paid work in SupplyPlanner,
without fake labour1; real CP allocation tested. Simultaneous releases merge.
Rate and ready-cut indexes are bounded to immutable preparation snapshots. Native
staffing/trace/diagnostics use the accepted projects. Schema374/extraction7/
resource34/economy13 intentionally fresh.35frontier+8native checks pass,0fail/skip,
clean package/verify7s. Broad old format/size guardrails remain known debt.
Exact native request->job->cut proof still pending deployment/observation.

Source admission LandAnswered authorizes every declared cut for development;
physical prerequisites still control deposit.available/MiningJob.requireCurrent.
Opportunity projection itself remains conditional, not an actual source. No new
source consumer may bypass this admission. Raw candidates/followingCut helpers
now have no native producer and remain test/offline M6 removal candidates; do
not reconnect them as fallback. Cross-material unperformed shared opening may
still be conservatively priced twice; no optimization claim beyond existing
per-material paid prefix and actual once-only source effects.

### M2F initial logistics/consumption map (read-only; not a defect claim)

An existing typed delivery contract was found; do not invent a parallel source
witness/workflow for transport before tracing it.

| Boundary | Existing authority / flow | Next question |
|---|---|---|
| Accepted inputs | SettlementProductionPlan.Step + ResourceAllocationState.remaining keyed EconomicResourceUse(step,producer,destination,item) | Same chosen recipe/heat amount and existing batch retained through each allocation successor? |
| Demand | FrontierV3OwnedLogistics.DemandBasis(allocation sequence, station orders/ports, exports) -> StationDeliveryNeeds.read -> CargoDeliveryNeed | Identify guaranteed wakes for newly usable input/source/receiver; distinguish existing supply need from optional food lookahead/replenishment. |
| Worker/trip | Native logistics preparation -> LogisticsJob.economicUse -> PersistentLogistics -> LogisticsReview | Preparation and actual pickup bind same accepted use; independent ready siblings advance while another route waits? |
| Withdrawal | LogisticsReview.permittedPickup checks retainsDelivery, permitsStationPickup, claim and pickupLimit | Trace every material/equipment/consumption withdrawal through its real stock-owner authority; current code already checks accepted use, not merely raw shortage. |
| Retained cargo | LogisticsReview/LogisticsJob and shared cargo/body ports; ResourceAllocationState.retainsDelivery distinguishes execution versus delivery lifetime | Withdrawal/changed receiver has explicit alternate/return while cargo and paid work retained? |
| Result | ResourceStock transfer receipts -> confirmedMaterialPlacement -> actual station ports -> owner work/consumption | Exact causal references/age from assigned material through delivery, transformation and meal; no double counting paper supply or carried food as consumed. |

StationDeliveryNeeds already enumerates allocation.remaining plus carried/pinned
shipments, supports first-batch inputs+heat and urgency. LogisticsReview already
rejects unretained purposes on pickup; retainsDelivery outlives the short batch
without granting a second manufacture. Food buffer/heat lookahead and staging
are additional policy paths, not yet proved wrong. Need finish their actual
callers/wakes/funding/result map before changing code or asserting a blocker.
Codebase graph current7285, Java LSP references checked; semantic edge lookup for
LogisticsReview.review returned no related edges (not proof of no relation).


### M2E retained-tool continuation / delivered 6ed69d486

Source counterexample: ToolBudget assigns greatest remaining exact wear, so
identical items can alternate between cuts. Strict following() binding then
requires an unnecessary return/retool despite spare wear in the held item.
The prior native four-cut trace does not establish that this caused its returns.

MiningToolSupport derives ORIGINAL per-tool outstanding claims from admitted
prefixes and actual equipment/jobs. Pending physical cuts release their nominal
claims in all requests and encumber the actual pending tool once. Prepared
before->after wear is projected only against its matching current before-image.
An equivalent same-kind item can replace the quoted item only on retained
continuation, at the quoted rate, without increasing ANY exact-tool pool deficit.
Aggregate deficit is insufficient: a lost B cannot compensate consuming wear
already promised on A. New worker admission stays exact. Exact continuation and
selected productive target guards remain. No reassignment ledger/solver added;
singleton fixed-tool pools are checked directly. Cross-request shared-cut claims
remain conservatively summed, potentially rejecting useful substitutions.

Connected regression: real COLD cut/effect/source+stock ACK, then selected coal
prefix quoted with another identical pick; retained tool continues and batches
actual coal. Negative cases cover occupied future A wear, impaired B, different
kind and actual pending substituted wear. Four named mining suites:32cases,
0fail/skip; NeoForge compile passes. Final log m2e-tool-continuation-final.log.
Package/isolated-runtime/verify pass11s m2e-tool-clean-package.log. Adviser reviewed
actual source, no material blocker; previous A/B counterexample incorporated.
Compatible native save/restart, SAME schema374/world/database/namespace, no gifts
or forced jobs: m2e-tool-deployment.json, m2e-tool-deploy-verify.log,
m2e-tool-after-status.json. 330recovered/0failed/bodyConflicts0. This is not a
recurrent food/trade proof.

### M2F delivery and consumption continuation inventory

Current source 6ed69d486, existing delivery mechanisms retained:

| Boundary | Actual continuation / authority | Remaining obligation |
|---|---|---|
| Production need | Native updateDemands captures allocation sequence + station order/operation/ports/exports in DemandBasis, then bounded owner preparation; StationDeliveryNeeds reads remaining EconomicResourceUse, actual carried/pinned transfers and first-batch inputs/heat | Confirm accepted full-prefix quantities versus rolling batch and optional food replenishment without duplicate funding. |
| Work admission | Native submitOffer -> retained ask -> PersistentLogistics.Review -> LogisticsReview binds purpose from allocation and validates source evidence/pickup limit | No second independent raw-shortage decision. Verify withdraw/replan and claim collision cases through current composition. |
| Wait / wake | Future completion signals economicCompletionReady; body arrival and authority changes signal exact execution; cargo stock callbacks signal stock request execution | Review refusal/route wait and owner publication paths for missed re-evaluation; existence of wake wiring alone is not progress proof. |
| Shared stock publication | FrontierV3SecurityOwners ResourcePublished publishes immutable handle, sends StockChanged to concerned logistics/cultivation/mining/forestry/household owners, wakes economic client; shared change also wakes stations/staffing | Narrow dependency invalidation must include accepted plan and newly usable supply, not require unrelated polling. |
| Actual handoff | PersistentLogistics persists accepted transition, publishAndResume; native adoptCompleted publishes receipt, wakes same job and prepared sibling. confirmedMaterialPlacement requires APPLIED real transfer and PLACE->CLEARING same job | Join actual destination stock to consumer start; no credit for requested/retained cargo alone. |
| Expedition provision assignment | ResourceConsumptionCommitment.Use/Slice from accepted plan; ResourceConsumptionPlanning reads actual reserved claims, splitting stays stock-owned | This is currently expedition provisioning, not the household meal admission path. Trace its exact transport claim and cancellation separately. |
| Meal result | SettlementMealReview handles real COLD/HOT Consume receipt, validates same portion/phase, then increments mealsConsumed and nutrition; TAKE merely advances CLEAR_ACCESS | Confirm no barrier between possession and safe consumption; food in pocket is not nutrition. |

No newly observed M2F defect or code change is claimed from this inventory.
Old unplanned station behavior (plan.isEmpty) is a separate M6 reachability/removal
question; do not introduce another fallback while connecting admitted chains.


### M2F current read-only observations and diagnostic gap

Current 6ed69d486, same namespace, ordinary20TPS, zero interventions. Retained
m2f-initial views/graphs at60585..~66k. Home7 has actual wheat10, oakplanks70
(including64 in completed woodshop output), bakery supply1 with wheat3 at INPUT
and empty FUEL; no current logistics job in admin slice. Accepted forecast chooses
bread7 with oakplanks7, plus woodenhoe7. These facts establish a physical input/
heat delivery gap, NOT its precise admission/preparation cause. Full allocation
identity, stock-admitted step/groups/residuals and derived delivery demands were
missing from production_model; add them as bounded read-only current publications
before guessing at a full-batch or route problem. No synthetic snapshot/query solve.

Correction: ResourceConsumptionCommitment currently serves expedition provisions.
Household meals use HouseholdFoodDemand/EconomicCoverageFloor and existing
ResidentMeal exact portion/claim/Consume receipt, not those provision slices.
Do not make residents wait for a fresh economic permission to consume food already
in hand. Causal references should describe the current household path honestly.


### M2F native handoff evidence / a42afde44

Delivered commits1d88ceab0/34d7bdc01/a42afde44: bounded stock-admitted steps,
allocation groups/residuals, delivery requests and real courier executions in
production_model; read-only inspection records its real exception cause. Native
query exposed OptionalInt in ProductionPort spec; configured Gson primitive
optional adapters (int/long/double), with real station-port regression,3checks
pass. Pre-content performance view now reports PENDING_WORLD_CONTENT instead of
NPE. Package verify passes; same paired world/DB and330owners recovered. Native
production_model views1/2/7 succeeded with active machine-port requests. No new
transport authority or household eating permission was introduced.

Capture7716db1b-ba3b-4751-b929-d4cc0ee6ee5b, settlement7,80758->92827,
162.24wallsec, target COLD100TPS, restored20; no gifts/forcedwork/HOT/force loading.
Evidence build/economy-causality-migration/m2f-native/handoff-effects.json and
food-home7.events.jsonl/summary.19577events,0missing sequences/JFRloss/duplicate/
conflicting effects;11producerErrors, completeCapture=false. Positive observed
results: six real bread STATION_RECIPE/APPLIED effects (ticks83311,90320,91239,
91503,92290,92605), nine relevant bakery grain/fuel placements, five meal closures;
actual household total6->11. This proves these native handoffs, not exhaustive
absence of stalls, a new harvest during the window, or recurrent regional balance.
Transient DISPATCH was missed by8sec sampling; actual owner effects establish
production. Do not rerun merely to catch the polled phase. Admin jobs slice omitted
couriers and cannot prove their absence. In earlier sampled gap, fuel WAS allocated
and on an admitted courier; it subsequently arrived and enabled baking.

### M3 next connected cut: describe authoritative waits through existing logistics

Adviser found no new delivery/consumption authority mismatch in inspected M2F
path. Existing stock, job, body, exact claim and receipt remain sole execution
states. Do not add a transport witness, workflow store or fresh meal permission.

| Actual boundary | Current representation / wake | Migration obligation |
|---|---|---|
| PersistentLogistics.Review | expected owner revision + LogisticsReview Optional change, receipt accepted=false on any empty; publishAndResume preserves jobs | Return actual change / authoritative wait / superseded input; do not infer reason again from separate native heuristics. |
| Retained stock operation | LogisticsReview ResourceStockResponses.ready gate; accepted Borrow/Prepared/Release branches; native resumeCurrent rechecks current receipt and signals exact execution | Wait identifies exact stock owner + retained operation. Check result already ready before registration; old result cannot resume another operation/generation. |
| Shared logistics stock slot | state.stock chooses one execution; ActivityContinuations.eligible parks other pending wakes, native resumeCurrent handles ready stock first | Preserve existing unconsumed sibling wakes; wake specific waiters on slot release rather than rely on broad round-robin review. No second stock queue. |
| Receiving before pickup | native receivingApproach returns route readiness and contact change; FollowingApproach callback wakeCourier; review.receivingPending boolean loses concrete producer | Carry actual preparation dependency/contact-adoption condition, not a generic rejection. Current leg still progresses independently. |
| Receiving after pickup | Cargo.retainedContact capacityPending; StationFuelReceiving WAIT_FOR_CAPACITY; alternate receiver preparation uses actorReady callback | Distinguish station capacity/publication from route/alternative preparation. Keep actual cargo and legal return/storage alternative on cancellation. |
| Physical handoff | borrowed access waits for HOT transfer/native source/COLD actor preparation; unavailable and absence of actuation currently return empty | Identify body/source/prepared-transfer dependency without fabricating a terminal refusal; preserve legal cleanup of admitted effects. |
| Movement/authority | onBodyChange/onAuthorityChange target exact execution; LogisticsReview grant/arrival and release checks | Differentiate still travelling, pending ownership handoff and stale caller. Binding generation remains exact. |
| Native adoption | adoptCompleted signals current job/prepared sibling, suppressReview on false receipt; advance also broad round-robin reviews | Use SAME typed outcome for continuation and diagnostic. Goal is explicit progress ownership, not merely more trace fields or suppressing all polling blindly. |

Map false/empty branches before changing the public result and all real callers.
ReceivingPending currently conflates route readiness, proposed contact adoption,
stock/station capacity and exact-equipment receiving; each cause must be supplied
by its actual producer. Phase-by-phase review outcome is transient description,
not another persistence format/state ledger. Reuse ActivityContinuations and
existing ready callbacks. Meaningful tests: result-before-registration, waiting
sibling survives stock-holder service, superseded allocation before/after pickup,
loaded cargo retained/returned. No new lost-wake claim from existence of an empty
return alone. Producer-error cause remains unclassified; trace has plain Gson and
4096-character fact drop, either can contribute; don't claim which without evidence.


### M3A implementation: authoritative operation publication wait

Connected7a4b1e099 introduces neutral OwnerOperationDependency(producer, retained
operation), not a job/store. Existing ActivityContinuations can arm a predicate
over current authoritative publications and re-read it after registration.
ResourceHandle fixed client listeners notify only on newer owner revision; native
premature publication followed by routed duplicate does not feed back twice.
Logistics subscribes and uses the SAME waitForStock from ordinary and fast paths.
Ordinary reducer re-asking stops while response is absent; cargo.advance and
independent preparation still run. Prepared effects retain their physical budget.
Existing rejection wake through LogisticsPublished/fast ready recheck remains.

Reviewer caught a concrete scheduling race: a pending execution can be parked
without a service turn remaining queued. Satisfying its dependency must request
service even when signal() inserts no new pending entry. requestService now does
idempotent signal plus matching-ready check; await/published return readiness,
not insertion novelty. A late false registration does not erase an earlier wake;
superseded generations are retired through existing current-job reconciliation.
No persistence format change or new global workflow/canonical wait state.

39focused checks pass (5continuation+4stock reply+30existing logistics owner),
including actual ResourceHandle/Borrow response before/after registration,
unrelated operation, already pending/parked wake, newer execution, duplicate
publication suppression and existing sibling/holder ordering. Final log
m3a-operation-wait-final.log. Package/isolated-runtime/verify pass5s,
m3a-operation-wait-clean-package.log. Installed7a4 through pack scripts with compatible paired save/restart,
330recovered/0failed/bodyConflicts0. Receipt m3a-operation-wait-deployment.json,
verify/status siblings. Post-start model122301 shows moving couriers/stock5198.
No new food/performance acceptance claim from this startup observation.

### M3B implementation: typed owner review outcomes

Connected00d51b777 replaces the public LogisticsReview Optional with the neutral
OwnerReviewOutcome<Change, Dependency>: Changed / Awaiting / Superseded. The real
PersistentLogistics Review command returns its own ReviewReceipt carrying that
outcome; ordinary Read/peer receipts remain separate. Both real callers and Input
construction sites are migrated, including exact equipment's internal transition.
No persisted job/event/codec/schema changes or parallel state store.

Each reducer branch supplies its actual dependency rather than an after-the-fact
classifier. Native receiving passes READY / APPROACH / CONTACT_ADOPTION /
SOURCE_PUBLICATION / CAPACITY / EQUIPMENT_RECEIVER. receivingCapacity now separates
missing source/capacity publication from StationFuelReceiving WAIT_FOR_CAPACITY.
Capacity is Preparation(RECEIVING_CAPACITY), not a fabricated stock-only producer:
stock and station state may both matter. Source publication names the real stock
owner. Corpse custody names stock while fungible cargo remains, otherwise the real
unreleased equipment owner; reviewer caught the earlier false stock-only label.
Exact equipment reports its own publication/movement/physical preparation branch.

Native adoption consumes the SAME outcome: an exact operation wait arms existing
M3A waitForStock, and every result is rendered in logistics-review causal events.
It verifies the current owner revision and exact execution before arming a wait;
a late receipt cannot install one on a newer job. Existing authority/body/route/
equipment callbacks and ordinary round-robin remain for other waits. This is not
a claim that all Publication/Preparation variants already have common subscriptions
or that merely describing a wait fixes its producer's liveness.

39focused cases pass (30logistics owner +5continuation +4stock reply),0fail/skip;
existing scenarios gained assertions for exact operation identity, distinct receiver
waits and invalid manifest as Superseded rather than Awaiting. Coverage retains
loaded cargo, interrupted/recovered grants, receiver replacement, borrowed access
cleanup and bounded sibling continuation. Log m3b-final-connected-check.log.
Clean package/isolated runtime verification passed10s,
m3b-review-outcomes-clean-package.log. Installed through pack scripts with compatible
paired save/restart,330recovered/0failed/bodyConflicts0; receipt
m3b-review-outcomes-deployment.json and verify/status siblings. No gifts/reset.

Next M3C: connect remaining publication/preparation dependencies to precise wake
producers using the existing continuation service. In particular station capacity
must wake on its actual changes, and same-generation ready results must survive
adoption/stock-holder parking. Preserve current physical/cargo cleanup and keep
independent preparation progressing. No second event bus/job/claim ledger. M4
admin projection and recurring regional food/trade acceptance still open.

Native M3B receipt/adoption check: capture a4ed5222-ea34-47d1-aa04-5130df3c655b,
settlement7,COLD20TPS,20.2seconds,no interventions.557events,0missing/JFRloss/
producerErrors/duplicates/conflicts,completeCapture=true.29actual OWNER_REPLY:
17MOVEMENT waits,2AUTHORITY waits,10CHANGED across3couriers. Evidence
m3b-native/finding.json,typed-outcomes.json,review-home7.events/summary. Count only
mode OWNER_REPLY, not preexisting ACTUAL_REVIEW_INPUT. This proves real typed actor
reply/adoption/trace wiring, not every wait cause or recurrent economics. Capture
stopped/SAVED,20TPS confirmed; no new long observation left running.

### M3C implementation: producer publication continuations

Connected0573ee3a3 extends the existing ActivityContinuations with neutral
OwnerDependency / OwnerPublicationDependency. Exact operation waits retain their
original identity/readiness. Publication waits can depend on stock+station together;
no second job/resource ledger or event bus. Native captures actual producer sequence
numbers BEFORE preparation, registers real callbacks, then re-reads current versions.
An already delivered publication requests service immediately; later publications
wake the same execution through the existing bounded completion queue. Resource,
body, authority, equipment, station and local logistics views are actual producers.
A stock slot still held by state.stock waits on LOGISTICS, not another stock change.

Native stock/authority/body callbacks reused; equipment onChange reused. Separate
LogisticsHandle/StationHandle onPublication listeners ignore duplicate projections;
station lifecycle listeners are not abused for ordinary work publications. Exact
transaction completion separately wakes pending exact couriers: a refusal can leave
the item revision unchanged. Missing/failed item/station handle is not recorded as
a successfully subscribed producer. Producer callbacks only read volatile projections
and signal concurrent continuations, no Minecraft world reads on publisher threads.

Registered publication waits suppress redundant reducer messages after native
navigation/equipment/cargo/receiving preparations have still been serviced. Those
unsubmitted preparations are no longer labelled ACTUAL_REVIEW_INPUT in trace.
Read-only review found ordinary consume() erased waiting without a pending wake;
fixed in shared consume(): remove the wait only after consuming the same pending
execution. Test performs that ordinary scan before the sole real publication.
requestService also used by body/authority/preparation callbacks, preserving queued
but parked work rather than treating no new insertion as no service needed.

Fuel capacity waits name real stock+station publishers (warehouse: stock alone).
StationFuelReceiving WAIT_FOR_CAPACITY requires a consumable current/successor
operation and exhaustion of old fuel; actual fuel use/completion publishes stock
or station changes through existing station clock. No independent wall timer was
invented; route/contact/native preparation callbacks remain their existing producers.
This slice does not claim every other food domain already has explicit joins.

41focused cases0fail/skip:30logistics+7continuations+4stock replies, including both
capacity publishers, response-before-registration, parked wake, local publication
without another stock change, duplicate suppression and ordinary scan preservation.
Final log m3c-publication-waits-final-check.log. Package+isolated runtime9s,
m3c-publication-waits-clean-package.log. Installed through compatible paired restart,
330recovered/0failed/bodyConflicts0; m3c-publication-waits-deployment.json and verify/
status siblings. No resources/forced jobs/reset. Native check retained below.

Native M3C capturee2763c4a-286b-4236-ab0e-bae35afbaea6/home7,COLD20TPS,
20.38seconds,no interventions:738events,0loss/producerErrors/duplicates/conflicts,
completeCapture=true.25OWNER_REPLY (8MOVEMENT waits+17CHANGED),4actual owner-closed
transfer effects,3oakplanks+2wheat placed. Same execution/generation resumes after
movement wait:resident7-21/gen26 and7-9/gen43. m3c-native/finding.json and events/
summary retain identities; trace stopped/SAVED+20TPS confirmed. This is observed
courier continuation and handoff, not a claim about every wait variant or recurring
regional capacity. Small grain deliveries are not sufficient throughput proof.

Next connected question: remaining food source/station/staffing/meal joins and
forecast-versus-actual recurring balance. Full M3 exit spans these participants,
not just logistics. Reuse map and existing callbacks before adding infrastructure;
M4 causal admin and recurrent production/renewal proof remain open.

### M3D food joins: actual wake map and a connected correction

Current source/runtime d51ee4051. Static inventory reuses live mechanisms instead
of mechanically replacing every Optional with another owner framework:

| Participant | Actual continuation producer/service | Scope/remaining evidence |
|---|---|---|
| Fields | OwnedFieldWork Home.sync work boundary, nextCurrentDeadline/currentReady; body/authority callbacks; exact tool onChange; stock concerns -> owner/native readiness -> observeStock; retained selection future; send() completion -> adoptSelections/adoptCompleted | Real work/stocks/tool/source requests already have addressed ready cohort and game-time deadlines. Clock, tool, action and stock callbacks exist; no claim all branches proven by courier test. |
| Forestry | OwnedForestryWork onBodyChange/onAuthorityChange(wakeActor), retained preparation/peer completions, current ready service/clock | Native selected source contract from M2B remains the authority; inspect actual no-progress case before adding another wait subsystem. |
| Stations | OwnedProductionStations currentReviews DueQueue, nextReviewTick, retained reply completion, ResourcePublished/StationPublished, actual attendance | Current clock/contact service doesn't re-enter supply selection. Stock/native effects remain producer-owned; existing station clock drives fuel capacity changes. |
| Staffing | ResidentEconomy current/completion adapters, Stock/StationPublished staffingReady, resident authority/body readiness | Follow actual accepted work programme into worker reference; no separate arbitrary worker assignment for testing. |
| Meals | ResidentEconomy Home body/authority changed -> wake actor + signalMealArrival; mealSteering, mealDeadlines, physical resource completion wakeStock; retained review completion/adoption; stock refusal reconciled by PersistentSettlementActivity | Found signalMealArrival gated service on insertion novelty. A parked pending meal can need another service without a new entry. Replaced signal() with existing requestService(), same root correction as courier. No meal/portion/stock policy change. |

Existing arrival/sibling check now directly asserts repeated requestService for a
parked waiting diner.17SettlementMealConsequence +7ActivityContinuations pass;
10frontier architecture checks also passed. No new test merely for projection
format. Log m3d-food-joins-check.log; package/isolated runtime6s,
m3d-food-joins-clean-package.log. Source commit d51ee4051465365e1140f214cb2b3509be2d5c0c,
compatible paired restart m3d-food-joins-deployment.json/verify/status,330recovered/
0failed/bodyConflicts0. Same world/DB; no resources or work assigned.

Added bounded read-only production_model.cultivationExecution with actual owner
revision/cumulativeOutput/cumulativeHarvests. These survive request/witness renewal,
unlike cropOutputSinceCapture, which is not a period counter. equipmentWear sums
actual declared-home durable equipment by kind (items/condition-usable count/physical
remaining wear/native pending),32kind cap+explicit truncation. This is physical wear,
NOT free/unreserved labour-ready capacity; exact source grant checks remain distinct.
M4 observation consumes these counters, no second canonical resource ledger.

Initial observational window139697..163697 has process_restart gaps;617bread output,
613bread MEAL,1739wheat extraction versus1851wheat inputs,23bread current stock and
176hungry/330. This is a mixed-version diagnostic, not acceptance of d51. It shows
consumption advancement and a grain drawdown worth measuring continuously.

48k observation reviewed by read-only adviser: suitable for two-day technical
recurrence, NOT full growth-cycle sustainability if an actual cycle exceeds48k.
Initial mature stocks can mask renewal. Compare cumulative crop output/harvests,
actual bread/meal flow, all wheat/bread stocks, tool wear and field states; hungry
is an extra outcome, not the throughput counter. Admin clamps to its covered tick;
wait for coverage of the SAME retained interval rather than rerunning simulation.
Current bounded run is documented in continuity; no large ActivityTrace was started.

### M3D observation result and next exact bottleneck

48k run completed175147->223252(48105ticks),542.53wallsec,100TPS target,
restored20 verified. Same d51/native processf007ae76/worldnamespace; no interventions,
no players/HOT/chunk loading, no trace during long run. Collector covers SAME
requested end interval,0interval gaps/collector errors; flow group limit not reached.
Proof m3d-food-joins/region-48k/finding.json,interval.json,baseline/after models+actors,
perhome counter stamps. Raw duplicated map/history data compacted119MB->9.8MB;
food history/current facts/flows/gaps remain, omitted sections labelled explicitly.

Actual owner counter deltas1841wheat/1841harvests; flow extraction1838 versus2418wheat
input,806bread output/814bread MEAL; all-custody wheat stocks-583,bread-8,530meal
closures. Minor3grain boundary difference is independent stamped publications, not
an established conservation bug. Hungry195->273. No trades. Mature cells1023->2719,
so insufficient field area is not established from the low harvest; ripe backlog
increased1696 while current stocks were consumed. This disproves sustainable food
in this accelerated interval, not ordinary20TPS throughput or every crop renewal.
No blanket balance/wholegoal completion claim.

Ordinary20TPS discriminator at226924->227869 remains wholly within WORK; same five
initial active farmers pinned (one naturally ended his job). Capturee3beca92-86d4-
4f0b-82db-8f6a4314d6c3,2009events,0missingseq,2producerErrors/incomplete. Positive
field effects3HARVESTED/7PLANTED/5TILLED, actual owner wheat+3.17recorded work
adoptions:response median8ms/max48;result adoption median346ms/max663. Evidence
m3d-food-joins/work20/analysis.json,finding.json,events/summary/samples. Not an
exhaustive time partition or valid complete-capture proof. No rerun merely to get
an error-free label. Trace stopped/SAVED,20TPS independently confirmed.

Field rules show genuine eligibility differences: resident7-27 at227054 has
matureRemaining301/immediateMissing318 but harvestEligible0/sowEligible226;
resident7-19 at227193 has harvestEligible301/sowEligible9. This is NOT by itself a
bug: selected worker/tool/source witness can differ. Determine the exact failed
bind fact before changing priority/permission or capacity numbers.

Next mapped code boundary,not another whole-map rebuild:
ResidentEconomy.resumeCompleted169..188 mixes completionSteps.accept(level) and
currentSteps.continuation.advance(level,environment,budget) per dequeued owner,
plus station clock reviews in the same reserved adoption budget. PersistentHost
native pass338..349 reserves allowance/4 for this lane. Bindings completion queue
765..774 already measures residence by owner kind; reuse its diagnostic before
adding instrumentation. This can couple finished reply delivery to subsequent
physical/preparation work; measured348ms adoption vs8ms compute makes it the
concrete next question, NOT yet proof of which handler/queue budget causes it.
Map callers/budget/elapsed counters and the source-request eligibility branch,
then systemic correction. Do not just increase budgets, add a pool, expand fields,
force assignments or suppress the remaining diagnostic condition.

### M3E result delivery separated from current execution

Source4b3251af0b61cf9284282ed1c8d814e3600b7dda deployed on SAME374 world/DB;
receipt build/economy-causality-migration/m3e-ready-results-deployment.json.
Processb706daa7-aa4b-4666-9617-c1f19c7dc109,330recovered/0failed/bodyConflicts0.
No gifts/forcedwork/loading. Shared runtime soft budget remains9ms.

Neutral FrontierV3ReadyResults retains a coalesced current-owner queue, no business
state. Reserved adoption service drains only the captured result cohort. Separate
native economy/current uses the SAME remaining PhysicalPass budget and existing
stage rotation; station clocks/current deadlines join that lane. Expensive current
continuation of one owner cannot occupy the reserved adoption turn before the next
owner result. Atomic adopters can still overshoot a soft budget; not preemption.
Final5ReadyResults+6PhysicalPass checks pass; earlier7ActivityContinuations unchanged
and reused. Package/isolated verify passed. No new pool/scheduler/workflow ledger.

Native observer56925/PID208328 terminal FINISHED; capture498e82aa-deb8-4bdd-b741-
d551e5162f00 SAVED,3311events/0loss/0producerErrors/complete.266285->267203 ordinary
COLD20TPS entirely WORK; time-only COLD100preparation256245->266136, restored20.
Actual field adopts16:compute median7/max34ms,adoption median39/max84ms (prior ordinary
cohort346/663). Different cohorts, no matched causal speedup/throughput claim.
Actual effects1HARVESTED/9PLANTED/5TILLED; cumulative wheat+2. currentQueued varies
16..57, ends14; result queue ends28. Work progresses; bounded sample doesn't prove
no service delays/wholegoal completion. Evidence m3e-ready-results/native/analysis,
finding,capture,before/after models/performance/samples,final-clock.

Ripe358 yet workers7-6,7-11,7-23 getharvestEligible0;7-14gets358. Trace exact tool:
7-6iron_hoe245wear,7-11wood4wear,7-23wood29wear;7-14wood3wear. Individual rejected
fact still unknown: toolID or captured minimum worker speed. Source contradiction
confirmed: Preparation contact dedup chooses best serviceable tool without accepted
source compatibility; bind subsequently requires quoted exactID and worker-only
minimum. Forecast actual duration uses worker*tool rate. Reviewer independently
confirms these two halves disagree. Next coherent cut: typed crop admission facts
shared by preparation/selection/owner, rate-compatible actual replacement with
original wear backing preserved, worker/contact tool choice before dedup. No blind
removal of ID or speed guard, no second inventory/reservation store. Native reasons
must distinguish quota, rate, physical tool and quoted metadata. M3/M4 remain open.

### M3F crop execution admission: implementation mapped

CultivationProductionRequests.admission is a typed pure assessment reused at
worker/contact selection, native harvest eligibility and owner SELECT_CELL. It
reads actual exact equipment publication/custody/home/reservation/serviceability,
accepted layout/quota and combined worker*tool productive rate. Captured minimum
rate is reconstructed from witness.minimumWorkerSpeed and immutable kind metadata
of every ORIGINAL quoted tool (lastItem survives exhaustion). ToolWorkRate.combine
is the same arithmetic used by actual work, not a new forecast. Missing metadata
is QUOTED_TOOL_FACTS_PENDING; unknown actual item cannot become spare capacity.
No witness/codec/schema additions; no second business/claim store.

Same-contact tool alternatives stay grouped into ONE route candidate per worker/
contact. Select an admitted productive tool before throwing alternatives away;
independent till/plant can retain their own valid reason. No worker/tool Cartesian
route multiplication. Existing retained farmer may use a real faster replacement
without changing the selected source Use. Per-cell actual wear admission still
uses original future eligible pools; spare is NOT retrospectively inserted there.

ToolSupport includes real spare wear, excludes foreign/pending/unregistered tool
kinds and other domains' reservations, explicitly rejects unavailable wear. Besides
joint matching deficit, compare each original crop pool's shortfall: a lost wheat
pool cannot finance taking cotton's last backed wear. Cultivation currently has
wheat/cotton; do not claim this is a general all-subsets resource theorem.

Found adjacent renewal gap: needsRenewal previously noticed an unquoted worker only
AFTER a sourceUse was attached. Such worker can be excluded before first harvest.
SupportChange.ACTIVE_CAPACITY_CHANGED now makes current serviceable crew/tool
changes visible BEFORE first source-bound output; existing local renewal lane and
basis dedup handle it. Already safe equivalent work continues while renewed quote
is prepared. No new solver cadence/pool or forced assignment.

Permanent regression3cases: held new iron hoe reaches owner TO_CELL/HARVEST with
original accepted Use; combined rate admits faster equipment for worker below old
worker-only floor but denies actual slow rate/missing/phantom facts; spare can
finish lost wheat branch without taking backed cotton wear. Existing source quota,
pending once, whole-cell and cultivation continuation tests retained/adapted API.
Native trace field-rules now names harvestAdmission,actualRate,quotedRate,actualtool
instead of leaving all harvestEligible0 indistinguishable. Runtime validation and
full food proof remain outstanding; source tests are not geographic productivity.

M3F committed06108103f2d95ef7300fa25f744630426b89f231, clean source, packaged/isolated
verified and deployed SAME374pair. Receipt m3f-harvest-admission-deployment.json;
processd64e3de4-f44c-414d-9d53-e130c9804a44.330recovered/0failed/bodyConflicts0.
Native observer22991/PID330846 terminalFINISHED.290227->291475 ordinaryCOLD20WORK,
capture587cba4e-2f0b-4756-a014-eb12eaf04c00,3385events/0loss/errors COMPLETE.
18HARVESTED+18PLANTED, actual owner wheat+18. All18recorded field-rules have ADMITTED;
57adopts compute median6/max44ms,adoption37/max77ms. Same resident7-6 with SAME iron
hoe lot625 now actualRate1650 versus quoted550, harvests repeatedly.7actors appear
in field-rules,8jobs by ending model; no forced assignments/resources. Captures
not matched workload benchmark and do not prove regional sustainability. Final
native clock20 and traceSAVED; subsequent regional run separately changes rate.

Agronomy horizon resolved statically: NaturalWorldProfile uses rainfed slowPeriods3,
Cadence.resourceGrowthStageInterval3000, MATURE_STAGE7 => maximum viable seed-to-ripe
period63000ticks. Existing48k observation could not prove all-climate renewal.
Next bounded region-day observation tests connected grain->bread->meals over24000,
not full renewal/balance. Uses existing same-interval/per-owner counter collector,
no trace/gifts/jobs/loading, COLD100 then restores20. Actual findings determine
whether another connected blocker needs repair before a more costly renewal run.

### M3F regional day result and the next causal boundary

Region38526/PID355324 terminal TARGET_REACHED.294214->318361,24147ticks/293.35s,
COLD100target restored20 independently verified, no players/HOT/loading/gifts/jobs.
Same source061081/processd64/worldnamespace. Collector covers SAME exact requested
interval;0gaps/errors,flowgroup limit not reached. Actual owner wheat/harvests+1525;
flow1515wheat extraction/1704wheat input;568bread output/567MEAL. All-custody stocks
wheat-181,bread+1,341meal closures;hungry266->229(minimum182 during calendarwindow).
Independent owner counter stamps and flow boundaries retained;10grain discrepancy
not classified as conservation bug from mixed boundaries. Mature2891->2879. No
sales. Proof m3f-harvest-admission/region-day/finding,flow-summary,interval,models,
actors,baseline/after/samples. Duplicate rolling histories removed from sampled
admin files; SAME requested interval history and latest facts retained, omissions
labelled.73MB->approximately14MB. No autonomous food/trade sustainability claim.

Unlike prior48k run, grain now gets harvested and bread consumed; residual ripe
backlog still prevents calling this only an area/biology balance problem. At end,
home6 has13SELECT_CELL farmers,341ripe,63accepted wheat stillunproduced and source
FIELD_LAYOUT_CHANGED;home10 has159ripe,115wheatremaining and same layoutchange label.
Home7 source tranche has remaining0,not same failure;24bread output while grain
stock+41. Physical usable wear counts alone are not available capacity.

NEXT M3G source contradiction: CultivationProductionRequests.admission compares
quoted layout revision for equality and blocks ALL harvest after field extension.
But ResourceFieldLayout already retains validated append-only FieldLayoutExtension
history: exact predecessor fingerprint/cell count/nextID,immutable old cells,monotone
newIDs,consecutive revisions; its constructor checks these proofs. Existing growth/
sowing stages are otherwise current. Appending new bare land should require a
forecast renewal but must not stop accepted old-prefix harvesting while it runs.

Map next change through admission, FieldSelections unsupported cells and pure
CultivationWorkReview.SELECT_CELL before editing. Permit only preserved quoted
prefix cells using existing extension proof; new cells cannot consume old dated
output authority merely because siteID matches. Source change/renewal remains
visible; nonappend geometry loss still refuses. Retain original quota/rate/wear and
actual current target/physical source checks. Tests: old mature prefix advances
through multiple extensions/recovery; newly appended ripe cells wait for fresh
source witness; destructive layout revision is refused. Do not delete revision
checks wholesale or add a new geometry/claim ledger. Also investigate home7 exhausted
tranche renewal and downstream grain/fuel supply as a separate precise boundary.

### M3G preserved harvest scope through field expansion

Sourcec6a9fca92: CultivationProductionRequests.Admission now carries the exclusive
quoted cellID limit. Current matching layout or a constructor-validated retained
append predecessor supplies the limit; arbitrary revisions do not. forCell refuses
appended identities. CultivationWorkReview.SELECT_CELL always applies that scope
before creating a source-bound HARVEST. Actual current target/generation/tool/rate/
quota/wear/custody/physical checks stay unchanged. FIELD_LAYOUT_CHANGED still asks
for economic renewal: preserving old work is not treating new land as forecasted.

Native selection receives the SAME explicit scope, excludes only MATURE cells
outside it (new land may still be prepared/sown under its own permission). Empty
choice invalidates on scope change even when both harvest booleans stay true and
no crop changes; completed advice can't indefinitely hide a newly widened grant.
A selected old-prefix cell can still advance under a compatible current grant.
Trace field-rules includes harvestCellLimit/layoutCellLimit/layoutRevision/source.
Removed default full-scope Request constructors and the now test-only bind adapter:
production callers must supply the actual admitted scope, no compatibility fork.
No new geometry store, reservation, owner, scheduler, codec or schema.

Reachable negative/liveness tests: source quote survives two legal between-batch
extensions and codec recovery; old mature cell reaches owner TO_CELL with sameUse;
new ripe cell is refused until real refreshed FieldSupplyCapacity quote; unproved
nonappend layout refused. Real Drools chooser excludes a closer appended crop,
then reopens unchanged empty choice when source scope widens. Initial test setup
incorrectly grew geometry under a live farmer, corrected to actual between-batch
lifecycle (no product relaxation).37selected tests(1existing opt-in skip) passed;
final35after removed-API adaptation also pass, unchanged2ToolSupport reused.
Logs m3g-field-scope-check/final-check,focused-results.json. Package/isolated verify
passed5s. Static reviewer assigned boundary question; not an approval gate.

Before deployment native world335073:home6 source SELECTED/158remaining captured325850,
home10 SELECTED/291 captured326585. Old layout refusals have since renewed naturally;
therefore a post-restart positive trace alone cannot prove the exact old-revision
incident was repeated. Correlate actual scope<currentlayout and sourceID if present;
otherwise retain unit/static proof and label ordinary native work scope honestly.
Do not force land/worker/source assignments to manufacture an acceptance label.

M3G deployed sourcec6a9fca927d029a6669eac22d6ea079a53596942/tree2cc68933942bfe3baf40e8dd6f49c8867085ef3d;receipt m3g-field-scope-deployment.json,
SHA2565765a2f241bca3b8048e735267515341cd430a42163d81bc5669be20d522524a. Same374pair,
process78021db3-b14d-4229-b8cc-9266241ec909,330recovered/0failed/bodyConflicts0.
Read-only adviser found no consequential reachable scope/liveness gap, no approvalgate.

Native73710/PID482886 terminalFINISHED,337986->339232ordinaryCOLD20WORK. No time
preparation actually needed(begin337882,targetsame); recorded mode is capability,
not evidence rate100wasused. Capture312f315b-fd56-4dd8-a5a3-cacfe0d85b45,4711events/
0loss/errors COMPLETE.23HARVESTED/7PLANTED, ownerwheat+24(boundaryextraone),20/20
ADMITTED.115adopts compute median6/max69ms,adoption37/max71. Home10counter+14.
All observed source scopes current:0old-prefixadmissions. Native evidence therefore
proves current execution, NOT repeated old-layout incident; exact old-prefix/newcell/
recovery behavior is static+regression evidence. Don't rerun to force that label.
Evidence m3g-field-scope/native/analysis,finding,capture,events,summary,models,samples.

Next regional run reuses collector for72000ticks, three days>63000max biological
period; ordinary prior planted cohort exists before baseline. Judge actual repeat
output/stocks/wear and consumption, not a promise of sustainability from elapsed
clock. No resources/work/loading/player/HOT, COLD100 target thenrestore20; bounded
1800wallsec hanglimit. A decisive technical blocker redirects diagnosis early via
existing stop-requested path; do not blindly wait. Full goal remains open.


## M4A/B — Source diagnosis and renewal of an unsupported remainder

M3G regional proof completed343598->415645 (72047ticks/822.25s,COLD100,
restored20). Owner3321grain, flow3315grain/3654consumed,1218bread/1225MEAL;
stockgrain-333,bread-7,ripe2619->3928,hungry248->269,zero sales/gaps/errors.
A full elapsed growth horizon contradicted sustainability, rather than proving it.
Retained `m3g-field-scope/region-72k/finding.json` and exact interval; independent
owner publication boundaries are not exact output attribution.

Exact contradiction home1: future bread allowance29/unexpired, old wheat quota94
already produced178/remaining0, stockwheat1,641ripe, no station/supply/delivery
steps. Native needsLocalRenewal inspected stock rawRequirements from actual
orders (empty), then required exhausted/expired recipe allowance. Authorization
survived without replenishing its material backing.

41e6e9736 adds one readonly CultivationSourceView shared by production_model and
existing graph: per-request current/preserved/unproven footprint, exclusive cell
limit, admission and output; global portfolio review is separately labelled.
A missing cotton footprint must not label healthy wheat refused. Diagnostic
regressions extend the real source-admission fixture; no new canonical state.

b47866578 uses Execution.unbackedProcesses derived from SAME finite execution
reconciliation/backedRecipes, with actual selected remaining chain, port stock,
incoming/source limits and shared inputs. Native projects before local renewal;
unsupported work can request renewal despite positive recipe allowance. Bounded
last-projection facts reset on a new choice and show generation/projection tick.
Incoming changes invalidate the physical projection. Existing cadence/semantic
retry guards and stock mutation authority remain; no new solver or graph.
40CropDemand+4targeted core checks passed, including depleted inputs before any
station order, delivered ports, satisfied demand and spent allowance. Diagnostic
6source checks passed. Package/isolated verify9s passed.

The initial b478 native observation ended12477ticks/158.66s. Original PLAYER_JOINED
label is UNCONFIRMED_PLAYER_LIST_RESPONSE: no login in startup log, immediate list0,
anomalous original raw reply unavailable. Preserve method-review.json; do not
assert a real player intervention or guess the exact response. Counters/flows are
retained, not full balance evidence. Native later home1 localRenewals1 confirmed.

2fcd02401 prevents a duplicate local forecast over the exact baseline already
owned by a newly started domestic calculation; a changed baseline can still
supersede an older optional search. Package/isolated verify10s passed. Same374pair,
source/tree/hash in m4-renewal-dedup-deployment.json;process4cdfc30b-c0f3-40cf-8eb0-0eef5dce43df,
330recovered/0failed/bodyConflicts0. Source clean; no gifts/jobs/reset/loading/HOT.

Native20820 terminal TARGET_REACHED454086->478184,24098ticks/287.28s,COLD100,
restored20. Owner/flow1068grain,1209grain inputs,403bread/428MEAL;stockgrain-141,
bread-25,257mealclosures,hungry224->225,zero sales/gaps/errors,notcapped. Eight
accepted local renewals in six homes. Renewed source capture precedes adoption:
outputSinceCapture alone includes work done under the predecessor and is NOT
proof of post-adoption advancement. Ordinary20 successor at481245..481249 retains
the SAME accepted wheat source IDs: homes5/9/11/12 grain counters advanced18/3/10/8
after terminal adoption sample. This proves advancement after renewed admission,
not exact individual effect attribution or sustainable regional food.
Evidence m4-renewal-dedup/region-day/{finding,interval,samples,ordinary-successor}.

## Next connected cut — Joint equipment-service alternatives (mapped, not implemented)

Observed local renewals advanced through crossbow/axe/hoe CP queries before the
common essential-food portfolio; several had not finished after the 24k interval.
This is progress in live calculations, not an established deadlock. Acceleration
scales game time, not optimizer wall time; no ordinary20 delay ratio inferred.

Source chain: OwnedProductionDemand.calculate(boolean), equipment deficit while
loop -> equipmentOptions.planner -> allocateNewOutput per sorted alternative ->
manual missingUnits/missingWear decrement and concrete item targets/exact repair
services -> SupplyPlanner assessment -> common due allocation/portfolio objective.
Separate candidate funding CP calls are NOT ownership checks. They both delay the
first useful checkpoint and discard alternatives before common scarce-resource
selection. The pure actual owner admission remains later and must be preserved.
Read-only adviser independently confirmed this boundary and the following cut.

Prepare bounded alternatives for each EquipmentDemand (manufacture and exact
repairs), useful wear, restored units, actual material/station scopes and finite
counts. Feed them into the existing common CP-SAT physical witness before its
first allocation. Essential food stays first; remaining equipment/other household
service is valued jointly over the same inputs/labour/heat. Project only chosen
manufacture Requests/Workplaces and exact-target repairs. Remove the old per-tool
funding loop and manual hypothetical deficit spending in the same integration.
ServiceCost can order hints; it cannot preselect the only allowed alternative.

Reuse finite services/portfolio and OR-Tools constraints. Current FiniteProductionService
is ONE token and one value: insufficient for batch manufacture, heterogeneous wear
and shared deficit caps. Add a bounded aggregate service demand (concurrency AND
wear, capped utility) and allocation of tool output between demand pools; the same
tool output must not grant duplicate concurrent capacity, spend the same wear
twice across pools, or also be sold. Legitimate sequential reuse is not forbidden;
its finite wear and applicable work windows must still be shared. Exact repair target max1 is
shared across stations and pools. Do not add one independently valuable root per
alternative, scalarize units+wear unsafely, or just delete the presolve and keep
its first potentially unavailable recipe. Material witness and exact repair ID
must survive projection/reconciliation/cancellation unchanged.

Actual source forecasts remain limited by actual tools. A hypothetical new hoe
must NOT create free future harvest/mining capacity. Investment timing is a
separate physical dependency, not an assumed benefit of this cut. Map all live
FiniteProductionService/ServiceValue/PortfolioAdvice/Alternative constructors,
CP goal/material balances, projection and test consumers before edits. Reuse
existing scarce-input, exact-repair, selected-material, delivered-port and portfolio
cases; add missing shared-pool/quantity progression cases rather than mirror APIs.
Whole M4recurrence/admin, M5families/trade, M6legacy/full audit stay open.


Live integration inventory for this cut (2fcd02401, source verified):

| Boundary | Live production consumers |
| --- | --- |
| Finite service construction/attachment | OwnedProductionDemand.repairService, ScopedAllocation.withServices -> ProductionChainAllocation.withServices/Basis.serviceCaps -> CpSatProductionPlanning.connect aggregate caps. Current service only models exact repairs. |
| Joint value contract | ProductionPortfolioChoice.ServiceValue/Alternative, OwnedProductionDemand.PortfolioAdvice constructor/project and calculate projection. Preserve new service data through every reconstructed advice. |
| Native comparison | FrontierV3OwnedManufacturing.Market.domesticBaseline creates one Alternative; comparePortfolio creates domestic/candidate pair. Both need identical service semantics; no special local-only objective. |
| CP refinement/replay | CpSatProductionPlanning PortfolioCalculation frame/service objective/evaluation, incumbent refinement reconstructs Alternative. New service facts must survive that copy and query identity, and actual material consumer allocation must back service credit. |
| Witness projection | ScopedAllocation.workplaceKey/workplaces/recipes uses RepairService mapping; calculate.project chooses repair request only from selected token. projectExecution validates exact target condition, selected material/wear and remaining allowance, then drops retired service requirements. No solver-only service keys in real stock targets/shortfalls/chain. |
| Actual effects | Existing manufacture/repair Request, ProductionWorkplace, StationSupplyOrder, stock/equipment owners remain authorities. No new persistence schema is implied by adding disposable solver service facts. |

Meaningful existing checks to adapt/reuse: OwnedProductionDemandTest exact repair
material/target/cancellation, repair-as-service, shared finite fuel/inputs, lost
forestry tool bootstrap, broken weapon repair, current port-backed execution;
ProductionPortfolioChoice and EconomicRestartFunding comparison/conditional witness.
New checks should prove an available alternate can win when preferred inputs are
scarce, heterogeneous service cannot be paid repeatedly beyond one deficit,
multiple required units can be made, a shared exact repair/output is not reused
as independent concurrent service, and selected work really projects to ordinary
requests without an extra funding solve. Tests of record construction alone would
not prove this migration. No unconnected general-purpose service API first.


## C1 checkpoint — Shared capped equipment service, c5f1c5d95

Intermediate only; no package/deployment. Current server2fcd unchanged. Added
ProductionServiceDemand option limits and capped unit/wear metrics to the existing
joint model, with output assignment across consumer pools. Metadata survives
incumbent/replay/query/refinement. Real consumer groups the OLD preselected
manufacture/repair work per original deficit. Removed obsolete provider utility
and old serviceValues map; provider physical scope and consumer policy separate.
Native comparisons now receive whole PortfolioAdvice.alternative(cash); refinement
uses Alternative.withIncumbent. No second planner/owner/store/schema.

Old per-tool funding still remains. This checkpoint must not expand candidates
or be described as complete presolve removal. 40focused checks pass, final28after
metadata tail/native compile pass. New semantic cases exercise shared output,
multiple concurrent units, capped heterogeneous wear, not DTO construction.

Source review exposed two REQUIRED C2 boundaries. Preliminary SupplyPlanner assess
already chooses purchases/spends planning cash before joint selection. Existing
project retains old plan/targets/sourcing even after changing selected chain;
projectExecution retains proposal roots/selections and is NOT an assembler of a
newly selected choice. Need original consumer roots versus option bounds, chosen
service assignments and purchases, then coherent targets/plan/requests/shortfalls/
source witnesses. Preserve actual contracted loads/arrivals. Just deleting unused
requests afterward cannot refund cash or repair the earlier candidate choice.

Existing CP supplies withPurchases as fixed amounts and Alternative.cash fixed.
Either keep explicit NONBINDING sourcing hints separate from accepted results, or
model bounded optional purchases jointly. Excluding all gear from initial assess
would lose purchased tools/missing repair materials; including all alternatives
would buy/reserve for all. Current SourcingMarket.retained can reduce quantities,
but its proportional spend projection is not exact nonlinear freight pricing.
LotTransportCost.quote/funded is authoritative for invoice rounding/lot bands.
Pending adviser scope question compares these two coherent designs; no new trade
execution or workflow service is required merely for captured solver options.

Also freeze one consumer-pool unit and wear value before offering alternatives.
EquipmentWearValuation.workPerWear = nominalWork*1000*labour/tool.speed is a cost,
and ServiceCost adds it to acquisition. Old positive wear utility would reward
slow tools if reused across alternatives. Per-kind commodity unit values likewise
pay different benefit for one slot. HouseholdServiceValuation has item anchors,
not an existing complete equipment-service price. Reuse EquipmentDemand.Wear's
common work basis, a shared frozen anchor, and separate option-specific productive-
use expense on capped assigned wear in objective/replay/bounds. Do not charge full
unused durability, invent future harvest, or hide work cost as positive benefit.
C1 keeps prior option valuation provisionally and is therefore NOT C2 acceptance.


### Accepted C2 sourcing direction — optional purchases in common CP

Main accepted adviser B after inspecting current Source.quantity (already a
LinearArgument) and fixed constructor purchases. No second trade planner or
workflow. Move uncommitted offer q/date/ID, shared cash, preparationGroup exclusion
and exact transport mode into the existing captured solver input; keep actual
owned incoming/confirmed commitments separate. Current Market route/provisions/
crew trial and qualification remain authoritative for which conditional source
may appear. DEFERRED is never ordinary physical stock merely by selecting q.

Exact PurchaseConsent.covers matches deal/offer/quantity. A ready approved lot
allows0 or its approved quantity; resized/changed terms require ordinary consent.
Model the available tariff, not an average price or always economic quote(q): a
higher-economic/lower-cash option may be the feasible one. LotTransportCost ordinary
bands use charges; perUnitInvoice has a bounded exact table up to4096 and is not
monotone (freight10+goods1: four16,five15). Zero quantity has zero variable cost.

Today's purchased supplies are excluded from physical input expense and invoice
is charged via external Alternative.cash/portfolioValue. Move optional invoice
into CP/cash bound once; external fixed cash must not charge it again. Selected
purchase quantities/terms/costs belong to Outcome/JointSelection, incumbent,
refinement and query identity. Selected-result assembly must then reconstruct
public targets, supply, sourcing selections, requests, raw shortfalls, exact
workplaces and source witnesses. Never keep the old preliminary selection list
merely because material/recipe counts were filtered later.

Migrate three Market consumers together: INITIAL_SELECTION, ready/own-trip
comparison frames, finishSingle hypothetical foreign intents. Signed loads,
existing reservations and actual arrivals survive regardless of new equipment
choice. Ordered implementation: common pool pricing/use-expense, optional purchase
solver data/model, selected-result assembler, all equipment alternatives/removal
of old funding loop, focused edge/liveness checks then coherent native deployment.
C1 is only the checked intermediate foundation, not completion of these steps.


### C2 utility checkpoint — c0bbd6419 (not deployed)

Metric owns common per-unit value; provider Contribution owns units and nonnegative
productive-use expense. EquipmentWearValuation freezes one demand reference from
cheapest nominal acquisition among compatible catalogue tools with positive whole-
operation usable wear. Nominal acquisition=max(public reference, cheapest Individual
manufacture material/heat/nominal labour). No stock/ask/mining dependence. Wear
benefit=ceil(reference acquisition/usable wear)+reference productive-use work.
This is explicit initial finite policy, not optimal technology/equilibrium claim.

Actual work expense uses cheapest assigned wear first, deterministic ID tie,
exactly min(missingWear,sum(assigned*usefulWear)); subtract after max(unit,wear
benefit), even when concurrency benefit dominates. No unused lifetime charge.
Same expression in CP score, incumbent replay, refinement and diagnostic
serviceUseExpenseRaw. Metric API prevents per-provider benefit inversion.

Two added semantic regressions: faster provider chosen without full-lifetime
charge and retained witness replay; two concurrency slots but ten work units,
fast provider covers work once despite lexical order/greater unit benefit.
42focused checks/native compile passed40s before final lazy-anchor-only tail
(log m4-service-use-expense-connected-check). Existing actual material/identity/
loan/repair tests retained. Source checkpoint only; old per-tool funding and
preliminary sourcing/result assembly remain, server2fcd unchanged.


### C2 optional purchase kernel checkpoint — 7fb2ac501 (not owner-integrated)

ProductionPurchaseOptions captures cash/lot/quantity-domain/tariffs with immutable
full terms; READY only, deferred authority remains caller's existing admitted
trial. No trade execution or reserve owner. PortfolioProblem holds original
fixed Basis+optional facts. JointSelection holds exact selected lot/q/tariff;
selection bakes chosen dated purchases into next once. Incumbent validates full
derived Basis, membership/budget/preparation groups; Key includes both options
and choices. Refinement never treats baked selected purchases as extra fixed
supply. Existing selected material balance reads variable Source quantity.

Draft adds variable purchased sources before root/connect. Root bound now derives
transferable nonprocess Sources, preserving fresh/local scope rules; this avoids
zero direct-import capacity when no local producer exists. Optional latest date
extends otherwise-unbounded horizon. Exact lots0/full quote; ordinary freight via
ceil-charge constraints; per-unit rounding exact bounded table (existing capacity
guard); actual tariff selected under shared cash/preparation limits.

Purchase economic cost subtracted once from score; Evaluation.cash excludes invoice
and purchaseExpense reports noncash opportunity cost. Draft production expense
continues excluding bought input price. Selected witness quantities/modes survive
withServiceAssignments/query/refinement and supply next ordinary allocation.
Native choice diagnostic exposes purchaseOpportunityExpenseRaw.

Five new regressions: direct import without local producer/unbounded deadline,
replay and no extra stock/changed invoice rejection; exact approved lot no shrink;
higher-economic/lower-cash tariff; nonmonotone rounding5items15 versus4items16;
upstream purchases shared cash and organizer preparation exclusion. Final47checks
(17portfolio,5purchase,3provider,12actualtool/repair,10architecture)+native compile
pass46s. Logs m4-optional-purchase-{compile,check,connected-check}.

Still REQUIRED: wire actual OwnedProductionDemand/Market offers, replace preliminary
SupplyPlanner spending and fixed hypothetical purchases with this contract, assemble
selected roots/supply/sourcing/requests/shortfalls/workplaces, enumerate all tool
alternatives and remove presolves. Kernel alone has no live owner consumer and is
not migration/native acceptance. Server remains2fcd. No new schema.


### C2 actual selected-supply checkpoint — aa80a9f25 (not deployed)

SupplyPlanner.describeSelected now supplies the actual OwnedProductionDemand
projection: only selected scheduled processes determine production, inputs/fuel,
station-local net draw and current invoices. No unbacked recovery wish becomes a
manufacturing Request. Selected gear quantities/repair inputs form execution roots;
service tokens stay internal. Captured backedRecipes intentionally empty, current
physical projection owns readiness/backing. Actual station/warehouse heat and
materials determine request readiness, including delivered ports.

Result.quoteNeeds stores normalized purchase-only discovery facts independently
of the heavyweight portfolio; quotingSupply is used by TradeQuotePlanning's actual
calculate/indicativeExpenses paths and peer quote views. Native withoutPortfolio
previously would have erased discovery; with/without transformations now preserve
lightweight facts. Canonical supply retains its own priorities/protection/invoices.
Open raw source-development needs (cotton/fuel etc.) remain nonbinding requests,
not selected manufacturing allowances. At this checkpoint they and quote needs
still derive from OLD preliminary/provider selection; all-alternative max-per-pool
discovery is required with removal of that selection.

Removed calculate(Input,SettlementProductionPlan,...) and AcceptedSupply.targets: no
live caller, Serena found only two test methods. Their unique import accounting,
no fictitious inventory and persisted-plan assertions now use actual current
projectExecution. Changed affected semantic expectations: partial available cloth
backs4arrows, not32unfunded; future ready-fuel bake is a selected dated operation
but not physically ready; delivered ports are ready despite empty warehouse.
Source-failure tests exposed lost cotton/fuel discovery and were fixed rather
than removed. Existing repair/material/loan/native-admission obligations retained.

123checks/native compile passed63s:77OwnedProductionDemand,17portfolio,5purchase,
13TradeJourney,1GroupTradeJourney,10architecture. Last tail only removes unused
early finance projection (unchanged consumed demand/purchase fields) and documents
readiness. Logs m4-selected-supply-{compile,check,connected-check,handoff-check}.

Remaining C2: actual optional purchases+exact approved terms across3Market paths,
fixed signed/timed supply split, no fallback to preliminary selections after real
zero choice, all tool alternatives/shared exact repair capacity, max-per-pool quote
discovery, remove per-tool funding/manual deficits. Current projection improvement
cannot refund the still-earlier purchase allocation. No schema/native acceptance;
installed server remains2fcd.


### C2 shared equipment selection — 08a35f38c (not deployed)

Actual OwnedProductionDemand no longer runs the per-tool allocateNewOutput loop,
chooses one recipe before the common objective, decrements private deficits or
preempts an exact repair target by enumeration order. All compatible bounded
manufacture/buy tool products and eligible exact repair alternatives enter the
same service assignment. Repair variants share finite `repair-target:<id>`1;
local-only service must use produced flows into its additional consumer roots,
not production already committed to an earlier fresh load. Requests/workplaces
come only from the chosen witness. Old equipment-only valuation state removed.
Native comparison captures the same options; normal calculate now also runs the
common objective rather than maximizing all mutually exclusive provider roots.

The widened choice exposed an actual c0bb valuation defect. Correct value is
max(overlapping capital metrics) + independent reference productive-work benefit
- actual productive-use expense. The previous max hid the work budget under unit
capital. Work reference uses actual usable compatible technology, basic compatible
fallback if absent, not a hypothetical cheapest faster technology that makes
renewable wooden tools uneconomic by construction. Still finite initial policy,
not a calibrated regional equilibrium or invented harvest output.

Explicit bounded lexicographic service policy now food -> concurrent availability
-> nominal continuity wear -> money. Continuity is one whole operation per worker
plus forecast wear during compatible equipment's nominal SupplyPolicy.leadTicks,
capped by the captured forecast/window. This prevents waiting for the last tool
to become unusable without declaring all optional horizon wear mandatory. Existing
coverage receives the same credits in comparison, replay and refinement. Continuity
has no second productive-use expense. It is NOT a dated proof for burst work or
actual procurement lead; downstream capacity and renewal dates still need the
full connected native recurrence proof.

Quote inquiry is separate from canonical work/resource grants: per-item maximum
across one consumer pool's alternatives, add independent pools, deduct shared
coverage once. Known carried/promised intermediates stop redundant raw ingredient
expansion; they do NOT make execution ready. Existing continuation caches each
bounded branch. Raw source development uses only remaining service/consumer needs
and the selected programme's residual shared supply, with undated actual backing
counted once. A fully selected wood tool no longer asks for stone/iron alternatives
as additional canonical raw needs. No cash/reservation from these inquiries.

Checks: connected OwnedDemand77 + portfolio20 + purchase5 + TradeJourney13 +
GroupTradeJourney1 + architecture10 pass (126); focused SupplyPlanner21 +
portfolio20 + architecture10 pass (51, overlapping). Native compile passes after
removing unused valuation/repair-material fields. Logs m4-equipment-{connected,
inquiry-policy}-check and m4-equipment-final-compile. The initial 11 failures were
not hidden: work/capital/minimum algebra and remaining source coverage repaired;
wooden lifecycle fixture now pairs full healthy coverage (no forced repair) with
still-usable near-exhausted working tool (exact worn spare repaired). Two upstream
recipe fixtures declare actual grade2 need so they test ore/iron chain rather
than accidentally demand iron when wooden manufacture is an admitted alternative.
Three distinct regressions cover local-only fresh-load reuse, lost independent
work budget, and large wear reserve displacing an absent working unit; inquiry
regression covers shared stock and carried intermediate double production.

Still NOT connected: optional purchase kernel to actual owner offers; preliminary
consumer sourcing/fixed hypothetical purchases remain. Gear imports cannot yet be
claimed integrated. Full quoted alternative inputs are still fixed by existing
buildDefinition/repairService recipe-material selection, not arbitrary CP ingredient
substitution. Preserve that limit during the next connected source change.

Next mandatory-source boundary, established by prior adviser/source review:
1. allocateRequiredAll retains found partial amounts in prefix.goals. Full failed
   loading/floor requirements survive only in diagnostic obligationCoverage and
   frozen flags. Optional purchases cannot repair requirements absent from CP.
   Capture full dated requested obligations after real credits, count cumulative
   household floors once, and distinguish loading from household service.
2. Distinguish inadmissible seed from executable feasible incumbent. Derive final
   obligation coverage/protection from the completed SAME witness; do not retain
   monetary/essential floors from an invalid seed or execute it on UNKNOWN.
3. Current paired model builds both frames' hard goals unconditionally. A truly
   impossible trip must not make valid domestic work infeasible when pre-gates
   are removed. Resolve frame admissibility/feasibility before accepting optional
   sources; merely deleting obligationsCovered gates is incorrect.
4. Restricted eventSlots1 INFEASIBLE is not full impossibility. Existing expansion
   only follows a witness. Missing seed requires bounded expansion/PENDING rather
   than a terminal rejection or executable fallback (early+late two-event case).
5. Then separate fixed signed arrivals from optional READY/admitted-trial offers;
   retain exact organizer-approved0/full terms (TradeMarketPricing.sourcing currently
   drops approval; native qualified clears approval on resize); selected zero cannot
   fall back to old source selections; remove corresponding external cash debit.
   INITIAL_SELECTION, own/ready comparisons and finishSingle foreign intent must
   switch together; DEFERRED remains nonphysical outside an explicit trial.

No schema change, package/deploy/native run this cut. Server remains2fcd; full
M4 recurrence/admin, M5 remaining families/trade and M6 replaced-path removal open.


### C2 independent feasibility — 3d255376b (not deployed)

Actual ProductionPortfolioChoice.choose now compares two SINGLE-world CP
calculations over the same frozen values/tiers. A journey and staying home do
not require simultaneous feasibility. Existing ProductionPlanningContinuation
retains each child, advances one phase at a time round-robin, and releases each
completed model. No new pool, persistence, resource authority or workflow system.
The former paired selector/counterfactual refinement branch is removed; the
single-world constructor rejects multiple frames.

Evaluation has explicit FEASIBLE/INFEASIBLE/UNKNOWN and Optional<JointSelection>
witness. Unavailable alternatives have no allocation; allocation() refuses them.
Comparison selects only real feasible witnesses, domestic on ties. UNKNOWN peer
cannot count as a proven refusal; optimal stays false. Existing feasible incumbent
survives an expired later solve/refinement. Score/essential non-regression floors
apply only to a validated feasible incumbent, not an empty diagnostic seed.
Market.compare projects only present witnesses; choiceFacts exposes feasibility.
commonWitness now means the selected programme has an actual feasible witness,
not a requirement that every peer be feasible. Check this interpretation at new
consumers; all existing live reads inspected, native compare updated.

requiredPortfolio(total, requirements) captures COMPLETE dated Requirement(key,
request,consumer), before any partial allocator result. Required household amounts
are subtracted from optional total roots and added back once to household coverage;
loading is separate real cargo, never household utility. Bounds/identities/captured
allowed processes/deadlines checked. Nonempty obligations start WITHOUT a feasible
incumbent. withPurchaseOptions preserves that state; a completed selected witness
must retain all hard goals before withIncumbent can make it executable. Optional
inputs, full loading and household service share one physical/cash model.

No-witness INFEASIBLE in a restricted event model triggers bounded expansion of
that same problem; if expansion hits retained event/flow capacity status remains
UNKNOWN. A proved infeasible relaxed material model or complete event model can
report INFEASIBLE. No diagnostic zero-work seed becomes an executable fallback.
Best feasible witness is retained when an expanded model later expires.

130 connected checks: OwnedDemand77,portfolio23,purchase6,TradeJourney13,
GroupTradeJourney1,architecture10. Initial129/130 pass; last new test had raw arrival10
and finished bread deadline10, invalid setup, fixed to20. Focused39checks pass
(portfolio23,purchase6,architecture10). Final native compile14s after consumer
root/deadline validation and diagnostic formatting. Logs m4-independent-programmes-
{compile,check,handoff-check,final-compile} under build/economy-causality-migration.
Four meaningful added cases: impossible journey cannot suppress domestic output or
supply fake allocation; early/late hard output expands without seed; deterministic
UNKNOWN without complete witness cannot execute; optional input purchase backs
loading+household minima once, including replay. Existing valid-seed timeout case
retained. No native execution/deployment/performance claim.

### C2 owner optional supply and timed service — db067bdb7 (private, incomplete)

The actual OwnedProductionDemand capture now uses requiredPortfolio over the
original physical basis, full dated loading/household obligations and optional
READY offers. Removed preliminary sourcing/fixed hypothetical purchases,
achieved-only hard prefixes, duplicate urgent allocation and the unused scoped
assessment method. Zero selected purchases is a real zero, never fallback to a
previous selection. Fixed signed/timed supplies remain separate. withFinished
retains a real source-export tail without freezing the free household roots or
losing optional purchase terms.

Native domestic baseline, INITIAL_SELECTION, own/ready comparison and foreign
intent now consume the same capture. Pre-gates cannot reject it before optional
sources solve the full requirements. A capture without a feasible witness cannot
publish work. finishSingle no longer greedily pre-funds hints: one explicit
conditional trial chooses quantities/cash, and only deferred intents cross back
into the physical programme. Its existing physical purchases remain assumed paid
supplies, with their invoice deducted once. Ordinary optional invoices are charged
inside CP, not again in external cashValue. No new pool/workflow/stock authority.

TradeMarketPricing.sourcing retains exact organizer consent; changing lot size
clears consent and requires a new approval. Lot cannot relax an exact approved
source. Same original terms/quantity survive replay and native trial copies.

Removed early presolve is replaced with time-qualified service in that SAME flow
model. Order: early household food -> horizon food -> tool availability -> nominal
continuity -> money. Consumer Goal indices and identity-based Need membership
exclude cargo even if its item/date/quantity equal a household goal. Source date
is reified both ways; only actual on-time consumer flow contributes. FixedConsumer
and measured nearTerm are separate: replay cannot subtract a measured early meal
again from total demand. Carried/confirmed urgent credits added once by owner.

Connected126 checks:125 pass, one genuine failure remains:
anUnsuppliedStationOrderCannotHideAGenuineRecoveryPurchase. Log
build/economy-causality-migration/m4-owner-timed-service-connected-check.log.
Portfolio25/purchase6/conditional7/architecture10 pass. Core owner77 initially had
four failures: parity-priced already-loaded wheat now uses actual scoped input;
a merely cheaper source is allowed at equal service; explicit previously attainable
meal floor prevents a late fuel source delaying that meal; deferred reprojection
asserts no executable purchase/finance instead of obsolete whole advice equality.
No product failure was disabled. The remaining failure is described below.
Native compilation passes. New edge case retains full accepted household minimum
when today's softer target is smaller:6 held vs10 required cannot be a witness;
a real optional4-bread source can fund it. 98069cffb retains that same floor after projectExecution overlays today's
consumableTargets, using one helper in planning and physical projection.
Focused log m4-full-household-floor-check.log. No package/deploy/native run.

### Next connected boundary: existing station completion versus replacement

Confirmed source cause: calculate adds unsecured promised output to undatedTargets
and subtracts it from consumer roots, while addStationInputs exposes only missing
inputs. Thus an unpowered/unfed pending order can hide a real READY import of its
output. Old test asks for4planks with an empty staged woodworking order and a real
4-plank supplier; model selects0. Do NOT restore greedy sourcing or remove this
assertion. Map:

- StationSupplyPlanning.promisedOrder reads staged supply or the exact authorized
  stock-plan preparation before station publication. Identity/sequence come from
  existing owner state; no second order store.
- collectCoverage records promised and unsecured output; allocation/buildAllocation
  expands recipes into station aliases. localStock subtracts promised inputs,
  operation-bound inputs, committed fuel/heat and remaining machine occupancy.
- completionDependencies (execution path) extracts still-missing inputs/heat,
  retains existing output IDs in continuing and chooses completionFuels. It currently
  adds EVERY retained order to continuing, not only a selected completion option.
- native planningCommitments currently adds retained timber labor only; do not
  assume station completion labor is already reserved there. Check worker/calendar
  and remaining work explicitly for a running operation versus an unstarted order.
- SettlementProductionPlanning.retainOrder follows selected recipe or a physically
  supplied batch; execution.continuing overrides it. Machine/exact maintenance
  closure is distinct. Cancellation/reclaim must go through actual owners.
- ResourceAllocationState.stationReclaimable permits reclaim when new plan has no
  step for that station. Therefore idle leftover INPUT/FUEL is not automatically
  sunk/irreversible; blanket localScope zero price is WRONG. Keep opportunity cost
  for transferable/reclaimable stock. Only actual paid/bound completion inputs have
  no second marginal acquisition cost.

Implement finite completion alternatives using the existing CP model and selected
programme: bind station/recipe/existing output IDs, account only missing inputs,
remaining heat and unpaid work, emit product at completion. Completion and READY
import must feed the SAME consumer root. Existing machine time, bound lots, heat
and progress are counted once, not subtracted by localStock then charged again by
completion. Preserve partial/first-batch readiness; an entire large order must not
hide an already feasible prefix. Selected completion maps to the same order and
continuing/completionFuels, never a new manufacturing request. Nonselection does
not silently erase a running canonical operation or free its custody. Distinguish
unstarted cancelable preparation from running work; release/reconcile normally.
No new workflow engine, cache, store, or generic framework without a consumer.

After closing this boundary: connected actual own/ready/foreign-intent checks,
package/deploy coherent C2, then ordinary geographic recurrence/food/trade proof.
Old AcceptedSupply still passed to compiled projectExecution constructor; remaining
field reads are buildDefinition/describePlan (fresh calculate path). Recheck actual
reachability before retaining/removing it; actual execution consumes proposal
explicitly. Recipe ingredient variants remain preselected, not arbitrary CP choice.
M4 recurrence/admin, M5 remaining families/trade and M6 legacy remain open; runtime
still installed2fcd, no schema change/push. Full goal is not complete.


### Station completion boundary closed — 3b43ab3c6, 2026-12-13

The preceding section records the diagnosed pre-change boundary. Implemented
finite running-operation completion on the same machine with predecessor edges,
remaining work/heat and bound inputs counted once. Unstarted preparation competes
against real READY output supply under full input/work cost. Selected exact
continuations carry capped first-batch grants and ingredient mix through stock
admission, codec and actual station binding. Physical projection filters selected
completion facts before both promised output and reserved input calculations;
a declined preparation cannot erase a replacement import. Preserve genuine new
owner-admitted handoffs and distinguish FORECAST from EXECUTION budget projection.
Removed dead AcceptedSupply plumbing. Exact/repair families still retain existing
reservation semantics and require later migration; no full-family claim.

Connected166 component checks and native compilation pass, clean package verified.
Logs m4-station-completion-projection-check.log and
m4-station-completion-package.log under implementation build/economy-causality-migration.
Candidate schema375 requires fresh world/database; installed runtime remains2fcd
schema374. Native adapter checks/deployment and autonomous recurring regional proof
are next. This is reusable admission/continuation protocol with existing owners,
not a new workflow framework; future hive may reuse it without economic policy.


### Fresh375 native deployment and first harvest — 2026-12-13

Clean3b43 packaged/installed; fresh world natural-station-completion-seed140-20261213,
DB pm_main_station_completion_20261213, namespace c321ccf9-5a4f-441d-9324-c3fcb1ad512f.
Initial bootstrap -> native saved joint point -> resume proves330recovered/0failed,
12economic/security owners, bodyConflicts0. Native adapter22checks passed.

Initial COLD100 interval3237..35130 was ended on an actual method discriminator:
Northwatch's retained wheat capture3188 has firstOutputDelay69131, beyond the
initial48k target. That interval proves startup/planting/material work, not food
failure or sustainable balance. Same world then continued36988..108238 (71250ticks,
925.69s), no gifts/resources/forced assignments/loading/HOT, restored20TPS.
Exact admin interval has no gaps/errors/group cap:772wheat extraction,276wheat
input,92bread output,88bread MEAL, zero sales,hungry330->329. Food chain advances,
regional food balance NOT proved. Initial empty grain/bread stock is real.
Northwatch trace33335e78-116a-4ca5-935f-df65de0538f1 is tail-only:containsStartfalse,
containsEndtrue,no sequence holes/JFR loss,producerErrors5,statesTruncatedtrue,
completeCapturefalse; do NOT infer whole-lifecycle latency from it. Admin flow
interval and independent owner counters are separate evidence.
Evidence build/economy-causality-migration/m4-station-completion-fresh/
{region-cycle,first-harvest}/{finding,interval,after-model-*,activity.summary}.

### Feasible domestic witness handoff during refinement — 071115aaf

Source/adviser established a real publication gap, not the cause of all native
hunger: PortfolioCalculation retains a completed feasible bounded programme then
expands event slots; evaluate yielded without exposing that programme, and
Market.domesticBaseline published only after the whole optimize call returned.
The early native visits/events counter alone does NOT prove a witness existed;
restricted-model INFEASIBLE expansion produces similar counters.

Added optional immutable checkpoint to existing Calculation/evaluate and an
explicit optimize callback. PortfolioCalculation exposes only completed bounded
retainedWitness, best across children using existing coverage/value comparator.
Arbitrary essential/value first solutions, UNKNOWN and relaxed bounds do not
publish. Query remains unfinished and continues refinement. Only local DOMESTIC
baseline without exports opts in: same advice.project -> existing URGENT prefix,
normal generation/stock/adoption/coverage guard and ordered-stage dedup remain.
Own-trip/foreign/export/counterfactual solves receive no publication authority.
No new pool, store, workflow or owner. Pending reason DOMESTIC_EVENT_REFINEMENT.

Existing real-solver timeout test now proves callback delivery BEFORE completion,
retained physical service and non-regression; UNKNOWN negative proves no checkpoint.
Connected117core+22native checks pass, package/isolated runtime pass. Source071115aaf
clean; compatible same375world deployment VERIFIED (47963 terminal0), with native
admission below. Next: trace ready grain through supply/heat/work/output/meals.
Individual/repair completion coverage and remaining families still require closure;
no inference from large RESTOCK tool materials to actual operation batch size
(executableBatches already caps nonfungible starts at1).


071 native acceptance: process e68e3ae9-71b8-4c82-b6a9-a3204fe54dfc,
330recovered/0failed/bodyConflicts0. At ordinary20 ticks127913/127919/127927,
homes1/6/10 accepted URGENT + DOMESTIC_EVENT_REFINEMENT and economic/stock plan
sequences match946/907/659 with5/2/2steps. Thus the actual early handoff reaches
stock admission; not merely a callback/type test. Evidence
build/economy-causality-migration/m4-domestic-checkpoint-native/model-{1,6,10}.json.
No whole latency or regional food claim; no observer/trace remains active.


### Recurring field throughput and native source wake — 2026-12-13

Same071 world/process, autonomous COLD100 interval139155..163261 (24106ticks,
316.36s, restored20), no gifts/assignments/loading/HOT:569new wheat,549wheat
input,183bread output,170bread MEAL,zero sales,hungry304->314. Exact admin
interval has no gaps/errors/group cap. Thus most new grain was processed during
this day; inadequate field throughput is now an independent discriminator,
not proof that baking is the sole bottleneck. All-crop field cells9027,
growing2372->3172,mature428->861,bare6227->4994. Night endpoint jobs52->53 are
not daytime staffing. Home6 sampled daytime jobs16 and usable hoes18..19.

Evidence m4-ready-grain-analysis/region-day/{interval,finding,field-phase-budget,
completed-labour-source-wait,receiving-wait-timeline}. Trace35825b9b has start/end,
no sequence holes/JFR loss, but producerErrors3/statesTruncated,completeCapturefalse.
Field phases are owner phaseSince durations, not route CPU; sample native ticks
can precede published phaseSince. Home6 work-window phase total178802person-ticks:
WORK27.5%,TO_CELL26.8%,SELECT_CELL10.9%,ACK10.6%,EFFECT7.6%,SELECT_STORE6.6%.

Concrete missing wake: field-work:settlement-6-56 labour complete147633;
native source PENDING147633/147636, review NO_CHANGE147636, next service149925
AVAILABLE/effectPrepared. Home.boundary omitted paused completed labour, lease
had no readiness callback, job unchanged when source became usable. This does
NOT prove the chunk was FULL for that entire interval. Native ChunkEvent.Load
explicitly may precedeFULL; getChunkFuture blocks on main. ModLens wrapper's
keyFile points at removed pm-f06r3 checkout; actual cached NeoForge21.1.248 and
NeoForm sources inspected instead, no dependency change.

7b61f95a1 adds ephemeral host-owned NativeSourceReadiness: deduplicated pending
columns only, bounded fair native-turn checks of getChunkNow, whole-footprint
one-shot wake, cancel with lease retirement/host close. No source authority,
loading or alternate owner state. All4lease consumers connected; field/cargo/
meal callbacks address actual actor/execution. Home.sync also notices exact
work-column/cell custody changes without requiring a job transition.
12focused checks PASS, packaged/isolated runtime PASS; same375pair joint restart
VERIFIED, process aa20f008-c551-4516-9817-e9af1652d2a6,330recovered/0failed,
bodyConflicts0. Adviser found no substantive issue; native bounded work-window probe below; no food balance/ordinary latency claim from this cut.

Receiving wait6-42 remains open:147490..152894,2wheat,202eligible local stores.
Only FIRST sample has zero route dependency; subsequent samples retain routes,
completed reads and multiple changed versions. Contacts metadata progresses8->17
with refreshPending; refreshDescriptions already preserves cursor. Do not
misdiagnose as whole-period zero-route/no-metadata or invent metadata reset.
Need exact preparation/delivery/invalidation attribution before next repair.
Individual/repair selected-completion coverage and remaining goal families still
open; adviser mapped a coherent full cut in ledger handoff, not implemented.


Native7b61 smoke:190124..198008,7884ticks/113.5s,COLD100,restored20;
724wheat extraction,64bread output,48breadMEAL,zero sales,hungry286->290.
No gaps/admin error/group cap. Trace d9fa9e4c-c023-41f3-acc5-9877a0a9bd3e:
21942events,start/end,no holes/JFR loss/states truncation,producerErrors1,
completeCapturefalse,duplicate/conflictingEffects0.122field OWNER_APPLIED
(65harvest/55plant/2till),35transfer closures. No field-source-executor event:
source remained COLD, so targeted missing-native-wake reproduction NOT proved;
source/component correctness and ordinary chain smoke only. No extra game run
just for reassurance. Observer11207 terminal0; no trace/HOT/client/loading left.
Evidence m4-native-source-wake-observation/{finding,activity.summary,
source-ready-continuations,restored-clock} (pairs empty, explicitly limited).

Mapped equipment-completion full cut still next-family work, not implemented:
capture Prepared/Running Individual+Repair before deficits; exact canonical IDs
and shared machine/calendar. Individual startcap1; running inputs bound once,
remaining work/heat. Repair token exact target/preimage + repair-target capacity1;
free usable preimage baseline implies wear delta, bound excluded preimage needs
full after-wear+unit. Keep strict new-repair eligibility. Terminal transformed
Individual before exact-owner publication uses ProductionOutputAdmission receipt;
Repair uses accepted operation+Prepared.after before Applied,zero new manufacture.
Dedup exact afterstate and preserve OUTPUT occupancy until real handoff. Physical
coverage only selected/current completions; remove nonfungible currentCompletion
bypass and unconditional maintenance retainOrder. Existing owner executors remain.
Large RESTOCK rows are not proof of multi-tool loss (start already capped1).


### Receiving result delivery and recurring food observation — 630/b63

630 fixes analyzer pairing of actual assigned-action portions by thread and
READY-before-SLICE_END;15 Python checks PASS. Native90s raw JFR has633651events,
full graph report FAILED150000node capacity; exact-ID streaming analysis used,
no silent larger quota.752cargo preparations/132operations. Field6-81's23preps
used33.515msCPU vs2045.054ms summed ready-observed; whole2.149s is not proven
blocked work. Field6-100 correlated SELECT_STORE220143 -> FOUND220175 ->
TO_STORE220184 -> DEPOSIT220336 -> TRANSFER220546. Old6-42 wait remains partly
unattributed. Trace85ba tail-only,not full lifecycle. Files m4-receiving-aligned-*.

b63 connects forestry DRAIN retained cargo-receiver readiness to existing current
work lane,using current grant/manifest and exact receiver memo. Neutral readiness
predicate observes without consuming wake; discovery remains ordinary lane.
30 connected checks/package PASS; compatible same375pair deployment verified,
processd2a8c3ea. No general claim that every receiving delay was fixed.

Autonomousb63 COLD100237514..285627,48113ticks/554.23s,restored20;no gifts,
forced assignments,loading or HOT. Exact admin interval no holes/errors/group cap:
1913wheat extraction,1626wheat input,542bread output,554bread MEAL,12hoes output,
zero sales,hungry233->304. Food/tool processes recur but regional balance fails.
Trace18075492 exports100000/136830events,tail-only,producerErrors4,statesTruncated,
completeCapturefalse. Do not infer complete operation latency. Owner publication
endpoints differ slightly. m4-recurring-food-contour retains exact findings.

Current equipment-completion implementation is WIP,not installed/accepted yet.
Production future coverage must follow selected exact completion; terminal owner
handoffs use actual receipt/after-image without manufacture again or durable wear
restoration. Keep real productive capacity separate from pending acquisition.


### Selected equipment continuation and first admitted-plan graph — 66e/c5

66e98e835 removes unconditional future Individual/Repair coverage. Existing
prepared/running work now competes in the same programme,with canonical completion
references,remaining labour/heat,bound inputs once,one-item tool binding and shared
machine predecessors. Exact repair consumes shared repair-target capacity1; free
usable baseline gets delta,bound excluded preimage gets full after-wear/unit.
Terminal birth/repair uses actual retained receipt/after-image without manufacturing
again. Current exact-owner afterstate wins,including out-of-order publications.
Removed unconditional repair retention and nonfungible physical fallback exemption;
preserved stock-before-station publication. Adviser found continuation service key
hid new repair at another feasible station; separated provider kinds with shared
target cap,positive two-station regression passes.162 connected checks PASS,
package/isolated runtime PASS. m4-equipment-completion-final.log.

Graph feature accepted and added to migration M3:structure validation,accepted-plan
graph,live wait/wake overlay,evidenced contradictions,bounded explanation traces.
First source integration joins stock-admitted plan/steps with recipe/resources and
actual station preparation/operation/transformed output in existing economy graph.
Independent/missing publications remain unknown; no history inferred. Diagnostic
model now exposes stage and selected completion references. This is NOT full
wait/wake graph or first-blocker analysis yet; no alternate workflow/store added.

66e was installed and recovered normally,but first native export failed at home4:
defaultGson reflected into Optional for nonempty completion list. Original partial
capture/error retained m4-equipment-completion-native/failure.json. c5fee0c75 fixes
this with existing Optional-aware diagnostic serializer,3existing focused checks
and package PASS. Compatible same375pair restarted and verified;330recovered/0failed,
bodyConflicts0,process139313de. No gifts,forced jobs,reset or acceleration.

c5native ordinary20TPS:m4-completion-json-native/finding.json records all12 model
and graph exports,all publications ready,all edges connected. Nonempty completion
references at homes3/4/6/11. Explicit same-order witness home4model311009/graph311011:
EXECUTION repair_stone_hoe,outputlot:station-station-structure-4-forge-35,sequence587,
nextBatches1 matches stock admission and published station order. Evidence
selected-repair-handoff.json. Proves selected/admitted/published continuation,
not finished repair/tool use,full causal graph,sustained food balance or latency.


### Source quota causality and actual renewal — 9e3e5ea5c

Nativec5current cut m4-causal-waits-current:Northwatch~3640918SELECT_CELL,
512mature/342usablewear;admitted349393cropquota21fullyproduced. Latertrade366619
has accepted newrequesta3120...quantity117/remaining49/outputSinceCapture68 from
baseline1030:47additional outputs afterformer1051. Thus renewal occurs; an old
quota denial is not the cause of later waits. Source/adviser found no demonstrated
missing renewal trigger across unbacked work,source support and exhausted recipe
paths. Do not add a quota bypass or another renewal trigger from this evidence.

9e3 introduces read-only SourceProductionView shared by model and graph for all3
source families. Exact stock-admitted requests join actual remaining/output units,
producer revision and active economic preparations. Exhausted quota with uncovered
consumer need distinguishes economic decision from stock admission; newer quota
removes the old cause. Unknown producer/stale economic images stayUNKNOWN; wait
age not invented; PORTFOLIO has no domestic publication edge. Import-adjusted crop
need uses the same OwnedCropDemand.read and stock-admitted supply (review caught
false extra local grain need from raw food.wheatMissing). No new mutable store,
workflow or gameplay policy. No-request-at-all selection gap still not a renewal
node:full graph/first-blocker coverage remains incomplete.

16 focused graph/diagnostic/observatory checks PASS,including six-state snapshot
progression and real JSON writer;package/isolated runtime PASS. Source9e3 clean,
compatible same375pair deployed/verified,process4e1a7ca5;330recovered/0failed/
bodyConflicts0. Native m4-source-causality-native:all12exports,all pubsready/edges
closed,all3sourcefamilies. At400042..400085all observedquotasSELECTED:exhausted
wait branch NOT reproduced natively. No resources/jobs/loading/HOT/acceleration.

One ordinary30s c5 JFR m4-source-quota-delay raw25MiB,264658events/no loss,
CPU339.79s,46NEW forecast tasks;initial queue6-13.5s in some paired observations.
Native samples include CP-SAT. Lifecycle totals omit old tasks created while
tracingOFF (Task.OFF/id0) and unfinished pairs;matched2.7sCPU is NOT whole forecast
CPU. Retain forecast-analysis.json limitations. Next fix stable lightweight
identity for retained Task/TracedFuture,including compact operation scope and late
assigned key; gate events/CPU whileOFF,no new registry. Mid-recording-boundary
RUNNING remains censored;never infer pre-capture history. No performance fix
claimed yet from the source graph or this partial attribution.


### Retained preparation traces, paid repair and graph joins — 196ab9f9c

7d497fce6 retains lightweight Task/TracedFuture metadata for admitted owner,
assigned and forecast preparations even with JFR disabled. Operation context and
assigned key survive a later recording; events and CPU reads remain gated. No
registry, solver/model retention or business scheduling change. Existing native
route late-enable semantics remain. Eight focused JFR/calculation checks and
16 analyzer checks PASS. Late-recorded creation history remains censored.

Before delivery, ordinary9e3runtime stopped15:30:50local with invalid supplied
production capacity in OwnedProductionDemand.repairContinuations:remaining0 and
labour0 but nonempty labourCapacity.4346076b2 aligns repair with normal running
completion:both labour and assignment capacity disappear when labour is fully
paid. Materials, heat, exact target and machine commitment remain. Existing real
planner regression expanded manufacture/repair x half/fully worked;88demand+
3finite-service checks PASS. A mistaken broad assertion edit first caused a test
compile failure; corrected before verification, not a gameplay failure.

The stop lacked a clean owner receipt. Existing checkpoint hook restored the
prior paired world/DB point (same incarnation, runtime tick2917 after recovery),
then native clean stop certified compatible deployment. This IS a world rollback,
not preservation of the earlier~400k state. No resources/jobs created.434installed,
then196ab9f9c clean save/restart retains the recovered state. Final installed
SHA2561426d51ab96555d91460d78baf645c82a974562709979484f2e7eb8d54dd3e41,
process95f636c7-51c9-413b-b1b8-986015635e0b,all330recovered/0failed/bodyConflicts0.
Receipts m4-retained-trace-deployment.json,m4-preparation-graph-deployment.json.

196ab9f9c connects published preparation descriptions to JFR task identity plus
JVM pid/start-time scope; all Point events carry the same scope. The actual owner
consumption of completed PORTFOLIO/DOMESTIC/LOCAL_RENEWAL now marks OBSERVED,
separate from admission or execution. Existing graph copies real immutable facts,
no extra store/authority. Native m4-preparation-graph-native:all12graphs,36active
preparation references,allpublicationsready,allendpointsclosed. Tick~13507. This
proves actual identity publication, not each future's complete latency or food
balance. Existing graph/calculation/trace checks15PASS,packagingPASS. Exporter now
preserves already-emitted io.farfrontier.palemirror.ProductionPlanSolve events;
old filter silently omitted them. Tested by re-export of the SAME raw recording.

One30s434ordinary capture m4-retained-preparation-profile,actualwall33.99s,
JVM229.4CPU-s,213684normalizedevents before solve inclusion,noDataLoss.31/43
forecast tasks had no in-windowcreation; now visible.561matchedportions58.458wall/
58.240CPU-s;initialqueuep959.359s,resumptionp955.639/max10.584s. Assigned195tasks
queuep951.075ms;owner2676tasksqueuep95.714ms. No fullclockcausalclosure; open and
pre-recording intervals censored. Solver nativehelperCPU not charged to caller;
sample counts aren't CPU-seconds. Restored state prohibits a before/after economy
or CPU optimization claim against the earlier400kprofile.

Re-export includes563existing solveevents;561contained within matched same-thread
portions,2boundaryunmatched.55.209wall-s inside solve calls,3.249outside. Call
includes protobuf/JNI and native search, NOT pure native search alone. Some joint
calls~2.1s;source.2/.8/2budget escalation. Essential/material relaxed-bound phases
50/47calls=6.509wall-s(allcalls,notdemonstratedsaving);release-refinement107calls
7.743s,notallonecaller. analysis.json and solver-analysis.json retain details.
46MiB derived jfr-print JSON deleted after lossless normalization;raw kept.

Adviser read-only found no substantial errors in7d/434. Next source-supported
cut: PortfolioCalculation children redo phase-3essential and phase-1material
bounds despite same frozen physical problem and inherited monetary upper.
Pass invocation-local bound outcomes (finite,unknown,infeasible) to expansions,
keeping alternatives isolated; stronger incumbent may shrink feasible region,
oldupper remains conservative. No globalcache,blindtimeoutshortening or extra
pool. Need inspect current tests/factories before implementation. Another possible
cut: publish actual immutable completed monetary witness before optional date
refinement through EXISTING permitted domestic handoff; not arbitrary first
FEASIBLE. Exact proposal/evidence from adviser; neither implemented yet. Full
regional deficit cause and M3-M6 remain open.


### Bounded reuse, crop identity and actual local continuation — fd07bd242

49b79118c retains relaxation outcomes only within unchanged full Query; essential
bounds also require the same money ceiling. Stronger incumbents trigger a new
assessment. Initial unconditional inheritance passed116 behavior checks but slowed
real borrowed-axe/wood-species callers to12-13s; rejected,never deployed. Scoped
version:28portfolio+6actual caller checks PASS (caller sum1.304s,portfolio1.323s).
This is component evidence,not globalCPU or regional throughput improvement.

467f4ee57 removes duplicate historical crop commitment projection. Generic accepted
SourceProductionRequest owns one identity,linked to actual field source. Seven
graph checks and native home1 export verified unique identity and closed endpoints.

Autonomous49 COLD10034057..82080:48023ticks/556.9s,694wheat EXTRACTION,372wheat
INPUT,124bread OUTPUT,120bread MEAL,49hoes,zerosales,hungry330->326. No gifts,
forcedjobs,loading or reset. Exact admin interval covered without gaps/errors/cap;
restored20TPS. Evidence m4-bound-recurring-food-contour. First-growing transient
following earlier recovery rollback,not steady balance or matched optimization.
WORKpaused60001 at69k was FREE calendar; nextday73k harvest resumed. Do not infer
COLD deadlock from aggregate first-source flag. At82k home1 bakery62 had actual
grants2oaklogs+grain; future exhausted forestry quota cannot explain that funded
operation. Current115k observation shows later work:home1 bread3 transformed and
waiting output pickup,home9 two active attended baking operations,home11 wheat2
unassigned/no bread. No same-subject timing inferred across those orders.

Source-proved lost continuation: calculateLocalRenewal used observerless
Continuation while normal DOMESTIC used DomesticPrefix; adoption required done.
fd07bd242 shares the existing observer, labels LOCAL_RENEWAL for the completed
bounded common witness, accepts that prefix and promotes SAMEfuture/cursor into
primary refinement after successful Plan receipt. Sharedgeneration advances;
rejected prefixes retain old authority; cancelled old replies cannot regain it.
Normal URGENT incumbent fence stays. No new workflow/state store or CP solve in
adoption. Three actual local/URGENT/SUPPLY checks,JFR5,analyzer17,packaging PASS.

Full CropDemand41checks had5 failures reproduced with pre49CP plus same market.
One stale DOMESTIC_OPTIMIZATION marker assertion removed; real prefix-before-final
and bread-order assertions retained. FOUR remain OPEN for M5:lateFoodDelivery
purchaseCapacityAt; sellingCoal firstphysicalstep; finiteFuelImport organizer
approval changed; jointTrip UNKNOWN versus expectedINFEASIBLE. Baseline attribution
is not acceptance and does not retire those contracts.

Native m4-local-prefix-native pins home11task32368 (traceProcess
3902644/1797162205842):LOCALgen2/visits2 -> primaryDOMESTICgen3/visits13,readyfalse;
stock/economyplan971aligned,LOCAL_RENEWAL and actual admitted repair/bread steps.
Closed scoped120s JFR m4-local-prefix-profile has2754EconomicPreparationPoint+
847existing solve events,noDataLoss. Same task PREFIX_OBSERVED15.409s,12matched
calculation slices,laterCANCELLED55.758s. Refinement resumed after prefix;
pre-recording creation and no fullclockcoverage forbid total latency/food claims.
Stableidjoins and actual consumption are verified,not finalfuture or stable meals.

Installed fd07bd24212461af68fbafd284b5fcd60f206870,
tree d5d0503934c5a2708e42736129b98d1b9dd6aed4,
SHA25603057cb936bc24921ace1edfdf33756e59452a4999e912891a09b68d55b8da10,
process5c7daa62-b6d5-4e04-8545-cfaa6a2bcb87,same375pair,330recovered/0failed.
No further world rollback. Indexfd07current,78440nodes/863652edges.

Next map boundary: graph currently hides actual delivery requests/jobs in lists.
Derive explicit request and execution nodes from the existing publications, preserve
exact requester+request/economic-use identity and typed ports. Do not infer delivery
success from CLEARING,missing need,age or mixed publications. Then use those joins
to follow funded inputs and completed outputs before another long balance run.


### Explicit delivery joins — 191f2d044

Read-only derived graph now exposes CargoDeliveryNeed and retained LogisticsJob
as stable nodes. Edges separate SAME_REQUEST_IDENTITY, current manifest coverage,
CURRENT_PORT_ALLOCATION, and RETAINED_ECONOMIC_PURPOSE. remainingAfter/purpose/
retainsDelivery are the existing admission/accounting policies,not new economic
selection. Typed ports distinguish pickup from receiving. Current assignment is
an independently published fact,not proof that the request was created for it.
No timing.basis parsing: existing replenishment basis includes output/port/item/
present quantity, and request sequence0 can outlive several machine batches.

Meaningful six-stage regression covers partial coverage, same-ID obsolete step,
pre-pickup abandonment/cleanup, missing need with retained cargo, missing logistics
publication, and coverage by an older/different request ID. Cleanup credits no
supply; observations are not receipts; inspection cannot mutate inputs. Existing
writer exports tested with real nodes/edges. Eight graph checks + packaged/isolated
runtime PASS. Initial fixture used container-ID helper for actor custody and
failed compilation; fixed with explicit carrying account before passing checks.

Native m4-delivery-graph-native exports homes1/9/11 at127400..127413:all captured
publicationsready,closed endpoints. Home9 two current requests/three executions;
home11one/five. Actual home9 grain request's current port assignment1391 differs
from retained courier9-8/job30/gen28 economic purpose1356,still retained as RESTOCK;
both relations are represented without declaring a broken handoff. Same pinned
execution observed TO_DESTINATION127411 -> CLEARING128245,target unchanged.
Afterstation INPUT12wheat,completed1bread,not proof that this courier caused that
bread. CLEARING has an empty/consumed carrying-account path too,so no PLACE receipt
inferred. Observation ordinary20TPS,no gifts/forcedjobs/HOT/loading/acceleration.

Installed191f2d044d33368d4c23f5f554f01a9af86aa498,
tree b525a316f56f24df969233c227120096812e7f53,
SHA256686d258982b5ac86bccd369c7965b1b60e1f3643ac96b35c923c6d2490558dda,
process3249266c-d364-48c8-90be-10ee77ef68e1,same375pair,native save/compatible
restart,330recovered/0failed/bodyConflicts0. No world rollback/resources created.
Receipt m4-delivery-graph-deployment.json. This completes this identity cut,
not full M3 structural/first-blocker/change-history/admin coverage or M4 balance.
