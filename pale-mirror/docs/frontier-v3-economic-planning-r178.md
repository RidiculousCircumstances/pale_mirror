# R178 — settlement economic planning

## R194 — unblock food provision after dynamic farming (2026-10-19)

Confirmed R193 snapshot425044 had no food/grain SELL orders in any settlement,
while all12 had food/grain deficits. Redwillow had128.14 spendable money but its
planned recovery chain assigned all spending to wheat and zero to direct bread.
Existing fertile fields also waited for cultivation's two-day export gate.

Corrected ownership contracts:
- Funding exposes a bounded alternative for immediate essential consumption;
  an unbacked recovery intention cannot veto it. Complementary funded restarts
  remain protected. Alternative quotes share actual cash; matching alone reserves
  funds and recomputes advice after each changed state. No credit or money grant.
  Inherited ingredient deadline reasons do not make ingredients direct needs.
- EconomicStockRelease protects dated replenishment-prefix need, reserve safety
  and allocated production inputs independently of cash distress. The optional
  full planning-horizon target is not a blanket export embargo. Undated work or
  unaccepted quotes do not count as an arrival; supplier timings remain estimates.
- Current funded interest can use existing production/soil. Only new land
  development requires sustained interest. MarketDemandHistory is a bounded
  rolling time-bucket window rather than lifetime minima/reset-on-partial-fill.
  The persistence grammar changes to295, rejecting old worlds explicitly.

First three corrections replayed actual old snapshot425044 through437044 using
the real cooperative engine, unchanged old-format history: no quarantine;
5 completed bread deliveries/73units,6 wheat deliveries/37units,3 coal/13units.
Redwillow acquired incoming bread; fertile towns resumed sowing. This establishes
unblocked provision, NOT elimination of hunger or long-term economic equilibrium.
Final-format focused checks and fresh-world continuation are recorded in the
active ledger. Native movement/custody mechanisms are unchanged by this cut.

## R179 — Clearwater resource wait, HOT cost and visible biomes

Source commits ae6c46da and c01342ee; clean detached release at
`/home/rd/proj/pm-release-r179.ubPkgD/source/pale-mirror`. No push.
Saved snapshot `build/r179-snapshot.bin` at556179 shows baker7-9 holding wheat
with suspended PRODUCTION23/current PRESENCE25 and a review deferred to564000.
An ordinary review immediately resumes the exact ready job. Suspended production
also demanded station access, preventing courier7-6 from delivering its coal.
The fix prompts work reconsideration, uses dependency-held waits for unavailable
inputs, and excludes non-current production from station demands. The saved
counterexample now admits the coal courier with no phantom production demand.
The OLD runtime eventually delivered this coal by574611: a long delay, not a
proven permanent deadlock. Evidence: r179-bakers-fixed-assessment.txt and
r179-predeploy-incident.jsonl; the fresh world is not a reproduction of that fix.

Retained HOT JFR has1035 server samples,115 in native clearance sweep and62
inclusive in service-boundary turnover. Removed repeated clearance work within
one synchronous query and repeated station-geometry construction for unchanged
physical knowledge. Bounds and collision semantics remain; next query observes
world edits. No measured speedup is established by these sample counts.

AgriculturalFlatGenerator now renders fertile/ordinary terrain as biome-tinted
grass and rocky terrain as stone/coarse dirt. Height and subsurface geology stay
unchanged. Base-column queries and initial field/worksite/deck preimages share
the same generated terrain, without overriding recognized player edits.

Verification:24 focused frontier checks and guardrails PASS; detached NeoForge
build/tests/packaged-JAR verification and17 field-turn GameTests PASS3m12s.
Full native run had one late-position failure in
demandedmanagedresidentandbioformfallthroughexecutorcadence; its isolated
ambient-physics group passed10/10. Cause of aggregate-only failure remains
unconfirmed, not silently waived. Full root check is not claimed green.
New surface palette/native navigation checks passed.

First deploy c01342ee to frontier-v3-biomes-r179-r17-20261017: verifier PASS,
invocation d047c1a944194bceb6c78657bd0e6a4f, start1792227852. Client diagnostic
89fe7267-e838-41d5-8469-472343aaf393 PASS09:06->09:07UTC; all three linked
frames inspected (fertile green grass, rocky stone/coarse dirt, ordinary grass).
Clearwater warehouse reached OBSERVED_CURRENT. These are terrain/scene checks,
not full bakery cycle acceptance. Client/private Xvfb stopped,0players.
Final5195 has0required/scene/inventory conflicts; COLD2.59ms recentmean,
3.26ms recentmax, readyqueue0/lag0. HOT at2471 had21.0ms recentmean/392ms max;
arrival warnings still around2sec, so performance was not declared resolved.

The30s deployed JFR (build/profiles/r179-deployed-hot.jfr, compact report
r179-deployed-profile.json) found34/271 inclusive server samples in command
admission receipt counting. Static audit confirmed full retained-receipt scans
both for every capacity query and every submit/prune. Follow-up1ad3bc9b adds
kernel-owned CommandReceiptRetention with a derived ordered expiry index.
Pressure stays read-only, cutoff inclusive, recovery accepts unordered receipt
input, snapshot ordering and duplicate rejection unchanged. Only expired buckets
are pruned; normal pressure no longer scans all retained receipts. Existing
kernel expiry/recovery/codec tests plus unordered-bucket regression and guardrails
PASS47Java checks (r179-receipt-index.log). No snapshot schema change.
Final clean detached NeoForge build/tests/JAR verification PASS2m51s.
Installed1ad3bc9b in the same new r179world, no second reset. SHA512
7dda7d74659e61ca5f7e4faf2d8d7d4c79b881c3c67fd3c0f427aa817f7c3f77b83ff4c5369ff67e86cee2b8c3d3b897b021d49d461c0ea88323dcae5e8f994f.
Start1792228383, invocation316c896724b84df9a03d1a6bb6378961.
Final startup verifier PASS, wrapper2358490/Java2358530. Same-world recovery
PASS; diagnostic client e5b8afb2-b7fa-4d7f-8bc8-a8871c0578fd PASS09:13->09:14UTC.
At11267 last64HOTticks mean7.918ms/max28.628ms, readyqueue0/lag0, routewaiting0.
At11909 after departure conflicts0; COLDmean2.735ms/max14.498ms. No overload
warnings in this final invocation. One connection-reset log coincides exactly
with the diagnostic client's termination, not a kernel failure.
New30sJFR194server samples contains0commandAdmissionCapacity/receipt-index
samples versus34/271 before the index. This is sampling evidence that the named
hotspot was removed, not a controlled aggregate speedup claim: world age, active
work and warmed chunks differ. Earlier-in-visit max249ms and fresh-world bootstrap
cost are not concealed. Long mature-economy load and full bakery-cycle native
acceptance remain unproven in this short visit. Evidence r179-index-hot.json/log,
profiles/r179-index-hot.jfr, r179-index-profile.json, r179-final-health.jsonl.
Client/private Xvfb stopped,0players; server active. Source clean at1ad3bc9b,
pack tracked clean (preexisting .f0v-baseline remains). Governance unrelated WIP
preserved; only scoped receipt/architecture/ledger updated. No push.

## Post-repair follow-up — 2026-10-17, committed and deployed

### Accepted next implementation, 2026-10-17

User accepted economic/performance changes and separately the caravan/access
repair. Main alone. Two separately reviewable increments, not a balance-only
patch: (A) shared passive spatial authority for free fleet actors, recovery on
the existing blocked mission, normal delivery/payment; (B) feasible supplier
funding without spending protected obligations, common executable batch/cost
estimates, consistent logistics costs, useful emergency lot policy, bounded
reuse of assembly/economic facts. Keep finite stock and actual delivery/title
transfer. No invented credit, free resources or guaranteed solvency. Prioritize
A's source-connected repair; retain B explicitly until implemented/verified.
Source review then focused negative/recovery checks; native test addresses
physical courtesy and real unload. Performance comparisons bind workload and
artifact; raw sample percentages are not a speedup. Same live world is the
counterexample, not something to reset to hide the blocked delivery.

Implementation committed:4f0a9820 (fleet authority),df52d201 (economic/performance),
ac9314ef (transaction-scoped test assertions only). Runtime nowdf52d201 on the
same r17 world. Findings below describe the retained pre-fix counterexample,
not a claim that the entire economy is healthy. No reset or time advance.

### Implemented boundaries and current evidence

- Fleet policy now admits passive PRESENCE for living unreserved animals with
  no current/suspended execution, through ordinary settlement review. Common
  spatial courtesy may then act; mission admission replaces passive execution
  through the existing lifecycle. No body teleport, duplicate writer or timer.
- Quote-time funding no longer treats the cheapest estimated supplier as an
  exclusive spending cap for a production restart. Protect earlier needs and
  complementary restart inputs; actual holds still reduce available cash.
- Generic capacity distinguishes recipe quantities from station operations.
  Material/heat remain per recipe; partial operations still consume full work.
  Current bread operation can contain up to21 recipes; heating for20 permits20,
  not an invented extra item. Unit valuation is amortized, not the exact cost
  of an isolated one-item operation.
- Dispatch accounts for buyer-owned labour using the same shadow price. Seller
  delivery correctly has no buyer-owned crew cost; no fictitious wage/freight
  payment. Among all-late alternatives choose useful requested items per travel
  time, capped at current demand, before cost. This is a bounded greedy choice,
  not an optimal multi-trip schedule; a sole small emergency offer remains valid.
- Review-scoped immutable memoization preserves original and reservation-draft
  views without whole-world hashing. Per-scope bounds64views/64bases; assembly
  results bound128 per geometry, including profile/boundary/entrance/roster.
  Changed geometry/exclusions cannot reuse the previous point. The existing
  source-custody check runs before approach/assembly work; it does not claim food
  sufficiency or bypass exact provisioning.

Focused integration passed: r178-followup-integrated.log (economy, supply,
partial bakery/recovery, trade, fleet, architecture). r178-followup-final-focused.log:
29tests PASS including actual group delivery/payment/return/recovery and trade,
NeoForge compile PASS, guardrails PASS. r178-followup-boundaries.log: new cache
invalidation, funding, operation, fleet and dispatch cases PASS. Final API naming
and early source-preflight verified in r178-followup-verified.log:55tests PASS,
0skip; NeoForge compilation and guardrails PASS,1m36s. No full release gate or
native preflight claimed by this focused implementation check.

Pure retained snapshot479124 probe r178-followup-boundary-probe.txt confirms idle
Clearwater donkey becomes courtesy-ready without changing body/inventory. An
ordinary settlement8 review reopens supplier1/2 coal matches (4/3items) previously
rejected by funding. Snapshot4 review already makes real draft reservations, so
subsequent insufficient funds is not evidence that the original cap survived:
it reserved3coal fromsettlement2 at3.079440 and declared a transport mission
(r178-followup-review4.txt).
No live trade is created by these offline probes. Synchronous offline review
timing is not a live-server performance measurement.

### Deployment and bounded checks, 2026-10-17

375 required Minecraft GameTests PASS; detached NeoForge build/test/packaged-JAR
verification PASS (4m4s). Full check is NOT green: known baseline
ExpeditionSupplyFlowTest:172 plus BuyerCollection global-balance assertion;
Frontier aggregate stopped after335 cases (2fail,1skip). BuyerCollection compared
whole-trip balances despite independently executing concurrent trades. Corrected
to exact acceptance deltas for both parties, retained mission holds before
pickup and fulfilled mission contracts afterward. Its focused test and guardrails
PASS (2m16s), retaining actual return/codec recovery and stale-receipt rejection.
No repeated aggregate claimed. Unchanged reference/visual tooling is not retested.

Clean detached sourcedf52d201, SHA512
`85b43d739321a82a43bb19dbe614e21ffac0251b5124cfda7c13df68a5aae5671352d2f4b748c1f71279ad176ee35de0feb0c52afea3df3cfeb2a0ca62c9736d`.
Published/installed through pack scripts; pack validation and deployment verifier
PASS. Same `frontier-v3-economy-r178-r17-20261017`, invocation
`ec81d7da9c3944c5a7702d6fd4d3df32`, start1792225399, wrapperPID2068839.
The later test-only commit does not change deployed production bytes.

Retained two coal shipments are DELIVERED and mission RETURNING by537711.
This preceded the new client arrival, so it is NOT proof of HOT donkey yielding:
leaving HOT/restart can also release a physical obstruction. Snapshot540579
does prove ordinary recovered-world admission: donkey generation2 PRESENCE,
shared courtesyReady=true (previously no execution). Receipt
build/r178-followup-live-fleet.txt, production/helper tests cover the boundary.
At541266 Clearwater owns9bread with a station delivery observed pending earlier;
0retained conflicts. No resources/cash were injected. Full sustained solvency
and exact HOT blocked-donkey passage remain unproven.

Current short poststart window:20.23ms mean host-through-PM tick,190.4ms max;
old saved64sample window:19.19ms,99.68ms max. Different workload/warmup means NO
speedup claim. New startup transient max3.258s, no repeated quarantine. Later
steady-state and graphical observation recorded below when complete.
Evidence build/r178-followup-{deploy,poststart,poststart-economy,hot-state,later}.
The first diagnostic client targetedY66 but stood atY64; second used a mission
alias whose diagnostic returned the unit-group ID, timing out the exact matcher.
Both are invalid diagnostic setup, not product failures; corrected scenario uses
physicalY64 and explicit unit-group identity. No production/harness code altered.

Conservative day/horizon capacity and first-output estimates are unchanged;
unrelated old meal ages are not automatically defects.

Final diagnostic run32130553-03c3-40b4-9fb1-fa6bb35b5da1 PASS,
08:27:18->08:29:56UTC, full-pack private-Xvfb client20FPS. Client/private display
stopped; humanrd remains connected. Both linked frames inspected: current scene
renders and residents are present, but the left foreground building occludes
part of the approach. They do NOT prove donkey yielding or a complete visible
delivery. No further confidence rerun. Manifest build/r178-followup-hot3.json.
Final543499: Clearwater24nourished/0hungry/0starving,14bread (13available),
reserve33. Summary543498:0required/scene/inventory conflicts; readyqueue0,lag0.
This confirms concrete local feeding recovery, not universal economic health.

Performance remains OPEN: later64sample window29.97ms mean,251.14ms max;
server warnings at13:29:16 and13:29:34 report2097/2691ms accumulated lag.
Bounded30s JFR build/profiles/r178-followup-deployed.jfr, parsed in
build/r178-followup-profile.json:1035Server-thread samples; physical-turn path
468, scheduled planning282 (inclusive/overlapping, not speedups). Collision and
collection lookups prominent; the wrapper namedrunPersistenceTurn is not proof
of disk cost. No precise cause of these remaining peaks claimed. A later
performance fix should use this capture rather than repeat all acceptance tests.
Connection-reset errors correspond to the recorded pilot exits. Source clean
atac9314ef; pack tracked clean, old.f0v-baseline untracked retained. No push.
Governance older unrelated WIP preserved separately.

### Confirmed Clearwater coal arrival blockage

User reported Stonefield caravan standing with coal. Live observations484474–
484618 and snapshot485524 identify mission
`transport-mission:goods-trip/seller_delivery/668dffa13ae9bf19828016ebd83d64ba`.
Two parcels,1coal each, CARRYING, accepted0. Group OUTBOUND/TRAVELLING at final
route cursor612/613. Alex Lake resident2-2 is at station132/64/15; Alex Bell
resident2-born-8 is at132/64/24 trying to reach130/64/15. That exact destination
is occupied by Clearwater donkey actor:pack/settlement-7 (physical epoch5).
Native navigation explicitly reports that actor as traffic blocker. Logs show
the second carrier previously yielded successfully to the first; the donkey
does not yield. Snapshot confirms donkey current execution Optional.empty,
while it has an ordinary HOT ambient PATROL lease. In
FrontierV3PedestrianCourtesy.tick, execution==null causes cancel/continue before
spatial eligibility is evaluated. Thus the generic body blocker protocol does
not cover physically present unassigned fleet animals. TransportMissionProcess
correctly waits for group AT_GOAL before UNLOADING; arrival is never reached.
This is not a demonstrated receiver capacity or payment failure. No receipt,
sale or repair is claimed. Evidence: build/r178-clearwater-caravan-live.jsonl,
-blocker.jsonl, -cause.txt and read-only R178CaravanBlocker.java.

Repair direction: one explicit spatial authority/lifecycle for unassigned
mobile actors, safely integrating with ordinary execution ownership; no direct
donkey actuator, teleport, collision exemption or fabricated group arrival.
Assembly-space selection must also account for incompatible standing uses;
GroupRendezvous currently selects traversable geometry outside service bounds,
which is not a guarantee of an available physical endpoint. Revalidation and
clearance belong to shared spatial/group owners, not coal-trade special cases.

### Other confirmed inconsistencies and balancing constraints

Saved immutable snapshot479124: build/r178-followup-snapshot.bin. Pure probes
R178EconomyFollowup.java and R178MarketFollowup.java, results -capacity.txt and
-matches.txt. Diagnostic calculations do not mutate canonical state.

1. EconomicFunding selects the minimum quoted price for item funding;
   GoodsParticipantFunding enforces that item budget and GoodsOrderMatching
   rejects a costlier supplier before logistics. Buyers4/8 have cash34.976960/
   33.318855 but coal budget2.058358. Seller1 price2.068692 and seller2 price
   3.079440 both yield INSUFFICIENT_PROCUREMENT_FUNDS, while seller6 at2.058358
   matches. The rejection is an actual pure production-code result, not general
   bankruptcy. Whether seller6 can execute this particular new trip remains
   unproven; do not equate its quote with feasible procurement.
2. ProductionStationClock uses definition.workUnits per operation, irrespective
   of output quantity. BakerySupplyCapacity models one recipe unit per batch
   and SourcingValuation charges that whole labour per bread. A20bread operation
   therefore has20x less labour per item than that valuation assumes, before
   attendance and hauling. Unify fixed/per-unit work and executable batch size
   before changing price constants. SupplyLabourCapacity.day also supplies one
   workday while the economic horizon spans about four days; processing forecast
   deliberately delays first output48000ticks. These conservative assumptions
   must be distinguished from real operation duration and repeated capacity.
3. TripDispatchPolicy admits an urgent deadline before preferred lot checks;
   during persistent shortage this admits repeated1coal/very small wheat trips.
   GoodsTripPlanning offers zero monetary transportCost and no seller-delivery
   ownWorkerTicks, while sourcing valuation charges roundtrip labour. These are
   inconsistent selection objectives, not evidence money was charged twice.
   Expedition food feasibility still matters; no food-free departure is allowed.
4. At388alive residents, current metabolic demand is approximately129.603bread
   per24000ticks,388.809wheat/day,27.001coal/100000ticks excluding expedition
   consumption. Biological field maximum5403.429wheat/day is ONLY an upper
   bound, ignoring labour/haul/baking. Small64cell fields yield36.571wheat/day;
   larger252cell fields yield576 or1152. Several mining settlements can feed
   themselves at ideal throughput; others cannot. Balance/specialization is not
   simply global resource absence. Remaining declaredcoal43 at476k plus stored
   coal/heat disproves a blanket exhaustion explanation at that observation.
5. Current JFR30s, build/profiles/r178-economy-followup.jfr:694Server-thread
   samples, GoodsTripPlanning344, assembly219, GroupRendezvous170, participant
   view162, supply planning151. Inclusive counts overlap and are not additive.
   Repeated synchronous4096-node assembly search and single-last-state identity
   caches thrashing between reservation drafts explain substantial planning
   cost. Prefer cheap feasibility first and bounded revision/pass-scoped reuse;
   this is not evidence to add uncontrolled parallel mutable execution.

Some meal records were old but age alone is not deadlock: resident10-37 was
CLEAR_ACCESS at479124 and NOURISHED/no meal at481153. Other waiting meals remain
unlocalized. Do not classify all remaining hunger as economic balance or all
old records as bugs. Broader evidence: r178-followup-{processes,performance-start,
health-start,stuck-meal,profile} files. No source/pack changes in this audit;
governance receipts only, existing unrelated WIP retained.

## Assignment and observed counterexample

Implement the accepted hierarchy, main alone, then deploy and exercise the real
economy in COLD and HOT. Preserve the R177 world as a diagnostic counterexample.
At tick656620 Northwatch and Ironmeadow have grain but no fuel/bread and almost
no cash. Retained transactions exactly explain their earlier cash exhaustion.
This is not evidence of an extraction defect; inspect that boundary separately.

## Responsibility and data flow

1. Canonical owners provide one immutable economic snapshot: free stock, timed
   obligations, consumption, recipes/capacity, cash and known market interest.
   Observation/advice never creates a second inventory or financial ledger.
2. Explicit settlement policy ranks survival, existing obligations, continuity,
   affordable reserves and conditional export opportunity. Hard feasibility is
   separate from estimated utility/cost.
3. A pure bounded rolling-horizon economic planner coordinates existing supply
   alternatives, resource requirements, spending envelopes, retained liquidity
   and export production. It reports uncovered needs and conditional proceeds;
   unaccepted offers and unsold output never become spendable cash or secured
   incoming stock. It does not guarantee prosperity in an infeasible world.
4. Production/trade admission consumes that same plan. Existing resource/title,
   labour, station and financial owners validate current state and own actual
   reservations. Recompute advice after draft mutation; no stale plan authority.
5. Existing farm/mining/bakery/logistics/UAE execute jobs. The economic planner
   cannot dispatch unit motion or inspect executor-specific job stages.
6. Existing registered economic reviews and causal wakeups reassess outcomes;
   read-only diagnostics explain horizon, budgets, shortages and export intent.
   Retain accepted jobs/contracts; a changed quote alone never cancels them.

## Coherent implementation sequence

- Trace current supply, production, trade admission and replenishment callbacks.
- Implement the pure economic policy/snapshot/plan and bounded forecast; connect
  the existing supply solver rather than adding a competing recipe interpreter.
- Integrate production targets, safe selling and purchasing funds through one
  plan; account for known export interest without spending speculative revenue.
- Expose economic decisions and outstanding constraints in process diagnostics.
- Verify changed live boundaries: budget competition, complementary inputs,
  cash-poor recovery, finite shared capacity, conditional exports, changed facts,
  existing obligations and recovery. Do not grow a generic AI framework.
- Run applicable release checks, deploy a clean verified ref, inspect actual
  production/trade/feeding in accelerated COLD and ordinary HOT. A startup or
  fresh world alone is not acceptance; retain any remaining economic deficit.

No credit, free aid, injected resources, extra commodity, field expansion or
omniscient market authority. No universal GOAP/HTN rewrite. Persist behavioural
parameters in the hashed ruleset; bounded derived plans may be rebuilt from
canonical facts and do not acquire independent durable ownership.

## Implemented boundary (R17 candidate)

`SettlementEconomicPlanning` composes owner facts; `model.economy` contains the
pure requirements, funding, export and checkpoint algorithms. Existing
`SupplyPlanner` remains the feasibility/make-or-buy solver. GoodsParticipantView
caches only immutable-state advice. PublicStockProtection, ProductionStockDemand,
GoodsParticipantFunding and SettlementFoodPolicy consume that shared plan.
TradeStockSupply in R17 exposes actual obligations only, not speculative buyer
interest. Inspect/process diagnostics expose the separate economic plan.

Policy horizon is four settlement days (or the longer observed replenishment
horizon), with four checkpoints and bounded conditional export quantity. This
is conservative rolling planning, not a global profit optimizer: unaccepted
quotes and receivables are never liquid cash; manufactured output is not assigned
a fabricated delivery time. Missing source capacity keeps uncovered demand
visible to source-development owners. A selected economical import suppresses
duplicate local production; accepted work and contracts keep their owners.

Tests cover finished-product/input netting, complementary input funding, shared
cash/labour, conditional exports, unknown ETA, make-or-buy work admission and
current-state recovery of all twelve settlement plans. Native375 tests passed
on the initial integrated candidate. Full-suite findings include unchanged
ExpeditionSupplyFlowTest:172 (reproduced on clean82b7be4c); full check was stopped
while running an unrelated long R13 extraction scenario. Do not claim a green
full repository suite.

## Live-discovered correction and release

Initial integrated candidate `5e0fdc61` exposed a real source-selection defect
at live tick72688: a selected finished-food import also left demand for its
production inputs, and the cash forecast omitted that selected import price.
The first observation was stopped rather than accepted. Final `1e90b826`
supplies only direct needs to the source solver, which returns selected purchase
quantities and the input requirements of selected own production. Reserve and
funding consumers use that result. Forecasting still reports the physical food
shortage until arrival; selecting a purchase only suppresses duplicate upstream
planning and includes the actual selected purchase cost. Regression: buying
20food at3 costs60, leaves440 from500, and creates no duplicate grain/fuel order.

Verification: integrated59713 PASS (46Frontier,742NeoForge with741pass/1skip,
guardrails/package); final correction77466 PASS; diagnostic/package72885 PASS.
The unchanged native gate passed375 required tests. The actual buyer-collection
flow loaded3bread+2coal+64grain, paid, recovered and released its crew. Final
clean detached release `pm-release-r178-final.RYLQfV/source/pale-mirror` built
successfully; deployment verification passed at startup1792212289, invocation
1b01af6e5a91489ba695e8b9f68a24a6.

Runtime explicitly selects r17, schema292, world
`frontier-v3-economy-r178-r17-20261017`. The retained r16 JVM argument initially
selected the wrong profile; process.economy=null exposed it before acceptance.
That trial and the R177 economic counterexample remain preserved. Final correction
recovered the same r17 world without resetting its transactions or balances.

Live verification in progress: four successive24000-tick COLD requests, followed
by the existing full-pack Hearthvale/Clearwater diagnostic visit. At snapshot195074
total money remains1200; completed bread and wheat deliveries transfer existing
balances. Northwatch is cash-poor despite continuing feeding and production;
the plan explicitly reports CASH_SHORTFALL/NO_EXPORT_MARKET. This is a remaining
economic viability limitation, not proof of a runtime freeze or of universal
long-term solvency. No money/resource injection or automatic credit is introduced.
Evidence: build/r178-final-cold.jsonl, r178-economy-cold-intermediate.txt,
r178-cash-poor-live.jsonl.

The completed COLD check reached243469,39performance samples with ready/lag0
and no conflicts, but bread was depleted in10/12homes. Therefore it did NOT
establish a healthy economy. The first HOT visit passed its scene/conflict
assertions (bd91f784, both frames reviewed); this is exploratory scene evidence,
not proof of working production or M3 acceptance.

Two connected integration defects were then established on preserved snapshots:

- At245074 Hearthvale had publicbread0,20personalbread and a planned10newbread.
  ProductionStockDemand compared the usable-stock-based target with total title,
  falsely suppressing work. EconomicPlan now carries net additionalProduction;
  admission translates it to its own stock accounting basis, without re-netting
  personal provisions or overriding a selected import with an input target.
- Mining homes had available source cells and tools but empty demand-driven
  extraction rosters. Forecast capacity depended on that roster, so the planner
  could not propose export demand which would cause staffing. Advisory workforce
  potential now precedes staffing. SupplyLabourCapacity bounds living local
  candidates and shared worker-time; each family supplies retained-assignment
  eligibility. Actual staffing/admission still exclusively grants permissions.
  Potential workers cannot invent an unprepared crop or absent source geometry.

Fix cc44163e:43focusedFrontier checks and full742NeoForge(741pass/1skip),
guardrails/build/package PASS in49691. Clean detached release
pm-release-r178-admission.VieapJ/source/pale-mirror builtPASS8s. Same-world
installation and deployment verification passed at startup1792213693,
invocation c4f378e2dc8548ef957f95eb8538e3e1. SHA512:
40c3fdfb75e558b7d62784a02b8fd63baf44145be06a6dfebe16483e75aaf7265e62cddf7f2f302da6bdf416adda368dd1f26a9093325f0d19b078847eeca94c.
Evidence: build/r178-admission.txt, r178-source-capacity.txt,
r178-admission-fixed-probe.txt, r178-production-integration.log.

## Final-candidate functional evidence and limitations

Two24000-tick requests completed258424->306553,22sampledperformance readings,
readyqueue/lag0 and no retained conflicts. End recent host-turn mean4.13ms;
this is not a controlled benchmark or a claim that all peaks disappeared.
Snapshot307045 retains totalmoney1200. Actual post-fix coal sales include
settlement2->7 at262385 and settlement6->10 at268346/270016. Hearthvale now has
mining permissions, multiple recipe-produced bread lots, a new harvest cycle
and continuing production. At284613 all29residents nourished, bread10; at308225
during HOT all29nourished, bread12. Job production-food-expansion-2225154280aca1d894f5f5f7b38109de
had6bread in delivery at307045 and retired by308588; the actual loaded depot
was OBSERVED_CURRENT with two6breadstacks and no conflict. No injection/reset.

This is not proof of a balanced economy in every settlement. At307045 ten homes
still have no storedbread, several have wheat but nofuel, and Northwatch has only
0.014909 availablemoney. Ironmeadow still suffers food shortage. Do not relabel
these as normal or attribute all remaining shortage to bankruptcy: source
development, sustained fuel export capacity and terms of trade need their own
causal assessment. The implemented planner makes bounded current-source choices
and reports constraints; it neither grants unopened geology as guaranteed supply
nor guarantees future buyers, money or long-term solvency.

Evidence: build/r178-recovery-cold.jsonl, r178-final-outcomes.txt,
r178-recovery-food.jsonl, r178-hot-runtime.jsonl, r178-hot-delivery.jsonl.
Final HOT visit passed at2026-10-17T05:19:37UTC, run
619a0388-f7c1-46db-bced-7379f6607b4b, build/r178-final-hot.json/log.
Hearthvale and Clearwater containers became OBSERVED_CURRENT; terminal retained
scene/inventory conflicts0. Both frames reviewed: fields/buildings render;
night lighting/partial camera occlusion limit visual evidence. This diagnostic
visit does not prove a complete worker cycle or M3/universal lifecycle acceptance.
Task client20FPS and private Xvfb exited; list reports0players. Service active.
Final tick313592 summaryconflicts0 and fastForwardRemaining0 recorded in
build/r178-terminal.jsonl. Source tracked clean atcc44163e; pack tracked clean
with preexisting untracked.f0v-baseline/ preserved. No push. Implementation and
bounded functional verification complete; economic viability limitations above
remain open, not hidden by a reset or a successful scene diagnostic.

## Causal follow-up — 2026-10-17, read-only, cc44163e/r17

The user requested a comprehensive explanation, not another implementation.
Source and runtime remain unchanged. Evidence below uses actual saved canonical
state and read-only live diagnostics. Pure reducer experiments allocate private
Java values only: no writes to the server/WAL, forced time or resource injection.

### A. Confirmed production-admission/continuation feedback defect (critical)

On snapshots366845/368845, candidate miners in Northwatch and Stonefield are
admissible in their WORK window. Tools, target coal cells, return storage and
routes are available. Applying the actual ExtractionWorkAdmission.start reducer
to that private snapshot produces:

    before: coal target1, held0, incoming0
    after start/reservation: target0, retainedRequested=false
    after actual END_WORK reducer: target1, job absent, coal cell still PRESENT

Repeated for both workers of both homes; Hearthvale also reproduced with held1:
target2 -> target1 after admission -> target2 after retirement. This is not a
timeout hypothesis or an invented fixture.

Cause chain:
- ExtractionSupplyCapacity.read counts only deposit.available(reservedCells).
- Reserving the only currently exposed coal cell removes free coal capacity.
- EconomicExportPlanning can no longer suggest additional export production.
- ProductionStockDemand.readSupply uses economy.additionalProduction for BOTH
  admitting new work and continuing retained work. Excluding completingSubject
  from stock commitments does not restore its purpose in that derived plan.
- ExtractionWorkProcess.progress81-83 issues END_WORK; ExtractionColdWork.apply
  retires an unstarted TAKE_TOOL job without mining. Capacity/demand reappear.

The free-capacity calculation predates R178 (1a2820c6); the R178 adapter
5e0fdc61/cc44163e makes its incremental production advice govern continuation.
This is an integration defect, not an argument for credit or free resources.
Actual ordinal progression1129@370445 ->1186@374245 corroborates task churn,
but not every intervening task is claimed to be an individually audited cancel.
Some domestic work still succeeds, so do not claim all mining is impossible.

Evidence: build/R178MiningAdmissionAudit.java; r178-deep-admission.txt,
r178-deep-transition.txt, r178-deep-cycle.txt. Main anchors:
ExtractionSupplyCapacity.java15, ProductionStockDemand.java50-56,
EconomicExportPlanning.java22/40, ExtractionWorkPolicy.java10-13,
ExtractionWorkProcess.java81-83, ExtractionColdWork.java28-39.

### B. Strategic capacity is only the instantaneous free frontier

At360445/362645 the economic plan admits only1coal for export per producing
home, despite dozens of retained coal cells beyond the next sequential cell.
At370445 remaining declared coal: Northwatch41, Stonefield38, Hearthvale37.
The adapter passes currently available cell count as maximumBatches; it cannot
represent sequential frontier development over the96000-tick horizon. A present
frontier is neither full deposit stock nor sustainable multi-day throughput.
Do not fix by counting all buried geology as immediately executable stock.
Redwillow/Ironmeadow/Westhaven currently have stone-only declared fronts and
no extraction demand there; their empty rosters are not the same defect as A.

### C. Bakery batch size strands usable heat (confirmed independently)

At374245 nine jobs are STATION_LOAD/INSUFFICIENT_HEAT. Existing station API on
the exact snapshot returns READY for smaller recipe-correct quantities:

| Home | Stored heat | Requested bread | Executable smaller bread |
| --- | ---: | ---: | ---: |
| Dawnbridge | 1600 | 21 | 20 |
| Mossbrook | 1520 | 21 | 19 |
| Redwillow | 320 | 20 | 4 |
| Clearwater | 160 | 21 | 2 |

Thus49bread worth of already stored heat is unusable by the retained batches;
this is not a claim of instantaneous delivery or of solving the entire famine.
BakeryBatchSelection chooses maximal recipe-multiple wheat up to64, checking
storage/output but not executable heat. BakeryStationOperation binds the whole
job to one operation; ProductionStationProcessing correctly requires energy
for that whole operation. Player ProductionStationOperator already sizes its
batch by available heat, so clients of the shared station have divergent batch
selection policy. Missing incremental execution/repartitioning belongs to the
order/batch boundary, not a relaxation of energy conservation in the station.
Evidence r178-deep-chain-partial.txt, R178ChainAudit.java; anchors
BakeryBatchSelection.java94-102, BakeryStationOperation.java20-30,
ProductionStationProcessing.java21, ProductionStationOperator.java30-32.

### D. Retained expedition without feasible provisioning recovery

Clearwater->Ironmeadow mission cc38e736025f12aa1881bfced9c99558 remains LOADING,
revision1: donkey and guide assembled,3wheat already CARRYING, no motion or
pending physical receipt. Supply declaration calculated208475, still retained
at374245. Historical allocation LOADED1bread is NOT current personal stock.
Actual forecast at371645 requires5bread, existingFoodItems0; departure=false,
reconsider=Optional.empty (home lacks food). TransportMissionProcess.plan only
reschedules. A bound resource/crew/contract can therefore wait indefinitely
without an operational withdrawal/release decision for this economic failure.
Do not bypass provisioning or simply drop cargo/claims; recovery must close
existing owners. Other missions did progress TO_SOURCE->OUTBOUND and
OUTBOUND->RETURNING during inspection: not a blanket transport freeze.
Evidence r178-deep-chain-final.txt, r178-deep-live.jsonl; owners
ExpeditionSupplyAuthority.loadedForDeparture/reconsider,
ExpeditionSupplyProcess.plan80-87, TransportMissionProcess.planReady.

### Economic consequences and acceptance limitation

At360332:388living,73nourished,12hungry,303starving;10/12homes have no public
bread. Clearwater has229publicwheat and274.573471free money but24starving.
Total money1200 is conserved. Latest coal sale in that retained history270016;
wheat sales continued354117, and a2bread delivery subsequently completed.
Missing coal export both starves grain-rich buyers and removes income from
mining suppliers. Low supplier cash is partly a consequence, not a sufficient
explanation or proof of a well-functioning equilibrium. Price adequacy after
repair and universal long-term solvency remain unproven.

The previous COLD/HOT checks proved particular deliveries, feeding, accounting
and scene consistency, not sustained per-home production/fulfilled deficits.
RequiredConflicts=0 and readyQueue=0 cannot detect an internally legal
admit/cancel loop or indefinite resource waits. Broader healthy-economy claims
are explicitly invalid. Old baseline tests are not blamed for these omissions.

Repair boundaries proposed (NOT implemented in this diagnostic turn):
1. Separate remaining demand for NEW work from the retained purpose/commitment
   of ACCEPTED work. Replanning distinguishes own reservation, completion,
   explicit withdrawal and genuine source/market loss. Preserve one accounting
   owner; audit the same adapter's farmer/bakery callers without claiming a
   reproduced failure there.
2. Extraction exposes bounded sequential production capability, development
   dependencies and confidence/timing, distinct from stock and immediate access.
3. General recipe-batch sizing and partial-order progress account for actual
   inputs, heat and output capacity; safely partition retained claims/results.
4. Infeasible expedition preparation returns an explicit operational outcome
   to its owner: resource wait with an identified wake, feasible replanning,
   or safe cancellation/release, rather than endless unchanged rescheduling.
5. Verify terminal production/export/receipt/baking/feeding, task churn and
   blocked-work explanations on this preserved counterexample. Do not replace
   it with a fresh well-stocked world or measure only absence of conflicts.

### Causal repair implementation — 2026-10-17, acc2e6b5

The user accepted the repair and requested an active goal. Implemented boundaries:

- `ExtractionWorkPolicy.mayFinishTarget` retains an admitted, current physical
  source independently of newly computed marginal demand. Permission/source
  withdrawal still applies; successor selection still needs fresh demand.
- `FiniteWorkForecast` is a pure finite prerequisite graph. The extraction
  adapter exposes known sequential outputs and prerequisite labour, not stock
  or hypothetical unexplored geology. Shared workforce/tools limit capacity.
- `ProductionBatchSizing` computes recipe-consistent portions from input,
  output capacity and heat. Bakery uses it for admission and retained public
  station loading. Real surplus remains at station INPUT; a subsequent job
  can claim it through `ProductionInputAccess`. Shared station processing still
  owns heat consumption/output, and common custody owns all transfers. No
  commercial order silently changes its promised output.
- Undeparted provisioning failure has explicit RECOVERING -> RETURNING ->
  COMPLETE closure. Transport owns physical return; the declared commercial
  authorization provider releases returned allocations and buyer reservations
  after source receipt. No sale, money grant, cargo deletion or teleport.
  Recovery checks retained journey requirements without route search in replay.
  Original source receiving endpoint is retained; alternative return-storage
  selection and paid buyer-collection recall are not added in this cut.

Verification: 94/95 selected Frontier integration cases passed; the
remaining new mining fixture incorrectly selected a capable but unpermitted
worker. After selecting the actual permitted worker, all five mining tests
passed, including sequential capacity. NeoForge unit task (741 PASS,1 skip) and
guardrails passed. UnitGroupTransportTest including partial return, codec
restart and stale receipt rejection passed. The 375 required Minecraft
GameTests passed. Detached release build/packaged JAR verification passed.
Full repository check is not claimed: the previously established baseline
ExpeditionSupplyFlowTest:172 failure is not hidden by these targeted results.
Pure saved-counterexample probes establish admission and source-return state
transitions only; they are not proof of native travel or economic recovery.

Deployed source `acc2e6b5cc37ca0c45f4f98b3f65ae6a9dd226a8`, SHA512
`00bf15042c38a9e39aaad7694cf49b05267b9cd28bd5ffa5d8befc5e95e7c8882dcdb7a2618cafc04c9069a1522bbb96c3d35766745387950f5b92311122195e`.
Deployment verification passed. Same preexisting world
`frontier-v3-economy-r178-r17-20261017`, invocation
`d1d1ad97f25c4311aacf040317adbf3b`, started1792220497. No resource grants,
balance changes or world recreation used to obtain the following evidence.

One ordinary fast-forward request advanced434895->458895 and completed.
The observer script's four-minute deadline expired before completion; the
server request continued and its COMPLETED receipt was then read, not retried.
At456924, remaining coal8/16/19 versus35/36/39 before repair:67 real blocks
extracted. New completed coal sales: Stonefield->Dawnbridge at448051 (1coal),
Stonefield->settlement4 at454597 and454650 (1each). Dawnbridge resumed bread
production and had21 nourished residents at456924 versus all35 starving at
the before snapshot431045. Settlement4's new15bread operation was PROCESSING
at461324 after those deliveries. Old blocked bakery identities retired or
progressed; surplus station input remains available, not discarded.
The original Clearwater3wheat mission no longer retained its crew/cargo hold.
Its live exact return receipt was not captured before normal retirement;
do not upgrade the pure return/codec test to a native cargo-return claim.
Total money remained1200. Evidence is in the implementation checkout's ignored
`build/r178-repair-health-{before,mid,progress,late}.txt`,
`r178-repair-outcome.txt`, `r178-repair-advance-terminal.json`.

These outcomes establish recovery of concrete mining/trade/baking/feeding
chains, not universal economic viability. Many residents remain starving;
some homes still have material/cash/market constraints. Ordinary HOT/COLD
performance has intermittent expensive planning turns; no performance fix or
universal smooth-TPS claim is part of this receipt. HOT full-pack diagnostic
visit to Hearthvale/Clearwater PASS, run439a6dfe-55da-4144-99f3-769407f462fc,
07:09:51->07:14:42UTC. Both current frames inspected: scene chunks rendered;
this is not a full visible production-cycle or M3/human-acceptance claim.
Terminal465754 has0required/scene/inventory conflicts. Client/private Xvfb
stopped; server remains active,0players. Evidence `r178-repair-hot.json`,
`r178-repair-hot.log`, linked current frames. Later snapshot464124 retains
11newcoal sales totalling12coal, and Dawnbridge33nourished/2hungry (35starving
before). Current per-home shortages remain explicitly open, not reclassified
as normal bankruptcy. Source clean; pack tracked clean except unrelated
untracked `.f0v-baseline/`. Source commit not pushed (not requested).

## R180: repeated planning work and storage-territory discovery (2026-10-17)

User requested latency diagnosis and deployment. No world reset or new goal.
Source `b949139977b5d594e2bdae577a6a47528c43c2db`:

- `SettlementStorageTerritory` was passing a fresh collected list as one
  identity-cache input on every physical turn. It now keys the bootstrap and
  individual immutable site declarations. Inventory/depletion preserve the
  view; changed declarations and recovered inputs recompute it.
- Native world-turn composition keeps the bounded `ImmutablePlanningScope`
  through planning and canonical application/validation. Revisiting the exact
  original state after a planner draft reuses its view; altered stocks, prices
  and work still have distinct inputs. No schedule priority, clock, budget,
  resource policy, WAL boundary or physical authority was changed.

Before: same r179 world, all COLD, ~505s interval canonical14ticks/s at20host
ticks/s, mean18.89ms; recent window max796ms, cumulative1.438s.40s JFR contained
107Server-thread samples:44physical/58canonical,13territory and11participant
view (overlapping inclusive counts). Two sampled PM blocking parks were~12ms
snapshot installs, not evidence that disk caused the historical1s maxima.
The whole peak is not individually attributed by this sample. The canonical
durability gate skips host turns when the preceding prefix is pending; it was
not weakened to hide slower canonical advancement.

Verification:44focused adoption/extension/immutable-view/runtime/durability
tests and guardrails PASS30s (`build/r180-focused.log`). Clean detached release
build/packaged-JAR/NeoForge test task PASS2m49s,742tests/1existing skip. Previously
recorded full-root/native aggregate limitations remain; no new full-green claim.

Published and installed through pack scripts, same-world graceful recovery;
deployment verifier PASS. SHA512
`a54ca77eb77655a571831ddeab41bd995d2adb5f58516a853ad3d67d342095e920c115dc6384ebe1d33af4400f97c06f3cbb02dd2122b198c240bf033243f37f`.
Runtime world `frontier-v3-biomes-r179-r17-20261017`, seed20260918065/r17;
invocation85a5f7482c5a428e9ffa01eaf7999fcb,start1792231575,
wrapper2457946/Java2457970. No client-required protocol/UI change.

After recovery,59.757sCOLD: canonical19.747ticks/s,host20.014,mean4.363ms.
Same Clearwater full-pack HOT diagnostic passed
`fd87c2d6-eefd-45b3-a7a5-6a637dae2872`: current chunks received/compiled,
summary0conflicts; last64ticks mean8.294ms/max30.371ms.51sHOT interval (includes
post-disconnect tail) mean8.261ms/canonical19.911ticks/s. Combined181.427s:
canonical19.876,host20.008,mean6.438ms. This is an observed same-world
improvement, not a controlled universal speedup: simulated workload evolves,
restart refreshes caches, and before/after JFR sample periods differ.
Startup max1.212s remains separately unresolved. No overload/quarantine;
reset-by-peer coincides with successful pilot termination. Terminal66230:
0ready/8held/lag0, routewaiting0. Client20FPS/privateXvfb stopped,0players.

Evidence in implementation `build/r180-{before,after}-*.jsonl`,
`profiles/r180-{delay,after}.jfr`, `r180-hot.{json,log}`, `r180-terminal.jsonl`.
No full bakery/trade lifecycle or M3/human acceptance claim. Source clean;
pack tracked clean, preexisting `.f0v-baseline/` preserved; no push. Governance
unrelated WIP preserved rather than bulk-committed.

## R181: read-only cause analysis (2026-10-17)

User requested detailed causes, not implementation. Same b9491399 runtime,
r179-r17 world and invocation85a5f7482c5a428e9ffa01eaf7999fcb. Main alone;
no advance, client, restart, reset, deployment or production-source change.
Diagnosis uses current read-only views, copied canonical checkpoints, physical
ledger checkpoint **plus CRC-validated WAL tail**, historical logs and two
bounded45sJFR captures. The findings below are not a full feature acceptance.

### Confirmed: PREPARED presentation cannot settle an already saved body departure

Ashcross residents5-19..22 remain STARVING at106839 with meals retained since
22729..25922, meal actions held, executionColdAvailable=false and route
PLANNING_NOT_REQUESTED. Bread101, usable97; service access available for all four.
This is neither food shortage, service congestion nor a route-search backlog.

All four retain ambient PREPARED/PATROL revision2 at10045 and body epoch2
RUNNING. Recovered physical ledger (checkpoint256, tail through288) contains
their exact epoch2/residence2 body departures **and saved-departure witnesses**;
no pending adoptions/inactive-carrier/conflict rows explain the hold. Historical
resident5-19 log records epoch2 departure at14:13:35.925 local; no corresponding
ambient HOT confirmation precedes it. A physical admission attempt and
presentation acknowledgement are separate boundaries: PREPARED is not proof
that no physical body ever existed.

The causal cycle is explicit in active code:

- `FrontierV3AmbientActorExecutor:145` considers saved body departure only for
  HOT/DRAINING/UNKNOWN_AFTER_RESTART, excluding PREPARED.
- `FrontierV3AmbientDeparture.current:25` independently excludes PREPARED.
- `abandonPreparedForReservation` cannot cancel this as never started: physical
  authority is RUNNING and a real saved body departure exists.
- `FrontierV3ActorBodyController.progressDeparture:144` requires presentation
  CLOSED before releasing the saved physical body.
- `ActorExecutionCoordinator.coldAvailable` and `ResidentMealProcess.held`
  correctly prevent a concurrent COLD writer while that body authority remains.

Therefore presentation waits for a transition its dispatch does not admit;
physical custody waits for presentation closure; the meal waits for custody.
The missing recovery case is attempted admission followed by saved unload
**before presentation becomes HOT**. The specific reason the original HOT
acknowledgement did not complete is not established; the retained state and
missing exit are established. Repair should reconcile that explicit case using
exact incarnation/residence/save/read/inventory fences, settle projection and
release custody, then wake the current activity. Do not remove custody checks,
infer safety from missing UUID, teleport or reset meals as a substitute.

### Trade: initial batching wait and delivery both progressed

The initial absence of caravans was not a global trade deadlock. Northwatch's
purchase had not reached the configured12000tick maximum batching wait.
`TripDispatchPolicy.assess` admits suitable lots earlier or a useful smaller
load after the wait; order replacement retains expiry rather than restarting
that clock. A40wheat seller-delivery contract from Ashcross was admitted and
carried by resident5-12 (one carrier, two personal food items, no animal).

The intermediate unload wait was inspected against a copied checkpoint:
route exists from support(-347,63,-325) to(-346,64,-325), but shared service
access is reserved for resident1-33's ENTERING meal, requested100829.
ShipmentMovementProvider truncates the COLD leg outside that boundary; the
carrier therefore waits rather than entering the occupied service turn.
Live105188: shipment DELIVERED, accepted40, fulfilled=true; carrier RETURNING.
Settlement5 completedSales also records40wheat and its cash reflects payment
with expedition funds still allocated. This establishes this canonical delivery
and payment, not completion of every trade/return or HOT visual acceptance.
Northwatch subsequently has new purchase commitments and projected liquidity
shortfall: a planning warning, not current starvation or proof of universal
economic stability. Do not conflate future risk with broken current execution.

### Performance: expensive planning and skipped canonical turns are distinct

Over248.036s (95487->99782), host advances4961ticks but canonical4295: about
20host versus17.32canonical ticks/s,666missing advances (13.4%). Physical
ambient/worksite sample deltas also equal4295: the whole mod turn is skipped,
not merely one ready action. No pause/fast-forward or route-ready backlog.
`FrontierV3ServerLifecycle.tick` wraps physical and canonical work in
`FrontierV3ServerRuntime.runPersistenceTurn`; `FrontierFileStore.tryBeginTurn`
returns false while the prior durable prefix is pending. The next ordinary
accepted turn advances only one canonical tick; skipped host turns are not
retained as time debt. Correct durability protection therefore currently causes
observable clock slowdown. Do not bypass durability to restore nominal speed.

This does not establish slow storage hardware: sampled WAL last flushes4..6ms,
maximum38.709ms; sampled snapshot parks11..19ms. Exact attribution of every
pending interval to storage/CPU scheduling/catch-up loops remains unmeasured.

In the same248s interval, Northwatch's52 economic opportunity actions consume
11.784s inclusive out of51.286s measured mod host-turn time (~23%); maximum
single action930ms. Later cumulative host-turn maximum reaches1.637s.
The second45sJFR has170server samples,49 including GoodsParticipantProcess,
45 GoodsTripPlanning and35 GoodsParticipantView (inclusive, overlapping counts,
not additive CPU percentages). Candidate matching is a measured hot path.

Source explains the repeated work: GoodsTripPlanning loops counterparties,
warehouse pairs, fulfillment modes and parcels, builds provisional reservation
states, then rejects some on batching policy. GoodsOrderMatching repeatedly
constructs/sorts the offer book and requests participant plans. Participant-view
memoization keys whole immutable state identity: each legitimate provisional
reservation produces another full supply/capacity calculation. R180 shares exact
state revisits, but cannot reuse stable production facts across these drafts.
Pair-review budgets bound individual searches, not total work inside this fanout.
Candidate: cheap eligibility/ranking first; shared immutable capacity facts plus
small stock/cash overlays; indexed offer book; bounded resumable total review.
Final reservation must still validate current exact inventory, cash and owners.

### Diagnostic limitation

`FrontierV3DiagnosticJson:241` explicitly reports scope RETAINED_CONFLICTS and
progressVerdict NOT_ASSESSED. Held tasks are outside ready-queue lag. Therefore
zero conflicts and zero ready lag cannot establish a healthy resident lifecycle;
the four permanently held meals are a concrete counterexample. Recovery fixes
need a targeted observable retained-wait cause/age, not another blanket test matrix.

Evidence in implementation build: `r181-{baseline,mid,towns-late,performance-late,
terminal,trade-arrival,caravan-unload,trade-latest,final,starving-final}.jsonl`,
`r181-carriers-recovered.json`, `r181-resident-history.txt`,
`r181-access-diagnosis.txt`, copied snapshots and `profiles/r181-{economy,demand}.jfr`.
Standalone read-only probe is ignored build/R181Diagnosis.java, not shipped code.
Server active, no task profiler/client remains. Implementation tracked clean;
pack has only preexisting untracked .f0v-baseline/. Findings only; no fix claimed.

## R182 — accepted repairs and initial fuel calibration (2026-10-17)

Implemented against b9491399; not yet committed or deployed.

- Saved ambient departures now admit PREPARED projections through the same
  exact witness, identity, inventory and body-release fences as HOT departures.
  Closing presentation alone still cannot grant COLD custody. The regression
  covers a saved unload before HOT acknowledgement and preserves stale-receipt
  rejection. This repairs the R181 missing transition, not the unconfirmed
  original reason for delayed HOT acknowledgement.
- Ordinary host ticks accumulate before the persistence gate. Admitted turns
  consume this debt only to the next execution/audit/checkpoint boundary under
  the existing work budget, with one physical turn. Operator time advances and
  initial holds do not accrue ordinary ticks. This is transient admitted-session
  time, not offline wall-clock progress; durability is not bypassed. An initial
  direct interval jump failed checkpoint equivalence, so boundary-aware delivery
  replaced it and the exact equivalence test now passes. Continued overload may
  still leave debt, now exposed as pendingOrdinaryTicks.
- Trading reuses an indexed immutable offer book, rejects incompatible prices
  before full planning and rejects insufficient batches using an optimistic
  quote-only upper bound before allocating draft reservations. Final stock,
  funding and protected-reserve checks remain authoritative. Extraction capacity
  forecasts reuse exact rules, sites, deposit and worker inputs across unrelated
  reservation drafts; changed work/terrain/worker inputs invalidate reuse.
- Resident diagnostics expose physical custody, ambient status and meal overdue
  ticks. These are observations, not automatic stall verdicts or repair commands.
- Immutable graybox profile r18 seeds coal ask/bid at 20/30 instead of r17's
  2/3. One coal supplies heat for 20 bread, requiring 60 wheat; the new ask adds
  one currency unit of fuel per bread. Recipes, deposits, initial inventories
  and initial cash are unchanged. Quotes remain adaptive and sales are not
  guaranteed. Existing r17 remains installed unchanged; this calibration does
  not silently retune the live world. It is an initial balance hypothesis, not
  evidence of sustainable liquidity or equilibrium.

Verification: focused ambient departure/recovery, runtime clock, WAL gate,
performance diagnostics, extraction forecast and trade tests PASS in
build/r182-focused-v2.log (2m2s). Ruleset, goods policy, sourcing, planner,
bakery recovery and goods diagnostics PASS in build/r182-balance.log (29s).
Resident diagnostic tests PASS in build/r182-diagnostics.log (13s).
Final architecture/engineering guardrails PASS in build/r182-final-guardrails.log
(14s); git diff --check PASS. No full release/native acceptance run is claimed.

Remaining evidence: deploy a verified release, check the retained R181 resident
case and measure planning cost/time debt, then observe r18 through actual
production and delivered trades. No measured speedup or durable economic
stability is claimed from unit tests. Live server/world remains b9491399/r17;
no reset, deployment, commit or push in this task. Pack tracked files unchanged;
existing .f0v-baseline and unrelated governance WIP preserved.

### R182 deployment and diagnostic follow-up (2026-10-17)

Deployment was subsequently authorized. Immutable detached snapshot
8fc970da7865173cb24a93fd7fe3d9f76d605fc1 passed package/build (744 NeoForge tests,
zero failures, one existing skip) and 22 body-lifetime GameTests. This did not
move the working branch or publish Git history. Existing unrelated full-gate
failures remain qualified; this is not a new fully green release matrix.

On the retained r17 world, Ashcross residents 5-19 through 5-22 all reached
NOURISHED with no meal retained at tick 142666. A 71.877-second COLD window
advanced canonical and host time at 20.006 ticks/second with no remaining time
debt; recent host mean 8.287ms, maximum 62.74ms. Startup still peaked at 1.352s.
These are observations, not a controlled whole-system speedup measurement.

A fresh r18 world, frontier-v3-economy-r182-r18-20261017, seed 20260918065,
then completed six 24000-tick acceleration requests. The final request reached
148869. The previous world was retained. A consolidated seller-10 to buyer-1
trip carried 49 wheat plus one bread; the wheat shipment reached DELIVERED and
the group entered RETURNING. By tick 142817 Northwatch had accepted 107 wheat
and one bread; Hearthvale had accepted six coal. This establishes exercised
trading, not sustainable equilibrium: free cash was 0.01247 in Northwatch and
0.364 in Ironmeadow. Cash committed to in-flight obligations and conditional
receivables must be distinguished from irreversible loss before balance claims.

An exploratory client visited Clearwater, Ashcross, then Clearwater. It rendered
the scene and reported no conflicts, but that was insufficient: after departure,
23 Clearwater residents remained held with ambient PREPARED and body epoch 2
PREPARED, attempts 0. Sample residents 7-1, 7-5 and 7-8 retained overdue meals;
their epoch-1 departure records survived retirement. The newly widened ambient
saved-departure branch intercepted the unattempted successor before the existing
admission/cancellation path. Thus R182 fixed the original attempted-body case
but introduced a successor-preparation regression. No world reset was used to
erase it.

The narrow correction delegates to the existing body owner's positive
unstartedAbsenceProven before intercepting a PREPARED successor. A presentation
label or missing UUID alone still cannot release custody; current pending
insertions, inventory effects and conflicts remain fenced. Historical departure
records are preserved. Focused checks pass; same-world deployment/reentry outcome
is recorded below when complete. The exploratory scenario is not formal visual
or whole-product acceptance. HOT loading also retained 2–3.45s warning intervals;
the later COLD recent host mean was 7.346ms with no time debt.

Evidence: ignored build/r182-*.jsonl, r182-hot.json, r182-reentry-focused.log,
r182b-body-lifetime.log, r182b-release.log and profiles/r182-{sameworld,hot}.jfr
in the active implementation checkout. Client, profiler and acceleration monitor
were stopped after the finding; subsequent checks are bounded to this correction.

Correction outcome: snapshot b0d813f46209db027240e478c59006e36f380f8f built in
/home/rd/proj/pm-r182b-release.JHgzi4/pale-mirror, package/build PASS2m52s,
744 tests/zero failures/one existing skip; body-lifetime22/22PASS49s. Deployed
to the same r18 world with checksum
fc0e88fbaf204394c145e70b43ed723a3cc8296d4fad45703b492b23505bc4db4637291c1246fbcf73fcb6f78e28ca93959b0add4828d0ffa3926e9fd70def00;
preflight and post-start verifier passed. Start1792237534,
invocation b5ac786dcd684621b7e159adea415a97, wrapperPID2656348. No world reset,
inventory injection, working-branch commit or push during this correction.

At160567 the three sampled held residents had CLOSED ambient state, no physical
custody and COLD execution available. Exploratory native client run
3bf86afd-d640-4926-8126-fa7082d91bab then passed20actions, including a second
Clearwater exit and exact resident-state assertions after it. At164972 all24
Clearwater residents were nourished, zero hungry/starving, no active meals;
76bread remained. Samples7-1/5/8 allNOURISHED/mealNONE/CLOSED/coldAvailable.
This verifies recovery plus the observed recurrence boundary; it does not claim
a broad visual farmer acceptance or replace the outstanding balance analysis.

Across221.737seconds including client activity: canonical19.857ticks/s,
host19.821ticks/s. Final64hostmean6.225ms/max50.753ms, ordinary debt0,
ready0/held14/deadline lag0, routewaiting3. No quarantine or retained conflict;
one arrival overload warning2046ms remains. Final inspection saved in
build/r182b-terminal.jsonl; no inference that every held task is stalled or that
zero conflicts prove complete progress. Client/privateXvfb/monitor/profiler
stopped, fastForwardRemaining0. Source14tracked WIP preserved and matches the
deployed snapshot; pack tracked tree clean with preexisting .f0v-baseline;
unrelated governance WIP preserved. No new full-gate or equilibrium claim.

## R183 — terrain invalidation cost and a missing mining export base

The user requested fixing the remaining arrival/economic problems and deploying.
Raw r182-hot JFR (not the truncated depth-five JSON) contains 57 of 301 Server-thread
samples in grass random ticks -> block mutation observation -> geological invalidation
-> synchronous commit. Even a terrain-only observation sorted/copied an unchanged
schedule and audited unrelated world owners. The fix shares the queue's immutable
snapshot for an empty overlay and permits a terrain-only audit only when all other
world owners, including extraction work/deposits/geology/knowledge, are unchanged.
Exclusion coverage and navigation bounds still validate; mixed changes fall back
to the full audit. The durable-before-physical-effect barrier is unchanged.
Focused coverage rejects missing structure ownership accompanying terrain changes,
invalid exclusion coverage, and stale/mutable queue snapshots.

An offline paired probe of the same snapshot (tick179761),20warmups/200audits:
R182b 1271.125 microseconds, R183 5.856 microseconds per terrain-only state audit.
This isolates the changed audit; it is not an end-to-end latency or TPS claim.
Evidence: build/R183Cost.java, build/r183-snapshot.bin and r182-hot.jfr.

The same snapshot disproves a single explanation for both low-cash towns.
Northwatch has8coal/81wheat and an actual coal export opportunity. Ironmeadow has
77wheat/0coal/0bread, cash0.364, two stone-only sites, no mineral deposit and no
coal production capacity. R18 assigned finite coal pockets to alternate mining
towns, but all miners have small fields; cobblestone currently has no recurring
consumption. Ironmeadow therefore spent startup cash on wheat/fuel without a
recurring export base. This is a graybox endowment defect, not missing money
creation, a failed wallet or evidence that market insolvency must be suppressed.

R19 assigns physical finite coal pockets to all six mining towns (not to every
settlement). Prices, money, recipes, fields and initial stock grants are unchanged.
The old r18 declaration remains exact. No forced buyer, subsidy, credit or free
warehouse coal is added. A fresh world is needed to test the new endowment.
Long-run equilibrium remains an empirical question, not guaranteed by coal access.

Focused41tests+7architecture tests and guardrails PASS20s. Detached snapshot
09931d1436a510fa19a948b49d63f788ce40d730 built/package verified in2m53s at
/home/rd/proj/pm-r183-release.xBpPHn/pale-mirror. The release worktree index was
initialized explicitly after temporary-index snapshot creation; packaging identity
is refreshed against the clean tree before deployment. Existing working branch,
index and WIP remain untouched. Deployment/runtime observations follow.

R183 deployment/runtime result: PM JAR SHA512
7834ac63bf05cb20a699cf6f41dd48354dd97ab0746897bf3dac601305feb1280b5954753d7ae1dd62682b6ac47bb8dd4230bf9b7d25bd9acfe25a542c49d9c4,
744NeoForge tests0fail1skip, identity refresh/packagePASS6s. Fresh r19 world
frontier-v3-economy-r183-r19-20261017 seed20260918065; prior r182 retained.
Eight bounded24k advances completed without quarantine or retained conflicts.
Exploratory HOT run9f3a7eb6 visited Clearwater/Ironmeadow/Clearwater,13actionsPASS;
frames show the loaded scene, not full economic acceptance. A2132ms first-login
warning remained. Exact JFR12:26:15..18.5Z contained21/50Server-thread samples in
Quark4.1-482 AutomaticRecipeUnlockModule.onPlayerLoggedIn -> awardRecipes ->
RecipeUnlockedTrigger. This is separate from PM's terrain observation cost.

The pack and runtime disable that generated-default-true optional module via
tweaks."Automatic Recipe Unlock"=false; no recipe is removed. Manifest/index
validation passed. Immutable pack snapshot e9ea3721a32b6d1427c0e959dcac4c8d8e688391
is at /home/rd/proj/ff-r183-pack.qZyI5c. This explicitly crosses to the pack's
configuration ownership; PM has no Quark-specific workaround. Source branches,
indexes and unrelated WIP remain preserved (20PM/4pack tracked edits; no push).
Same-world restart1792240149, service invocationf95f3821dfd149fd996d4cfc4a2583d0,
wrapper2743118/Java2743143; preflight and deploy verifierPASS. Fresh-player run
86f6bef0 (pmtestpilot183) PASS5actions: no overload warning and zero Quark bulk-
unlock samples in r183-login.jfr. Reusing an already-unlocked player would not
have tested the expensive path. World/chunk warmness differs, so do not claim
an end-to-end first-generation speed ratio. Temporary op removed; native client,
private Xvfb, profiler and fast-forward monitor stopped. The single Netty reset
was exactly at native client cleanup/logout, not a simulation failure.

Final203536,111.828second ordinary window: host/canonical19.995TPS, debt0,
recent64mean7.83ms/max74.46ms, no retained conflicts. No global peak-elimination
claim. Ironmeadow did mine13coal, consume3 in production, and at201300 retained
19bread/10coal/2wheat,4hungry with4active meals and0starving. However freecash is
0.033646 and no accepted coal sale is observed; Northwatch freecash0.014594.
Both have conditional coal export interest but no current receivables. The
endowment defect is repaired; recurring income/balance is NOT established.
Next discriminator, if assigned: trace the funded export quote through buyer
selection, dispatch requirements and acceptance; do not substitute more seed-
price changes or endless waiting for explaining why conditional demand has not
become a paid delivery. Evidence: build/r183-{advance,final,terminal}.jsonl,
r183-hot/login.json and profiles/r183-{hot,arrival,login}.jfr.

## R184 — funded quote feedback, retained-world follow-through

The user required finishing the open economic follow-up, not stopping after the
endowment/deployment checkpoint. Main alone; existing source/pack WIP preserved.

At tick340493 the retained r19 world had real accepted coal contracts: Ironmeadow
sold2coal to settlement7 and Northwatch sold1 to settlement5 by buyer collection.
The diagnostic retained history counted7/3coal respectively; these are bounded
history quantities, not all-time counters. Ironmeadow had102wheat in actual incoming
contracts, not merely anticipated quotes. After one24k advance, tick368671 showed
21bread and107 accepted wheat in its retained history. Thus the whole commercial
pipeline was not dead: diagnosis must distinguish low free cash, escrow, receivables,
incoming goods and an actually impossible next transaction.

A concrete price-discovery defect remained. `TransportMarketAccess.confirmed`
recognizes an active same-item mission with a current retained journey. Constant
unsold inventory therefore could not drive the elapsed-unsold price adjustment
before any price-compatible trip was admitted. Inventory increases and reference
changes could move the price, but standing lower funded BUY quotes did not. This
is a circular prerequisite when the price itself prevents the first trip.

`GoodsMarketDemand` now supplies the highest eligible uncommitted mutually-known
BUY quote per resource, capped by the buyer's actual unreserved money. Expired,
empty and unfunded quotes are excluded; alternative warehouses do not multiply
demand. Pure `MarketPricePolicy` may lower an unsold-surplus ask toward this explicit
lower bid at its existing bounded cadence, retaining seed/material floors. It
does not interpret an absent route as price rejection, reserve money, change a
committed contract, grant provisions or authorize shipment. A price-compatible
highest bid is not this signal. Existing matching/logistics/ledger owners retain
their checks. No cash grant, credit, price-seed change or new world was used.

Focused pricing/policy/economic/procurement29tests +7architecture PASS22s;
autonomous/consolidated trading, orderbook and retirement27tests +7architecture
PASS1m59s; guardrails PASS9s. The new adapter regression covers expired consent,
funds spent after quotation and no phantom shipment/payment; pure policy checks
constant stock/no caravan, cadence, compatible bids and material floor.
Clean detached source3e73190a6d4c5b7ae8610d1f5a3517b015fd138a at
/home/rd/proj/pm-r184-release.iZrVmQ/pale-mirror: NeoForge744tests0fail1skip,
build/package PASS3m12s. Full aggregate baseline debt is unchanged, not waived.
Preflight/verify PASS, normal stop checkpoint and same-world restart1792247936,
invocation3b2399fcb184487880205aecd07a7f79. Artifact SHA512:
cd5fa498a27c7862c46083fd2a71a909b95489badf3943b65af36a4d2fb7185b48e8d74164ca74f5a76204da2e392ae9de7f2fab4fe9bc6154d1e2d2b381be94.
Pack snapshote9ea3721 unchanged; its4WIP and preexisting .f0v-baseline retained.
Branches/indexes were not committed/pushed; immutable release uses a detached
snapshot including the prior R182/R183 work. No native/HUMAN_CANDIDATE or stable
equilibrium claim follows from these checks.

Live R184 result: three bounded24000tick COLD requests all COMPLETED, targets
398358/422626/446894,72000 accelerated ticks total, no failed request or retained
conflict. Observer exited0; no client or profiler was launched. World and balances
were retained, not reset to manufacture a recovery. Evidence is under the active
implementation checkout's ignored build/r184-observe.{jsonl,err} and
r184-{final-all,terminal,followthrough}.jsonl; snapshot summaries are
r184-{mid,final,terminal}-trade.txt.

The paid-food chain is now observed rather than inferred from mineral presence:

- Ironmeadow sold coal to3 at407731 and12 at424017; bread stock reached43 at398623
  after accepted wheat imports, later26 at447155. These are real accepted trades,
  not all-time counters or an assertion that every recovery was caused by R184.
- Northwatch sold coal by buyer collection at437446. Its earlier imported wheat
  became bread:411274 showed7bread/8active meals/30nourished. A later12bread job
  moved STATION_LOAD447576 -> DEPOT_DELIVERY449776;454294 had2active meals and
  31nourished. It is not permanently stuck with unprocessed incoming wheat.
- Settlement3's next19bread batch was PROCESSING449776;454294 had12bread reserved
  for12active meals. Settlement9 previously had36nourished/0hungry at424738 but
  again lacked food later. An improving intermediate snapshot is not equilibrium.

There is a real remaining balance limitation, not waived as a green diagnostic:
at447363 settlements1/3/9 had0bread;4 had5starving. Follow-up454294 confirmed
recovery in1/3 but still33hungry in9 and5starving in4. At449776 settlement9 held
318wheat,0coal,0.803024 free money and5.25 contracted receivables; settlement4
had32wheat incoming and0.113041 free money. Their purchases cannot spend future
receivables before acceptance. These facts establish intermittent affordability
and delivery gaps, not a frozen common production owner or proof that the whole
economy is balanced. No unapproved grant, credit, forced purchase, resource spawn
or price-floor change is a substitute for resolving that economic-policy issue.

Ordinary post-advance122.086second window measured19.9695 canonical ticks/s and
20.0023 host ticks/s; recent64 host-through-PM mean8.717ms/max52.138ms, no ready
schedule lag, no conflicts. Historical maximum1.592s remains, including startup;
no blanket latency-elimination claim. Price asks decreased over the observation
(Northwatch10.793443->7.787557; Ironmeadow15.301934->8.132576), but old inventory,
reference and sale signals also operate. Tests isolate the new quote feedback;
the live observation establishes the real trading/food path, not causal attribution
of every price decrease to the patch. Technical feedback defect and missing export
evidence are closed; stable all-settlement solvency/nutrition is not claimed.

## R185 — why operating trade has not produced stable provisioning (diagnosis only)

2026-10-17 user requests exact causes and an explanation of repeated unsuccessful
balancing. No production change, restart, advance, credit, grants or reset in this
investigation. Same deployed R184/r19 world. Read-only live diagnostics and offline
canonical snapshots; ignored build/R185Economy.java calls existing pure owners.
Evidence build/r185-live.jsonl, r185-economy.txt (510976),
r185-economy-next.txt and r185-economy-funding.txt (513576).

### Confirmed facts and connected causes

1. Money is conserved, not lost: total settlement account balances1200 at510976.
   Hearthvale357.143517 and Clearwater362.033793 hold about60% between them.
   Northwatch0.082469 and Redwillow0.122853 are genuinely cash-poor at that instant.
   Stonefield differs: account132.910606, available0.0625. Never conflate its
   balance, accepted-sale receivables, goods escrow and expedition contingency.
   These snapshots show a distribution/liquidity problem, not a negative ledger
   or a proof that every settlement is insolvent.
2. At513576,22 active mission contingency budgets retain369.611269 (30.8% of
   all money), including110.492156 for Stonefield. These are NOT goods-payment
   escrows. ExpeditionFundingAuthority declares requiredPurchases=0 because the
   whole round trip is provisioned. ExpeditionFundingPolicy nevertheless takes
   min(optionalAvailable,20) per mission. TransportMissionProcess retains it
   through RETURNING, closing on COMPLETE. Checked holds belong to live missions,
   not leaked terminal records. There is no ongoing downward reallocation when
   home needs change. Example: Stonefield's outbound2wheat contract b5c2b96e...
   pays0.518464 while its mission03673245... holds20 contingency. An individual
   affordable admission is not a treasury-wide working-capital policy.
3. R18's coal seed change2->20 also changed the permanent quote lower bound
   from0.5 to5: MarketPricePolicy.bounded uses minimumSeedPermille250. It was
   described as a seed, but it constrains every later review. Wheat's floor is
   0.25. R184 feedback cannot bridge a buyer's cash below5. At510976 Southgate
   has305wheat/0coal, freecash3.822251 and1coal actually incoming; offers start
   at5.5125. It can recover from that delivery but cannot independently purchase
   another coal with this free balance. This is not proof that the pending
   delivery is frozen or that the whole market can never recover.
4. Intended reserves and executable protection remain conflated across owners.
   SupplyPlanner protects backed inputs plus a restart (Southgate wheat3), but
   EconomicPlanner creates a249wheat target for its intended83bread recovery
   and144 protected via critical.gross. GoodsParticipantView.target and
   GoodsParticipantPolicies sell only unclaimed minus that full target:305-249=56.
   There is no alternative that sells some unbacked target stock to acquire the
   missing complementary input. The previous backed-input repair exists in the
   supply solver but did not establish that distinction at the economic/export
   boundary. Not a claim that all305wheat should be sold or that buyers must buy it.
5. Restart priority still uses willingness-to-pay as estimated expenditure.
   GoodsParticipantFunding.needs supplies the participant bid to ProcurementBudget;
   fundsRestart is computed before actual supplier candidates and influences
   ProcurementSelection. Pure boundary check using observed quote scales:
   cash6, one restart coal, buyer limit17.594206, seller price5.5125 -> fundsRestart
   false, although that item is affordable at the seller price. This does NOT
   mean every such trade is rejected: matching has a separate actual-price check.
   It misclassifies the production restart priority versus direct-food fallback.
6. Planning clocks/capacities are not a calibrated repeated-production forecast:
   EconomicPlanner horizon4days, SupplyLabourCapacity.day one workday,
   FieldSupplyCapacity at most one current crop cycle, BakeryProcessingForecast
   first output48000ticks (worst phase + preceding batch) at every review. The
   values are conservative estimates, not actual recipe durations or proof of a
   new runtime stall. They systematically affect when recovery is considered late,
   reserves, sourcing and small urgent procurement. Quantifying their independent
   contribution requires a same-snapshot comparison, not another seed-price guess.

### Why previous work was insufficient

R182/R183/R184 removed real execution, endowment and quote-feedback problems;
accepted deliveries and resumed meals establish those paths. They did not close
the whole economic decision boundary. Existing tests checked individual contracts,
funding/custody safety and selected recovery paths, while balances/contingencies,
saleable unbacked stock, candidate-priced restart and repeated capacity were not
evaluated together. An accepted sale or a replenished warehouse was repeatedly
used as a local endpoint, not evidence of sustainable household provisioning.
The exclusions on forced solvency do not justify labelling these planning
contradictions normal economic failure. Conversely, diagnostics alone do not prove
every starvation episode has the same cause or warrant unconditional aid.

### Proposed coherent correction, not implemented by this diagnosis

First unify the existing economic decision boundary: separate protected executable
inputs from desired targets; rank actual supplier-funded restart bundles; reserve
mission contingency from justified remaining exposure and the sponsor's working
capital, with exact owner-controlled resizing/release (never spend an existing
purchase hold). Make forecasts explicit about horizon and repeated output before
retuning prices. Separate initial quote anchors from durable admissible economic
price constraints; this policy change must be explicit, not a silent recovered-rule
edit. Preserve paid trade, exact escrow/title, limited resources and independent
settlement decisions. No new market engine, global forced allocator or subsidy.

Acceptance must combine same-snapshot causal checks for these contradictions with
one bounded retained-world observation: spendable/held money, food deficit duration,
actual receipts and executable production per settlement. A new world, zero
conflicts or one good delivery is not the terminal economic result. Long-run
solvency for every geography remains a separate balance claim, not an invariant.

## R186 — accepted coherent correction and viability contract

2026-10-17: user accepts implementation by main alone. A settlement may fail after
conditions change; bootstrap must have an evidenced viable economic opportunity,
not an entitlement to purchases, subsidy or perpetual survival. Allow justified
calibration of productivity, agriculture, fuel use, finite physical deposits and
initial reserves. Validate the authored network; do not implement automatic world
parameter search. No new goods, industry, credit, netting or resident currency.

Implementation sequence:

1. Give production ports an explicit forecast interval. Derive repeated output,
   calendar capacity and first completion from owner facts; share workers/machines
   and distinguish conditional outputs from retained commitments/actual arrivals.
2. Unify essential procurement, executable own production and export decisions.
   Actual supplier prices fund complete restart alternatives. Protected obligations
   and immediate needs differ from desired stocks; unbacked target stock may finance
   missing inputs. Conditional sale receipts are never spendable money.
3. Separate goods payment, necessary remaining expedition purchases and optional
   contingency. Derive the latter from remaining supply exposure, not a flat20.
   Owner-controlled reallocation cannot touch committed purchase holds. All missions
   share the sponsor's working-capital constraint.
4. Seed prices initialize quotes only. Actual funded demand, sales, stock and
   executable alternatives drive bounded changes. New-production cost is not an
   unconditional floor on liquidation of already-held uncommitted stock.
5. Assess the whole initial network using shared production/logistics facts: material
   throughput, executable exchange, buyer demand/budgets counted once, initial
   bridge stocks/cash and finite geological coverage. Distinguish a feasible witness,
   proven shortfall and inconclusive search. No central runtime allocator.

EconomicSnapshot/EconomicPlan remain immutable advice; financial/resource ledgers
remain the only hold/ownership authorities. Production-specific stage knowledge
stays in ports. Update active consumers rather than retaining parallel decisions.
Changes to durable rules require a new explicit profile, not silent recovered edits.

Acceptance: source-counterexample regressions for R185, focused budget recovery/
trade cancellation/player disruption checks, then existing native scenario tooling.
Fresh standard seed20260918065 and seed41: at least720000 accelerated COLD ticks
and three longest production/trade cycles, with finite geology covering that horizon.
Observe agricultural/mining HOT loops, real trade acceptance/return, HOT/COLD and
one restart with live obligations. Separate bounded delivery-delay, stock-loss and
actual source-exhaustion cases. Track every town's nutrition deficit duration,
production/consumption, receipts, cash/holds, forecast error and performance.
Normal pre-meal hunger is not crisis; no conflicts or one delivery is not success.
Initial reserves must not conceal a persistent structural operating deficit.
Keep retained counterexamples, no second simulator, no repeat matrix without an
affected dependency. Release report records calibrated values and natural limits.

### R186 implementation evidence (in progress)

Focused71 and guardrails passed; actual paid replenishment/spot coverage and one
24k current-profile COLD day passed. The optional read-only
`tools/frontier/economy_network_balance.py` consumes owner-fact JSON from
`FrontierV3EconomicCapacityDiagnostic`; SciPy MILP is an offline developer tool,
not a mod dependency or runtime allocator. It checks simultaneous finite material,
shared-worker and cash constraints. `STATIC_ALLOCATION_FOUND` is only an aggregate
witness; missing temporal/logistics/initial-bridge evidence remains explicit.
Conservative infeasibility is INCONCLUSIVE, not proof that the world must fail.

The first long run was stopped deliberately after192000 ticks, not continued for
a green label: it exposed an additional exact source contradiction. Nutrition
forecasts divided metabolism by all1000 nutrition in bread. Ordinary residents
eat at667 satiety and clip at1000, receiving only333 useful nutrition per bread.
Thus expected recurring consumption was understated about3x. This invalidates
the earlier static capacity witness as viability evidence. A shared pure
FoodConsumptionForecast now supplies useful meal yield to reserve/procurement
and expedition forecasts; it also supports meals needing multiple small items.
No changes to residents' eating thresholds or free food were used to hide this.
The revised current-profile run exports daily owner facts and one replaceable
checkpoint, and restores its exact canonical checkpoint at360000 ticks. Engine
ACTIVE alone is explicitly not economic acceptance.

The corrected standard run reached360000 with0STARVING in every daily sample,
then quarantined at382557. Replaying its retained360000 checkpoint reproduced
an exact caravan closure defect: resident8-30 had finished self-care, current
authority was empty, but its GROUP_MEMBER purpose remained suspended. Group
closure retired only current purposes, publishing a closed roster with a retained
reference. The fix uses existing ActorExecutionLifecycle.retire for either exact
current or suspended purpose in the same group update. No completed cargo/payment
or independent successor is discarded. The existing real round-trip test now
exercises that post-self-care closure and codec recovery; focused12 PASS1m28s.
Both seeds continue from retained checkpoints rather than repeating their first
360000/312000 ticks. The checkpoint is input to the existing engine, not a new
simulator or a forced economic result.

Full Frontier check:1677 tests,15 failures. The same14 non-funding failures were
reproduced on the unchanged deployedR184 source in a selected95-test baseline
(53s): migration, old route/scene fixtures, production specialization/body,
field receipt/preparation and incremental-route cases. They are recorded debt,
not a green aggregate or silently waived product claims. The remaining funding
assertion summed mutually exclusive quote-time alternatives; it now checks the
actual simultaneous EconomicPlan budgets and each alternative's remaining-cash
bound, retaining real ledger/paid-purchase checks. No production budget loosened.

Current statistical limit: daily checkpoints do not measure every intra-day
nutrition deficit. Optional static no-reserve allocation at360k/24k is
INCONCLUSIVE (some next crop waves fall outside that short horizon); it is not
an accepted network viability witness. No resource/rate calibration was made
merely to obtain a green solver result. HOT, full30-day and economic runway
acceptance remain open until their observations complete.

Deployment: clean private source snapshot9ea33d9ff31001779fdaa433fa1716c7fc8399c5,
r20 fresh world `frontier-v3-economy-r186-r20-20261017`, started1792259159.
Installed/hosted SHA512
`d924b911f6b101af05fcf07c6e41e0e32729b3ab67057c4e6896265b2f62a2e625d66c6073125f72d8837e0f1d2054d69ee7199b65e470c77a5874c5efe9dadf`.
Preflight and fresh-start verification passed. Old world retained; source branch
and staging index unchanged; pack's four pre-existing changes preserved.

The full-pack20FPS private-display pilot completed the first56 actions of the
retained soak (72k requested COLD ticks and two HOT visits). Action57 incorrectly
requested120000 absolute from74857, beyond the server's per-request ceiling;
the server correctly rejected it and the pilot failed visibly. This is not a
simulation stall or a passing full scenario. Source scenario now splits into
two bounded retained-world parts, using6000-tick requests throughout; both
validate without enlarging safety deadlines. The continuation resumes existing
state, not the first72k. Original receipt `build/r186-live-hot-cold.*`, continuation
`build/r186-live-continuation.*`; no production binary change was needed.

First settlement12 visit took28s, with3.169s/4.221s server lag warnings. Cause
not yet attributed: the subsequent60s JFR began after the failed pilot exited,
so it samples ordinary COLD, NOT that first-entry stall. Do not present it as
a startup attribution or a measured performance improvement. At76039 the live
ready queue lag was0, no geometry waits, four active searches and no deferred
searches; recent64 host-turn mean9.54ms with111ms maximum. Two offline audit
workers were also active, so these are shared-host observations.

At600000 standard-seed checkpoint,392 residents and real retained sales:
last32 coal receipts total59 units (464006–595401), wheat1341 (500222–599085),
bread356 (216714–596346). These bounded histories are not lifetime totals.
Six outbound and11 returning missions; no expedition financial budget held.
The separate96k current-front static allocation remains INCONCLUSIVE even
with initial reserves; it does not model future geological development and
cannot replace the actual sustained-run evidence. No calibration to resources,
prices' seeds, appetite, productivity or initial money was made to force a pass.

Long-run counterexample (not an accepted economic pass): standard seed reached
720000 ACTIVE, but bread collapsed after600000 and two towns had36 STARVING
residents at720000. Every admitted coal cell was depleted: primary sites70,
secondary2, while the geological declarations retain1344/384 each. This was
not true geological exhaustion. At the retained696000 image, home1 has staff
and urgent coal demand but both extension queries return NONE.

Exact source/probe cause: a partly completed descending cut exposes its remaining
solid cell as a valid contact. Navigation already knows that resource top;
ExtractionWorkingSurfaces.current considered only authored accessSurfaces, so
mining lost the bridge to the next coal column. Example (-314,60,-331) is
standable, unblocked, absent from accessSurfaces, with cleared air above; remaining
coal is one step beyond at(-314,61,-330). The WIP correction derives mining fronts
from the same allCurrent contacts. Selection then returns AVAILABLE on both
retained sites. New selected work stances must also be retained in the layout,
with their existing source cell as support owner (not duplicated natural terrain).
Merely changing candidate discovery is insufficient: the first probe correctly
rejected a missing declared work stance. Complete caller repair and actual engine
recovery verification are in progress; no claim that the economic failure is fixed.

Actual graphical continuation completed its24actions: eight additional6000-step
requests, HOT7 and HOT12, linked frames and retained-conflict assertions PASS.
The own client/display exited. Frames show actual field/world rendering but not
continuous worker execution; no M2/M3 or general product-completion promotion.

The second seed also reached720000 ACTIVE, but with114 STARVING and no bread.
This corroborates the lost mining-front counterexample, not network viability.
The complete correction distinguishes candidate contacts from protected retained
passages: making every exposed ore top a protected passage itself prevented
mining (three focused failures, unchanged baseline passed). The separate queries
retain extraction safety and let a chosen new work stance refer to its original
source support. Focused31 checks passed; the extended partial-cut admission and
codec regression plus guardrails/NeoForge build/package passed3m38s.

Corrected private source80fea0db42d20183c4fda1d7ad609a6e720df064 was built in
`/home/rd/proj/pm-r186-coal.IoJ0XE/pale-mirror` and deployed to the SAME r20 world.
Installed/hosted SHA512
`dd1e31fdf3e4abfc97fcad73f71d21d6cbd2997f4997663069c3d1aa6a8949d63745a8269f55700b93e287a6a81f37afedaef69d534572c9d4ed13daa87c3a21`.
Start1792261246, invocation77544f93081944949a6776d001c85fd1, Java3732947;
preflight/verify passed and retained tick146091 had0conflicts. Branch/index and
the companion pack's four pre-existing tracked changes remain untouched.

Existing `live-quarry-miner-access-diagnostic.json` ran through the full-pack20FPS
client, runf9269942-5277-4ccf-9e22-6d26a7eb3672:15actions/linked frames passed,
terminal151368 with0conflicts; client/display exited. The inspected mine had no
current production demand (home coal10, policy target11, no active workers).
The image shows the actual stepped coal/stone worksite and container. This is
post-restart rendering/custody evidence, NOT active extraction or late fuel-recovery
acceptance. No world/resource grant or calibration was used to manufacture work.
Actual late-state recovery runs are still in progress; their economic result,
not an ACTIVE engine label, determines whether this counterexample is closed.

Late recovery additionally exposed waste in deterministic synchronous route
calculation. A30s JFR attributed887/2032 inclusive main-thread samples to regional
obstacle lookups during complete expedition geometry construction. This is not
an attribution of the separate live first-entry stall. Three bounded corrections:
regional graph scope keys now have a strong64-entry LRU lifetime instead of weak
reconstructible values; exact direct results reuse the complete declared query
revision/bounds/endpoints/extent within the existing128-result/131072-surface cap;
provisioning rejects an impossible shortest-journey food/capacity proposal before
constructing the full round trip. The latter uses the existing actual roster,
personal/shared stock and provisioning policy. It grants no path, load or departure.
Positive candidates still require full known geometry and exact resource admission.
No corridor-cache shortcut, changed route algorithm, grant or nutrition calibration.

Focused30 navigation checks/guardrails passed16s; eight provisioning, source-loss,
paid-replenishment and real cashless-seller delivery/recovery checks passed1m17s.
The source-loss regression binds a rejecting planner and proves the material
preflight starts no search. No measured whole-server speedup is claimed.
Private clean d69eaed13d6cf4328325feacecb75b4f447b7267 at
`/home/rd/proj/pm-r186-provisions.k2Dj0n/pale-mirror`, package check PASS10s,
deployed SAME world normally, start1792263172, Java3800693,
invocation1b98ccc16f3d4221a894b314c6333a96. Preflight/deploy verification PASS.
Installed/hosted SHA512
`f6b7caef557c86dc1509df7eda1e1c910412ec60dc5050c2d848504efc79bb0a0f3a0190854d797b51c4556b51540e53bab910221d841ab4fc810db920f65849`.

Recovery probes resume replaceable retained checkpoints, not the original720k
campaign. Standard705829 has705 extracted coal (432 beforefix), seed41 729510
has776. At728420 seed41's six fueled bakeries finished processing their one-item
restart batches, entered delivery and admitted new21-item batches. That is processing
progress, NOT yet recovery of all nutrition or a viable long-run cash cycle.
Both follow-ups keep their original714421/739113 targets. Initial graph rebuild
and synchronous late-state replay remain expensive; no false performance pass.

Standard-seed first recovery endpoint714421:106bread,250coal,17STARVING,
total balances1200. Confirmed coal acceptance to buyers5/12/10 and incoming to
3/7/9. This was not complete food recovery. Continued the SAME checkpoint to
744000 (two days after the original696000 failure):947bread,0STARVING, bread in
all12 settlements, total balances still1200. No resource/cash issuance or tuning.
Receipt build/r186-standard-economic-recovery.log and
build/r186-standard-recovery-latest.json. Several treasuries remain poor (town10
free0.096/total5.415, town3 total1.982); this result closes the observed fuel/food
recovery chain, not an assertion of permanent solvency or a recurrent cash cycle.

At seed41 tick730020, the96000-horizon static audit WITH existing resources/cash
found a finite simultaneous allocation (build/r186-recovery-network-witness.json).
The no-reserves counterpart timed out at30seconds with no witness and remains
INCONCLUSIVE, not infeasibility or success. Neither includes temporal/logistics
execution. Do not repeat the solver solely to seek a green label. Seed41's actual
recovery remains in progress independently of that aggregate calculation.

Final connected source review found an export-horizon contradiction:
EconomicExportPlanning used maximumBatches, so a dated crop release after the
current planning horizon could inflate conditional export production/receipts.
It now consumes the same recipesAvailableBy(horizon) owner capability as domestic
forecasts. Existing stocks remain saleable; no future income becomes spendable.
Extended existing export regression covers a late wave, stored stock and exact
inclusive deadline. Ten economic checks, guardrails and detached package passed23s.
Clean private cb24e5cdde4b0ec5a35bec6f9cb653c2e5435df4 at
`/home/rd/proj/pm-r186-export.EyHILY/pale-mirror` deployed to SAME world,
start1792264632, Java3847453, invocation861b63501ee6471ebf913e79145bbfc3.
Preflight and post-start verification PASS. Installed/hosted SHA512:
`ab5eb79b6f610d17bb47067a58ed2d41528ff4e50476c152f77aef32fb2326cc9547596fca039d438793ba7b00687fab3132188bafaa2f1a224c2cd2fe24afcd`.

Seed41 replay method correction: saved737573/911coal, no quarantine, then stopped
the direct driver rather than spending hours in synchronous caravan assembly
searches. Thread dump shows GoodsTripAssembly -> ActorStorageApproach ->
CachedDirectPlanner. Recovery continues from that same checkpoint with the
existing production CooperativePedestrianPlanner and exact continuation/wake
protocol, not fabricated paths or inventory. It preserves server-style bounded
calculation turns and exact command admission; execution timing is not asserted
bitwise equivalent to the old synchronous driver. Original768000 target retained.

### R186 bounded delivery result — 2026-10-18

The retained seed41 recovery reached768000 ACTIVE on cb24e5cd:646bread,
364unclaimedcoal,0STARVING and4 ordinaryHUNGRY residents; bread in every one of
the12 settlements. Treasury balances still sum to1200. At760856 the same run
had363bread/15STARVING; recovery is an actual production/delivery/nutrition
outcome, not just a successful engine return. Receipts:
`build/r186-seed41-economic-recovery.{log,snapshot}` and
`build/r186-seed41-terminal.json`. Earlier standard recovery744000 had947bread,
0STARVING and unchanged1200money. Neither used grants, changed appetite or
productivity/geology calibration. Both recovery intervals cover48000 ticks from
their retained original failed states; they are not fresh reruns of the720k soak.
All diagnostic JVMs/clients/displays are stopped or completed.

Latest installed cb24e5cd live check:0conflicts at214945; performance218766 has
readyLag0,0ready actions,one route waiting,0deferred routes,recent64 host-turn
mean7.54ms/max49.21ms. Startup/first-entry spikes remain separately un-attributed;
these measurements are not a controlled before/after speedup claim.

Implementation and the observed recovery chain are delivered. Full plan acceptance
remains narrower: no demonstrated recurrent cash-balanced operating cycle without
initial-reserve drawdown; no-reserves static audit inconclusive; daily sampling
does not measure all deficit durations; continuous HOT mining evidence is not
established by an empty-mine diagnostic. Fourteen unchanged baseline test failures
remain recorded. Do not turn this result into a guarantee of permanent solvency
or label all economic/product gates green. Further calibration requires a concrete
persistent cash/material-flow counterexample, not merely poorer treasuries.
