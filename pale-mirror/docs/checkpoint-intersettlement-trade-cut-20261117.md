# Intersettlement trade: accepted connected cut

User accepted 2026-11-17. Two geographic settlements, economically requested
fungible commodity, one existing personal stack, pedestrian transport, real
receipt and settlement. Independent Typed/Persistence owners and joint snapshots;
fresh worlds only. Hive, fleets and scheduler replacement remain excluded.

## Dependency map before implementation

- `OwnedProductionDemand` / `FrontierV3OwnedManufacturing`: current real needs,
  protected inputs, reserves and local production capacities. Reuse `SupplyPlanner`
  and `SourcingMarket` for funded delivered-cost comparison, not a second solver.
- `GoodsParticipantView`, `MarketPricePolicy`, existing commodity policies:
  seller surplus, buyer limits and quotations. Offers are neither incoming stock
  nor permission to consume the seller's operating reserve.
- `EconomicLedger`: existing treasury, reservation, release and settlement
  semantics. It is not currently registered as an independent owner. A narrow
  finance owner serializes these short mutations; settlement trade owners own
  their decisions and journeys, not a global economic tick.
- `ResourceStockState`: local stock/source/controller scope; no cross-owner
  cargo export/import exists. Add an explicit neutral account handoff. Source
  detaches before destination imports; retained outbox pins physical body custody
  until acknowledgement. Existing title-transfer policy preserves exact lot
  lineage and physical layout. No copy-and-credit inventory path.
- `ResourceStockChange` / codec / Drools: addressed parcel reservation,
  authorization and handoff receipts. A remote courier obtains only the exact
  admitted cargo; no blanket remote warehouse permission.
- `FrontierV3OwnedCargo`, body stock input index, resident authority/body/goal
  capabilities: reuse actual native/COLD take/place and observed arrival. A new
  trade activity belongs to trade, never impersonates household or logistics.
- Existing `GoodsParticipantProcess`, `GoodsTradeReceiptProcess`, `ShipmentProcess`
  still require the retired aggregate executor. Reuse their pure policy/value
  models, not their mutation/continuation path.
- Owner registration, serializers, stop/snapshot membership, staffing and graph:
  connect the whole chain before a native campaign.

## Required proof

Buyer need and seller actual surplus produce a funded viable agreement. A named
courier takes the reserved physical goods, crosses the real route, deposits them
and releases its activity. The actual receipt settles the existing money hold;
the buyer's existing production consumes delivered goods. Inspect competitors,
stale/duplicate handoff, insufficient funds, receiving rejection and interruption
with cargo. Cheap semantic tests precede one targeted native HOT/COLD observation;
reuse unchanged upstream production/navigation evidence. Then ordinary fresh
MAIN world/database adoption. No forced trade, job or delivered outcome.

## Implemented candidate (before native proof)

TRADE20, FINANCE21, TRADE_TRANSPORT37 are explicit registered declarations.
TradeOwnerState/PersistentTrade retain seller consent, a single buyer collection,
peer requests and exact continuation. FinanceOwnerState/PersistentFinance reuse
EconomicLedger; they do no price, job or route planning. Shared cargo permissions
retain both exact stock owners, resource/account/claim, endpoint and carrier.
ResourceStockCodec16 rejects the preceding schema. Export/import acknowledgements
pin body custody while no stock ledger holds the carrier account. Seller title
splits preserve actual lot lineage and physical bindings. Claimed order grammar
is explicitly selected by the declared trade activity, rather than by inspecting
an optional claim or relaxing ordinary unclaimed work orders.

Preparation reuses current participant, pricing, supply and SourcingMarket
policies. Actual pedestrian route lengths and worker pace value the trip, food
and opportunity cost. Prepared interest grants neither a worker nor a deal.
Staffing supplies ordinary LOGISTICS permission; accepted trade remains a
separate business owner and uses neutral cargo/body/navigation capabilities.
Unaccepted interest is not incoming coverage; both stock admissions must finish
first. Quote results retain their original predecessor so a concurrent seller
consent cannot be overwritten by stale prepared surplus. Navigation preparation
retains a cursor across route waits and does not restart on changing physiological
condition at the same support surface.

A full receiver keeps cargo and money reserved until explicit declared local
receiver replacement. Pre-pickup refusal cancels consent/stock/money. Actual
buyer collection transfers title at pickup/handoff: own-carrier death after that
releases its claim for ordinary item drop and settles seller funds without
claiming delivery. Before pickup, death cancels/refunds. The native drop executor
and money/resource arithmetic remain existing common mechanisms.

Focused evidence: build/trade-connected-candidate-20261117.log PASS34s includes
main/pilot compilation, current four connected TradeJourneyTest cases (suspension
inside exported handoff and resumption, failed hold, full COLD receiving capacity
and replacement, death), three InterstockCargoTest conservation cases, architecture,
contract, style, packaged JAR and runtime isolation. Final incoming/quote boundary
check build/trade-quote-boundary-check-20261117.log PASS27s. Previous graph writer
checks passed in build/trade-journey-claimed-check-20261117.log (31s). Earlier
failures were diagnosed: explicit claimed-order codec was missing; refused COLD
receiver transfer needed the same continuation as a refused native transfer.
Two old fixtures only declare added required fields, with unchanged assertions.
Existing architecture-debt task still references an already deleted legacy file;
this is not a full guardrails-green claim.

Native basis (not yet evidence): opt-in pilot trade_supply_input, geographic
profile r41/seed140, buyer wheat removed and logs64/bandages4 supplied, seller
wheat768. No quote, money, labour permission, work, path, delivery, payment or
bread result is forced. Main production launch never selects these pilot inputs.
Read-only `inspect trade <settlement>` and economy graph expose retained cargo,
actual treasury balance/hold/settlement and owner stages; activity_trace includes
cargo/finance receipts and attributes foreign pickups to their buyer's journey.
Checked-in live-owned-intersettlement-trade.json declares the ordinary client
observation; player-free hot_region/activity tracing follows the accepted
operator procedure. No native result or MAIN adoption is established yet.

R82 initial native launch failed before trade: first actual nonempty quotation
called generic FrontierWireTags for GoodsTradeOrder.Side. That enum already owns
wireTag/fromWireTag, now reused directly. Journey prerequisites now roundtrip
both positive BUY and SELL quotations, covering the input that was absent from
the original empty-buyer job checks. R82 reached actual registration but proves
no delivery. It stopped normally (all dimensions saved, pending=0, JVM/ports gone)
and all eight source-root exit hashes matched; retained diagnostic is under
build/trade-r82-20261117.

The same static lifecycle review closed the fatality image during cargo handoff:
ResourceCargoState retains the explicitly declared source and destination
custodians for the body while SOURCE permission is admitted/exported. The common
death-resource adapter captures both addresses before the account can move, so
ordinary corpse-slot coverage can wait for/import/drop the actual buyer account.
It does not inspect TradeJob or create a second drop owner. Existing cargo cases
check both retained addresses before transfer, another actor's exclusion and
terminal removal. Focused quote/drop correction PASS31s in
build/trade-quote-drop-correction-20261117.log. Changed native validation requires
fresh R83 world/database; failed R82 is never migrated or reused on changed code.

R83 proved nonempty live quotations and both independent trade/finance owners
without the R82 persistence failure. Its initial buyer had 128 stored breads:
actual nutrition target29 was satisfied, so no wheat purchase was requested.
That is a legitimate economic refusal, not missing trade proof. The final pilot
basis therefore retains bread16 at each town (seller wheat768, buyer wheat0),
creating an ordinary finite baking shortage rather than forcing a job or quote.
R83 stopped normally at17:51:56, pending=0/JVM+ports0, all eight exit roots equal.
No delivered goods or MAIN adoption are claimed from it.

Static HOT/COLD review also found that a foreign source must enter the existing
body stock-input index at cargo admission, before its first carried account or
its private COLD preparation pin. ResourceCargoState.carriers supplies that
neutral derived relationship; terminal receipts remove it. This is separate
from exported-outbox busy pinning, so admission does not prevent ordinary HOT
birth for an idle carrier. Existing cargo cases check early participation,
absence of a premature busy pin and terminal cleanup. Preparation/price refusal
cursors now use the existing activity_trace trade-selection component.
Affected source/body-edge check PASS27s: build/trade-source-body-edge-20261117.log.
