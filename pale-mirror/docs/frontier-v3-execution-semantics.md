# Frontier v3 execution semantics and player guarantees

Status: accepted normative correction, amended 2026-09-18. Implementation and
evidence remain staged under F0 and ARC-001. This document does not certify
current code or close any audit finding.

The product contract owns the promise, `architecture.yml` owns boundaries and
invariants, and `frontier-v3-seamless-foundation.md` owns implementation order.
This document specifies their shared HOT/COLD acceptance semantics. Historical
implementation descriptions are not exceptions to these requirements.

## Operator-scoped HOT diagnostics — accepted 2026-11-16

An explicit operator request may temporarily prepare and retain a bounded physical
area without a player. This is diagnostic HOT demand, distinct from ordinary
observer identities and from canonical task/economic/resource authority. Passive
inspection or activity tracing alone still cannot load chunks or enable HOT.
The registered command names the physical dimension, bounds, trace settlement and
finite ACTIVE lifetime. Native ticking tickets, ordinary source preparation,
body admission, navigation and observed physical effects remain the existing paths.
Preparation must not synchronously wait for chunk I/O/generation on the server
thread. Capacity, readiness, expiry, failure and outstanding native release are
visible. Transient tickets do not create a persistent forced-load configuration.

Withdrawal removes only diagnostic demand and its own native tickets. It does
not discard/teleport bodies, fabricate physical absence, cancel another player's
or loader's demand, or award work. Existing body and source owners retain their
independent physical obligations; COLD resumes only from their positive native
save/release evidence. Recording continues through observed body release; an
unresolved release is visible as failure, never relabelled as successful COLD.

A never-inserted PREPARED body can be cancelled by the common body producer only
after proving the exact insertion permission unused and restoring it through the
existing controller. Canonical cancellation preserves any last actual saved-body
absence and advances the unused epoch floor, so a late presence is stale without
losing the older saved counterpart. Running or ambiguous native attempts are not
unstarted cancellation evidence. The current body-owner codec rejects older formats.

A saved body occurrence retains the execution context captured with it. A later
economic assignment alone cannot prevent that same exact incarnation/residence,
pose, health and inventory from being unloaded. Current resource-owner obligations
are still checked; saved inventory cannot be restamped as a successor's effect.
Acknowledged BODY_DEPARTURE observations are retired by their common body producer.
This neither completes nor cancels the later activity.

### Historical stored body rows and diagnostic recording — 2026-11-16

A body-owner's positive retired-epoch publication may qualify its own historical
native row out of a no-load current-body census. The declaration must retain full
identity, carrier ownership, kind/representation and a known native residence.
UUID equality or a smaller number alone cannot classify a row as retired.
The exact current body's unique saved image, unchanged owner publication and
current disk stamps are still required before accepting departure. Unknown,
foreign, unretired, current or future duplicates remain conflicts. No row is
deleted by inspection and no absence is fabricated from such an exclusion.
Fully loaded native section inventories may supersede their previous disk
snapshots, including after a same-epoch body moved to another column. Such
observations include hidden/unindexed entities, are retained with the census and
are rechecked before acceptance; PENDING/unloaded columns never override disk
rows. An inventory observation alone cannot supply the required saved current
body. Row qualification occurs on the server owner between bounded I/O batches
before duplicate truncation. The generic census consumes an explicit producer
classifier and owns no resident activity, family stage or resource policy.

High-volume causal JFR event families require explicit enablement through their
existing profile. Starting a passive activity capture must not implicitly enable
those event families. JFR chunks are shared across recordings, so an independently
active profile can still consume the configured size limit; incomplete windows
remain visible and cannot be relabelled complete.

## Persistent owner runtime amendment, 2026-11-12

Accepted target; implementation and native acceptance are in progress. This
amendment replaces the earlier requirement that one world-wide FrontierEngine
and its WAL own all canonical mutations. Each explicitly admitted owner has one
Pekko Typed persistent actor, one stable typed identity and one PersistenceId.
PostgreSQL through Pekko Persistence R2DBC is the sole event/snapshot authority
for migrated owner facts. Old WAL/state reducers must lose write authority for
those facts when a connected family transfers; two decision or persistence
paths for the same fact are forbidden. Unmigrated and deferred hive behavior is
not evidence of completed owner migration.

Owners exchange addressed commands, durable reservations and acknowledgements.
They never mutate another owner's state. Cross-owner membership, operation,
body/execution generation and transfer authority are declared explicitly;
ordering one mailbox does not make a multi-owner transfer atomic. Economic
needs continue to originate work. Drools derives eligibility from explicit
owner-local base facts and canonical simulation time. A rule session is a
rebuildable projection, never another durable authority. Hidden full-world
reads in Java predicates and a second handwritten dependency validator do not
constitute rule migration. Game algorithms, bounded optimizer cursors and
physical postcondition checks remain ordinary application code.

One server-thread Minecraft executor applies physical changes after durable
intent and current native body/epoch/permission/contact validation. Persistence
callbacks enqueue addressed continuations and never mutate Minecraft. Replay
rebuilds owner state without repeating native side effects. After an interrupted
save/effect boundary, the exact owner reconciles observed postconditions and
retains unresolved ambiguity; a journal acknowledgement is not proof that the
Minecraft/player save is atomic with that event. Duplicate or foreign receipts
cannot apply a second action or release a successor's reservation.

For independent body owners, unload may capture the published baseline while
one INDEXED_LIVING inspection is still awaiting its durable acknowledgement.
That exact accepted body-owner receipt may bridge the captured baseline to the
current pose/health: its actor/physical epoch, expected baseline and captured
execution must match, and its observed postcondition must equal the current
owner facts. This is not permission to accept arbitrary same-epoch movement,
a later unrelated observation or COLD travel. Both live return and no-load disk
confirmation use this proof. Exact native identity/residence, saved observation,
hands/storage, current lifetime and write/read fences remain mandatory; the
bridge neither rewrites a native witness nor grants work/arrival/resource effects.

For adopted ordinary stock, the declared RESOURCE_CUSTODY owner retains the full
fungible ledger and separate addressed client continuations. An unresolved effect
protects its account and actor-slot footprint without blocking another client's
disjoint operation. A physical outcome must retain the same request, body epoch,
ticket and fingerprint through ambiguity resolution and closure. Background layout
observation cannot spend stock, overwrite a native mismatch or replace its pending
effect's reconciliation. Resource indexes are derived on the local owner; the
directory routes immutable views and the Minecraft executor reads bounded slots.

Native quantity disruptions (corpse drop, ground pickup/loss/merge and inventory
handoff) remain in that same stock owner. They do not borrow a living resident's
activity grant. RESOURCE_PHYSICAL_EXECUTION explicitly names the stock scope's
native publisher. The stock actor admits a proposal with its retained UUID and
allocates its own monotonic operation number. A stale admission basis is refused;
an already-retained proposal returns the same operation. Only after that durable
preparation may the existing common native journal allocate the physical ticket.
Neither a stock-wide revision nor a caller-preallocated stock-owner counter is
permission. Independent admitted footprints may advance in either completion
order. APPLIED/UNUSED/AMBIGUOUS results must retain the prepared native identity;
ambiguity cannot close or release its footprint. The exact prepared effect hash
continues through the observed native ticket and publisher sequence. Resolved closed replies are
bounded and retained until their consumer has durably advanced and acknowledges
that exact reply. Removing replies never resets the admission high-water mark.
Container targets also require the stock's declared source lease and compartment.
The current resource codec rejects previous formats; no save migration is implied.

Each actual decision owner allocates and persists its own monotonic operation
number after admitting a complete typed proposal. Guard supply is produced by
the role owner; shot consumption is produced by the combat owner. The retained
access client routes confirmations and owns its footprint, but is not permission
to impersonate that client's operation producer. Renewing a grant does not recycle
an old producer ID. Unrelated progress inside the receiving owner need not stale
a candidate merely because that owner has allocated another operation number.

A ranged shot has two resource participants: the exact borrowed crossbow and
consumption of one arrow from the declared current body slot. Their addressed
preparations share the combat owner's attempt but remain independent journals.
Both preparations must be durable before native emission. Each participant
reconciles the same native ticket, fingerprint and exact ammunition postimage;
acknowledging one does not establish completion of the other. Uncertainty retains
the outstanding participant, and retry cannot repeat wear, spending or emission.
Positive non-emission spends neither participant. Weapon transfer, replacement
and death disposition cannot pass an outstanding ranged effect.

The combat owner retains the shot and its ammunition/weapon preparation phases.
It durably records the native outcome, then requires the common native journal's
persisted owner closure before requesting either peer's consequence and closure.
That physical closure is itself retained by the combat owner, so recovery cannot
release the resource footprint ahead of native reconciliation. Only both exact
peer closures end an admitted shot. Lost peer replies
resume the same requests after recovery. A positive weapon refusal after ammunition
preparation leaves a withdrawal obligation until witnessed non-emission closes
that stock request. It cannot silently discard the prepared arrow or become an
emission. Unresolved native ambiguity sleeps without asking peers to spend.

Managed pocket evidence includes capacity and exact occupied slots. The native
indexed inventory provider alone saves and restores those slots, preserving
kind/count/identity/components. A separate pocket witness validates the same
indexed schema and never rearranges or replenishes the loaded inventory.
Missing, incompatible or changed evidence does not authorize replenishment.
Safe private-body reconstruction separately
requires its common exact adoption/insertion permit and released prior physical
incarnation. The pocket witness is physical evidence, never resource ownership.

The existing CPU-service scheduler and actual-CPU urgency/fairness policy remain
in scope unchanged; replacing it with Trino/Kyo is deferred. Pure calculations
and rules run in bounded owner turns, expensive search retains its cursor, and
route/database waits release workers. A Drools activation-count limit is not a
wall-time limit. Combat response has an independent owner lane and cannot wait
for an economy owner's persistence completion. Main-thread effect application
has its own bounded service budget and performs no heavy tactical/economic
selection. Final acceptance includes the connected guard/weapon/patrol/combat
return lifecycle, failure/restart, concurrent HOT/COLD and owner isolation, not
just a successful library initialization or local rule test.

## Player promise and limits

### UAE actor ownership amendment, 2026-10-03

Accepted target under PM-UAE001, implementation in progress: assignment, current
execution, body representation and prepared physical operation are separate
authorities. One actor execution generation authorizes one current activity;
route revisions and physical epochs do not supply that identity. Family-owned
capabilities supply interruption safety and continuation. Scene leases retain
process/effect participation, not actor-body ownership or a parallel mutable
position. ActorLocation is the canonical supported position. A change of
activity preserves the same physical actor and UUID; HOT/COLD switches its
provider rather than its purpose. Late locomotion results cannot mutate a
successor execution, while possibly applied effects retain exact reconciliation
obligations. This amendment supersedes earlier activity-dependent body ownership
clauses only; process/effect custody and player-action safeguards remain binding.
Full adoption is an exit condition, not claimed by the amendment itself.

Presentation membership is not an interruption veto. The exact registered
activity capability alone assesses its pending-effect/continuation checkpoint;
the execution lifecycle commits suspension and the successor generation.
Work-readiness queries must distinguish an exact current execution from its
exact retained suspended continuation. The registered owner may assess either
against the same immutable state, but a retained-readiness receipt grants no
actuation or resumption authority. Current-effect checkpoints still require
current execution. Actual resumption separately validates the exact suspended
generation and safely releases the current activity through the common lifecycle.
A job that has already yielded cannot be parked forever solely because it is
no longer current: self-care and the subsequent work resumption use its retained
owner checkpoint without inventing another assignment or losing resources.
An old field/bakery scope observing its exact suspended owner drains without
actuating or stopping the successor. Common body inspection publishes HOT pose
and vitality; scene handoff only validates those already-recorded facts and
changes presentation scope. Ownerless ambient position commands are retired,
not retained as an alternate writer or decoder fallback.

Scope release is not resource-policy dispatch. The closed scene registration
supplies an explicitly family-keyed resource-release Strategy; the common
algorithm collects independently validated body/departure facts and submits
the Strategy's atomic resource+scope transition. The crop/production owner
alone validates its hands, accounts, epochs and continuation. Missing or foreign
registration fails closed. Each family explicitly declares its work-hand account
identities, including an empty declaration for resource-free scopes. A bound hand
requires that family's typed release only when its account belongs to that work.
All carried-resource bindings, including work hands and personal pockets, remain
common-body custody through scope closure. The family validates its exact observed
work hand and authorizes retaining that binding while closing its scope; it does
not make an extant physical stack unbound. Only the common body departure retires
the bindings together with physical custody. Actual carry inspection and
saved-departure fences still validate them.
Physical slot location never substitutes for declared work ownership.
No generic scene release may rediscover that owner from job collections or build
concrete recipe/crop payloads itself.

Physical unload is independent of chunk ticket/visibility status. Final body
observation may read the actual full geometry still held by vanilla's visible or
pending-save holder, without loading, awaiting generation or granting navigation
permission. If terrain leaves first, only an object-bound final contact with
unchanged exact physical XYZ may bridge its unavailable geometry to entity save
and final removal. Loaded terrain is reobserved; joining invalidates that contact.
It is physical evidence, never an alternate canonical pose store. Only the
existing exact identity/residency/hand and write/sync/return-read protocol grants
saved-departure eligibility; tracking end or missing indexed UUID alone cannot.

A saved airborne spatial pose is not an implied supporting block. Common
movement must first settle it onto a known same-column contact before routing
in COLD. The shared vertical-settlement policy selects the highest candidate
within the actor's declared drop capability; the complete swept body and landing
must be known, dry and clear. Unknown terrain, obstructions, an existing exact
floor or physical custody forbid this COLD transition. Its exact execution,
goal revision, predecessor pose and clock are retained in a separate grounded
event. It preserves the movement order, cargo and activity authority and grants
no task arrival. Native absent-body reconstruction uses the same candidate
selection but independently proves physical placement. No relocation to a task
station, fabricated support block or deletion/recreation of a live body is allowed.

The native entity-ticking range is smaller than terrain visibility. A managed
body in that loaded non-ticking halo cannot remain an indefinitely frozen HOT
custodian. The common native-residency adapter may request vanilla's ordinary
entity-column store/unload when vanilla's independent simulation-distance tracker
grants no entity ticks and the entire horizontal column is outside every
ordinary observer's HOT radius. It does not unload blocks, load terrain, change
tickets, tick another simulation, remove a body directly or award a goal.
Nominal holder status is not ticking permission: view tickets may keep
ENTITY_TICKING while the independent ticking tracker excludes the column.
A bounded ephemeral native-visibility override restores the vanilla holder's
visibility when real entity-ticking eligibility returns, even without a holder
status transition. Its volatile inventory grants no canonical absence, body
incarnation, resource or movement authority. Native indexing still passes the
ordinary exact return-read/join fence. Exact native write,
removal, synchronization/return-read fencing and the owner's cargo checkpoint
still precede COLD advancement. Saved absence concerns entity residency, not
whether the same column's terrain remains loaded. Existing inaccessible-terrain
reconciliation retains its independent positive precondition.

A following entity can enter an already-hidden column after its previous native
unload completed. Vanilla stops tracking that entity without scheduling another
store/unload; absence from the visible UUID index is not removal. The common
bridge therefore inspects retained live entities only in its bounded overridden
columns and requeues the ordinary native unload when no observer/ticking demand
protects the column and no unload is already pending. It neither directly removes
the late arrival nor grants COLD authority before the existing positive receipts.

Exact first-admission/reconstruction persistence may
acknowledge a positively written and synchronized incarnation after vanilla
hides or unloads it: require the current physical epoch, saved residence
generation and exact owner binding. An indexed foreign body vetoes the receipt.
Natural per-column stores drive these positive acknowledgements; they do not
wait for a global save or imply reconstruction/custody permission by absence.
Return-read fencing runs in EntityStorage's own server-thread deserializer
mailbox before entity construction. Its synchronous flush can drain both the
fence and deserialization; a separate server task queue must not create a
saveAll/load dependency cycle. Failed publication still fails the native read.

A resource reservation is not a physical-body owner. After positive native
departure and every registered activity checkpoint, the common body retirement
atomically releases that incarnation's inventory bindings, including reserved
personal stock. Resource lots, quantities, title, custody accounts and claims
remain unchanged. Presentation closure retains body custody and cannot require
consuming a reserved portion before closing. The meal capability rejects any
unresolved physical effect at both projection closure and body checkpoint;
courier cargo still requires its separate exact saved-hand acknowledgement.

Observed arrival and prospective admission are different physical facts. The
shared arrival provider checks this actor's actual supported body and actual
block/fluid clearance; a neighbour does not revoke an already witnessed arrival.
Prospective admission still checks occupancy of the destination body volume.
Actual displacement requires re-approaching the same retained station, never
inventing arrival. A prepared harvest cell and a local return-route hold may
coexist: preserve its exact cell/generation, pending physical effect and cargo;
clear the hold only on an exact current observation. Pending work cannot retarget
to another cell or become a batch return. The final paired crop/hand receipt is
still required exactly once; recording a hold is not successful work.
The harvest-owned release barrier must protect that canonical preparation even
before a physical crop witness exists. Ordinary release and every stored-body
recovery path consult the same barrier before entering DRAINING or changing hand
custody. Disk proof of body residence does not prove a prepared crop was settled.
Retain its original recoverable scope for exact loaded-world settlement, rather
than misclassifying an illegal release as loss of its carrier or pausing the field.

Internal invariant violations are development failures, not ordinary navigation
dispositions. Preserve and expose the original exception and causal trace, and
stop the simulation explicitly. Never convert an inconsistent process to a local
silent wait while presenting the remaining world as healthy. Ordinary observed
obstacles use the declared navigation/replanning lifecycle; they do not justify
discarding state or masking a programming error. Root-cause repair remains
mandatory: neither a global stop nor a local hold counts as fixing the defect.

Engineering work stations remain owner-issued targets, not projections of a
worker's latest observed position. Unbegun construction/repair requires the
exact living, equipped current work crew at its retained stations, an exact HOT
process scope and independently confirmed common body authority; the physical
adapter also checks actual indexed supported bodies before mutation. An already
RUNNING cell effect separately inspects and settles its retained postcondition:
crew departure/recovery cannot authorize replay or postpone that reconciliation.

Engineering assembly departure records its actual observed support only in the
shared StationApproachState waiting origin. It must not search or award an
arrival inside body capture/save/release. The registered construction and
maintenance assembly producers independently calculate an approach through
StationApproachNavigation and the cooperative planner, then retain the exact
selected actor, spatial predecessor, route and full current UAE group in their
own approach-planned events. Replay validates the declared unfinished checkpoint,
current authority and known route geometry without searching or reranking.
Selection does not mutate a body, inventory, work cursor or physical epoch.
An admitted HOT goal may refresh within its existing lease; PREPARED and draining
admission remain fenced. A waiting member cannot move until selection, but its
pending/unknown/safety or NO_PATH outcome cannot freeze independently movable
crew. Only PLANNING subscribes to calculation completion; assembly continuations
restore their exact addressed dependencies on recovery. Immutable bounded joint
corridor compilation remains a separate topology-owned admission mechanism.
Engineering equipment producers now retain the actual selected WAREHOUSE and
one exact visitor through bounded service/clearance successors. This does not
establish new native acceptance or migrate defender service journeys.

Compacting a closed process scope cannot restore a route/formation checkpoint
as the position of an independently held physical actor. Position eligibility
uses the exact common body authority, never the existence of historical scene
records. Conversely, a closed scene is not permission to release a divergent
process checkpoint to COLD: the owning family must reconcile that checkpoint
with the observed actor before background advancement is admitted. Compaction
preserves the actual pose, physical epoch, current execution and pending effects;
it neither moves an NPC nor fabricates a route arrival.

Common physical departure composes the mandatory registered
`ActorActivityBodyCheckpoint` ports of the exact current and suspended executions.
Each acknowledgement names the same immutable state, full execution, physical
body epoch and observed supported position. Family contributions cannot write
`ActorLocation`, body recovery or common execution authority; competing component
writers fail before one atomic checkpoint/pose/absence update. An owner may
explicitly declare that its semantic goals already use `ActorLocation`; there
is no missing-provider or inferred permissive default. This spatial checkpoint
is independent of work interruption: saving a body does not finish a job, settle
a resource effect or grant route arrival. Logistics may replace a member's
continuation origin while retaining the exact topology, cursor, cargo anchor,
operation stage and execution. Topology-owned owners which cannot yet rejoin
from an intermediate observed position must refuse that handoff explicitly;
such a retained local hold is incomplete provider adoption, not full HOT/COLD
acceptance or permission to restore the old pose.

Migration retains a versioned `StationApproachState`: a known `TraversalRejoin`
or the actual waiting origin when geometry cannot supply a path. Absence of a
known path cannot throw away the common physical departure. Its owner uses shared
frontier pedestrian geometry: all authored floors/roads, structural and witnessed
physical obstacles; moving actors are not hard walls. Departure preserves the
original route/cursor, household reservation and execution. COLD consumes bounded
legal approach edges and credits the journey checkpoint only after reaching it.
A new physical handoff replaces only the approach and increments its spatial
revision. Unknown/blocked geometry remains a local hold, not an invented edge.
The existing owned progress cadence rechecks a waiting origin; it may consume a
bounded known approach only after geometry is available. HOT refreshes the same
origin's read-only hint without changing saved state or awarding progress. The
original COLD corridor checks shared feet/head obstruction knowledge as well as
route support loss; a clear support alone cannot permit walking through a block.
Schema247 persists that origin in snapshots and journey payloads; incompatible
historical disposable worlds are rejected, never repaired by route inference.
HOT semantic completion requires the common independently observed target,
exact body epoch, presentation revision, execution and spatial revision. The
migration owner then advances its journey without writing a physical pose.
Approach/cursor/revisions are current-schema persisted state, not a copied actor
location or a second activity queue. Other topology families' off-checkpoint
holds still need adoption; this cut does not certify them or native disk/restart.

Ambient scope closure consults the mandatory registered release policy of exact
current/suspended executions, not concrete jobs, route cursors or inferred
purposes. MEAL's owner refuses closure with an unresolved physical effect.
Closing the scope does not release common body authority or require a historical
family position; saved physical departure invokes the separate owner spatial
checkpoint. Transit death cancels its journey through its registered death port,
not generic roster discovery.

Passive `PRESENCE` is actor-owned execution, not permission inferred from an
ambient label or chunk loading. A closed `ActorPresencePolicies` composition
dispatches from the actor's persisted declared kind to its owner-supplied
eligibility policy. Residents require their living declared population identity;
the hive separately requires released physiology and no active mobilization.
Dormant/recovering cocoons and unconfirmed automatic waking are ineligible.
Common admission and canonical hydration validate this boundary; a direct
execution-map update cannot bypass it. The hive issues eligible free presence
in one finite initialization turn and its existing strategic review, never a
new per-unit retry stream. Issuance creates no body, position, route or resources,
and replaces neither a current purpose nor a retained suspended continuation.
The ordinary scout/operation policy may subsequently replace presence through
the exact shared lifecycle; passive execution cannot authorize its successor.

Scout patrol retains one `ScoutPatrolJourney` semantic destination and monotonic
goal revision under its exact actor-owned execution in `StrategicPlanState`.
Independent HOT body observations never recompute that destination. Motion and
arrival capture its original goal revision, execution, physical epoch and HOT
scope; common inspection must establish actual arrival before the scout owner
advances the goal, without writing HOT `ActorLocation`. Repeated coordinates
cannot revive an earlier goal's actuator. Departure retains the goal and common
actual position, not a separate scout pose/cursor. Once common physical custody
is positively released and presentation is closed, the existing COLD patrol
cadence validates a bounded legal leg from that actual support to the same goal
through shared hive ground knowledge. A blocked or unknown leg retains its goal
and waits on that existing schedule, never manufactures a traversable edge.
Shared knowledge supplies surveyed terrain and any explicitly retained home
tray; absence of a home supplies no tray. An inactive scout generation grants
no authority; one last journey per declared scout is retained and replaced on
the next exact admission, bounded by the aggregate cap. Snapshot and WAL use
the fresh current schema; there is no legacy position-only receipt decoder.

For field/bakery movement, arrival and service exit, the common physical observer
alone retains supported HOT position. A pose-only family event is not a second
checkpoint or progress owner: bakery goal/exit and field interrupted-transit
receipts are removed from the active format. An unblocked field station requires
only independent body inspection; a held field goal clears under its exact
captured execution, body epoch, HOT scope revision, layout/slot and plant
generation. That receipt changes only the field gate, never pose, yield or
inventory. Navigation retains captured semantic target/scope permission across
its callbacks; changing either invalidates the old actuator. Common inspection
does not settle a prepared resource operation. Its exact effect owner remains
responsible for irreversible-effect confirmation/reconciliation after interruption.

Meal station arrival and supported service exit, and personal movement goal
arrival, follow that same common inspection boundary. Their family receipts carry
captured execution, physical body epoch and presentation scope revision; they
require the independently retained pose and change only semantic activity state.
An intermediate personal service exit is common body evidence, not a second
movement progress event or semantic goal completion. Meal resource confirmation
changes custody/claims and nutrition, never ActorLocation. Prepared or possibly
applied effects keep their separate exact reconciliation owner after retirement.
Confirmed consumption completes the meal immediately; the former post-consumption
RETURN phase and event are absent from the current format and their wire tag is
reserved. Clearance precedes consumption; later travel belongs to activity
selection. The fresh-only schema rejects older bytes rather than restoring that
retired activity path.

First physical creation is not necessarily canonical body epoch 1. Cancelling
a positively never-inserted PREPARED incarnation retires that exact epoch while
preserving the unused first-creation permission. Later ordinary demand allocates
its own current epoch; the common controller validates that complete declaration
before insertion. First-admission history retains the actual attempted epoch and
its separate attempt generation. Saved or inactive evidence must match that exact
attempt, not an assumed epoch 1 or another incarnation. Pending/established history
and empty lookup never issue a new first-creation permission.

Physical unload evidence also declares a body-owned loaded-residency generation,
distinct from physical incarnation and activity execution. The common controller
reserves it durably at insertion and advances it on an exact natural return;
activity changes do not. Its bounded high-water mark survives receipt withdrawal.
Entity metadata, departure receipt and saved marker carry that same declaration.
A completed write of an earlier residency cannot acknowledge a later identical
unload. Beginning a vanilla return read revokes departure eligibility before
loading; a duplicate old callback cannot clear that fence. Missing generations
are unsupported evidence, never zero/default permission. Persisted older body
data may be naturally inspected on restart under the ordinary identity/firewall
checks, but cannot prove absence of a newer residency for no-load advancement.

Physical death is a common-body observation carrying its exact physical epoch,
canonical baseline and explicitly captured optional full execution declaration.
Scene or ambient membership never supplies physical identity or permission to
record death. The actual listener validates the indexed object, UUID, declared
kind and current loaded residency against durable common-body history. A
positively identified fatality may resolve contradictory living departure
receipts; those same receipts still prohibit ordinary actuation. An airborne
fatality may explicitly lack an observed supporting surface: retain the last
known supported pose, never invent a floor or award route arrival.

The body owner atomically records death and retires the physical incarnation.
Exact employment termination and process-scope quiescence belong to that same
reference-closed update: an active contract cannot briefly name a dead employee,
and a prepared/HOT scope cannot briefly contradict its owner's casualty outcome.
The institution, registered work capability and coordinated scene behavior supply those domain consequences;
the common body owner does not inspect a job stage. Resource/effect settlement
follow-ups are planned against the resulting valid state, not a pre-death image.
Registered domain consequence and process-follow-up ports retain the distinct
job, employment, cohort and physical-effect semantics; generic body policy
cannot inspect their concrete stages. A consequence port cannot replace body
position or physical recovery authority. Death does not fabricate cancellation
of a possibly applied effect or authorize a substitute body. Coordinated owners
retain their exact casualty history and acknowledge surviving/terminal outcomes;
fresh physical admission includes living participants only, without re-admitting
the original dead roster as a prerequisite for COLD continuation.

A retained work owner's death acknowledgement does not depend on an active
scene. The common lifecycle dispatches its exact current and suspended execution
references (at most two), never discovers work from a roster or presentation.
Every continuation-capable registration must declare its typed death port;
terminal owners may declare the same port to settle independently of a scene.
An acknowledgement binds the original immutable state and full execution key
and explicitly chooses retained causal ownership or exact execution retirement.
The common lifecycle alone commits that retirement. Missing continuation ports
reject composition. Scope quiescence and owner
acknowledgement are prepared against the same valid immutable basis and committed
together: do not construct a DRAINING scope with an unacknowledged active owner
as an intermediate aggregate. Duplicate component contributions fail before
mutation rather than silently selecting the last writer.
An owner may explicitly acknowledge terminal retirement of its entire current
cohort when a casualty closes a coordinated purpose. That acknowledgement carries
the complete original execution group, including the casualty, under the same
nominal owner and activity kind. Common lifecycle validates every exact current
generation/reference and retires that declared group atomically with the owner
outcome; it does not discover participants or retire an unrelated successor.
For homeward hive movement, casualty removes only its return cursor, retaining
the original expedition roster and every surviving cursor. The parent completes
only when all remaining survivors are home (or none remain); no casualty awards
arrival, replays movement or leaves executable authority under a terminal parent.
The owner freezes its labour and retains its exact cargo/effect
obligations; the physical owner alone commits fatality and body retirement.
Prepared owner updates cannot write actor positions, physical recovery or common
execution authority. Owner preparation and physical death remain one durable
transaction, not intermediate WAL events. Production pre-effect refund and
possibly-applied transformation settlement remain separate process responsibilities.
Cancelling an unbegun meal releases its exact claim without spending or moving
the source stock. Its process owner also cancels the original generation-scoped
due action in the death transaction. The pre-death record supplies only that
retained ID; consequence decisions read the accepted post-death state. A missing
meal after cancellation does not license an old timer to discover a successor.
This unbegun cancellation cannot discard an already carried portion or a prepared
physical step. The food owner retires that meal execution and moves only its
resource references and original physical fence into a separate bounded
`ResidentMealResourceObligation`, one per exact deceased resident in
`HumanPopulation`. It retains the former execution and physical body identities,
canonical pre-effect custody, exact portion allocation and retirement tick, but
no route, assignment, wait loop, nutrition award or permission to act. Ordinary
population changes and snapshot recovery preserve that obligation independently
of runnable meals. Fatality itself proves neither consumption nor a drop or
destruction; only an exact resource-owner reconciliation may settle it. Old
movement/eating callbacks cannot reuse it as live activity authority.
The food owner's pending-container port continues to expose a retired prepared
TAKE until that exact source effect is reconciled; removing a runnable meal
cannot release its container write/handoff fence. Actor stack bindings validate
the common admitted body, never scene or ambient membership. For an exact
deceased actor with retained common body retirement, old bindings remain only
last resource-layout evidence. They grant no actuation or resource receipt.
The food owner admits `ResidentMealResourceEffectObserved` only against the
retained exact body, original execution and original prepared step. A proved
unapplied TAKE releases the source allocation without moving stock; a proved
applied TAKE transfers stock and retains a separate carried-portion obligation;
proved prior consumption retires that portion without feeding a deceased actor.
No outcome may update routes, actor position, execution authority or resident
clocks. The physical producer observes the positively identified indexed fatal
body before Vanilla loot/removal, with the source's original epoch and actual
before/after layouts. Empty lookup or an empty corpse after loot is not such
evidence. Missing or ambiguous observations preserve the local obligation.
Common fatality invokes closed resource-owner hooks, not concrete food phases
or equipment rules; post-retirement receipts run only after accepted death.
Carried-resource drop/destruction and restart settlement need their own exact
evidence; this effect receipt is not permission to invent either outcome.

The separate food-owner `ResidentMealPortionDispositionObserved` addresses an
actor-held retired portion by its exact body, original execution and pocket
binding epoch. Positive absence in the indexed dying body BEFORE loot may
account a missing portion without nutrition; an empty corpse/lookup cannot.
A positively held matching portion may leave that pocket as one actual world
drop, retaining its lots and economic owner while releasing the obsolete meal
allocation. The shared stock ledger validates the exact whole actor account and
world carrier, not food or death policy. Neither outcome writes actor position,
execution or nutrition. The already durable retired obligation precedes the
drop effect. Its physical carrier retains the complete typed receipt so a
naturally loaded exact saved drop can close a death-before-receipt gap; missing,
altered, foreign or unsaved evidence retains local reconciliation and never
replays insertion. Ordinary resource observation handles unresolved portions,
not a per-resident scheduled retry or reconstruction campaign.

Physical inspection enters the common body controller through
`ActorBodyInspected`, independently from a field/bakery cargo-reconciliation
receipt. Its producer explicitly declares INDEXED_LIVING or SAVED_DEPARTURE
under stable wire tags. Both validate the complete body declaration, current
residency, canonical baseline and captured optional full execution. Only an
already admitted RUNNING or AMBIGUOUS incarnation can be inspected; inspection
cannot create an unstarted body. INDEXED_LIVING additionally validates the exact
indexed object and may confirm loaded physical eligibility. SAVED_DEPARTURE
instead requires its exact unload, entity write, storage sync and unrevoked read
fence with no indexed body or pending insertion. It records classified actual pose/health
but grants no loaded actuation and does not clear physical ambiguity. Neither
changes jobs, nutrition, inventory or semantic arrival. A living family recovery
requires the independently confirmed RUNNING body and matching observed pose,
then resumes its own process/effects. It cannot write physical permission or
actor position as a side effect of a cargo receipt. Rejected or stale common
inspection never authorizes recovery.

Scene/ambient release references those already canonical observed pose/health
facts and closes only its process/presentation scope. A registered family can
validate its legal release checkpoint but cannot substitute a route cursor,
formation target or historical scene pose for the common observation. Retained
topology still determines legal semantic progress; observing a body awards none.
`SceneLease` stores explicit participant identities, semantic process/cargo
anchors and recovery obligations, never a participant-position map. A bounded
read view resolves those explicit participants against `ActorLocation`; missing
actors fail closed. Scene/WAL/snapshot codecs do not serialize a duplicate pose.
Formation/cursor values are semantic targets/checkpoints, not another physical
location to prefer over the common observation. Observed bakery/production and
other family movement records canonical position and its own semantic progress
atomically, without rewriting the scene to keep two pose stores synchronized.
Saved physical custody is released separately by the common controller after
pending hand/effect scopes settle. Exact positive saved-absence evidence may
resolve an ambiguous body incarnation and retire it in one atomic update without
publishing a RUNNING intermediate. This does not resolve resource ambiguity.
Keep common departure evidence until exact adoption retires it; closing a scene
alone cannot erase the only proof required by a rejected or interrupted unload.
If the unload callback was lost, synchronized no-load entity census plus its
current stamped column snapshot may supply that physical evidence. The common
body controller validates exact UUID/kind/epoch/residency, supported serialized
pose, hands, admission history and no indexed/pending return before retaining
the same body-owned receipt. Scene coordination can require a complete group or
cargo proof but cannot publish a substitute scene-only actor receipt.

Ambient presentation records cannot authorize locomotion by their goal label or
revision. The common boundary validates the retained full actor execution and
exact current presentation record, then asks the strategy registered under that
execution's declared kind whether the semantic goal is executable. Every adopted
strategy explicitly supplies this policy; scene-only work grants no ambient
fallback permission. Deferred movement retains the original execution and goal
witness, never looks up a successor to reauthorize it. Physical join/inspection
may quiesce obsolete actuation, but cannot cancel a valid current route merely
because an activity or presentation boundary changed.

Lower physical path providers require an opaque permission minted by the shared
goal navigator from that original capture. Deferred movement and path retries
retain it and revalidate before actuation; neither a provider nor an activity
may mint a replacement from a successor lookup. A newly validated same-leg
request may refresh its witness without resetting its physical progress clock.
Absence of a capture is not permission for a declared managed body. Raw
unmodeled navigation fixtures grant no canonical actor authority.

The world develops without the player. Settlements, the hive, people and
resources retain their identities and history. On approaching, the player sees
current activity and can intervene through ordinary Minecraft actions. Leaving,
returning and restarting do not themselves create resources, reset work or undo
confirmed consequences.

This promises continuity and causality, not an invisible tick-for-tick Minecraft
world. COLD does not simulate every collision, projectile or block update, read
unloaded chunks, run arbitrary unattended mod machinery, or advance while the
server is stopped. No-force-loading and normal Minecraft loading/ticking rules
remain binding. Graybox placeholders must still make real processes readable.

## 0. One world, independent execution dimensions

### Settlement management and operation commitments — accepted 2026-10-02

Settlement management owns goal arbitration, not actor motion, job stages or
nutrition. It uses the existing exact `DecisionAuthority`, strategic objectives,
tasks and operation owners; there is no parallel persisted order/worker queue.
The active implementation is main-alone in the continuity-named checkout.

`SettlementManagement` depends on registered `SettlementOperationPlanner` ports
and an immutable `SettlementManagementPolicy`. Profile planners expose bounded
owner-addressed offers with typed targets, priority and utility; requirements
come from `StrategicOperationSpecifications`, the same catalogue used to build
durable tasks. They may name exact pending tasks to replace, never an active
physical operation. Common arbitration checks owner authority and occupied
decision lanes without branching on farmer, baker, inventory kinds or routes.
Tie-breaking is deterministic and independent of provider invocation order.
A planning hold names its affected lane; route recovery may not globally stop
independent field work.

Current profile providers cover food production, ready-field work and preserve
the existing supply-recovery and containment proposal policies. No trade,
expansion or new combat implementation is implied by their extensibility.
Recurring review and existing stock/field/route event wakes use this contour.
An exact field opportunity uses the same management lane admission; it retains
its own field-specific readiness and delivery-capacity preconditions.

`SettlementWorkforce` owns shared deterministic candidate selection and checks
availability against `HumanAssignmentProjection`. The projection derives from
retained owners and remains the only work-assignment truth. A temporary meal,
FREE window or activity change does not release a retained work commitment.
The activity coordinator independently chooses the resident's immediate action.

`SettlementCommitmentAdmission` is an injected domain service with registered
facility-view ports, composed explicitly by `SettlementCommitmentComposition`.
Bakery and harvest start reducers require an exact live task/authority,
settlement-owned facility and available unique participants. Station admission
also requires an uncommitted station; area work instead reserves exact current
cell targets and does not exclusively commit the whole farm. Participant
admission alone never proves target/resource/capacity availability.
Owner reducers retain their recipe, field,
finance and physical-admission checks. Actual resource reservation/transfers stay
in the existing inventory/claim ledger; do not duplicate those balances inside
management. The engine atomically commits task/job/resource changes under the
existing command/event transaction; terminal owner outcomes retire objectives
and authority commitments through the existing lifecycle.

`settlement_management <settlement-id>` is read-only operator evidence: current
offers, priorities/requirements, lane admission, selected proposal, scoped holds,
pending replacements and retained commitment IDs. It derives the same policy
as execution and never commits a decision or claims a historical explanation.

Extension rule: add a concrete planner and owner execution capabilities in the
closed composition, declare typed requirements and facility/participant claims,
and reuse the shared admission/accounting and activity/navigation mechanisms.
Do not add family dispatch to the arbiter or a second resource/roster store.
The current two decision lanes remain the existing bounded policy, not a promise
of arbitrary simultaneous future armies, construction fronts or multiple farms.
New concurrent scopes require an explicit ownership/lane contract, not guessed
IDs or weakened exclusivity.

### Participant capabilities and shared execution coordination

One actor execution coordinator owns exclusive execution admission and the
common authority-transfer protocol. Activity selection remains with need and
schedule policy; job progress, inventory effects and safe-stop semantics remain
with each registered activity owner. Family-specific bakery/harvest stages must
not be inspected by the coordinator. Owners expose typed checkpoint strategies
under explicit assignment keys in a closed registry; missing, duplicate or
mismatched registrations fail closed. Results bind the exact assignment and
immutable state revision/authority context and cannot be reused after a change.
A ready checkpoint authorizes a transition attempt, not concurrent execution;
the request to interrupt is computed independently from need/schedule and a
feasible successor opportunity. It must not query an admission result that is
itself waiting for the current scene to release: that circular dependency would
prevent a hungry HOT worker from ever asking its owner to yield. Owner readiness
continues to fence unfinished physical effects; requesting food grants no meal
or simultaneous execution. Hunger without an executable food opportunity does
not make a food-producing worker abandon its task.
Schedule windows rank activities rather than granting or revoking execution:
ordinary work outranks idle in both WORK and FREE, at lower priority in FREE;
available food relief outranks work in either window. FREE alone does not request
yield, prohibit a new assignment or stop a retained cargo delivery. The minimal
population is hunger/work/idle; sleep or recreation must enter as actual competing
activities, not a fabricated idle obligation. Existing family checkpoints,
pending-effect fences and cargo custody still govern interruption.
The actual transfer closes the old authority and admits the new one atomically
using observed body evidence. Historical handoff coordinates do not determine
whether a resident may take new work. Recovery uses the same durable jobs,
orders and leases, not a duplicate activity queue or inferred owner.

HOT/COLD is shorthand for execution strategies over one canonical process.
For the smallest affected actor, resource, container or spatial front, distinguish:

| Dimension | Meaning | What it does not imply |
| --- | --- | --- |
| Presentation demand | Detailed current activity is required for an observer. | Permission to start work, grant custody or replay its history. |
| Physical interaction eligibility | Minecraft can currently affect the subject. | A viewer exists or the whole settlement must execute physically. |
| Execution authority | One current owner/epoch may advance the affected scope. | Ownership of another actor, container, process or strategic decision. |

The execution strategy follows these facts and the family's capabilities. An
off-screen active hopper can retain warehouse custody while an unrelated worker
advances in COLD. Absence of viewers never proves absence of physical authority.
No additional HOT/WARM/COLD state hierarchy is required to express this model.

An actor, facility and resource owner outlive the jobs and scenes referring to
them. A process owns its semantic progress; its HOT and COLD drivers provide
different evidence for the same allowed transitions. Scene infrastructure owns
only bounded execution coordination and lease lifecycle. Minecraft is a source
of real observations, including facts that invalidate the intended next step.

## 1. Shared semantics, different physical detail

Every family declares its comparison contract before implementation acceptance:

| Boundary | Required comparison |
| --- | --- |
| Identity and accounting | Exact actors, ownership, quantities, allocations, custody and once-only effects; no tolerance. |
| Process continuity | Exact goal, commitments, completed stages and retained unfinished work at hand-off; no second cursor. |
| Quiet production | Same labor norm, inputs and outputs under equal conditions; elapsed-time differences require declared bounded navigation/scheduling causes. |
| Travel | Same semantic destination, legal retained route/checkpoints and known obstacles; local physical trajectories need not match. |
| Combat | Same legal weapons, defense, tactical constraints and known terrain semantics; calibrated success, loss and duration distributions, not identical hits. |
| Recovery | Exact confirmed consequences and exclusive custody; explicitly classified in-flight and ambiguous effects. |

For a fixed canonical input stream, replay remains deterministic. HOT physics
supplies additional inputs, so full HOT/COLD world digests need not match.

COLD may integrate an interval of labor or travel up to the next causal boundary
instead of reproducing every Minecraft tick. It must preserve exact retained
work, legal topology/checkpoints and the reconstructible current position. It
may not cross a competing due action, interaction, ownership change, known
obstruction or mandatory stage without evaluating that event in canonical order.
Existing cell-level progress remains valid where the cell is a semantic unit;
this permission neither introduces a second cursor nor erases required cells.
The HOT navigation clock remains independent of semantic scheduling cadence:
ordinary movement continues until observed arrival, interruption or obstruction.

For ordinary off-screen travel, retain one canonical movement order with its
goal, bounded legal route/segment, departure or checkpoint instant, declared
travel rate and authority epoch. Derive the as-of supported body from that
order; schedule the earliest arrival or other causal boundary rather than a
durable action for each traversed support. A newly known obstruction or
competing action invalidates the affected interval before its consequence is
committed. Player demand must materialize the derived body at the hand-off
instant, not the departure body or an unobserved future arrival. Recovery
reconstructs the same order, due boundary and as-of position. This is a
movement execution policy, not permission to approximate identity, custody,
work outcomes or combat effects.

Activities issue typed movement goals and consume navigation outcomes; they
do not own locomotion or an automatic return journey. An activity completes
on its own confirmed effect (for eating, consumption), while shared service
access is held only for physical occupancy and released on witnessed clearance.
For meals, a supported observed position outside the service boundary permits
consumption of the retained portion. Reaching a preferred clearance/parking
destination is not an additional eating prerequisite. HOT and COLD use this same
boundary predicate; neither clearance nor arrival itself consumes food. Further
parking is independent activity/movement responsibility.
The next activity may issue its own goal from the actor's actual position.

Service exit is a bounded region of supported legal stations outside the
access boundary, not one retained parking coordinate. Geometry enumerates the
region; the common navigator selects a reachable station, with HOT additionally
checking current physical availability. Do not precompute a separate route for
every exit merely to enumerate HOT goals. Temporary waiting buffers are not
permanent IDLE parking: generic turnover can move an eligible idle actor outside
all nearby temporary service areas. Profession or ordinary GUARD presentation
does not by itself prohibit this yield; an actual assignment's registered
capability, pending effects and custody constraints still govern interruption.

Waiting for service never pins a visitor at its remote work/source position or
at the last shared ingress cell. HOT visitors use the common navigator to reach
distinct rebuildable targets in the declared waiting buffer, outside both the
exclusive boundary and the immediate egress. These local targets do not replace
the retained work goal, complete an activity or transfer resources. Loss of
body/execution authority invalidates the local reservation. A transient pedestrian
obstruction reaches the navigator's common courtesy protocol; it is not a
preflight NO_PATH verdict. Service permission fences entry, not the whole journey.
Internal transport admission allows one outstanding batch per source account,
receiving container and commodity. Replenishment accumulates while that batch
travels; another commodity or flow is independent and partial batches remain
legal. This is serialized planner backpressure, not an inventory/service lock
or a new replay constraint on already accepted shipments.

An unloaded ambient body may release from its exact durable departure receipt,
including its observed position and health. The original admission anchor is
not an equality requirement for semantic-goal movement. The owner protocol must
still accept the release, unresolved physical food hands/effects must not be
silently discarded, and the exact inactive fence precedes canonical release.
Keep the unload receipt until exact successor adoption retires it; absence,
elapsed time or a last-observed cache is not release evidence.

Known pedestrian surface lookup uses a rebuildable immutable chunk index:
one sparse chunk directory and a direct 16x16 column table per present chunk.
Runtime field-work admission and alternate-target discovery use the shared
cooperative route planner. An unfinished query is PLANNING, not NO_PATH;
alternate candidates cannot fan out synchronous searches in one server tick.
Deterministic reducer validation remains separate from deferred runtime planning.
An accepted movement/admission event carries bounded route evidence and the
exact current execution declaration. Its reducer validates departure, legal
destination, supported edges, current ownership/custody and service permission;
it does not rediscover a preferred route or require a volatile planner cache.
An absent or unfinished diagnostic result cannot enqueue a search and cannot
be presented as NO_PATH. Geometry cache invalidation follows physical footprint
changes, not inventory contents, storage policy/status metadata or crop age.
Known geometry now declares a bounded volatile view lineage and immutable regional
revisions. Different facility permissions, field overlays and witnessed departure
columns are distinct scopes, never discovered by matching an apparent route.
Sparse obstacle/support differences update only their affected 16x16 regions.
Component cache keys include scope, regional revision and world bounds. A search
retains every surveyed region, including branches supporting NO_PATH or UNKNOWN,
not merely the positive route. Changed surveyed dependencies cancel that exact
request; unchanged pending searches keep their work but rebase onto the new
immutable geometry before any future expansion. Unchanged completed results and
regional components survive a remote change without another survey/search.
Replacing a volatile request address notifies its old exact waiter; current
results/waits use the replacement address. Read-only peek neither rebases nor
surveys/enqueues; it may expose only compatible retained evidence. Result,
dependency, component and scope caches have independent safety bounds. Hydration
starts a fresh knowledge epoch; accepted durable route proofs still validate
without a cache. A provider without regional declarations invalidates
conservatively. This is source/runtime-planner adoption, not measured live TPS
improvement or native/player acceptance.
Terminal destroyed-container retirement removes its physical obstacle.
Current source adoption: field admission retains selected field/storage routes;
field target/storage replacement and COLD goal movement retain routes and exact
UAE declarations. Admission acquires its new execution through the one vacancy
coordinator, without searching again. Scheduler service eligibility reads only
retained route evidence; HOT field and bakery hints use cooperative queries.
Bakery COLD movement, input reallocation and output replacement likewise carry
accepted evidence. Other synchronous consumers remain adoption debt, not blanket
runtime conformance. This field-event grammar requires fresh schema275 worlds;
the live R108 deployment still uses schema274 until explicitly replaced.

Bakery stock/demand/staffing assessment uses available owned warehouse contents
and capacity without navigation. Executable admission separately asks cooperative
source/output access, defers PLANNING without calling it absence or missing money,
and retains the bounded warehouse access proof in ProductionStarted. Replay
validates exact selected warehouse roles, filters, current geometry and capacity;
input removal frees output space only when input and output share that warehouse.
No second warehouse ranking or route query is allowed in the start reducer.
Public production cannot emit a pre-start finance block: it has no invoice;
retained commercial jobs keep their existing exact contract/reservation checks.
Pending company access likewise defers, rather than throwing on an absent batch.
The production start, market retry and invoking strategic continuations declare
recovery of their addressed calculation waits. A decoded envelope lacking access
is not admissible as new bakery work. Actual worker motion, custody and resource
effects still belong to their existing registered owners, not this access proof.

Extraction work admission also retains selected tool/source/storage routes.
Its worker/tool/source and receiving-capacity checks validate the declared
decision, not a second opportunity or priority ranking. The shared worker
admission boundary checks structural eligibility without calling opportunity
ports; the producer owns priority/needs selection and the activity owner still
governs execution/interruption. Source, alternate-source and replacement-storage
continuations carry an exhaustive typed selected successor, exact execution and
departure/access route, or an explicit Finished decision justified by current
mandate/depletion facts. A planning miss cannot manufacture completion.
Infrastructure observations invalidate only their exact unsupported goal/retained
route, without pathfinding or selecting another source in the reducer. The
existing continuation wake then lets the producer plan that successor. Mining
uses the shared public/declared-storage journey geometry throughout admission,
continuation and the registered movement provider. Development/area expansion
retain a bounded set of declared-departure access routes; their reducers validate
the selected adjacent component or permitted terrace, current material samples,
protection, mandate and limits without re-proposing. Shared geometric validation
does not re-rank candidates. A valid observed source change commits independently
of future planning; the exact site review awaits unfinished calculations and
restores that wait after recovery. Other synchronous consumers remain open
adoption debt; shared regional invalidation is adopted above.

An unavailable old warehouse cannot authorize movement/delivery against its
old address while a replacement is being calculated, nor hold that replacement
on the old access queue. Exact UNRESOLVED physical container custody excludes
canonical stock/capacity use through shared storage availability; it does not
erase ownership, stock, pending effects or the physical epoch.

Shared resource-source discovery uses declared warehouse roles/filters and
explicit exact-stack or fungible-lot custody. Medical treatment retains its
selected supply container through WAL/snapshot recovery; physical consumption
targets that container's current exact stack, never the default depot or a
replacement chosen during replay. Unavailable physical custody holds the effect
locally; it does not grant consumption permission. Other medical interference
and equipment/service adoption remain open, not implied by this source cut.
Atomic COLD demographic consumption retains an explicit Exact or Fungible
selection on the existing inventory/ledger, checks the chosen endpoint and
current unreserved quantity without rediscovery, and publishes the sink with
its birth admission. A live, unresolved or prepared physical container owner
fences this COLD sink. Spent input identity remains historical evidence, not
a required live resource link after the committed consumption.

Meal admission retains its exact source account, portion lots, carrying slot
and bounded station-to-clearance route. The reducer validates those current
facts and the selected free service destination, not a new food/source/parking
ranking or path query. Portable food has no fictitious warehouse access proof.
Queue clearance readiness reads geometry, occupancy and retained results only:
absent calculation evidence admits the actual owner planner, never movement;
retained NO_PATH parks the addressed resident until a relevant change.
The producer serializes cooperative candidate queries; PLANNING/unknown/safety
deferral cannot become food absence, work transition or a physical effect.
Its exact activity continuation restores the derived calculation wait after
restart. Resource confirmation can create a supported semantic clearance goal
without route search; the shared movement producer owns the subsequent leg.
Meal service/exit legs use cooperative planning; exit diagnostics read retained
evidence only. Shared ServiceAreaDestinations first considers exact connected
local escape proofs inside the existing bounded local navigation envelope.
These derive only from current known supports, clear body volumes and step
headroom; they neither invoke a global planner nor authorize movement. Physical,
passage and destination eligibility precede any cooperative candidate request.
When no local candidate qualifies, the wider search remains serial/cooperative:
an unfinished candidate defers that search and exposes its actual status rather
than claiming no safe position. Native path/actuation, exact UAE permission and
current destination occupancy remain their existing owners. No second route
engine, physical teleport or inferred task completion is introduced.
Activity queue admission uses the registered interruption owner's read-only
`mayAttempt` port, not its successor-world/event builder. The movement owner
checks the exact current execution, temporal fence, physical scope and required
service clearance; activity policy considers economic food availability at that
retained checkpoint without cancelling travel or admitting a meal. Ordinary
meal admission still forbids a retained movement. Only the real activity plan
builds and validates the interruption plus following food/work transition.
Queue turnover checks likewise do not choose a destination or start a search;
an idle obstruction cannot be parked just because a possible meal's clearance
has not been calculated. Actual destination calculation retains its cooperative
wait under the same continuation. The scheduler orders currently READY actions
deterministically, not all unfinished tasks globally. The selected exact current
generation and owner admission are rechecked before commit; older independent
WAITING/CHECKING tasks do not fence it. Addressed wakes and bounded independent
audits recover missed derived signals. Domain dependencies and sequential WAL
durability remain mandatory; a ready-set entry is never execution authority.
Temporary service footprints have one latest derived surface index, keyed by
declarations, current geometry knowledge and resident population. It preserves
sorted-first overlap semantics and refreshes after geometry/declaration/population
changes or recovery, never retaining actor positions, resources or permits.
This footprint-index cut alone does not establish measured runtime speedup or
adoption by every caller; shared regional planner invalidation is specified above.

A COLD route hold records the producer's terminal calculation status and detail,
exact departure, goal revision, UAE and continuation. PLANNING/FOUND are not
refusals. Replay checks those current bindings without a second negative search;
the record is not a theorem that no route exists in the world. A calculation
refusal remains reconsiderable through cooperative planning, including after
restart or changed geometry. It neither credits a crop nor moves a body. A
valid arrival at an already occupied goal may clear that retained route hold
without inventing movement or work. Physical support/capability observations
retain their separate exact clearance requirements.

The retired blocked-prefix continuation/path-plan clearance has no remaining
producer: current cell exclusion owns its own no-effect receipt, and the next
goal belongs to navigation. Its command/event/codec and synchronous helper are
removed; wire tag7 is retired, not reused. HOT clears a goal block through actual
supported arrival, not a plan-only assertion. Shared spatially scoped cache
invalidation is adopted above; other resource/work consumers remain explicit debt.
If an advance fails after earlier due transactions were committed, quarantine
diagnostics use at least the last committed instant. The failed action remains
unconsumed; an incident cannot append behind the durable WAL head.

### R218 cooperative persistence and generated geology (accepted, adoption in progress)

An ordinary server turn may retain one immutable prepared canonical transaction
while its exact WAL prefix awaits a force receipt. Neither state, revision,
command receipt nor schedule consumption is published before that confirmation.
`Pending(DURABILITY)` means this exact command was admitted; `Pending(PREDECESSOR)`
means it was not admitted and its producer must retry from current facts. Neither
is `Accepted` or a domain rejection. Physical effects and owner-journal retirement
remain behind successful publication. Protocol closure precedes owner aftermath;
ephemeral callbacks are bounded and do not replace durable owner recovery.
The single canonical revision chain stays ordered; Minecraft's independent work
can continue without joining ordinary-turn WAL I/O. Explicit save/shutdown and
non-replayable native callback boundaries may drain predecessors before reading
their state. This is not a promise of zero blocking I/O in all native callbacks.

Independent immutable worksite windows share one turn read/write allowance and a
bounded in-flight count. Pending durability withholds that window, not another
already-durable one. Viewer proximity prioritizes both preparation and completion;
spectator demand does not confer interaction custody. Every effect revalidates
its exact current owner, generation and preimage after its own fence.

Initial natural geology belongs to chunk generation and its immutable native
baseline attachment, not to a later simulation replay. The graybox content provider
reuses the initial finite geology declaration and writes only its bounded chunk;
it neither mines, grants resources nor reads a mutable economic runtime. The
generic baseline carries provider/configuration/seed and actual placed block
states. A worksite family interprets that fact through its explicit capability;
mutation/effect journals always override generation history. Infrastructure,
excavation and player changes retain their existing effect/recovery owners.
Natural blocks must never regenerate on visits or restarts. Other terrain mods
require an explicit compatible generation/survey adapter; a flat graybox plan is
not authority to overwrite arbitrary caves, liquids or modded terrain.

The common ground provider composes road/local/natural support, including every
declared facility ingress and work/service station at its authored floor datum.
Knowing a station's support does not grant passage permission or clear witnessed
physical damage. Activities do not own terrain indices. Bootstrap/topology changes invalidate the relevant
cached view. The index changes lookup cost, not authority, geometry semantics,
physical collision checks or persistence/recovery guarantees.

A retained failed route is not an inventory-effect conflict or proof of a
permanent obstruction. The exclusive successor provider revalidates the current
goal against its current authoritative geometry. COLD may retire a bakery's
ROUTE_BLOCKED only while committing its exact validated successor step with no
HOT/scene authority or pending physical effect; planning alone never clears the
receipt. A known obstruction still prevents that step. HOT may clear the same
route block on witnessed arrival or successful current navigation. Source/hand,
machine, destination and ambiguous-effect blocks retain their separate physical
reconciliation requirements and are never erased by route retry.

Composed inventories retain independent physical-member identities, ownership,
filter policies and custody; a shared menu is not a second resource aggregate.
Its provider supplies the exact ordered members and slot mapping at admission.
Every member of one player action is fenced before the physical effect; all
postimages form one durable witness and one atomic canonical transition. A stale
or unavailable member cannot partially commit the other members. Recovery uses
the retained membership, not a reconstructed adjacent-container guess. Joining
or splitting a double chest does not recreate or retitle resources. Destroying
one half uses the existing causal drop/Ground protocol only for that half.
Ordinary destruction of a current reference chest durably witnesses the exact
old provider and custody/recovery epochs before Vanilla disperses its slots.
Actual drops move both fungible resources and exact tools to their observed
world carriers; no disappearance or nearby item can substitute for that cause.
Once old stock/bindings and physical custody are closed, the fixed incarnation
becomes terminal RETIRED with a recovery tombstone. Its former coordinate may
admit a new declared incarnation, and its historical record no longer blocks
chunk presentation. Unwitnessed provider loss remains a local conflict. Exact
tool drops do not imply automatic COLD ground pickup. Territorial chest
admission includes explicitly declared extraction worksite land as well as the
residential perimeter; ambiguous territorial ownership remains unavailable.
Graceful recovery does not imply atomicity across independent Vanilla player,
chunk and canonical saves under an abrupt process crash.

Storage admission accounts for both present inventory and retained incoming
output commitments. Once a process removes its input from storage, its durable
owner supplies the kind, quantity and destination of the pending output; new
slot reservations and unrelated incoming shipments may not consume that space.
The shared storage budget does not inspect bakery phases, field progress or
recipes. Process-specific providers declare demands at the composition root;
the common algorithm only combines explicit owner/container/resource/quantity
values. The view is rebuilt from durable owner state, not a second mutable ledger.
Output delivery excludes only its exact declared owner's demand, then replaces
that commitment with actual stock in the same canonical transition. Foreign or
missing completion owners fail closed. Recipe admission may account for stored
input replacement rather than requiring an extra slot for an equal-size output.
Previously granted field slots and prepared physical writes are never silently
revoked to recover capacity. Pre-existing overcommit remains a visible hold:
recovery requires an ordinary resource withdrawal or an explicit owner-safe
capacity-release transition; no deletion, enlarged storage or fabricated receipt.

Container diagnostics distinguish canonical stock/capacity from physical stack
bindings. Missing bindings in COLD do not mean missing stock or an empty chest.
Report packed fungible slots, exact occupied slots, outstanding reservations
and remaining capacity from the same inventory budget used for admission. A
route diagnostic skipped by an authority/effect hold must say NOT_EVALUATED,
not report the absence of a checked obstruction.

### Canonical calendar and visible daylight

Scheduled `dueAt` is an ordering/deadline fact, not the current clock. A delayed
decision uses the kernel-supplied execution `SimInstant`, the same instant at
which its transaction is committed. Current authorization, quote expiry,
new deadlines and follow-up notices use that execution instant; a registered
execution-time planner must not silently discard it or substitute historical
`dueAt`. Elapsed-progress owners retain their explicit interval semantics.
Expired quotes cannot admit new contracts, but expiry never cancels an already
accepted obligation or prevents payment for its actual received goods.

`SimInstant` is monotonic elapsed simulation time. Deadlines, hunger, travel and
work retain that authority; day/night is a derived calendar view, not a second
timer. The isolated pure `SimulationCalendar` maps the committed instant to a
day index and phase using the persisted ruleset's day length. Settlement
schedules may choose different work/free windows, but share that day length and
calendar origin (tick zero is dawn). Neither the calendar nor the schedule
advances the world or selects a resident's activity.

The isolated Minecraft calendar adapter receives an explicit target dimension,
calendar policy and read-only committed-instant source from the composition
root. Only the v3 graybox is bound in production. It installs one read-only
day-time view for both Minecraft level-data aliases, preserving all unrelated
world-data delegation. It projects phase into Minecraft's 24,000-tick day and
eight-day lunar cycle without changing native `gameTime`, Overworld time or
simulating skipped vanilla physics. The full canonical day index remains in
operator diagnostics; the bounded Minecraft value represents the lunar cycle,
not a second absolute elapsed-time counter.

After each canonical turn the adapter sends the reached phase only to players
in the bound dimension, with client autonomous interpolation disabled. Partial
fast-forward, held targets and quarantine cannot display the requested future
instant. Recovery derives the phase from the recovered canonical instant; no
separate calendar snapshot/WAL is needed. Detach restores the original data.
Vanilla sleep and `/time` cannot change this read-only calendar; sleep does not
skip simulation time. `doDaylightCycle` is not its clock owner. An eventual
sleep/time-control gameplay feature must request legal canonical advancement,
not bypass event ordering or rewrite deadlines. Unbound dimensions retain
ordinary Minecraft behavior. Ordinary day/night changes do not interrupt work
mid-effect: the activity coordinator still yields only at a safe checkpoint.

Carried resources are personal custody, not an execution lock. At an owner-declared
safe checkpoint, field/production work may yield while preserving cargo and its
claims. Registered carry providers declare presentation independently of the
activity; the common coordinator cannot branch on a concrete job or resource kind.
Self-care uses a separate explicitly addressed personal inventory slot. Its
witnessed consumption touches only its allocated food account, never suspended
work cargo. Re-admission observes and rebinds retained cargo without reissuing it.
Physical-effect fences remain non-interruptible until their exact receipt settles.
See the portable-resources amendment in `frontier-v3-resident-life-resource-contract.md`.

### Semantic movement and physical navigation

HOT pedestrian courtesy is shared across registered activities, not restricted
to passive presence or one facility. Navigation reports exact physical blockers;
the common controller asks the current capability's `spatialYieldCheckpoint`.
Only that owner knows whether its resource operation or labour can safely move.
Ordinary interruption checkpoints are the conservative default; owners explicitly
declare a different spatial boundary where appropriate. A refused/deferred request
retains an exact reason/dependency and never revokes an occupied service turn.

An admitted courtesy goal is bounded local avoidance within the same UAE execution
and body epoch. It changes no assignment, cargo, work progress or canonical target.
The shared native navigator is its only actuator; ordinary motion, arrival
acknowledgements and HOT scene business actions cannot compete while it runs.
Supported body observations alone update position and release service occupancy.
Its arrival is not meal consumption or work completion. Stale authority, recovery,
handoff or a blocked courtesy path cancels local avoidance; the retained owner
continues from actual position. No schema, durable shadow job or animation replay
is introduced. Reciprocal requests choose one deterministic yielder; yielding
bodies cannot recursively ask other bodies to yield. Probe/active counts are bounded.

Reaching the local refuge is not proof that the requester has passed. The native
courtesy owner retains the exact requester permission, native leg declaration
(stations, hard scope and optional movement order) and the observed blocker
footprint. It keeps the refuge while that current leg's accepted remaining path
or actual requester body still needs the footprint. This inspection performs
no new route search and uses the native provider's existing node bound/centred
body geometry, including the final node until exact goal centring completes.
An accepted detour that no longer uses the footprint can release it immediately.
Command/body-authority retirement releases the local claim without acknowledging
the ordinary job. A missing accepted path is unknown, not successful passage;
only that missing-evidence interval has a finite safety bound. Valid slow motion
uses the navigator's own progress deadline, not a second courtesy duration.
Displacement of the parked body uses the same navigator and does not reset the
missing-evidence interval. Checkpoint refusal, HOT/recovery handoff and effect
fences still revoke courtesy. Restart discards these ephemeral claims and
re-establishes requests from actual traffic; no durable motion/job is added.
Read-only navigation reports distinguish clearing and passage wait. Release by
expiry or changed authority is logged separately from actual passage clearance;
none of these outcomes means consumption, transfer, sale or work completion.

Source checks cover passage policy, actual/remaining native-path footprints,
missing/over-budget evidence, slow motion, changed commands and the registered
execution order. They are not native proof of the exact courier7-12/7-14 incident
or a claim that every live blockade has been resolved.

Passage permission is not a parking permission. A courtesy endpoint must also
be a public, continuation-compatible position; an internal work/resource station
cannot become an idle refuge merely because an escape route may traverse it.
`PedestrianLocalDeparture` owns the shared declared-facility exit from an actual
station for subsequent activities. Consumers may reuse that prefix; they do not
implement their own profession-specific exit geometry. Reciprocal election only
compares participants whose owners currently permit spatial yield.

Route acceptance/replay uses the same actual-facility departure permissions as
planning, not a profession-specific whitelist. Validate the complete geometry;
apply the waiting-approach no-reentry rule to the public continuation after the
private escape. An occupied internal station is not an outdoor waiting start.
The public continuation still cannot re-enter a busy service boundary. Access,
resource receipts and consumption remain separate from permission to leave.

A shipment's service demand names its current transfer endpoint: source while
awaiting load, receiver while carrying. Once loading is acknowledged, a courier
waiting for its cohort cannot retain a completed source-container transaction
merely because its body still stands there. Physical traffic at that source is
handled by the same owner-controlled courtesy protocol, not a stale service claim.

Service clearance distinguishes supported semantic exits from admission to their
occupied body volume. HOT exit selection retains terrain-valid goals occupied
by living pedestrians and delegates those bodies to shared traffic/courtesy;
it cannot erase all goals before that arbitration. Physical terrain, fluids,
hard collisions and exact task bounds remain mandatory. COLD clearance still
excludes actual occupied and committed destinations: it cannot simulate a
physical courtesy acknowledgement or move into another retained body. A HOT
exit goal is not a reservation, consumption receipt or permission to intersect.

For goal-migrated pedestrians, the task's hard spatial/capability restrictions
are distinct from a preliminary known-route hint. A shared HOT route follower
owns local segmentation and Minecraft candidate acceptance, and only final
observed goal arrival is a semantic outcome. A loaded, dry candidate inside the
true hard scope may detour outside the hint's stripe. Its ephemeral corridor is
derived after acceptance and revalidated when the native path changes. Existing
topology/formation envelopes remain binding where explicitly required. See the
2026-10-01 amendment in `frontier-v3-goal-navigation.md`; the immutable-envelope
wording below does not authorize callers to freeze an advisory route stripe.
Physical-query bounds, unloaded nodes, forbidden scope and unsupported medium
must not be collapsed into an assertion of globally impossible travel. COLD
knowledge, checkpoint/fence and exact execution authority remain unchanged.

Canonical movement retains semantic intent, not a predicted Minecraft
micro-path. Its durable facts are the route/topology identity and revision,
current edge or station, cursor, capability, authority epoch and a typed arrival
contract. A semantic checkpoint names a port, workstation, bounded target region
or other domain station together with its support, clearance and permitted
movement-medium predicates. An exact feet cell is required only when the domain
interaction genuinely has one exact atomic station; it is not the default
meaning of travel arrival.

The registered HOT movement provider owns the ephemeral local trajectory and
ordinary collision/navigation within the hard restrictions of the current
semantic goal/edge. It may step, turn and take a legal bounded detour without
rewriting canonical intent, but it may not leave hard scope, choose another
strategic entrance, skip a cursor, teleport or silently acquire an undeclared
movement capability. Ground, swimming, flying and rail are distinct declared
capabilities. In particular, an ordinary ground route either proves a dry
supported passage or returns a typed blocked result; Vanilla entering water does
not retroactively grant swimming authority or change the checkpoint datum.

The provider reports a typed observation such as in-progress, arrived, blocked
or ambiguous with actual body pose, support, medium and cause. The canonical
cursor advances only from `ARRIVED` satisfying the retained arrival contract.
Raw equality between a predicted `BodyPosition` and a later physical pose is
neither a general arrival rule nor permission to fail a legal route merely
because Vanilla used another valid local cell. Conversely, radius/proximity
alone cannot prove support, clearance, medium or station eligibility. A blocked
or ambiguous result remains local, durable and explainable; it never becomes a
silent stationary body or a whole-world quarantine.

Physical pedestrian pose conversion has one NeoForge observation owner. A body
in actual contact with a naturally loaded dry collision support has nominal
`BodyPosition` immediately above that support, even when the feet are fractional
on farmland or slabs. Unsupported/fluid poses are explicitly distinguished;
they cannot satisfy a supported checkpoint by stale `getOnPos` alone. Physical
handoff, release, departure/rejoin and observation caches use the same conversion,
not independent floor-Y formulas. Entity-save evidence retains that observation
bound to the exact serialized pose; offline recovery validates the witness,
never infers support from a fractional Y or reads unloaded terrain. This is an
observation boundary, not another navigation, actor-position or work authority.

Natural body unload is a physical-custody boundary, not a supported work
checkpoint. Minecraft may stop ticking an airborne body before its final
entity-store callback. The common body owner therefore retains the same
classified actual pose in its departure and exact vanilla save witness; it must
not require a future landing, substitute historical support or award arrival.
Unsupported poses remain unsupported for live task arrival/inspection. After a
proved saved unload, COLD continuation independently establishes the existing
bounded known route and next station under its calibrated provider; unknown or
blocked knowledge remains a hold, not permission to process a resource. Ordinary
NoAI gravity registration belongs to the common physical incarnation and is
independent of ambient/work/meal presentation; native travel and idle gravity
bridges must not integrate the same physical turn twice.

### Body admission is not task arrival

An exact saved body return compares physical identity, incarnation/residence,
observed pose/health and hand custody with its retained departure receipt. It
does not require current collision support before Minecraft indexes the body:
an airborne saved body must be admitted so ordinary gravity can resume. The
existing entity-save pose witness may supply the classified position only while
its exact serialized coordinates still match the loaded body. This neither
grants grounded station arrival nor bypasses normal work/route validation.

A canceled pre-index join withdraws only that exact object's temporary admission,
even if Minecraft has not marked it removed. It cannot evict an incumbent object
with the same UUID, release durable custody, invent a replacement body or award
task completion. Temporary join bookkeeping is not evidence of physical insertion.

### Object lifecycle is independent of the interacting work (accepted 2026-10-02)

An object's autonomous lifecycle must not wait for the worker's job, transport,
meal or return to complete. Keep plant state, work accounting, resource custody
and actor navigation under distinct owners. A work outcome changes the object
through its explicit API; the worker does not become its biological clock.

For fields, `ResourceFieldGrowthProcess` owns one retained clock per prepared
site across GROWING, READY and HARVESTING. The existing calibrated stage cadence
advances each planted cell independently of that cell's batch-accounted flag.
Confirmed replanting joins the next shared biological boundary immediately;
this is a shared cadence, not an exact planting-time-plus-interval timer per cell.
Absent, obstructed or unknown crops do not grow. Pending player effects and
prepared farmer effects fence their exact cells; an unresolved external-world
site hold retains its existing causal boundary.

Accepted job progress and yielded resource custody do not rewind when an already
processed cell matures again. The cell's current-generation availability may
reopen at maturity; this creates neither wheat in hand nor another work receipt.
The job retains its own historical accounting, independently of those current
cell flags. Delivery advances the work epoch while preserving plant age and the
existing clock deadline. A new batch may target already mature plants without
resetting the whole field.

HOT projects current canonical plants and COLD uses the same growth owner.
A retained physical receipt proves its exact sowing/projection effect; further
canonical growth of that same plant does not invalidate the historical effect.
The actual recorded blocks and any paired hand observation still must match.
Only monotonic plant age is allowed, never soil/crop loss, foreign identity or
an unobserved effect. Closing an older receipt does not rewind the current plant.
Boards distinguish growing/ready plants from harvest collected but undelivered.

This changes plant-clock schedule identity. No old test-world queue migration or
implicit startup repair is introduced: use a fresh test world when deploying
this cut. Existing source/event byte grammar remains readable, but replay of
an old world's continuing simulation is not promised across this semantic cut.

### Current-state COLD/HOT presentation handoff (accepted 2026-10-02)

Initial field preparation amendment (accepted 2026-10-06): an unmaterialized
owned footprint retains the explicit accepted current cell image and epoch,
not an age-zero image followed by replay of completed COLD history. A bounded
initial projection batch persists its exact neutral predecessors and retained
targets before touching blocks, then publishes independently observed progress.
Only this replay-safe presentation operation may reconcile a prepared exact
postcondition without attributing the original block write. An unprepared
target-looking block supplies no claim; a third-state/foreign block is never
overwritten. No such reconciliation awards labour, crop yield, custody, money
or a physical resource interaction. SavedData and chunk region saves remain
separate: partial application is inspected against the retained batch, and
missing/regressed completed physical state prevents activation rather than
fabricating completion. Initial work uses count and elapsed safety bounds;
unloaded first-visibility work remains parked until natural load/revisit wake,
with fair progress between normal and priority queues. The field supplies
readiness; the packet gate does not become a field writer or waive that check.
This amendment specifies the target and does not certify deployed evidence.

A naturally loaded physical chunk is not automatically ready to be shown or
to admit new HOT work. Completed COLD history is projected as its current result,
never replayed as physical work. Existing unresolved physical effects retain
their exact recovery owner; they cannot be replaced by a current-looking image.

The read-only handoff coordinator composes owner-supplied current-state checks
against one canonical revision. Field ownership proves current cell conditions,
epoch/layout and absence of pending observation/effect recovery. Resource
ownership proves the actual stock/provenance and pending transfer boundary.
It is not enough that an executor received a turn. Projection and recovery
remain with those existing owners, retain their budgets and never force-load.
The coordinator owns no field, food, inventory mutation or process completion.

Preparation delays initial client chunk transmission as well as new scene
admission. A classified conflict remains presentable for inspection/repair but
cannot authorize HOT execution; readiness and presentation are distinct results.
A resource owner may also report `PRESENTABLE_PENDING` for an existing declared
native container with exact provenance while an independent stock operation is
fenced. This exposes the physical image, including to neighbouring renderer
sections, without confirming stock, replaying an effect or granting HOT authority.
Missing/foreign providers and unfinished physical creation retain WAITING.
Successful initial reconciliation admits that loaded image for presentation.
Later pending field/container operations do not revoke terrain transmission or
require an idle interval at every player's arrival. Natural chunk reload starts
current-state reconciliation again; new work always rechecks its current owners.
A classified structural projection conflict also shows the actual physical
chunk without declaring static completion or authorizing scene work. Read-only
diagnostics distinguish presentation admission from current interaction checks.
Packet batching/acknowledgement counts must include only actually sent chunks.
Deferred nearest chunks cannot starve independently ready neighbours. Current
presentation demand covers the player's tracking view; it is not permission
to perform interaction effects outside the ordinary physical-work radius.
The reference-container owner can prepare/reconcile an out-of-date image under
its existing exact projection fence in that naturally loaded view, even outside
block-ticking range. An unchanged current image creates no new HOT acquisition;
the ordinary drain/release protocol closes temporary projection custody. Merely
showing a chest is neither durable observer presence nor interaction authority.
Once the reference owner has durably prepared a catch-up write, its same loaded
turn writes and independently compares the actual slots/provenance before
confirming that exact projection epoch. Confirmation cannot depend on a later
round-robin visit after the chest may unload. A confirmed resource mutation
emits its witnessed HOT image; it is not permission to repack COLD slots without
a separate prepared projection. An actually confirmed current-process epoch
may drain normally on unload; unseen restart bindings remain fenced.
A complete observed inventory edit is not a HOT-to-COLD handoff. Its canonical
accounting and observed successor checkpoint commit atomically while retaining
the physical owner, authority epoch and exact native slot layout. This applies
to every declared member of a composed menu. Ordinary consecutive clicks must
not depend on a later discovery/reacquisition turn; an acknowledged predecessor
receipt can retire at the next native boundary. Only actual ownership handoff
uses release. Pending durability is not rejection, and an unconfirmed or stale
physical effect never authorizes another edit or a guessed observation.
An exactly retained, canonically acknowledged and physically matching obstacle
is current field state, not a reason to block every other available cell.
An immature plant is likewise not an actionable harvest destination. The field
owner prefers actionable cells and accounts an outstanding immature cell through
an exact no-effect exclusion, without approach, work gesture or yield. HOT
requires its current owned physical cell witness and no pending effect; COLD
requires released physical authority. Both retain the farmer's actual position
and carried resources, and can finish the batch into its ordinary delivery goal.
External plant growth (including bone meal) is an exact world observation, not
a canonical-clock prediction or permission to overwrite physical age. The field
interaction boundary first completes the selected cell's existing accepted growth
projection before vanilla reads its bone-meal predecessor. Unresolved cell work,
foreign ownership or world-change holds reject the action without consuming the
bone meal. A historically lagging physical claim may be reconciled only by a fresh
owned-world observation of strictly increasing plant age within the already
accepted canonical growth target, with unchanged farmland and no pending physical
effect. This acknowledges observed biology, not the cause of an old write; it
cannot change canonical age, batch accounting, inventory or yield. Age beyond the
accepted target still requires the ordinary exact external-growth receipt; loss,
replanting and foreign changes cannot use this recovery. A conflicted harvest's
prepared but physically untouched mature cell may resume only after inspection
of the complete current field with no pending physical witness, the exact worker
at that station and its unchanged bound pre-effect hand. A partially applied crop
or hand effect remains unresolved, never replayable under that inspection.
The field
adapter retains a fenced predecessor and declared higher age, observes the actual
successful block change, commits CROP_GROWN, then acknowledges the physical claim.
The existing bounded loaded-cell observer recovers a previously unrecognised
strictly forward age change against a current owned predecessor; unknown soil,
crop replacement and pending effects are not growth. Consecutive ordinary writes
confirm their exact receipts before the next write, not a later polling timeout.
Plant readiness creates the same registered harvest opportunity as clock growth.
CellId identifies the place, not every crop grown there: current cell
accounted/yielded availability and historical job progress are different facts.
Renewed maturity may reopen the cell for future work but cannot retrospectively
revoke or add yield to an already accepted operation. A retired physical work
witness is not revalidated against the plant's later accounted flag. An actually
pending effect still requires its exact cause, canonical receipt and physical
postcondition before retirement.
If scene admission conflicts before binding an already carried batch, its owner
may atomically restore that binding and resume the exact fenced scene only from
the retained actor/account/lot witness and fresh owned-body/hand inspection.
There must be no pending crop, delivery or hand-projection effect. Use the normal
exact hand-projection reducer within the recovery event; never issue another
stack or replace a foreign/stale binding. Type/count alone is not provenance.
No second plant, job, quantity or physical-custody authority is introduced.

Work amount belongs to the ruleset-owned WorkCatalog, keyed by resource kind and
explicit operation (initially wheat harvest, sow and till-and-sow). ResidentWorkStatistics
derives speed from the declared capability and source-identified multiplicative
ResidentWorkModifiers; it owns neither jobs nor hunger. Navigation owns travel,
not labour timing; retry intervals are not work duration. Exclusion consumes a
scheduler turn, not labour. WorkProgress retains fixed-point completed labour and
one bounded admitted interval, clipped at completion, daily-policy and need boundaries.
The field owner starts/settles that shared clock only at its selected CellId,
with identical HOT/COLD mathematics; physical crop effects require completed labour.
Meals, representation handoff and speed changes settle the old interval; travel,
pause and observer admission cannot earn work. Partial labour stays with that
operation, while selected-target loss/retarget cancels it without transfer to
another cell. Other cell loss preserves it. Saves/WAL record sparse transitions,
not per-tick samples. Speed edits wake the registered owner to reconsider its
continuation; shared coordination never inspects field/production stages.
The original consumer was farmer. Undeployed schema275 now also binds attended
bakery labour through BakeryLabour and its registered production capability.
WorkCatalog declares PRODUCE separately from harvest; the shared clock/statistics
never inspect recipes or family phases. The station retains all ingredient/output
custody and its independent conversion effect. Elapsed labour merely makes that
effect eligible; it cannot consume inputs or award bread. HOT and COLD use the
same bounded canonical-time interval and exact predecessor/execution checks,
settling pauses at meals, day boundaries, physical handoffs, holds and stat edits.
Unattended machine processing remains a separate unsupported capability; no
second clock or guessed oven behaviour is introduced by this adoption.
Schema221 and production-r11 deliberately require a new disposable test world;
no old-world compatibility is promised for this change.
Fresh scene admission rechecks current owners even when the physical chunk
remained loaded throughout demand loss. Recovery of an already retained effect
uses its existing authority and must not depend on that fresh-admission gate.
The opt-in `first_visibility` diagnostic reports owner, reason and proof revision.

At PREPARED ambient admission, an identity/custody-verified retained body that
has yielded execution to COLD is placed at the current declared supported
handoff zone, rather than walking from an obsolete saved pose or overwriting the
new canonical pose. Failed placement restores its original physical position
and support observation. An already HOT body is never reprojected by admission.
This awards no task arrival, crop yield, consumption or resource transfer.

Initial implementation scope is field/farmer/reference resource containers and
the existing ambient body boundary. No claim of adoption by every scene family
or of visual/live acceptance follows from compilation or owner component tests.

### Prepared-body receipt

`PREPARED` freezes the existing ambient authority handoff. The admission policy
declares an ordered, bounded placement zone: the retained body position first,
then explicitly permitted connected waiting surfaces. The physical provider
checks naturally loaded support, collision volume, foreign living bodies and
an actual navigable connection; it cannot force-load, choose a remote fallback,
overlap bodies or relocate a body already executing HOT.

Fresh ambient HOT admission requires common body presence/inspection first, then
a durable `AmbientBodyConfirmed` scope acknowledgement binding actor, physical
body epoch, current lease revision, retained handoff and the already recorded
supported body. A relocated admission additionally retains its selected bounded
PedestrianRouteReceipt; an unchanged exact position has an explicit empty receipt.
Registered placement Strategies validate declared waiting/local scope and that
route's current known geometry, never rerun candidate ranking or path search.
Movement-local alternatives use the common bounded local-access proof builder;
its retained origin may have become unavailable before physical birth. The
placement validator requires known compatible origin and clear bounded connecting
cells/target, not a currently clear historical origin volume. Ordinary route
validation still rejects that blocked origin; this exception grants no walking,
arrival or relocation of an already HOT body.
service alternatives use cooperative route planning. PLANNING/UNKNOWN/SAFETY
defer native admission with a typed diagnostic reason; only terminal NO_PATH
permits trying another service candidate. Scope occupancy carries no placement
route because it is an observation, not a relocation authorization. Snapshot/WAL
replay still requires the independently inspected exact physical body. Physical
birth/insertion remains the common body controller's journal obligation, separate
from this scope receipt. Undeployed fresh-world schema275 rejects older payloads
without the explicit proof field; there is no guessed backward-compatible route.
The scope reduction updates only its lease handoff/activation
and activity-owned admission policy; it cannot write canonical position or confer
physical custody. Forged, stale or out-of-zone evidence fails before mutation.
Placement never awards semantic arrival, consumption or resource transfer.
Registered activity capabilities alone decide how their retained stage resumes;
an unbegun meal TAKE admitted outside its socket retains its claim and returns
to MOVE. A pending physical effect or active consumption cannot be relocated.
Scene-reserved pre-lease bodies remain held for their declared handoff rather
than starting ambient locomotion during that transfer.

Physical service-occupancy changes first use common body inspection, followed by
the same scope acknowledgement with an explicit boundary purpose and body epoch
under the current HOT lease. They wake the existing point's
contenders without completing a meal or creating another queue. A PREPARED
actor with no admitted body cannot hold a phantom turn ahead of an actual HOT
occupant. A denied occupant can leave through a legal waiting route, never a
singleton wait in the socket; an idle occupant uses shared navigation to clear
the point. Service arbitration, placement, locomotion and activity effects have
separate owners. The implemented first placement-zone provider is resident
depot access; other ambient purposes remain explicitly exact-only where no
bounded alternative capability is registered. This is not adoption of every
scene family's admission protocol.

Ordinary topology-owned production/service progress receipts retain the exact
body epoch, execution generation, scope revision and family semantic predecessor.
A scope revision can legitimately be0; its explicit captured declaration and
exact comparison confer authority, not positivity or an inferred default.
Independent common inspection owns HOT pose; semantic cursor/stage receipts
cannot install it. Resource effect settlement remains a separate obligation.

For ordinary production and resident transit, observed departure atomically
retains the exact waiting origin and new spatial revision, without searching,
changing the original semantic topology or awarding work. The actual producer
calculates the unfinished station approach through the cooperative planner;
PLANNING/UNKNOWN_GEOMETRY/SAFETY_LIMIT defer the same obligation, not movement,
arrival, cancellation or NO_PATH. Its registered recovery preview restores the
addressed calculation wait. The COLD event carries the selected bounded
TraversalRejoin; replay validates retained origin/target/revision, current
geometry, exact execution and physical-custody exclusion without searching or
ranking routes. A continued retained approach must match exactly; initial
receipt selection requires cursor0 at the saved origin. The shared
StationApproachNavigation owns this route-proof protocol, not job semantics.
The shared geometry provider interprets
explicit declared facility-station access and physical deltas; moving residents
are not permanent terrain. If known geometry cannot supply an approach, retain
the exact departure origin as a visible non-advancing owner obligation, never
reset work or teleport to the old cursor. COLD checks current execution/body and
spatial predecessor, excludes physical custody and grants no processing credit
for returning to a work station. HOT uses the common navigator under the retained
approach's hard latitude. Service retains the same waiting-origin observation
and exact spatial predecessor without searching; its HOT approach uses the
same cooperative StationApproachNavigation. Admission selects its reagent
from eligible common warehouses, retaining the actual source slot, declared
service station and both bounded topology legs. The start reducer verifies
the selected worker/facility/item/source/initial stage and exact intent shapes,
then validates both route geometries; it does not rerank any candidate or
recompile traversal. The registered scan retains its own schedule identity
while calculation is pending and restores that addressed wait after recovery.
PLANNING/UNKNOWN/SAFETY cannot block the strategic task or acquire a medic/input.
Source-port shape comes from the common closed endpoint provider's immutable
declaredStations; structural hydration does not construct a world or search.
Declaration is not availability or interaction permission: current access,
storage filter, custody and geometry are separately checked at admission.
The shared PedestrianLocalDeparture service exit used by meal navigation also
uses cooperative planning: only NO_PATH tries another declared exit, while
pending/unknown/safety propagates to the owning continuation. The accepted
movement receipt retains the chosen exit path; replay checks geometry without
searching for a preferred exit. There is no competing direct movement owner.
Scope reopening preserves actual position even
before physical unload. Service presentation may drain without completing work,
and a resource receipt cannot install a pose or restart a retired execution.

Logistics retains its original formation/cargo checkpoint and a bounded
versioned approach per displaced member to the same unfinished formation goal.
HOT progress captures the complete execution/body/scope cohort and exact travel
predecessor and requires independent common inspection; it writes no pose.
COLD explicitly declares segment or approach evidence with physical-history
fences, excludes all physical custody/active scope and checks shared known
geometry. An approach awards no route or cargo progress. A delivered cargo
receipt is not permission to start a physically held crew's return journey.
Service input UNKNOWN changes its owning work phase atomically with the effect.
A possibly applied input receipt settles exact custody after death without
reviving BLOCKED work or a retired execution; new takes/retries need the current
living worker at the declared source station. Native retired-body recognition
is read-only evidence, never locomotion authority. Pre-loot capture/disposition
of service-held input is still open; modeled late confirmation is not evidence
that Vanilla retained the item after body removal.

Medical admission assigns the patient and each medic to the owning infirmary's
declared final clinical stations, independent of sorted scene ordinal. A team
must fit those stations before admission; an ingress waypoint is not readiness.
Common inspection owns position and shared navigation pursues the final goal.
Starting a remedy requires the own HOT scope, full current execution/body cohort
and physical final stations, rechecked after the durable-before-effect boundary.
An exact RUNNING/UNKNOWN receipt can settle the retained resource effect after
scope/body retirement without recreating either; a BLOCKED operation cannot
award treatment. A closed registered family strategy supplies participant
permission to the shared exact-consumption algorithm, which does not inspect
medical phases or infer an owner. Retired settlement-wide ration consumption
remains explicitly ineligible. This source adoption is not medical native
acceptance. A HOT waiting-origin approach rechecks the owning family's shared
known geometry through StationApproachState.knownApproach. A recovered read-only
hint resumes the existing final-goal navigator without replacing the saved
origin, advancing a spatial revision, crediting work or relocating the actor.
Repeated refresh uses the retained origin, not each in-flight pose, so it does
not continually replace the same path. Production, service and plain logistics
consume this boundary; continued missing knowledge remains a visible hold.
Production, service and transit HOT hints use the cooperative calculation boundary and
expose pending status without throwing it into the server turn. Other existing
families' adoption remains a source obligation, not evidence from these callers.
Medical pre-effect HOT displacement similarly returns through the same clinical
final-goal navigator, never an old readiness snapshot.

Equipment issue/return uses one shared exact-transfer contract:
EquipmentServiceCapabilities dispatches only the complete producer-declared
lifecycle owner + kind + role-schema tuple. Closed composition registers the
engineering and assault owner Strategies; shared validation and the native
station witness never inspect their project/assault state or infer a family.
The family owns permission and its semantic station, not stock custody or a
second container adapter. RESOURCE_CONTAINER is mandatory in all four equipment
role schemas; return's typed target slot must name that same container. The
shared boundary validates the current owned/filter-permitted active WAREHOUSE,
exact actor/item preimage and exclusive item/hand transfer. A prepared, running
or unresolved equipment return contributes its exact target slot to common
capacity reservations. Its own inspection excludes only its declared slot-claim
owner; competing same-slot returns remain forbidden. Fungible stock and other
families' inbound reservations cannot be overwritten by an exact-item return.
New RUNNING admission
also requires arrival at its declared service station, the current shared service
turn and the common container effect fence. Each transfer retains an explicit
EquipmentServiceRequest: declared service kind, exact owner/actor/container and
the producer's request tick. Construction, hydration and WAL decoding validate
the complete nominal declaration before family dispatch; no kind or request time
is inferred during recovery. Service kinds have their own stable wire tags.
Engineering's selected visit publishes its existing approach/contact demand;
atomic defender transfers publish contact demand only while the exact actor
occupies the access boundary. A remote PREPARED stock commitment without a
retained journey must not reserve a service turn or starve unrelated work.
PREPARED is not physical admission; only RUNNING/UNKNOWN retains the started
transfer's physical-admission evidence. The native candidate selector defers a
new transfer without its turn rather than bypassing arbitration or throwing from
the host tick. The physical body must actually occupy that station; ownership
alone cannot authorize a remote handoff. The adapter uses the common declared
physical-container provider and shared take/place, including member-local slots
of composite storage. It never assumes an untagged adjacent chest or invents a
54-slot canonical container from two declared members.

EquipmentPhysicalAuthority contributes RUNNING/UNKNOWN to the common container
fence. This hold survives recovery and does not depend on the work owner's
current stage. The new-effect fence is not re-entered for inspection of that
same started transfer: neither renewed service permission nor a current business
assignment can be required to inspect a late receipt. Historical issue/return receipts prove their immutable
owner, actor, item and declared container/target-slot bindings, not perpetual
current custody; later pickup, return or destruction does not invalidate them.
Missing old three-role declarations are unsupported under fresh schema275,
not backfilled by default-depot inference.

Construction and maintenance now select an actual eligible WAREHOUSE through
shared storage policy and cooperative navigation, retaining exact actor, item,
access, operation, request tick and return slot in their assembly event/snapshot.
One member visits at a time; other exact crew members retain their real positions.
After receipt, that visitor walks to a declared common waiting surface beyond
immediate egress, so repeated visits cannot form a stationary ring blocking the
next member. Replay requires that selected endpoint without searching or ranking.
Leaving the stock handoff does not erase its receipt or award worksite completion.
Same-owner HOT successors retarget the existing lease without replacing its
body, execution generation or physical epoch; PREPARED/draining/scene custody
remains fenced. PLANNING, unknown geometry and safety limits defer their owning
schedule; only NO_PATH tries another warehouse. Scan, progress and return roots
restore addressed planning dependencies on recovery. Worksite admission keeps
its separate bounded joint crew topology and exact UAE work handoff.

This is source-verified with four-person sequential issue/return at one ordinary
station, common capacity reservations, snapshot/event roundtrips and replay under
a throwing planner. Existing defender producers still select a fixed depot
without owning a selected service journey; their return slot now uses shared
capacity admission. Equipment pre-effect source departure is registered below;
late owner-retirement inspection and native source disruption remain connected
work. No new native body/interaction or player acceptance is
claimed by these modeled checks.

Medical input uses the retained, selected eligible WAREHOUSE, not a default depot.
The medical owner contributes its actual source to ContainerPhysicalAuthorityComposition:
RUNNING/UNKNOWN stock consumption remains fenced even after clinical execution
retirement. An unresolved presentation boundary also holds a PREPARED source
when the common scene owner cannot abort it safely. New consumption checks the
common domain/native container-effect fence before durable admission; inspection
and late confirmation do not re-enter that admission gate or replay consumption.

Recognized exact-source departure is composed through registered owner Strategies
in ExactItemDepartureComposition, never concrete job inspection in the common
physical observation owner. Before an unbegun medical input disappears, the
declared physical lifecycle stamps/checks its exact retirement account, the
medical owner blocks care and retires the UAE cohort, and the shared scene
primitive aborts an unstarted scope or drains a HOT one. Only then is the observed
stock loss/transfer reduced. A confirmed pre-effect cancellation leaves its bounded
recovery tombstone with explicit CANCELLED_BEFORE_EFFECT disposition (stable tag8),
not an inferred meaning of its diagnostic reason and not a permanent intent consuming the owner's admission quota;
the lifecycle composition alone removes that owner-approved cancelled intent.
Standalone, stale or duplicated input-loss events cannot bypass this disposition.
An already-started or unknown effect is not cancelled by a missing-input story:
the retained source is held for exact physical inspection and a late receipt may
settle stock without treating the patient, reopening scopes or reviving executions.
Production supplies its own existing input-loss policy under the same composition;
the coordinator owns no bakery stage or clinical outcome. Modeled/WAL checks and
native compilation/selection evidence are not player break/click acceptance.

Equipment's registered exact-source Strategies use that same physical retirement
account and typed cancellation proof. A PREPARED equipment transfer may cancel
only while its common binding is PREPARED and the actual container has no begun
effect or unresolved replica fence; the stock observation follows cancellation
atomically. Standalone stock loss cannot discard its commitment. RUNNING/UNKNOWN
retains the exact effect and source for inspection rather than cancelling it.
The engineering owner retains its visit/crew and subsequently selects a clearance
successor from the observed position; this is not construction completion or
permission to teleport. Its current service receipt cannot compact until that
clearance successor is acknowledged. Transfer correlation spelling includes the
declared work order, exact actor/item/container/operation, visit request tick and
current UAE generation, so a later admission of returned stock cannot inherit an
old receipt or physical intent identity. Nominal owner/kind/roles remain explicit
and never come from that spelling. Existing bounded historical retention is not
an obligation to erase every old confirmed receipt immediately. Shared hashing
only spells already declared facts and changes no work-opportunity identity.

Modeled engineering source-loss/transfer, event/snapshot replay, missing preceding
cancellation, repeated same-item visit and RUNNING/UNKNOWN negatives are verified.
Defender departure shares the registered transfer protocol. A resolved assault
now retains one selected DefenderEquipmentReturnVisit with the complete nominal
return roles, exact actor/item, warehouse access, target slot, transfer identity
and declared service request. Selection grants neither execution nor physical
authority. A separately registered visit event owns admission/retirement, and
its codec belongs to that same process, not the combat payload owner. Parent
retention protects the selected visit's task. Snapshot and WAL preserve the
selection; replay validates exact declarations without search or reranking.
Only actual arrival at a retained access station can prepare its transfer.
Ordinary source departure retires an unbegun selected visit before stock mutation;
RUNNING/UNKNOWN cannot retire without physical inspection. A confirmed receipt
retains the visit until actual access clearance, but does not claim perpetual
custody of returned stock. The selected return now has explicit
SELECTED/APPROACH/SERVICE/CLEARANCE phases. Only the registered visit transition
may admit a separate EQUIPMENT_SERVICE execution after checking vacant resident
authority, assignments, meals, movement, scene ownership and body handoff state.
A resolved combat operation never reacquires its old combat execution. The exact
visit supplies semantic service/clearance goals to the registered common
ActorMovement provider; shared geometry, navigation, body checkpoints and access
coordination execute them. Only actual service arrival admits the atomic transfer.
An approach contributes a queue demand only while its exact activity and movement
are current; selected metadata alone reserves no remote service turn.

Outside the service footprint, the activity may retain a safe continuation. Its
read-only assignment survives the interruption; common resumption publishes a
new exact execution generation and updates the retained visit atomically without
changing its item, selected warehouse or semantic goal. Between movement legs a
registered family capability supplies the actor's actual stationary presentation,
not an old job anchor. Before-effect source departure retires the exact owner and
goal with the common as-of COLD body checkpoint; it cannot erase another activity's
movement. RUNNING/UNKNOWN retains inspection instead. A confirmed transfer starts
an independent clearance goal, and only actual footprint clearance releases the
visit and activity. The stable owner review is rescheduled by actual arrival and
resumption; completion or stale owner absence explicitly cancels its queue entry,
never returns an empty due transaction. The old issue review likewise terminates
explicitly after resolution.

Modeled autonomous COLD approach/transfer/clearance, snapshot splits, exact source
loss during movement, safe continuation generation and actual kernel schedule
retirement are covered. Physical receipts in those tests are modeled observations,
not Minecraft evidence. Native HOT/player acceptance and active defender issue
journeys remain OPEN; this return adoption creates no new combat or hive feature.
Defender issue/return producers no longer infer
the main depot: shared exactSources/receivingCandidates select an owned permitted
WAREHOUSE under its declared filter, current physical fences and exact free-slot
admission. Return may select a different warehouse when the former source is
full. Each prepared intent retains its own explicit RESOURCE_CONTAINER and typed
return slot; its bounded correlation ID includes the declared subjects, chosen
container and request tick, not an inferred semantic owner. A stock declaration
does not award service arrival or permission to execute from a remote position.
Modeled source/return tests cover an unavailable main depot, wrong placement
tier/filter, a full former source, exact remote-arrival rejection and snapshot
recovery. The earlier storage-selection fixtures place actors explicitly and are
not journey evidence; the newer return checks drive the common movement itself.
Started-transfer inspection is now distinct from
new admission for every registered equipment tuple. The capability explicitly
declares its recovery asset and retained owner-commitment Strategy, separate from
new-issue/return permission and semantic service station. A continuation requires
the exact retained intent, matching current physical binding/phase, item custody,
declared actor/container and uncompeted exact slot. Inspection cannot grant a new
effect, substitute an item or resurrect a resolved assignment. An assault resolving
after RUNNING no longer rejects its exact issue receipt; its return review remains
alive while either issue or return is unresolved. Snapshot and modeled terminal
receipt tests cover both RUNNING and UNKNOWN, forged source slots and duplicate
confirmation. New PREPARED admission still requires a living actor, owned active
permitted warehouse and current business authority; RUNNING admission still
requires real service arrival and shared container fences. Native inspection may
confirm an already tagged result after the actor has left its old station; an
unchanged-preimage retry requires physical storage reach and otherwise defers,
without starving a later runnable transfer. These are source/compile and modeled
checks, not native restart or graphical acceptance. A generic
CONFLICTED/ABANDON tombstone from a begun effect cannot pass the before-effect
compaction API; medical cancellation uses the same typed proof. No new player
intervention or graphical acceptance is claimed.

Scene participant death likewise consumes an explicit decision from the closed
SceneBehavior owner, not a clinical branch in the common death coordinator.
Medical PREPARED assembly aborts its unbegun scope through the shared primitive;
an already conflicting scope drains and an unknown scope retains inspection.
The clinical owner blocks care and retires its cohort; the registered death
follow-up retires only PREPARED consumption through the common proof-bearing
physical lifecycle. Owner-approved cancelled intent compaction follows retirement
account validation, retaining its recovery tombstone. RUNNING/UNKNOWN consumption
survives clinical death for its exact late stock receipt. Survivors retain their
exact body incarnation/location/fence; aborting semantic care never deletes them.
Selected death/cancellation events replay without path search or stock discovery.

Route-patrol departure is facts-only: its member retains StationApproachState
with the actual waiting origin and a new spatial revision, not a route selected
inside the body-custody reducer. The existing COLD progress producer or registered
HOT patrol executor cooperatively selects the exact waiting member subset. One
RoutePatrolSpatialPlanned receipt carries all selected approaches, the formation
predecessor and exact UAE cohort. Reduction validates the original waiting
origins, unchanged semantic checkpoints and current known geometry through
StationApproachNavigation; it never queries or ranks paths. Adopting approaches
changes neither ActorLocation, inventory, UAE nor inspection cursors. The travel
column still awards one inspection edge only after every unfinished member reaches
its retained checkpoint. PLANNING, UNKNOWN_GEOMETRY and SAFETY_LIMIT retain the
continuation and visible HOT hold; only NO_PATH can terminate as route blockage.
The COLD root explicitly reconstructs calculation dependencies on recovery.
Snapshots use the current fresh-world schema, with no absent-spatial-field defaults.
This source adoption is not new native patrol acceptance.

Process families consume one closed provider-neutral movement/result contract.
They may own different routes, formations and station semantics, but may not
embed their own coordinate comparison, Minecraft path clock or fallback route.
The same contract applies across agricultural work, service work, patrols,
expeditions and later tactical movement; capability-specific providers may
differ behind it.

For repeated work at local targets, the durable work plan and its exact outcomes
are distinct from the ephemeral physical micro-path. In particular, a field's
CellId work order is not permission to require a body to walk through every crop
cell or to persist a Minecraft node path as agricultural progress. The process
selects the next typed goal; the registered HOT pedestrian provider uses bounded
Minecraft navigation to reach a legal work position and reports an observed
result. COLD advances only the same semantic goal under its declared knowledge
policy. The accepted field-first adoption and blocked-cell policy are specified
in [`frontier-v3-goal-navigation.md`](frontier-v3-goal-navigation.md).

Statistical calibration never relaxes exact invariants within any individual
run. Compare like initial conditions, knowledge, policy/ruleset and providers.
Declare seed sets, sample sizes, metrics, tolerances and statistical decision
rule before measurement; retain failures, do not tune bounds to obtain green.

Neutral observation is different from a new physical input: a player blocking
a door, hopper transfer, fire or another live entity may legitimately alter an
outcome. Merely changing mode must not reset labor, stage timers, attack
cooldowns, wounds, target commitments or keyed random opportunities. Repeated
arrival/departure must confer no systematic advantage over declared calibration
bounds; one final endpoint comparison is insufficient proof.

Canonical recovery discriminators are part of that exact comparison. In
particular, a durable `PhysicalIntent` status and its observation binding are
not disposable HOT implementation detail: `RUNNING` asserts that a
non-replayable effect may have begun and changes restart reconciliation. A
traversal-only scene cannot use that status as a loaded-world readiness bit.
Until the owning effect capability is admitted, neutral acquisition,
checkpoint and release retain the same intent lifecycle as COLD; after it is
admitted, only the effect owner crosses the durable-before-effect boundary.
This restriction gates only the physical effect. A registered traversal HOT
driver still commits an observed due edge to the same retained cursor and
engine-owned continuation; otherwise HOT would merely move the representation
while COLD alone advanced canonical work.

## 2. Presentation and physical interaction are independent inputs

Presentation demand determines where detailed visible activity is required.
Physical interaction eligibility determines which objects can currently be
affected through Minecraft. The adapter reports both from naturally available
world state; player absence is not evidence that physical custody is absent.

A ticking chest/hopper, fluid, fire or mod mechanism may interact without a
spectator. The smallest affected container, actor or effect retains one fenced
physical owner while that interaction is possible. Its COLD counterpart cannot
spend or change the same resources concurrently. An actor can be COLD while its
depot has physical custody; a physically active depot does not make the entire
settlement HOT. No observer-independent mechanism may duplicate a scene lease.

Zero aggregate presentation demand plus hysteresis permits a release attempt,
not automatic release. Verify physical eligibility, checkpoint outstanding
effects and fence the old owner before COLD acquires the affected scope.
An unloaded serialized replica alone is not an active physical owner.

Container observation and handoff compose the registered effect owners'
pending-write queries. A prepared resident meal TAKE fences the same exact
container as bakery or field delivery; ordinary observers cannot classify its
unconfirmed physical result as external drift. Each owner supplies its query;
generic custody and observation code does not inspect owner-specific job stages.

An isolated reference surface may resume only through a durable
`ReferenceSurfaceVerified` receipt: fresh inspection of the owned, supported,
naturally loaded chest must match retained replica fingerprint/provenance and
exact replica and surface-recovery epochs. Pending effects, unfinished custody
recovery, actual replica conflicts and foreign recovery reasons reject it.
The atomic transition resumes only that surface and its recovery binding; it
does not change resources, grant custody or overwrite Minecraft slots.
With released custody, matching the retained physical predecessor is sufficient
even if COLD has since changed canonical stock. The existing fenced projection
protocol separately publishes that successor before physical consumers run.
Surface changes invalidate dependent waiting actions without reconnecting.

An already observed physical change can still have an unresolved canonical
cause after its cell unloads. For a resource field, a persisted physical
before/after witness must first install its exact WAL-backed cell hold before
that cell's COLD growth or work advances. The hold is not a second simulation
authority: it retains the cause at an explicit (owner-family, owner, cell)
address. Other cells in the same site remain eligible for growth, work and
player interaction. Whole-site handoff or epoch retirement may still require
all its cell obligations to close; that barrier cannot park independent biology.
Loaded-world evidence resolves the physical predecessor or successor;
the hold retires only after the corresponding canonical transition and physical
claim are confirmed. A scanner
or presentation demand must never be treated as proof that an unobserved
physical change cannot exist.

External observation is distinct from non-replayable work or resource effects.
Repeated physical writes version the captured external fact. Before canonical
acceptance, a later fact may explicitly supersede the old capture; after
acceptance, finish its historical receipt and retain a separate successor cause.
The shared mutation protocol owns address exclusion and these sequencing
decisions, never field, inventory, production or repair policy. Family adapters
own classification and consequence. Observation never writes blocks, credits
yield or adopts unknown inventory. Applied/ambiguous work effects cannot be
cancelled or replaced by recapturing the latest blocks. Durable capture versions,
cause, cell and local waiting/closure reason must remain inspectable. A stale
postcondition cannot silently wait forever; unloading retains an explicit
unloaded obligation, not a timeout unlock. Unknown soil is a local unavailable
cell, not permission to recreate terrain or freeze every plant.

Field-work admission distinguishes physical `CURRENT` (matching the retained
physical cell claim) from matching the canonical work predecessor. Accepted
biology can be ahead of that claim. Before a new crop/hand effect, the work
adapter must require the exact observed canonical predecessor; otherwise the
existing field growth projector settles that cell's accepted target first.
A retained canonical growth projection, including one recovered after restart,
is not a farmer effect and must finish through its own owner. Projection never
credits harvest yield or changes a worker's cargo. Foreign blocks and actual
unaccepted changes still require their existing observation/conflict path.

Naturally demanded scene admission may request the selected cell from that
same growth owner before retrying its read-only admission gate. The fair
admission cursor advances even while projection waits, so one lagged cell
cannot monopolize other workers. This requests one bounded physical step,
not field-wide catch-up, new crop work or unobserved yield.

A HOT applicant denied the shared service turn must not remain parked in its
access boundary. The common clearance provider moves it outside through the
sole goal navigator and the common body controller records actual exit.
Work phase, carried resources and execution remain owned by the original
activity. Spatial yield is neither a service effect nor work/meal completion;
an outside applicant waits until normal arbitration grants access. Every work
provider must follow this protocol, including a farmer already at a legal
delivery station, rather than returning early before the access decision.

Each registered service-demand provider also owns wake dependencies for changes
to its requests, addressing both the old and new exact points. Shipment and
expedition stage changes, extraction continuations and collective execution
handoffs must not depend solely on the event subject being a local resident.
The runnable/parked schedule index is reconstructible acceleration, not a second
ordering authority: before planning due work, admission reconciles the eligible
canonical head used at commit. A newly eligible parked predecessor fences later
work and is re-admitted without changing its ID/deadline or writing a repair
domain event. Missing derived wakes remain observable; out-of-order, missing
and duplicate schedule consumption stays prohibited.

Accepted foreign field exclusions with retained witnesses and no pending effect
are settled cells for board/diagnostic purposes, not perpetual CROPS UPDATING.
That evidence comparison does not authorize a physical write; HOT admission
still observes and compares the exact foreign block state.

For an already owned field cell, an ordinary Minecraft block write that can
remove its crop or turn its support to dirt must durably retain the exact
predecessor and install that site's canonical hold **before** the write. A
bounded naturally-loaded scan is recovery/backstop, not the causal admission
barrier. A player/farmer/projection effect with its own pending owner must not
be reclassified as an external world change. A legacy whole-site explosion
stage witness must not inspect a cell-owned claim as though it had a uniform
stage; unsupported blast aftermath must remain visible as an explicit
observation/conflict obligation, never be silently treated as a healed field.

An exact actor uses the same separation. While its Minecraft body is naturally
loaded and interaction-eligible, that body and its current epoch are the sole
physical custodian even with no audience; the matching COLD driver cannot
advance concurrently. Pale Mirror may not retain a chunk merely to avoid this
handoff. A safe release atomically checkpoints the actor and owning process,
fences the live binding and retains one bounded inactive physical carrier keyed
by the canonical actor ID, stable Minecraft UUID and carrier revision. The
carrier contains only reconstruction/reconciliation evidence; it owns no
vitality, assignment, route, process cursor, schedule, inventory balance or
simulation authority. Once the live epoch is fenced, COLD may advance the same
canonical actor and process.

Natural return or restart must re-adopt or reconstruct that same actor and UUID
at the current canonical position and state under one newer physical epoch. It
must not select an otherwise eligible replacement, interpret a safely unloaded
body as a missing worker, or preserve both a live body and an inactive carrier
as current. Missing, duplicate, foreign, stale or revision-mismatched evidence
is a typed ambiguity at that actor/process boundary. Continuity requires the
same canonical person and physical UUID, not the same in-memory Java entity
object. Off-screen COLD travel may therefore place the returning actor at its
later canonical position; movement may never jump while that body is observed.
A stock access loan covers ready resource application, not route search or
other preparatory waits. Acquire it after those dependencies are ready. If a
required dependency becomes unavailable before an effect is submitted, release
the confirmed loan and retain the job's paid work and cargo. Submitted effects
and transfers must settle before release; a pending Borrow must first receive
its owner response. This applies to every client sharing an owner access slot.

Retained work separates its actor witness from its source consequence.
`OwnedWorkEffect` names either an actual actor incarnation or positive body
vacancy, independently of a canonical result or a native source receipt. A
native source receipt never supplies a fictitious actor incarnation or pocket
observation. Existing resource and equipment owners adopt each consequence.

Cultivation retains physical access per occupied chunk column. A column load
freezes that column; unrelated columns keep their own residence, predecessor
image and generation. Capture and presentation compare and merge the affected
column into the current owner state. An already loaded newly declared column
is explicitly observed as native, never treated as detached. A loaded target
still changes through Minecraft even when its worker has positive body vacancy.
An unused physical attempt retains paid cell labour and retries with a new
physical identity; applied results settle before any retry.

An absent actor's fixed-container transfer uses the existing resource
prepare/observe/close continuation, with `ResourceStockSourceTransfer` as its
typed source policy. The container's actual preimage, native lease and observed
postimage govern the physical change. Personal cargo has canonical custody and
no native actor-stack binding. Field delivery, logistics and household pickup
share this quantity/capacity boundary; their own owners still authorize visits.
Short native source tickets retain already loaded columns across an owner reply;
they neither generate a source nor authorize quantities or an actor body.

Native evidence and disposable cleanup are separate causal phases. A
non-restart lane first authenticates and freezes its terminal semantic
projection, then obtains the ordinary client-disconnect acknowledgement and
lets normal demand-loss handling reach a bounded safe checkpoint/release/fence
before requesting server shutdown. Those cleanup transitions cannot count as
scenario success or alter the frozen comparison. Restart and crash lanes do not
drain state that their recovery contract intentionally preserves. In every
case durable save, exact JVM exit and port closure remain observed lifecycle
facts rather than inferred consequences of a request or timeout.

## 3. COLD knowledge is explicit and bounded

Canonical authority is not omniscient AI knowledge. Distinguish known geometry
and observed changes, stale/inferred information, and unknown preconditions.
Each process-family descriptor declares evidence source, spatial scope,
revision/validity, invalidation, and its permitted conservative approximation.
Settlement and hive policies use their own perceived knowledge, not arbitrary
global state. A known broken bridge or player wall remains binding in COLD.

For an unknown significant precondition, use a bounded inspect/scout/replan
policy with a named evidence provider and retry budget. A pure COLD scout cannot
read an unloaded Minecraft region or convert elapsed time into exact evidence.
If fresh evidence is unavailable without loading, the family must explicitly
choose a permitted approximation, autonomous alternative, or visible abandonment
reason. Waiting for a visitor is not the universal autonomy strategy.

Approximation must record what was assumed. It cannot override a known change,
mint provisional production capacity into an irreversible dependent chain, or
assert exact damage through unknown shielding. A confirmed obstruction remains
until contrary evidence or an explicit canonical replan changes the route;
switching mode cannot erase it. Local navigation never invents a strategic route.

## 4. Projection, interaction and deferred aftermath

These responsibilities must be distinguishable at their owning interface and in
diagnostics, even where existing immutable value types or infrastructure are
reused. A generic queue cannot silently treat them as interchangeable:

| Responsibility | Retained meaning | Completion and supersession |
| --- | --- | --- |
| Current-state projection | Desired current revision and exact claim/preconditions for a subject or bounded footprint. | Idempotent observed reconciliation; an obsolete pending projection may be replaced by the current one only if no ownership, unresolved effect or causal constraint is lost. |

Adding a semantic reservation to unchanged live resource bindings must preserve
existing lot-pinned claim columns at their exact physical addresses. New claims
allocate remaining compatible stock; lexical claim ordering is never permission
to invalidate a prepared effect's source preimage. Physical rearrangement is an
independent observed, owner-fenced transition. A prepared operation whose old
preimage was already invalidated may not silently select another slot and replay.
| Physical interaction | One identified transfer/effect with cause, subjects, expected revisions/epochs and actual confirmation boundary. | Confirm once, reject an unbegun stale action, or retain explicit ambiguity; never discard a possibly applied effect as obsolete presentation. |
| Deferred aftermath | Already justified consequence, event time, footprint, knowledge and realization preconditions. | Realize or reconcile current consequences without replaying the action; coalesce only when all consequential facts and provenance remain available. |

For example, three completed COLD harvests do not enqueue three physical harvest
animations. First visibility projects the current crop cycle, actor positions
and conserved resource custody. A loaded hand-to-chest transfer is instead a
physical interaction whose result needs confirmation. A destroyed bridge is
lasting aftermath even if the task that caused it has retired. Neither later
growth nor a new projection can erase that damage or a player's construction.

First visibility inspects the current physical baseline, resolves old bindings,
then admits the affected managed interaction. It does not make the player wait
for an unbounded history replay. Only a scope with unmet reconciliation or
readiness requirements remains locally unavailable; unrelated work continues.
This does not authorize an observed worker to teleport or duration work in a
loaded area to complete through an endpoint-only projection.

### Deferred aftermath preserves causality, not a replay

A COLD event commits only consequences justified by valid known facts and the
family's declared approximation. It retains a bounded, versioned, chunk-indexed
aftermath record with cause, event time, evidence provenance and preconditions.
Observation time is separate: late evidence is recorded now and references the
earlier cause; it does not backdate the canonical command stream.

On natural loading, inspect current world evidence before writing. Reconcile
current damage/crater/infection before admitting managed interactions; never
replay an old projectile or explosion. No player/settlement/hive protected zones
are introduced, but an old footprint is not blanket permission to destroy
unknown blocks. Missing evidence that a wall postdates a blast is not evidence
that the blast could penetrate that wall.

Unknown shielding must be handled before claiming an exact casualty behind it.
Constructive capacity remains unavailable to irreversible dependent work until
its required validity is established. Late contradiction isolates/replans the
smallest affected footprint or process; it does not rewrite confirmed unrelated
history or silently overwrite the player's construction. First-visibility work
is bounded; unresolved evidence blocks only its affected managed interaction,
not all world progress or all player movement.

Production-seam acceptance begins before either physical owner has manufactured
the expected claim. It advances the complete closed physical registry used by
server lifecycle against the real loaded-world ledger. Calling projection and
aftermath directly, pairing them in a test-only helper or substituting an
in-memory physical adapter can prove their local algorithms, but cannot prove
registry ordering, intervening-owner safety or SavedData recovery. The HOT side
is a separate required carrier through ordinary scene admission, body
selection, durable intent, physical observation, confirmation, drain/release
and the next COLD epoch; comparing generated IDs or manually installing any of
those intermediate states is insufficient.

These facts may be composed across explicitly bounded evidence tiers. A focused
GameTest can establish the exact lifecycle-called registry turn against a real
`ServerLevel`, SavedData and file-backed runtime without claiming that its
template load is natural player demand. A separately reviewed declarative
native carrier must join that turn to the dedicated dimension, ordinary player
demand, world-root store and actual process restart. Neither receipt is promoted
beyond its tier; together they cover the production seam without inventing a
fake `MinecraftServer` or requiring a client-only history from a unit test.

## 5. Scene boundaries are not gameplay boundaries

Scenes are bounded execution leases, not isolated arenas. Projectile flight,
blast, pursuit, cargo transfer and reinforcement can cross fronts and HOT/COLD
boundaries. Disjoint custody does not prohibit causal interaction.

Use one canonical ordered interaction protocol with an exact cause ID, source
and target owners, expected revisions/authority epochs and bounded affected
scope. A registered interaction coordinator acquires or hands off the required
authority and records each consequence once. It is not a second simulation,
global scene lock or unbounded search. Retry, stale epoch, interrupted hand-off
and reversed observation arrival must not duplicate or suppress an effect.

An unavailable target uses its declared knowledge/aftermath policy, not a
second COLD hit in addition to the same physical hit. Transfers preserve exact
actors, cargo, pursuit intent, progress, health, cooldowns and random-stream
position. Tests exercise both directions, mixed modes and restart at the
boundary. Existing first-class AI and distinct tactical/individual policies
remain canonical; the coordinator supplies no strategic purpose of its own.

## 6. Confirmation and crash recovery have an explicit boundary

### Dependency-valid runtime work and ordered persistence — accepted 2026-10-14

Scheduler hold proofs are owner-issued read evidence for one exact retained
action, never canonical status or authority inferred from wake-key membership.
They cover the refusal's immutable canonical, temporal and external dependencies;
unproved dependencies require reevaluation. Canonical head reconciliation remains
mandatory even when a derived wake was missed. Expensive admission calculations
have their own deterministic bound under the existing work budget. An unknown
earlier admission defers later work without consuming or reordering an action;
the original deadline and actual deferred predecessor remain diagnostic facts.

A safe interruption checkpoint is not an executable successor opportunity.
The registered activity owner separately declares whether retained work can
resume and supplies its causal resource/station wake addresses. Common activity
arbitration validates that exact assignment and capability; it never reads a
concrete recipe, job phase or delivery rule. Both movement interruption and
post-clearance resumption must use that same owner availability port. A worker
waiting for fuel/capacity must finish its service-zone exit without repeatedly
canceling/recreating it or returning to unavailable work. Completing independent
machine processing can release the worker through the owner's normal wake;
missing food alone must not suppress newly executable retained work.

Invariant owners may reuse successful checks only against their complete exact
immutable inputs. Changed rows and incoming references are revalidated before
WAL admission. Retiring a subject must reject unchanged scheduled references to
it as well as invalid newly retained actions. Full bootstrap/recovery audits do
not reuse those validation receipts. Read maps, hold proofs and existence indices
are bounded reconstructible accelerators, not second sources of domain truth.

The canonical and physical append adapters share one bounded ordered I/O lane.
Canonical BATCHABLE bytes may be staged during a bounded cooperative durability
turn; submitting a prefix group is not a disk confirmation. While one immutable
prefix is being written, replayable BATCHABLE facts may continue into its ordered
memory tail. Writing and buffered records share the same total retention/byte
ceilings; an expired tail or exhausted combined capacity yields admission until
durable progress. This does not let any critical transaction or physical executor
borrow a preceding group's receipt. The operator diagnostic reports both prefixes,
pending duration and actual flush cost; a background write alone is not a clock
gate when ordinary BATCHABLE admission is still available.
Required commands, physical effects, snapshots and shutdown join the complete
preceding prefix before acknowledging their boundary. DURABLE_BEFORE_EFFECT
never means queued memory, and executor completion order never changes canonical
revision/event order. Backpressure retains the bounded original byte group for
retry; a failed writer preserves the original cause and stops execution visibly.
This explicitly replaces synchronous host-thread turn-exit force with a pending
logical-turn receipt, not with a larger acknowledged data-loss window. Abrupt
failure before that receipt may lose only an unacknowledged batchable tail;
physical/player-save ambiguity retains the existing separate recovery protocol.
Full disk recovery is not a flush command and does not adopt a currently queued
owner tail. Startup/recovery, payload grammar and ruleset semantics are unchanged.
Implementation, scope of cached owner proofs and evidence are recorded in the
active ledger; this amendment alone is not a runtime-performance claim.

Ordinary Minecraft host ticks withheld by that receipt remain explicit pending
time in the running adapter. They are accrued before the persistence gate and
consumed only inside a subsequently admitted turn. Several consecutive scheduler
or audit boundaries may be visited in that turn, but never a checkpoint boundary.
The kernel reports actual action, weight, classification and execution-check use;
each next interval receives only the remainder of the original allowance.
The original per-action weight ceiling remains distinct from unspent weight:
a valid action that no longer fits waits, rather than becoming an invariant failure.
No interval crosses the causal readiness boundary or classifies future work early.
The normal action/weight/assessment budget is not multiplied;
physical execution is observed once, never replayed for each missed host tick.
Operator advances and pauses do not accrue ordinary time. Pending host time is
transient delivery debt, not a second durable clock or offline progression:
recovery starts from the recovered canonical instant. Diagnostics expose the
remaining debt; sustained overload may retain it but cannot silently discard it.

Distinguish prepared intent, physically observed result, recoverably confirmed
consequence and ambiguous crash window. A flushed intent establishes authority
to attempt an effect, not proof that the effect occurred or was saved everywhere.
Confirmation requires recoverable evidence across every participating canonical
and physical custody owner. WAL, chunk NBT and player inventories are not one
atomic transaction merely because a receipt or fence exists.

Every irreversible family specifies its actual save/acknowledgement boundary,
idempotent postcondition inspection and reconciliation protocol. Do not blindly
replay effects or roll back arbitrary external/player inventories from a WAL.
Only explicitly reversible, unconfirmed pose/checkpoint state may roll back
after a hard crash; ordinary save/restart retains process continuity. If the
provider cannot support a requested confirmation guarantee, keep that boundary
unproven and change the protocol, not the definition of a successful test.

Ambiguous custody isolates the smallest asset and prevents dependent spending
or duplication. Inspection/retry/escalation has a bounded policy and visible
reason; unrelated actors and processes continue. If evidence cannot be obtained
autonomously, do not pretend the asset is resolved: retain local uncertainty
and a declared recovery path without making the whole operation/world wait.

Crash tests cover both sides of intent persistence, physical application,
physical/player save and canonical confirmation, including partial transfers
and late stale bindings. Graceful restart alone is not hard-crash evidence.

## 7. Lifecycle retirement and temporal referential integrity

Distinguish stable entity identity, process generation, job/action identity and
physical authority epoch. A new harvest generation is not a new field or person.
Identifiers and revisions are retained values, not facts reconstructed from a
nearby actor, current site cycle or projection label.

The same rule applies to semantic owner, durable type and capability identity.
The authoritative producer must carry each as an explicit typed value through
commands/events, physical intents, snapshots/WAL and recovery. Common ingress
may resolve the value's own stable wire tag and validate a declared compatibility
relation; it may not infer the value from another enum/kind, ID prefix,
coordinates, runtime class, collection membership, neighbouring record or
fallback default. Absence, unknown values and mismatches fail closed before
dispatch, replay or mutation. Test fixtures may spell the value concisely but
cannot expose an ownerless production construction path. Read-only projections
may derive presentation labels only when those labels cannot drive behavior.

This is a strict no-inference boundary. An authoritative record reaches its
first admissible production boundary with the complete nominal owner, kind and
schema already stamped by its producer. A generic ID, nullable or wildcard
type, context-polymorphic role, partially typed carrier, or an `UNKNOWN` value
that can later be promoted is not an intermediate representation. A closed
registry validates an exact declared tuple and completeness; it never searches
for a compatible owner/type, selects a sole candidate, or fills a dimension
from payload shape, another tag or current world state. Persisted data from an
older schema that lacks the declaration is rejected by an explicit version
boundary rather than inferred during hydration. Deterministic inference is
still inference and remains forbidden.

For physical change, aftermath and repair, the retained value is a typed
discriminated fact rather than a generic subject ID whose kind is rediscovered.
Its authoritative producer stamps the exact subject plus semantic target type,
and every persistence or continuation boundary preserves both. An explicit
unclassified variant has no repair/dispatch authority. Prefix tests, registry
membership, semantic-part coincidence or neighbouring plan state may validate
an already declared target, but may not select structure-versus-organ, route,
worksite, actor or any other behavior. A mismatch is a local visible conflict;
missing, stale or unknown durable identity fails before mutation or replay.

An owning domain transition that completes, cancels, retires or replaces a
subject must resolve every affected durable relationship, resource commitment,
scheduled continuation and physical operation in the same canonical transaction.
It can retain the subject, transfer a valid obligation explicitly, cancel an
unbegun operation, or retain a bounded terminal/recovery disposition. It cannot
publish a revision containing an unexplained dangling reference. The scheduler
remains the sole owner of due-time/order; retirement coordinates its changes
without copying the queue into the process or lease.

Calling an owner-local policy and then re-entering a common concrete-family
switch is still central dispatch, not delegated ownership. Confirmation,
conflict and recovery-unknown reducers belong to the declared family capability,
which performs its domain side effects and obligation accounting as one owned
transition. Shared state code may implement only family-neutral validation and
typed intent/observation/fence storage; it cannot branch on an intent kind,
observation subtype, identifier or state membership to select domain behavior.

The family also supplies an executable transaction-local retirement account.
It binds the exact affected relationships, schedule/continuation IDs, intent,
lease or carrier, resource commitments and late/recovery disposition, or states
checked-none for an inapplicable dimension. This is neither durable duplicate
state nor a second scheduler: generic orchestration validates it against the
authoritative pre-state, the complete proposed domain and schedule effects and
the resulting post-state. The engine alone mutates its queue. An absent,
duplicate or mismatched account prevents transaction publication.

That account is enforced by one family-neutral reference-closure barrier at the
canonical transaction boundary. For every created or changed durable reference,
the proposed post-state must contain its exact live typed target or its exact
generation-bound terminal/recovery disposition. For every removed, replaced or
terminal subject, the complete actual incoming-obligation set in the pre-state
must equal the set retained, transferred, cancelled or dispositioned by the
same transaction. Validation is based on the declared closed relationship and
obligation inventory; a family cannot make an unregistered ID-bearing field
authoritative or opt out through a special removal path. The implementation may
use a revision-bound derived reverse index and changed-set validation to stay
bounded, but that index is rebuildable and never becomes a second authority.

The barrier rejects an invalid transition before its revision, events, schedule
changes or physical intents are published. It yields an owner-local incident for
a bad command or planned transition. Whole-runtime quarantine is reserved for a
dangling or contradictory reference already present in accepted canonical or
persisted state, because that is integrity corruption rather than an ordinary
process failure. Hydration and ordered WAL recovery run the complete equivalent
audit before independent execution resumes. Thus a missing family-specific
cleanup cannot manufacture a committed dangling reference, while corruption is
still never hidden as a no-op.

Startup integrity failure is fatal to world exposure: the Minecraft host must
abort startup with the original cause before accepting player demand. Keeping
the host online with no verified canonical runtime is not a safe quarantine:
the source entity firewall cannot verify saved actors and may reject their
ordinary chunk restoration. A failed deployment must not connect its pilot;
startup-green is required before any player enters the retained world. No
absence-based body recreation or implicit canonical/world repair is authorized.

Expected late input consumes the retained terminal disposition or fencing proof
and never replays completed work. A potentially applied physical action remains
subject to section 6 even if its originating job ended. Unknown or contradictory
references fail closed; a tombstone is not permission to ignore corruption.

Terminal retention is governed by incoming obligations and the recovery/replay
boundary, with declared count/byte bounds. Age alone cannot evict the only
evidence needed to reject a late effect; neither can every historical cycle be
retained forever. Compact into sufficient causal/fencing summaries after all
dependent obligations are resolved. At capacity, use a visible bounded admission
or recovery disposition rather than losing evidence or growing without limit.
The relationship contract owns the endpoint/lifecycle rules.

## 8. Architectural acceptance stories

ARC-001 maps these stories to existing evidence and actual remaining gaps;
they are coverage requirements, not seven mandatory new native runs:

1. Repeated COLD cycles followed by first arrival show the current field,
   worker and stock without a queue of historical physical actions.
2. An unobserved physically active container and COLD work preserve exclusive
   custody and exact quantities.
3. Departure, job succession and return preserve the same actor and semantic
   progress while allowing continuous HOT movement.
4. Cycle retirement, restart and late input yield a classified disposition
   without an orphan reference or repeated consequence.
5. A player's change to a previously materialized subject enters causality
   and is not overwritten by a newer desired revision.
6. A crash between physical application and saves retains confirmed or
   explicitly ambiguous custody and blocks only its established affected scope.
7. Repeated cycles and concurrent arrivals keep work queues, retained history
   and first-visibility cost within declared bounds with fair progress.

Pure tests can exercise many cycles in logical time; waiting for wall time is
not the lifecycle oracle. Native checks cover only relevant Minecraft seams
and retained real incidents. Existing M0-M3, recovery and release gates retain
their meaning; documentation acceptance never promotes runtime evidence.

## Implementation and evidence activation

### Production stations and fuel — accepted 2026-10-12

R226 extension (2026-10-22): automatic settlement production has an explicit
institution initiator, not a fictitious resident order or player. The installed
machine retains its own clock and processing claims; common internal shipments
load input/fuel and collect output through declared semantic ports. Output is
not a receiving port. The accepted initial iron reserve is64 ingots; no invented
consumption or free inputs are introduced. A nearby filtered, higher-priority
warehouse is a replaceable storage candidate, never the identity of the machine
or a permanent destination. The graybox smelter uses the shared integration
adapter, not a simultaneously ticking vanilla furnace. Future external machines
must implement that same custody/effect boundary.

The production/fuel/specialization order deliberately extends the previously
unsupported machine capability below. Recipes and fuel values are immutable
ruleset data, not dispatch inferred from an output or job identifier. A job
retains its declared recipe identity; the generic ledger accounts exact consumed
and created quantities, while the recipe owner validates conversion ratios.
WorkCatalog/statistics remain labour owners; processing progress and remaining
heat belong to the installed station operation. Ingredient/fuel/product custody
uses existing resources. Neither a block ticker nor a COLD process may duplicate
the other one's effect: current physical authority, durable preparation, actual
observation and recovery fences remain mandatory. A real player-usable machine
and a supported equivalent COLD provider must consume the same recipe semantics.
Breaking/replacing equipment accounts drops and fences its exact operation,
never restores a machine from coordinates alone. Implementation and evidence
status are in the active ledger; acceptance is not implementation completion.

### Current target-only adoption cut — 2026-10-12

The current user assignment finishes shared-mechanism adoption for farming,
bakery, nutrition, extraction, internal hauling and commercial caravans only.
This is not completion of every modeled v3 family. Defender equipment journeys,
combat, medical and engineering feature expansion remain deferred until their
own implementation. Preserve existing state, codecs and physical recovery fences;
do not create an alternative execution path or remove a pending-effect witness
merely to restrict product scope. A deferred family may not admit an unsupported
operation: defender issue currently requires actual storage contact and cannot
reserve distant stock as though an approach journey already existed.
Its storage eligibility and retained service demand use common reference-container
availability, not historical `ContainerSurfaceStatus.ACTIVE` as custody authority.
Canonical COLD storage eligibility does not authorize a HOT physical effect;
the existing exact contact, service turn and physical lease checks still apply.

Target families use the same execution/body authority, known geometry and HOT
goal navigator, service coordination, storage policy, resource custody and
physical transfer protocol. A family-specific adapter supplies semantic goals
and business predicates; it is not a private pathfinder, stock ledger, body
controller or service coordinator. Bakery labor remains shared work progress;
the production station alone owns input-to-output conversion.

Planning selects destinations and routes. Accepted events retain the exact
execution, revision, origin, endpoint and bounded selected geometry needed by
their transition. Application and recovery validate that declaration against
current owned facts without selecting another warehouse or invoking cooperative
route search. Shared `ResourceStorageSelection.receivesAt` validates one declared
receiver's owner, filter, endpoint, custody and capacity without ranking others.
An internal shipment storage replacement changes only its retained receiver;
it cannot move the body, stock or title, and stale/foreign declarations fail.
Only terminal `NO_PATH` permits trying another candidate; `PLANNING`,
`UNKNOWN_GEOMETRY` and `SAFETY_LIMIT` remain typed waits owned by the actual
planning continuation, never fabricated depletion or absence of work.

Caravan loading declarations retain an `ExpeditionJourneyProof` for the known
outward and return legs. Initial admission and supply replacement check this
proof, actual roster/nutrition, capacity, selected lots and exact reservations
without calculating another trip. Departure retains its own current round-trip
proof and rechecks actual provisions before authorizing collective movement.
The proof is accepted geometry for the estimate, not another movement authority:
the shared group journey and navigator still own travel. Quantity, custody,
payment, loading confirmation and safe physical access keep their existing
owners. A declaration or route estimate never substitutes for a physical receipt.

Provision stock is independent of cargo home/source/destination. Every allocation
retains its selected typed storage endpoint and custody account; ordinary storage
selection and actor approach policy choose it. Service admission, movement,
physical preparation/confirmation, closure, disruption and wake dependencies use
that exact address. Explicit replacement may choose another source after releasing
old promises atomically; replay never discovers it. Schema300 persists the source
and rejects older disposable saves rather than inferring it from cargo home.

Navigation scaling schema287 encodes whole-trip geometry as shared exact
run-length `PedestrianPathProof` (maximum65534 edges), rather than borrowing
the4096-surface timed movement-leg grammar. Forecast and replay inspect the
same endpoints, length and legal edges; compression invents no geometry.
Actual movement still retains only its bounded current timed segment. Provisioned
participants may assemble/clear their loading point before cargo loading ends;
their local departure is independent of a pending whole-trip forecast. Current
provision/route approval remains mandatory before mission departure.

Source schema276 changes shipment-retarget and caravan proof payloads and
requires a fresh disposable world; no heuristic old-WAL migration is supported.
The target source/model cut is verified with focused ordinary, negative, codec
and recovery checks. This does not promote native HOT/player acceptance, declare
all families complete or update the live R108/schema274 server. Actual build and
runtime evidence identities are recorded in the canonical continuity ledger.

The original F0.VA activation instruction has been consumed by the retained
foundation programme. Current assignment comes only from the canonical ledger.
The 2026-09-18 amendment is adopted through ARC-001 after the current F0.6R3
incident correction; it does not interrupt that correction or restart completed
F0 infrastructure. The hardening pipeline owns this next-stage ordering.

ARC-001 records a short family-to-requirement gap map: implemented and proved,
implemented but unproved, repair-needed or explicitly future scope. Attach an
owning boundary, comparator and negative/recovery case to every gap. The table
below preserves original F0 coverage, not an instruction to restart those
slices. Current alignment precedes further MAT breadth, not the active fix.

| Existing slice | Additional mandatory exit coverage |
| --- | --- |
| F0.V / SDK | Versioned exact/statistical comparison policy, knowledge and custody capability declarations; infrastructure conformance is not family completion. |
| F0.1 | Partial labor/stages/timers retained through repeated hand-offs; preserve its existing traversal-only scope before F0.2. |
| F0.2 | Independent presentation/physical eligibility, stale/unknown world evidence, constructive dependency safety and causally valid aftermath. |
| F0.3 | Observer-free physical transfers and exact conservation at physical/player durability boundaries. |
| F0.4 | Cross-front effects/pursuit/transfers, unknown-route policy and existing first-class tactical/individual AI ownership. |
| F0.5 | Confirmed/in-flight/ambiguous classification, narrow permissible rollback and partial-save crash windows. |
| F0.6 | Per-family calibration plus continuity, player causality and rapid-switch anti-exploit evidence. |

Persistent clients, cached builds/evidence, selector, event barriers, four CI
workers and immutable fixtures remain required; the accepted monorepo migration
is consumed history, not a new prerequisite. Version comparator/assertion meaning in evidence
identity. A changed semantic contract invalidates affected cached acceptance;
unchanged older evidence remains evidence only for its original boundary.
Re-prepare builds only where their actual fingerprint inputs changed. Never
reinterpret an old green run as proof of the stronger contract.

Acceptance has three pillars: exact continuity, lasting player causality and
no systematic switching advantage. Prove domain/codec cases, focused physical
negative/recovery cases and selected real-client flows separately. M0 canonical,
M1 endpoint, M2 continuous execution and M3 unbriefed player comprehension stay
distinct. No numeric speedup or passing test substitutes for the player promise.

## General unit navigation profile (2026-10-13)

ActorLocation retains the producer-declared UnitNavigationProfile: physical
width/height, permitted step/drop and an explicit set of traversal capabilities.
No enum, profession, owner, task or identifier may derive this value implicitly.
Pose/damage/death transitions preserve it. Fresh schema284 persists all values
and stable capability tags; historical test worlds are rejected, not migrated.

Known geometry owns terrain/obstacles; the profile decorator owns body-envelope
feasibility. Route keys include the profile and region revisions include the
neighbouring columns touched by its footprint. Group feasibility uses the
declared member envelopes/capability intersection, never the guide's body alone.
Movement and replay must bind the actual actor profile; service selection and
formation use the same geometry policy before admitting exact goals.

A transit feet cell and a centred service station are distinct facts. A wide
body may have a clear sub-cell transit pose beside a step even when centering
there would collide. A transit edge must retain supported endpoint poses and
a clear bounded sweep. A service/assembly goal must fit the full centred body.
Only facility-declared service candidates may replace an unsuitable endpoint;
selection retains the exact container identity, not a newly invented work point.

An observed supported body can occupy one side of a divided cell whose centre
is blocked. Schema360 retains that exact contact with its nominal physical
incarnation in ActorLocation and body observation/departure records. It grants
only an outward first edge from that point, validated against current known
support, clearance, profile and swept geometry. It cannot join disconnected
components, permit reentry, grant a centred service arrival or invent another
support cell. Same-cell pose changes invalidate preparation and observation
predecessors. A completed COLD edge clears the former contact; unchanged-body
condition updates preserve it. Native save evidence binds the exact serialized
coordinates, and reconstruction rechecks the retained point, owner permission,
loaded geometry and body occupancy before insertion. Missing, foreign, shifted
or obstructed evidence cannot be replaced by an arbitrary clear side.

Minecraft remains the HOT collision/path actuator and physical arrival witness.
Common construction/actuation validates declared dimensions against the actual
body. A mismatch is a traced invariant failure, not guessed classification or
an invisible freeze. Profiles never grant teleportation, larger arrival latitude,
unknown terrain, container access, or a transfer/payment receipt.

The common body controller must obtain its durable insertion permit before
invoking dependent resource/presentation initializers. While disk preparation
is pending, it may inspect placement but must not open attached-storage custody.
Otherwise loss of HOT demand can strand PREPARED body and PREPARING inventory
in a circular fence. Actual insertion/attachment confirmation retain their
separate owners; cancellation still requires positive unstarted evidence and
cannot bypass an unknown physical outcome or fabricate a storage observation.

### Cooperative environmental samples (R242)

Native random block/fluid ticks are sampled background opportunities, not retained
player intent or scheduled domain work. In the managed physical world they yield
before invocation while canonical snapshot preparation is unpublished. Admitted
samples use the common nonblocking persistence turn. Minecraft supplies future
samples; this does not promise unchanged vanilla random-growth cadence under load.
Explicit player actions, entity interactions and scheduled native ticks keep their
own ordinary boundary and are not silently queued or discarded by this admission.

Every managed block owner returns before-write admission to the common bridge.
A pending geology/custody fence is false, not permission to mutate and not an
invariant failure. Actual physical change follows the durable receipt; a later
sample rechecks current state. Do not globally reject non-replayable native
commands merely because a background preparation exists.


### Owned native ground custody during persistent migration

Native quantity effects stay inside the already admitted resource-stock owner.
The stock actor persists its own admission before the executor registers a common
native operation. An unused-before-registration consequence requires a positive
absence check and exclusion of the earlier callback; matching stack counts or a
timeout do not establish nonexecution. Spawned stock carries the complete typed
owner/account/epoch/native-incarnation address. Death consumers retain disposition
receipts until their own durable closure. Ready queues carry owner addresses and
continuations; they do not own quantities or rebuild canonical state on the game
thread.

An owned exact weapon uses its exact-item actor for ground-to-player pickup,
without fabricating a living actor permission. Its immutable preparation retains
the current item revision, native carrier and source-column/player incarnation.
The ordinary native inventory callback runs only after persistence. Cancellation
keeps custody unchanged; positive causal receipts move custody to the player;
ambiguous effects retain the same operation without replay. The item-scoped
EXACT_PHYSICAL_EXECUTION publisher is distinct from a resident or stock publisher.
Player retoss uses the same item owner. The original input is retained before
native source removal while owner, previous pickup or native column readiness is
pending. Its complete durable preparation declares the exact source item/revision,
player incarnation and one nominal source: selected hotbar slot, player-inventory
menu slot, or carried menu cursor. Menu sources retain the native menu-instance
incarnation in addition to its reusable network ID, exact slot mapping and click.
A changed source or menu cannot substitute a matching item elsewhere. The native
continuation re-enters the ordinary selected-drop or menu-click callback; only
that exact invocation bypasses the former canonical-click writer. Its real
ItemTossEvent assigns the retained identity before spawn. PRIMARY cursor drops
may still hold the source at that event; success requires the declared source
empty after the entire callback and the exact carrier actually present. Player
and destination-column native receipts reconcile ground custody.
Unknown effects never replay. A matching durable closed publication may finish a
continuation without waiting for its delayed ask reply. Event cancellation after
inventory removal is not rollback; unadopted input must refuse before mutation.
A player save with a nonempty cursor still omits the inventory receipt bag:
vanilla Inventory does not persist the cursor. Do not claim complete pre-effect
cursor crash recovery, invent a restore or force UI close to manufacture an
acknowledgement. Missing/partial evidence remains an unresolved reconciliation
obligation. Exact ground destruction uses this same item owner: its retained native
KILLED/DISCARDED input prepares the source UUID/incarnation, exact image/revision,
removal reason and entity-column identity before effect. Positive APPLIED retires
the live item immediately; the historical image is not usable equipment. Only the
same resolved native receipt may close the operation, and ambiguity never replays.
A positively moved same-incarnation source may cancel an explicitly unattempted
physical binding. UNUSED closes that binding but retains the same typed removal
intention and exclusive source across owner recovery; a new column preparation
continues it without replacing item or reason. Absence/unload is not UNUSED.
An admitted exact player/container shift-click also belongs to the item owner.
Its preparation declares TAKE/RETURN, the exact source image/revision, storage
record/surface/lease, native player/block/menu incarnations and both actual slot
mappings. The registered native ChestMenu provider selects an empty destination
using the pinned native admission order; it still executes Minecraft's original
clicked callback. Only that exact invocation bypasses the legacy canonical click
writer. A changed/recycled menu, changed slot or revoked source cannot substitute
another transfer. A same-request durable publication may resume or finish the
operation without waiting again for its ask response. Unsupported external menu
forms/actions touching owned exact items refuse before mutation; hotbar/offhand
SWAP and bulk clicks must account for indirect source slots. An in-flight transfer
holds replacement of its native container participant. No living resident grant
or copy in the old canonical inventory is manufactured for a player interaction.
Other exact-item container and player-loss exits remain migration gaps and cannot
use a legacy canonical writer or unmanaged bypass.

A native exact item must receive its complete declared owner at its actual
materialization producer, using the same explicit world/item identity as its
canonical genesis. Neither native item ID nor membership in a lookup grants
adoption. Unknown/malformed marks refuse before a legacy unmanaged fallback.
An armed body's live and saved hand evidence retains that full typed owner;
private reconstruction uses the declared resource owner and never repairs an
already-live hand. Equal item IDs from another world do not authorize release.
A recognized historical ground UUID grants no current actor custody. Unknown
components still invalidate evidence. The R98/R99 private ChestMenu diagnostic
proved TAKE/RETURN and normal saved recovery (six new events through a new menu
incarnation); it does not prove crash-at-effect, other exits or full migration.

The R106/R107 private diagnostic additionally proved actual economic guard issue,
saved retirement of epoch1, positive COLD travel, private epoch2 admission with
the full native exact owner, and the same weapon after normal saved restart on
the frozen artifact/world/PG. Saved departure alone is not a COLD vacancy: the
scene must wait for fenced retirement/durable custody before expecting a new
body incarnation. An ordinary earlier native reload may correctly retain its
previous epoch. This result does not establish abrupt-crash recovery or full B.

Exact ground pickup retains its native disposition before effect: INVENTORY or
CREATIVE_DISCARD. Native Inventory.add may consume a stack without insertion for
a full creative player. Its positive discard retires the exact item; it never
creates Player custody. Capacity/mode changes before an unattempted callback
invalidate that binding; UNUSED and ambiguity retain the item. Own resolved
discard closure remains admissible after retirement. The actual callback must
witness the declared destination or its absence, but recovery consumes causal
native receipts rather than matching inventory counts. R108/R109 proved both
ordinary inventory pickup and creative discard of one item plus normal saved
restart on the same frozen runtime; this is not abrupt-crash or full-B evidence.
Explicit nativeInput pilot commands arrange plain player prerequisites separately
from domain assertions; they do not permit canonical commands or item metadata.
