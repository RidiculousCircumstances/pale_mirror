# Economic provision commitment

Goal: autonomous renewable regional food and paid trade, no gifts, forced crews
or starter depletion. The connected reservation/loading slice is deployed as
6b473ca01; autonomous regional renewal and paid provisioned trips remain unproved.
Evidence and current runtime: canonical CONTINUITY.md; geographic-travel-migration.md.

## Observed and source-proven boundary

Southgate capture2486bdeb is complete (4411events): viable pack purchase needs12
bread while foodAvailable0.74DEFERRED price valuations did not create a mission.
This proves absent provisions at admission, not that meals intercepted a batch:
the captured station outputs were16planks and1ingot, no bread. Missing local fuel
therefore remains a physical limitation as well.

The predecessor GroupTradePlanning.requireProvisions/provisionTarget published the minimum food
quantity among current candidates. It is extra demand only, not economic selection.
OwnedManufacturing.Market.calculate uses TradeMarketPricing.sourcingOffers, which
filters READY. A funded deferred preparation must be compared by the economic
owner without counting it as arrived stock or an executable mission.

## Chosen implementation shape

Extend the existing accepted SettlementProductionPlan with a neutral consumption
commitment. Never pretend that a trip is a PRODUCTION_STATION Step. Fields:
stable future activity id, exact selected quotation justification, consumer owner,
item/quantity, eligible STOCK/OUTPUT custodies and execution ClaimPurpose.
Only one funded preparation per actual free transport owner. Reuse current
SourcingMarket/ProcurementSelection for selection/budget, not the old minimum
provisionTarget. A preparation is not an incoming delivery or a worker grant.
An accepted pending trade proposal and then the actual TransportJob retain the same commitment as an immutable
fact into economic preparation. Recheck this fact at adoption, like the existing
courier delivery commitments, to avoid applying a pre-admission absence later.

Use the existing FungibleResourceLedger pinned claims; no second resource balance.
Stock reserves actual units, including directly on subsequent production accrual,
before another owner can take them. Existing unclaimed meal/sale selectors then
see residue across both STOCK and OUTPUT. Preserve old production allocations:
confirm a new consumer's claims before assigning the same decision's producer
budgets, and do not steal earlier granted raw inputs during later accrual.
No actor is held while the preparation accumulates food.

## Actual portion protocol (important)

A reservation cannot simply be handed over with a boolean receipt. Partial
personal refills already exist (e.g.4+2), and loaded food must become unclaimed
in the actor's pocket to be eaten. Use the existing Borrow/Transfer/Release path:

1. Native selection retains an unclaimed declaration and describes an exact current fragment (at most64units), with
   parent reservation, actual account/lots and a deterministic new execution
   claim id. Carry a typed commitment-use token and fragment in Borrow; the real
   Grant/client/activity and current accepted justification must match.
2. At Borrow, stock atomically splits that pinned parent into its remainder and
   the exact execution claim, retaining physical binding epochs. No material or
   worker authority is created. One consumer has one pending loan already.
3. At confirmed COLD transfer or HOT Observed(APPLIED), release the whole fragment
   claim at its actual destination and count that fragment as loaded exactly once.
   Native Observed is the ledger application boundary; Closed just drops pending.
4. At Release after an unused/failed attempt, release the still-unloaded execution
   fragment and return it to the economic obligation. Successful loaded quantity
   stays counted. Repeated stock operations already have receipt/sequence checks.

ResourceConsumptionReceipt retains the latest use, loaded quantities by destination account and one pending
fragment/execution/applied flag, bounded per consumer. Remaining obligation is
quantity minus loaded minus an unapplied pending fragment. Same commitment updates
must not replenish already loaded food. On economic withdrawal release only
untransferred economic claims; a pending execution retains its fragment until its
existing effect/release protocol ends. New preparation identity may replace an old
receipt only once that consumer's outstanding loan is closed.

Pinned reserves need current HOT reserveBound/releaseBoundClaim and COLD reserve/
releaseClaim, preserving stack layout. transferClaimOwner exists, but cannot alter
lot maps/counts: split portions explicitly. Reserve bounded chunks (max64units)
per account, then split a chunk at actual fragment admission when necessary.
EXTERNAL_RESERVATION is already a generic pinned-capable purpose; its normal
legacy forfeiture composition has no owner. Current fork SourceStockLayout directly
rebinds ledger; do not incorrectly route the new owner through an old expedition or
legacy world owner. Explicitly resolve cancellation/source loss in the current
stock-owned commitment lifecycle; do not claim legacy forfeiture covers it.

## Required connections / files

- Neutral ResourceConsumptionCommitment/Receipt records.
- SettlementProductionPlan.consumptions, equality/validation; ResourceAllocationState
  per-consumer receipts, all copy paths, budget confirmation and codec.
- ResourceStockChange.Borrow typed optional consumption fragment; its codec and
  current-only FORMAT. Stock.apply Borrow/Release, COLD transfer, HOT Observed,
  plan adoption and actual resource accrual reconcile real claims atomically.
- OwnedProductionDemand.Result and OwnedManufacturing.Market: economically chosen
  funded preparation; actual consumption fact, no fabricated incoming resources.
- TradeMarketPricing.Offer: real provisioning metadata/justification. Separate
  preparation comparison from executable READY sourcing; remove minimum-demand
  side map after the real decision consumer is connected.
- OwnedProductionAllocation: pass commitment into choose, validate active-consumer
  dependency at adoption. PersistentResourceStock validates registered consumer/
  declared custodies as well as production steps.
- GroupTradePlanning: only its matching confirmed stock commitment counts as its
  provisions. Full actual food/cargo/cash admission remains required. TransportJob
  carries accepted commitment through copies; no early crew acquisition.
- ExpeditionSupplyPlanning / OwnedTransport / OwnedTransportSupplies: select exact
  claimed fragments, use real parent/slice ids, preserve personal refill behavior.
- TransportJob/TransportOwnerCodec keep unclaimed supply declarations plus the accepted commitment.
  TransportReview.order uses the actual Borrow slice to form a transient claimed execution order.
  Original declarations and partial refill contacts keep their existing semantics.
- ResourceStockState.finiteCargo ALREADY distinguishes GOODS_TRADE from local
  TRANSPORT provisions. Do not add another unnecessary cargo exception.
- Current resource/economy/transport snapshot formats change explicitly. Deploy a
  fresh disposable geographic world/database for incompatibility; no legacy parser
  or migration. Keep running compatible world until the connected slice is ready.

## Useful checks, no test quota

Actual stock behavior: zero food creates no units; partial real output accumulates
and remains unavailable to ordinary meals/exports; exact selected execution can
load fragments and eat them; duplicate/later results do not refill or double-count;
unused attempt returns its fragment; cancellation releases residue; HOT binding
layout and snapshot roundtrip preserve these facts. Counterfactual selection must
not fund every quote or count deferred imports as actual stock. Use existing
transport/economic fixtures rather than a second harness. Native ordinary scenario:
produced bread accumulates for the selected funded trip, the same trip passes
FOOD_STOCK, normal PROVISIONING/departure completes; crew free before admission.
If bread is not produced, diagnose physical fuel supply instead of waiting through
unrelated long growth windows or claiming this feature solved production capacity.

## Partial food consumption and departure

Settled loading is cumulative by destination, not current inventory: a meal during
PROVISIONING does not undo its completed fragments. Immediately before the first
far leg, after assembly, native preparation supplies fresh required-food facts
from current satiety/metabolism and the retained journey duration. Transport
compares these against actual personal/shared stock. An insufficient mission
cancels through its existing cleanup for a new economic decision; it neither
waits forever nor resets already loaded quantities.

The original extra-demand minimum side map has been removed. A quote attaches
preparation only if the existing buyer make-or-buy model chooses a funded lot
within the bid. The dispatcher's economic owner retains one still-qualified
preparation through accrual; active accepted proposals/jobs retain it. READY
quotes with ordinary unclaimed food follow their existing path. A preparation
is not an executable purchase or incoming stock. Price and mission publication
wake the affected economy directly.

Focused model checks cover zero/partial actual stock, exact fragments, three
settled partial loads with an intervening real consumption, duplicate completion,
unused release, cancellation with a pending fragment, HOT binding preservation
and snapshot roundtrip. Native autonomous production/trade and regional renewal
remain unproved until the fresh geographic deployment is exercised.

Validation Dec1: 83 selected frontier cases passed, including current-departure
cancellation/continuation and existing production-demand/trade chains. Packaged JAR
verification passed. The combined check also ran11native-layer tests: ActivityTrace
cases passed;2existing TradePlanningStartup fixtures fail at Task constructor
because their direct reconcile supplies no geographic service. The same constructor
requireNonNull exists in HEAD1505dc557; no broad native-suite green claim. These
fixture failures do not exercise the new consumer path.

## Repeated dispatches: retained asset food

Source analysis found that a free pack asset's remaining food occupied carrying
slots but was not credited by the next provisioning forecast. The next mission
would load the full shared ration again. The common provisioning policy now
credits only the exact asset's actual unclaimed, home-owned food, first against
shared requirements and then against personal loads it can supply. Nutritional
requirements and occupied-slot accounting remain separate. Preparation and final
cargo-capacity review use the same read; departure still checks actual food.
No snapshot field changes: existing admitted missions keep their declarations.
Focused policy/partial-load/journey checks passed; native repeated dispatch is
not yet confirmed. The ongoing native observer is pinned to installed6b473ca01.

## Preparation lifetime and station pickup contacts

Native capture e98a9680 (Mossbrook, ticks67669–87839) exposed a concrete loss of
continuation. Candidate591 had12 bread reserved; at72926 its refreshed load failed
with PROVISION_SOURCE_OR_CAPACITY. Refresh had cleared its advice, so retry replaced
the Task/key. The old deferred offer remained published and the economic owner
preferred it; a replacement Task could not use591's exact consumption identity.
That same obsolete offer was still valued at87526. The trace has five reported
conflicting effect identities, so it is not an exact effect-conservation proof;
the candidate/refusal/publication sequence and source establish this defect.

An accepted consumer now retains its exact cursor across that supply refresh
failure. Actual retirement/replacement withdraws the cursor's price publication
and wakes the buyer and organizer to reconsider the obligation. Handoff of a
prepared offer, including staffing reconsideration, preserves the selected cursor
until the existing admission protocol accepts or rejects it.

Supply selection also uses ProductionInteractionStations.potential with the
visitor's actual profile. Previously this forecast tested only the authored
operator point; the existing execution/supply planner already supported other
legal container contacts. This aligns admission with that shared contact policy,
without weakening support, clearance, reach or route checks.

Focused saved-loading, consumption-stock and allocation checks plus native
compilation and packaged-JAR verification passed. No new synthetic lifecycle
fixture or full-suite success is claimed; the prepared geographic world provides
the actual reserved-food handoff check after this compatible update.

The first native contact check exposed an integration error in109337: its
ProductionPort.withStation call rejects alternative operator coordinates. The
server stopped at118714 after native world save, without a clean owner checkpoint.
Recovery therefore restores the last joint95k world/database point, not the
partially saved118k state. Region counters from that failed interval are diagnostic
only, not a completed renewal check.

ResourceStorageSelection.Source now separates the immutable installed endpoint
from its selected inventory contact. Its constructor validates the existing
ProductionInteractionStations reach policy, and allocateLoads carries that contact
into the actual order without changing the station. This is transient advice;
no persisted grammar changes. A regression uses a distinct oven contact through
accepted consumer reservation, load allocation, Borrow and real COLD transfer;
it checks loaded receipt and edible carried stock, and rejects out-of-reach advice.

Native7da319d35: Mossbrook candidate62 accumulated8bread, loaded4from the east
oven OUTPUT and4from the main oven OUTPUT, settled loaded8/reserved0 and departed
TO_SOURCE on trade10-1. Evidence consumer-contact-native/mossbrook-first-departure.*
and stock/trade cuts. This is actual produced-food loading/departure, not payment
or stable regional food. The trace has24reported effect-identity conflicts; use
the exact stock receipts and transfer records, not a blanket conservation claim.

Preparation qualification is separate from price-advice currency. A normal
above-bid quote remains useful to price discovery, but cannot retain a food
commitment after current buyer limit or free cash no longer admits a lot. The
same rounded, fixed-freight whole-lot policy requalifies new advice and existing
preparations; downgrading wakes buyer/organizer for ordinary stock reconciliation.
No deferred advice is counted as executable incoming supply. A stock-owner check
covers reservation/release, reduced funded parcels and owned collection expense.
This follow-up is not yet part of the pinned7da native observation.
