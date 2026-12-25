# Resident behaviour, safety and group transport migration

Accepted user scope: restore previous v3's working group transport/expeditions,
non-work behaviour and civilian evasion in the independent-owner checkpoint
runtime. Source baseline72fab71ec; Minecraft1.21.1/NeoForge21.1.248 unchanged.
Current ordinary MAIN remains the accepted trade release until verified adoption.
No companies, housing construction, automatic structural repair, hive or scheduler
replacement. Settlements remain the economic participants. Fresh worlds only.

## Dependency map before changes

| Existing behaviour | Keep/adapt boundary | Missing current connection |
| --- | --- | --- |
| ResidentRoutines / ResidentRoutine.Kind | Keep STROLL/LOOK_AROUND/GREET/STRETCH/SIT, hashed cadence/cooldown, authored REST seats, bounded target selection and visible gestures | Old row/admission accesses aggregate assignment, inventory, seats and movement; current household owns food/production and common body has no LEISURE capability |
| EvasionProcess / EvasionDestinations | Keep dated threat knowledge, move away/seek protection, quiet interval, suspend/release and resume former work | Current security records harm but no independent SAFETY activity owns the civilian's reaction |
| UnitGroupProcess / GroupFormation | Keep exact members, rendezvous, group route, formation/participant arrival and terminal cleanup | No GROUP_MEMBER/TRANSIT common body capability or independent group publication |
| TransportMissionProcess / ExpeditionSupplyProcess | Keep funded economic dispatch, actual pickup/cargo, supplies, travel/arrival/return; pack participants where previously supported | Current independent trade holds one pedestrian job/one stack; aggregate mission/company machinery cannot be reactivated |

Shared dependencies: ResidentAuthorityChange and PersistentResidentAuthority own
exclusive grants/suspension/checkpoints; body owner owns actual physical history;
OwnedBodyTravel/OwnedActivityNavigation/GoalNavigation own HOT/COLD motion; exact
and fungible stock owners own items; finance owns settlement money. New consumers
register declared capabilities and explicit controller permissions, never borrow
another business owner's job or infer ownership from an ID/collection.

Implement personal behaviour first because routine interruption and civilian
safety share the same per-person grant lifecycle needed by group participants.
Use one independent behaviour owner per settlement, with addressed per-person
optional routine/safety jobs and exclusive REST-seat reservations. Retain each
purpose and exact predecessor; shared mechanisms remain outside the domain. Native/perception ingress
supplies confirmed dated threat facts; it does not select a destination. Shared
physical navigation remains the only actuator. Food/work/clinical requests end
optional routines at safe checkpoints; safety retains permitted interrupted work
and relinquishes it after the observed threat/quiet boundary.

Then connect group transport to actual settlement procurement, preserving the
existing single-courier choice when it is the economical admissible alternative.
Group formation and provisioning are transport-owned, not a second trade ledger,
route planner or inventory model. The old company contract substrate is removed
from this path, not preserved as a compatibility mode.

## Verification questions

- Can optional behaviour be interrupted by food/work/danger without retaining a
  seat, actuator or execution? Can an old grant/result affect its successor?
- Does confirmed harm wake the exact civilian, choose a reachable safer point,
  survive blocked candidates and return authority after quiet? No omniscient
  attacker tracking and no fake successful route.
- Does the actual economically admitted group assemble, load existing goods and
  supplies, travel with the exact members, receive and return? A blocked member,
  death, shortage or unload must retain/retire the correct obligations.
- Reuse unchanged stock, finance and native traversal evidence. Add meaningful
  state/codec/interruption negatives and one connected fresh geographic native
  observation with existing tools. No tests per class or native run per helper.
- Completion requires verified ordinary fresh MAIN adoption, trace cleanup and
  explicit remaining limitations; implementation presence is not runtime proof.

Status: dependency map recorded; implementation in progress, no new runtime
result or completed migration claimed.

Transport contract checkpoint06:44UTC: independent TRANSPORT owner, current
codec and native adapter/body capability are registered. The owner retains the
exact group, finite asset, provisions, parcel cursor, group route and requester
receipt. Existing GroupFormation/KnownRouteJoining and GroupTravelCohesion are
reused. Cohesion now accepts independent published positions and a worker-built
RouteSpatialIndex; the legacy aggregate adapter delegates to that same policy.
Native participant iteration retains its cursor under the existing main budget.
No additional movement owner, pool or scheduler was introduced.

GroupTradeJob/GroupTradeReview retain commercial consent/payment separately
from TransportJob. Reserve the selected roster first, wait for its admission,
then hold funds/obtain seller consent/approve transport. WAITING_FUNDING cannot
start supplies or cargo. Cargo/finance remain their existing authorities. A
terminal mission remains until its requester acknowledges it; per-requester
watermarks reject a retired dispatch. Explicit Courier/Group delivery references
and parcel IDs prevent source quote double-counting. Partial invoice completion
reuses EconomicLedger.settlePortion and releases the unpaid remainder atomically.
Finance codec2/trade codec4 are fresh-world schemas; no save conversion.

The scoped read-only reviewer identified three reachable continuation defects:
no RESUME request after temporary activity; operation sequence confused with
execution generation during multi-parcel rebind; different per-member targets
could make both participants yield. All are corrected. The neutral authority
resumption request is reused by transport/trade and the existing household,
cultivation, forestry, extraction, logistics and clinical owners, whose own
inventory/work checkpoint predicates remain intact. Exact previous/new cargo
generation checks remain; the operation sequence has its own identity. Cohesion
uses the retained common polyline and existing hysteresis rather than a new
distance heuristic. New negative cases cover resume→two parcel rebind, symmetric
joining, intermediate segment/one-member arrival and sequential member release.

Shared actor wiring was completed after source review: OpenSecurity receives
all declared actors; household/economy receive actual humans; transport receives
the explicit humans/assets. Controller replay includes declared animals only
when their permissions name that controller. Pack publications are excluded
from human-only domain fanout. This has not yet been exercised by a native pack.

build/group-trade-owner-chain-20261118.log PASS30s: linked compile/style and
connected group/courier/cargo boundary checks. The new GroupTradeJourneyTest
uses real stock/finance/authority transitions and codecs between owners: funded
consented two-parcel dispatch→actual ledger handoff→warehouse receipt→payment→
return/release/ack, quantities6=4+2 and money conserved, no outstanding claims,
holds or participant authority; retired redispatch rejected. COLD arrival is an
explicit input port in this pure check, not native movement evidence. Initial
style failure before execution is retained only as a formatting correction.

Still missing: live economic group offer/dispatch producer, actual full native
group route and attached-cargo/death verification, return replenishment/purchases,
dynamic stale-supply/receiver replacement and ordinary fresh MAIN adoption. SIT
also still needs native confirmation. Do not equate the registered actor or
the pure protocol check with these remaining gameplay outcomes.

Group cargo checkpoint05:49UTC: resource custody now addresses each parcel by
the exact consumer and delivery, retaining bounded active parcels and a consumer
admission watermark after terminal compaction. A TRANSPORT/GROUP_MEMBER grant
can carry declared attached-container cargo without impersonating TRADE. Stock
genesis validates the finite actor/container declaration. Both HOT and COLD
orders retain their claim in the current codec; stock format18 and trade format2
reject old bytes rather than migrate a world. Ordinary trade callers select
their exact agreement instead of assuming one entry per consumer.

The connected pure check loads two64-wheat parcels using actual stock Borrow /
COLD Transfer / Release, exports/imports both under one mission while the first
is still carried, snapshots between handoffs, rejects duplicate effects and
rejects replay after terminal compaction. Total128wheat is conserved. Two older
test files only adapt their read lookup to the changed cargo API; their expected
behaviour is unchanged. Compile, style and20 affected cargo/journey/attached
recovery checks PASS44s (build/transport-parcel-manifest-20261118.log). The initial
failure exposed a missed cross-settlement TRANSPORT borrower gate; it now uses
the existing exact cargo admission check, preserving foreign-cargo restrictions.
No native group journey, provisioning or economic mission producer is claimed.

Implementation checkpoint03:33UTC: personal owner/state/codec, dated threat ingress,
authority subscriptions, bounded destination cursor and common body/navigation
capabilities are connected; first compile passed. Seat unload, pending handoff
and local COLD exit are being completed before runtime checks. One narrow body
seat-exit receipt, not synthetic walking or native observation, owns offscreen
standing. An optional rest ends after saved unload; reconstruction waits for
that supported exit and reservation settlement. No early release of an occupied
seat, carrier rebinding across body epochs or per-effect legacy WAL is introduced.
Group transport/expedition work remains unimplemented; MAIN is unchanged.

The first focused lifecycle checks pass (three connected interruption/recovery
cases). Economic staffing now treats explicitly optional activities as candidates
for an offer; it does not preempt or manufacture a job. The personal owner sees
that real allocation and performs the ordinary release. Native body publications
address pending personal continuations directly, avoiding a full review-period
wait after seat/arrival evidence. Work remains unverified in Minecraft.

Private connected candidate before native observation: build/behaviour-native-candidate-20261118.log
passes compilation/pilot compilation, focused personal/body checks, architecture
and contract checks, style, isolated-runtime verification and packaged JAR.
An earlier broader selection exposed unchanged aggregate-fixture debt:
SettlementStaffingPolicyTest constructs the old family registry (missing adopted
families), and five FrontierV3ActorActuationTest cases expect residents inside
the deliberately empty legacy aggregate. Their original failures remain in
build/behaviour-connected-candidate-20261118.log; old tests are not rewritten.
No all-tests-green claim. Existing independent-body and architecture checks pass.

Static lifecycle audit also prevents new body PREPARED from replacing the local
seat-exit receipt before its owner settles the reservation. Safety retains an
explicit quiet-until deadline; a stale last-seen position cannot extend it, and
only fresh dangerous sight or a new harm refreshes it. This matches prior Evasion
quiet semantics. A blocked route remains a named wait while danger is current.

R91 exploratory native probe (c46fa1fd9) generated fresh geographic seed140 and
registered59 independent residents, then rejected an invalid upper-case command
identity from the new destination cursor before behaviour acceptance. Exact
stack: build/behaviour-r91-20261118/runtime/logs/latest.log, Planning constructor.
Correction uses the purpose's stable wire tag in that private request identity.
R91 supplies no behaviour proof. Native saved all dimensions/pending0 and exited;
all8 compiled roots unchanged (build/behaviour-r91-20261118/exit-roots.json).

R92 exploratory observations (c11bca4ac): ordinary initial stock128bread, no
forced economic/actor outcome. Genuine LEISURE pauses/releases observed. The
first zombie stimulus was invalid: sterile-world policy removed the entity,
vanilla damage returned No entity found. Preserve it as fixture failure, not a
safety failure. Paired stopped-world capture/restore stop-1794974991-d035b602 PASS;
same namespace b75090d5-37f0-43b6-9da2-3258e832935a/59owners recovered.

Then the existing full-pack native pilot with checked-in
scenarios/live-owned-personal-safety.json delivered one actual player hit to
resident:1-6, native/canonical health20→19, same bodyepoch2. SAFETY was admitted,
but the unchanged four-second post-hit motion assertion failed at zero travel:
purpose remained SELECTING. Capture dd93957c-70c8-40bf-b778-279ce37eb61f is complete
1245events, zero sequence holes/loss/producererrors/duplicate/conflicting effects.
Evidence: build/behaviour-r92-20261118/{player-manifest.json,player-progress.jsonl,
player-final-trace.json,player-exit-roots.json}. Player and HOT demand removed,
all8roots unchanged and JVM exited; stop pending1, so that final stop is not a
new accepted recovery point. Do not reuse it as such or claim safety success.

Static correction after this failure: do not wait for a whole289-column sweep
before trying a safe route. EvasionCandidateCursor probes promising directions
first and preserves the exact column when its observation waits; complete bounded
fallback remains. Each available portion's candidates enter route checking before
the next terrain portion. A completed local-yield result immediately launches
the next portion instead of sleeping until the next resident review. Native
read waits keep their original wake identity. Additional trace facts expose column
progress/candidate/wait. New two pure cursor-boundary checks and the existing
personal lifecycle checks pass with compile/pilot/style/JAR/isolation in
build/behaviour-safety-progress-20261118.log28s; physical correction unproved.

Group boundary refinement (source map + scoped advisory): independent transport
mission owns exact roster/assembly/provisions/finite asset/journey and returns
receipts to trade, finance and resource owners. ResourceCargoPermit currently
fixes TRADE/TRADE_TRANSPORT and64; ResourceCargoState keeps only one active
parcel per consumer; FungibleCargoParcel permits only actor custody. Multiple
loaded slices need bounded consumer+parcel addressing and real attached-container
custody, not an animal represented as a hand. ResidentOwners creates only people,
ResidentBodies.capture omits attached storage and body departure rejects it.
Use the same body epochs/saved custody for explicit PACK_ANIMAL declarations.
Existing PhysicalContainer.attached is the native port. First connected journey:
economically chosen guide + chest donkey, real provisions and multiple cargo
slices, assembly, actual participant travel/pickup/return/closure. Keep single
courier comparison, both prior SOURCE_DELIVERY/DESTINATION_COLLECTION semantics,
real shared15-slot capacity, return provisions/replenishment, and death/blockage
cleanup. Prior sources impose no new animal-feeding gameplay. Next narrow physical
seam is loaded attached chest saved-unload→COLD→HOT, before expanding the mission
coordinator. No group code or completion claimed yet.

R93 (374cefd95) narrows the remaining delay: real motion began but failed the
unchanged three-block/four-second assertion. Capture c4462f15-bf69-458e-8d6f-e12881e3142b
shows first candidate at tick1252; repeated native-route delivery/computation
round trips until READY1313, WALKING1317, actual path active1327. Native sampling
records movement3523→3521 at tick1332. This is late initiation, not proof of a
blocked physical path. All8 compiled roots unchanged; client/HOT region removed,
JVM/ports gone, display stopped. Stop pending2 is not an accepted recovery point.
Evidence: build/behaviour-r93-20261118/player-{progress,final-trace,exit-roots}.*.

Source correction: ready personal work was queued only into the global native
pass and then its independent economic round. Each native-read/worker response
therefore waited for that adapter again. Reuse FrontierV3ResponsiveWork for
addressed urgent personal homes, before the economic round; publications, body
facts and calculation completion enqueue the same home. Its500us/32-invocation
allowance is shared across callbacks of one native tick. The ordinary economic
round retains its existing budget. No new executor, scheduler replacement or
weakened ownership checks. Inactive/finished safety removes the readiness hint;
the authoritative actor and exact body/navigation remain the state owners.
Focused existing responsive queue boundary checks, linked compile/pilot, style
and JAR packaging PASS12s(build/behaviour-safety-ready-20261118.log). Physical
latency correction remains unproved until the next unchanged scenario.

R94 (0ca8301bc) confirms the latency correction in the same ordinary native
scenario: 80 motion samples, real14.1754block displacement over80ticks, then
SAFETY→PAUSING→RELEASING→NONE after player departure. Do not claim whole scenario
PASS: its survival observer fell into the empty overworld during departure and
stalled at DeathScreen before final assertion. The checked scenario now uses
the existing explicit nativeInput spectator prerequisite only after the
unchanged damage/motion assertions, before leaving the dimension. Schema
validation PASS; no timeout/minimum-motion relaxation. Private controller's
exit-condition corrected to inspect signalCode as well as exitCode.

R94 clean all-dimension stop, all8roots unchanged, HOTSTOPPED0tickets0bodies,
client/display gone. Contrary to the earlier unexamined pending-count assumption,
its one retained native-observation-v1 journal row is fully applied AND owner
closed; checkpoint-stop.json exists. Existing joint capture+restore
stop-1794977245-5c52b43f BOTH PASS. Pending-row count alone is not an unfinished
operation criterion. R92/R93 final rows remain unexamined; their old captures
are not silently promoted. Keep R94 as the exact verified recovery basis.
Passive R94 trace contains real LOOK_AROUND/GREET/STRETCH and a complete
STROLL pause/release; no native SIT has yet been observed.

R94 recovery actual full scenario PASS(exit0/statusok), subjectresident:1-7
healthy20→19, playerpmbsafe95; same restored namespace and unchanged8compiledroots.
Evidence build/behaviour-r94-recovery-20261118/player-result.json, manifest and
correlations; capture7366a5aa-16dc-4c15-8dd4-7195a780caf2/1319events. Region
STOPPED0tickets0bodies, native stop saved all dimensions04:49:53, client/display
gone. First controller startup transport failure retained separately; final
PASS follows actual fresh readiness. This establishes this safety lifecycle
after recovery, not all leisure/seat paths or a visual acceptance.

Static SIT correction: exact annotated furniture approach was rejected by
publicPosition/noParking (which deliberately excludes interior parking), and
both advisory planning/native journey omitted the destination's seat passage.
Each bounded candidate now prepares existing SeatContacts.passages for its
actual seat and tests approach+egress collision clearance. Native goal uses
the same explicit seat passage; generic stroll/safety parking policy unchanged.
Existing3 connected lifecycle/recovery checks, linked compile, style/JAR PASS25s
(build/behaviour-seat-access-20261118.log). Native SIT remains unproved and is
reserved for the next connected candidate, not another whole-world rerun now.

Group integration, common body/attached-stock boundary (private supplied-reference
checkpoint, NOT native acceptance): OwnedActorDeclaration reuses the explicit
finite bootstrap asset census, without fabricating human population rows. Shared
body/authority directory opens both kinds; household/economy/personal adapters
receive only humans. Private pack births project only resource-owner cargo,
retain native attached inventory on departure and compare complete observed
images; stock queries include mobile accounts and foreign cargo participants.
ResourceStockLayout.Attached supplies actual live body epoch; mobile container
declarations persist in stock snapshots/registration. Fixed source leases stay
unchanged. Source/destination and COLD release admit only exact declared pack
compartments; the existing generic stack mutation now accepts Mob/attached
inventory. No extra native writer or physical WAL.

Linked compile + mixed80wheat/2bread/3stack snapshot-to-new-body binding test
and existing InterstockCargoTest PASS29s(build/transport-attached-boundary-20261118.log).
The new case checks actual stock-state admission, serialization/recovery, quantity
conservation, rejection of older epoch and a foreign compartment. One missing
Java import and one overlong source line were corrected before that pass.
No ordinary native pack proof yet; the new TRANSPORT permission has no mission
producer until the following connected work. Still required: per-parcel cargo
addressing, complete mission/assembly/provisions/return, economical selection,
loaded native HOT/COLD and death/blockage handling. Native SIT also unproved.

Scoped read-only review found the missing ordering: bindings1→birth2→saved
unload2 before ObserveLayout2→COLD mutation was rejected by exactepoch equality.
Corrected through the existing saved-vacancy protocol: the common departure
already compares the complete attached image; positive FENCED_SAVED body2
fences its older incarnations of the same declared compartment. COLD releases
the one existing binding epoch<=2, rather than waiting for a live observer of
a body that has left. Live/foreign/future/mixed epochs remain rejected. Native
departure also rejects future binding epochs. No new saved-layout continuation
or extra native writer was added. New exact-order test performs a real COLD
ledger placement64of80wheat,16remain/80total, without intervening layout2;
live-vacancy negative included. Linked compile/style + focused2 PASS28s
(build/transport-saved-epoch-20261118.log). Native pack evidence still absent.

## Live economic producer (2026-11-18 07:25 UTC)

The registered trade adapter now prepares group alternatives from actual known
BUY/SELL quotes, reachable source/receiver contacts, funded make-or-buy demand,
available human pockets and the declared finite pack asset. Walking crews and
pack-plus-guide alternatives use existing expedition provisioning and trade
valuation. Both buyer collection and seller delivery are admitted through the
independent transport owner; its exact roster reservation precedes money and
seller consent. No group job or permission is injected by a native fixture.
Prospective crew size is advisory staffing demand; the common allocator and
resident authority retain admission. Optional presence/leisure is replaced only
through its declared common interruption policy.

Connected compilation, style and retained focused owner-chain tests passed in
build/group-trade-connected-candidate-20261118.log (7s; unchanged frontier tests
reused from the preceding owner-chain check). This is a source checkpoint,
not evidence that native economics selected or completed a group delivery.
Native group/pack traversal, disrupted provisions/receiver recovery, shared-food
replenishment and pack corpse custody remain open; ordinary MAIN is unchanged.

## Attached cargo fatality (source checkpoint, 2026-11-18)

A body fatality now retains the declared attached inventory before vanilla loot.
The resource owner disposes each complete unclaimed account with one typed
AttachedCorpseDrop, including all slots and exact ground births. It reuses the
existing observed-quantity conservation and native continuation, including the
parent fatality closure. Mobile declaration mismatch is rejected at resource
admission; no fixed-building lease is invented for an animal. Stock format19.

Actual Minecraft1.21.1 AbstractHorse.dropEquipment spawns inventory stacks, and
AbstractChestedHorse also drops/removes its structural chest. The two narrow
mixins suppress those cargo/chest effects only for the exact declared attached
body with a retained fatality. Saddle/unrelated native loot remains ordinary.
Read-only attached canonical/native/ground counts support the next discriminator.

A finite pilot input supplies80wheat+2bread in the declared pack compartment;
it arranges neither a journey, a death nor its native ground outcome. Genesis
accepts only explicit mobile compartments within finite capacity. The shared
pilot stock input now preserves its existing mobile declarations.

Connected main/pilot compile, style and20 focused custody/recovery checks PASS31s
(build/attached-corpse-chain-20261118.log). New tests cover mixed multi-slot
account disposal, restored/duplicate receipts, omitted slots and a forged
carrier. They do not establish physical horse loot or loaded HOT/COLD recovery.

R96's first native pack input exposed an earlier shared-read contradiction before
HOT admission: ResidentFoodStock.absent reached the global
FungibleResourceReadIndex container-section uniqueness assertion. Cargo and food
are separate accounts in the same explicitly declared compartment, including
normal multi-parcel loads. The fix retains all custody rows and aggregates their
balances with the existing incremental projections/group views. Singular
container readers reject local ambiguity instead of selecting the first row;
foreign warehouse/actor/ground and changed-holder reads no longer reject an
unrelated multi-account compartment. New regression covers actual account
multiplicity and preservation of unchanged foreign-warehouse cached balances.
Connected compile/style and selected custody/read checks PASS56s, log
build/shared-compartment-reads-20261118.log. R96 native log/failed startup retained;
all dimensions saved, pending0 and all8compiled roots unchanged. It establishes
no loaded-pack behavior. The next probe requires a fresh world on the fix.

R97 on523ee2de9 passed physical loaded birth (80wheat+2bread) and the native
saved departure. Its HOT diagnostic failed: native tracking included the pack,
but release looked it up in the human-only roster. The adapter now uses the
explicit common actor directory for preparations and release. The private probe
also incorrectly demanded departurePending=false; a retained positively saved
departure is a valid COLD witness. Both mistaken expectations are corrected;
R97 retains the failure, all dimensions saved08:01:49/pending0/all8roots equal.
No rebirth/death was exercised in that run.

## Portable self-care composition

Source review found that independent household meals required a free person and
a warehouse TAKE, so a group member could not consume its loaded provisions.
Meal now retains an optional storage supply validated against the existing
explicit Storage/Personal food-source type (household schema9). Personal food
uses its actual actor account and slot, through the ordinary household owner,
short Borrow/Consume/Release and common activity SUSPEND/RESUME. It has no storage
visit. Commercial/partly claimed accounts are excluded, matching the existing
consumption boundary. Empty hands/slots or absent food create no meal.

A portable Here destination is bound to the actual stopped body checkpoint after
admission; a moving predecessor need not return to its earlier offer point.
Ordinary warehouse dining still uses its original transfer and destination.
Existing refusal/checkpoint handling in PersistentSettlementActivity is reused.
PortableMealJourneyTest follows group→meal→COLD debit→release→same group resume,
including codecs, a shifted stop, duplicate debit and reserved-food rejection.
Connected compile/style and25 selected checks PASS31s
(build/portable-meal-connected-20261118.log). Unchanged native-consumption tests
retain their original assertions. No real native portable meal/group journey
or broader release acceptance is claimed by these checks.

### R98 boundary evidence and connected recovery cut

R98 (`0a098f568`) proves actual declared pack inventory 80 wheat + 2 bread survives
native birth → positive saved departure → higher-epoch rebirth, then native harm
settles exactly those quantities into three actual ground item entities. All eight
compiled roots match on exit, all dimensions saved, HOT ends STOPPED with no held
tickets/bodies. Receipt: `build/pack-cargo-r98-20261118/outcome.json` and
`exit-roots.json`. This is operator harm, not player/graphics or group-delivery proof.

Source map for remaining recovery: TransportJob keeps its admitted commercial
manifest and provision forecast; actual receiving contacts/food allocations may
change without changing request identity. TransportReview owns replacement
admission and its resource continuation; shared OwnedSupplyPlanning chooses a real
replacement, shared OwnedCargo chooses a real receiver. Both common planners must
support declared finite attached storage and actor bodies without human profiles.
No new quantity authority or replacement transport planner. A receiver retarget
must be accepted by the destination stock before the mission adopts it. A refused
replacement leaves the previous declaration intact and retries from current facts.
Shared pack-to-person transfer and paid foreign return provisions remain separate
unimplemented connections; do not claim expeditions complete before those paths.

Recovery implementation now retains original declarations plus bounded accepted
provision/receiving replacements (Transport2, Trade5, Stock20 schemas; fresh worlds
only). Stock codecs explicitly distinguish GROUP_MEMBER provisions from reserved
merchandise; the previous blanket claimed grammar could not save nonempty supplies.
Replacement provisions use current quantities/free actual recipient slot and the
shared source planner. Receiver retarget adopts only after destination stock ACK;
TO_DESTINATION stops the old journey and targets the accepted receiving contact.

Read-only reviewer found two connected omissions, addressed in the same cut:
actual HOT TAKE into a pack must select a specific free declared native chest slot;
and a confirmed unavailable contact must wake replacement before inventory arrival.
Shared HOT/COLD navigation now exposes a disposable negative result scoped to the
exact grant/order/origin/geometry. Waiting searches/chunks/traffic are not rejection.
A failed warehouse approach excludes that contact, preserving other contacts of the
same store. Group route preparation exposes its current negative result as well.
No scheduler, extra pool, economic authority or second navigation planner added.

Native loading from fixed storage and changed-contact recovery still need native
observation; R98's seeded loaded inventory does not prove either operation. The
connected TransportRecoveryTest checks vanished food → actual COLD transfer once,
and refused retarget → stock ACK → changed group destination → actual unload with
snapshot/event reconstruction. These explicit COLD inputs are not native path proof.

Final connected recovery check: build/transport-recovery-connected-20261118.log
PASS (main+pilot compilation, Java style,24 frontier cases and3 native-boundary
component cases; the latter remained UP-TO-DATE on the last test-fixture-only
correction). New fixture initially put both group bodies at the same station,
violating existing formation grammar; corrected distinct positions, no weakened
assertion or old-test edits. No additional runtime or MAIN adoption claim.

### Shared-provision boundary map before implementation

`TransportJob/Review` retain a rest/refill continuation and original itinerary;
`OwnedTransport` reads actual home nutrition/stock/body grants and asks the shared
mobile approach policy. `MobileContainerAccess` already owns3-block local reach and
candidate approach geometry; extract its immutable-input overload rather than a
new heuristic/planner. `ActorContainerItemOrder` already expresses attached
container→personal pocket. `ResourceStockChange.Transfer` needs an explicit optional
live mobile source (real donor body/grant), and `ResourceStockColdChange` an explicit
two-vacant-body transfer. `ResourceStockState/Genesis` admit the actual declaration,
account preimages and epochs; codecs retain it. `PersistentResourceStock` busy-body
projection and `ResourceHandle.prepareCold` must pin BOTH participants.
`OwnedResourceExecutor` should compose existing fixed access with an explicit mobile
access; `ResourceTransferOperation` reuses its stack arithmetic and actual two entity
participants. For a mobile source validate just the source account's actual slots,
not unrelated cargo accounts in the same compartment. Shared `OwnedCargo` wires the
common executor; no fake fixed-building lease or second quantity owner.

Shared-provision cut is now wired across group rest, common stock, two native body
participants and actual COLD transfer. `TransportRest` pauses before contact choice,
retains the same original itinerary/manifest, then clears only after confirmed
transfer/release (or an unused/stale attempt). Household nutrition reads only real
personal food; it does not interpret transport's rest phases. Mobile access reuses
`MobileContainerAccess` through immutable body inputs, waiting searches remain
continuations. Both donor and recipient are pinned by pending stock/preparation.
A source still bound to the prior body epoch is not a valid HOT transfer preimage.

`build/mobile-provisions-connected-20261118.log` PASS32s: linked main/pilot compile,
style,26 frontier cases +3 native-boundary components. New COLD journey conserves
2actual bread through stop→mobile source→personal account→release→same itinerary;
reserved shared stock cannot trigger personal refill. Native HOT refill, paid
foreign/return replenishment and ordinary economic group journey remain unproved.

Second static boundary review exposed mixed HOT/COLD rest and stale-contact waits.
The connected fix chooses an approach whose ordinary HOT demand matches the donor's
current location, using existing movement/LOD conversion; no extra chunk tickets or
scene-demand override. A short stock Borrow starts only when both representations
are ready in the same mode. If mode changes before a prepared take, its unused loan
is released so ordinary body conversion can finish. A confirmed rejected contact
returns to the same finite mobile approach search. Excluding a mode-incompatible
current station is respected; unrelated terrain updates preserve those candidates.
Native displacement/missing participants make an unattempted mobile operation unused,
instead of waiting forever for an uncommanded donor to return to the captured pose.
These cases still require a native boundary observation; pure cases are not that proof.

Final shared-provision gate after the second review corrections:
`build/mobile-provisions-connected-20261118.log` PASS33s (main/pilot compilation,
style,26frontier +3native component cases). Native mixed-mode, live mobile transfer
and changed-contact observations are still outstanding; no release/MAIN claim.

Bulk-selection discriminator: optional pilot-only finite treasury genesis uses the
existing finance owner, with unchanged ordinary tariffs, demand and dispatch
policies. Group selection now reports its exact costs and stale admission gate;
trade diagnostics expose retained endpoints, roster and current mission phase.
Compile/main/pilot/style PASS8s, build/group-bulk-basis-20261118.log. This is
preparation for one fresh native economic discriminator, not adoption evidence.

R99 at12a6bc9b2: actual10000openingcash still yields63wheat demand. Native
selection READY: best group landed298500059/63 (seller dispatcher, no pack),
ordinary courier204000000/63. Choosing the courier was correct; no stale-grant
rejection. Saved/exited09:49:32UTC with all8roots unchanged. Evidence
build/group-bulk-r99-20261118/{courier-selected,exit-roots}.json and activity trace.
Next discriminator declares empty actual buyer stomachs at genesis, with ordinary
reserve/manufacturing/quote/dispatch policy unchanged. No jobs or outcomes seeded.
Compile/main/pilot/style PASS8s before removing unused new overloads; repeat only
compile for that final signature simplification.

R100 at1610156de: real empty buyer stomachs produce174wheat demand; economic
choice admits seller-owned group mission trade:group-settlement-1-1,3parcels,
resident:2-12, price178000086raw, transport224000000raw. Reserve/consent/group
admission succeed. Actual group provisioning stalls at its first Borrow because
ResourceStockRules complete-client switch omitted TRANSPORT despite genesis and
model permitting GROUP_MEMBER. Native trace shows repeated130+PROVISIONING
publications with no stock-access acceptance. Fixed exact nominal TRANSPORT/
GROUP_MEMBER rule; other-family and foreign-access restrictions remain. New
TransportStockRulesTest exercises real Drools+stock recovery, exclusivity and
retired access sequence plus forged-family/foreign negatives. Two new+three
existing native-rule cases PASS12s build/transport-native-admission-20261118.log.
R100 observation also exposed a private runner export-stop race; trace stop must
be retried after an outstanding snapshot dump, then await SAVED before HOT start.
Same unchanged candidate was cleanly restarted and retained the mission. Final
HOTSTOPPED0tickets/bodies, native saved/exited10:03:22UTC,8roots equal.
No successful native loading/delivery claim. Complete admission fix source
checkpoint precedes carried-food commercial receipt implementation; batch those
connected changes before the next full native journey.

Road-provisions connected cut (source checkpoint pending): the existing TRANSPORT
owner now retains one stop purchase, exact buyer/seller/mission/parcel/pocket,
monotonic purchase sequence and cumulative spending permission. Existing finance
uses separate TRADE and TRANSPORT keys for the same settlement; seller and stock
remain independent. Current schemas Stock22/Transport5/Trade8/Finance3 are fresh
world only. Fixed-store TAKE → title export/import/ACK → payment → exact carried
receipt makes food usable in the real personal account. It does not invent a
warehouse endpoint or a second inventory/money model. Body/stock/navigation use
the common HOT/COLD providers. Existing shared-return provisioning arithmetic is
reused over actual nutrition, personal/shared food and ordered remaining stops;
source preparation distinguishes pending work from completed absence.

Unknown Hold/RESERVE replies retain their phase through death/recovery. A picked
item finishes handoff/payment rather than cancelling out of existence. Explicit
primary receipt references prevent a subsidiary admission from retiring a
billable original delivery. Generic batches retain their ordinary compaction;
the consumer names dependencies. The auxiliary purchase acknowledges only its
own two terminal receipts, using each receipt's historical grant after a later
participant generation. Active cargo remains16; one additional retained receipt
bounds the primary+auxiliary continuation. Terminal missions cannot retain an
active provisions obligation. New mission ports discard only already observed
previous-mission acknowledgements. HOT region preparation tracking includes all
actors in its area, including visiting carriers and neighbours.

Evidence: build/road-purchase-connected-20261118.log PASS28s (10connectedfrontier,
5native-rule checks accepted unchanged). A broader44case boundary run passed43,
exposing an invalid new fixture checkpoint; the fixture now supplies the actual
activity+physical release acknowledgements. Corrected purchase/resumption plus
generic cargo checks PASS27s build/road-purchase-final-regressions-20261118.log;
all old tests remain unchanged. The final terminal-guard/native-port-area change
PASS30s build/road-purchase-cut-20261118.log (6purchase regressions, main/pilot
compile, style). Cases cover real COLD loading/title/payment, primary escrow
preservation, exhausted source/refund, delayed Hold/RESERVE after death, repeated
purchase budget/sequence, original receipt still billable and generation change
between handoff/retirement, with snapshots between owner transitions. These are
component proofs; no new native group delivery, HOT food purchase or MAIN claim.
Next: one fresh native economic group journey on the corrected Drools boundary,
then outstanding SIT, relevant release gates and fresh MAIN adoption.


R101 native economic journey completed11:11UTC at source f8fa8dbfe:
ordinary economics selected buyer-owned collection of174wheat in3parcels.
Actual HOT provisions TAKE, a completed meal and resumed GROUP grant preceded
assembly/native walking, positive saved departure and COLD travel. Native stop
and same-artifact recovery occurred during the source leg. After COLD source
pickup/export, the returned epoch2 body performed three actual HOT PLACE effects
of64+64+46 at container:1-depot. Return/release preceded ordinary finance settlement:
tick24013 active=false, paidRaw174000000, moneyHeld=false. The original observer
stopped before the known COLD arrival deadline; the continuation corrected that
observation boundary without altering the journey. Both exits saved all dimensions
and matched all8 frozen compiled roots. Evidence: build/group-road-r101-20261118/evidence.json.
This is a one-human group; multi-member cohesion is component evidence, pack
birth/unload/death is separately native R98. Paid road purchase and shared pack
food refill were not triggered in R101; their connected tests retain narrower scope.

SIT source correction after R102: destination selection accidentally required an
already-admitted execution, although a vacant actual native body is a valid
candidate. PRESENCE is requested by passage courtesy, making ordinary seat choice
depend on a different activity. Selection now checks exact running native body
identity alone. LEISURE acquisition and current-grant checks before motion/ENTER
remain unchanged. The checked-in live-owned-seated-rest scenario observes normal
native selection, actual SEATED/PAUSING, a client frame and subsequent release.
Native confirmation of this correction remains pending.

Integration gate status: packaged JAR, Java style and architecture contract PASS
at f8fa8dbfe (build/behaviour-expeditions-packaged-20261118.log). Full guardrails/check
is RED: architecture-debt tooling still requires deleted SceneExecutor; six Java
files already exceeded1000lines before this cut (SecurityOwners grew1163→1265);
numerous aggregate tests still use removed executors. Further repetitive old-suite
execution was interrupted, not reported as passing. No old tests/ceilings changed.
Ordinary MAIN remains the previous trade build pending this cut's adoption.


R103 stopped for a source-proven optional-planning liveness defect, not a
completed seating claim. When all STROLL/SIT candidates are conclusively absent
or NO_PATH, selection returned no offer while its ordinal remained unchanged;
the same failed optional choice repeated indefinitely. Exhaustion now selects
stationary LOOK_AROUND, permitting the ordinary completion/cooldown/next ordinal.
Pending native reads, yielded portions and SAFETY searches remain pending.
Known physically unavailable seats are excluded before routing; unknown
availability is not treated as absence. Destination trace distinguishes requested
and selected routine. R103 saved/exited11:35:12UTC and all8roots matched.

Read-only decode of the actual saved natural manifest located REST furniture:
hall benches approach3607/3608,71,2361; resident1-28 starts3609,71,2367 (about6blocks).
The earlier1-21 target was out of range. The permanent scenario now uses the
manifest-supported1-28 prerequisite, with no teleported/assigned resident. Evidence:
build/seating-r103-20261118/authored-seats.txt. It remains pending native proof.


R104 also exposed a native due-age starvation path. Resident1-26 was actually
free and had requested SIT with2candidates; repeated ready callbacks could replace
its old due timestamp with the current tick behind other overdue work. Shared
household code used the same replacement rule. FrontierV3ResidentDueQueue now
owns the existing bounded JDK TreeSet/map representation for both adapters;
a duplicate wake only advances time, never postpones an already-ready resident.
Taking an entry starts a new wait. Urgent personal selection remains explicit;
ordinary household polling stays logarithmic without scanning all ready entries.
There is no new thread pool, CPU scheduler or domain owner.

The new queue regression fails on the former replacement semantics (2cases,
1failure; resident-due-old-semantics-regression log), then both cases pass after
the earliest-time correction (resident-ready-age-fix log). Existing3personal
lifecycle cases reused at their actual scope. Old interrupted Gradle binary test
results caused an initial EOF before execution; retained under
build/interrupted-release-test-binary-20261118, then the actual regression ran.

The R104 fixed target1-28 had economic GUARD permission and was therefore an
invalid leisure prerequisite. Current staffing was decoded read-only with the
existing SettlementEconomyCodec; no canonical data changed. Diagnostic actor
output now includes economicWorkKinds, and the scenario requires an empty list
for actually free1-26, whose hall approaches are within20blocks. The wait bound
allows the ordinary five-choice cadence and uses the existing300s harness cap.
R104 exited11:47:25UTC with all8roots matching; client/display stopped. SIT and
fresh MAIN adoption still unproved at this checkpoint.


R105 showed that the due-age fix restored1-26reviews (23bytick3803 versus2inR104),
but the same SIT candidate alternated computing/native wait without selection.
No full seating proof. Exact actual initial manifest geometry yields FOUND routes
to both hall benches in520/541work units through the same departure/profile/seat
passage API (seat-route-baseline.txt). This is initial geometry, not a native
current-route result. Global planner counts/protectedResults do not identify the
particular wait or prove lost delivery.

Source review found a separate completed-refusal bug: behaviour/transport/meal/
clinical/supply adapters treated every status except NO_PATH as a pending wait.
The existing RouteUnavailable.awaitable() API distinguishes PLANNING and actual
missing-fact waits from SAFETY_LIMIT/operational unknown without a producer.
These callers now use that API, matching the existing logistics/production/trade
adapters. Terminal rejection advances the bounded candidate; no route or arrival
is invented and no work limit is raised. Exact personal trace now records route
status/reason/awaitability and geometry-reset count to distinguish this defect
from genuine preparation or invalidation. R105 saved/exited12:09:54UTC, all8roots
matched and client/display stopped. Next native run is a discriminating check,
not a confidence repeat. MAIN remains unchanged.

Classification checkpoint12:22UTC: main/pilot compilation, style, and reused
KnownPedestrianWaitClassificationTest(1)/PedestrianPreparationWaitIndexTest(5)
PASS23s; resident-route-wait-classification-20261118.log. No native cause/result
claim yet. Source review matched existing logistics/production/trade policy.

R106 selected actual SIT for free1-26 at3395, but native position never changed:
knowledge pending3631, routePLANNING3752/3884, ordinary walkingbudget ended4001
and reservation/grant released. No native seating proof. The planning-mid snapshot
is5203 AFTER that attempt, so its mining-only queue cannot show absence of the
movement demand during WALKING. Prior PLANNING_NOT_REQUESTED from a detached read
is likewise not proof that live acquire failed. Exact movement-wait diagnostics
now capture registered key/dependencies, delivered/current read fence and passive
live status/reason alongside navigation-gate, only during enabled activity trace.
No new planner, timeout increase or test campaign. R106 saved/exited12:32:06UTC,
all8frozen roots match; client/display stopped, HOT STOPPED0tickets/0bodies.

R107 normal20TPS: actual movement request6116 was registered and PLANNING_QUEUED,
then consumed6225; native movement reached exact bench approach3607,71,2361 at6436.
Thus no missing movement acquisition/delivery proved. SIT offered~5800, admitted
WALKING5901; old startedAt+600 had expired by arrival6436, so review cancelled
instead of SEATING. Trace navigation-gate contains exact routeWait evidence.
The diagnostic observer intentionally ended after this first attempt retired;
no successful pilot manifest or seating claim. Saved/exited12:49:04.685UTC, all8
roots match exit-roots.json, client/display stopped, freeze released.

Walking/seat phase windows now start at phaseAt instead of offer startedAt. This
retains numeric600 limits and independent bounded progress/interruptions; admission
wait cannot consume walking, walking cannot consume seat preparation, pausing
keeps its own timer. This deliberately improves the old total-prepause window
for asynchronous owner transitions. New connected deadline regression actually
failed on old code (SEATING expected/RELEASING actual); evidence old-clock log/XML.
It also checks expiry of an uncompleted seat phase; no old tests modified.
No completed-old-geometry adoption change made: no exact old/current read mismatch
has established that suspected cause of long optional candidate preparation.

Phase-clock check: new deadline regression1case + existing ResidentBehaviourLifecycle
3cases, main/pilot compilation and style PASS32s (leisure-phase-deadline-20261118.log).
Native seating scenario now explicitly uses normal20TPS. The old60TPS probe is
retained as diagnostic evidence, not ordinary-time acceptance. Numeric routine
limits and scenario seat/exit assertions unchanged.

R108 phase-clock fix: native bench approach arrival progressed to SEATING6898/7002,
and by7158 actor was physically at chair contact(3607,73,2360), still pending
SEATING/RESERVED. The pilot's single300s wait included all optional candidacy
and timed out before the next acknowledged seat receipt. Failed, no SEATED/frame
claim. Saved/exited13:04:22.935UTC, all8rootsmatch, client/display/HOTreleased.
Scenario now observes admitted SIT/WALKING under its own300s initial-selection
window, then requires actual SEATED within60s (normal20TPS walk+seat windows),
then retains the same camera/frame and release assertions. This separates the
ordinary optional-admission cadence from active execution without raising game
limits or calling mere SEATING successful. Observer reuses scenarioDeadlineMs
instead of independently truncating the runner's declared finite windows.

R109 selectedSIT~3604/WALKING3725, but request3958/4090/4220/4358 repeatedly
registeredPLANNING_QUEUED under changing geometry and no delivered read remained
after new acquisition. No movement, walkingphaseexpired; early observer stop was
a product-failure discriminator, not pilot success. Native exited13:14:45.049UTC,
all8rootsmatch, HOT/trace/client/displaystopped.

Prepared route handoff: destination worker already proves a complete bounded
path, but Selection/Job dropped it and personal Goal forced another independent
MOVEMENT_SEGMENT search. Now Selection retains existing PedestrianPathProof,
Job/FORMAT3codec retain it, and personal Goal uses the same routeHint mechanism
as transport. SAFETY target and path travel together through Review and update
atomically; start matches current body, last point matches target, max4096surfaces.
Initial offer checks route origin; phase/seat/release preserve it; retarget replaces
or clears it. Hint is advisory: native body/permission/collision and actual arrival
remain required; COLD KnownRouteJoining validates current tail and replans on loss.
No old-save compatibility, extra planner/cache or claim that general geometry
invalidation is solved. Existing source constructors without a hint remain valid
for route-free admissions/stationary purposes and unchanged component fixtures.

Main/pilot compilation/style + deadline1/lifecycle3/KnownRouteJoining2 PASS36s,
personal-prepared-route-handoff-final-20261118.log. Initial style check rejected
one262column forwarding line before tests; fixed, not a product failure. New
deadline regression now verifies nonempty route survives codec/recovery, phase
changes and release. Existing route joining checks include changed-tail geometry
and off-route joining. Native path-handoff/SIT/frame/release still pending.

R110 at e06 physicallyproved retained23-surfacehint→nativewalk5579→arrival/
SEATING5983→PAUSING/SEATED6304through6887, without second known-route wait.
PilotfailedONLYcamera action3 visit_nearest_entity: its ready predicate requires
player.onGround while scenario spectator cannot satisfy that. Not a resident
regression. No frame or normalexitclaim. Native saved/exited13:34:54.383UTC,
all8rootsmatch, HOT/trace/client/displaycleaned. Camera now uses existing
position-diagnostic visit (already spectator-compatible) to front-of-seat offset
0,-1,3, then exact received-UUID look. Native actor/order/input remains untouched.
Same SEATED and release assertions; no new gameplay code or repeated code tests.

R111 camera-fixed scenario failed ordinary admission: free1-26 stayed candidate0/2,
PLANNING_NOT_REQUESTED,23geometryResets by7176. NoSITorframeclaim. Native saved/
exited13:47:35.983UTC,all8rootsmatch,HOT/trace/client/displaycleaned.

Bounded advisory adoption: before replacing personal destination knowledge,
inspect its exact current candidate read. Only an already completed nonawaitable
read may be consumed on that prior geometry; actualbody/authority/reservations/
threat basis must still match. Positive path follows existing route-hint pipeline
and live seat/native permission/collision checks. Terminal refusal advances once,
retires its read prefix, and rebases before next candidate. Absent/pending read
rebases immediately, so no new pending stale search is held. Same stale-result
acceptance semantics already applied to finished Selection; no body permission
is granted by the read. Trace selected result reports reusedCompletedRead to
distinguish actual use from a merely hypothesized old/current mismatch. No broad
planner/cache invalidation claim or increased deadline.

Completed-candidate adoption main/pilot/style + existingdeadline1/lifecycle3/
waitindex5 PASS27s (personal-completed-candidate-adoption-20261118.log). Reuse
unchanged KnownRouteJoining2proof from13:24. No new tests for a private helper;
next native records whether completed-read reuse actually occurred and whether
it led to admitted movement, sitting and release.

## Final native result and ordinary MAIN adoption

R112 PASS, run `4c1b0db8-650a-46f4-b45b-702e2b8c1abf`, verified artifact source
`d6da0420d4991aad5a9e8a5e147968ea5771c6c6`. Ordinary free resident1-26 used
the completed prior read (`reusedCompletedRead=true`, tick1534), admitted SIT1537,
walked1678/nativeMOVING1919, reached SEATING2203 and PAUSING/SEATED2605,
then EXITING3290, RELEASING3631 and purpose/phase/seat NONE3751 at actual
egress3607,72,2361. Normal20TPS and real full-pack client20FPS; no resident
position, stock, nutrition or activity outcome was forced. Player manifest is
`ok`; evidence is `build/seating-r112-20261118/evidence.json`. Native saved and
exited13:58:04.454UTC, all8 frozen roots matched, HOT tickets/bodies and the
task client/display were released. The captured frame looks at the bench back
and obscures the resident: it establishes no graphical pose or M3/HUMAN acceptance.

Together with retained R101 economic transport and R94 civilian escape evidence,
this closes the scoped functional restoration. R101 native group has one member;
multi-member cohesion has connected component evidence. Not every native road
food/refill branch was triggered. This is not a claim that all geometry
invalidation or large-population performance problems are solved.

MAIN installed through the pack publisher/installer into
`/home/rd/far-frontier-server`, fresh geographic seed140 world
`natural-behaviour-seed140-20261118`, fresh DB `pm_main_behaviour_20261118`.
PM SHA512:
`f8f428ad219c4d6c67c18ae74fedfedf7c4eb11163371fc650d85c3c049fad51d22e006e2c85e8e8e79c9b22d637f5484428baa8487d5f2c21dfcb000c3af6a6`.
Accepted Visuals unchanged; publisher verified181 pack-index files. First
player-excluded bootstrap completed, saved all dimensions and quiesced pending0;
after-stop captured joint point `stop-1795010886-2aee43aa` PASS. Exact original
access properties/ops/whitelist restored before final same-artifact restart.

Final invocation `8cf088cf7df94a4dbf6c6314612f245f`, notBefore1795010908,
checkpoint restore PASS, fresh Done19:08:53 local/14:08:53UTC and registered59
owners19:08:55 local. Read-only deployment verifier PASS, installed SHA/world/
servicePID/listener25565 and no new quarantine checked. RCON REGISTERED,
recovered59/failed0/conflicted0; both security owners recovered, no body conflicts.
No player or forced HOT region is left: zero native bodies is expected without
HOT demand and is not a claim that all jobs ran on MAIN. Address
`100.100.78.29:25565`; active heap2G/6G, service high8G/max9G,42GiB available
system RAM at verification. Receipt, exact runtime diagnostics and startup/verifier
logs: `build/main-behaviour-20261118/` (private local diagnostic material).

This is a scoped verified technical test deployment, not a formal release or
human visual acceptance. Full guardrails/check remains red on inherited obsolete
executor scanners/tests and file-size ceilings; those gates were not weakened.
Source artifact was built from a clean detached ref; this later documentation
does not change its pinned identity. Root repository retains existing changes
in index.toml, pack.toml, deploy verifier and .f0v-baseline; none were reverted or
included in the source commit. No push performed.
