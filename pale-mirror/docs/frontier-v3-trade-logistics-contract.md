# Frontier v3 autonomous trade and logistics

Status: accepted target; steps1-3 have scoped implementation, steps4-5 remain.
The accepted 2026-10-13 [settlement market amendment](frontier-v3-settlement-market.md)
supersedes fixed-price and universal seller-delivery assumptions for current work.
Its implementation is in progress; historical receipts below keep their scope.
Accepted 2026-10-05. This is not full trade/product acceptance.
This contract extends [the player/system contract](frontier-v3-contract.md).
[PM-TRADE001](work-orders/PM-TRADE001-AUTONOMOUS-TRADE-01.md) owns implementation
sequencing; [execution semantics](frontier-v3-execution-semantics.md),
[domain relations](frontier-v3-domain-relations.md) and the engineering protocol
remain authoritative. Document approval is not code or native acceptance.

## Product goal and first content

Independent settlements and legal companies buy and sell real goods, pay from
their own accounts and transport identified cargo between declared receivers.
The player can understand the need, seller, buyer, price, carrier, destination,
delivery result and blocking reason. Neither a visit nor HOT activation starts
the economy; COLD continues the same retained obligations.

2026-10-09 accepted first stone cut: bread and stone, with finite exterior
quarries at six of twelve graybox settlements; the others procure stone into
a bounded construction reserve. One currency and existing authorized trade apply.
Actual stone-consuming construction/repair is later content, not this cut's gate.
The initial Minecraft
stone commodity is `minecraft:cobblestone`, matching ordinary stone drops;
this is a catalog choice, not a special case in matching or transport.
Bread retains its currently declared production recipe until separately changed.
No infinite quarry, invented consumer, invisible transfer or automatic money
creation is permitted to keep trade moving. Exhaustion, adequate stock and
insufficient funds can correctly stop new trade, with a readable explanation.

### Finite extraction and internal hauling — accepted 2026-10-09

A quarry is outside its home settlement's built footprint but explicitly belongs
to that settlement. Its authored finite three-dimensional deposit, safe access,
working faces, stock container and simple shelter/lighting form a readable open
quarry. Mining removes actual stone blocks and produces Minecraft cobblestone.
No regeneration, wheat growth cycle or invisible recurring resource issue.
Future underground layouts, coal and multiple ores reuse the same extraction
protocol; commodity/block definitions and safe-frontier policy supply differences.

The extraction owner owns known deposit state, depletion and permitted work
frontier, not bodies, navigation, resource balances or container slot identity.
Mining work selects and reserves accessible blocks using the shared work/UAE,
navigation, rate/modifier and block-extraction boundaries. An actual suitable
starter pickaxe is required; tool production and economic replacement are deferred.
Initial tool supply must be explicit, never manufactured on job resumption.

The settlement's extraction mandate is not a one-stack job. Confirmed unloading
keeps the same work identity, resident execution and exact tool and selects the
next available source. Carry capacity and hauling batch size are independent.
Each new extracted resource part has distinct lot/custody identities; previously
delivered or sold output cannot become new production. Depletion or explicit
mandate withdrawal ends work after actual cargo settlement and tool return;
temporary reservations, blocked access, hunger and storage pressure are waits.

A separately assigned hauler transfers accumulated material from the site
container to the home depot through existing item custody and logistics. Internal
delivery preserves public ownership and makes no commercial payment. Miner and
hauler are independent: a full site container stops new mining; a full depot
holds hauling. Capacity/stock changes reconsider the same work without erasing
prepared effects. Worker meal/interruption and continuation use common activities.

COLD depletes only declared known source blocks under exclusive authority; HOT
projects the current depletion, not historical mining replay. Loaded physical
custodians retain authority without a competing COLD writer. Player removal or
replacement is observed, cannot yield a second unit, and cannot be overwritten
by initial geometry or a stale extraction. Durable preparation/receipt and
recovery use the existing physical storage/effect protocol. Unclassified changes
keep an explicit local obligation, not an implicit global freeze.

Public stock targets/prices include cobblestone as ordinary catalog data.
Non-producers import to a finite reserve; producers retain their reserve and may
export actual surplus. A filled reserve legitimately stops procurement. This
cut does not promise an endless trading loop or implement a fake consumption sink.

## Single owners and dependency boundaries

### Owner-planned group purchases — 2026-12-09

For existing-stock group trade, the indicative BUY unit bid is price-discovery
advice, not a second veto over the accepted economic portfolio. A physically
qualified inquiry may enter comparison when some lot and its entire cash freight
are affordable. An inquiry alone grants no money, provisions or incoming goods.

Initial group admission requires the current exact selected offer and its
quantity/invoice, buyer/seller/organizer identities, transit duration, quote
validity and organizer approval, plus the accepted aggregate purchase budget.
Current buyer interest, independent seller consent, actual funds and ordinary
crew/cargo/provision admission remain required. Another seller's selection or
an item-level budget alone cannot authorize the proposed trip. Existing admitted
obligations continue under their retained contract, without re-running pricing.
Prospective output remains a separately bounded commercial proposal; this
amendment does not promise its production or waive its explicit price ceiling.

An unexpired supplier-approved delivery keeps its agreed goods price when the
public minimum ask falls. Republishing must retain the approved finite lot and
expiry; it cannot expand either. A higher minimum ask, changed participants,
physical requirements or trip expense requires fresh economic consent. Buyer
funding and the eventual invoice use the same firm terms. Stock-owner admission
and revocation of the exact provision commitment wake its waiting continuation
through the existing ready-work mechanism; an unrelated market tick is not a
required dependency. Exact finite-lot consent is not permission to dispatch any
smaller lot: fixed journey costs require reassessment after a quantity change.
Sourcing, money allocation and the per-unit contract use one rounded invoice,
including indivisible raw-unit freight; no monetary tolerance bypasses consent.


### Multi-storage participant boundary — R169, 2026-10-16

Economic identity is a legal party and its declared settlement, not a bootstrap
chest. Known counterparties identify parties and legal homes. The existing
resource ledger remains the only owner of title, custody and claims.

The participant adapter aggregates eligible warehouse stock, reservations and
incoming obligations across current declared storage, using the common storage
ownership/filter/lifecycle rules. A replacement or additional chest needs no
new economic participant. Retired or unavailable storage cannot back a new sale
or capacity admission. Inventory changes at any declared warehouse wake policy
review, including changes that make that warehouse unavailable.

Quotes name exact alternative storage locations. Alternatives share the same
participant demand, protected reserve and money; they do not multiply budgets.
Matching rechecks these on each immutable reservation draft. A trip carries one
exact source/receiver pair, selected among available endpoint pairs; quantities
and commodities can consolidate only within that pair. There is no multi-stop
route or invisible transfer between warehouses.

Accepted orders/contracts/shipments retain exact endpoints. Changed discovery,
filters or damage never silently retarget them or rewrite their legal owner.
The existing explicit cancellation/replacement/disposition protocols settle old
obligations. Retired service declarations remain resolvable for those protocols,
but cease creating new passage, parking or materialization restrictions.

The persistence shape intentionally changes (schema289). Historical test worlds
are not migrated or interpreted with an implicit depot fallback. Diagnostics
separate party/home identity, available aggregate stock and exact order/contract
locations. Implementation and verification status live in the R169 audit receipt.

| Owner | Responsibility | Must not own |
| --- | --- | --- |
| Settlement policy | Public needs, food reserves, public purchasing/export authority and budgets | Company stock or unilateral company sales |
| Company policy | Its own inputs, outputs, stock targets, quotes and authorized purchases | Public treasury or another participant's choices |
| Goods market | Match compatible authorized orders and retain accepted terms | Invent demand, price consent, resources or money |
| Trade contract | Commercial obligation, accepted quantity, price and disposition | Body movement or duplicate inventory |
| Logistics | Shipment, cargo allocation, crew, loading, journey and unloading | Price policy or implicit title transfer |
| Resource ledger | Quantities, economic owner, custody, allocations and title transfers | Market strategy or financial balances |
| Financial ledger | Accounts, available funds, reservations and settlement | Item custody or a parallel trading wallet |
| UAE/activity/navigation | Exact worker execution, interruption and physical motion | Commercial completion from position alone |
| Geometry/route knowledge | Known traversability, explicit ports and route facts | Task choice or trading permission |

Policies depend on bounded read-only views and explicit admission ports.
Common matching, logistics and settlement protocols consume typed capabilities,
not concrete bakery/quarry jobs, company purposes or ID prefixes. Closed
composition registers participant policies, receiver acceptance and production
capabilities; adding a commodity must not require editing the matcher or carrier.
Record names and interface shapes are implementation choices, not mandated classes.

### Current participant/production composition (Step3)

`GoodsParticipantPolicies` is the closed strategy composition. Policies consume
one participant's read-only stock, protected reserve, incoming obligations and
available funds. `GoodsOrderMatching` consumes independently authorized quotes;
`GoodsTradeStateSupport` commits through the sole stock/financial/capacity owners.
`GoodsShipmentPlanning` delegates actual carriage to the existing Shipment/UAE
protocol. Neither policy nor matcher writes bodies or another inventory.

`ProductionRights` explicitly distinguishes buyer-owned public manufacturing
from company own-account manufacturing. The company proposes use of its own
input and pays its worker; settlement operations arbitrate access to shared
machinery/workforce. `CompanyBakeryPlanning` submits to the same bakery admission,
station processing, item custody, navigation and completion path. It does not
create a second production engine. Own-account production neither issues a
public manufacturing invoice nor pays the worker twice. Output retains the
declared input owner's title; placing company bread in a public depot does not
make it public food. An authorized goods acceptance is required.

Production rights currently declare the participant's home depot. Current
autonomous stock accounting uses fungible lots. On fresh bootstrap every public
settlement knows every other public settlement's exact market address. This
replaces the former settlement-ID chain; it is not a claim of geographically
adjacent settlements, diplomacy AI, permission to take remote stock, or a route.
Company introductions remain explicit. Persisted acquaintance is not silently
rewritten during recovery; this default is established by fresh-world bootstrap.
Actual routes still require the shared known geometry. Route-risk valuation and
the bread/stone complementary content remain subsequent work, not Step3 evidence.

Ruleset `frontier-v3-production-r12` / ruleset schema14 hashes the commodity
catalogs, prices, stock targets and review/search limits. Current defaults are a
400-tick fallback review, 24,000-tick quote lifetime, at most64-unit autonomous
batches and64 compatible-pair examinations per review. The commercial core still
supports larger obligations/partial shipments; a policy batch is not its limit.
Public bread target is the greater of four units per living resident and the
existing needs-system protected reserve. Both policies target64 wheat; public
bread quotes use minimum2/maximum3, company bread minimum2/maximum2, wheat1/1.
These are catalog data, not branches inside matching or logistics.

Producer-authored stock changes, bakery deliveries, new quotes and accepted
goods wake the relevant participants through `GoodsParticipantWakeup`.
Notifications only invalidate decisions; owners reread current authority before
acting. The periodic fallback also handles expiry and otherwise missed changes.
No arbitrary world-wide event scan or new permanent per-stock polling loop is
introduced. Current fresh-world canonical schema254 persists participant
knowledge/review receipts and production rights in snapshots/WAL; prior
disposable schemas are rejected rather than silently reconstructed.

Read-only `diagnose process <participant-id>` exposes policy/decision, owned and
unclaimed stock, protected minimum, incoming quantities, available funds, known
counterparties, next scheduled review, orders, contracts and linked shipment IDs.
The shipment diagnostic owns the deeper physical journey/cargo detail.

Company residence, founder and settlement membership are relationships, not
permission to spend another account or infer ownership. Each durable participant,
contract, shipment, endpoint and capability carries a complete explicit nominal
identity. Continuation retains exact relationships rather than rediscovering them.

## Resource rights and production

Economic owner, physical holder and reserved claimant are independent dimensions.
A company may own goods inside a settlement container; the container owner does
not thereby own its contents. Carriage by a worker, station or cargo account
does not sell the goods. Interchangeable stacks can split, merge and change slots
through the existing fungible-resource reconciliation mechanism.

Production admission declares the input owner, output owner and destination.
Contract manufacturing consumes the buyer's input and returns the buyer's output
for a service fee. Own-account production uses company input and yields company
output. The selected recipe validates its declared ownership mode; a general
coordinator may not infer it from job kind. Existing public stock stays public
unless an explicit authorized transaction transfers it.

The current production work-order market and the goods market have different
obligations: purchasing a manufacturing service is not purchasing already-owned
goods. They share the resource and financial ledgers, not duplicate claims or
ambiguous order IDs. Public food procurement must make acquired bread available
to the existing feeding system; company reserves are not falsely advertised as
publicly available meals.

## Autonomous orders and matching

R165 calculation boundary: quote matching does not request a full navigation
path. Batched procurement ranks immutable candidate drafts using the shared
regional connectivity/distance estimate; only the selected alternative enters
exact logistics preflight. A pending route is not an infeasible crew or load.
Confirmed infeasibility may select a smaller dispatchable load or another offer,
but pending selected preparation does not fan out full-trip searches over all
quotes. Final admission still proves actual crew profiles, access, full outward
and return food needs, custody, funds and receiving capacity before publishing
reservations and the mission together. Approximate duration ranks offers only;
it neither grants movement nor guarantees a delivery deadline.

A buy order retains exact buyer, commodity, quantity, maximum delivered unit
price/total budget, receiving endpoint, purpose and expiry. A sell order retains
exact seller, commodity, authorized unclaimed quantity, minimum delivered price,
source endpoint and expiry. All quantities/prices use checked bounded integer
or existing fixed-point arithmetic, never floating money or ordinal wire tags.

The participant owns consent. A matcher cannot raise a buyer's ceiling, lower
a seller's floor or commandeer protected food stock. Fixed profiles use configured
limits; adaptive participant pricing follows the R196 boundary below.
Known counterparties, diplomacy, lawful access, endpoint capability, available
capacity and known reachability constrain eligibility. No omniscient stock scan
creates knowledge for a settlement or company.

Matching is deterministic, bounded and fair within declared policy. Compatible
orders establish one immutable contract at an agreed price within both limits.
Admission reserves exact seller-owned quantities, buyer funds and feasible
receiving capacity through their existing owners in one canonical transition.
Orders cannot overcommit the same stock, funds or capacity across contracts.
One contract may require several bounded shipments; neither a Minecraft stack
nor the old 64-unit supply record defines the commercial quantity limit.
Order expiry affects only unmatched quantity, not already accepted contract
terms. Receiving-capacity reservation is not a promise that a player cannot
change the container; later loss of capacity has an explicit delivery disposition.

### Economic quotation and procurement — R197, 2026-10-20

The elapsed-unsold discount and completed-receipt percentage markup are retired,
including their persisted counter and percentage coefficient. A review publishes
its calculated target directly; there is no rate-of-change limiter. The existing
review cadence bounds calculation cost, not the size of a price adjustment.

GoodsMarketDemand gathers mutually known live BUY orders, current net needs,
commodity-specific procurement funding, eligible storage and competing SELL stock.
Alternative warehouse quotes reuse one buyer purse/quantity and one competing
supplier pool. Shared ProcurementTravelForecast/GoodsTransportValuation supply
provisional freight; no route search is introduced. GoodsDispatchAdvice applies
the same deadline/consolidation policy to standalone price advice and actual
trip admission. Advice does not assume that a safe-to-wait order departs now.

Pure SellerPriceDiscovery compares the retained ask, funded buyer limits,
full-lot affordability and competitive delivered-price breakpoints. Competition
is compared after freight; one fixed-point money quantum permits a strictly
better offer without an arbitrary percentage. Bounded deterministic allocation
estimates net proceeds over the owner-declared retained stock value under finite
surplus, quoted demand and funding. Equal gain/volume retains the quote; a
break-even exchange can beat an unfillable old ask. No demand causes no timed
discount, but a changed retained value can invalidate an old loss-making ask.
This is a static, greedy response to visible quotes, not an exact equilibrium
solver or a guarantee that logistics or competing buyers will leave that sale
available. Exact admission remains authoritative. Only already saleable stock
is considered; production quantity and protected local needs remain owned by
economic/supply planning, not this pricing helper.

GoodsEconomicPricing supplies ResourceEconomicValue from declared capabilities,
current acquisition offers and recipe substitution value (output less other
inputs and labour). A historically cheap input is not an available supplier
that can displace real local production. Historical prices remain observations,
not the sole ceiling on acquisition. Feasible own-production alternatives and
the commodity funding owner still constrain purchases.

R202 clarification: reserve coverage and dated shortage are different facts.
Dispatch uses the same dated incoming coverage; an undated or late shipment
cannot suppress a current consumption gap downstream of planning. Seller price
advice retains fixed freight and the dispatch owner's minimum viable quantity;
an affordable fractional lot is not automatically a dispatchable trip.
Untimed incoming goods or work promises cannot suppress a shortage before their
availability is established. Cash advice prices the actual quantity, paying fixed
freight once per quoted physical lot; restart and whole-horizon budgets have
independent quantity-aware costs. Affordable late recovery remains eligible when
timely supply is unaffordable, without moving the need's deadline. Warehouse stock
pools stay distinct, duplicate quotes of the same pool do not multiply goods, and
one-carrier advice is bounded by an executable parcel. Provisional arrival uses the
shared itinerary milestone and existing journey margin, not an extra invented day.

Optional saleable stock and new production have separate value decisions: under
a forecast cash deficit, a replacement/manufacturing cost is not a hard floor
against positive proceeds from existing surplus. Protected local stocks remain
unavailable for sale; additional production retains its profitability check.
Unbacked hypothetical production does not reserve shared export capacity.
When a selected import portfolio is underfunded, the bounded planner also compares
own production against the same real treasury and dated needs, accepting it only
without worse urgent coverage or checkpoint cash flow. This is not an exhaustive
portfolio optimizer or an equilibrium guarantee; conditional sales/receivables
remain non-spendable until their actual financial settlement.

The organizer compares captured stay-home/trip alternatives using bounded local
batch trials under the [current planning contract](economy-planning.md). Both
use the same prices, capture and horizon through preparation, crew return and
replenishment. Loading, protected meal deadlines and backing for quoted export
receipts stay hard; ordinary household forecasts are revisable. A compatible
incumbent is a checked fallback, not a frozen arbitrary household allocation.
A household quantity improvement does not bypass economic costs. Completion of
the finite local comparison, rather than proof of a global optimum, allows an
ordinary choice or refusal. Unknown feasibility grants no executable programme.

Finite service values are explicit initial policy: at least catalogue reference,
with catalogue recipe ingredients/heat plus declared productive labour as the
technology anchor; proportional unmet demand adds at most one more anchor.
Freeze the values before comparing alternatives and cap service by real need.
Treasury, current supplier asks and speculative mining opening costs do not set
these values. This policy is not a claim of calibrated equilibrium prices.
The objective adds capped service and forecast cash, then subtracts selected
cumulative owned production-input use, productive labour and operating/wear
expense. Prefixes charge shared opening work once. New purchase sources retain
provenance and are paid by invoice, not again as owned inputs. Finished surplus
requires no fictional replacement. Foreign carrier labour is not buyer labour;
agreed freight remains in the invoice. Nominal journey estimates stay diagnostic.

Time refinement is separate from value; all work uses the existing bounded
forecast continuation. A compact event-model optimum is not a global refusal:
use an optimistic material bound and retained bounded expansion, preserving useful
plans when incomplete. Project the selected witness through ordinary workplace
assembly, retaining export backing; do not run a second household maximization.
Material diagnostics conserve owned/purchased/produced flows against production
use, consumer allocations and remainder. Consumer allocation and provision LOAD
are not proof of actual eating/destruction. Do not fabricate returning unused food.
Forecast cash never grants spending authority. FEASIBLE comparisons are executable
advice, not a proof of globally optimal counterfactual or investment selection.

Foreign DEFERRED selections are conditional preparation intentions in the
buyer/organizer handshake, not dated stock or an executable import. Applying the
common rule to READY foreign supplies preserves those separate intentions.
READY purchases compare actual invoice and dated goods without allocating the
foreign carrier's labour or rations to the buyer. DEFERRED intentions use only a
private conditional valuation, remain funded within residual current cash and
never publish hypothetical stock, production or food capacity. UNKNOWN preserves
a qualified intention; only a proved refusal withdraws it. Before adoption and
peer publication, requote a matching foreign DEFERRED wish within its old quantity
and invoice ceilings and residual current cash. It remains DEFERRED even when the
organizer becomes ready. Withdrawal or repricing of a wish does not invalidate
independent domestic work. Actual READY purchases and selected transport/export
terms remain strict. Global peer wishes trigger reconsideration; a chosen stock
delivery separately validates its actual buyer's still-current request.
Linked and resumed exchanges use the same finite comparison. Prospective paid
cargo retains purchase provenance, so its invoice and raw input value cannot both
be charged. Common existing receivables do not improve only one alternative.
Linked pre-arrival household food floors constrain the same full dated programme;
only its first physically executable obligation is published. Later purchase
still needs actual settlement, fresh quotation and ordinary owner admission.

For reproducible stock, retention uses the cheaper of current production
opportunity cost and an available delivered replacement. This is a participant
reservation value, not a global commodity minimum or a debit for fictional
wages. Where no production capability exists, existing stock may be liquidated
without an invented cost floor. A sale below local reproduction cost does not
authorize new export production at that loss: export selection uses the same
sourcing opportunity costs and compares net contribution per worker tick.
This supersedes the previous rule permitting new exports at any positive
material margin regardless of sourcing opportunity cost. Domestic essential
production remains supply-owned, not dependent on export profitability.

Forecast procurement budgets include fixed trip resource expense for the actual
affordable quantity, separately from comparative labour value. It is still
advice; buyer collection consumes owned provisions rather than a second freight
cash debit. Once actual crew/itinerary costs are available, trip selection
compares the corrected candidate against alternatives again before admission.
Repricing cannot change a contract already admitted: withdraw/requote only the
uncommitted remainder, retaining old order terms, custody and escrow until
acceptance/cancellation. Completed acceptance alone records payment/history.
Schema296 is unchanged in R197; existing contracts and worlds can recover.
No perpetual solvency, long-term balance or native client acceptance is implied.

### Protected source stock and unshipped commitments

The participant's protected minimum is not merely a filter on new quotes.
Commercial reservation admission independently rejects an allocation that would
spend that minimum, even when matching is bypassed. The current public food
policy supplies the minimum through its bounded stock view; the market does not
inspect hunger activities, concrete production jobs or commodity-specific recipes.
Commercial admission reserves the buyer's actual payment, not a fixed seller
expedition cash threshold. A same-container title transfer needs no expedition.
The separate expedition owner proves staff, actual round-trip provisions,
routes and transport capacity before departure. A fully provisioned itinerary
can depart cashless; lack of optional replenishment money cannot cancel its
commercial promise or suppress a logistics opportunity.

Each ordinary participant review first reassesses its exact unshipped source
allocations before publishing quotes or dispatching. If unclaimed source stock
falls below the participant's protected minimum, safe whole allocations are
withdrawn deterministically until that minimum is restored or no eligible claim
remains. The active withdrawal reason is `LOCAL_RESERVE_REQUIRED`.
`DISPATCH_UNFUNDED` remains a historical receipt tag, not an active source-stock
policy. Transport funding and supply feasibility belong to expedition admission.
One review releases at most64 allocations; remaining work uses the existing
review clock, not a new per-frame loop. Quote expiry still does not cancel an
accepted contract.

Withdrawal is one commercial transition: the resource ledger releases the exact
claim, the financial ledger releases the corresponding buyer hold, and the
contract records an unfulfilled disposition. It changes neither resource amount,
title nor monetary balances and never claims delivery/payment. Current HOT
bindings preserve physical slots, lots/counts and authority epochs; unresolved
source replicas, wrong epochs, delegated shipments and possibly applied effects
are ineligible. Cancellation cannot erase a transport obligation. Source-stock
invalidation wakes waiting activities through the existing addressed scheduler;
the freed buyer funds notify the buyer's normal participant review. Diagnostics
expose withdrawn quantity and reason separately from accepted/fulfilled goods.

Distance, risk, known route quality and estimated duration inform selection.
Risk is not an automatic cash sink. Actual delivery charges, if present, are
declared contract terms and accounted payments. First scope uses seller-arranged
delivery and a delivered price; a separately priced carrier market is deferred.

### Journey pricing and closed transport retention — R189, 2026-10-18

This amendment supersedes the earlier single delivered-price field. An accepted
contract retains merchandise unit price and delivery unit price separately.
The seller's merchandise ask remains exact; their sum cannot exceed the buyer's
authorized delivered-price ceiling or procurement funds. Seller delivery quotes
the journey's expected material expense, distributed over compatible cargo;
buyer collection has no seller delivery charge. Internal labour is valued for
selection under the existing sourcing policy, not converted into resident wages
or a second money debit. The current material expense is forecast travel food,
using the provisioning duration, real selected human roster/metabolism and
market valuation of the selected food. There is no invented animal upkeep,
road toll, carrier wage or fixed cash tax for an unimplemented obligation.

Regional estimates rank candidates before exact logistics preparation. Final
pricing uses the selected journey and roster, then rebuilds the unpublished
reservation draft. Preliminary matching leaves monetary room for delivery;
no committed contract is repriced. A rejected quote publishes neither stock
claims nor money holds. This is bounded quote selection, not an optimal future
multi-stop vehicle-routing solver. Small urgent trips still require mutual
consent and funds; urgency does not waive cost. A preferred lot is not a ban on
the only useful smaller shipment.

One financial reservation covers goods plus the agreed freight portion. Actual
accepted quantity settles both exactly once, including partial delivery and
restart; unfulfilled quantities release both. Per-unit micro-currency rounding
belongs to the accepted quote. Completed-sale history retains both terms:
market commodity reference prices use merchandise only, while financial reports
show the entire paid amount. No freight inflation feeds commodity price history.
Snapshot schema293 and the explicit contract wire grammar reject older shapes;
the test world must be recreated for this schema change, not heuristically read.

Shipment records are executable obligations, not commercial history. The shared
shipment lifecycle retires an independent terminal record only after reception,
pending physical effects, movements and current/suspended execution references
are closed. The reducer validates that same barrier, not only the caller.
Mission-owned parcels remain until their mission's atomic return/retirement.
Bounded common maintenance also collects safe old records whose old progress
schedule was already cancelled, before retention can block new trade/hauling.
It does not erase commercial receipts, alter balances/custody, raise a capacity
ceiling or repeatedly poll unloaded parcels during a mission's return.

## Delivery, acceptance and payment

The causal chain is:

`authorized orders -> reserved contract -> allocated shipment -> load -> travel
-> receiver acceptance -> resource title + payment -> terminal commercial result`

Shipment completion and crew return are separate. A paid accepted delivery does
not wait for the courier to return; crew turnover/return uses normal activities.
Logistics may also carry a non-commercial authorized transfer, using the same
receiver/loading/journey interfaces but without fabricating a sale.

Goods stay seller-owned in transit. At the receiving endpoint, independent
quantity/custody evidence and the declared acceptance capability produce an
exact versioned receipt. A physical deposit alone does not grant the buyer
unreserved use while acceptance is unresolved. The canonical acceptance commit
atomically records the receipt, transfers ownership of the accepted portion,
settles its price and updates remaining goods/funds/capacity reservations.
Partial transfer splits lot rights without retitling an unsold remainder.
The same receipt cannot transfer or pay twice, including after restart.

This atomicity is canonical, not a claim that Minecraft chunk/container saves
and WAL are one database transaction. A prepared physical step, its captured
epochs and applied/unapplied/ambiguous evidence use the existing persistence and
reconciliation protocol. Applied effects must settle before cancellation frees
their obligation. Missing evidence never becomes inferred delivery or loss.

Full or inaccessible receiver, stale offer, player withdrawal, damaged route,
interruption, partial acceptance, cargo loss and refusal have explicit local
dispositions. Pay only accepted quantities; retain unaccepted surviving goods
under seller ownership. Return/reoffer/cancellation needs an authorized policy,
not an implicit fallback. Release only positively unspent/unapplied reservations;
an uncertain physical effect keeps its exact obligation. Real loss is recorded
once with cause and quantity, not minted back into seller stock.

## Routes, bodies and HOT/COLD

### Shared groups and transport missions (implemented 2026-10-06; native acceptance open)

A domain UnitGroup is separate from the technical ActorExecutionGroup declaration.
It owns exact roster/roles, formation and rendezvous progress, never actor bodies,
resource totals, title or commercial outcomes. Mission-specific policy enters
generic coordination through a closed typed mission port. No generic coordinator
may inspect shipment, combat or expedition internals. Other mission kinds are
added by explicit capability registration, not ID/type inference.

TransportMission owns assembly/loading, outbound journey, unloading and return.
Shipment retains its authorized allocation and exact physical carrier delegation;
it does not own group formation or return. Initial participant roles are carriers
and optional non-combat guides; an escort role is representable but armed escort
tactics are not claimed. The initial pedestrian provider uses a column whose
stations lie on a known legal three-dimensional path. Continuous regional legs
use a shared pace and a leaderless elastic cohesion envelope; intermediate
navigation checkpoints are not group stop/wait frames. Short final legs use distinct reachable known assembly positions;
they cannot wait forever merely because a path is shorter than a full column.
Authored endpoint service boundaries remain separate from assembly space; the
selected three-dimensional rendezvous is persisted at admission. Slow or
interrupted participants are awaited rather than teleported.
The accepted continuous-pace correction (2026-10-08) separates ordinary elastic
lag from a hard formation hold. The mission port supplies spacing, maximum
stretch and calibrated ticks per route edge; the generic group owner derives a
positive distance pace from current continuous HOT observations. The navigator
alone converts it to native movement units, caps it by the body's capability and
updates an accepted path's speed without replacing the goal, path or UAE.
No physical attribute is overwritten. COLD keeps sparse legal intervals at the
same declared base pace; local HOT avoidance and settling remain physical facts,
not exact trajectory parity. A genuinely exceeded hard envelope holds the
advancing participant and resumes only after returning within half normal
spacing. That hysteresis is ephemeral steering memory fenced by exact
actuation/order, never a new durable pose, leader or group clock. Intermediate
route hints preserve momentum and install their successor in the same refresh;
only the real final station may complete the order and brake the body. Read-only
diagnostics expose requested pace and native movement calibration. This paragraph
specifies the correction, not a measured smoothness/TPS or full-trip acceptance.
Every member moves through the common navigator/UAE. Self-care can interrupt at
an acknowledged safe checkpoint; mission continuation uses the actual position.
Roster reservation is not unfinished labour: a vacant participant may eat while
waiting, and other work cannot steal that reserved participant. Stable explicit
mission/role/activity tags and exact current epochs are checked before mutation
and recovery. Completed group, mission and delegated shipment records retire
atomically after actual return and cargo/receipt closure, with their schedules.

Current implementation preserves exact one-carrier shipment custody
behind its delegation. Multiple declared shipments may share one mission/roster;
one large allocation is not yet distributed over multiple carrier accounts.
Shipping receipts/payment complete independently of the crew's return. Completed
missions, groups and transport references need bounded reference-closed retirement.
Mobile animal containers reuse the resource custody ledger; future vehicles and rail are a
distinct route/execution capability, not a pedestrian formation in disguise.

### Expedition provisioning adoption (2026-10-07)

The accepted nine-point cut is
[PM-EXPEDITION-PROVISIONING-20261007](work-orders/PM-EXPEDITION-PROVISIONING-20261007.md).
`UnitInventory` derives portable quantities from the existing resource ledger;
slot placement is presentation, never item identity or a second stock store.
`ExpeditionSupplyLoad` retains forecast and exact loading obligations. Only the
common custody receipt completes them. Forecasts use actual roster, nutrition,
metabolism, route duration, work and margin, and are rechecked at departure.
Cargo plus provisions determine walking versus an available finite transport
asset; distance alone is not a mode switch.

`TransportFleet` owns capacity/home/reservation, while actor/body owners own
life/pose and resource owners own the animal's actual chest contents. The
schema17 candidate bootstraps one identified chest donkey per settlement.
Merchandise and food coexist in its 15 cargo slots with separate allocations.
The saddle is not a cargo slot. Returning releases the asset, not its identity;
death cannot mint a replacement or teleport its stock back home.

Nutrition consumes personal stock independently of the mission. The mission
policy owns local rest, refill and itinerary decisions through typed group
ports; no hungry participant independently routes home. Shared food reaches a
personal slot through a retained `UnitResourceTransfer` before an ordinary meal.
Personal stock excludes cargo still held by a work owner, including unclaimed
recipe output awaiting delivery. Shared `ActorCarryCapabilities` declares that
custody; nutrition does not inspect bakery/harvest/shipment phases or treat a
spent input claim as permission to consume the job's output.
Foreign refill has seller consent and a `GoodsSpotPurchase` paid from a finite
sender treasury hold, not a resident wallet. Receipt changes title/payment once;
unused budget is released by exact mission retirement. Refill at the receiving
depot follows cargo unloading so two purposes cannot deadlock their own access.
Spatial clearance remains a separate common movement, retaining caller UAE.

Funding correction accepted 2026-10-11: `ExpeditionFundingPolicy` distinguishes
mandatory itinerary purchase costs from optional contingency; mandatory costs
must be fully funded, and optional money is capped by actual unreserved treasury
funds. `ExpeditionFundingAuthority` owns the current transport policy and the
mission owner reserves the resulting amount in the existing financial ledger.
Current itineraries require real provisions for the entire outward/return route,
work time and safety margin; no mandatory en-route purchase itinerary is generated
yet. Consequently their required purchase cost is zero, including when optional
cash is unavailable. No food shortage is waived, no credit is minted and a foreign
supplier never provides free food. Planned-purchase itineraries require an explicit
durable purchase-cost declaration before they may use a nonzero mandatory amount.

Cancellation of a journey is explicit STOP/PAUSED, never a fabricated arrival.
Only living members participate in new formation/readiness; historical roster
identity remains. Surviving members return after accounted cargo loss, while
all-dead closure cannot claim that anyone reached home. Prepared or ambiguous
physical effects retain their exact owner until physical reconciliation.
If humans die but the identified autonomous carrier survives, recalculation has
zero human food requirements; it retains that actual carrier's cargo/capacity,
not a fictitious replacement eater. No surviving carrier means no departure.

Leaderless cohesion consumes a read-only `ActorPositionView`. COLD positions come
from the retained timed movement; HOT positions come from indexed, current,
execution-ready physical incarnations, falling back to canonical observation
when no current body can be read. A durable pose checkpoint is not a live peer
position. This port cannot award arrival or write poses/resources, and introduces
no per-frame WAL. Shared native traffic observes size-offset Minecraft path-node
volumes; the final station has independent exact-support/collision and centering
checks. Wide animals do not acquire a second path engine or an impossible
one-block-footprint arrival requirement.

The group supplies its accepted regional route as an advisory hint to common
known navigation. A supported suffix/adjacent rejoin is validated and reused;
each elastic COLD slice must not restart a whole regional search or turn
calculation latency into artificial journey duration. Changed terrain invalidates
the hint and invokes the same shared planner. Only timed movement and observed
arrival advance the actual body/goal; a hint remains geometry, not authority.

Goods endpoints use the depot plan's explicit exterior loading surface rather
than a narrow human doorway station. This is one common freight port for all
cargo, not animal-specific pathfinding. Prepared storage handoff settlement
validates the exact retained intent and full physical post-layout; it does not
re-admit capacity against its own destination reservation. New/COLD transfers
still pass capacity admission, and every inventory update rejects new overcommit.

Newly authorized successor bodies initialize attached storage through the same
reference-container owner inside private-body initialization. Only the exact
controller-admitted PREPARED incarnation can request that projection. A durable
container write fence precedes stamping/writing; actual post-admission slots
confirm it. The empty successor is not foreign live inventory, nor permission
to respawn a lost animal. Existing indexed bodies still require exact retained
physical evidence. Asynchronous endpoint calculation wakes loading, unloading
and refill through the typed mission port, not periodic retry alone.

Current source evidence includes registered walking/animal delivery and return,
actual shared-to-personal consumption, paid foreign receipt, checkpoint recovery,
and accounted animal loss with surviving return. Functional native acceptance
passed in `build/frontier-v3-scenarios/expedition-native-18.json` on2026-10-07:
the checked-in `disposable-expedition-provisioning-restart.json` story completed
28 actions, actual loading/motion, HOT/COLD, graceful recovery, local food,
independent receipt/payment, return and exact animal/budget release. The source
digest and artifact identity are recorded in the continuity handoff. Source schema262/envelope106 is
fresh-world-only. That receipt used defaults `frontier-v3-production-r14` and
`frontier-v3-trade-playtest-r3`, ruleset schema17. The opt-in expedition
fixture changes only finite initial stocks, personal capacity and need clocks;
it does not supply completed missions or outcomes. Live/human release remains
pending; the unchanged live server does not have this cut. The terminal screenshot
is sky-only: the client entity oracle passed, but this image is not clean visual
acceptance. Do not claim a completed visual/human review from semantic predicates.

2026-10-08 source balance defaults are `frontier-v3-production-r15`,
`frontier-v3-trade-playtest-r4` and fixture `frontier-v3-expedition-candidate-r2`.
Caravan base pace changes from20 to15 ticks per route block (+33% speed,
25% shorter unimpeded travel). HOT cohesion, COLD travel and supply forecasting
consume that same mission policy; terrain/following can reduce realized pace.
Formation limits, capacities, farmer timing and rules schema17 are unchanged.
Previous selectors/digests remain installed, so existing worlds are not silently
retuned. This is source WIP, not deployment. Forty-six focused checks pass;
native HOT pack motion and same-saved-world paid delivery/return are observed.
The original full expedition test failed because its retained-contract counter
was already retired; its terminal saved-world subset passed. Corrected future
scenarios use paired settlement balances and released reservations, not a
transient retained contract. The run also exposed a separate bakery release
conflict on unrelated offhand inventory, which remains unfixed. Exact receipts
and limits: `frontier-v3-hot-cold-observation-20261008.json`.

Focused canonical queue verification covers multi-member outbound/delivery/return,
forged/stale roster/goal evidence, current-format in-flight checkpoint recovery
and non-flat legal formation. Individual movement and meal regression suites
also pass. Native18 covers HOT/COLD/graceful continuity; native blocked-member
injection and polished visual formation review are not part of that receipt.
This does not claim completion of armed escort or rail content.

Trade-route selection chooses a known endpoint-to-endpoint economic journey.
The shared navigator chooses local pedestrian motion; callers provide semantic
goals and constraints, never their own obstacle set or movement actuator.
Existing common geometry provides explicit supported surfaces and facility ports.
Rail/carrier capabilities remain distinct from pedestrian capabilities.

Shipment owns exact cargo allocation and carrier delegation. UnitGroup owns the
cohesive roster/roles and formation; TransportMission owns its delivery/return
workflow. None owns a second actor position/body registry. Crew members enter
UAE through their registered activity capability.
Their interrupted civilian work follows its own resource-safe checkpoint.
Mandatory escort count is policy, not a hidden hard-coded two-guard requirement.
First scope may use an unescorted legal graybox corridor. Future escort missions
reference the exact shipment and real guards; tactics belongs to combat, not trade.

COLD uses retained known geometry and event-time journey/progress boundaries,
without unloaded-world reads, per-frame durable movement history or a second
writer for a physically held body/cargo. HOT preserves the same shipment and
uses current physical facts. Activation projects current state rather than
replaying missed commercial or movement history in front of the player.
Mixed HOT/COLD crew/cargo custody, drain and recovery must be adopted explicitly;
the old supply family's historical checks do not prove this new flow.

## Observability, bounds and acceptance

### Dated economic assessments and cash reporting (R198)

`GoodsParticipantView.observe` reads stock, custody and available money; it does
not run economic planning. `GoodsParticipantAssessment` evaluates an explicit
immutable world state at the caller's simulation instant. Collected
`SettlementSupplyFacts` are reused by sourcing, production valuation and
diagnostics. Quote expiry and accrued nutritional needs use that instant,
not the latest participant review or the original deadline of delayed work.
Nutrition supplies a read-only projection using retained resident characteristics;
forecasting never changes residents or removes modifiers. Retained observation
and a dated demand forecast are distinct APIs, and all economic decisions share
the same dated reserve basis.

Domestic source selection and funding are evaluated once. Conditional export
advice augments that result without repeating the domestic solver. A buyer's
domestic funding envelope may be consulted by another seller; the buyer's full
export plan must not be recursively requested. Price advice and conditional
export production share current buyer demand, per-commodity funding and
provisional freight/dispatch advice. Alternative warehouses must not multiply
the same buyer's demand or treasury. A stale buyer bid does not hide a current
seller offer from make-or-buy evaluation. Advice grants no resource, worker,
payment or delivery authority; exact admission remains contract/logistics-owned.

Acquisition-price advice amortizes fixed freight only over a quantity that the
commodity's current cash envelope can cover, including that freight. Stock
replacement valuation remains distinct from an actual funded purchase quote.
A fully quoted, affordable production restart remains financially backed even
when its inputs cannot arrive before an already imminent consumption deadline.
Prefer timely quotes when available; otherwise price actual late recovery.
This does not move the deadline, create incoming stock or promise timely output.
Source selection, trip admission and delivery still own their timing proofs.

Each financial account retains constant-size opening balance, received and paid
totals since registration. Only actual ledger transfers change turnover;
reservations, budget resizing and conditional export revenue do not. Recovery
checks `opening + received - paid = balance`. These are cash-flow totals, not
profit or a complete commodity trade history. Read-only reports distinguish
actual cash, payment holds, unused mission budgets and available commitment
capacity, and identify bounded sourcing inputs and omitted entries explicitly.
State schema297 introduces the counters; old test worlds are rejected rather
than assigning fabricated historical turnover. Verification/deployment status
belongs to the continuity ledger, not this contract.

Read-only diagnostics join participant -> order -> contract -> allocations/funds
-> shipment -> actors/cargo -> receiver receipt -> payment. Every wait/failure
names its exact owner, blocking operand, cause, expected condition and next due
review in simulation ticks. Presentation distinguishes stock, reserved stock,
available public food and a pending delivery. Developer order commands enter
normal admission; they cannot manufacture a successful outcome or repair state.

Changes to stock, funds, route or receiver availability wake the relevant owner;
bounded fallback reviews handle missed/expired knowledge, not a full-world scan
each tick. Ruleset bounds cover open orders/contracts/shipments, lot allocations,
path queries and terminal retention. Terminal records compact only after reference
closure and outstanding physical/custody/financial obligations are settled.

First acceptance is a real two-settlement bread/stone trading loop with witnessed
production, cargo, receiver stock and conserved money; unchanged farming/feeding
continues. Negative/recovery coverage addresses overcommit, blocked/full receiver,
partial/lost cargo, stale/duplicate acceptance and restart at a physical boundary.
Use focused existing coverage and one relevant checked-in native causal scenario
with semantic camera evidence before claiming repeatable visual acceptance.
No repeated broad matrix or timing-speedup proof is created by this contract.

Out of scope: taxes/dividends, credit expansion, theft/crime, dynamic exchange,
share ownership, full combat escorts, generic construction AI and porting the
entire Python economy. Historical reference behavior informs requirements only;
v3 must not depend on Python, v2 or `frontier.reference` at runtime or admission.

### Finite service procurement (R273)

The economic owner distinguishes direct selected uses from inventory buffers and
adds upstream recipe requirements without spending the same forecast unit twice.
Recovery quantities use the resolved replenishment lead. Dispatch accounts for
current stock, dated deliveries and secured local output; stale net urgency must
not grow when stock arrives. Explicit finite/recurring continuity follows accepted
needs and selected production dependencies. A dated finite need waits for its
route/review service window or shares an otherwise justified manifest; merely
matching its entire tiny requirement does not justify an early dedicated trip.
Due/late useful partial recovery and undated explicit stocking remain possible.
No fixed commodity minimum, waived cost or rewriting of admitted cargo follows.
