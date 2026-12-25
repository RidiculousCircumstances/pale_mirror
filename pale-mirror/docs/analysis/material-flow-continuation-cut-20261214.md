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

SourceProductionView currently computes SELECTED from admitted quota + source
progress alone for timber/mining; that is diagnostic status, not complete
positive tool/worker backing. Reuse/extract its useful owner/adoption/progress
facts, but do not promote SELECTED blindly into execution support. Existing
CultivationToolSupport.deficit and MiningToolSupport.impaired cover actual
quoted wear/held work; timber canExecute checks exact tool/skill but rate-only
supportChange is weaker. Unknown exact-owner publications must stay unknown.

### Producer assessment decision (adviser + source, 01:40 UTC)

Do NOT add another persisted source-admission state or duplicate source tool/ACK
logic in economy. Minimal systemic path is a keyed assessment from existing
source preparation/review, associated with exact Use/explicit continuations and
its captured attempt. ACTIVE uses canonical linked jobs; PREPARING uses actual
calculation/native waits; AWAITING includes an actual condition/review date;
REVIEW_REQUIRED/UNSUPPORTED only after corresponding search is exhausted;
UNKNOWN before assessment or after invalidation. A rejected single candidate
is not rejection of the source request; crop growth is biological waiting.

Keep bounded assessment with existing Home/preparation slot. Restart discards
it to UNKNOWN; canonical jobs and stock receipts already retain consequences.
Reuse actual OwnerCalculationDependency/OwnerNavigationDependency/work-result
references, NOT invented OwnerOperationId for a quota Use. Source revision alone
cannot wake a preparation completion with no canonical mutation. Same assessment
must also govern source preparation/continuation, not be a new diagnostic truth.
ACTIVE/PREPARING means accepted continuation, not a guarantee of the full quota.

Implementation entry points: ForestryWork.Home (~373), preparation/plan adopt
(~705–790); MiningWork.Home (~146), plan adopt (~240–295). Their current
planning futures are actual FrontierV3CalculationFuture identities; native
waits use PedestrianPreparationWaitIndex.Key and existing OwnerNavigationDependency.
These are work controllers, not OwnedForestry/OwnedMining source-discovery
controllers. Fields use OwnedFieldWork + FieldSelectionAttempt/FieldSelections;
FieldSelectionAttempt already exposes actual per-actor calculation part/wait.
SourceProductionView.SELECTED currently lacks full producer acceptance; derive
its new readiness from the same execution-owned assessment once connected.

Work-controller WIP now uses FrontierV3PreparationContinuation in forest/mine
admission itself: the same actual future/input registration controls yielding,
resumption and retirement. prepareAssignedSlices with existing stable Home key
gives the real command identity; bare prepareOwnerSlices had no command, which
cannot satisfy OwnerNavigationDependency's exact calculation/key contract.
No new queue or persistent admission owner.99000 compiles/tests this WIP.

**3d2f0e6ce checkpoint**,99000 PASS/collected: PreparationContinuation3 and
ForestryOwnerContinuation2 pass,1preexisting skipped, both modules compile.
Includes875 projection refactor and shared-only unused-source capture. No
full-suite, source-admission-in-world or sustainability claim; not deployed.
Next connect source keyed assessments and residual programme interpreter.

Existing bridge pattern confirmed: CultivationHandle already has
workerPreparation/cellSelections Supplier views, registered by OwnedFieldWork
(~441); AdmissionObservation/FieldSelectionAttempt expose the actual wait.
LogisticsHandle/ActivityHandle/EconomyHandle use analogous preparation Suppliers.
Reuse that publication pattern for keyed source assessments; no new global
registry. Snapshot immutable assessment data for economic calculations; graph
reads the same data. Keep request quantity/context as well as Use (Use identity
does not encode the refined finite quantity).

Important named-key detail fixed by3d2f: ResidentCalculations.prepareOwnerSlices
uses null assignedOperation, so calculation.command is empty. prepareAssignedSlices
already supplies the actual stable command and uses the existing shared action
queue. OwnerNavigationDependency requires that exact command match its wait key.

Adjacent execution boundary confirmed: Manufacturing.Input.projectExecution
(~1429) limits forest/mining source allowances with current progress.available
/availableBatches before reconciliation. Mining.needsRenewal instead includes
awaitingAdmission. Thus a legitimately selected development may be erased from
execution projection while still awaiting its real source admission. The fixed
interpreter must retain the selected dependency, separate present physical
availability from pending producer support, and preserve ordinary work admission.
For mineral development the producer assessment may need the REAL source
admission task in OwnedMining (acceptedOpportunity/project), not only MiningWork
admission; don't report work's no-declared-face result as refusal of a still
preparing project. This is a connected missing boundary, not another source-
validation algorithm to duplicate in economy.

## Actual source pursuit WIP (02:16 UTC)

Use conditional producer pursuit, not another economic proof of future wear.
The adviser explicitly unblocked this: real productive canonical job or current
preparation is enough for AWAITING_SELECTED_PREDECESSOR. Missing/failed/retired
pursuit remains UNKNOWN; explicit support loss still reviews; material/receipt
quantity accounting stays independent and single-use. Don't solve every calendar
/discovery/exhaustive negative search before connecting the first cut.

New SourceProductionPursuit is immutable, selected Use+quantity plus execution/
actualUse OR actual calculation/native/part wait, phase/resultKey. It references
no whole source witness in equality/hash. Existing source handle Suppliers
produce it from real forest/mine work preparation and productive jobs, and from
field worker preparation/actual cohort parts. Field attempt captures its source
requests and uses existing per-actor revision/current-job guards. Quota alone,
discovery, DRAIN/tool-return/finished work are not positive pursuit.

The same snapshots reach Manufacturing.Input→execution Input, Allocation
Basis.sameExecution/sameRenewalInputs (not semantic forecast invalidation), and
economy graph. Future phase change therefore affects continuation without
requiring a canonical source revision.71750 preliminary compile PASS; latest
projected-use-key16399 running. **needsLocalRenewal/support consumer still old**,
next implement this narrowly with the fixed selected edges and actual quantities.
No runtime/deployment claim.

## Connected consumer checkpoint4cee397e0

Source pursuit publication is now consumed by ProductionMaterialContinuation, not just drawn. It evaluates residual chosen edges using current free/local pools and positive exact producer pursuits. Bounded selected edge matching reuses SharedCapacityAllocation/JGraphT, with its previous fast path when no edge limit binds. Output expectation neither changes stock nor grants physical admission. Execution retains raw unready quantities and separately reports conditional support; allocation renewal and existing diagnostic facts consume that assessment.

Review corrected two residual errors: partially fulfilled work cannot reuse the old transfer-list prefix, and partial completion cannot inherit the full old leftover heat. Current running work uses physicalCompletions, actual bound inputs and remaining burn requirement. Current heat is charged once and creates a review tick; an expired assessment cannot leave a cached empty deficit. No identity from a quota is synthesized. Source retirement/failure/generation mismatch and missing physical seed/input keep the renewal path.

91278 targeted final checks PASS:3frontier/2NeoForge, including real CP selected timber→bread, pending calculation vs no physical fuel grant, cancellation/stale source, missing wheat, partial receipts/heat and contested shared edge capacity. Clock-only fixture adapted to retain the new existing programme/source fields; no production equality weakened. Packaging92008 ongoing; source not yet deployed. Next native discriminator starts a fresh joint world/database for schemas376/8/35/14/13/6/7 and observes source waiting→stock receipt→bake, without gifts or manual jobs. Recurrence/balance/trade remain open; a passing helper is not completion.

## Native discriminator and handoff checkpoint37e988bdc

4cee was deployed in fresh geographic world35410c7d-6a8e-4be4-a5c8-8021113b9490 /pm_main_material_continuation_20261214, all330 recovered.58004 observed COLD100 for62s/4674ticks, restored20. Native selected branch was wood/iron→tools/weapons; same invocationd73360b1-8fe1-41b3-a6c3-9a656ab5f376/gen7 retained actual productive source continuations. Two log effects applied. It then correctly exposed the next missing projection: actual actor TO_STORE cargo isn't warehouse input; a selected unpaid mining cut survives DRAIN/deposit but wasn't published. Nine dirt outputs were preparatory, not target iron. See e2-material-native/analysis.json and correlated graphs/trace. This is not bread/balance acceptance.

37e988bdc adds actual retained material PLACE instructions to immutable execution input, wake basis and graph across cultivation/forestry/mining/logistics. Current unclaimed held manifest supplies conditional support only, exact account once, no historic receipt-as-stock. Multi-stop couriers expose only actually held parts. Current source owner resume predicates are shared with productive-pursuit publication for retained unpaid mining/tree work during unloading; no quota-only exemption. Diagnostics distinguish unready versus unsupported remainder.90659/33376 connected checks PASS;29592 expanded source→bread→cargo+16graph cases PASS;67104 packaging PASS. Compatible deployment in progress on same world/database; native actual placement/station output is next discriminator. No long unchanged acceptance run.

## Native crop review boundary (03:31 UTC)

37e deployed verified, same world/DB.92136 discriminator36383→40407 (67.42s,COLD100,20restored) observed11real transfers,3station starts,1iron_ingot/4oak_planks. Bread not yet produced. In settlement12,102quoted-scope growing plants were real biological wait; old quote rev3/193 preserved by rev4/257 extension, yet supportChange reported FIELD_LAYOUT_CHANGED. Extra serviceable crew was likewise labelled loss before its first bound harvest. Neither is destructive support loss. Adviser confirmed use existing prefix proof and actual OwnerReviewDependency service boundary; no durable workflow needed.

Current cut projects real crop growth clock / retained Grow reply / nextWORK boundary through same SourceProductionPursuit snapshot as execution. Only actual growing/mature plants inside quoted prefix qualify, not bare/new cells or quota alone. nextGrowthReviewTick is shared with real scheduling; Grow adoption reloads current state before deciding another command. Neutral version/review keys and material assessment expiry carry this condition to consumers/graph. Checks35396 running. Native recurrence and balance still unproved.

## Recovery incumbent boundary (03:52 UTC)

4f9 deployed/verified on same world/DB. Crop/static checks green, package97063/deploy58888 PASS. Native48550 stopped after68039→80182/182.77s,COLD100target/20restored, trace d002e96b-fc61-45f8-a51d-dbf389d43feb. No grain/bread;9MATURE/297GROWING and100NO_ACCEPTED_SOURCE in field-rules. Native crop-wait acceptance not exercised because first new stock plan dropped wheat quota. Before restart plan285 had wheat195; initial288 no sources, then297 tool-only urgent prefix/logs9/iron1. Full domestic preparation249 still essential-service/events:2 after19visits; no mandatory physical prerequisite to first wheat established.

Read-only reviewer located exact boundary: Home.choice and programme allowance transient; adoptCompleted's URGENT incumbent fence sees only Choice, not matching canonical economy/stock admitted remainder. First tool prefix thus mistaken for bootstrap; choose copies its source requests and wheat disappears without producer refusal. The slow full calculation prolongs this erasure but does not justify it. Do not merge quotas or revive spent transient allowance. Preserve actual canonical work/wait until ordinary comparison or explicit structural invalidation/exhaustion. Current WIP guard and focused3345 checks pass; reviewer checking recovery queue-before-pursuit gap before delivery. Native food/balance still unproved.

## Canonical preservation cut a7cd7d6ee and native progression

The recovery fence is preservation, not material readiness. Missing producer/pursuit/equipment publication is UNKNOWN, not remaining0 or proven tool loss. Actual domain source counters, matching admitted stock/economy plan and unfulfilled canonical material events preserve chosen work against URGENT wholesale replacement; issued station work also survives. Confirmed structural loss/exhaustion permits replacement; source rate drift still schedules forecast without erasure. Old quotas are not unioned with partial new ones and no transient spent allowance is replayed. SAME invocation refinement and ordinary SUPPLY/COMPLETE comparison keep their existing paths. Guard covers source-complete/cargo-pending/transform-not-started boundary, not just active source counter.57828 connected checks PASS;31412 package/10704 deployment PASS, same world/DB/namespace.

Native73346 trace42ffddd5-4abf-4fe7-a869-65db901a5487,99684→102895/56.02s,COLD100target/20restored, retained wheat Use0432fca4-373e-360c-a1f2-702f419c5577 in every sample during new calculation. Canonical wheat53→76 (+23),13PLACE/APPLIED,1fuel/APPLIED, real STATION_RECIPE/APPLIED3bread/9wheat at102171,1meal/homeBread1. Native DEFERRED-URGENT event was not observed before successful grain/bread stop, so do not claim this probe specifically exercised the overwrite fence; focused regression covers it. This is meaningful source→delivery→bake→meal progression after recovery, not recurrence/regional balance/trade. Evidence e2-canonical-incumbent-native/.

## Pending mineral source admission — mapped next cut

Actual regional check after a7cd: selected WAITING_PROJECT_ADMISSION in homes1/3(raw iron) and12(coal2), availableBatches0 but remaining>0. Existing immutable-input projection calls MiningProductionRequests.constrain, which clips to available rather than finite remaining; its needsRenewal explicitly includes awaitingAdmission. Timber/field constraints already use remaining. Physical cut selection stays responsible for actual availability.

OwnedMining owns Task→Preparation/acceptedOpportunity→pure route-aware selection→PersistentExtraction.Offer→canonical Pending→PersistentLandUse.Admit→LandAnswered→declared source→OwnedMiningWork. Only the last work preparation is currently published as SourceProductionPursuit. Source Task still uses raw prepareOwnerSlices/waiting/native callback, not shared named continuation. A selected opportunity's exact current Task is positive conditional pursuit, not source stock/admission.

Offer has expectedDeclarations+exact Pending payload and reply, but no OwnerOperationId. Add one neutral process-local reply dependency tied to the REAL calculation attempt and actual Pekko temporary reply address/phase; no counter or registry. Reuse FrontierV3PreparationContinuation for arm-before-callback, ready/failure/cancellation/retirement and assigned native waits. Never label finished pure calculation as pending owner reply. A false Receipt may keep revision unchanged, so publication alone cannot wait for Offer. After timeout retain uncertainty and use existing PersistentExtraction.Read to reconcile exact Pending or exact resulting site; do not blindly re-offer or equate a newer revision with acceptance.

Canonical Pending lacks opening identity after append merges geometry. Reviewer recommends one optional acceptedOpportunity.processId marker in the SAME Pending/Offered/codec, not reconstructing the opening, storing the whole opportunity or adding special recovery UNKNOWN paths. Unselected source selection still has no marker. Pending marker + selected source Use yields exact land-admission publication wait; LandAnswered keeps existing rights/owner lifecycle. Resulting site reconciliation compares exact submitted site/operation/areas. Change requires extraction FORMAT8→9 and root schema376→377, then a fresh paired world/database (authorized disposable world; retain prior proof, no migrations). Codec, model constructors, selection, Offer and source publication are mapped before edits. Graph consumes the same reply/publication contract and marks reply-ready as review, not acceptance. Meaningful checks: precompleted/late/retired reply, unchanged-state refusal, failed ask vs accepted canonical state/Read, named pending codec recovery, no physical cut before declaration, remaining quantity not erased while admission waits. Deploy only the complete connected cut.


## Delivered mineral cut79d6030f5 and native discriminator

Shared assigned preparation and exact reply dependency now connect selected mineral source Task→Offer→canonical Pending→land admission. Pending marker is persisted in extraction9/root377. Failed Ask reconciles via existing Read, without another Offer; exact proposal/result match required. Shared registration handles precompleted/retired replies. Mining economic constraint retains finite remaining while physical selection still requires admitted cuts.24 focused checks pass, package56619 and fresh geographic paired deploy27499 verified. Receipt e2-mineral-admission-fresh/fresh-deployment.json binds79d/source tree78293269, world668d90f7/processdf3a631f; no gifts/manual jobs/imported owner state.

Native54698 was an invalid admission discriminator: initial selected home2 iron project already had available1. Its later disappearance cannot prove failed handoff; three extracted outputs were preparatory dirt. e2-mineral-admission-native/finding.json retains this limit. Corrected probe65420 pins actual pending home7, only available0, samples200ticks,70s/4000tick bound and finally20TPS; no long repetition. Native bridge acceptance remains pending this result. Regional12534–12571 snapshot:11homes have2–3field jobs; none yet first harvest, so food balance still unproved.


Native65420 then pinned home7 opening c4385f39 WAITING_PROJECT_ADMISSION/available0 at12900. Source plan replaced by13545, probe ended8.4s; a later snapshot of the same exact opening is SELECTED/available1. e2-mineral-admission-pending/analysis.json records this progression and its limit: not a full reply/land timeline; source-plan replacement is not itself a rejected operation. Next use existing bounded food observer on home7 to follow its real CROP_GROWTH review→grain→bread, without gifts or assignments.


## Corrected food experiment boundary

6840 first-cycle probe15634→25309/123.67s ended before initial forecast release51056 (captured14737+36319). Actual field-rules25176: matureRemaining0, harvestADMITTED, sowEligible30; growth deadlines advance and quota persists. No crop defect follows. Reviewer correctly rejected this window as first-cycle validation. e2-first-cycle-native/analysis.json classifies expected biology. Observer36178 now advances the SAME world/home7 with sparse snapshots to42000, then existing bounded trace across actual maturity/harvest→grain→bread.600s/50000tick hang bound, COLD100 restored20; no gifts/manual jobs/reset. Follow actual output/continuation, not another helper-specific acceptance loop.


## Actual first crop, bread and consumption (same fresh world)

36178 advanced26861→58289/432.87s with COLD100/finally20. Source/home7 actual27wheat output, native STATION_RECIPE at54941/55251 each1bread/3wheat. Actual resident7-24 meals0→1→2 at55216/56183; later64633 homeMeals6/actorMeals2/currentSatiety596. Field65→717 and72GROWING. Regional65187–65221 harvest163, completed meals35 across5homes; nonbootstrap extra wooden/stone hoes present. Autonomous first output and subsequent service positive, not sustained regional balance/repeated biology/trade.

Observer errors matter: current graph MATERIAL_FULFILLMENT does not retain old-programme bake history, so its absence was an invalid first-bake stop criterion. Supply order sequence71 doesn't count71replacements: other station/work/resource operations share numbering; no churn defect established. Manual early stop after suspect snapshot restored20, final analysis overrides default findingWALL_BOUND reason. JFR16MiB dropped earlier chunks (no capture start),3producer errors including retained group-trade-selection oversized facts4103; exact positive events retained but no complete historical/negative claim. Use existing ACTOR fields/meal counters for cheap maturity/terminal snapshots; native trace confirms effects.

Next77712 pins home4 with actual26MATURE, three usable hoes, accepted wheat12,0jobs outsideWORK. Existing observer follows nextWORK72000 into harvest/actual meal counter;300s/24000tick bound, COLD100/finally20,32MiB trace near71000. No gifts/jobs/reset. No speculative source calendar/new DTO or optimizer changes follow from a normal off-WORK snapshot.


## Compatible remainder and full execution intention (e3c8a8cb7)

Matching canonical plan → actual source counters/material receipts → derived ProductionRemainder → weighted producer floors in existing CP → COMPATIBLE checkpoint → current proof and physical admission. Old output may feed new downstream work; it is not an extra consuming requirement. Unqualified URGENT guard stays. Full proposal owns finite allowance/Choice advice; ready projection selects this pass only. Exact repair target, original condition, recipe and station bridge planned/bound process labels. No new workflow/stock/schema.

Focused source+new-bread actual stock admission and bound repair50/100percent checks pass. Both source commits34b/e3c packaged and deployed same geographic world/DB without gifts/jobs/reset. e2-compatible-final/result.md and deployment.json bind evidence. Native244138–256179 released185bread/ate180, hungry285→273; optionalCP still unfinished,29actual LOCAL_RENEWAL admissions. Late-start trace did not observe COMPATIBLE, so that boundary is component-proven only; priorbuild also baked before deployment, no attributable controlled food-effect claim. Stable region/trade remain unproved. Missing exact completed maintenance acknowledgement remains conservative unknown/ordinary replacement, not fulfilled.
