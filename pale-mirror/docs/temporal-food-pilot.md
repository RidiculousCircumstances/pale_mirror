# Temporal food pilot — one settlement

## Outcome and scope
One economically selected bread order in Redwillow travels through actual input delivery,
attended baking, and delivery of the resulting bread to a usable store. The ordinary
meal consumer then obtains/eats bread. This is not a claim of agricultural self-sufficiency
or sustainable nutrition of all twelve settlements. Existing economic policy, inventory,
worker authority, HOT/COLD physical writers and recipe quantities remain authoritative.

## Current executable map
- `FrontierV3OwnedProductionStations.Entry.advance` captures current economic demand;
  `StationSupplyPlanning.prepare` selects a finite `StationSupplyOrder`; currently the
  adapter directly sends `PersistentProductionStation.Prepare`.
- `StationDeliveryNeeds.read` turns that supply into material/fuel delivery needs.
  `FrontierV3OwnedLogistics.Home.updateDemands` publishes them; existing logistics owners
  select and execute actual TAKE/PLACE, retaining custody and interruption continuations.
- `FrontierV3ResidentEconomy.Home.reviewProduction` / `OwnedProductionPlanning` select
  an eligible worker against a supplied station. `PersistentSettlementActivity` sends
  Start. The station owner alone validates input and starts its machine.
- `FrontierV3OwnedProductionStations` supplies attendance/time; `ProductionStationReview`
  emits the fuel/recipe effect through the existing resource owner and native adapter.
- Transformed output creates a Collect need; logistics moves the actual output lot to
  storage. Clearing a machine OUTPUT port alone is NOT completed warehouse delivery.
- Meal admission and consumption remain household/resident owners. Correlate the new
  output lot through receipt/trace, not aggregate stock coincidence.

## Food balance and addressed readiness (2026-11-24)

The active living/geographic profiles use two 500-nutrition loaves per normal
threshold meal. Capacity/target are 2000, hunger starts below1001, and one
nutrition unit lasts24ticks at default metabolism: a normal meal replaces one
24000-tick day. Individual metabolism changes the interval. Starvation restores
the finite reserve through bounded meals; it does not create debt for missed days.
The recipe remains3wheat→1bread. Attended baking costs320work per loaf, four times
the80-unit baseline. Actual fuel still burns in elapsed simulation time.

Staffing's strategic review interval is an audit deadline, not a delay imposed
on new executable work. Supplied idle stations, vacant residents and delivery
request identities form its small readiness input. Changed readiness triggers
preparation through the existing addressed owner queue; unrelated stock quantity
or clock revisions do not restart that preparation. Its captured readiness stays
attached to the asynchronous decision/receipt, so a later change is reconsidered.

Station presence remains bounded to20ticks. Attendance-limited intervals request
renewal before expiry, allowing the asynchronous reply to return while the previous
interval is still valid. Work completion/fuel exhaustion keep their exact deadlines;
missing attendance cannot retrospectively earn work. Trace components
`staffing-review` and `station-attendance` distinguish readiness, approach and work.

This changes the pinned ruleset contents and nutrition units. Adopt it in a fresh
world/owner database; no old-world migration or mixed-rules recovery is provided.
Two-loaf demand requires a new field/fuel/capacity assessment. A successful order
or a short window of stocked food is not proof of sustainable self-sufficiency.

Cultivation's64-cell development limit bounds each new admission. Existing bare
but selected cells remain real pending till/sow work; they do not consume the next
admission's limit. Otherwise the small backlog hides the larger renewal requirement
from both land development and the workforce/tool demand calculation. The common
total-area limit, suitability, actual labour and crop growth remain authoritative.

Owner-driven cell selection applies the existing spatial ranking to all
independently admitted actions. A global harvest-first pass was removed: it
prevented every eligible sow/prepare action while any unoccupied ripe cell
remained. Nearby renewal and new admitted soil can now progress alongside
harvest. Growing, occupied, blocked and economically unrequested actions remain
excluded. This removes the selection barrier; spatial ranking alone does not
prove adequate harvest and renewal capacity for the settlement.

## Production appointments and dispatch (2026-11-24)

An accepted non-repair station supply can appoint its attendant before INPUT and
FUEL arrive. `HouseholdProductionJob.Work` distinguishes `AwaitingSupply` from
`Processing`: approaching/waiting has an order identity and a real worker grant,
but no operation, input bindings, paid work or consumption. At arrival the
household binds current INPUT batches only after input/heat readiness; station
Start independently checks the same current stock and grant. Withdrawal of the
promise closes the appointment through ordinary release. Repair target admission
continues to require its own exact custody.

After confirmed output and effect closure an attendant can continue the next
admitted supply with the same grant. WAITING_ORDER retains only an already
running successor preparation for that exact completed operation; an empty result
wakes the household and releases it. There is no unbounded wait for hypothetical
future demand. Ready meals win at these safe boundaries: the appointment releases
locally so the ordinary meal path remains reachable. Waiting attendants can give
courtesy movement to couriers without claiming an active machine clock.

Awaiting appointments do not add another production promise. Supply and pending
Start coverage are deduplicated by exact output identity. The household codec
uses a reserved empty operation identity for the waiting variant, while actual
operation encoding remains unchanged. No save migration or legacy runtime is added.
`productionWork` diagnostics distinguish the two states.

Urgent crop dispatch selects enough ready producer pockets to cover the consumer
shortfall, preferring fewer trips, rather than recalling all producers when their
combined cargo reaches one recipe. Already admitted macro departures and native
TO_STORE/DEPOSIT cargo count as incoming; their grants complete normally. Other
farmers continue toward useful loads. The minimum recipe and replenishment buffer
are separate: wheat consumption over the registered food lead time sizes the
buffer, bounded by the food target and physical load limit. The first missing
recipe can use several partial pockets immediately; once it is covered, ordinary
top-up selects pockets holding at least a recipe's input (or the final smaller
buffer gap). This avoids recalling several one-item pockets for every top-up,
without waiting for a complete buffer before restarting the bakery.

The food owner also retains the former ingredient-backed next-load fuel floor.
For one deterministic bakery it bounds the next load by unmet food demand,
warehouse STOCK wheat and maximum recipe batches, deducting other admitted
station material promises. Current INPUT and courier cargo cannot back this
floor. The shared fuel policy requests `max(current heat, next-load floor)`, then
deducts actual combustion/FUEL once. This keeps replenishment alive near the end
of a batch without admitting another machine operation or reserving imaginary
ingredients. Real courier/source/capacity and single-fuel-stack checks remain.
Other recipes retain their current-operation fuel policy.

## Pilot boundary
An explicit configured home selects only bread orders for Temporal. Each order keeps
one immutable identity (world, station, selected sequence/output) for its entire lifetime.
Other homes/recipes retain their existing path. Pre-existing orders drain normally.
Temporal owns SUPPLY -> BAKE -> STORE -> DONE; native adapters report actual facts and
cannot independently advance that sequence. Existing station/logistics/worker owners
retain execution and resource checks. No new resource ledger or duplicate worker owner.
A standalone Java SDK Worker avoids introducing Temporal/gRPC dependencies into the
NeoForge module layer. A bounded asynchronous HTTP bridge carries opaque plan bytes and
confirmed stage evidence. Workflow code receives no ActorRef, live world, native object,
wall-clock polling or direct inventory mutation. Game-thread code never waits on network.

Stage grants gate (1) new Prepare, (2) available station work/processing, (3) input/output
logistics need publication. Already admitted transfers and interrupted jobs must retain
safe closing/recovery. STORE completion needs an actual lot/PLACE receipt at declared
storage, not output pickup. Attempts repeat with the same order identity.

## Bounded overlapping batches (2026-11-24)

The bakery has one active preparation/production position and one prior dispatch
position. Once a fungible batch is transformed and its material effect is closed,
an order at STORE does not block planning and supplying the next economically
needed batch into the separate INPUT/FUEL ports. The completed output remains
owned by its original operation; the next worker/start waits until OUTPUT clears.
Two unfinished dispatches may coexist
when the next batch finishes first; a third admission then waits for delivery
capacity. This is backpressure, not an unbounded queue of retained workflows.

Each immutable output lot retains its own workflow, stage grant, observations,
PLACE receipts and actual produced/stored quantities. An old STORE closes against
its own output/remaining courier work even while the next lot occupies the machine.
An old reply cannot revoke the next lot's work or authorize its pickup prematurely.
Completed entries/grants are removed; common snapshots retain both unfinished
orders and re-query their same Temporal identities on recovery. Native station
snapshots retain one completed operation plus at most one successor supply.
Output release preserves that supply. If release wins the asynchronous preparation
race, the exact captured completed-machine basis also admits the successor; a
different manufacture or an occupied supply cannot be bypassed. Collect grants
use the old operation, while input/fuel grants use the new supply. Returning workers
retain their own activity but no longer reserve the released machine. The per-order
Workflow protocol/implementation and canonical owner codecs remain unchanged.

Confirmed `StationOutput` attendance completes at the workplace: the resident
enters CLEARING there and releases its ordinary authority grant without walking
back to the position where it was hired. This job carries no personal cargo.
The logistics owner retains output custody and dispatch. Transport, repair and
failed-admission cleanup keep their existing return destinations; this does not
change generic cleanup or skip confirmation of production completion.

Do not equate a small observed output with a defective batch-size policy. Current
readyBatch permits complete recipes from actual partially delivered input, rather
than waiting for an entire promise. Planning already chooses the largest bounded
backed batch. Plan admission now records planned batches/materials, and SUPPLY
records the currently ready batches; compare these to actual BAKE quantity before
changing this policy. Full-supply waiting or arbitrary work-speed changes would
not repair the proven dispatch serialization.

### Fuel-port capacity and retained deliveries

The first pipeline observation found a separate upstream refusal loop: real stock
snapshot130048 held two oak planks in the bakery's single FUEL slot, while
courier4-30/job338 carried one birch log. The fuel request selected another kind
without accounting for the occupied slot. COLD capacity correctly refused mixing;
the courier released/reborrowed and retried the same impossible deposit.

Fuel requests now retain the existing slot kind and cap replenishment by its
remaining room. The shared COLD capacity model exposes actual room by compartment
and item kind; the receiving facts treat a known full machine port as unavailable.
The existing receiver selector may return unchanged cargo to an eligible warehouse.
The courier reducer permits that station-to-warehouse change only with explicit
unavailable input; an ordinary fixed delivery still cannot silently change its
endpoint. Returning supplies is not evidence that the machine was supplied.
Unknown capacity remains subject to ordinary admission; native slot checks and
stock-owner validation stay authoritative. No reserved or spent stock is recreated.

## Recovery first
Use the existing stopped-world joint checkpoint mechanism, extended with a dedicated
Temporal persistence/visibility DB pair. Stop game/native effects, then stop Worker and
Temporal server before exporting DBs; include all archives and their identities/hashes
in the immutable checkpoint. Restore the entire set before starting Temporal/Worker/game.
An interrupted restore keeps the existing startup fence. An old checkpoint with no
Temporal component cannot silently restore an active pilot. The SDK's persisted history
is internal execution state, not a replacement for the Minecraft save.

## Checks that decide adoption
- Static single-controller map and meaningful order duplicate/out-of-order evidence tests.
- Real Temporal workflow execution and service restart/replay; no mocked success claim.
- Stopped joint checkpoint: advance, restore all stores, continue the same actual order.
- Geographic one-home native order to delivered bread and ordinary meal, with correlated
  evidence and timing/load. Prepare wheat/fuel only if needed; never manufacture the
  delivery, worker assignment or tested completion. Acceleration must preserve async I/O.
- Existing trace resolves an observed blocking prerequisite; do not wait out a known stall.
- Preserve a clean unaffected home as a routing/control check, not a whole-world campaign.

## Result
One-settlement geographic COLD pilot completed; detailed evidence and limits follow. Prior R326 WIP retained at checkpoint/provision-refill-r326 (5896a38b9)
and excluded from branch temporal-food-pilot, which starts at R325/doc ref4acf33d5e.

## Native delivery findings
Initial source/pack commits1d4c85da7/e0fc360 installed and fresh startup verified against
SHA5129ee4b455...24d98c5; initial combined point stop-1795453152-6030f8e8 restored.
Native world identifier is the dimension `frontier:graybox`, not a unique save. Workflow
IDs therefore include the existing registered incarnation UUID; mutable domains still
use the ordinary dimension owner identity. This was corrected before a native pilot
order was created (UI contained only explicitly named service probe).
At startup Redwillow resident:4-27 Nora Fox has a pre-existing bakery WORK; wheat72,
coal0. Do not wait indefinitely for that prior order to drain; prepare fuel through the
existing owner-mediated prepare_stock tool, documenting intervention. It is not a claim
of autonomous fuel supply. No Temporal game order/meal acceptance yet.

### Domestic cargo consumption and terminal outcome
First real order6374 made6 bread, checkpointed/restored at STORE (baked6/stored0).
In the restored run, resident:4-27 took6 from the bakery, ate1 during the existing ordinary
meal interruption, and placed5 in container:authored-54ab805e-3a91-3ed6-b751-e604d91a6417.
Residents4-2 and4-11 subsequently took bread from that same store. Trace
activity-b61c3bc9-a06e-4138-821f-f1ebbf75a55a.jfr (4822events/errors0), parsed under
build/temporal-food-pilot/post-restore-events.json. No resources or assignments gifted.
The initial terminal predicate `stored >= baked` wrongly required replacing the consumed
loaf before the domestic batch could finish. A supply order is an upper production promise,
not a paid exact-quantity freight contract. The pilot must preserve existing cargo meal
semantics: report actual placed quantity, require station output released and all remaining
matching courier trips beyond PLACE, then finish with explicit produced/placed evidence.
It must not call5 placed6, finish at mere pickup, or finish while another portion remains
at the station/in delivery. Trade fulfillment semantics are unchanged.
A completed pilot entry also releases its derived station grant if later ordinary selection
chooses a non-bread recipe; no permanent fence may leak to another recipe.
If produced output is exhausted without any confirmed deposit (e.g. a one-loaf batch
consumed during transit), close explicitly as NO_DELIVERY with stored0, not DONE and
not an infinite wait. Zero evidence is legal only for the completed STORE dispatch.
This outcome permits current economics to reconsider unmet stock demand.
Before testing terminal dispatch, native composition adopts completed exact logistics
replies without blocking and treats an unadopted reply as pending evidence. An owner's
published CLEARING alone cannot race ahead of its actual PLACE receipt. Clean-stop
uses the same adoption path after waiting only already outstanding replies.


## Accepted pilot result (2026-11-23)
Game code48432cd15556fcc003308ed68fb42f197aabc6d2; pack e0fc360. Same geographic
world natural-behaviour-map-r309-seed140-20261123 and owner DB, incarnation
9b7ddd97-6ede-415e-8ffd-03b554878e37. Actual installed SHA512:
`b127ebfccc82b7d002412feb42be71b8d1fa3891a8f5679bd22b359038779da7b59758439763bc721e7a18e60f3e285711a784efdb764a1b1b0cb1ba4510e5f1`.

Order6374 was selected by ordinary economics. SUPPLY709886 -> confirmed input709892 ->
BAKE709993 -> actual recipe output6 at724195 -> STORE724249. The active combined
checkpoint stop-1795454078-bdc4e236 held baked6/stored0 and was restored before delivery.
The same Temporal RunId survived. Ordinary courier4-27 took6, ate1, and placed5 in
container:authored-54ab805e-3a91-3ed6-b751-e604d91a6417. Other residents collected bread.
After the terminal correction, retained actual stored5 was adopted, STORE evidence
reported produced6/placed5 at755201, and the SAME Workflow finished DONE at755225.
The household meal counter rose296 ->302 while that newly baked batch was the only
remaining bread (prior batch had exhausted before baking). Economic selection then
started the next Workflow/order6845 automatically; no sustained rate claim follows.
No resources, routes, worker assignments or successful effects were fabricated.

Checks: component duplicate/foreign/premature evidence and replay; one-loaf exhausted
cargo -> explicit NO_DELIVERY; native/worker compilation; packaged JAR verification;
pack index183 plus missing/corrupt joint-archive checks. Actual service probe and
geographic native observations are separate evidence. Deployment verification after
restoration checks installed checksum, fresh service/startup and the retained world.
Evidence: implementation ignored build/temporal-food-pilot/native-result.json,
active-checkpoint.json, native-progress*.json, *verify.log, parsed pre/post-restore JFR
and deployment receipts. This is an observed pilot, not a repeatable HOT acceptance suite.

### Operational use and limits
- UI: http://192.168.0.103:8096/namespaces/pale-mirror-food-pilot/workflows ; readonly.
  Open order ending6374 for actual quantities/history; next6845 is an ordinary new order.
- Native log marker PM_TEMPORAL_BREAD links workflow, tick, output lot and PLACE receipt.
  Worker logs: user unit far-frontier-temporal-food-worker.service. The Worker SDK and
  its immutable release directory are separate from the Minecraft mod/classloader.
- Current optional runtime descriptor `.frontier-v3-temporal.json` selects only
  settlement:4 bread and the exact Worker release. Existing start/stop checkpoint hooks
  coordinate Minecraft, owner PostgreSQL, Temporal PostgreSQL and visibility PostgreSQL.
  Initial and active-order joint restore actually ran; arbitrary HOT crash boundaries
  and storage-failure recovery were not exhaustively tested.
- Tests used COLD execution plus supported100TPS advancement to cross daily schedules;
  restored20TPS afterwards. No client/HOT region/trace remains active. This does not prove
  HOT movement, combat latency, scale performance or sustainable food for all12 homes.
- Bridge stage queries currently use500ms pacing; observed notification latency is
  roughly a second, not a measured minimum for Temporal. High-frequency execution remains
  in the game/Pekko contour. Evaluate this boundary before widening rollout.
- The broader behaviour-map goal stays paused. Prior R326 WIP remains preserved/excluded.

## Follow-up decision: rules, calculations and process continuation

Source/documentation assessment, 2026-11-23. This is a proposed implementation
boundary, not a deployed incremental rule session or a performance acceptance.
For the observed food/cargo/route slice, no missing responsibility currently
justifies adding PIE, Salsa or another general incremental computation engine.
Use Drools for derived policy/readiness, the existing calculation service for
route work, and Temporal for the lifetime of adopted business processes. Broader
adoption remains separate from the completed one-home pilot.

### What exists and what must change

- `ResourceStockRules.admits` and `OwnedCombatRules.admits` acquire a pooled
  session, insert whole state/request objects, fire rules, then dispose it.
  Their predicates include Java methods such as `current(state)` and
  `permission.permits(request)`. This provides rule-based admission, but not a
  retained, fine-grained dependency graph across successive owner updates.
- Drools property reactivity concerns declared fact properties and patterns.
  It does not discover arbitrary dependencies inside Java route/forecast
  algorithms. A retained decision scope needs typed fact projections and explicit
  insert/update/delete from authoritative owner publications. Merely retaining
  today's coarse snapshot predicates does not establish fine-grained reuse.
- `PedestrianPreparationWaitIndex` already retains addressed subscriptions and
  delivered reads. `CooperativePedestrianPlanner.complete` distinguishes
  unconsumed results from evictable derived cache entries. Keep these obligations
  while changing the implementation; neither a rule activation nor cache presence
  means that a consumer has adopted a result.

### Responsibility map

| Responsibility | Boundary |
| --- | --- |
| Economic need, eligibility and admissible next action | Drools rules over scoped derived facts; economic forecasts supply scores/deadlines rather than arbitrary operator orders |
| Supply/bake/store or another adopted long process | Temporal Workflow, retaining process identity and confirmed stage evidence |
| Pure route/forecast computation | Existing bounded worker service, immutable inputs and resumable algorithm cursors |
| Equivalent in-flight requests and subscriber delivery | Domain-neutral calculation service with typed keys, per-consumer lifetime and addressed completion |
| Reusable completed, unpinned results | Memoization cache; evaluate Caffeine as a replacement for this concrete cache responsibility only |
| Consulted geometry and route validity | Navigation's actual dependency footprint, movement profile and passage scope; unrelated world revisions must not invalidate a route |
| Reservation, item custody and Minecraft effects | Existing authoritative owners/native executor; derived facts grant no extra physical authority |

Retained Drools sessions are derived local state with one serial access boundary
per decision scope. They are rebuilt from canonical publications after recovery;
they are not a second authoritative world store. Do not share one world-wide
session, retain one session per tick, or mutate a session concurrently from game,
worker and Temporal threads. Keep a session outside replayed Workflow code;
versioned policy requests/results can cross that boundary. Persisted process
ownership and the local calculation implementation must remain separable.
Apply coherent batches of known owner publications within the decision scope;
a projection revision does not manufacture an atomic snapshot of independent
owners. Authoritative effect admission still checks current custody/authority.

### Concrete food/cargo facts and transitions

Separate cargo lots/custody, receiver capacity/access, route request/result and
process stage. Each projection carries its authoritative revision/identity.

1. A legitimate carried-food meal changes cargo16 to15. Refresh the remaining
   transfer manifest and validate the retained receiver; preserve the route when
   its own prerequisites remain valid. Current
   `FrontierV3OwnedLogistics` couples `changedPortion` to generic destination
   selection, and `FrontierV3OwnedCargo` can discard unfinished selection as the
   body moves. The retained trace shows the resulting eight-route wait.
2. Receiver capacity/access changes reconsider that receiver and affected action.
   An eligible smaller cargo is not an automatic reason to search every store.
3. A changed consulted geometry fact invalidates the affected route. An unrelated
   cargo/economic revision does not. Query equivalence includes actual traversal
   permissions and geometry compatibility, not just matching coordinates.
4. An incomplete route is explicit pending calculation. Missing data is distinct
   from a proven absence/no path. A rule may derive calculation demand; it must
   not perform expensive search in a constraint or consequence.
5. A result can wake all current subscribers. Drools retracting a logical demand
   is not automatic cancellation of externally submitted work. Removing one
   subscriber cannot cancel work still needed by another; stale completions are
   checked against the current request generation before use.
   Similarly, retracting a logically derived eligibility fact does not undo TAKE
   or cancel an admitted native effect. The execution owner handles interruption
   and closing. Process/query identity is distinct from source revision and cargo
   quantity, so a refreshed fact cannot silently replace the whole operation.
6. Sowing and harvest are independently eligible actions. Remove the current
   ripe-only field selection barrier; urgency comes from economic need and crop
   renewal. Existing ripe crops must not make eligible empty cells ineligible.

Scope worker/household facts to the relevant decision, coalesce source updates,
and update changed facts instead of reinserting the entire world. Rule firing
limits do not bound the CPU of a large join or Java predicate. Keep costly
forecasting/search outside rule evaluation and measure projection/matching cost
before widening retained sessions.

### What a new dependency engine would have to earn

Reconsider an incremental task engine only after identifying a concrete consumer
with expensive intermediate pure results and dynamic dependencies that remain
awkward or duplicated after the above split. It must demonstrably replace existing
dependency/continuation code, support bounded memory and subscriber cancellation,
and improve selective recomputation without duplicating Drools or Temporal.
PIE's task/resource stamps fit that question more directly than a cache, but
adding another framework has no demonstrated benefit for this slice yet.

The discriminating acceptance cases are quantity-only cargo change, invalid
receiver, relevant versus unrelated geometry changes, shared request with one
subscriber cancelled, and a late stale result. Also require sowing progress while
ripe crops remain. Inspect existing coverage first; use pure checks for policy
and request lifetime and native checks only for actual delivery/field effects.
No new long accelerated run is needed to decide this architecture. Normal20TPS
is required for latency/throughput claims; 100TPS does not scale external work.

References: [Drools10.2 property reactivity](https://kie.apache.org/docs/10.2.x/drools/drools/rule-engine/index.html),
[Caffeine asynchronous loading and shared futures](https://github.com/ben-manes/caffeine/wiki/Faq),
[PIE dependency/stamping API](https://github.com/metaborg/pie/blob/develop/core/api/src/main/java/mb/pie/api/ExecContext.java).

### First implementation: retained material receiver

`CargoManifestRefresh` projects the actual remaining unclaimed lots from the
resource publication. A refresh requires the same account custody/presentation
and a nonempty subset of the original lots; it cannot increase the load or revive
a delegated/claimed manifest. It updates only the existing order's portion.

`CargoReceivingRules` keeps Cargo/Receiver/Approach facts in one derived session
per visit. Only changed facts are updated. TMS derives KEEP, REFRESH_MANIFEST or
SELECT_RECEIVER; absent knowledge yields WAIT. The KieBase is initialized when
the logistics host opens; sessions close when their visit changes, the job retires
or the host closes. Physical source loading, HOT/COLD transitions and temporary
leases do not invalidate a declared receiving destination.

The registered logistics adapter adopts this advice through its existing owner
command. It preserves the admitted destination/goal on a legitimate cargo
remainder and invokes the existing selector only on SELECT_RECEIVER. Authoritative
custody, pending-transfer closure and native/COLD capacity admission remain in
the resource/execution owners. Receiver facts describe semantic availability;
they do not claim a native free-space observation or reserve physical slots.

Trace component `cargo-receiving-policy` records changed-fact decisions with
actual quantity, retained-contact status and receiverSelectionRequired. A native
REFRESH_MANIFEST plus actual PLACE of that remainder, same receiver/contact and
no receiver selection is the useful acceptance boundary. This is not the full
food-policy migration, global navigation fairness fix or independent sowing fix.

Native acceptance, 2026-11-23: game commit `815fee447` was installed into the
same geographic world and observed at ordinary 20TPS, COLD, with no players or
injected stock/jobs. Redwillow order7719 produced eight bread. Courier4-30's
job `work:courier-resident-4-30-262` took8 at19:27:29UTC, yielded to its household
meal, then published the remaining7. The session derived REFRESH_MANIFEST at
tick924050 and subsequently KEEP for the adopted remainder. Actual resource
transfer PLACE7 closed at19:29:18UTC into the same declared warehouse. Every
TO_DESTINATION publication retained support(-2149,71,2843); no full
`cargo-receiving` selection occurred between refresh and deposit. This proves
the narrowed dependency and successful owner adoption/transfer for that case.
The 88.7seconds from refresh to deposit include movement/ordinary scheduling;
this is not an end-to-end latency improvement or HOT acceptance claim.

Retained evidence: ignored `build/cargo-receiving-20261124/native-result.json`,
`actor-timeline.json`, deployment receipts and stopped recording
`activity-922dc951-1e11-4ca1-b770-c28127f16c3b.jfr` in the server activity directory.
The recording closed with errors0/evictedKeys0. Focused checks passed12 existing
logistics-owner tests and3 rule tests, including receiver rejection/recovery,
missing/mismatched approach evidence and incompatible cargo. Packaged-JAR and
fresh-process deployment verification passed. The trace was stopped afterwards;
the server, economy service and unchanged Temporal Worker remain running.
