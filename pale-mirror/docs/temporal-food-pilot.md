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

## Current work
Mapping complete enough to implement; actual protocol/deployment/recovery/native result
are not yet proven. Prior R326 WIP retained at checkpoint/provision-refill-r326 (5896a38b9)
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
