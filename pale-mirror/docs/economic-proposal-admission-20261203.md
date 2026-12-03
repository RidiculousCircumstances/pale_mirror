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

The adapter checks the current admitted decision generation and substantive
source/worker/equipment/domain/demand/market facts. Reasons are exposed separately
in `productionPreparation.rejectionReasons`; there is no world-revision check.
It then distinguishes ordinary delivery progress from changed material needs:

* `UNCHANGED`: same economic deliveries and resource account contents;
* `PICKUP_PROGRESS`: same delivery identity, admission and complete destination
  manifest; all resource-account changes are bounded transfers from its captured
  pending pickup sources to the same courier's carrying account. Multiple pickup
  stops can advance. Lots, ownership and claims are unchanged, and no unrelated
  account may change;
* material creation/consumption, PLACE, cancellation, a changed manifest or other
  custody changes need fresh confirmation rather than this narrow certificate.

After a compatible result, `SettlementProductionPlanning.choose` projects the
nearest physical steps again over CURRENT stock, pending effects, retained jobs,
station operations and budget. The stock owner alone admits the allocation.
The adapter never sends the captured physical plan or reuses its sequence.

When only inventory/delivery facts changed, the selected portfolio is retained
for an off-thread `Market.reconcile` continuation. This rebuilds current roots,
station deficits and the joint CP allocation without searching all market
alternatives or all-product capacities again. It is still a solver operation,
not a cheap certificate. It retains current accepted transport consumptions;
hypothetical preparation must still match a current selected offer, and expired
export opportunities are removed. Material changes during confirmation can
require another confirmation. A change to substantive needs/capacity or an
expired selected intent instead requires a new decision.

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
A harvest that changes actual lots still requires inventory reconciliation.
Field permission priorities are not a capacity identity: the gate checks the
potential worker set used by that calculation instead of the full priority map.
A regression uses an actual two-cell cultivation fixture and checks work progress,
source additions, lost rights, unavailability and changed declarations.

The next native sample isolated the same mistake in equipment: a wear/loan/custody
revision was treated as a whole-decision epoch. `ProductionEquipmentCoverage` is
now the shared read-only projection used by optimization and ready admission.
A proposal retains ALL captured equipment demands, including already covered
pools. Admission checks that its unfulfilled orders are still needed; wear or a
move to another hand is not itself an invalidation. Newly fulfilled coverage or a
changed exact maintenance target requires retained reconciliation. Previously
covered pools still consume their units during this check, avoiding double-use
of the same sword between two posts. Actual worker capabilities must remain;
permission priorities and social/profile metadata do not define a new capacity.
Current owners still admit each concrete worker and equipment operation.
