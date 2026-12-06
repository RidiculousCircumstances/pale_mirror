# Supply planning and consolidated trade

Accepted 2026-10-13. Main implements alone. Scope: current food, quarry,
production and trade; no hive, combat, construction or historical-world migration.

## Product and responsibility contract

1. A resident has one stack of work cargo and a separately bounded food budget.
   A real finite pack animal adds cargo capacity. Capacity declarations cannot
   silently displace tools, existing personal goods or prepared effects.
2. Settlement replenishment uses lower/upper stock thresholds with consumption,
   delivery lead time, protected reserves and existing supply promises.
3. Commodity lot sizes and trip loading are separate rules. Bread prefers64,
   never an unconditional minimum. Coal/stone have distinct declared policies.
   Money, actual supply and receiving space bound every purchase.
4. A single seller-arranged trip to one receiver can contain multiple exact
   allocations and commodities.100bread is100, not128. Roster covers actual
   capacity; no automatically idle GUIDE. No multi-stop routing in this cut.
5. A small trip needs a deadline/critical downstream-shortage justification,
   not merely an empty machine. Existing incoming promises prevent duplicates.
   Persistent urgency remains visible as chronic shortage, not a false normal.
6. A pure isolated supply planner consumes typed immutable stock, consumption,
   recipe and capacity facts and returns produce/purchase demands and deadlines.
   No Minecraft, jobs, containers, navigation, mutable state or family branches.
   First content is wheat+coal->bread and independent stone stock demand.
7. Settlement management owns decisions, trade owns consent/payment, logistics
   owns loading/roster/mission, UAE owns exclusive activity and the resource
   ledger alone owns title/custody/claims. Providers adapt owner facts to the
   planner. Planner output is advice, never a reservation or execution receipt.
8. Before external reservation/publication validate workers, actual transport,
   provisioning, funds and receiving capacity. Publish accepted obligations
   atomically. Partial deliveries settle only actually received allocations;
   pending/restored receipts remain exact. Food and sale cargo are distinct.

## Overdue supply recovery (2026-10-15)

### R195 departure timing and net requirements (2026-10-19)

ExpeditionTiming separates delivery from the complete mission duration. Seller
delivery reaches its customer on the outward leg; buyer collection must travel
out and bring cargo home. Procurement comparison and small-trip admission use
delivery time; provisions, worker cost and delivery pricing retain full duration,
including return and the persisted handling/margin policy. Capacity backtracking
retains both forecasts, never reuses arrival time as full journey cost.

A finite depletion deadline alone cannot authorize an extra tiny reserve trip.
The supply policy checks direct consumption through actual arrival plus next
review against stock, existing incoming commitments and secured production.
Input/fuel deadlines remain owned by net production requirements. The result is
explicit in each TripDispatchPolicy.Goods declaration; there is no permissive
default. This prevents duplicate urgency for already covered demand; it does
not assert that every outstanding shipment is physically progressing or turn
an unknown ETA into a guaranteed receipt. Small genuine recovery loads remain
legal; normal mixed loads still consolidate according to commodity policies.

### Reserve replenishment versus near-term shortage — R189, 2026-10-18

Demand retains a separate `urgentPurchase` subset of its full purchase advice.
The full reserve completion time is never subtracted from the first output
depletion deadline. Recipe/input timing considers existing input coverage,
downstream consumption and the next missing operation; fuel retains its actual
heat conversion and already available process energy. Input quantities needed
to bridge the procurement lead window are distinct from later reserve filling.
Different production branches share forecast input accounting. This remains
advice: no estimate awards output, places a job or fabricates delivery.

Supply urgency retains a nonzero urgent subset and its applicable deadline.
Departure separately compares that remaining supply deadline with the selected
journey forecast, as specified below. Delivery material expense and crew-time
valuation apply to either organizer's candidate, not only buyer collection.
Exact funded cash terms follow the R189 trade-contract amendment; no urgency
branch can override a buyer ceiling or release an unaccepted obligation.

### Departure versus deferral — R191, 2026-10-18

Aged quotes trigger reconsideration, not permission for a small dedicated trip.
`TripDispatchPolicy` consumes the supply owner's net purchase need/deadline,
commodity load preferences, conservative route duration and the next review
interval. A consolidated preferred load may depart. A smaller load is deferred
while another review still leaves delivery slack; it may depart when further
delay would miss the need, including already-late partial recovery. Thus one
unit of fuel can still save production without a hard minimum shipment size.
An optional reserve remainder with no finite need deadline may remain deferred;
there is no promise that waiting manufactures a larger supplier offer.

Local manufacture versus procurement remains owned by supply/economic planning.
Confirmed arrivals and feasible own-production coverage reduce its purchase
advice; dispatch cannot invent a production promise or treat deferral as incoming
stock. Among departing alternatives, procurement still compares goods, provisions
and crew-time value; exact cash limits remain enforced. This is bounded preferred-
load consolidation with deadline-aware deferral, not an optimal temporal packing
solver or a new valuation of residents' wages.

Deferred offers remain in that comparison: filtering a cheap nearby deferred
offer out would falsely favor a costly distant trip simply because it needs to
leave earlier. If the best offer can wait, selection can consider another due
resource instead. If exact journey preparation shortens a provisional forecast,
the revised deferred alternative remains in the comparison without publication.

Regional estimates screen candidates without full-route/crew fan-out. The
selected mission's exact forecast rechecks the same departure policy before
publication. Deferral publishes no contract, claim, assignment or cash hold.
Already accepted contracts retain their terms and continue normally across
restart. `DEFERRED_FOR_CONSOLIDATION` explains the new no-dispatch decision.
The persisted historical maximum-wait field remains readable under the existing
schema but no longer authorizes departure; no new timer/scheduler is introduced.

### Warehouse scope — R169, 2026-10-16

The settlement adapter supplies aggregate eligible warehouse stock, not the
bootstrap depot account. Timed incoming shipments are joined by their exact
receiver within that same commodity-specific scope. Alternative storage quotes
share one demand and budget; draft reservations are re-evaluated before another
parcel is admitted. Multi-commodity trips use one exact endpoint pair. Storage
selection and receiver lifecycle remain outside the pure supply planner.

### Backed production versus intent (2026-10-16)

Normative procurement lead time ranks possible recovery choices; it is never
evidence that missing goods will arrive. Timely new-production coverage requires
currently available or logistics-timed inputs/fuel, declared capacity and completion within the
consumption deadline. Shared pure forecast allocation prevents counting the
same stock twice. The uncovered remainder retains recovery/input demand and
the finished-product purchase fallback, including partial coverage.

An existing output promise with an unmet owner-declared dependency cannot hide
that output's purchase need. Its exact job remains in place; the planner does
not create a duplicate job. Without per-job promise partitioning, this check
conservatively withholds the affected product's aggregate pending output.
Station-held energy remains reported by the production owner, not reinterpreted
by the planner.

Admitted incoming quantities still prevent duplicate commodity procurement.
`ShipmentDeliveryForecast` supplies an explicit timing estimate or uncertainty
reason. Only the timed subset can support new-production forecasts; never replace
unknown arrival with a fixed lead-time guarantee. Participant advice
is derived afresh per immutable state, so delivery, loss and station changes
change the next normal policy review. Unfilled quote reconciliation stays in
the existing market owner; accepted contracts are not cancelled by advice.

This correction does not add mineral-exhaustion forecasting, a strategic
survival optimizer, free goods or guaranteed rescue from resource scarcity.

### Logistics-owned delivery estimate (2026-10-16)

`DeliveryEstimate` is read-only relative simulation time, not a receipt, countdown,
route search, reservation, guaranteed upper bound or second movement clock.
The transport owner uses the accepted compressed whole itinerary, the slowest
retained group position/pace, destination handling allowance, review cadence and
the persisted expedition duration margin. Source-delivery uses the outward leg;
buyer collection uses the return leg to the buyer. It does not mistake an
intermediate regional segment for the whole delivery. Distance projection uses
compressed 3-D runs, not a fresh per-block search or straight-line shortcut.

Preparing/loading, an unknown/off-route position, pending route calculation,
known current-leg barriers, a group held for supplies/activity, unavailable
receiver capacity, unloading and pending commercial acceptance are explicit
uncertainties. HOT body ownership without a current progress observation is also
`PHYSICAL_PROGRESS_REQUIRED`: a saved handoff pose cannot prove native progress.
The pure planner does not consume ephemeral client positions. This first cut
therefore provides timed coverage for retained COLD travel; it does not claim
live HOT ETA or measured congestion prediction. COLD distance is conservatively
measured at retained checkpoints, not decremented by wall time. Future changes
to route or receiver can invalidate any estimate; the next state view reassesses.
The existing shipment diagnostic JSON includes reason, timing components and basis.

The settlement adapter joins exact remaining contract claims and same-owner
shipments to the already-counted incoming quantity. Delivery estimates do not
add stock. The pure planner allocates physical and timed input tranches once,
adds their readiness time to production duration, and retains the finished-good
purchase fallback for late/unknown tranches. Existing jobs get input precedence;
their aggregate output remains conservative until the production owner can
supply per-job remaining completion timing. Neither trade payment nor physical
unloading is executed because an estimate has expired.

A missed consumption deadline is not evidence that local production is useless.
The pure plan distinguishes timely `production` from `recoveryProduction`.
When no declared process can meet the deadline, the earliest available recovery
process still propagates its input/fuel requirements. Late recovery does not
subtract emergency purchase advice or become a timely receipt. These are
alternative recovery opportunities, not two admitted output promises; normal
stock/commitment review recomputes demand after real admissions and deliveries.

The existing closed `SupplyCapacityPort` also supplies remaining dependencies
of already admitted production. Those dependencies survive missing new-work
capacity and full coverage by promised output. The production owner alone
interprets its phases, reserved ingredients and station energy. For bakery,
pre-load jobs retain their ingredients already; unpaid energy becomes a fuel
dependency. Station heat is allocated once. In-transit fuel covers procurement
quantity, not timely downstream output without an arrival bound; stored fuel
is still not permission to execute an unheated recipe.
The same station energy forecast serves internal hauling and supply advice.
The generic planner knows neither bakery phases nor container layouts.

An unfunded buy quote expresses desired quantity and a unit ceiling capped by
the total available budget. It is not a reservation of that quantity at the
ceiling. Matching chooses an affordable partial quantity at the actual seller
ask and the sole financial ledger reserves the exact amount. Zero money still
forbids buying; repeated reservations cannot spend the same budget twice.
No new money, free trade, unknown counterparties or invented stock are allowed.

Execution admission and read-only diagnostics share the owner's typed resource
wait: station custody, machine operation, pending fuel effect, occupied output,
insufficient heat or output storage capacity. Absence of a calculated route
does not override an earlier resource wait. All new planning facts are derived;
no new durable state or alternate execution path is introduced.

## Connected implementation increments

- Trace current purchase, matching, admission, group, transfer, settlement,
  interruption and recovery paths. Source findings: buy-any-deficit policy;
  immediate reservation before available transport; one claim per mission;
  optional inert GUIDE; animal roster requires one carrier per shipment;
  body-exclusive courier execution cannot own concurrent shipments.
- Introduce planner contracts and the producer adapter; wire its output into
  stock/production advice and public purchase policy, with ruleset-pinned
  thresholds, batches, waits and food/cargo capacity. Retire duplicate advice.
- Introduce bounded trip selection/pre-admission from compatible quotes and
  exact source allocations. One receiver; no long reservation waiting buffer.
  Transport choice and cargo assignments must cover the complete selected load.
- Generalize the retained transport loading/unloading protocol for a single
  physical asset carrying multiple obligations, preserving one active execution
  and explicit continuation. Integrate existing common item transfer, service,
  group navigation, provisioning, death and terminal/retirement paths.
- Update codecs/schema, selected fresh-world ruleset, diagnostics, architecture
  and native scenario. No implicit conversion of the existing R128 world.
- Accepted addition: one producer-declared unit navigation profile owns physical
  width, height and allowed step/drop. Preserve it across movement, damage,
  HOT/COLD and snapshot recovery. No profile inference from ActorKind, profession,
  activity or ID. Bind the actual profile at navigation/service admission,
  route execution/replay and group geometry; include it and adjacent footprint
  dependencies in route-cache validity. Minecraft validates the observed body's
  dimensions; profile knowledge cannot fabricate arrival or ignore collisions.
  Storage selects a fitting declared service station before obligations bind;
  an unavailable wide-body station is not solved by loosening arrival tolerance.

## Claim-specific checks

Focus on100bread without rounding; mixed100bread/64stone/8coal; single-worker
and finite-animal capacity; rejected admission leaves no worker/resource/funds
reservation; actual partial acceptance; intervention during loading; interrupted
HOT/COLD/restart continuation; small persistent demand eventually served;
noncritical coal shortage not automatically urgent; duplicate incoming promises
not double-counted. Reuse unchanged navigation/accounting coverage.
One connected native scenario should resolve the real consolidated-trip loop;
no repeated whole-platform campaigns. Passing model checks is not M3 or deploy.

## Module relations

SettlementSupplyPlanning and closed SupplyCapacityPort adapters read existing
stock, nutrition and station owners -> pure SupplyPlanner returns advice ->
GoodsParticipantPolicy publishes bounded quotes -> GoodsTripPlanning groups
compatible exact allocations to one receiver -> GoodsTripAssembly preflights
actual people, asset, stations, provisions and funds -> the existing transaction
publishes trade claims and one transport mission. No advisory layer owns a wallet
or physical resource quantity.

TransportCargoExecution serializes each holder's parcel operations; the transport
mission Strategy supplies continuation to the common group and UAE mechanisms.
Shared navigation consumes actor profiles and common terrain geometry, never
trade-specific obstacle rules. Minecraft observes the actual body and containers;
existing witnessed transfers settle exact custody and recipient acceptance before
commercial title/payment. Return and responsibility retirement remain group/mission
outcomes, not a side effect of unloading one parcel.

UnitNavigationProfile is an immutable canonical declaration. ProfiledPedestrianGeometry
decorates existing read-only geometry; KnownPedestrianRouteKnowledge binds its
profile-specific views/cache. ActorStorageApproach selects facility-declared
interaction stations. The body controller validates construction dimensions;
actuation validates the same retained profile when executing. A profile never
selects jobs, takes service access or grants arrival. Present content covers
walking residents, ground bioforms and donkeys; unsupported locomotion is not
silently treated as pedestrian capability.

## State

Source implementation complete. Pure planner/capacity adapters are connected
to participant purchasing and production targets. A finite single-recipient
manifest is preflighted against an immutable reservation draft, then published
with its group/supplies in one transaction. GROUP_MEMBER owns each holder's
execution; parcel effects remain shipment-owned and serialized on that holder.
Closed mission ports supply checkpoints, resumption and cargo presentation.
Individual internal shipments retain their independent COURIER owner.

Ruleset frontier-v3-quarry-graybox-r10 (selector26) selects these semantics;
fresh state schema284 rejects the old disposable world. Existing r9 is not
silently reinterpreted. Personal carrying retains physical tool/pocket capacity;
work cargo is one stack, planned personal food8items, pack capacity6slots,
trip selection up to4cargo stacks. Bread prefers64, stone128, coal8; maximum
ordinary accumulation12000ticks remains distinct from deadline dispatch.
Supply lead times are declared policy estimates, not route receipts or guarantees.
Actual mission admission/departure rechecks its retained round-trip route proof
and provisions. Pure recipe planning includes first-input lead time and propagates
the latest required input deadline; an empty fuel store alone is not urgency.

Mixed admission, exact unchanged balances before reception and state roundtrip
passed. Both connected walking/animal COLD kernel executions loaded, delivered,
settled, recovered in flight, returned and retired their former authority.
Rejected worker preflight changes no inventory or binding sale obligation.
Observed source loss disposes only its exact parcel; shared execution/mission
and other commercial/resource claims survive. Exact partial payment regression
also passed. These are model/runtime facts, not graphical product acceptance.

Native check1 stopped for an incorrect exact-volume oracle; no product finding.
Native check2 loaded all4real parcels but exposed the common native final-node
alignment circular prerequisite for a wide body finishing in an adjacent column.
Correction stays in the Minecraft navigation boundary: finite current-path
endpoint alignment, actual swept collision/support and normal MoveControl.
It must not change semantic arrival, choose another task/route or teleport.
All32 focused native navigation checks PASS. Native2 also exposed a second
confirmed defect at6401: supply replanning checked only personal food targets,
omitting the animal's revision-bound assembly movement. The supply owner now
defers replacement while any group member is moving/eating; it does not discard
old physical authority or manufacture arrival. Native2 is a product failure,
not an observer timeout. Focused negative and serial boundary checks83/83 passed;
packaged-JAR verification and guardrails passed. A broad check was invalidated
by concurrently rebuilt class/JAR files (later ClassNotFound errors); it is not
claimed green. Its affected classes and fixed catalog were rerun serially;
successful unaffected suites are reused. Native3/4 did not complete. Native4
timed out during loading with the actual wide body adjacent to its selected
station; alignment alone has not fixed the connected loop. Owned native tasks
were stopped with durable save. Connected acceptance remains open while the
requested general profile and fitting service geometry are being implemented.
Native5 exposed a cooperative preflight exception leak before admission; normal
pending route work now retains its declared continuation and publishes no draft
reservations. The focused waiting regression passed; native6 then actually admitted
the real four-parcel mission without that quarantine. Native6 stopped during loading:
the typed alignment rejection was MISSING_SUPPORT, because its centre-line support
check rejected a wide body physically contacting the edge of the raised apron.
The common physical observation boundary now supplies actual dry footprint contact
for ground refresh/alignment, not an invented full platform or looser arrival radius.
The raised-overhang regression and all34 focused native navigation checks PASS;
earlier fixture roof collisions were diagnosed explicitly, not "fixed" by ignoring
block collisions. Native7 loaded/departed, survived restart and actually accepted
all3commodities, but return exposed a dependency-order bug: private inventory
projection prepared attachment custody before the body insertion journal's durable
permit, so loss of HOT demand stranded an uninserted body plus PREPARING storage.
The common body controller now obtains its durable insertion permit first, then
runs dependent initializers; it does not relax pending-inventory fences or invent
physical confirmations. Seven selected body-custody/actuation checks PASS.
Native8 accepted all three commodities, released the pack's attached custody
and actually moved home in COLD. It exhausted its wall-clock wait because declared
virtual advancement ended before sufficient return travel time; no new freeze
was established. The return target is now60000 with the supported180000ms
advancement bound, not looser semantic arrival or forced receipts. Native9 was
rejected by scenario validation before launch; native10 accepted the goods but
its single60000target exceeded the operator's24000tick-request bound. Native11
declares two permitted steps38000/60000; the missing release between held targets
was found at38000 and corrected. Return-only checking resumes native11's exact
saved world/artifact and observed mission/animal identity, instead of replaying
the already accepted initial loading/delivery. Segmented evidence must be labelled
as such; the original failed native11 manifest is never relabelled green.
Static source/counterexample inspection found that first-batch input availability
was incorrectly used to promise a complete volume before missing inputs arrived.
Pure planning now bounds feasible batches by total grain/fuel supply timing as well
as machine time;7focused planner checks, preparation/package and guardrails PASS.
Explicit camera targets improve the native7 images, but the native8 departure
frame still partly occludes the donkey. Frames alone are not full acceptance.
Return continuation observed exact CLOSED/COMPLETE and both participants home;
an explicitly recorded ordinary6000tick input covered retained history review.
Terminal read at75253 confirms first group absent, same animal UUID alive and
a different three-parcel mission already returning after reception. This establishes
connected first-cycle return/retirement and subsequent reuse, not a single all-green
automated manifest. Evidence is native11 + its same-world/same-build continuation
and build/consolidated-return-terminal-evidence.log. Global zero-mission/zero-budget
is not a valid terminal oracle when normal autonomous trading can start again.
Offline final snapshot43374 also confirms the exact first mission/group/budget
absent, no old-group current/suspended execution or movement references, and the
living profiled animal assigned to the subsequent mission. Its closure log is
build/consolidated-return-offline-closure.log. Owned native processes stopped
normally with all dimensions saved and isolated game/RCON ports closed.
Visual probes confused actor INDEXED with replica OBSERVED_CURRENT and chose an
unsupported exact-Y camera anchor. Actual same-UUID indexed HOT movement was
observed, but full graphical/manual/M3 acceptance is not claimed. No more whole
replays or camera-only campaigns for confidence; release/manual testing is separate.
Live R128 remains unchanged. Deploy/commit/push not implied by this work order.
