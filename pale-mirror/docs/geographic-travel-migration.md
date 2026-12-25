# Geographic travel replacement

Accepted direction,2026-11-30. Implementation in progress. This replaces distant
planning/execution and removes superseded branches; it is not a second optional
router. Original outcome remains sustainable autonomous food economy and paid
physical inter-settlement trade across12 geographic towns/330 residents.

## Contract

- Far travel uses one shared immutable generator-forecast geography, terrain
  costs, connectivity and a coarse corridor. Forecast is explicitly not a
  PedestrianRouteReceipt or proof of a supporting Minecraft surface.
- Detailed geometry remains for current physical movement, assembly and exact
  stock/service contact. Trade admission prices a coarse journey; it does not
  need to prepare every distant exact approach before dispatch.
- Existing transport owns mission/roster/corridor and commercial progress. Each
  existing body owner alone owns its body trajectory and native custody. Common
  trajectory algorithms are domain-neutral; no alternate pose/cargo registry.
- COLD position advances continuously along the corridor by game time, actual
  departure and terrain/pace costs. HOT checkpoints exact progress; returning
  to COLD starts at the actual observed position, never a grid-cell centre.
- Only one mode advances a body at a time. Known closures/interruption and HOT
  local failure survive mode switches. Cargo/health/identity never reset.
- Forecast uncertainty means missing knowledge, not a terminal exact NO_PATH.
  New geography changes affected shared facts; ordinary economic alternatives
  continue. Connectivity handles travel capability and directed transitions.
- Existing resource owners still execute TAKE/PLACE and existing trade/finance
  owners close delivery/payment. Arrival at a forecast waypoint cannot transfer
  goods or claim an exact station contact.

## Dependency and replacement map

| Current consumer/boundary | Replacement | Keep/remove |
| --- | --- | --- |
| FrontierV3TerrainAtlas,NoiseColumnSampler | shared no-load generator sampling/image usable by map and travel; no dependence on UI viewport | extract common sampling; atlas remains a consumer |
| OwnedGroupTradePlanning.Task: KnownPedestrianRouteKnowledge/regional estimates for outward/delivery/return, geometry-scoped route slots and receipts | coarse typed corridor/ETA + local terminal contact capability | remove old distant preparation/retry/receipt branches after switch |
| OwnedTransportPlanning: plannedSegment and GroupFormation.first | coarse group corridor with local physical approach when needed | replace distant planner, retain exact assembly/contact |
| UnitGroup.Journey: adjacent SurfaceAnchor route,cursor,stations; UnitGroupStateCodec | explicit geographic journey distinct from local verified leg | replace wire/state representation; no disposable-save migration |
| ActorColdTravel/TimedKnownRoute and BodyOwnerState.TravelStarted/Checkpointed | common typed local/geographic trajectory; existing body owner remains authority | replace far adjacent-cell constraint; preserve exact local paths |
| OwnedBodyTravel: current trajectory deadline,known barrier,HOT admission | geometric COLD projection and exact HOT handoff; no hidden native loading for COLD travel | replace far preparation branch and checkpoint representation |
| TransportBody,GroupFormation,RouteSpatialIndex,following | project common corridor progress for each member; detailed nearby steering only | remove full-distance per-member cell-path hints/indexes once no consumer |
| Body placement,recovery,departure pose,body codec | actual x/y/z continuity; forecast coordinate is not native support evidence | reuse lifecycle; update typed handoff and save/reset schema |
| Observatory,EconomyMapProjection,activity tracing | same as-of trajectory point and phase/missing-geography metrics | update readers, no second position store |
| Freight/provisions/economic planning | same coarse distance/time costs used by execution; funded contract/delivery still actual | update forecast input; retain commercial/resource owners |

Shared local PedestrianRegion/TopologyCache and exact navigation remain while
live consumers still require them. Delete only distant-only mechanisms whose
callers/producers are replaced; no wholesale deletion based on a class name.

## Execution order

1. Complete current caller/state/codec map and fix common trajectory ownership
   seam. Implement/test cheap graph/corridor/continuous-progress primitives on
   real bounded geography sizes; use a mature graph library when it fits the
   shared execution/packaging costs instead of recreating that library.
2. Connect shared generator forecast to real trade selection and transport,
   replacing old far preparation. Connect continuous body-owned COLD/HOT
   transition, exact terminal contact and restart representation together.
3. Remove superseded distant planner/caches/adapters/flags and adapt affected
   diagnostics/contracts. Compile and meaningful edge checks on the whole cut.
4. Deploy coherent build via pack scripts. Fresh geographic world/database only
   if changed saved representation requires it. No backward-compatibility branch.
5. Native acceptance: real dispatched/loaded/delivered/paid trade; repeat
   HOT→COLD→HOT near a blockade with same actors/cargo/health and continuous
   position, including interruption/restart. Compare computation/load/latency.
6. Prove multiple regional harvest/production/meal cycles with paid trade,
   no supplied goods/cash/assignments, no depletion of initial reserves; bounded
   supply interruption and recovery. Use faithful acceleration and normal-time
   control, not waiting for an unrelated harvest behind a technical blocker.

## Evidence

Predecessorbc448b31a deployed: main route coordination3.621ms/tick vs8.836
prior observational sample; this is not economy acceptance. Last retained native
slice224hungry/330,0sales. Existing runtime/data identity is in governance ledger.
KenshiCraft0.6.0 binary study (own generator,32block travel classes,component
labels,weighted grid,polyline March) retained under ignored
build/research-kenshicraft-20261130/findings.md. No foreign implementation copied;
its straight-line fallback is explicitly excluded from this design.

## Body projection seam (reviewed)

Use one body-owned poseAt(tick) projection with explicit supported-local versus
geographic-transit results. During transit, ActorLocation retains the last
confirmed contact as history; it must not be interpreted as the current pose.
Pausing/interrupting geographic travel stores continuous progress, not a rounded
SurfaceAnchor. A typed local landing establishes a real support before exact
arrival, stock contact or native birth. Existing scheduled terrain observation
must produce endpoint/landing knowledge without requiring a player. Update
TransportBody/cohesion, ResidentBodies admission, codec/recovery/death position,
Observatory and trace sampling to use that projection.

## Current first increment

JGraphT1.5.3 selected for graph/traversal algorithms (official Maven latest/release
and versioned docs checked). Coarse graph construction and shared reverse
multi-goal distance fields use resumable library iterators on bounded portions;
no monolithic Dijkstra/SCC call in an owner turn. An eager65k-node diagnostic
measured564ms build/167ms goal field, so that form was replaced before adoption.
TravelCorridor/TravelTrajectory are typed forecast/continuous math only. They
are consumed by the connected trade/group/body paths described below; these
component checks alone do not establish native acceptance.

## Connected forecast and body handoff increment

Trade forecast now requests shared generator/goal-field futures. Its worker
suspends on the actual prerequisite and resumes by addressed wake; it never
blocks a calculation thread. Local assembly/contact uses the existing exact
navigator. Retention of a withdrawn offer's distant detailed route and the
unstarted-far-route displacement branch are removed: world geography survives
independently of that offer.

BodyJourney distinguishes TimedKnownRoute from GeographicJourney. Body owner
poseAt returns Supported(contact) or Transit(point,paused). Geographic pause and
local landing are different transitions; landing preserves fractional x/z and
cannot fabricate native ActorDeparturePose. The model's confirmed fractional
COLD contact is saved and used by native birth. Existing terrain leases supply
missing landing columns without requiring a player. Body/codec negative and
progress checks pass, including interruption/restart/late-pause rejection.

The subsequent connected increment below supplies group preparation/execution,
known-blockage knowledge and nearby HOT steering. Full native mode-switch and
sustainable-economy acceptance remain open; component checks do not prove them.

## Transport integration and local refinement

Group missions now distinguish a geographic corridor from an exact cell leg;
forecast journeys have no fabricated SurfaceAnchor route. Native transport
prepares distant journeys through the shared graph, exact distinct terminal
stations through local geometry, and uses the same individual body owner for
continuous COLD travel. Physical HOT steering prepares a nearby supported target
along that corridor. Leaving an occupied building remains an exact local leg.

A local failure is not proof of disconnected coarse cells. The existing world
geometry owner retains a PassageRefinementArea, saved with ordinary navigation
knowledge. It survives HOT/COLD and restart and requires a bounded local connector
through that area. Successful exact connectors retain ordinary local geometry
checks; their success does not erase the whole area's uncertainty marker. This
uses the existing route planner, wait index, terrain leases and preparation lane.
No second native writer or transport-owned body/geometry store is introduced.

Current connected checks include group corridor codec recovery and refusal to
advance the group until every individual confirms its exact terminal contact.
Native blockade/restart and sustainable economic acceptance remain pending.

Reviewed progress corrections: a prepared body corridor is fenced by the captured
passage catalogue. A newly learned potentially intersecting area freezes COLD at
its knowledge-publication clock before it can resume under new knowledge; restart
uses the current pose. There is no active COLD clock waiting on a late scan.
Advisory JGraphT masks prefer a different coarse corridor, with an explicit
unmasked/local-refinement fallback rather than a false global disconnection.
If a preferred bounded connector is definitively unavailable, the same production
refiner searches alternative exits; it never renames NO_PATH to an idle UNKNOWN.
The pure progress check now executes this alternative-exit branch in unchanged
geometry, rather than merely running a separate wider-path calculation.


## Native deployment and acceptance in progress

Fresh geographic twelve-town world seed140, source3408abffc then compatible
84c067159, deployed2026-11-30. World6f198c36-dc67-4099-89cb-9311eea1f6b2,
330 recovered owners/no failures; initial clean joint checkpoint/restart verified.
Installed84c artifact SHA512566a162486684491ecb06cca3c15eda7212bd7dba932dabd06e1f57de4a8bee20eda0614f59a0565811482f03f12639a65dbab83441292a118f4a9b11a9bfca6.
Deployment and focused checks retained under ignored build/geographic-travel-20261130.
The common forecast reachedREADY7072cells/19goalfields on the initial process;
restart correctly rebuilds this derived cache. A diagonal freight lower bound
now uses Euclidean separation, matching the new admitted travel capability.

At tick7545, operator withdrawal removed1536 bootstrap bread through stock owners;
remaining starter bread0, no gifts/forced assignments/cash. A real autonomous
trade accepted a wood purchase with a finance hold, but still awaited its food
prerequisite. That is not delivery/payment evidence. Initial field forecast may
require~48k ticks from planting to maturity; a one-day observation cannot establish
renewable supply. Diagnostics use accelerated vanilla ticks with asynchronous
owner/I/O latency measured separately, then normal-time control. Report regional
flows per explicit interval, resource renewal and actual completed paid missions;
do not infer sustainability from zero hungry residents at fresh-world startup.

Remaining acceptance: connected dispatch→pickup→geographic travel→exact delivery→
payment; targeted native HOT/COLD/blockade/restart continuity; multiple renewable
regional food cycles without starter depletion and bounded interruption/recovery.

## Native connected corrections

The first native mission exposed a terminal-formation error: a reverse search
from the service station did not represent the incoming group approach. Terminal
formation now validates a bounded exact exterior-to-port path and allocates real
member stations along it. Bounded geometry carries its own clipped regional
revision/scope. Geographic body/group corridors end outside the building; the
final service contact remains exact. Definitive unloaded route refusal cancels
and releases the actual crew/finance; pending calculation preserves the mission.
A replacement food pickup also exposed an invalid ProductionPort station rewrite;
its declared machine station now remains unchanged while the inventory order
owns the actual physical contact.

Receiver discovery had a separate progress defect: each geometry publication
could reset a partial contact scan before its first route query. The neutral
alternative selector retains its finite scan, rechecks current contact eligibility
and rebases route descriptors. After the scan, a deferred rescan considers contacts
that opened. Common cargo and exact-item receivers use shared multi-goal searches.
A farmer's definitive receiving-route rejection now returns the same held harvest
to contact selection; pending navigation and stale predecessor refusals cannot
lose cargo or reset the successor. Native observation confirmed the sampled
farmer released the job/tool after this increment.

The next mission collected four produced breads, but then repeatedly saved
zero-edge COLD journeys at the same entrance apron. That apron was a no-parking
surface. Parking prohibition had been mistaken for an incomplete building exit.
An already reached declared exterior now permits onward travel only with actual
known support/clearance under departure permissions. It does not become idle
parking, and missing support cannot be replaced by exterior membership. This is
a local-to-geographic handoff correction, not a shorter forecast or a synthetic
arrival.

These corrections are not sustainability evidence. Day4 of the fresh world
harvested402wheat/produced95bread, below regional demand. Much of that startup
observation used400target/approximately100actualTPS; async queue latency does not
scale with game time. A bounded45s capture measured owner-preparation queue
p50=1180ms/p95=2563ms versus slice CPU p50=.756ms/p95=2.68ms. Its raw recording is
retained; the generic normalized report exceeded its512MiB output bound, so only
an explicit bounded aggregate is available. No normal-time throughput claim follows.
Physical paid trade, native mode switching and multiple renewable regional cycles
remain the outstanding acceptance boundaries.


The next native journey (Clearwater resident7-30) progressed through assembly,
continuous COLD corridor travel, actual source contact and the return home.
Merchandise admission was refused at source (tick229624), so the mission closed
LOST at251761 with zero acquired goods/payment. This proves travel and autonomous
cleanup, not successful trade. Exact refusal diagnostics now retain the stock
owner's reason instead of reporting only cancellation; late reservation of a
concrete source lot remains a source-visible exposure to local consumption.

A bounded player-free hot_region at x48..95,z5984..6047 materialized the same body
at a fractional boundary pose, then released all tickets/bodies on expiry and
resumed COLD. During HOT the old steering selected an isolated nearby surface and
stalled. Steering now uses the existing addressed planner for one bounded search
to any suitable forward contact, retains the connected route and its exact
knowledge basis, and passes that route to native actuation. Local geometry changes
refresh that calculation; ordinary forecast refusal is a diagnostic outcome.
Definitive local failure triggers the existing learned-area/refinement and a
fresh forecast from the actual pose. No second local pathfinder or chunk loader.
PassageRefinementTest covers an isolated closest layer with a connected alternative
and continued movement toward the next segment. Native HOT progress remains to
be rechecked on this corrected artifact.

Funded transport now reserves both existing cargo participants before leaving
PROVISIONING for ASSEMBLING. The arrival RESERVING stage reuses the same exact
claims; it does not promise a source lot for an unprotected multi-day trip.
Existing death/resumption/cancellation paths retain/rebind/release those same
stock-owned claims. A refused admission cancels at home rather than spending a
roundtrip on unavailable merchandise. Pure owner/codec checks exercise reservation
before any journey, exclusion of competing local use, snapshot recovery and both
reservation releases without creating/deleting stock. Native successful payment
and regional balance remain open.


A later normal20TPS economic cut isolated the crop handoff: Clearwater owned329
wheat but none was unclaimed in storage. Actual carried accounts held roughly
15–25 each. A bounded native trace showed the selected worker's dispatch threshold
changing1→63 while receiving preparation still enumerated contacts; the worker
resumed cells and its new origin invalidated the unfinished receiving search.
The owner now retains SELECT_STORE before waiting for a recipient. Its exact held
cargo remains committed in cohort advice through route waits, changed demand,
interruption/recovery and a conclusive approach rejection. The native adapter
can admit this dispatch before unrelated next-cell preparation completes; it
continues using the common receiving search and stock transfer. Existing Temporal
DEPOSIT restores to that same boundary. No transient planner map owns the business
intent. The owner/codec check exercises pending receiver→changed work advice→same
held intent→real destination; native flow and sustained balance remain unverified.

The native retained-dispatch trace confirms24wheat (resident7-11) and26wheat
(resident7-3) passing SELECT_STORE→TO_STORE→DEPOSIT→SELECT_CELL with actual stock
adoption and tool closure. Clearwater stored265wheat at308454, from0 in the earlier
cut; its east oven started7bread, with supplied main/west ovens. This late-workday
short probe is not a full-cycle capacity comparison or paid-trade acceptance.

Receiving trace also isolated a shared latency source: sharedSearch buffered all
213warehouse descriptions before publishing its first route group (observed next
120→204→first query). It now seals a bounded prefix at the existing search window
and queries it while describing later alternatives. Pending prefix work cannot
hide later groups. The same consumer-neutral path serves cargo and exact-item
returns. The focused test confirms a reachable nearby receiver starts before
all213unrelated alternatives are described; existing refresh/pending/failure
cases remain green. Native latency and sustained renewal are still separate checks.

The ordinary-speed day13 WORK window produced455bread from958harvested wheat;
day14 WORK harvested1427wheat but only154bread had completed by348333. These
are working-window cuts, not complete daily balance, and they do not establish
660bread/day. Native Redwillow fuel transfers did complete, but some roundtrips
spent about2800ticks delivering only1–2planks. Its contemporary free grain was
also scarce: this is not proof of a missing logistics adapter or unallocated fuel.

A source-proven buffering defect did exclude every oven except the first sorted
station, including a later oven's own delivered surplus. Successor advice now
assigns private INPUT surplus to its own active oven first, then distributes the
remaining shared pool deterministically without duplicating grain or outstanding
food demand. Idle stations cannot suppress active ones. Stock remains the only
spending authority. Focused OwnedProductionDemandTest passes44cases, including
two active ovens, scarce shared grain and private surplus at the later oven.
Current body diagnostics also expose the journey's projected fractional pose;
the retained checkpoint position is not the moving COLD position or proof of
native support/contact. No renewed-capacity gain is claimed before native evidence.

The corrected HOT probe on actual returning carrier7-24 retained the same body
UUID/health, sampled about33blocks of physical movement over60seconds, then
released all100loaded/36ticketed columns and resumed continuous COLD at the
observed fractional pose. This is native movement/handoff evidence, not a visual
client acceptance or completed paid trade. Its pack animal subsequently exposed
a separate landing refusal at a fully known frozen forecast point; that remains
open. Day14 full24k report contains1427harvested wheat/508bread; its FREE window
was accelerated, so this is functional output, not normal-time daily capacity.

Production delivery lifetime is now separate from short batch lifetime. A finite
RESTOCK step in the same economic plan retains an existing courier's exact use
through pickup and delivery, without authorizing the completed recipe again.
Pending pickup assignments precede new expenditure; a loaded courier retains
its receiver with zero renewed spending permission. The next batch counts that
same port's incoming goods even if they belong to an earlier batch. Closing the
job or ending economic demand retires this continuation. No additional job or
stock store was introduced. Production-side selection still excludes RESTOCK;
logistics/stock admission checks the exact retained delivery use instead.
Before publishing prepared plans, the native adapter compares the current finite
delivery manifests and remaining pickups with its captured basis, avoiding stale
absence erasing a delivery accepted during preparation. Movement revision churn
does not invalidate preparation. New admissions still recheck stock authority.
Focused economic checks plus native compile pass, including a real COLD TAKE,
snapshot/next-batch coexistence, zero duplicate spending, actual port PLACE and
continuation closure. Native recurrence and paid delivery remain to be checked.

Geographic landing now checks support under the complete declared footprint,
including neighbouring columns, with the same exact x/z. The old centre-column
query can reject every level when a higher neighbouring block supports the wide
body but obstructs the centre column's lower floor. The common body geometry
query uses real support/clearance and keeps unknown cells unknown; it does not
move a body sideways or relax the retained-pose event. The focused shape test
covers that failure, an unknown neighbour and obstructed headroom. Native pack
progress after this correction remains a separate check.

The first native footprint build exposed an omitted owner invariant: ActorLocation
still required the exact centre to lie in the supporting block's column, rejecting
three valid overhanging contacts and stopping their native adapters. Its existing
semantic integer support anchor is retained; the exact contact remains the actual
fractional pose. Validation now requires real footprint overlap with that anchor,
not centre-column equality. The connected check passes geographic pause→landing
event→body-owner adoption→snapshot with the same x/z, unchanged vitality and a
neighbouring support, and rejects a remote off-footprint support. Native observation,
departure-pose and saved placement already use that same semantic support anchor;
their coordinate representation was not changed. Body refusals now log the exact
change/reason, and landing diagnostics retain bounded per-column support/medium
facts for the unresolved pack contact. Focused travel/shape checks and native
compile pass; the broader owner check exposed an unchanged old-format test which
expects IllegalArgumentException where its codec wraps UncheckedIOException, so
no all-suite-green claim is made.


## Bounded resolution of an unconfirmed arrival section

The native pack at (-52.045,64.358,5963.955) stopped above water, while its old
persisted support was a cave floor. Exact saved MCA data confirms gravel at
59–60, water through62 and a separate cave at28. A virtual outdoor marker cannot
claim that cave as a new surface contact. Outdoor landing now considers outer
supports; an actual retained physical contact can still use its own level.

When the frozen forecast has no supported contact, the body adapter retains a
bounded incoming-contact cursor (64 corridor work maximum) and asks the existing
addressed local planner for a connected approach. It persists GeographicApproached
under the same grant/vacancy, with positive-time local travel and no destination
service effect. This refines the unconfirmed COLD marker back to an incoming
entry; it does not assert that every coarse forecast point was physically exact.
At zero progress the real saved origin cannot be replaced by a different level.
The local path remains subject to normal body execution and arrival checks.

Both contact and approach preparation compare existing profiled regional terrain
revisions on the worker. Foreign inventory/forest publications do not erase the
cursor. Relevant terrain changes invalidate its bounded search. Known negative
answers are retained until those dependencies change or missing terrain arrives.
No new pathfinder, queue, global cell hashing or world-spanning survey is added.
Component checks cover water/cave separation, owner transition, duplicate/late
results, snapshot/event roundtrip and actual local checkpoint completion. Native
pack recovery and renewed regional food balance remain unproved for this change.


## Forecast policy v2: validate transitions, not only cell centres

The first native bounded approach correctly refused the retained pack forecast:
all incoming columns through64work were under water. Evidence incoming-columns.json
under build/geographic-travel-20261130/geographic-approach-native was read directly
from saved MCA, without loading chunks. Enlarging the local recovery limit would
hide the actual source defect: dry centres did not imply dry connecting segments.

Before issuing a v2 corridor, the geographic service evaluates every crossed
generator column under a conservative1.5-block horizontal transport footprint,
including both endpoint connectors. Boundary-event interval coverage includes
thin water strips and side columns, rather than widely spaced point samples.
This is still a generator forecast: later player changes, collision, access and
real contacts remain local physical concerns. Existing shared preparation leases
run four column evaluations per bounded slice. The generator clone is protected
per column; completed segment futures and a bounded column memo are shared.

A rejected graph arc is excluded in subsequent shared goal fields, including when
an advisory PassageRefinementArea mask is exhausted. Water refusal is never removed
by that fallback. Only goal cells with a validated dry connector to a specific legal target enter
the shared goal field. That mapping is retained for the final connector, so a
nearby wet-connected goal cannot hide a farther dry-connected goal. A refused
source connector rejects that start candidate. Preparation
remains awaitable; no Minecraft chunks or detailed distant geometry are requested.
Policy identity v2 distinguishes those corridors from old centre-only predictions.
A current obsolete forecast is explicitly retired by the body owner only while
native vacancy remains valid and its retained physical contact still matches the
original departure. Contact, health, goods and activity authority are unchanged;
elapsed time is not refunded and destination arrival is not awarded. The ordinary
consumer then replans with v2 from that contact. This repairs forecast validity,
not backwards save-format compatibility or a second navigation implementation.
Native recovery and sustained food/trade renewal are still pending this increment.


## Separate economic forecast from execution of the next transition

Native v2 exposed an excessive preparation barrier: all economic ETA queries
launched strict full-corridor/connector validation. The atlas completed, but
75–92 segment futures competed while no goal field had yet been issued. This
was progress, not a dead worker; waiting longer would only measure the cost of
the wrong full-path prerequisite. Retained geographic-policy-native/follow
captures bind this finding to c65c48c76 in the same world.

The shared service now exposes distinct advisory Estimate and executable NextLeg.
Trade ETA, group itinerary and HOT steering keep a full advisory corridor with
its real terminal target. They exclude already rejected wet arcs but never assert
physical arrival. Only body travel asks for NextLeg: the final connector remains advisory until
it becomes the next transition (or one-step lookahead). Already completed refusals
remove their endpoint candidates; pending candidates remain possible. A completed
current prefix can depart immediately. Only that first transition is mandatory; at most
one subsequent graph transition is prefetched. A wet graph transition is excluded
and replanned, including when an advisory local mask is exhausted. Negative
selection cannot hide pending alternatives. A landed intermediate contact resumes
the same semantic order toward its original final approach, not toward the prefix
endpoint. Coarse-height mismatch at identical x/z does not produce repeated
vertical-only legs. No extra queue, pool or scheduler-policy change is introduced.

ModLens CLI was unavailable because its config still points at a removed checkout
key. The actual existing NeoForm1.21.1/NeoForge21.1.248 prepared sources were read
locally instead: NoiseBasedChunkGenerator.getBaseHeight delegates to a newly
constructed NoiseChunk for each requested column/predicate. This supports keeping
strict generator checks out of every economic ETA request, not weakening actual
movement checks. The local tool-path repair is not this game-code increment.


Execution admission does not fan out all nine start connectors. It prepares the
nearest feasible current connector, then follows the shared graph from its centre;
a completed negative advances to the next candidate. These finite generator jobs
have a concrete producer, unlike unknown physical geometry. Only one lookahead
is admitted. The native first prefix probe exposed39concurrent speculative start
segments under the same terrain owner; that breadth delayed the one needed for
movement. Current transition work now uses ORDINARY CPU class; atlas/ETA fields
remain BACKGROUND. This uses the existing scheduler, with no added pool or queue.
The initial accelerated probe included atlas warmup and ended on this preparation
barrier; its food rates cannot establish steady production capacity.


## Native height regression and remaining local-path boundary

02e4 native pack7 completed geographic prefixes (events14–27) and excluded wet
arcs, with occasional backtracking as new rejected arcs changed the shared field.
The carrier7-24 hit a distinct regression at event531: forecast(-489.5,68,5133.5)
resolved to roof contact78. Native actor then had KNOWN_ROUTE_UNAVAILABLE to its
ground-level destination. The previous highest-support policy caused that jump.
The corrected policy selects near forecast height and uses the existing continuous
body sweep to reject downward projection through solid/wet layers. A real retained
physical contact remains separate. Tests include the observed ground68/roof78 case
and its overhead/downward negative, plus water/cave and overhang cases.

The first completed fast window (48,068ticks,100TPS after atlas warmup) produced
511bread/1020wheat and consumed531bread; hungry298. It does not prove steady food
capacity or trade closure. Evidence admitted-prefix-renewal and carrier-landings.txt.
Use the existing joint checkpoint compatible-1796080783-3cb888b0, before erroneous
carrier531, to replay the corrected transition rather than introduce pose gifts
or permanent compatibility/recovery branches. Preserve both world and PostgreSQL/
Temporal state together; identify any external observatory rollback separately.

A source-proven remaining shared defect is local Route admission's global
sameStructuralGeometryInputs fence: foreign resourceSites/forest/extractionSites/
physicalDeltas identity change can discard a ready path. All ordinary body activity
families use this boundary. Quantitative food-gap attribution is not yet proven.
The existing immutable regional providers and noncomputing ImmutableResultView.find
can support a prepared/current local-facts boundary. Do not treat a completed old
worker snapshot as current: local explicit cells, physical unknown, site/storage,
profile and access scope also matter. Hold and revalidate ready paths on a cold
facts miss; do not restart search merely because those facts are not prepared.
The connected height replay passed; the prepared/current regional correction below replaces this gate.


## Prepared local geometry adoption

Native height replay on730 verified the same carrier event531 lands at68 and
continues local COLD travel (height-replay/carrier-landings.txt), after joint
world/Postgres/Temporal restoration of the pre-roof checkpoint. No pose gifts.

The common motor now retains its completed path while the current physical image
is prepared off-thread. PreparedNavigationGeometry publishes bounded immutable
regional revisions through the existing ImmutableResultView; native find never
builds geometry, starts search or grants authority. The closed spatial/site
providers declare cheap complete input identities. Crop/job/stock quantities are
not base-world geometry. Actual forest regions, extraction geometry, authored
structure conditions, installed/storage footprints, explicit native observations,
unknown scars and permission-related facts remain inputs. The route's own profile,
grant, semantic order, source/contact and vacancy checks remain at adoption.
Query-specific field overlays still use their existing separate checks.

A positive route captures only its bounded physical footprint. A remote physical
publication may require a new prepared image but cannot discard that path if its
local facts match. An actual changed local obstacle/unknown rejects it. Negative
route results retain the existing searched-scope proof rather than borrowing a
positive path footprint. Geographic landing and approach adoption use the same
prepared/current fence: merely completing an old future is not freshness evidence.
This changes the common body consumer across food, courier, production, field,
forestry, mining, trade and personal activities, without another scheduler/pool.
Native effect on food renewal and trade completion remains to be measured.

The initial global-image key was rejected during review: continuously changing
remote geometry could otherwise withhold adoption forever. The cache is keyed by
local provider inputs and footprint, not global world publication. Native local
keys use existing regional pages/tree directories; fixed storage gets a prepared
surface directory and physical fields only, excluding independent slot grants.
Extraction uses co-located worksite inputs and regional geology/exclusions. Rare
bootstrap/hive/road/legacy semantic-delta epochs remain conservative. A new surface
catalogue may need its directory prepared; ordinary stock/observation updates do not.
The regression requires adoption under16continuous remote publications before
any preparation of those remote snapshots, plus true local obstruction/unknown.

Focused PreparedNavigationGeometry tests pass. An exploratory broader run of
KnownPedestrianRouteKnowledgeTest had14of31 old authored-fixture failures, in
unmodified callers that do not use the new API; it is not an all-suite green claim.
Do not restore removed production paths to satisfy those stale authored fixtures.


## Geographic continuation owns its field read

A source-proven continuation defect remained in geographic goal discovery:
32-entry LRU can evict a completed GoalField before the awakened caller replays
estimate. Re-querying the cache then starts the same field again. Waiting on a
passage also does not retain the field needed by the next replay. This is a
reachable starvation schedule, not yet a quantitative attribution of pack7's wait.

Each existing consumer cursor now owns its FieldKey+future through its entire
read phase, including intermediate passage waits. A changed field key (goals,
mask or rejected wet arcs) still selects fresh work. The shared LRU remains bounded
at32; it shares/discovers producers but cannot revoke a consumer's completed read.
A reader keeps two fields for masked/unmasked alternatives. Trade's existing
candidate cursor keeps at most4 leg readers (receiving, approach, delivery, return)
and releases them on candidate advancement. Body releases on goal/origin change
or completed departure; transport/steering release with their current task.
No weak cache, additional queue/pool or abandoned-reader pin in shared discovery.
Field-build/eviction/retained-after-eviction counters make real reuse observable.

## Ordinary-speed renewal and route attribution

The 100TPS windows do not establish ordinary daily capacity: owner CPU and IO
were not accelerated with hunger/crop clocks. The ordinary20TPS control retained
all12towns/330residents, no starter bread/gifts or forced assignments. Its first
24,244ticks harvested1413wheat, produced562bread and consumed566bread; wheat stock
fell1244→968. This is not a sustainable balance or a new paid-trade proof.

The pack7 journal contains real backtracking under the same semantic order.
Growing wet-arc exclusions can legitimately force a return; a total counter
cannot attribute a particular reversal. Body diagnostics therefore retain the
last adopted origin/start/next/destination and its actual goal-field inputs.
The world diagnostic retains only16most recent rejected transitions. Both reads
are passive and bounded; clipped field descriptions explicitly say incomplete.
No alternate body/route authority or new search lane is introduced.

A saved-native-MCA probe of(192,6208)→(192,6080),8block lattice/bbox+64,
full1.5swept footprints, found no dry bypass after399reachable vertices and
16,707unique columns, with no missing chunks. This limited negative does not
justify a new curved-connector mechanism or prove global disconnection.


The completed ordinary48,246tick window harvested2782wheat/used3204, produced1068
bread/consumed1076; wheat stock1244→819,bread30→23,165/330hungry,no newpaid sales.
This still fails renewable economy acceptance. A later100TPSfunctional choice
capture was stopped on pack5's exact local NO_PATH near pickup;20TPSwasrestored.

That failure exposed a common handoff defect: geographical landing retains a
NavigationContact, but forOwnedActor/forActor formerly bound only native departurePose.
A wide body was routed from the support's centred cell rather than its confirmed
feet pose. Both evidence forms now use the existing outward-first-edge geometry,
with current full-footprint support/clearance/sweep validation and distinct cache
identities. Model contacts create no native epoch or lease. The vertical-settlement
guard also preserves a valid COLDcontact, and body poseAt retains it through local
index0/checkpoint0. Local pending plans and negative reuse compare the actual
owned departure contact. No adjacency, target arrival or physical custody check
is relaxed. A connected regression covers this edge through route, interruption
and snapshot; focused checks pass. Native pickup/delivery confirmation is next.

The first-edge view also reports missing geometry for the actual retained
footprint. A known blocked nominal centre cannot turn a missing neighbouring
body cell into terminal NO_PATH: the query retains that concrete survey/wakeup.
The native/current-contact checks remain shared, with no synthetic support.


## Geographic preparation ownership and horizontal producer identity

A 30s native JFR during a functional100TPS probe found173geographic terrain slices:
1.799s CPU/1.892s running wall, with16.849s between slices (median75.449ms,
p95=304.814ms,max505.260ms). These are ordered preparation events, not an exact
critical path of one arc and not ordinary regional capacity evidence. All atlas,
field and passage producers formerly charged one world terrain owner. Existing
consumer readers now carry their established settlement/body scheduling owner;
shared fields and current passage producers charge their first initiator. Atlas
sampling remains world/background work. Shared consumers do not create another
producer or CPU vote; neither pools nor scheduling policy change.

The dry-passage producer classifies X/Z generator columns and a swept width. Its
old key also included endpointY. Native landing can refine forecast height, so a
previously prefetched transition was silently a different key at departure. The
bounded shared memo now keys canonical horizontal footprint+width, preserving
pending and completed outcomes across height refinement and reversal. A focused
regression checks that an outstanding producer and its later water refusal survive
that real sequence while a changed width or horizontal endpoint does not alias.
Focused surface/graph checks and native compilation pass. Delivery/payment and
ordinary food-renewal acceptance remain open.


## Mission food policy retires unrelated distant cell searches

A pending CELLS/64query(-704,67,3392)→(-1525,66,3091), 6.63Mwork/1061regions,
was attributed through the exact actor diagnostic to executor:carried-supply/meal,
not the geographical transport. The expedition participant was still controlled
by mission5-4. The old mission capability allowed home stores only before
 departure; the owned meal entry had retained only the interruption check.

TransportJob now grants home-food access only to its exact participant grant
while provisioning/assembling, and during home loading for source delivery.
Returned-but-not-released participants remain mission-owned. The native adapter
reads that current owner's publication; a missing view does not mean free access.
The meal composition keeps personal carried food first and suppresses only new
home-store discovery when the mission denies it. It also clears the retained
supply cursor/future and native subscriptions. Already admitted meals, stock
operations and release still settle through their existing paths. Ordinary remote
workers are not suppressed by a distance heuristic. The focused lifecycle and
existing portable-meal/group-replenishment checks pass; native adoption is next.


Trade's advisory approach/return estimate also used a home-identity shortcut:
if dispatcher and destination belonged to one settlement it requested a detailed
local estimate even for distant contacts; a nearby foreign contact did the reverse.
This is a separate static inconsistency, not the cause of the observed meal query.
It now shares the existing96block locality rule with actual transport departure;
all candidate contacts must be local to use that local estimator. Ownership still
controls access, cargo and consent. The obsolete identity parameters/helper are
removed. Native compilation passed; no new mechanism-only test was introduced.
The deployed mission-food slice already shows no home meal plan for the exact
crew and no pending detailed queries longer than256blocks in the observed cut;
paid delivery and full regional stability remain open.


## Enforce the existing CPU grant between batch members

Pekko's owner Run bound one CPU lease around an entire staged batch, but started
every Work even after the lease expired. Each handler's guaranteed first algorithm
checkpoint then bypassed that enclosing lease again. Charging debt at Finished
protected later fairness but did not bound this uninterrupted burst.
The worker now checks the same lease before starting another member, guarantees
one attempt, and retains the unstarted tail ahead of already-yielded members.
Admission/cancellation and inFlight still settle only through the existing Work
and Finished protocol. No pool, urgency class, owner vote or arbitration change.
One indivisible expensive handler can still overrun; this is not preemption.

Actual Pekko regressions check another owner's service before a large expensive
batch finishes, cancelled unstarted work, and progress past a yielding prefix.
The old cross-handler memo test was narrowed to its valid within-handler scope:
a legal CPU yield need not preserve one thread-local memo across handlers.
All23runtime checks pass (batch-cpu-check-fixed.log); the initial failure was a
test-side argument-evaluation race, fixed by waiting before reading its witness.
An ordinary20TPS native control JFR is retained at mission-food-native/
ordinary-batch-control.jfr. Native latency improvement and paid terminal delivery
are still unproved until the combined increment is installed and observed.


## One published economic assessment for execution consumers

Ordinary30s after the CPU-cut still contains563owner Work slices above20ms;
longest sampled calculations include138ms in OwnedManufacturing/Input.plan,
ProductionChainAllocation and source forecasts. Repeating a global demand solve
in staffing, source/worker selection and quote preparation consumes the same
pool used by geographic continuations. The CPU-cut bounds batches, not one
indivisible solver. The two ordinary samples show home5first-queue median284→80ms
and between-slice median37→1.37ms, but differ in game phase and are not controlled
capacity/speedup proof.

The actual economic owner now retains the exact (chosenPlan,calculationResult)
pair through its existing asynchronous acceptance. After accepted receipt it
publishes one disposable Assessment per home, matched by current plan sequence,
before waking readers. A late receipt cannot replace a newer plan's assessment.
Recovery rebuilds this projection through the ordinary owner replan; it is not a
second canonical store or persisted schema. Quotes use matching published facts
alongside their current stock/finance/quotes. Staffing and mining use the accepted
plan's raw shortfalls (already used for crops); changed shortfalls address those
consumers. No independent fallback global solve remains in these consumers.
The obsolete zero-argument adapter/accepted-recalculation branches and unused
mining-worker manufacturing capture are removed. Explicit alternative-market
comparisons remain; discovery of a real route offer must still reach the owner
before it can fund it. No eager accepted=0 refusal was introduced, because that
would need to preserve WAITING_PRODUCTION_PORTFOLIO discovery semantics.

One focused publication regression covers missing recovery facts, a new plan
before its facts, and a late old receipt after newer facts. Existing resource
allocation and trade journey checks pass (production-assessment-check.log).
Passive trade diagnostics expose productionPlanSequence/productionAssessmentReady.
Native CPU reduction, resumed production and paid food trade remain unproved.

The installed natural-r43profile was inspected directly: bread320work units,
3wheat→1bread, max2bread/meal and12000working ticks/day. The historical640work trial
is overridden by current wood-production content; no balance change was made.
A saved-MCA8block/full1.5footprint probe from(-960,3008)to(-1520,3032),bbox+256,
found no dry bypass (1648reachable vertices/72993columns/missing0). This limited
negative does not prove regional disconnection. The 900sec mixed20/60functional
observation ended without another paid sale;20TPS restored and trace saved.


## Reselect after a confirmed geographic continuation refusal

A dry departure prefix was still published after its selected lookahead arc
was confirmed wet and excluded. The prefix itself was safe, but choosing it
still relied on the disproved old goal field. A negative final connector was
also ignored during lookahead. This permits avoidable backtracking; it does not
prove an infinite loop or establish that a different dry route exists.

A known refusal now requests a field for the new exclusion/endpoint set and
suspends through its exact existing future. All original endpoint alternatives
are reconsidered, including another contact sharing the same coarse cell.
Pending lookahead remains nonblocking, and unrelated new exclusions impose no
global barrier. Current actual origin/custody and physical refinement remain
unchanged; one selection yields instead of recursively scanning blocked arcs.
Focused graph/surface checks and native compilation passed. Native delivery,
renewable food balance and paid food trade remain open.


## Scope market invalidation to actual production consumers

A30second ordinary native sample after401 contains440owner slices above20ms,
32.597CPU seconds in those slices. Entry-stack classification assigns28.084seconds
in354slices to canonical Market.calculate (unclassified slices remain separate),
not to repeated explicit market comparisons. Execution samples corroborate the
entry split:703canonical/4explicit/235geography/459other; these are sample counts,
not exact CPU durations. The sample does not by itself establish an exact passage's
critical path or prove that every calculation was redundant.

The mapped production Basis included every settlement's group priceRevision.
But Market.calculate consumes actual offers only for its own purchases and
prospective offers only for its own exports. Thus a new unrelated quote made
all other homes eligible for another whole allocation solve. The captured market
basis now uses only revisions whose unexpired published offers can affect that
home. Relevant buyer revisions remain whole: rival prospective export offers to
the same buyer must still affect preferredProspective. Appearance/removal/expiry
of the home's relevant publication changes its basis. Cash, receivables, provision
targets, source quantities and physical custody checks remain current as before.
Additionally, actual offers are filtered to this buyer before the empty-market
check. Previously any foreign offer caused an extra full no-market solve, only
to be discarded by sourcingOffers. Prospective exports still compare all rival
sellers before selecting this home's exports. No debounce timer, dropped owner
wake or accepted=0 shortcut was added.
Idle station revisions were inspected but deliberately retained: prepared supply
orders are tied to exact station.revision+1, so removing those revisions without
changing the admission contract would lose a real dependency.


## Screen major water barriers in the selected coarse corridor

Dry128block centres do not imply a dry arc between them. Native5-4 repeatedly
backtracked as those river intersections were discovered by actual one-edge
lookahead (45sharedwet exclusions/15minutes in the latest functional slice;
not all refusals belong to5-4). A biome-screen of every atlas arc would add a
large common startup barrier. Instead, only a selected coarse corridor receives
one retained/sliced ORDINARY preparation, shared advisory per-edge memo, and
cheap river/ocean-biome samples at8block intervals. A tagged sample triggers the
existing exact generator-column water check. Only an exact wet observation
rejects that connector or graph arc; biome membership alone cannot reject dry
banks. Rivals/other routes share completed edge facts, and actual1.5footprint
and native nearby/HOT checks still govern departure/arrival.

The screen retains its cursor/future in the caller's existing Read, wakes through
that exact future, and yields between bounded samples. Previously known/full
negative footprints invalidate optimistic screen hits. A failed start connector
tries another start; a failed graph arc requests a new goal field; a failed final
connector reselects all endpoint alternatives. Both pricing and movement consume
these same geographic facts. Atlas construction/startup, world schema, pose,
resource custody, worker pool and local one-transition lookahead are unchanged.
No continuous server chunks are generated by this forecast.

The screen is deliberately incomplete (8block sampling and tagged biome filter).
A pass is NOT a full dry-footprint proof; a coarseNO_FORECAST_ROUTE remains a
limit of this model, not proof that no curved physical path exists. Undirected
water facts do not change directed uphill/downhill costs. Passive riverScreen
counters expose builds, biome columns and cumulative CPU. Native caught-refusal
coverage, latency and paid terminal delivery remain unproved until deployment.
Focused regressions cover dry bank/negative coordinates, retained progress across
single-sample grants, exact wet refusal between dry endpoints, and the incomplete
untagged case requiring the original footprint producer. Graph/surface checks and
native compilation pass (river-screen-check.log).

A read-only review identified a continuation hole if a retained negative final
connector outlived its shared passage-cache entry (eviction or all slots pending).
The query Read now retains rejected connector footprints directly; endpoint and
start selection consult those witnesses independently of disposable caches.
Matching uses horizontal identity, consistent with screen keys, and coincident
centres are not misclassified as a real graph arc. The witness lifetime is this
fixed endpoint query, not a world history. This closes the completed-negative /
same-field reconsider loop without requiring a discovery-cache admission.

The predecessor1aa native observer finally reached5-4delivery at1104371:
acquired4sticks, paidRaw87800445→99999997, exact seller6/buyer5. At1107105 the
finance receipt is FINANCE_SETTLE and transport RETURNING/tradeCLEARING. No gifts
or forced assignments. This proves the paid transfer, not return cleanup,
renewable food trade or steady regional balance. The route-scoped river screen
is not yet installed in that proof and receives no credit for that result.

At1109562 the predecessor5-4trade is inactive after FINANCE_SETTLE and the group's
return; source/destination/4stick acquisition/payment/cleanup are all observed.
This is one completed paid commodity cycle, with the timing/stock limitations
above. It does not satisfy the renewable food-and-trade outcome.


## Continuous COLD waypoint execution (2026-12-01)

The body motor no longer treats every coarse waypoint as a Minecraft contact.
Previously each 128-block model leg paused into GeographicBodyLanding, which
requested FULL native chunks and a NavigationTerrain image even without a player.
One retained next-leg future now prepares the next dry-footprint prefix while the
current model leg runs. At its endpoint GeographicContinued appends the prefix
under the same grant, vacancy, semantic goal and geography. Its game-time clock
starts at actual adoption, so waiting cannot grant travel progress. The confirmed
support remains historical; only body poseAt is the moving virtual position.

HOT appearance, interruption, local refinement, proximity to a semantic activity
or the bounded history limit still require the ordinary exact-contact handoff.
History is bounded at 4096 points, leaving room for the owner snapshot and retry
receipt. New passage facts affect the uncompleted suffix rather than old legs.
No new native writer, chunk loader, scheduler or business owner was added. Passive
geographicContinuations counts accepted receipts; projectedChunkLoaded reads only
getChunkNow and never loads a column. These permit a native observation of actual
progress across unloaded columns. Existing format6 snapshot fields are unchanged;
new typed event13 carries a continuation, not an invented supporting surface.

Model progress/interruption/codec checks, native compilation and packaged/isolated
artifact checks pass (continuous-cold-delivery-check.log). Native acceptance is pending.
This increment alone does not establish regional food or trade sustainability.


Native93e6 verification: the existing7-2 pack accepted multiple GeographicContinued
receipts while projectedChunkLoaded=false; positional progress and frozen waits
were recorded in continuous-cold-native/. A bounded20TPS HOT-region probe then
froze the virtual pose, obtained native contact and materialized the recorded
body in11.3seconds including region preparation. After region release the same
body retired and resumed geographic COLD, with the projected pose beyond that
contact (continuous-cold-hot/{native-confirmed,after-stop}.json). No order/resource
was supplied. This proves the handoff boundary, not terminal fuel delivery or
renewable production. Selected coarse paths still backtrack as wet arcs are
learned; no smooth-travel or capacity improvement is inferred from this probe.

## Count walkable levels after clearance, not buried blocks

Native resident:1-2 retained a FIELD_HARVEST return-tool operation since1210243;
at1222986 its common body motor reported SAFETY_LIMIT/LAYERED_REGION_SAFETY_LIMIT
for the ~40block return. Source mapping identifies a shared false rejection:
retained block overlays enumerate all supportSafe solids (including buried
rock), ProfiledPedestrianGeometry preserves them, and PedestrianRegionBuild
rejected a raw column above64 entries before checking clearance. A deep solid
column could therefore prevent an otherwise ordinary local regional route.

The64level bound now applies to admitted walkable nodes. Raw input remains
bounded by4096 candidates; total region4096nodes/32768edges and cooperative
per-candidate cursor are unchanged. The retained observed-collision regression
uses144solid supports with one free top and requests an actual regional estimate;
a separate65free-storey case must remain SAFETY_LIMIT. Existing unknown clearance
checks remain required. Native recovery of the specific worker is pending;
not every aggregate LAYERED_REGION_SAFETY_LIMIT is proven to have this cause.


## Bounded trace export and exact cell-preparation clocks

The96acd functional80TPS window1245731→1294489 (48758ticks/615.9s) gathered
1567wheat/1230used,410bread/393eaten; hungry259→291, neither selected fuel trade
closed. Fieldworker1-2 returned tools and resumed later jobs. This is progress
proof for the cap correction, not renewable balance or ordinary-speed capacity.

Its110426-event raw recording remained intact, but ActivityTraceReport discarded
the whole export above100000events. Export now selects the newest100000sequence
numbers in a bounded JDK priority queue and streams those records on a second
pass; JFR thread flush order cannot select the wrong tail. availableEvents,
eventWindowLimit and eventsTruncated distinguish retained evidence. Complete
capture stays false when any prefix is omitted. The original recording is unchanged.
Focused trace/field checks pass; replay of that actual raw file exported100000of
110426, retained END, omitted START and reported completeCapture=false.

The partial activity intervals identified significant SELECT_CELL/SELECT_STORE
observations, not CPU. A separate ordinary20TPS60s JFR measured home1preparation
queue p50.616ms/p95131ms and between-slice p50.342ms/p958.7ms; those do not alone
explain all multi-second cell waits. Read-only review found a finite-cohort result
barrier, but no proven lost wake and no justified estimate of its effect. Rather
than change scheduling speculatively, field-cell-preparation now records
CHOICE_COMPUTED, FUTURE_READY and CHOICE_USED with one cohort reference. The async
records carry the captured inputTick (not a fabricated current world clock),
request-to-ready host duration and actual JFR wall timestamps. Observability only;
cell eligibility, authority and publication behavior are unchanged. A short
ordinary-time observation can distinguish calculation, cohort holding and owner
adoption without another long agricultural run.


## Keep crop coverage across actual downstream handoffs

A 90-second ordinary20TPS native trace distinguishes cell preparation from its
application:26 choices, all single-worker cohorts, computation p50=2.624ms/max90,
cohort hold max0.131ms;23 adopted choices p50=49ms/max247. This does not support
rewriting the finite cohort scheduler. Evidence field-choice-native/choice-handoffs.json.

One early-shift farmer carried2 wheat on a27block storage leg. Its immediate
stored1/committed0 dispatch was internally consistent; small cargo alone is not
a batching defect. The source-level coverage boundary was incomplete, however:
only unclaimed warehouse grain and returning farmer pockets counted toward the
first consumer recipe. Grain already in a station INPUT or a loaded Materials
courier disappeared from that calculation. A consistent native owner cut has32
wheat in the main Northwatch oven input while heat is zero: collecting another
minimum recipe cannot unblock this heat wait.

OwnedCropDemand now projects those real domestic consumer-input and loaded
assigned-delivery quantities separately from public stock. Both current dispatch
(including the existing Temporal boundary) and asynchronous Drools cell advice
consume this projection. No unloaded order or future harvest is coverage; a late
courier publication cannot count the same placed lot again. Physical withdrawal,
claims and production readiness retain their existing authority. The staged
input remains unavailable to public withdrawals. Existing genuine emergency
pooling is retained rather than replaced by a fixed larger load threshold.

Focused checks cover the actual cultivation reducer continuing productive work
with staged consumer grain, genuine first-batch dispatch, loaded delivery and
placement with stale/duplicate publications, plus demand-rule priority. Native
compilation and packaged isolated-artifact verification pass. This increment
alone does not prove increased harvest throughput or regional sustainability;
those require the connected runtime observation after deployment.


## Explicit forecast exhaustion and bounded local attachment

Trade10-1 guide10-24 was confirmed idle at3732,67,2539 toward3354,64,4318
with UNKNOWN_GEOMETRY / geographic endpoint components disconnected. A completed
GeographicTravel.Unavailable became a cached UNKNOWN result without a native
query, producer future or subscription. The unchanged operation could never
wake itself. Source mapping shows Goal.along is supplied by TransportBody;
local economic body goals do not enter this coarse branch.

The coarse failure now carries startCandidates/fieldReachable/
refusedStartConnectors/goalCells. Reachable nearby coarse centres (within96)
allow one bounded existing local one-to-any search from the saved real contact.
It proves every path edge using the existing body-profile geometry and requests
missing local facts through the existing addressed wait. Its returned prefix
uses normal TimedKnownRoute movement under the same grant and semantic goal;
no supporting surface or distant full-world route is manufactured.

If attachment/coarse forecast is exhausted, FORECAST_EXHAUSTED is a distinct
completed outcome, not UNKNOWN_GEOMETRY or physical NO_PATH. The body publishes
it to its controller and Transport's existing receiver-reselection boundary
consumes it while retaining cargo. Diagnostics report FORECAST_UNAVAILABLE;
there is no fictitious geometry producer. A new local-detour regression checks
connected alternative attachment around a real barrier, legal edges and the
non-waiting/non-physical-refusal distinction. Coarse directed graph tests,
native compilation and isolated artifact checks pass. Exact live recovery of
the pinned guide and regional sustainability remain pending this increment.

The previous7aaa functional window1363565→1412236 at40TPS produced842bread,
consumed842, harvested2463wheat and used2526. Hunger196→198; this is not renewable
balance. The actual7-2fuel transaction completed before that crop fix: seller8
retains COMPLETE at1296082 for2acacia logs, buyer7 has matching FINANCE_SETTLE,
paidRaw50million, inactive trade, empty transport job and pack at home.
Neither that commodity cycle nor the local attachment check proves food trade.

## Receiving uses the same geographic preparation boundary

The ordinary300-second5998 probe did not recover pinned guide10-24:
startCandidates9/fieldReachable0/refusedStartConnectors0/goalCells7. This is
not a local attachment case and does not establish physical impossibility.
Transport did react to the explicit rejection: cargo-receiving entered a212-store
scan, but still queried kilometre-scale detailed contact routes. The remaining
caller, rather than rejection delivery, was the connected integration gap.

Transport now explicitly supplies geographic receiving to the existing cargo
selector. Shared contact groups partition local and far preparation: local
contacts retain native route proofs; far contacts use shared geography and name
only a proposed contact. The ordinary movement controller still proves actual
local contact before storage interaction. Other local cargo consumers keep their
existing backend. Exhausted forecasts discard a candidate rather than creating
an unknown-geometry wait. Diagnostics distinguish proposals, native route proof,
forecast waiting and original weak coarse components from later excluded arcs.

An external wait now publishes a cursor continuation even without native reads.
If a scan already acquired local route dependencies before encountering a far
wait, it publishes both. Either ready backend wakes the same execution; a local
completion racing the parking step is retained and consumed once. Shared far
futures are neither cancelled nor disguised as native paths. Clearing a choice
retires its wait. Focused tests cover an external-only parked continuation and a
ready local alternative winning while the far future remains unfinished,
including an early wake. Native adoption and the actual topology failure remain
runtime questions; these checks alone do not prove trade recovery or food balance.

## Native field continuation must observe its harvest source

The5998 runtime stopped during a human visit at07:44UTC: field prepare called
BlockLoot with a source failing its exact loaded-before contract. The crash
message alone does not discriminate unload from changed block; caller source
already checks loading on the same server turn, but omitted the exact crop
preimage check. No clean owner stop was emitted, so recovery uses the last joint
Minecraft/PostgreSQL/Temporal checkpoint rather than crash-time files alone.

Field prepare now checks native source authority before loot and declines a
nonmatching observed crop before invoking strict extraction. The ready continuation
lane now runs the same current-cell observation/presentation as the ordinary
owner turn, under its exclusive command lane, before preparing native work.
This closes the known accepted-age versus displayed-age prerequisite bypass.
Existing cultivation-surface native/virtual age and protected-operation tests,
native compilation and packaged checks pass. Exact crash-time block/worker is
not retained, so no claim is made that its age or foreign mutation was observed.

The connected mismatch case also needs progress: an actually removed/replaced
crop was excluded from ordinary observation by its unprepared job, so declining
loot alone would park WORK forever. CellObserved now rejects prepared effects
but atomically retires matching unprepared work to SELECT_CELL while retaining
its tool and stock references. The ordinary review releases any unused loan
before another cell can be admitted. No crop output, wear or labour credit is
issued by observation. Native observeCell uses the same protection boundary.
The regression exercises an actual ripe harvest job with its accepted Borrow,
serialized observation, withdrawal of work and normal stock release, and rejects
that observation when a physical execution is already prepared.

## Current-edge curved preparation replaces whole-route water screening

The ordinary ed269 guide10-24 probe completed with9startCandidates/0fieldReachable/
9baseConnectedStarts/0refusedStartConnectors/7goalCells. This proves masked coarse
connectivity exhaustion, not a missing original graph or a physical global
NO_PATH. Receiver reselection is now geographically connected in the native
trace; it was not sufficient to restore this guide's movement. Saved intermediate
chunks are incomplete, so the disk-only topology probe cannot prove a wet barrier.
The existing generator atlas at32-block detail covers24tiles and hints a land
connection (9/9goal cells reached by a non-water-biome grid), not exact collision.
Evidence geographic-receiving-native/ with recorded limits; no resources gifted.

Source mapping exposes the representation gap: a wet straight segment permanently
removed an entire128-block coarse transition, without trying a curve inside that
area. Whole selected-corridor screening also made current departure wait for far
future transitions. That predecessor and its now-orphaned classifier/test are
removed. Forecast preparation returns advisory coarse direction; movement prepares
its current passage and one lookahead, not all distant passages.

Passage preparation tries the swept straight path, then a bounded16-block lattice
with32-block halo and at most1024vertices. JGraphT A* proposes a local curve;
existing generator-column swept-footprint checks validate its actual segments.
Rejected edges are removed before reconsideration; graph/candidate/checking/height
cursors survive CPU yields. Shared futures retain an optional polyline, never a
fake native support. The existing continuous COLD trajectory consumes the whole
current curve; HOT/semantic contact still use the ordinary exact geometry handoff.
The undirected water footprint cache reorients points and recomputes directional
height costs for each caller's current endpoints. Generator surface observations
reuse wetness and firstAir together. Common leased CPU budgets cover cheap graph
metadata; expensive column calls still yield on the host grant.

Only bounded exhaustion excludes a graph arc. Endpoint connectors are identified
by their role in constructing the current route, not by both coordinates being
coarse centres (a connector need not be an existing graph edge). Pending lookahead
never gates a current ready passage; a known exhausted lookahead does force
reselection so a resident does not depart toward an already known dead end.
Focused tests cover a dry curve around a blocked straight ray with quantum1,
a complete barrier and bounded image exhaustion, reverse shared curves with
changed endpoint heights, existing directed fields and COLD/trajectory continuity.
These checks do not yet establish native recovery or regional renewal.

Verification receipts: curved-passage-delivery-check.log PASS46s includes actual
COLD/trajectory and detour cases; final native orientation/package PASS23s.
The additional whole-repository guardrails run is NOT green: verifyJavaStyle
stops on pre-existing ResourceStockColdRecoveryTest.java:69 (>250columns),
confirmed unchanged in HEAD; architecture/continuity checks preceding it pass.
This is a diagnostic candidate, not full release/product acceptance.

### Settled fieldwork must release its worker without a trip home (Dec 1)

Live `curved-trade-functional/blocked-resident-7-{13,10}.json` shows forestry
job53 and mining job50 in CLEARING, no pending stock/tool operation, both seeking
the same isolated pre-job contact (-552,68,5136). Forestry still has129 available
logs and the bakery64 wheat but no heat; this is not exhausted local timber.
`ForestryJob.goal` and `MiningJob.goal` made CLEARING/RELEASING a mandatory trip
to `returnTo`; their reviews required arrival there before activity release.
Use cultivation's existing completion semantics: these phases have no movement
goal, wait for retained COLD travel to checkpoint, then send the exact-generation
activity release. Physical-owner checkpoint still fences HOT motion. Tool return,
stock adoption and submitted effects retain their existing earlier reconciliation.
Focused forestry/mining lifecycle, abandoned-loan and new different-origin /
retained-journey regressions plus packaged JAR verification pass54s
(`work-completion-check.log`). No allocation/capacity/resource gift is introduced.

The preceding80TPS trade observation ended at its900s wall bound and restored20TPS.
Trade10-1 progressed9 coarse continuations but has not acquired/paid/closed. One
current-edge detour exhausted and was excluded; another is pending. This is not
regional stability, a native curved-passage success or ordinary-speed latency proof.

### Renewable window and personal provisioning prefixes (Dec 1)

68e07 work-completion-renewal:1539439->1587903/48464ticks at40TPS,
2929wheat harvested/3093used,1031bread produced/1045eaten,hungry256->217.
20TPS restored. This improves the previous functional window but still consumes
164stored wheat and misses regional~1320bread/two days. NOT stability/acceptance.
Forest7-13 took newjob83, travelled/worked/deposited/returnedtool/released normally.
A new funded trade7-3 orders54oakplanks from8; its internal resource valuation is
not its cash charge.149999958cash held, no final payment yet. Pinned10-1 continues
through coarse negatives/reselection; global detourready>0 does not identify a
particular guide's successful curved path.

Canonical resource+transport cut (provision-cut.sql/tsv/txt) finds trade7-3 waiting
PROVISIONING at its oven: original6bread source lot39067/account are gone, target
account absent, stock access empty. Native replacement required minimum=maximum6,
although bread is released and eaten in small batches. The unchanged immutable
requirement now allows personal pickup prefixes; remaining derives only from
settled exact destination custody. APPLIED keeps the same item through stock
Release, then the next review advances when the original amount is actually held.
The common supply planner refills that same personal pocket/account, validates
actor/item/claims and64item capacity, and may select1..remaining. Attached shared
loads retain their previous whole-load policy; no schema/save compatibility path
or resource gift is added. Native transfers already merge existing destinations.

The regression uses actual Borrow->COLD Transfer->APPLIED->Release receipts for
three2item prefixes, serializes owner events/snapshots, verifies no advance on a
borrow, duplicate-effect idempotency, original6target, sole pocket and wrong
actor/item rejection. Native partial provisioning is the next delivery check.
Shared-planner refill is explicit input policy, enabled by personal transport
provisioning. Other consumers retain their fresh-destination policy. Focused
transport lifecycle/recovery/three-prefix receipt tests and packaging pass68s;
final packaging incorporates the explicit refill policy.

Native f1 partial pickup is proved in provision-prefix-native/: the exact
transport7-3 loaded4 then2bread from east/west ovens (not3x2; an earlier2-item
record belongs to its ordinary meal). Requirements/grants/custody reconciled;
80TPS functional probe restored20TPS. It then cancelled/LOST before departure:
PMV3_TRANSPORT_RESOURCE_REFUSED CARGO_ADMIT103/source8: `pinned claim references
a foreign lot`. This does not prove that54items were destroyed, only that the
exact manifest no longer had matching source lots. No delivery/payment credited.
Current `refreshSelected` does reselect actual source account/lots on latestInput,
but CargoAdmit only ran after collecting provisions. Move that existing source/
destination reservation to the start of PROVISIONING, after funding/admissions
and before spending food. Failure still cancels at home and refunds normally.
The three-prefix lifecycle now asserts both merchandise reservations and zero
unclaimed goods before the first food Borrow. Existing vanished-food recovery
fixture starts with already admitted goods and preserves its unique once-only
replacement/custody contract. No new journal, claim kind or state field.

### Fractional soil must retain the native one-step jump (Dec 1)

Only unchanged job across the48k all-town cut: farmer6-14 TO_RETURN_TOOL since
60002, source(-518,70,3056), KNOWN_ISOLATED_SOURCE_COMPONENT. Saved native NBT
5x5 in isolated-field-source/native-saved-neighbours.json: source farmland at70,
all cardinal neighbours have full collision at71 (stone, leaves, grass). The
actual required rise is1.0625, not1. Native compile dependency Minecraft1.21.1
`WalkNodeEvaluator.getMobJumpHeight` uses max(1.125,mob.maxUpStep); our collision
gates used exactly the profile's integer1. Update the common profile's derived
maximumAscent and all four fractional contact/height/prefilter comparisons.
Integer semantic grade, drop policy, full swept clearance and canonical fields
remain unchanged. Explicit0ascent remains0; a1.5rise still fails. The same fixture
tests edge traversal and placement projection, with existing ceiling/thin-wall/
layered/profile cases; package verification passes127s. Native6-14 release is
next, not yet claimed. ModLens adapter was bound to a removed old keyFile; used
the exact local NeoForm sourcesAndCompiledWithNeoForge dependency JAR instead,
not a guessed source/API or game launch. Fix that stale tool binding separately
when needed; do not print capability keys.

### Local probes must share admitted-column limits (Dec 1)

14bd47772 native cut: resident6-14 moved from the isolated farmland, body8->12,
oldfieldjobNONEat1630351; laterbody22/WORKat1638342. No resource/assignment/HOT
intervention. Sameworld/processddb374b3/Java1126221 SHA16ca8f verified by
recessed-field-step-deploy receipts; recessed-field-step-native retains cuts.

Independent source review found the same raw64 bug remained in both local
shortcut prefilters. This falls through to regional completeness, despite a
column containing mostly buried supports. Share PedestrianColumnScan between
region construction and local neighbour preparation: raw4096 bound, one support
per cooperative step, missing-clearance recording before filtering, admitted
clear64 bound. Probe cutoff remains an inconclusive shortcut, not NO_PATH.
Deep144-support fixture now finds the short route and proves an isolated raised
goal with zero regional builds. Existing unknown-clearance, directed/reverse,
real65storey bound, shape/profile tests pass (local-column-scan-check.log,89s).

The actual short4114/67/2294->4115/74/2320 search was1.48mwork/282regions;
that input has not been independently shown to contain the raw-column defect,
so no native attribution/performance improvement is claimed yet. Adviser found
no new source-supported unfair-admission bug. Other goalfield/boundary paths use
admitted region nodes already.

Pinned trade10-1 (12oakplanks,11->10) stillTO_DESTINATION/paid0 after420seconds
at80TPS, bounded observation1631829->1664334, physicalpose3520/69/3611, virtual
3520.5/71/3648.5, WAITING_GEOGRAPHIC_CONTINUATION. Clock restored20. New negative
arc3520.5/71/3648.5->3520.5/69/3776.5 was discovered during this window; no delivery
claim. Trace083f7c3e has68067events/start/end/no internal sequence loss; state
snapshots truncated, completeCapturefalse. recessed-step-trade-native retains
full bounded evidence. Add read-specific IMAGE/GOAL_FIELD/PASSAGE diagnostics,
shared passage cursor slices/checked-columns/stage/age and actual endpoints to
continuation inspection; no route policy or canonical schema change. This is
needed to locate the retained future rather than infer a new queue defect from
WAITING alone.

### One exact generator pass for floor and surface-water classification

local-column-native/travel.log pins10-24's retained passage3648.5/68/3776.5 ->
3520.5/68/3904.5:590slices/889checkedColumns/146seconds, real progress, not a lost
future. Profiling30seconds passage-cost.jfr:817owner samples,147contain
GeographicTravel.surface,82firstAir/63firstWorldSurface. Those are two native
getBaseHeight scans. Raw sample shares are attribution, not elapsed-time speedup.
The80TPSboundended/20restored;JFRdurationcompleted/no recordingsleft.

Exact NeoForm1.21.1 source iterateNoiseColumn descends actual generated states,
uses defaultBlock, returns first accepted y+1. WORLD_SURFACE_WG is non-air;
OCEAN_FLOOR_WG motion-blocking. Invoke that same decoded generator iterator once,
remembering any world-surface state strictly before the first floor. Floor
height and wet test remain exact; no density approximation/new topography or
chunk loading. No-floor retains native minimum-height fallback; all-air stays
dry/fluid-only stays wet. Existing cancellation and sampler ownership retained.
Use the project's Mixin Invoker bridge on the decoded instance, avoiding a
replacement subclass that might lose mod overrides.

Read-only `terrain columns x z` uses the existing bounded terrain job/status/
cancel/report lifecycle:4warmup+16unique positions, alternating baseline/combined
order, actual height/wet parity and per-sample CPU/wall cost. Native comparison
is the unresolved engine/mixin boundary, not an assumed optimization benefit.
Package check combined-column-package.log passes23s; native result next.

Native combined-column comparison completed in the actual frontier dimension
(seed140):16 measured positions,4wet/12dry, plus4warmups, all floor/wet results
identical. Alternating-order CPU totals187602212vs96298453ns (1.948x for column
queries only). `combined-column-native/comparison.json`; default RCON overworld
is flat and the initial cast failure there was an invalid probe setup.

### Retain an unaffected geographic goal producer

The ordinary renewal prefix observed747goalfieldbuilds/715evictions against33
monotonically rejected arcs. Full excluded-set keys caused an in-progress read
to replace its producer even when discoveries elsewhere did not touch its path.
Keep the exact shared-cache key, but retain each caller's producer by its goal
cells/advisory mask (two entries, same lifetime). On completion, check all arcs
of the selected coarse path against current exclusions before issuing either a
forecast or current prefix. A hit forces a fresh producer/key; unrelated edge
removal cannot improve a surviving old shortest path. Endpoint connectors still
have their own negative evidence. This adds no distant physical refinement.

Focused regression checks a pending producer surviving an unrelated removal,
a downstream removal requiring actual replacement (not a memo hit on the old
future), a valid detour and terminal disconnection. Retained producer and existing
orientation tests pass33s, retained-field-check.log. Native cost reduction from
this change is not yet measured. The five-minute Redwillow capture is complete:
19546events, start/end, no internal loss; the west oven received fuel, completed
its old batch and began seven more bread. A transient empty worker snapshot was
not a persistent admission failure. Ordinary regional renewal remains in flight.

### Ordinary renewable window and the next commercial boundary

Current-world207232ce0 ordinary20TPS window1698294->1746750 (48456ticks):
3105wheat harvested,3222observed production input,1074bread produced/1028eaten.
Household maintenance667bread/day; hungry199->149. Grain1532->1394; bread1->54.
Not sustained balance. Seven generic observer_overrun gaps mix snapshot/event
loss; grain reconciles with a21unit discrepancy, so do not claim exact flow
completeness. combined-column-renewal/result.json retains all12 graphs/cuts.
New paid trade5-5: one iron_arrowhead6->5,71645724raw, tick1734601;
buyer FINANCE_SETTLE and RETURNING confirmed. This is not a food trade claim.

Complete Southgate trace2486bdeb:4411events, no internal loss;23FOOD_STOCK,
18minimumNO_TRANSPORT,18PACK_REQUIRED,74DEFERREDvaluations,2unfundedfreight.
Viable pack fuel trip requires12bread/123088ticks while home has0food,416wheat,
8planks,100mfreecash. The current provisionTarget is extra demand only, selected
as minimum ration among current quotations; it is not a funded economic trip
commitment. Deferred offers are excluded by sourcingOffers' READY filter.
No protected accumulation for a selected trip exists before actual admission.

Next map: one real economically selected/funded deferred trip -> explicit
consumer provision commitment -> actual food assignment across STOCK and OUTPUT
-> unchanged complete trip admission -> one-time handoff to ordinary loading.
Keep crew free during quotation; release on economic withdrawal. Existing
production-only Step/warehouse allowance must not be repurposed as a fictitious
trip. Existing ledger claims may support actual-food protection, but their
handoff/selection lifecycle still requires analysis. No implementation or proof
of household interception of produced bread is claimed yet.

The first retention increment protected existing readers but new queries still
used the global exclusion-set cache key. Native c1c03bce0 at40TPS observed277
builds/245evictions with11exclusions. Key the shared32entry store by goal domain
(goals/mask), retaining the exact excluded snapshot inside the producer. A new
reader can inherit that producer and must validate its whole selected coarse
path. Force-refresh replaces a completed predecessor; a pending predecessor is
awaited rather than starting unbounded concurrent versions of the same domain.
Existing callers keep their actual future after cache replacement. Shared-cache
pending/replacement/detour/disconnection checks and package pass42s,
shared-field-cache-check.log. Native effect of this second increment is pending.

Bounded c1c03bce0 functional observation at40TPS: trade10-1/resident10-24 progressed
13continuations to projected3520.5/71.77/3615.49 at1777425; pending next passage
441columns/429slices, actor still moving. No paid completion;20TPS restored.
retained-field-trade-native retains exact inputs/results. This cannot be used
as ordinary-time capacity or a matched performance comparison.
## Shared forecast execution priority (Dec 1)

The7da native observation exposed stopped active journeys: guides1-30 and7-30
waited on128m continuations for244489ms/342slices/351columnchecks and225035ms/
280slices/292checks. Evidence consumer-contact-native/far-guide-resident-*.json.
Age includes service waiting; these cuts do not measure its CPU/monitor split.

Trade studies now request BACKGROUND preparation; active body reads use ORDINARY
or their explicit gameplay urgency. Shared goal/passage futures inherit a more
urgent reader through the existing Pekko control actor. Reclassification partitions
queued batches before leasing CPU; a running lease finishes under its original
budget. Cursor, future, scheduling owner and admission remain unchanged. Cancellation
releases the original admission class. Background service keeps its existing share.

Passage sampling uses one independently decoded generator sampler per existing
preparation worker. The shared bounded column cache locks only lookup/publication;
noise evaluation runs outside that lock. Concurrent pure misses may compute twice,
so diagnostics separately count computation attempts and cache publications.
Passage diagnostics now expose CPU/wall time and maximum service gap between slices.
No extra pool, Minecraft chunk generation or physical mutation authority is added.

Focused runtime tests cover promotion of one member of a queued batch, serial
execution, continued background progress and cancellation returning the original
combat-planning admission slot. Existing runtime/calculation/geographic tests and
packaging passed. Native movement and regional renewal after this increment remain
to be measured on the preserved prepared world.

The compatible c0352ae36 ordinary20TPS observation confirms both formerly stopped
guides advancing through new geographic legs; no chunks were loaded for them.
Individual retained passage diagnostics show about2–5seconds CPU and maximum
between-slice gaps of137–418ms. Their READY/EXHAUSTED age previously kept growing
after completion, so it cannot be used as completed preparation latency. The
clock now freezes at the terminal result. Active reads also promote the shared
initial image producer; otherwise a restart made active routes await an image
that retained its speculative BACKGROUND class. No new admission is created.
Compilation and packaged-JAR verification pass. Regional food and paid-trade
acceptance remain open; movement alone is insufficient.

### Repeated collision-halo construction

A20second ordinary native CPU profile(c0352ae36,process99f0ac01) sampled1729
owner-worker stacks.373 containedKnownPedestrianGroundVersions.facts and196
containedRetainedNavigationGeometry.project. Both preparation workers were busy;
the coordinator was mostly waiting. This identifies significant geometry-image
work, not a cache-hit or far-generator-only bottleneck. Raw evidence is
active-geography-native/preparation-cpu.jfr and native-worker-threads.txt.

Ground revision publication formerly rebuilt one22x22 block map per changed
region from nine neighbouring parts. RegionalBlockMap now supplies exact
footprint tokens: a fully covered immutable part is reused directly, clipped
boundary tokens are memoized within that part with a16entry bound. Publication
combines nine small tokens instead of recopying all block values. Existing
region-change/halo selection remains unchanged; unknown Optional.empty facts
remain distinct from absent facts. No world, route or mutation authority moves
into this memo. The existing weak exact interner still provides version equality.

23focused fact-version/geometry-scope/regional-projection checks pass, including
negative-coordinate clipping, boundary changes, unknown removal, old snapshots
and repeated proof publication without rereading block-value graphs. Native
throughput and regional balance after this change remain to be measured.

Native provisioning uses a bounded pool of up to four existing Pekko owner
workers, selected as half the reported CPUs (minimum one). The earlier hard-coded
two-worker default saturated both workers across12towns while active geographic
continuations waited hundreds of seconds for a few seconds of their own CPU.
This changes pool capacity, not ownership, queues, service weights or writer
parallelism; the same runtime already supports1–4workers. Additional sampler and
geometry working images remain per existing worker and require memory monitoring.
It is not evidence that geometry costs or food balance are solved.

### Temporal bridge starvation during renewal observation

The following ordinary-day observation (288583–313211) harvested1958wheat but
produced only106bread. A fixed Mossbrook cohort matured, was harvested and
resown; this is recurrence of field work, not regional food sufficiency.
Temporal stage adoption stopped around294351 although later physical SUPPLY
and BAKE observations were still logged. The bridge process remained alive,
but even its loopback/health timed out.

The worker's thread dump pins the cause to transport: all16virtual-thread
carriers were blocked inFoodWorker.read -> JDK HTTP FixedLengthInputStream ->
SocketChannelImpl.read. Around13914additional virtual tasks had no executing
stack. An incomplete upload had no read deadline and exhausted the shared
virtual-thread scheduler; it was not waiting for economic resources or a route.
Raw dumps and ordinary food flows are retained inordinary-mature-cohort.

The bridge now uses at most32platform HTTP handlers, no pending handler queue,
64connections,2second request-body and5second response deadlines. Temporal
normal/query RPC deadlines are5seconds; workflow state/identity and stage rules
are unchanged. The supported JDK21/22 implementation converts maxReqTime and
maxRspTime from seconds (despite the JDK22 module documentation saying
milliseconds). The regression opens32incomplete actual TCP uploads, leaves them
open, and requires server expiry followed by health and a successful complete
request on the same bridge. Existing workflow/replay tests also pass.
Native recovery and renewed output after this transport change remain open.
