# Continuity Ledger

## Active — R196 direct market targets, 2026-10-19

User authorized replacing percentage-only pricing after accepting no5%smoothing.
Main alone; commit+deploy standing authority, no push. Source still implementation
/home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror baseline15ae9f1b.
Implementing pure SellerPriceDiscovery + GoodsMarketDemand adapter: live funded
quantities, budgets, competing supply, provisional shared freight, bounded
candidate-proceeds choice. No sale guaranteed, no equilibrium/solvency claim.
Direct buyer target; retired step coefficient and unsold counter. Schema296
requires fresh world; preserve R195 world for diagnosis, user informed.
First focused47s PASS, guardrails PASS; removed old offered-age private test,
retained receipt/history/recovery contracts. Final focused session82273 includes
partial-order repricing->codec->acceptance/payment invariant, inspect
build/r196-final-focused.log. No commit/deploy yet. Governance existing WIP
preserved; scoped architecture and trade contract amended. Pack unchanged.

## Read-only market-feedback check — 2026-10-19

User asks verify depletion->coalbuy->minersincome->foodrecovery, nofix authority.
Correct previous overstatement: miner specialization NOT proven intrinsically
unviable; shortage can change relative prices. Current rules/observed trajectory
have not restored solvency. Copied current R195 snapshots573800 and576600,
build/r195-feedback{,-later}.snapshot; no live fastforward/restart/mutation.
At573800 Mossbrook/Ashcross/Southgate/Sunreach coal0 AND retainedheat0, explicit
coal shipments incoming6/5/6/7. Thus not merely hidden storedheat. At573884
Mossbrook received6coal, by576600 coal3/heat4720/wheat189 (was225/heat0): fuel
chain resumes. Ironmeadow buyercollection3coal settled574329 at .001412 each,
cash .000529->.004765 exactly+.004236. Native/logistics blanket stall disproved
for this exact trip; other incomplete trips not individually accepted.
Between416800 and573800 retained coalhistory contains Westhaven13units/.187403
goodsrevenue,Red2/.033032,Iron0; Iron new3 receipt above. This interval fully
within retained32coalreceiptwindow (earliest247164), not fullworldhistory.
Prices collapse: currentcoalask West .001146,Red .003,Iron .000983 while highest
knownfundedbuyerlimit .186166. Actual pure GoodsParticipantPricing.review on
unchanged copiedstate,next2400tickreview yields .001088/.002850/.000933 with
same retainedsale and .186166bid. Not a claimed guaranteed sale at maxbid.
MarketPricePolicy: after24000unsold-offer ticks cuts5% EACH2400review; detected
new completed sale raises5%once; higherfundedbid never gives positive ask signal
(only lowerbid producespriceGap). Volume, committed-but-unsettled trade and
downstream productionloss not part of that seller response. Buyer target uses
historical reference*(1+clampedshortage0..1)+delivery, not openended escalating
willingness; no unbounded scarcity response. Current bids already aboveasks,
so buyerceiling is NOT proven immediate matching blocker. Matching pays seller
ask by agreed mechanism; no automatic transfer of buyer's full willingness.
Evidence build/r195-feedback-{economy.json,chain.log,sales.log,trips.log,detail.log,
price-response.log},r195-feedback-later-{economy.json,detail.log,sales.log}.
Ignored probes R195FeedbackRead/R195PriceResponse; trackedsource unchanged.
Conclusion: replenishment/payment works, recovery of miners does not; diagnose
pricing dynamics vs true excess supply before balance guarantees, nofloor/free
money/marketmechanism change authorized this check.

## Read-only bankruptcy diagnosis — 2026-10-19

User requests causes/naturalness of Westhaven/Redwillow/Ironmeadow poverty;
no implementation authority this turn. Source/live identities unchanged R195.
Current copied checkpoint build/r195-bankruptcy.snapshot tick416800 vs previous
build/r195-current-check.snapshot324600. Three treasuries .002071/.014477/.052255,
all equal freecash (not escrow leak); all12 total1200. Initial100 each.
Bread0 inall3, coal30/20/26, no incomingbread/wheat. Fields64, sow64;
96k capacity116/128/95wheat vs directfood163/159/164bread (3wheat/bread).
Cultivation target632/624/688, suitablelandlimit. Read-only landprobe finds only
stone/coarse_dirt public surfaces around thosefields; FieldDevelopmentCell admits
dirt/grass/farmland only. Reachable scan budget4096exhausted but no suitable
surface found, actual FieldDevelopmentLand candidates0; do not claim global
world farmland impossibility. Local expansion unavailable, not withdrawn sowing.
Fuel1600heat vs80/bread =>20bread/coal. Recorded coalreceipts union across the
two cuts33: targettowns sold14/17/10coal; last230089/337779/256678.
Coal prices dropped from early~4–5 to late~.1–.4; currentasks .017608/.043787/.027871.
Small recurring fuel demand/competing mines + insufficient domesticfood explain
structural trade deficit. Current surplusbread inrich towns, not globalfamine.
Pure actual GoodsTripPlanning on copiedstate (no events applied/no live mutation):
West/Red no mutualaffordablequote; Iron goods-only2bread@.018620 matches,
sellerdelivery alleligibleendpoints insufficient afterprovisionexpense .043219
or .086438, vs cash .052255. Whole dryplan noadmission/transport-or-provisions.
Do not claim this proves all native navigation flawless or exact full cashflow:
receiptretention32/item; older bread/wheat expenses not retained exhaustively.
Evidence build/r195-bankruptcy-{economy.json,chain.log,sales.log,draft.log,
expenses-final.log}; ignored R195LandRead/R195TradeRead helpers. No production
edits/commit/deploy/client/timeadvance. Structural balance needs a separate
accepted implementation; do not disguise as a reservation repair.

## Active — R195 dispatch / latency repair, 2026-10-19

User authorized fixing small trips AND exact delay causes. Main alone, no subagents.
R194 server stopped14:39:01: ResourceSiteHarvestLabour.operation throws excluded
cell during HOT work suspension (yield path). Saved stopped store to implementation
build/r195-stopped-store; same world restarted unchanged for baseline profiling,
invocation9ade3d4284004442aa413fa4c0352a8b, Java3136396. Do not reset world to hide it.
Implemented: distinct field-labour suspension event (no reauthorization of excluded cell),
net need at actual delivery horizon, separate delivery vs full round-trip timing,
bounded exact path validation reuse. Source15ae9f1b9402a5d4ca123638259e65601fb467ec
committed/clean, no push. Descriptor inventory changed: fresh world REQUIRED;
old295 snapshot rejects explicitly, no migration/repair of live data.
JFR build/r195-steady.jfr:1084Serverthread CPU samples,629GoodsTripPlanning,
512selected-trip preparation,428ExpeditionJourneyProof.require,446collision sweep
(overlap; not additive). Complete round-trip geometry rescanned at every admission.
Startup profile r195-baseline.jfr also includes structural initialization; do not
mistake that for steady-state cost. r195-baseline-health.jsonl retained.
Initialfocused+guardrails PASS2m20s; exact economic sow-withdrawal regression plus
NeoForge harvest/release tests PASS15s; finalfocused+guardrails PASS17s; detached
packagedJAR and pathnegativecheck PASS21s. Generic oldfullgate debt remains.
Copied stopped store recovered with baseline classes:225974/rev705847, three
Dawnbridge jobs25/26/27 residents3-31/3-13/3-7 had runningSOW clocks on absent,
alreadyharvested cells232/212/238 removed from sowing. NOT a crop obstruction.
Same3898edge roundtrip20checks602msuncached/31msmemoized (firstvalidationincluded),
not a whole-server speed claim. build/r195-inspection.log.
Deployinprogress: preflightPASS, baseline service stoppednormally; publishedmain
SHA58095cdd5274f12d1a2631fb02bb4c778ec7b57e6e7d5161d8bc8ab5abba5e7fede46798da179b6d53949620bdf16b56dd9e5cf8dae7d19633c46cf3366ecae4
Install session45660 selects frontier-v3-r195-r21-20261019,seed125. Priorworldkept.
Delivered: installPASS, freshworldpreflightPASS, start1792404650;
wrapper3178362 invocation3b326a3fdb4d49819c2dfeb2a18112d2,port25565;
freshDone+Frontierruntimestart15:11, deployverifierPASS. Fresh250tick check:
389residents,12towns,0conflicts/0pending/0readylag,noquarantine.
build/r195-{install,fresh-preflight,deploy-verify}.log,r195-live-initial.jsonl.
No claim of mature-world TPS gain, full HOT client acceptance or economic
equilibrium: serverworldfresh; pathcomparison is sameinput evidence only.
No live fast-forward/client inthisdelivery. Packtracked unchanged;
governance preexistingWIP preserved (scopeddocs updated,noblanketcommit).
Previous service stopped via systemctl/SIGTERM, no shutdown error; full world-save
sequence was not printed, so do not claim graceful save acceptance from that stop.
Current source baseline a4fb4821; older delivery facts below remain historical.

### Read-only economy / small-lot check after delivery

Prior read-only check (superseded by repair authority above): same invocation
healthy, live202420->205371,0conflicts/noquarantine.
Copied immutable checkpoint tick203000 (live snapshot rotation first raced copy;
retry immediate read+copy succeeded; no live store recovery/mutation).
Evidence build/r194-economy-check{.snapshot,.json,-health.jsonl,-final-health.jsonl,
-sales.log,-trips.log}; ignored read-only helper build/R194TradeCheck.java.
13HUNGRY/0STARVING, totalbalances1200. Westhaven balance.133978,bread2,noincoming;
Redwillow balance1.354673/free.431467,bread18/incoming2; Ironmeadow balance19.026136
butfree.333530,bread7/incoming4. Sunreach0unclaimedbread,357wheat,0coal with79bread
and5coal incoming; delayed supply not itself permanent bakery failure.
Retained last24k receipt sample51: bread32/199units median4,max35; wheat12/425
median33,max64; coal7/18 median2,max5. History capped32/item so NOT exhaustive
trip count; partial receipts and local expedition purchases are not independent
caravans. Actual90retained missions:24RETURNING,38OUTBOUND,20TO_SOURCE,5LOADING,
3UNLOADING. No donkey in this cut; one128wheat mission Southgate->Hearthvale.
True fragmentation independently confirmed: Ashcross->Dawnbridge seven concurrent
preload trips of bread1,1,3,3,13,15,19.13TO_SOURCE/LOADING missions carry<8total.
Source issue: TripDispatchPolicy.assess checks purchase>0 and deadline vsjourney,
but not urgentPurchase (net shortfall); finite deadline can classify optional
reserve demand as emergency even when net urgent0. Dawnbridge now21bread+105incoming,
purchase7/urgent0/deadline15294. Exact admission-time causes for all7not replayed.
GoodsTripPlanning also passes round-trip provisioning forecast as arrival delay
and dispatch horizon; need separate delivery-arrival vswholemissionduration.
Snapshot and source establish gaps, not proof every historical smalltrip invalid.
Liveperformance recent64PMmeans52ms then20.6ms,max546/330ms,readyLag0,pending0->2;
logged keep-up2.0–4.2s spikes. No causal CPU profile thischeck; do not blame all
performance on90missions. No codefix/commit/restart/timeadvance/client thisturn.

User accepted diagnosis and requested fix. Main alone, no subagents. Standing
authority commit/deploy, no push requested. Source:
 /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror
branch feat/baker-carry-orders-20260926, baseline de4610e7148181b0b3b4e45e8d45579b2677457b.
Pack /home/rd/proj/minecraft at96933a7, preexisting untracked.f0v-baseline/.
Detached /home/rd/proj/pm-r192-release.2FdYbP/source/pale-mirror.
Release/operations skills+references read, governance AGENTS/protocol retained.
No goal requested. Earlier history:
docs/archive/continuity-before-r194-20261019.md.

OLD live runtime /home/rd/far-frontier-server, servicefar-frontier-v3-live.service,
wrapper2205125, invocation40d68a6c1798487ea3c9ff81ee0df687, world
frontier-v3-r192c-r21-20261019 seed125 rulesr21 schema294 on de4610e7.
R193 fixed paid refill interruption, exact replay closes refill42ticks later.
No new quarantine; retained required incident194444 is historical.
RuntimeJava22 /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java;
buildJava21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2.

### Causes / committed fix

Actual snapshots build/r193-check.snapshot425044,r193-chain-current.snapshot431244:
all12food/grain saleable0,exports[], noSELLbread/wheat. Redwillow0bread/1wheat/8coal,
128.14cash, all budget wheat because189bread demand-189unbacked recovery=0.
Existing fertile soil waits48k cultivation export gate. Market history deletes
short absence/gap; lifetime minimumprices never age out. Other6towns437unclaimed
bread NOT proof all437safe to sell. Names1Northwatch,2Stonefield,3Dawnbridge,
4Redwillow,5Ashcross,6Hearthvale,7Clearwater,8Ironmeadow,9Southgate,10Mossbrook,
11Westhaven,12Sunreach. Peer quotes duplicated11times, not additive demand.

Implemented:
- Immediate essential-consumption alternative despite unbacked recovery intent;
  funded complementary restarts protected. Quotes share cash, actual matching
  reserves once. GoodsParticipantFunding essential-policy check prevents inherited
  ingredient CONSUMPTION_DEADLINE from opening direct-consumption budget.
- EconomicStockRelease: dated replenishment-prefix/safety/allocated inputs,
  not blanket96kreserve target for solvent sellers. No undated arrivals.
- Current funded export uses existing capacity/soil; only newland needs sustained
  signal. Existing-output cap uses eligible cells within horizon.
- MarketDemandHistory32timebuckets(+boundary), missing=0, repeatedreview replaces,
  rollingmeans, partialfill does not erase window. Codec schema295 rejectsold.
  Freshworld REQUIRED; user informed oldworld will be retained fordiagnosis.
- Focused funding/stock/history/codec tests; updated farming/economy governance
  docs. Unrelated governance WIP preserved.

### Evidence and in-flight checks

build/r194-final-focused.log PASS18s: economicplanner/funding/sourcing,
GoodsMarketPolicy, MarketDemandHistory+codec, area planner, registered cultivation
economicReview...SurvivesRecovery, FrontierPersistenceCodec, guardrails,
NeoForge compile. Additional funding-boundary regression session20616,
build/r194-funding-boundary.log: inspect terminal result.

Oldworld replay first3fixes with frozen294 build/r194-economic-core.jar:
425044->437044 PASS real cooperativeengine,noquarantine.5breadreceipts73units,
6wheat37,3coal13. Redincomingbread10; Ashcross/Mossbrook sow again.
NOT equilibrium: Red19hungry/1starving,West15/8 remain.
Evidence build/r194-core-recovery.{log,snapshot},r194-core-economy.json,
r194-core-sales.log,r194-chain-fixed.log. Do not decode old294 withnew295codec.

Final295 fresh actualengine run session58717, build/r194-final-cold.{log,snapshot},
fresh-r21 seed125 target54000. Lastseen30000healthy; inspect terminal.
Ignoredhelper build/R186Recovery.java, compiled build/r192-probe-classes.
No native HOT/client acceptance claimed; movement/adapters unchanged.

### Delivered — supersedes old/in-flight state above

Source a4fb48213e3a907161aef700468e18b91cf79e79 committed, clean. No push.
Funding-boundary regression PASS12s. Final54k engine run PASS, noquarantine:
all12towns98–144unclaimedbread,59hungry/0starving at snapshot54000, totalbalances
1200conserved. No settledtrade yet in this fresh54k phase; actual supply recovery
is supported by the oldworld replay above, not fresh starting stock. No claim
of late equilibrium or native HOT acceptance. build/r194-final-economy.json.
Clean detached packagedJAR verification PASS7s (r194-release.log).
Preflight PASS before replacement and again for freshworldabsence after install.
Oldservice stopped normally, oldr192cworld preserved. Newworld
frontier-v3-r194-r21-20261019 seed125/r21/schema295; start1792392123,
wrapper2646342 invocation10d5981839c54b72aac67bbc0a424044, port25565.
Installed/hosted main SHA512:
22468249bbaa76301eaae7c2e0de018402fa254833da126d97bdf2d2ea6f564fe3a3c1e97801b4cff5e20cd3afaadcaea3a582b034a325a0594654f93e7e717c
build/r194-install.log and r194-deploy-verify.log PASS. Firstverifier called before
socketready failedread-only; afterfreshDone+v3startup fullverifier passed, no
serverrestart/repeatedscenario. Initiallive238:0conflicts/0pending/0readylag.
build/r194-live-{initial,final}.jsonl contains fresh live checks. No client/time
advance inlive. Packtracked unchanged (.f0v-baseline remains); governanceexisting
WIP preserved, scoped docs/ledger updated but not blanket-committed.

Next: observe mature economics if user requests, distinguish remaining scarcity
from a new logic failure. Noautomaticpush.
No fullgreenclaim: R192 baseline10domain+1aggregate-native failures are recorded
debt; reuse unaffected evidence, no blind fullmatrix.
