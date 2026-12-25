# Execution proposals and independent production forecasts

Successor to R7/E1 in [the CP-SAT audit](cp-sat-regression-audit-20261203.md).
The batch/event mathematics remains described in
[the batch model](cp-sat-batch-events-20261203.md).

## Process and authority

The economic adapter captures immutable household, source, equipment, station,
stock, market and delivery publications. Two independent continuations use the
existing bounded forecast dispatcher, charged to the same settlement: current
execution at ORDINARY urgency and standalone capacity outlook at BACKGROUND.
A foreground successor does not cancel the outlook. Pekko's existing queue
selects their slices; no new worker pool or scheduler was added.

A completed PORTFOLIO produces a rebuildable `ProductionForecast`: original
as-of tick, horizon boundary, food capacity with its original assigned-use
snapshot, standalone source quantities, food/fuel outlook and unknowns. It is
not attached to an accepted execution plan. Domestic publication cannot erase
it, and a late or expired forecast cannot replace a newer one. Trade and source
exploration read this explicitly dated advisory publication. Missing/expired
information is unconfirmed capacity. None of it grants stock, crew or a sale.

Actual export work remains part of the foreground decision. Only quoted products
are tested against the same allocation left by domestic roots and explicit local
reserves. This does not wait for independent capacity studies for every item.
Physical stock and the shared worker/machine calendar still limit each extension.
Forecast output itself is never passed off as an accepted export order.

## Ready proposal admission

The adapter checks the admitted decision generation, source declarations/rights,
worker identities/capabilities, station declarations, guard policy and selected
market intent. Ordinary station phases, consumption, wear and inventory changes
are current inputs to execution projection, not whole-proposal invalidations.
Reasons and projection CPU time are exposed in `productionPreparation`.

`ProductionPlanningProgress` still classifies unchanged input, same-manifest
multi-stop PICKUP progress, and other material/delivery changes for diagnosis.
It is not a permission to spend the old inventory image.

A changed execution input is re-netted through existing `SupplyPlanner` over
only the selected recipe branch, using current consumable targets, stock,
incoming cargo, equipment coverage and current station work. The proposal retains its compiled recipes and source costs, so this does not
rebuild all-product reachability, ingredient alternatives or valuations. It does
not call CP-SAT, evaluate alternative portfolios, query navigation or recompute
dated capacity. Current resource owners alone admit the resulting physical allocation.
Expired hypothetical source/preparation/export intents still require new advice.

`Execution` separates additional work from actual station orders still retained
by the stock owner's allocation. Such an order contributes one output promise;
its missing inputs and heat use existing `SupplyPlanner.Dependency`. Its original
output ID survives the projection even when its own promise has removed it from
the additional chain or its fuel is temporarily missing. It neither creates a
second oven job nor turns an unaccepted speculative request into a commitment.
Physically backed machine operations, cargo and exact-item custody retain their
existing closing paths. Withdrawal remains a decision of the current owner; a
projection is not cancellation of an admitted order.

`SettlementProductionPlanning.choose` rebuilds nearest physical steps from these
current facts. It never sends the captured physical plan or reuses its sequence.
Only actual stock can be granted. Actionable raw needs and additional batches
are current residual needs, not the old CP result copied into a fresh envelope.
A projection schedules a new asynchronous economic review; it publishes no new
dated capacity forecast or hypothetical export-capacity proof.

Quote validity is an explicit selected-intent deadline, not a raw tick in the
invalidation basis. A ready decision cannot retain an expired speculative trip;
an already accepted mission is retained by its actual owner, not quote expiry.

## Checks and limits

Focused component checks cover independent forecast versus plan publication,
expiry and late results, same-settlement foreground progress during a yielding
background calculation, two-stop pickup progression, cancellation/PLACE and
unrelated-custody rejection. Existing production tests compare foreground and
portfolio export coverage with both insufficient and sufficient household food.

This change does not establish constant-time admission for arbitrary inventory
changes, sustainable regional food balance, HOT physical movement or long-term
heap stability. Native checks and artifact/process identity are recorded in the
continuity ledger and ignored `build/cp-sat/forecast-admission/` evidence.

## Native correction: source progress is not source identity

The first a5a1ae3e8 deployment exposed an over-strict gate added during this
repair: raw field/forest/mine snapshot identity rejected normal progress. Its
initial process-bound observations are retained separately; this candidate was
not accepted as a working economic repair. `ProductionSourceCatalog` now checks
stable declarations/layouts/rights and usable field state. Source additions are
allowed; disappearing or replaced old declarations/rights remain invalidations.
Only selected mineral opening process identities need to remain available.
Growth, cell work, depletion and surface publication are not catalogue changes.
A harvest that changes actual lots uses current execution projection.
Field permission priorities are not a capacity identity: the gate checks the
potential worker set used by that calculation instead of the full priority map.
A regression uses an actual two-cell cultivation fixture and checks work progress,
source additions, lost rights, unavailability and changed declarations.

The next native sample isolated the same mistake in equipment: a wear/loan/custody
revision was treated as a whole-decision epoch. `ProductionEquipmentCoverage` is
now the shared read-only projection used by optimization and ready admission.
A proposal retains ALL captured equipment demands, including already covered
pools. Execution projection rechecks its unfulfilled orders; wear or a move to
another hand is not itself an invalidation. Newly fulfilled coverage removes
additional orders, and changed exact maintenance targets are not reissued. Previously
covered pools still consume their units during this check, avoiding double-use
of the same sword between two posts. Actual worker capabilities must remain;
permission priorities and social/profile metadata do not define a new capacity.
Current owners still admit each concrete worker and equipment operation.


## Current-prefix checks

Focused production regression checks show that bread delivered while a proposal
was computing removes both a duplicate batch and its grain demand. Projection
completes with zero optimizer queries. A newly admitted oven order that loses
fuel retains the same output ID and actionable heat dependency while a second
oven remains unused. Existing selected-chain replacement, fulfilled equipment,
physical resource admission and forecast-expiry checks remain in the focused run.
These pure results do not establish sustainable native food output.

The43a predecessor again exhausted its8GiB heap after approximately36 minutes.
Its fresh dump is retained separately from the earlier geometry experiment.
Eclipse MAT reports8.26GB live, including1.585GB minimum retention under regional
block parts and substantial shared geometry roots in navigation/preparation.
This is an independent blocker to a long native economy measurement, not evidence
that the new current-prefix projection caused a crash; it was not installed.


The fresh heap also provides a specific strong root: `StorageShipmentEndpointPort`
→ CONTACTS → Contact → KnownPedestrianRouteKnowledge → complete surface/collision
view → RegionalBlockMap.Part. A cached local container contact therefore pinned
historical remote terrain. Contact now retains only `regionalRevision.restrictedTo`
its existing consulted footprint. `ServicePointGeometryCache` uses the same
existing local proof for completed exits/waiting results. Incomplete calculations
still own their live inputs until completion; no weak validity or hash-only
comparison was introduced. Remote edits reuse results and local obstructions
invalidate them in the existing focused checks. Seven service checks passed;
the kitchen outdoor-buffer fixture failed also with both exact pre-change classes
placed first on the test classpath (`previous-service-check.log`). It is not
reported green. Heap stability still requires a native observation.


## Current native result and weak-directory retention

On8cc789ab5 all12 homes advanced production plans. The Northwatch trace
`5daafeea-601e-4da3-a44d-67661a3925b4`,20:11:50–20:26:24UTC Dec3,
contains24407events with start/end and no gaps, loss, producer errors or duplicate
effects. Three actual bread recipe effects produced20+21+19loaves. This proves
production, not sustainable regional food/export or physical HOT execution.
Observed projection maxima were7–16ms CPU; retaining the compiled processes and
source costs avoids rerunning reachability/ingredient-choice/valuation in that
native admission step. That optimization is separately component-checked.

The8cc process reached8GiB again with allocation stalls. It was stopped natively
before another fatal OOM, quiesced at1814913, and captured a joint point. The
current histogram is retained; a fresh heap request after shutdown could not
attach and is not claimed as a dump. No heap-limit increase was used.

A further **strong** path in the retained heap (weak/soft references excluded)
is RegionalBlockMap.Part→regional version→RegionalKey→Evicted→recentEvictions.
The directory had weak graph values but strong heavy keys. Collected graphs
therefore left historical geometry pinned until the metadata quota was recycled;
unbuilt/null graphs were also recorded. The existing Guava dependency now owns
weak-value cleanup, removing the exact key when its graph is collected. A
separate bounded lightweight hint records repeated demand for admission policy;
it holds no revision/baseline/terrain. Hash collisions can promote a newly built
graph but cannot return another graph or validate a route. Actual graph reuse
still checks the complete exact key. Retirement/clear removes both directories.
Existing pressure/reuse/local-invalidation/boundary/topology tests pass; the
collection fixture models cleared weak entries without timing-dependent GC.
This closes the evidenced retention path, not a claim all heap growth is solved.


## Same-process growth after d81

The d81 live dump near the start contains5.714GB live; the late dump in the same
process contains8.002GB. OLD-generation live was approximately5.3GiB at8minutes,
6.7at16 and7.3at25. The server was stopped natively at1839754, saving a joint
point before another fatal OOM. Do not mistake the initial plateau for stability.
Strong late roots identify more historical view pins:

* ProfiledPedestrianGeometry→CooperativePedestrianPlanner.synchronizedScopes
  (sample views10MB each). This reconstructible latest-view hint now uses bounded
  weak values. Live calculation addresses still own their geometry/publication
  watermark; delayed requests are rebased through that existing fallback.
* RegionalBlockMap.Part→old knowledge→ImmutableResultView.Key.inputs→
  ServiceClearanceTargets.EGRESSES. The unchanged64-result memo now holds an
  opaque reader token. Guava weak identity keys map active readers to tokens;
  a token contains no reader/world. Cache eviction can recompute, never authorize
  another view's exits.
* KnownPedestrianGeometryScopes.Working.scopes held up to256 full compositions
  on every computing thread. Historical hints now use weak values; a single
  strong current composition seed retains incremental changed-region reuse.

Active logistics Planning→PekkoRuntime.accepted is also visible in the dump.
Its run/release path removes completed/cancelled work; this observation alone is
not treated as a leak and those operations are not weakened or discarded.

Fifteen scope checks,34 worker/watermark checks,3 relevant service checks and25
of26 demand checks pass. The remaining direct-search-heavy-reservation fixture
fails identically with all three exact pre-change classes first on the classpath
(previous-view-hints-check.log); no full-suite-green claim is made. No GC-timing
assertions were added. The three cache changes remove specific ownership pins;
longer native heap and economy stability still require observation.

The30-second allocation profile is retained as allocation.jfr. Its first sample
per thread can include allocation before recording and is excluded in the
compact adjusted summary. Sampled weights point to navigation/body checks,
surface lookup and temporary collections; they are not exact byte accounting.
Regenerable1.7GB JSON output and older MAT indexes were removed; raw dumps and
compact reports remain within the diagnostic retention budget.

## Native follow-through on ef7 and material reachability

The installed ef7 process recovered330/0. In the observer interval1839754→1863752
(23998 ticks, including the initial observer-start gap), bread output was469 and
meal consumption509. Between the two actual stock cuts1843867→1863752, regional
bread rose359→384 and wheat4600→5052. This is progress, not sustainable balance:
149of330 were hungry at the latter cut; bread was concentrated in some towns.
Cumulative treasury counters were unchanged between those cuts, so their historic
nonzero values do not prove new paid trade. Several caravans remained in transit.

Redwillow trace8803b6ab-c516-4910-8931-c7d9ea7e21d5,21:39:19–21:42:40UTC Dec3,
is complete:3689events, start/end, no gaps/loss/errors/duplicate/conflicting effects.
The previously observed running operation59488 actually transformed42wheat into
14bread at1852397; its successor59864 produced2more at1853347. Meal counters rose
one each for8residents. This proves execution and meal progress in ordinary COLD,
not HOT movement, attribution of every meal to those exact lots, or self-sufficiency.
Evidence:build/cp-sat/forecast-admission/view-hints-deploy/redwillow.* andfood-day.json.

Six homes had not published their first whole PORTFOLIO after that observation.
Its standalone capacity queries include materials with no available input chain.
The existing constructor retains unreachable alternatives for conditional purchase
advice, so simply removing their recipes would change economic intent. Instead,
ProductionChainAllocation.allocate now uses the existing ProductionReachability
closure as a negative-only prefilter. All positive global stock, scoped input/fuel
stock, arrivals and retained carry seed it; no quantity sums, speculative used
capacity, allowed-root restriction, deadline, heat or labour restriction enters.
Thus impossible material cycles return unchanged allocation and a proven zero
without starting CP-SAT. All positive cases and joint allocateAll keep the solver.
The finite-capacity calendar saturates before arithmetic at Long.MAX_VALUE.

83 focused checks pass:23chain allocation and60OwnedProductionDemand. New checks
cover an unseeded cycle after a useful accepted food obligation (no optimizer
query and no released grain) and immediate/grouped finite capacity at an unbounded
horizon. Existing arrival/local-stock/carry checks remain. This is not a measured
native forecast speedup yet, nor a resolution of memory growth.

## Column sharing for retained geometry

The ef7 dump near22minutes contains7.13GB live; Part minimum-retained heap is
1.303GB, including1.238GB in backing Object arrays. Native old-generation live
continued towards6.8GiB at31minutes. The process was stopped natively before OOM:
quiesced at1873277, all dimensions saved, authentic jointcheckpoint
stop-1796335278-d145e9cb. A shutdown navigation callback reported cancellation of
its closed preparation epoch; checkpoint capture passed. This was not an OOM.

RegionalBlockMap previously copied a flat block table for every changed chunk
and every clipped collision-proof window. Its private map now shares immutable
vertical columns. A sparse with() copies only changed columns and the small
column directory. Full replace() compares/reuses equal columns. A horizontal
window retains selected columns only, with no parent/full-chunk reference.
Full signed coordinates, explicit unknown versus absence, standard Map hashes,
exact equality and immutable entry iteration remain intact. The existing
fastutil dependency supplies the bounded directories; no new package/pool.

38 relevant checks pass (regional facts4, invalidation13, scopes15, projection6).
An added parity case covers negative coordinates, vertical levels, sparse edits,
removal, old-view/window stability, foreign-nibble lookup and immutable entries.
A retained standalone comparison runs the exact old class and current class on
identical 12-region maps,512 sparse edits and9 proof windows/edit, retaining64
versions. Checksums agree. Three alternating measured repetitions after warm-up:
with32 levels, allocation was1.21–1.24GB old versus50–78MB columns; with1level,
allocation was39–44MB old versus45–48MB columns. Sparse column metadata is not
universally cheaper. Dense sharing and sparse updates are the intended gain;
this fixture is not a native heap, throughput or starvation result. Sources,
classpath and measurements: E/view-hints-deploy/column-comparison/.

## Geographic handoff readiness: actual missing facts

On281673028 the ordinary cut1873277→1897664 contains734bread output/588meals,
121hungry. This is one cycle, not repeated balance/export acceptance. Old-generation
live was~5.0–5.2GiB around12–20minutes and~5.4GiB around28minutes; lower than ef7
at comparable age, but no permanent plateau claim. Evidence E/column-deploy/.

A more decisive trade blocker is the same pack actor: at1892196 and1906260 it
still holds7string and waits at the identical frozen point
(-2596.090442,173.218296,4133.090442), WAITING_GEOGRAPHIC_CONTACT_GEOMETRY. Its
mission is TO_DESTINATION. This is not merely long travel time; no cargo or
position was forced. The exact actor/point/pre-fix status is retained.

The contact reader requested economic prospect(region,true). That request
returns a limited-depth terrain image; when a region was already surveyed,
NavigationTerrain could complete it without publishing navigation geometry or
observing any missing collision points. The contact consumer joined/discarded
the payload. Moreover supportColumnKnown requires full-height coverage. Repeating
that prospect did not promise the facts on which the contact wait depended.

The shared terrain owner now admits geometry(region,missingPoints) on its existing
bounded leases. Completion requires the full navigation snapshot to have been
published for the current write generation and actual observation of requested
cells, not just queue insertion. Landing/approach retain exact missing collision
positions; geographic steering requests full column coverage. All three consume
this readiness path. A coalesced economic prospect still obtains its separate
ground/climate result. No new pool, forced contact or weakened geometry check.
The existing lease-acknowledgement and passage-orientation checks plus packaged
JAR verification pass. The actual frozen-cargo continuation remains to be checked
after deployment; completion of this code change is not trade acceptance.

The publication acknowledgement has its own publishedAt generation; copiedAt
only identifies an in-flight snapshot. A new native write and recopy cannot
make the previous publication current while compression is pending. The added
lease regression exercises exactly this ordering. All3 focused checks and the
packaged JAR pass after using a valid terrain-tile fixture; an initial empty
fixture failed constructor validation and was corrected (not a product failure).

## Prepare a positive alternative while the original contact is unresolved

The b252 deployment recovered330/0 and published terrain:79completed navigation
snapshots/84observed columns, no failures or held tickets at the first native
performance cut. The same seven-string actor nevertheless remained at the same
point for the bounded five-minute observation. This is a failed handoff outcome,
not claimed trade recovery. Full-height column-knownness was still false and the
contact reader had no ready contact.

A second gate forbade even preparing the existing bounded positive approach
unless the original contact's missing-region set was empty. A fully known column
at every height is stronger than the positive contact/path required for another
entry. The body now allows that existing preparation whenever its current answer
has no usable known contact. This does not certify a negative route or move a
body: GeographicApproached still requires the existing exact entry, backtrack
bound, path and current expected travel/authority. A ready original contact is
checked first; adopted continuation clears both old preparations. Exact missing
collision/column counts were added to the contact diagnostic. ActorColdTravel
checks and packaging pass. Native continuation of the pinned cargo is still the
next discriminator.

The b0bd9db07 native check now confirms the successor: the same pack actor kept
all7string, obtained a known local approach (COLD_TRAVEL at1921488, canonical
position -2593,176,4128), then resumed GEOGRAPHIC_COLD_TRAVEL at1923911. Its
canonical point was -2621,180,4155 and projected point -2679.227,183.789,4216.227.
No position/cargo was forced. E/approach-progress-deploy/handoff-progress.json and
handoff-successor.json correlate the same world/process/actor. This establishes
that the pinned handoff can advance; it does not establish cargo arrival/payment.
After success or an adopted onward journey, both alternate preparations must be
cleared; the small follow-up severs the old approach cursor as well as the landing
and geographic continuation.

## Non-progressing local refinement after a geographic handoff

The final1dbaafe05 deployment recovered330/0 in the same world. At1940251
the cargo actor had4onward geographic continuations; at1953297 it had9,
retaining7string. The companion resident:1-12 nevertheless stayed at
(-2619,178,4155). A short Northwatch trace and an indexed read of its latest
6body journal events distinguish this from slow persistence: sequences10005–10010
alternate TravelStarted with a SINGLETON current-origin route and next-tick
TravelCheckpointed(index0), same grant/generation308/order revision25.
Evidence E/final-handoff-deploy/guide-events-{raw,decoded}.txt and
build/hunger-live-20261127/northwatch-guide-loop.*. No state was changed by
this diagnostic; the production ActorBodyOwnerCodec decoded the saved records.

A macro-leg may end inside a previously learned local-refinement area. The old
refiner clamps its beyond point to that endpoint, then accepts nearby internal
contacts, including origin, as a successful local exit. New preferred targets
must differ from origin and leave that learned area. A leg ending inside the
area uses the existing bounded perimeter search; final preferred refusal uses
the same path. Unknown exits remain awaitable; known blocked exits remain final
refusals. No abstract crossing or physical arrival is fabricated. Equal entry
crossings choose the longer crossing and stable area ordering. The focused
regression covers the singleton premise, blocked/unknown exits and successive
nested/overlapping passages. Native companion progress is still required after
deployment; cargo progress alone does not establish a completed group delivery.

Clearwater's short trace d7c10f55 shows real forestry admission, coal delivery
and READY bakery input followed by worker attendance; it does not establish a
whole sustained food cycle. Its earlier IDLE cut is not evidence of a permanent
worker-selection failure. Raw renewal and new paid trade remain open.

## Project the current resource choice, not the previous mix

The07bdd8174 native successor is confirmed for the SAME companion: at1972345
resident:1-12 left the singleton loop, adopted a real local exit and resumed
GEOGRAPHIC_COLD_TRAVEL with1onward continuation, projected(-2642.2155,180.6084,4179.2155).
E/refinement-deploy/guide-successor.json. The bounded functionalcheck used60TPS
and restored20; this is progression evidence, not normal latency or paidarrival.

Another source contradiction exists in projectExecution: SupplyResources may
choose current coal after planks deplete, while the published chain scales the
OLD fuel map. That map drives preferredFuel and actual supply. Current dependency
assessment could drop a plank producer while publication continued asking for
planks. The Dawnbridge trace is compatible with this defect but does NOT isolate
it: local stock/arrivals can legally cover a missing upstream PROCESS.

The transient SupplyPlanner.Assessment now carries the actual planned processes
from the same commit pass: full external+local material/fuel uses and batches.
Scoped workplaces and public chain aggregate that same witness. The old quantity
ceiling is enforced before selection/commit, shared across station aliases of a
recipe. Deferred-purchase reassessment retains these ceilings and its own physical
uses. Backed coverage remains separate from recovery intent. No extra CP solve,
owner store, queue or persistence format was introduced.

Focusedchecking:92existingOwnedProductionDemand/SupplyPlanner/SupplyResourcesLabour
checks passed; the new fuel/ceiling edge passed after a fixture correction. Its
first fixture omitted coal from the original compiled alternatives, so it could
not exercise the claimed switch; one initially available coal now makes that
alternative reachable while planks remain necessary. The edge checks current
coal publication, matching scoped/public uses, a second oven sharing the original
ceiling and0CP queries. Two existing private-constructor calls were updated; their
assertions remain intact.

The separate pre-fix accelerated2cycle check1979026→2027138 has no observer gaps:
199bread/514mealunits,267hungry; bread558→248,wheat6185→5654, no treasurychanges.
80TPS functional mode restored20. This FAILED food/export acceptance; async work
does not scale with ticks, so it is not a normal-speed capacity measurement.
The previous ordinary gap-free24kwindow had301bread/379mealunits/1880wheat harvested.
New resource-witness code is not responsible for these pre-deployment observations.


### Zero-volume publication failure, 2026-12-04

The first current-witness deployment stopped at 00:36:33 UTC. SupplyPlanner can
visit a selected alternative after its feasible quantity becomes zero;
SupplyResources.commit retained that zero-volume entry in the published witness.
Its global recipe still had positive work at another station, so physical
preparation reached executableBatches with this station's zero amount and threw
`invalid planned station batches`. This was a product failure, not an OOM.

The shared publication boundary now exports only positive process commitments.
It preserves earlier positive work after a later zero-volume visit; shortages
remain in the supply plan. Positive-batch validation in physical preparation
is unchanged. The focused regression failed before the correction. Earlier
broader fixtures did not reach this edge and are not additional retained tests.
Crash evidence and joint restore receipt: build/cp-sat/forecast-admission/zero-witness-deploy/.
The previous food/export acceptance remains failed; restarting does not prove it.


### Local station input must survive current projection

A further source contradiction was found in the same adoption path. Projection
computes Request.inputsReady from warehouse stock; delivered station INPUT is
excluded. Reconciliation correctly includes that scoped stock, but prepare
formerly rejected inputsReady=false before checking the actual station. Thus a
positive accepted recipe with all grain and fuel already at an idle oven could
be silently dropped. Noncombustion stations had the same gate.

Preparation now uses the existing per-station executableBatches check rather
than treating an aggregate warehouse hint as a veto. Selected-workplace limits,
real material/heat checks and stock admission remain intact. The regression
moves existing grain/fuel from warehouse to oven ports, reprojects with zero CP
queries, observes positive scoped work and requires a real preparation step
without creating bread. It failed at that missing step before correction.


### Preserve the selected future fuel closure, 2026-12-04

Native Clearwater trace clear-fuel-gate confirms two different states: at2136114
an otherwise valid logger returned its axe because allocation rawRequirements
became coal44/NO_TIMBER_DEMAND; at2137089 spruce1 was requested and the same
continuation correctly remained WAITING_NEXT_SOURCE on real route preparation.
All five retained trees are spruce, Cold-capable,32logs total (ForestryOwnerCodec
snapshotREV10048); wrong-species selection did not explain that cycle.

The compiled definition contained fuel alternatives backed by every original
source candidate. Fast projection retained only selected process IDs, while the
fuel alternatives still included products of unselected sources. With no fuel
stock, lexical selection could introduce coal even though its mine was no longer
in the selected chain, dropping the timber dependency without a supply replacing
it. The new regression reproduces that exact mismatch; its first fixture had an
inconsistent shared labour horizon, corrected before the decisive red assertion.

Selected process limits now retain the original future-fuel kinds. A different
fuel is eligible only when actual stock/datetimed arrivals cover the remaining
shared recipe budget, after same-item ingredient use and station-local heat/fuel.
The check uses the shared remaining budget, not a one-batch feasibility probe;
choices are revalidated after commits. Undated speculative promises cannot fund
replacement. Source recovery cannot reopen an excluded fuel alternative. This
conservative admission need not optimize a partial alternative: the full planner
may select that prefix later while the selected timber path continues.

Completion dependencies no longer turn a former preferredFuel hint into a forced
whole-volume obligation. Port fuel/running heat remain accounted; existing stock
admission and delivery continuations still retain concrete cargo destinations.
The connected checks cover zero supply, one insufficient coal, sufficient coal8,
local delivered station input, shared recipe ceilings and resource allocations.
Native food/forestry follow-through on this new change remains to be measured.

Post199cb historical shipment proof: Northwatch received7string into storage
(2stored/7carried→9stored/0carried), sale trade:group-settlement-1-2 at2097029;
buyerpaid/sellerreceived34255662,delivery0. That completes an old shipment, not a
proof of new profitable market selection. Two accelerated cycles improved output
to1152bread/1082meals near2102551, but full nutrition/renewal still failed. E=
build/cp-sat/forecast-admission/zero-witness-deploy; exact complete flow window
2054838→2103003 fetched afterward. Two snapshot_skipped markers limit continuity
claims. Latest stock cut may be later than flowend; keep those ticks distinct.
