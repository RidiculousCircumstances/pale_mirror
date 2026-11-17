# Intersettlement trade: accepted connected cut

User accepted 2026-11-17. Two geographic settlements, economically requested
fungible commodity, one existing personal stack, pedestrian transport, real
receipt and settlement. Independent Typed/Persistence owners and joint snapshots;
fresh worlds only. Hive, fleets and scheduler replacement remain excluded.

## Verified connected result

Mechanical candidate `ba7cca5a3c183a2e385f7bf7384fc76e1af9985e`.
R90 receipt: `build/trade-r90-20261117/evidence.json`. Fresh geographic seed140,
namespace `5faa0e28-a8a5-462e-9f43-888ac80e96ad`; finite buyer bread8/wheat0,
seller wheat768/bread16, buyer logs64/bandages4. No commercial decision, worker,
route, receipt or output was forced. Vanilla tick rate60 accelerated this cut;
it is not a normal20TPS latency or scale benchmark.

The economy selected 63 wheat at unit price1 with 131.6 transport opportunity
cost (including labour), reserved63 from treasury100 and appointed Owen Ash.
Actual outbound HOT→COLD departure used one incarnation, real COLD pickup and
inter-stock handoff retained the parcel, and return into HOT used incarnation2.
Physical warehouse receipt completed the first trade; treasury became37 with
its hold released. A later separate37 purchase had a new hold, not a retained
first-trade reservation.

Existing internal logistics carried exact `lot:trade-settlement-1-1-0` to the
bakery and supplied fuel. Confirmed HOT `STATION_RECIPE` at tick21510 consumed
that lot's63 wheat into21 bread (stock8→29). The complete18608-event capture
`67c594b1-0190-4805-8048-dc09aeafbae1` has zero sequence holes, JFR loss,
producer errors, duplicate or conflicting effects. Operator region stopped
with zero tickets/bodies; normal server stop had pending0. All eight compiled
roots matched their frozen hashes before further edits.

Separate dependency-valid R87 evidence proves actual source HOT pickup,
continuous HOT return/receipt/payment at20TPS, and paired checkpoint
`stop-1794940480-f3fe760d` capture/restore with the same63 carried goods and
held money. Source capture `2232ae9b-0ff2-41ef-b15f-010d9ccbf6ce` and return
capture `c689291a-2fcd-40c8-a124-bcef807fd104` are complete. The later R87
memory-overflow stop is not a valid latest checkpoint or baking result.
R90 did not repeat the unchanged persistence protocol solely for ceremony.
No graphical acceptance, every commodity or large population benchmark is claimed.

Connected repairs uncovered during this cut: root-replayed/cursor-completed
pedestrian reads must retire historical prefixes while preserving pending and
late-delivered facts; addressed stock operations need distinct trace references.
At HOT boundaries physical residency follows actual feet, including a footprint
still supported by the preceding voxel on a descending road. Contact values
retain observed overhang; current profile/geometry still validates support and
clearance. COLD index0 retains the departure pose until movement advances.
Focused memory/trace tests and geometry/negative/checkpoint tests passed without
raising the fact budget or weakening physical permission.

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

## Implementation and development evidence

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

Historical candidate basis before R87/R90 evidence: opt-in pilot trade_supply_input, geographic
profile r41/seed140, buyer wheat removed and logs64/bandages4 supplied, seller
wheat768. No quote, money, labour permission, work, path, delivery, payment or
bread result is forced. Main production launch never selects these pilot inputs.
Read-only `inspect trade <settlement>` and economy graph expose retained cargo,
actual treasury balance/hold/settlement and owner stages; activity_trace includes
cargo/finance receipts and attributes foreign pickups to their buyer's journey.
Checked-in live-owned-intersettlement-trade.json declares the ordinary client
observation; player-free hot_region/activity tracing follows the accepted
operator procedure. R87/R90 operator evidence is recorded above; the client scenario itself was not
run as a graphical acceptance claim.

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
That is a legitimate economic refusal, not missing trade proof. The intermediate pilot
basis therefore retained bread16 at each town (seller wheat768, buyer wheat0),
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

R84 showed bread16 was still above the actual reorder point14 (target29 with
500/1000 reorder ratio). Final native prerequisites therefore use buyerbread8
and sellerbread16. R85 also corrected the commercial cap to resourceExpense
(provisions), retaining labour in the make-or-buy comparison; R86 corrected
preview staffing to prefer the actual economically permitted eligible worker.
No quote/price/job was forced to obtain R87/R90 progress.

## Ordinary MAIN adoption

`build/main-trade-20261117/deployment-receipt.json`: ordinary service
`far-frontier-v3-live.service`, PID1439258,
invocation `59c1797d94ed46ca995b861e11126f03`, port25565.
Fresh `natural-trade-seed140-20261117` / `pm_main_trade_20261117`, namespace
`99187dce-9399-4423-a33f-22201cfa3181`, geographic profile r41/seed140.
Published/installed PM SHA512:
`770a91ac91d05fc6b7e3c0e9521254472fde369bb759e67ca837dfc5811f6a8c17010dd9749cfd5d35d921111cd40df93f7b578db05b723f602ff662028f76ad`.
Visuals artifact unchanged. The installed mechanical source is ba7cca above;
this documentation commit changes no compiled gameplay inputs.

The pack publisher verified181 indexed inputs and installer hashes. Closed
fresh bootstrap registered59 residents, actual stock/publications and both
trade owners; then normal stop pending0 captured paired checkpoint
`stop-1794945545-8e1e0395`. Ordinary startup restored that pair (PASS), reopened
unchanged ops/whitelist/access settings, registered the same namespace and
connected both internal-delivery and intersettlement-trade graph consumers.
Read-only deploy verifier passed against the current PID/port/world/hash/fresh
journal. No pilot inputs/flags, C2ME disabled, heap2–6GiB, service cap9GiB.
Observed ordinary service memory6.98GB; this is a deployment sample, not a scale
benchmark. Connect `100.100.78.29:25565`.

The initial ordinary observer saw a pre-restart latest.log before RCON opened;
its readiness now also requires a log timestamp from the current start.
This was a harness-only failed read, not a server crash. The ordinary retry
passed without another restart. Separate outer pack working-tree changes were
inherited and preserved; source changes are committed separately. No push.
