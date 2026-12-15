# Independent execution owners with Pekko Typed

Accepted direction, 2026-11-10. This document defines the production migration;
`frontier-v3-pekko-evaluation-results.md` is the narrower experimental receipt.
The migration is not complete merely because its dispatcher runs Pekko.

## Authority and partition

One local ActorSystem belongs to one admitted runtime epoch. Settlements and the
hive have explicit nominal execution-owner identities. Process producers declare
that identity from their existing typed relationships; the host never classifies
an ID prefix, guesses from position or scans candidate owners. Shared operation
owners retain the exact participants of the existing custody/contract protocol.
A process registry must reject missing or duplicate execution declarations.

An owner actor owns its volatile inbox, due-work working set, calculated results
and progress through a bounded batch. Canonical state remains immutable and the
existing WAL-backed publication boundary remains its only writer during the
migration. These working sets are not a second economic ledger. Settlement-local
canonical partitioning may be introduced only with an explicit versioned
recovery protocol; an in-memory actor field is not durable domain ownership.

Resident IDs, bodies, jobs, individual equipment, food claims and cargo remain
exact. Actors do not replace residents with aggregate representative units.
Native effects still execute on the Minecraft server thread after their existing
permissions and required durability acknowledgment.

## Messages and bounded turns

The owner consumes declared facts, due actions and exact calculation completions.
Only already-declared coalescible reconsideration hints may merge. Commands,
observations, stock transfers and physical receipts cannot silently disappear.
Admission bounds total accepted work and owner backlog before sending into a
mailbox; a full mailbox alone is not a producer acknowledgment protocol.

An owner processes a bounded number/weight of ready actions and yields through a
continuation message. Dispatcher throughput is a separate fairness setting.
Elapsed wall time is telemetry, not an economic rule or canonical clock. Batch
size and host concurrency cannot change a legal decision or its retained IDs.
Competing assignments within a batch see the preceding accepted local decisions;
parallel proposals never reserve the same chair or item independently.

A waiting route, physical receipt, persistence operation or deadline retains an
explicit continuation. It does not hold a worker thread. Heavy CPU and blocking
I/O use bounded facilities; futures do not make blocking work safe on the actor
CPU dispatcher. Runtime shutdown closes admission and resolves accepted work
before terminating workers; an epoch change invalidates all old completions.

## Preparation and acceptance

The current global exact-predecessor pending calculation is a migration target.
Independent owner calculations must not freeze unrelated ready actions. Existing
`ScheduledAdvisory` supplies a useful conditional-preparation boundary, but its
current opt-in scope does not complete the migration.

A result carries its exact action generation, execution owner, runtime epoch,
logical evaluation time and complete read dependencies, including absence and
external geometry evidence. The owner validates those dependencies before
publication. A different whole-world revision alone must not reject unrelated
local work; an actual changed dependency must reject or explicitly revalidate it.
A cached value is never current reservation, consent, custody or arrival.

Canonical time cannot move backward. A result calculated for an older time must
have an explicit owning-domain revalidation/rebase or be recalculated. The host
must not edit event timestamps or infer time independence from payload shape.
A slow calculation cannot impose a global preparation barrier. Cross-owner
causal operations retain their exact predecessor/acknowledgment dependencies.
Fair deterministic admission is distinct from worker completion order.

The existing journal may serialize durable appends without serializing expensive
preparation. Preparation never performs native writes. Publication does not wait
for an unfinished unrelated preparation at the head of a global queue. Durable
acknowledgment precedes any physical effect that requires it.

## Wakeups and restart

An impossible decision parks on exact owning input changes or a real deadline;
it does not manufacture next-tick retries. The observed resident service-turnover
counterexample remains a required production correction. Navigation UNKNOWN
remains unknown and is not cached as a permanent refusal.

Mailbox contents, worker results and wake indexes are disposable. Restart derives
pending work from durable schedules, operations and existing receipts, rebuilding
only read dependencies. It must not replay an uncertain native effect or infer
that a missing acknowledgment permits a second transfer. Existing transaction,
shipment and receipt identities prevent duplicate payment and stock ownership.
Supervision may restart execution machinery; it cannot invent canonical recovery.

Serial mailbox handling does not make a pending native effect atomic with the
next message. Native healing can retain the same actor's current MEAL actuation
while a later food decision requests composed seat exit. The HOT integration
exposed that exact interleaving: food preparation lacked the shared interaction
admission and its seat transition was rejected. Both TAKE and CONSUME now use
the same food-owner admission as the reducer before preparing a new effect.
An existing effect keeps its original completion/reconciliation path. Equality
of activity-owner IDs grants no second concurrent effect; the registered current
fence is authoritative, including a clinical operation under a meal execution.

## Integration sequence and acceptance

1. Package Pekko with the mod, prove ModLauncher startup/classloading, bounded
   owner admission, failure/continuation and epoch shutdown. Wire a real existing
   production preparation consumer; do not leave an unused executor.
2. Add closed producer execution declarations and independent conditional owner
   preparations, with complete read/time validation and bounded batches. Remove
   the global preparation dependency for migrated work.
3. Complete resident/service/work wakeups and migrate the active settlement/hive
   paths. Retain ordinary economic choice, current custody and native effects.
4. Prove actual meal/work and inter-settlement shipment terminal/recovery paths,
   combat response under concurrent work, then deploy the verified frozen build
   to the current world and verify a fresh startup and runtime evidence.

Each delivered increment names remaining migration work. Focused checks cover
foreign/stale owner and epoch, changed/absent inputs, bounded admission, worker
failure, no duplicate reservation/payment and shutdown/recovery. Native claims
use checked-in declarative scenarios. Retained profiles identify repeated
resident/workforce preparation as a larger CPU consumer than navigation; compare
that work and ready age, canonical debt, combat latency, CPU/GC and memory.
The offline two-town timings establish neither HOT capacity nor whole-simulation
speed. Do not claim full migration or a performance gain from a packaged JAR.

## Implemented migration boundary

The first native integration runs existing settlement economic preparations on
explicitly addressed Pekko actors. `ScheduledDispatchTurn` now groups the work
admitted during one kernel pass by its declared owner. Closing the pass sends
one bounded actor message per owner; critical exact continuations and auxiliary
work retain their separate technical lanes. Each owner batch shares one lexical
`ImmutablePlanningScope`, including existing exact branch publications, and
executes its accepted calculations sequentially. Current admission allows at
most two ordinary preparations per owner, plus one explicitly responsive
preparation sharing the existing critical reserve. Both services use the same
actor and serial handler. The total accepted host bound remains workers+4:
common work <= workers+2, critical/responsive work <=2. Advice alone does not
consume the auxiliary slot in the common bound.

Worker results still have no canonical authority. Each economic completion faces
its existing current-input/time revalidation and fresh exact continuation. A
kernel integration check proves two preparations become one owner batch and the
second published decision sees the first committed result. Separate checks cover
A->B->A immutable branch reuse, failure/continuation, staged cancellation and
closed/stale dispatch turns. This is batching of conditional preparation, not
aggregation of facts, physical effects or WAL transactions.

The global exact calculation and unmigrated resident/work/hive preparations are
still migration targets. These delivered host and batching increments do not
establish the full independent owner architecture. No whole-simulation
performance gain follows from the executor checks.

The resident turnover investigation additionally found a lost walking frontier:
`KnownLocalAccess.opportunity` retained its first 4096-edge prefix as though no
further exploration remained. In the captured native state the first legal
parking contacts appeared after 6384 and 9429 edge checks. The runtime search now
retains its queue and exact edge cursor and advances another bounded slice on
reconsideration. Current destination and permission predicates are rechecked;
neither exhaustion nor unknown geometry becomes a NO_PATH fact. Retention stays
bounded to 64 queries and at most 4096 discovered surfaces per query. Saturation
remains explicitly incomplete and preserves discovered candidates. The same
captured owner plan now emits movement for both residents after two/three calls.

This correction is not an owner-continuation migration: the shared disposable
cache can still evict a prefix. Required calculation progress must belong to its
exact unfinished owner turn and use addressed continuation/wakeup, independently
of shared cache residency. Complete wakeups, native acceptance and load evidence
remain required; the captured-state correction alone does not discharge them.


## Positive meal selection publication

The activity producer now addresses stationary hungry residents without a retained
meal, seat or suspended execution to their declared settlement. Pantry/portion,
dining place and clearance selection run as independent advice. The resulting
`ResidentMealOpportunity.Source` is time-free and grants no reservation. At owner
publication, the food owner checks the selected account/lots, current hunger and
activity priority, custody, carrying slot, seat availability and the retained
clearance path under current permissions. Unrelated resident need changes do not
invalidate this positive choice; a competing claim or seat does.

Fresh admission constructs meal/claim/execution identity and all successor clocks
from current logical time. `ScheduledPreparation.Ready` declares that only short
publication remains. Registry emission checks, route dependency acquisition and
runtime lexical contexts preserve this capability; the host completes it without
submitting a second exact worker job. A busy exact worker therefore cannot delay
this already checked completion. Closing the runtime still invalidates its poll.
An already retained legacy exact predecessor can still delay entry into this
revalidation; this increment does not remove that global migration target. It
does not permit cached event lists to be retimestamped or published against
an unchecked predecessor. Authoritative reducers and WAL admission remain intact.

Negative/routing waits and interrupted/resumed/previously seated activity paths
still use their current exact continuation. This is an active positive vertical,
not the complete resident/work/hive migration or a population capacity claim.


## Resumable service-turnover CPU work

`ScheduledAdvisory.advance` distinguishes an unfinished CPU turn from its final
conditional result. Pekko sends an owner self-message after one bounded batch;
accepted work retains its original admission slot until its future completes or
a running slice returns after cancellation. There is no blocked waiting thread.
A standard `CompletableFuture` carries the result; existing one-shot technical
lanes keep `FutureTask`. Failure resolves the future instead of stopping an owner
with unacknowledged work. Closing the epoch fences every subsequent publication.

The route, registration and runtime decorators preserve slices. Completed route
read phases remain in the exact unfinished calculation; an unresolved external
route wait must return a completion to the owner, never spin as CPU continuation.
Telemetry separates admitted calculations, executed owner batches and CPU slices.
`maxNanos` retains accumulated computation cost across slices, excluding mailbox
waiting, rather than reporting a small slice as an entire expensive calculation.

The concrete consumer is resource-free service turnover. One actor-private
`PedestrianOpportunitySearch` advances at most 512 candidate/edge checks per slice, retaining at
most the existing 4096 discovered surfaces. Shared optional 4096-edge shortcuts
are unchanged. Evicting their LRU cannot erase the private cursor. FOUND carries
a walking receipt; exhausted, capacity-limited and unknown/blocked outcomes grant
no global NO_PATH conclusion. Completion releases frontier/predicate scratch and
retains only its compact selected path. Current goal occupancy, actor authority,
food absence, service identity and geometry/permissions are checked again before
the movement and its clocks are freshly constructed. Unknown current origin is
ordinary obsolete evidence; the canonical reducer still rejects invalid effects.

The query retains its snapshot predicates and a reviewed-candidate cursor, so
unchanged rejected parent chains consume the budget once. Capacity saturation
still drains already discovered queued candidates before reporting CAPACITY.
The shared dynamic opportunity API continues to recheck current predicates.

Outgoing service permission constrains walking edges before shortest-parent
selection: an incumbent may traverse its footprint and leave, but an outside
contact cannot enter it again. Overlapping footprints require every applicable
permission. This constraint survives actor profiles, departure refinement and
task exclusions. Regional demand and graph scopes include the complete outgoing
policy, so rebuilt immutable views can receive their results without sharing
another policy's route. Uniform-plane shortcuts remain disabled for these edges.
Both destination discovery and `ServiceExitMovementProvider` use the same
current restriction. Physical route facts and fresh permission checks remain
required; a selected worker result cannot authorize movement by itself.

Validating a selected exit uses current service declarations intersecting that
path plus the actor envelope halo. This scoped geometry cannot escape into a new
search. Full destination search retains its existing complete constraints. New
or changed declarations still enter the current spatial index; an unrelated
remote service cannot make this path depend on every other point's demands.

This delivers the bounded CPU continuation and its real turnover consumer.
General negative holds/deadlines, other resident/work/hive preparations and the
legacy global exact predecessor remain open. Captured-state and focused tests
are not a native HOT/capacity or complete migration claim.

## Absence proofs and computation evidence

A market-owned negative choice can survive a terrain update only when its
complete addressed offer image proves no seller consent for any current purchase
limit. Its current buyer terms, prices, accepted plan, hard economic inputs,
retention capacities, offers and review deadline are still checked. A refusal
with live offers may depend on a failed route and keeps its geometry fence;
pending navigation also keeps that fence. The economic forecast's broader
geometry dependency remains unchanged until its actual reads are accounted for.

Optional JFR preparation tasks install and restore their causal context on the
actual computing thread, including every resumed owner slice. Child route tasks
therefore name the preparation that requested them. Advice points carry the
producer-declared execution address, and YIELDED records the end CPU counter of
that slice. Mailbox waiting and a different dispatcher's CPU counter cannot be
counted as computation. These observations have no scheduling, reservation or
recovery authority; disabled recordings retain no trace history.

## Conditional cultivation choices

The cultivation producer declares its settlement address and prepares one crop
per owner turn, preserving economic priority and the one shared development
budget. The choices retain local field/lifecycle/cycle and pending-mutation
inputs, workforce, stores, schedule and land-survey evidence. Current admission
checks these facts, the accepted economic plan and its actual review deadline,
the prior cultivation review and current declaration capacity. It applies each
choice to the current state, with fresh review and successor times. A private
draft of the global field/land registers is never published over another town.

Land surveys can retain complete provider versions for their whole possible
read envelope. This bounds evidence without increasing the point-read ceiling;
an unversioned provider still needs its complete bounded point witness. A fresh
survey binds current samples and rights to the exact publication predecessor;
the old strict survey admission remains unchanged. Missing origins or other
surveys without complete conditional evidence keep the existing exact path.
The per-crop flood itself still has its existing bounded synchronous work;
it is not a 512-edge continuation or a population capacity proof.

The existing raw-soil-prefix selection policy is retained: the cultivation WAL
currently stores a deterministic review command, so changing that policy under
the same persisted rules could reinterpret earlier accepted reviews. A discovered
case where unavailable soil hides farther permitted land is deferred to an
explicitly versioned policy/decision event. The conditional survey still rejects
changed area availability before refreshing its exact admission.

The existing cultivation WAL command still replays against its authoritative
predecessor. The current-publication memo is disposable: decoding the predecessor
and replaying without it must produce the same field and use-right state. Shared
site-capacity exhaustion defers a new declaration; it neither clears effects nor
quarantines the settlement. Revalidation refusal labels and CPU/publication JFR
spans are explanatory only. Resident/work/hive paths not yet converted and the
global legacy exact predecessor remain migration work.

Capacity waits retain a read-only technical predicate over the declared owner
address, without its captured world. Global free capacity cannot wake a full
settlement's queue. A bounded rotating inspection can select another available
owner, including a HIVE with the same subject text; a withdrawn future horizon
cannot reserve a current slot. Queue replacement/removal discards the predicate,
and recovery reconstructs ordinary due actions without any technical tickets.
The available-slot check remains a hint: admission rechecks capacity atomically,
so losing a slot after reservation parks the original action again.

Hauling's stock/fuel/receiver request calculation is reused for workers only on
the identical immutable snapshot, home and tick, through the existing bounded
weak snapshot view. A new dispatch or stock/custody/geometry state, or advancing
time, requires a fresh query. It retains no route/claim permission and does not
by itself migrate hauling's remaining exact preparation.

The same bounded weak snapshot view shares the completed protected-land image
between prospect alternatives on an identical world snapshot. Changed worlds
still use the existing field/access/road/organ input proof. This avoids repeating
worldwide key construction during a single mineral assessment; it grants no
development or stock authority and does not bound cold route initialization.

Native extraction now has an independent preparation consumer for surveyed site
opening. The producer preserves demand and supply-priority ordering and inspects
one source/direction/distance alternative per CPU continuation. A completed
positive or negative choice carries its bootstrap, declared settlement, logical
clock, fresh demand/priority request, deposits, land/custody declarations,
regional development facts, collision definitions and any actually read route
geometry. Revalidation rejects a changed dependency, expired demand or foreign
owner; an unrelated resident body change does not reject the choice. Source
admission retains the existing exact event and reducer. The current review checks
the choice again after its own development projection, so an earlier local
extension cannot authorize another opening from obsolete inputs.

An unresolved route returns to the existing addressed route owner; it never
becomes a completed negative site choice. The real cooperative-planner edge
check retains the original due generation, acquires route demand only on the
exact owner, and emits neither a new source nor a work assignment while waiting.
This increment does not migrate the review's existing development and workforce
tail. That tail still uses exact preparation, and global land/custody/route input
proofs can conservatively reject changes. One alternative per continuation is
not a wall-time guarantee: cold geometry initialization also costs CPU. An
offline DIRECT-planner search and an actual cooperative read-view wait have
different execution costs; neither establishes native HOT capacity.


## Safety decisions from dated physical observations

A HOT resident's canonical location is its last semantic checkpoint. It can be
far from the live body and cannot establish that a nearby assailant is already
outside the safety radius. Safety chooses its origin from its own dated victim
support while physical custody remains; COLD continues from the actual canonical
checkpoint. This is planning evidence, never an authoritative body write or
arrival grant. The same observation supplies the stationary safety target while
an escape destination is being prepared.

`frontier.evasion.perceived.v2` carries the observer's exact body epoch, episode,
expected predecessor and both observed supports. Existing bounded native
perception produces it; duplicate/stale predecessors cannot rewrite later
observations. The episode's existing incident support stores the latest dated
victim fact, preserving the snapshot layout. Legacy threat-only perception keeps
its codec, command/replay owner and original meaning. It cannot create a newer
victim position. Unknown geometry, resource/scene handoff and the shared HOT/COLD
movement owners retain their existing authority and interruption checks.

The reachable counterexample is a physically held resident with a last canonical
checkpoint 41 blocks from an assailant but an observed body one block away.
The old review admitted SAFETY and waited as already safe; the corrected review
selects an escape without moving the canonical body. This regression is a model
proof, not proof of the exact historical cause of every recorded stationary
resident. The checked-in civilian scenario is a diagnostic ordinary-player
hit/episode-retirement sequence; its correlated trace distinguishes selected
movement from completed old native navigation.

## Resumable cultivation land discovery

Both cultivation advice and the economic review now retain an owner-private land
survey across CPU slices. The suitability precheck, optional complete soil grid,
seed admission, multi-level neighbour enumeration and reachable-area flood share
a 512-operation quantum. Search limits, traversal order, regional/point witnesses
and fresh land admission retain their meaning. A partial search publishes neither
selected land nor a negative proof. Another completed query may populate the
bounded shared memo; that cannot replace or restart an unfinished private cursor.
The synchronous policy/replay path drains the same land survey. The existing
`ReachableSurfaceArea.select` used by genesis storage remains instruction-identical;
only the runtime land owner uses its new `Search` continuation.

This bounds the deep discovery loop, not every preparation phase. An offline
survey of captured revision 8711647/tick 1079293 still selects the same 736
supports in 165 slices. Cold initialization alone took about 373 ms CPU; a
separate component probe attributed about 179 ms to development-ground facts and
245 ms to settlement geometry, with a warmed initializer about 3 ms. Deep-search
slices in those diagnostic runs reached about 25–34 ms CPU. These are read-only
captured-state observations, not HOT/TPS or population capacity acceptance.
Ground/geometry construction, forecast computation, global exact preparation and
the remaining resident/work/hive paths still require migration and verification.

## Extraction review with no work

A completed native-source absence proof does not imply absence of demand at an
existing face. After validating the opening proof against current inputs, the
extraction owner separately checks current existing-site demand. Only when both
are absent does `Ready` publish the freshly dated review successor directly,
without worker discovery or the global exact preparation hop. Accepted jobs keep
their independent receipt/progress continuations. Positive demand and unresolved
route calculations keep their ordinary owning path. The configured review
interval remains the business deadline; an old absence never suppresses newly
accepted economic demand or renewed demand after stock consumption.

## Safety destination preparation

The existing safety producer now addresses disposable destination preparation to
the security incident's declared settlement. That retained relationship survives
a resident's migration; the host does not infer it from the resident's current
home. A private cursor enumerates the same bounded interaction diamond, levels
and ranking as synchronous safety policy, yielding after512 column/level/query
operations. It retains a positive path choice, never an old body checkpoint or
execution generation.

Before publication, the safety owner recomputes its current family checkpoint
prefix. Physical scenes, unfinished resource operations and interruption limits
still prevent release. A blocked or terminal prefix publishes its fresh current
wait/end events through Ready. A positive destination independently checks the
current episode/origin, current threat separation, destination/service exclusion
and complete selected-path geometry before constructing movement at current
logical time. Guard proximity contributes a dated preference, not arrival or
custody evidence. Current rejections expose bounded SAFETY_* reasons.

Unresolved route calculations return a completion to their owning continuation;
workers never acquire live route jobs or spin as empty CPU slices while waiting.
No selected target retains the existing exact path rather than claiming absence
or disconnection. Initial geometry construction, complete negative proofs,
unmigrated work/hive preparations and the global exact predecessor remain open.
This migration does not by itself establish the cause or repair of the historical
production/PREPARED native incident, HOT capacity or whole-simulation latency.


### Responsive admission

Safety explicitly selects the technical RESPONSIVE service. This is volatile
scheduler metadata, not a new semantic owner, activity or execution authority.
All route/registry/runtime wrappers preserve it. The host shares the pre-existing
two critical slots with responsive advice, admits at most one such calculation
per declared owner, and releases its token only after an executing slice has
returned, even if the future was cancelled earlier. Mixed owner batches process
responsive members first; already-running handlers are not preempted. No new
actor dispatcher, thread pool, mailbox bound or accepted-work bound is added.

The kernel retains its eight-calculation maximum and reserves one place inside
it for responsive work. Readiness tickets are separate by service, so an ordinary
ticket cannot fence urgent admission. Derived per-service capacity indexes avoid
scanning a thousand blocked ordinary callers to locate a safety wait. Polling
still respects the supplied check allowance and rotates failed owners; with one
check available, blocked responsive and ordinary classes alternate. Cancellation,
replacement and readiness publication remove the exact-generation index entry.
Both indexes and reservations are reconstructible, never persisted authority.

Saturation/cancellation tests challenge the host and kernel boundaries; they do
not establish a latency SLA. Cold unsliced geometry initialization, unfinished
legacy exact preparation and the production-specific native incident remain open.


### Service geometry monitor boundary

A 90s native capture on50ed recorded five application monitor waits, including
48.775ms accumulated at StorageServiceBoundaries.geometry. Its shared geometry
cache and three provider wrappers held global monitors across pure egress and
waiting-area calculation. The cache now snapshots its entry under a short lock,
checks immutable regional dependencies and computes outside it, then publishes
only if the exact previously-read entry is still current. A late older result
may serve its own immutable caller but cannot overwrite a newly published entry.
The three wrappers own no other mutable fields requiring their old method lock.
The existing64-entry bound and regional validity policy remain unchanged.

Concurrent edge tests pause one real geometry calculation, require another point
to finish, and publish a newer same-point request before the older one returns.
Existing local-obstruction/remote-edit/pristine-snapshot tests remain applicable.
This removes this shared serialization point; the separate depot geometry cache,
cold geometry CPU cost and complete migration/scale acceptance remain open.
The isolated authored-region map prototype gave only a small/noisy improvement;
no product representation change was made from that experiment.


### Cheap current forestry completion

When every declared harvest output has no current forestry demand, the existing
review owner emits only its next review deadline. This scalar economic check
uses current stock/commitments and the accepted ceiling, before resident/route
selection. Its Ready publication bypasses the exact worker queue without a new
actor message; positive demand retains the existing discovery/route continuation.
Accepted forestry jobs retain their separate progress schedules and custody.

Review admission, registered emission validation and unpublished runtime scopes
now preserve Ready. Ordinary preparations still use the registered route-capture
protocol. A pure kernel test holds the exact-worker result unavailable and
requires a no-demand review to finish with unchanged stock and its exact next
deadline. Other cases reject positive/future/foreign declarations and foreign
emissions. This is a current exact-predecessor decision, not an old negative
snapshot reused after a stock change or an absence proof about trees/routes.


### First production HIVE preparation

An already-active COLD scout declares HIVE from its validated Bioform.hiveId.
The worker prepares only a positive route choice. Current scout location,
execution/movement/journey, execution time and exclusive COLD body availability
must still agree before fresh planning can publish. Unrelated resident motion
is independent. First activity admission, physically owned scouts and an
unresolved/refused route retain their existing protocol; a failed bounded
search is not cached as a complete absence proof.

The old scout policy and its reducer both call the same scout route function.
Its8-entry positive immutable memo now shares completed results between those
stages. A private choice can refresh that memo immediately before current owner
planning, only if every complete input still matches. The basis conservatively
retains bootstrap, hive organ/lifecycle directories, physical deltas, topology,
observed navigation, forest regions, extraction geometry/knowledge directories
and structure conditions. Unrelated colony/work-job wrappers are not terrain. Route declaration/lifecycle
validation still runs before every hit. Arbitrary formation callbacks,
reservations and exclusions never enter this memo. No event/codec changed.

The search keeps its existing16,384-node limit and deterministic tie breaking;
this step does not make that search or cold ground initialization cooperative.
Broader foreign geometry changes can reject advice, and initial/HOT patrol work
is not migrated by this step. Adversarial cases cover later physical custody,
unknown support damage, retired/replaced legs, foreign role/identity/deadlines,
independent resident movement and actual reduction/codec round trip. Scale,
full hive lifecycle migration and native HOT acceptance remain open.


The existing performance diagnostic exposes process-wide scout-route queries and
actual searches. Tests use those observational counters to require no repeated
search during fresh planning/real reduction, including after80 intervening
positive queries evict the small shared memo. Counters never affect policy.

### Positive guard positioning

A stationary, equipped MELEE guard with an allocated current threat prepares its
next tactical contact on its registered capability's COMBAT owner and RESPONSIVE service.
The synchronous patrol and the advisory producer share the branch predicate.
Current security eligibility, no movement and no unsettled maneuver/equipment/
combat effect are required; other guard continuations retain their existing
interruption, equipment and navigation owners.

The worker retains a positive path, never a mission event, position reservation
or body movement. Publication checks the exact current duty, a fresh current
order against the same opponent, current actor origin/path, weapon reach,
tactical sector/approach, rejected stations, competing spatial claims and service
geometry. Preferences can change without invalidating a still legal positive
candidate. The guard owner then constructs its mission revision and wake at the
current kernel instant. Its existing reducer still admits the sole position
claim; no cached result grants attack, body or custody authority.

Missing positions and unresolved routes keep exact current planning and its
existing route dependency acquisition. There is no new negative proof or retry
cadence. This removes the exact-worker hop for the checked positive branch;
crossbows, moving/equipping guards, negative decisions and the retained global
exact predecessor remain migration work. The tactical search/cold geometry
initializer is still a bounded one-shot calculation, not a cooperative CPU
continuation. Native response and scale acceptance are separate gates.

### Independent HOT melee decisions

`CombatCapability.executionOwner` declares COMBAT from the guard's retained
defence settlement, separately from SETTLEMENT. The same runtime ActorSystem
admits a real-time actor per declared combat owner on a dedicated one-thread
Pekko dispatcher. Positive guard position preparation uses a separate one-thread
combat-planning dispatcher, with two global admissions and at most one per declared
COMBAT owner. It cannot hold the short real-time handler while constructing cold
geometry, and economic/exact handlers cannot consume its threads or tokens.
Both facilities belong to the same ActorSystem. These are computation owners; canonical
combat mechanics remain in the existing world/WAL owner, and Minecraft still
owns physical contact.

Native sensing captures immutable body/execution and target-incarnation IDs,
current permission, weapon, dated threat and observed motion. It groups at most
32 combatants into a batch. A handler evaluates at most8 local duel choices then
yields through Pekko. At most workers+1 encounter batches can be unfinished,
at most one per owner. This is a new finite facility budget; previous economic/
critical admission, physical population/effect caps and gameplay clocks remain
unchanged. Cancellation retains a running slot until its handler returns. Epoch
shutdown cancels old results. Actors capture no Minecraft objects and never
block for physics or submit effects.

The server polls recommendations without waiting. Completed actors have their
own at-most32 application window, independent of the rotating at-most32 capture
window; a roster larger than one batch cannot expire all results before their
actors are revisited. The disposable inbox retains no observation backlog behind
an admitted batch; refusal leaves the next real sensing pass free to capture
current inputs. Unconsumed results have an explicit160-entry ceiling derived
from the maximum admitted region batches. Results expire after two existing
sensing intervals on both logical and physical clocks: waiting simulation time
cannot keep an old observation alive. Current body/execution, target incarnation, permission, weapon,
harm, own pending/recovery/readiness/maneuver/exchange and encounter inputs are
rechecked. Range-category comparison tolerates continuous movement without
granting contact: native reach/LOS and canonical admission still validate each
actual action. Results are no reservation, admitted maneuver, strike or receipt.
Competing canonical admissions remain sequential. JFR REALTIME tasks retain
the COMBAT address; diagnostics expose batch, participant, slice and outstanding
counts.

The traced empty-lunge defect is corrected at preparation and deferred native
admission: extra approach allowance requires the exact registered navigation
parent used by guidance. A patrol bookmark is insufficient. A retained intercept
may supply the parent after semantic arrival, as it already does during a
pending strike. Outside contact, absent approach cannot produce a holding stance.
Real contact still needs no new route; damage reach is unchanged.

The first current-world probe exposed a downstream starvation boundary: physical
producers admitted a new required WAL write before every observed-time attempt.
Individual writes completed and revisions advanced, but the simulation clock
stayed fixed and a close-contact strike waited about12 seconds for its legal
impact tick. The ordinary host turn and ready continuation now share runtime
admission that alternates first opportunity between physical producers and the
observed-time owner. Both still spend their existing allowances and yield to
their actual canonical predecessors. Readiness grants no ticks or new budget;
WAL confirmation and strike timing remain required. Continuous durable physical
traffic is checked against clock progress, physical progress and exact recovery.

This cut migrates native MELEE duel arbitration and the existing positive guard
position preparation to independent combat facilities. One-shot cold geometry,
negative/exact guard paths, maneuver destination admission,
crossbow arbitration, general work/hive lifecycle and legacy global exact barriers
remain separate migration work. Whole-simulation latency and population capacity
require their own evidence. Deployment and native trace receipts below document
the actual response for this cut.

## Native responsive service

The moving-player and civilian follow-up exposed a boundary the first contact
probe did not cover. The shared physical round serviced combat/perception with
gaps up to2.73seconds, while a disposable recommendation expires after8ticks.
One completed strike also missed its finite native contact window. Independent
Pekko calculation facilities alone do not provide independent native delivery.

The physical composition now requires an explicit RESPONSIVE or ORDINARY service
for every producer. Each has its own ordered continuation cursor; the same server
thread alternates their first admission after the existing WAL/capacity gate.
Readiness grants neither another native tick nor another invocation: each stage
still runs at most once per observed native tick, and both services spend the
original shared preparation allowance. Ordinary custody/recovery edges remain
ordered. Cross-service dependencies, missing declarations and competing writers
are rejected during composition before any native effect.

RESPONSIVE contains confirmed native observations, courtesy, ordinary body
maintenance, security/evasion perception, seat contact, resident routines and
both weapon executors. Chest observation verifies actual marked blocks
independently of body maintenance. Courtesy and body admission retain current
execution/body/scene/physiology and saved-departure fences, including unreleased
cocoon authority. Security validates current equipment and exact body ownership
rather than awaiting the equipment-issue stage's next turn. Seat contact rechecks
current activity, interaction fences, body inspection, furniture and its exact
operation receipt; it cannot restore a stale seat after treatment or safety
handoff. These are current authority boundaries, not dependencies on an earlier
invocation in an economic round.

Real-time results now signal the existing queued readiness owner on completion,
including a failed computation. Physical application stays behind its original
body, observation expiry, reach, windup and durable operation fences. The change
does not increase observation lifetime, damage reach or actor/effect limits.

Adversarial service tests retain a200-stage durable suffix while the other
service continues across native ticks, exercise persistent demand in both
directions, reject unpublished-predecessor bypass and reentrant/repeated effects,
and check shared measured work without charging idle disk time. Native moving
combat and production escape are separate required probes for this correction.

The same-world restart exposed a concrete care interruption defect: a suspended
producer held four output bandages in its unclaimed delivery account, and the
clinical consumer selected that work cargo for self-dressing. The production
validator correctly refused the missing output. Personal consumable availability,
selection, native binding selection and final authorization now use the existing
UnitInventory.personalAccounts boundary, already used for personal food. That
boundary consults the registered work owner's exact retained account; temporary
clinical/safety execution does not release the original production cargo. Normal
personal pocket supplies remain usable. No resource, claim or validator is
rewritten to recover this case. The retained work batch and ordinary care task
remain valid recovery inputs.

Native moving-target probe 24be8dd2 (11ee7f1c9) exposed a further delivery
barrier: six recommendations completed promptly but all six were rejected after
the next four-tick sensing interval. Completion delivery now runs on the next
bounded native service turn independently of capture cadence; captures retain
the original sensing interval and 32-item windows. A queued stance observation
must publish before it can enter a worker snapshot. Revalidation predicates are
unchanged and report the exact invalidation category in combat traces.
The pursuit fixture now observes 100 ticks: its existing 16-block minimum
cannot be traversed in the previous 40-tick ordinary movement window (observed
8.30 blocks). The escape fixture targets the naturally assigned weaver 2-21;
2-9 legitimately finished its interrupted delivery and is currently idle.
These observations are fixture evidence, never authority to assign or heal NPCs.

The same-world repeat 5bbd3019 stopped before any player hit: the fixture
required an idle clinic before visiting its subject, but the retained guard was
legitimately in a meal with a suspended patient task. A prepared body required
its ordinary observer to continue. Both responsive probes therefore visit the
actual subject before awaiting their unchanged medical/production prerequisites.
This changes fixture ordering only; it never assigns, heals or teleports an NPC.

The retained guard is fully healthy, armed and not bedridden, while an ordinary
meal suspends its old SELECT patient task. The guard fixture excludes a resting
patient rather than requiring an absent clinical task: being on a meal must not
hide a guard from a real attack. The naturally active worker probe now selects
miner 2-1 in EXTRACTION. Both former production subjects finished their orders
normally before observation; the 24-resident read-only census retained in
responsive-completion-deployment/current-residents-before-fixture.json proves
these preconditions. This verifies working escape; production-specific native
escape remains unproven rather than being manufactured by injecting a job.

Run d310ec77 stopped at the neutral-before-hit assertion: reusing pmreactguard1
correctly restored settlement hostility from its previous attack. The probe now
uses an unused player identity; it does not clear or rewrite that memory.
Fixture-only commits may be consumed by the existing runner as a separate
checked-in absolute scenario path while the independently pinned clean native
build remains unchanged. Receipts must retain both source refs and scenario hash.

Native capture c56265f8 on f32beb42b is complete (325 events/no loss):
first decision capture 140.536ms, first retaliation 4965.973ms, melee service
maximum gap 296.278ms during this moving episode. Changed motion/range/own-combat
results are now explicitly distinguished and some recommendations execute.
The complete scenario still failed its player-motion precondition: the player
walked 6.28 blocks, stranded below a one-block terrain edge. The pilot now uses
ordinary jump input on actual collision and retains failed trajectory samples.
Its existing 16-block pursuit obligation is unchanged.
The worker probe f2bec444 stopped before harm: its initial visit occupied the
exact prepared NPC insertion point (BODY_SPACE_OCCUPIED). Initial subject visits
now use the existing four-block player offset, never force a resident insertion.
Fresh unused player identities retain the neutral-before-hit condition.

The generic setup rendezvous now moves only a creative test player off an
explicit BODY_SPACE_OCCUPIED pending placement when that same player is within
two blocks. It chooses a received, collision-supported neighbouring player cell
and uses the existing ordinary player teleport command; diagnostic polling stays
at one query per 20 ticks. No body, lease, canonical position or operation is
changed. This replaces a fixed initial offset that cannot guarantee support on
natural terrain. The exact named UUID and fixture assertions remain mandatory.

Full moving-guard run40a732d5 on38cc passed (772 complete capture events, no
loss, one actual retaliation, neutral-before-hit and terminal security release).
First capture300.143ms, retaliation5123.029ms; this includes BLOCK/approach and
missed moving opportunities, not just CPU time. Service gapmax315.475ms.
The same build's working escape95dac765 FAILED: real miner2-1 was harmed during
EXTRACTION, safety activated4024ms, goal7014ms, no path motion in observation.
Full-depth JFR proves a2927.942ms main-thread frontier.evasion.review stage:
EvasionReviewAdvice's negative result called EvasionProcess.review again during
publication, rebuilding ServiceWaitingTargets/ReachableSurfaceArea.
Negative preparation now publishes its fresh owner checkpoint plus the existing
addressed retry. PedestrianPlanningContinuations already owns/acquires the
worker's unresolved route; it must not re-run the entire destination search.
The private search retains its candidate cursor across route waits, retries that
exact candidate when evidence arrives, and never caches a negative completion
as a permanent result. Two adversarial cases cover negative delivery after
a route finishes and eventual positive movement after the addressed route wake.
The first case fails the old full-review fallback at its semantic movement
assertion (safety-negative-replay-before-corrected-fixture.log), then passes.

The duel worker never reads a selected weapon technique. Its result is a
MeleeDuelPolicy.Choice; the native owner selects/validates the actual technique,
current cost, permissions and contact. The former MeleeDecisionAdvice capture
was historical and is now retired. Current OwnedMeleeExecutor admission owns
body/target incarnation, exact weapon and permission freshness; the existing
owner/native operation boundaries retain range/motion and combat checks.
The earlier different-prepared-technique test encoded an incorrect ownership
assumption; replacement-weapon rejection remains explicitly covered instead.

The harmed miner later retired safety naturally and entered CLINICAL_CARE
while retaining extraction employment; no state was cleared to force this.
The separate care-safety fixture checks that real nested current owner. The
working-safety fixture remains available for actual extraction and does not
claim a care interruption as an extraction interruption.


The 562 current-world care interruption passed: safety at1163ms, actual path
motion2466ms, more than15blocks of escape and the same episode retired before
EXTRACTION resumed. Native safety-plan maximum2.617ms (previous2927.942ms).
The moving-guard scenario also reached its terminal result, but first retaliation
was11107ms; this is an unacceptable performance result despite scenario PASS.
Full-depth JFR attributed316/349 ambient server samples to placement,310 to the
repeated block-only placementPath search. Ambient native invocations reached253ms.
Alternative admission already obtained an owner route through AmbientPlacementPolicy;
it discarded that proof and repeated up to4096 native expansions before permission.
Admission now carries that exact route and validates at most54 nodes with the
same native evaluator, current collision and scope. No independent birth path
search, stale collision cache, relaxed custody or extra navigation system is
introduced. Exact-only scene permissions cannot authorize alternate birth cells.
Native negative coverage checks changed solid walls, gaps, wrong endpoints,
oversized routes, forbidden intermediate supports, pending and refused owner
proofs, restoration of the unpublished prototype, and successful retry after a
wall is removed. All75 local-navigation GameTests passed. Fresh deployed latency
and moving-guard/working escape evidence still must be obtained for this change.


The deployed c486 moving-guard run8c9b223e failed the player circuit (actual2.52
of16requiredblocks inside a furnished building); it also retained no retaliation.
First tactical response404ms; ambient p95duration14.22ms/max98.16ms, so the old
repeated placement search was removed but this flow is not accepted. Capture
9dd40af6 shows native guard moved from canonical3481/66/2797 to physical
3479/67/2800 after a real hit; subsequent NO_POSITION planning retained the old
canonical cell. ActorMovementProjection explicitly uses actorLocations for a
RUNNING body. HOT ambient probes now invoke the existing ActorBodyController
inspection before actuation, publishing supported native pose through its exact
body/execution/residence/WAL checks, without activity arrival. Pending publication
retains the exact observer wake. Unchanged pose/health already short-circuit.
The body-lifetime test's real-knockback/pose/no-arrival assertions passed; its
extra global-revision assertion failed because another actor legitimately made
progress. That invalid global assertion was removed, not a product permission.
Fresh body-lifetime verification and deployed combat/escape remain required.
A separate contact-guard scenario observes real retaliation and terminal security
release without assuming an indoor player can walk a16blockcircle. The moving
scenario keeps its original trajectory requirement; neither substitutes for the
other's evidence.


12b verification:56focused unit,29body-lifetime and11native physics scenarios
passed; exact7160mainclassbytes matched tested outputs. Deployed normally on
same saved world. Contact run247479ac COMPLETE/no loss passed with damage from
resident2-16: first tactical response172ms, first retaliation3287ms (approach and
native preparation included), terminal security0/0. Melee service p95103ms,
max336ms; grounded pose converges to the current support (last offset0.223blocks).
The subsequent working-safety run6cf58ada failed BEFOREHIT in setup. Actual
resident2-1 admitted PREPARED→HOT during the visit; rendezvous kept teleporting
only the creative test player to its first supported offset behind a wall.
The setup checked LOS for success but not for candidate selection, so it could
never try another visible offset. Candidate selection now checks received chunk,
support/collision and vanilla-equivalent eye ray before the ordinary player-only
teleport. NPC pose/state, proximity/LOS success, actual native harm,80tickescape
and terminal safety retirement assertions are unchanged. Fresh runtime evidence
is required; the pre-hit setup failure is not a worker-response acceptance.

The extraction rendezvous uses a one-block player offset, matching adjacent
standing-cell centres in the narrow room. The unchanged success condition still
requires a received physical subject, supported player and real line of sight;
actual survival damage and escape/retirement remain mandatory.


### Native combat readiness

Ready melee advice and exact native-operation receipts enqueue disposable work
on the existing host readiness turn. The host services that work before ordinary
simulation. One shared per-native-tick count and time allowance spans native and
ready callbacks; closed epochs and duplicate keys cannot grant another action.
A closed publication/custody barrier retains the work for a later admitted turn.
The producer revalidates its exact execution, body, target, weapon and operation;
the queue has no mutation, replay or recovery authority. Ordinary scanning
remains the recovery path if a readiness hint cannot be retained.

A durable canonical strike and native operation start one complete native
warning. Logical impact time is a canonical completion deadline, not a second
pre-warning timer. If native damage is observed while simulation time lags, the
same positive operation receipt holds the result until canonical confirmation;
the original attempt is never repeated. Tactical advice retains semantic stance
currency, opportunity and reaction checks. Fresh native technique selection and
contact validation own holding/counter details; diagnostic stale reasons name
the exact remaining stance condition.

A current close-contact strike may checkpoint reversible travel only through
the registered combat capability for the same execution and provider revision.
The movement interruption, schedule cancellation and strike preparation publish
atomically. A patrol bookmark never grants combat approach range, and another
activity, mandatory clearance or an unavailable checkpoint still refuses it.

Native admission first probes the retained physical pose before computing optional
service-zone alternatives. Occupancy, support, body volume and custody still pass
through the shared body controller. Field equipment return-endpoint searches use
the existing bounded auxiliary Pekko service; only immutable snapshot facts cross
the worker boundary. The host discards results after changes to the exact job,
execution, body incarnation, origin or tool, checks current destination capacity
and submits the ordinary field-owner command. No worker accesses the live world.


## Addressed native maneuver preparation

Native melee no longer submits destination enumeration as `ManeuverRequested`
from the Minecraft thread. One volatile preparation per exact actuator retains
its origin, target incarnation, owner and geometry/candidate cursor. The existing
COMBAT-owner Pekko planning dispatcher runs bounded surface/candidate slices.
Only an observed external route dependency suspends CPU work; a terminal query
failure advances the finite candidate selection instead of self-spinning.

`PedestrianPreparationWaitIndex` retains addressed dependencies and completed
reads independently of the shared result cache. Registration precedes acquisition,
including completion-before-registration. Native and scheduled readers jointly
protect a shared query from another reader's retirement. Only its matching route
change enqueues the native continuation in the existing responsive host lane.
Local obstacle changes restart local preparation; unrelated publications do not
hold or invalidate a global predecessor. Requests are readdressed to current
geometry before acquisition, with task/profile scope preserved.

The additive `ManeuverPrepared` command carries one bounded path. Host admission
checks current execution/body/target, tactical and spatial permission, and that
path against current geometry, then publishes existing checkpoint and maneuver
selection events. It never awards movement/arrival or transfers native write
ownership. Actual movement still belongs to the shared actor movement lifecycle.
A reversible strike's optional evasion uses the same preparation as advice; only
the native journal's positive unused-operation withdrawal cancels that strike.

Optional obstructed body placement and idle service parking also prepare geometry
on existing bounded workers. Current physical clearance, body custody, selected
route permission and native reachability remain host checks. In particular, a
host budget between handlers cannot bound a synchronous 4096-edge parking search;
that search is now detached from `FrontierV3ServicePointClearance.pursue`.

This narrows the connected native hot path. The global durable writer, its WAL
barrier and remaining exact kernel preparations still exist; this is not a claim
that every economic family has independent canonical publication.


## Native graph CPU continuations

The remaining native graph adapter also retains unfinished work. Captured resident
permissions explicitly select cooperative native preparation. Its per-level fair
queue advances small expansion slices under the existing host soft budget, from
the existing owned entity boundary. The weighted frontier survives turns; every
slice prepares and closes a fresh Minecraft node evaluator and collision cache.
The frontier retains neither evaluator nor live world/entity references. Native
world access stays on the Minecraft thread. The physical-only unmodeled immediate
API preserves its declared inline mode.

The exact native demand retains its candidate index, best prepared candidate and
original opaque permission. CPU waiting is PLANNING, with an addressed entity
continuation; it is neither a terrain refusal nor actual motion. Changed body,
native start cell, goal or permission retires that work. Residual motion inside
that same cell does not restart the frontier; current full-path clearance still
starts from the actual physical pose. Periodic permissions are renewed by
the owner, never by their own waiting callback. Current native path, scope,
profile, collision and occupants are checked before steering. A sampled moving
obstacle does not cancel the frontier on every frame; a completed detour may not
cross its current body. Courtesy ancestors remain hard native obstacles. Movement, service parking
probes and courtesy probes carry separate explicit preparation purposes.
Quiescing a mover cannot cancel an independent feasibility read. Completion
hints release the matching owner retry gate; retirement cleans its own purpose.

A maneuver awaiting its movement checkpoint retains exact movement, ambient lease,
scene and timing dependencies. In particular, the same actor's PREPARED-to-HOT
admission wakes it without requiring a geometry publication. Another actor's
lease does not wake that intention. This changes no durable event, native effect
journal, movement ownership or single canonical writer.


## COLD field equipment return

A live JFR counterexample retained a 286.92 ms host-side COLD harvest planner
inside `FieldEquipment.selectReturn`. The same search was already detached in
the HOT adapter. The registered COLD continuation now declares detached exact
preparation as well, preserving its hold, wake, route-read recovery and event
semantics. Positive equipment-return selection additionally uses the existing
settlement-owner advisory lane: it does not retain the global exact publication
predecessor while enumerating storage contacts and preparing reachability.

Current admission checks the exact job, worker location/execution, tool and
selected storage capacity/policy, then runs the current owner's checkpoints and
creates fresh schedule clocks without repeating alternative search. That choice
only selects a storage port; it does not grant a path, movement, arrival or item
transfer. The subsequent shared movement owner still requires current geometry.
An unresolved or negative choice keeps the existing exact worker continuation
and addressed route-read acquisition. This is deliberately narrower than moving
every economic family to independently publishable state partitions.


An accepted maneuver warning also retains its native-clock continuation on the
same bounded responsive owner. Waiting for its warning deadline cannot depend
on the next ordinary economic/physical pass. Each retry rechecks the exact
maneuver attempt, fighter actuation and native target incarnation, current
body admission, line of sight, usefulness and both existing preparation clocks.
Closure, replacement, expiry or runtime shutdown retires the hint. This owner
only proposes the existing launch transition; it never steers or awards arrival.
The ordinary bounded maneuver pass remains recovery if hint admission is full.


Independent field workers also share one durable native transaction slot per site.
A sibling with unbound COLD cargo waits while a retained depot delivery owns that
slot; it cannot begin another hand projection or classify that ordinary wait as
a conflict. Bound hands remain with their existing effect path. The delivery
executor alone retires its witness, after which the same hand can be admitted.
Both exclusion directions and retained-owner recovery remain strict in the ledger.
