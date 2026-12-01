# Conditional procurement decision boundary

Source-proven gap, Dec1. GroupTradePlanning qualifies a deferred offer with a
single-offer counterfactual. OwnedManufacturing then chooses a provision
commitment by previous reference/deadline/cost, independently of its common
portfolio. TradeMarketPricing.sourcingOffers excludes DEFERRED. Sunreach's
current assessment therefore contains a34bread commitment for candidate91
(sticks) while the READY-only purchase quantity for sticks is0. This proves
separate selection, not that sticks lost a common comparison.

An unprovisioned quote is a commercial alternative, never arrived material,
on-time coverage, a backed recipe or crew/cash/stock authority. Removing the
READY filter alone is unsafe: OwnedProductionDemand adds every preferred
purchase to anticipated stock. Allocation already has offer-ID usage, shared
cash and transport costs, but loses provenance at the aggregate Plan boundary.

Implemented connected correction:

1. Preserve source ID, selected quantity/cash and readiness in the existing
   sourcing Assessment/OwnedProductionDemand.Result (derived advice). Common
   cash/capacity chooses READY and qualified conditional alternatives together.
2. Reconcile the executable projection using only READY selections. Conditional
   needs remain uncovered. Keep the common choice for financial allocation and
   preparation; no independent speculative resource hold.
3. EconomicFunding preserves selected offer spending before funding residual
   estimates. Complete-restart funding reuses the same source allocation and
   remaining capacity, rather than replacing its chosen suppliers/budget.
4. Buyer publishes its chosen conditional source through its existing assessed
   economic projection. Organizer reads that exact selected intent; at most one
   food preparation per free organizer. Previous intent is retained only while
   still selected. Actual transport/contract commitments survive independently.
5. Conditional intent is not serialized as physical arrival. Derived assessment
   must be rebuilt after restart before speculative preparation can be adopted.
   Current material/cargo/cash authority remains with existing owners. Addressed
   notifications and preparation input dependencies include changed selections.

Map: SourcingMarket.Allocation.used -> SupplyPlanner.Assessment ->
OwnedProductionDemand.Result -> accepted economy assessment -> buyer/organizer
market capture -> ResourceConsumptionCommitment -> stock allocation -> actual
provisioning/normal trade admission. Cancellation releases only untransferred
speculative claims; active mission consumption uses existing custody protocol.

Affected coverage: mixed offers sharing cash/transport capacity, conditional
selection without fabricated backing, selected-offer funding surviving fallback
budgets, unselected offer holding no food, foreign organizer respecting buyer
selection, withdrawal/restart with an actual in-flight resource loan. Reuse
current fixtures and codecs; no new game/client harness or new worker pool.

The common allocation is bounded greedy procurement, not optimal multi-trip
packing. Buyer selections establish eligibility for organizer preparation, not
exclusive transport authority across buyers. The organizer arbitrates one
current selected quote; accepted mission custody remains independent. READY
advice retains its preparation provenance through loading. Exact chosen freight
cash is retained even if another lower-economic-cost mode needs more liquidity.

Verification uses the existing planner/funding/production/trade tests plus
ConditionalProcurementTest (selection -> real food hold -> withdrawal and READY
transition), retained fuel/provision reconciliation and funded tariff recovery.
No save schema, second owner store, new executor or Temporal worker was added.
Runtime inspection: trade diagnostics selectedSources lists accepted derived
quote ID, quantity, cash, departure and organizer. A restored plan exposes no
such derived choices until its current assessment has been rebuilt. Sustained
regional production/paid delivery remains a separate live acceptance criterion.

## Independent preparation (live follow-up)

Live793 buyer2 selected own collection of20wheat for100m cash, requiring54bread.
Stock had0wheat/0bread and only a cotton field (2cells), no wheat field. The
selected quote cannot serve as the source for its own food. Confirmed independent
future deliveries/local capacity must be distinguished from its conditional cargo.

The economic owner's derived result now publishes finite independent food
capacity through the existing ProductionChainAllocation: real usable stock,
finite local sources and real incoming/backed production, excluding unsecured
promises and every unconfirmed market offer. A future local harvest may qualify;
zero currently backed bread alone does not establish impossibility. This is
feasibility advice within the planning window, never stock/dated-arrival authority.
Only portfolio evaluation computes it, on the existing worker lane; reconciliation
preserves it and native requalification reads a quantity, not another solver.

Trade retains the potential preparation separately from current qualified advice.
Capacity and the same consumption's held/covered portions come from one
immutable stock snapshot (`IndependentFoodSupply`); combining old free capacity
with a newer receipt would count the same food twice. The owner retains this
independent fact through the plan/assessment handoff and clears it on restart.
The joint snapshot qualifies food preparation. Infeasible advice retains its ordinary price; later capacity
can restore preparation without rebuilding completed road legs. Changed owner
capacity addresses only trade readers with retained preparation for that organizer.
Accepted mission consumption/custody remains on its existing independent path.

## Accepted-plan publication

The directory can publish ProductionPlanned before the native ask receipt is
handled. Attaching derived assessment only in adoptCompleted exposed a new
accepted plan without its source choices; peer readers interpreted that gap as
withdrawal. Register one bounded pending advice before sending the plan. Only an
authoritative publication of the full matching plan activates it, together with
state and independent preparation supply in one immutable volatile Publication.
Peer source readers obtain that accepted pair in one read. Rejected, mismatched
and obsolete pending advice cannot activate by sequence alone; receipt cleanup
removes only pending registration. Later admission/staffing of the same plan
preserves its advice. A fresh recovered handle has no pending registration and
must still rebuild its derived assessment. No additional persistence is involved.

Reservation tracing identifies each confirmed bookkeeping delta by mission and
canonical stock revision, and retains the stable use in facts. A reservation
changing1 ->6 ->0 is three state mutations, not conflicting redelivery of one
physical transfer. Repeated emission of the same revision still deduplicates;
physical transfer/fuel effect identities retain their existing checks.

### Replacement crew during preparation

A DEFERRED quote describes future transport capacity; it does not acquire the
historical workers used to discover the road. Its current validation uses the
same ranked replacement crew as retained dispatch finalization. The shared
provisioning forecast includes current nutrition, metabolism, carried food and
free pockets. Cargo must still fit after future food, the group envelope must
match the priced road, and an existing food commitment must cover the updated
forecast. A changed envelope or larger food requirement needs a refreshed quote.
READY advice retains exact participant and actual supply-order validation.
Neither quote validation nor replacement grants resident or cargo authority.

### Reading actual station capacity

`station-readiness` activity states use the same immutable stock image as the
actual staffing input. They include input-backed batches, shared `heatAtPort`,
heat per batch at the provisioning speed, retained allocation, pending effects
and operation progress. `station-attendance` includes required work and actual
worker speed. Both carry the saved world's ruleset identity: a recipe quantity
from another source profile is not the denominator for a live world's progress.
These are observations only; they neither load chunks nor assign workers.

### A waiting delivery still checks its own next action

An unstarted pickup validates its selected source units in both TO_SOURCE and
TAKE before waiting for receiving-route/capacity advice. If another consumer has
used those units, the existing abandonment path releases that obsolete job;
already gathered cargo keeps its normal delivery/return continuation. A body
displaced from TAKE or PLACE returns to its approach before optional rerouting
can reject or suspend. An admitted stock effect remains the first continuation:
Borrow is released through its receipt; Prepared/Transfer settles its actual
outcome before movement or retirement.

Native evidence: Sunreach courier12-18 retained job73 at TAKE with a missing
one-bread source while waiting for a different receiving contact. The source was
NEVER_WRITTEN with no native bindings: this was an obsolete manifest, not an
unloaded-source requirement. The old receiver wait hid the existing source
validation and movement re-entry. The correction is shared by all fungible cargo.

### Distinguishing a provision quantity from a load plan

`PROVISION_SOURCE_OR_CAPACITY` can mean a missing accessible source or exhausted
stack slots after splitting a quantity between sources. A failed load now reports
the exact quote, stock revision and accepted consumption use, each carrier's
quantity/slots, and at most eight source probes (with a total/truncation flag).
Rejected contacts include that carrier's navigation profile, candidate/standable
contacts and final route refusals. This observes the existing selection only;
it neither makes held food available to another consumer nor stages any cargo.
Food reserved for one quote must not be used as evidence for another quote's
failure. An aggregate food count is not proof of a feasible loading plan.

### Stage inputs at a loadable stock before protecting them for departure

For shared pack provisions, preparation selects an ordinary food stock reachable
by the actual group profile. One multi-goal navigation estimate selects the
contact; actual supply admission still checks the carrier's exact pickup route.
The accepted loading custody stays fixed across refresh/recovery, including
temporary lack of free inventory capacity. A lost confirmed contact retires the
quote rather than silently redirecting its existing deliveries.

The commitment names this STOCK custody, rather than the indoor machine OUTPUT.
`ConsumptionStagingNeeds` derives ordinary local deliveries from unclaimed output
to the declared stock. The mechanism owns no resources and grants no execution.
It coordinates the same output's ordinary warehouse collection so a selected
loading requirement is not sent elsewhere. Explicit warehouse deliveries can
use partial manifests and count all still-pending arrivals to their actual
recipient. Existing logistics handles movement, capacity, cancellation and cargo;
the stock owner reserves arrived units through its existing consumption protocol.
Admitted stock effects and existing cargo finish normally if the quote changes.

Native counterexample: candidate30/stock44928 reserved indoor bread; its human
could pick up8, but the1.396485m pack could not reach either remaining output
contact for its4. Both routes were final refusals, with15 free pack slots. The
failure was a missing preparation delivery, not shortage or an undersized queue.

### Completed field labour survives its delivery boundary

Closing the ordinary work window prohibits new labour; it does not revoke a
completed cell's earned result. The work clock already caps accrual at the
window boundary. Cultivation keeps that completed intent until current authority,
contact, source and tool evidence permit its effect. The native adapter also
prepares that effect and its bounded source demand outside the work window.
An unfinished visit retains its existing return policy; leisure suspension is
not implicitly added by this correction.

The regression first observes a completed harvest waiting without an effect,
then supplies its real prepared consequence while ordinary work remains closed.
It failed with SELECT_CELL (the intent had disappeared) before the correction.
