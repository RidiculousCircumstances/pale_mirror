# Goal navigation for HOT/COLD actors

Status: accepted target design, 2026-09-25; implementation/evidence are not
certified by this document. The field worker is the first adoption vertical.
`frontier-v3-execution-semantics.md` remains the general authority and
`frontier-v3-field-cell-lifecycle.md` owns agricultural outcomes.

## Decision

### Block facts, contact permissions and retained journeys (2026-10-15)

Common known geometry separates a solid block volume from permission to stand
on its top. The same block can be a ceiling below and a floor above. Source
owners publish bounded immutable facts; `KnownBlockNavigationProjection` derives
independent support levels, collision volumes, withdrawn contacts and missing
facts. Extraction supplies its actual retained blocks, not work targets or mining
recipe eligibility as a substitute for walkability. Facility/storage restrictions
and explicit task exclusions remain separate contact permissions. A valid
departure from a retained chest contact does not open it as a remote destination.

Body-profile clearance checks known headroom and swept volumes. Missing current
facts produce `UNKNOWN_GEOMETRY`, not air or proven disconnection. Regional
invalidation includes changes between unknown, solid and withdrawn support even
when their aggregate occupied positions are equal. The current block catalog
positively admits declared full cubes and known empty shapes; other shapes are
conservative obstacles with no new floor permission. Arbitrary voxel shapes,
modded block states and unsurveyed world geometry are not certified by this cut.

Immutable geometry revisions precompute their hash; equality still compares
complete facts. An unchanged planner view does not rebuild its deferred queues.
Caravan departure and reprovisioning validate the retained outward/return paths
against current group geometry before reuse. Invalid evidence requests a new
plan with the ordinary typed wait; food need is recalculated from current time,
roster, cargo and actual supplies. Neither reuse nor route readiness authorizes
departure without sufficient provisions or changes replay into route searching.

Economic trip selection reuses its exact immutable reservation prefixes during
capacity backtracking. Container capacity projects local physical quantities,
with bounded caches; reservations do not repack unchanged stock. These are
derived accelerators, never another stock ledger or consent/payment authority.
Implementation and source/runtime evidence remain ledger-owned.

### Shared layered pedestrian geometry (2026-10-13)

This cut supersedes the single-surface limitation of the 2026-10-12 cut below.
The common immutable geometry exposes all independently known support levels
at X/Z. Its scalar highest-level query is a presentation preference, not route
authority. Activities provide goals, actor profiles and task permissions; they
do not choose terrain levels or maintain family-specific geometry/pathfinders.

Natural, road, local and source-site surfaces compose without overwriting a
different level. Exact removed supports and retained AIR declarations exclude
obsolete floors; an overlay cannot resurrect them from bootstrap terrain. A
support, body clearance and swept step clearance are separate facts. An upper
floor blocks a lower actor only where it actually intersects the actor's body.
Stacked floors do not create vertical edges: connections require adjacent
supports and the common profile-bound traversal proof. Directed drops cannot
become bidirectional components. Unknown endpoint levels remain UNKNOWN_GEOMETRY;
known removal/obstruction remains NO_PATH.

The sparse chunk index, regional graph, border and directed local portals,
refinement, receipts/hints, actor reconstruction contact, waiting/egress,
resource access and group assembly use exact levels. Mining-front preference
may still select one working surface per column; it is not navigation knowledge.
Body reconstruction keeps the existing same-column, one-step settling rule;
layer selection grants no teleportation or body authority.
The existing bounded adjacent birth-placement capability uses a separate
projection edge: the historical origin may be obstructed, but the proposed
contact must be known, profile-fitting and adjacent. Subsequent connections
require ordinary traversal. It applies only to missing-body admission under
the existing lease/body authority, never locomotion or relocation of a live actor.

Regional surveying, layered edge construction and local refinement are resumable
within the existing cooperative turn budget. Limits are explicit: 64 declared
levels per column, 4,096 clear supports and 32,768 directed edges per region;
exhaustion returns SAFETY_LIMIT rather than truncation or NO_PATH. The shared
cache keeps at most 2,048 regions, 524,288 support slots (unfinished builders
reserve their maximum) and 64 unfinished builders. Existing search/result/route
ceilings, actor profiles and per-region invalidation remain in force. Dense
multi-level regions may need more slices; no increased tick budget, new workers,
chunk forcing, eager world voxel scan or measured CPU/TPS improvement is claimed.

Knowledge remains derived from retained declarations/observations. This is not
a claim of discovering every floor in arbitrary unexplored Minecraft terrain,
nor a new persisted world representation. HOT reobserves native geometry using
the shared navigator; COLD cannot invent missing levels. Deployment and full-pack
product evidence are recorded separately in CONTINUITY.md.

### Shared geometry, incremental detail and calculation workers (2026-10-14)

Accepted scaling scope is in `performance-operations.md`, directions1–5.
`PedestrianGeometryRevision.scope` identifies the exact query policy;
`geometryScope` explicitly identifies compatible regional geometry. Regional
facts include local passage restrictions/overlays, world epoch and body profile.
Equal terrain identity alone cannot grant a different task's access. Reuse is
conservative for providers without an explicit broader geometry identity.

The detail horizon is part of the volatile calculation address and its wake.
`FOUND` still means the exact requested destination; `SEGMENT_READY` carries a
bounded connected prefix of a proven itinerary, not arrival or a complete path.
Full-path admission callers do not accept that prefix. Shipment/group COLD
movement consumes bounded detail through the existing timed-segment owner and
preserves formation hints, service access, physical custody and current UAE.
Local geometric loops in composed hints are erased by shared path composition,
with work-accounted removals during cooperative calculation.

Regional portals can be retained without refining distant cells. Compatible
continuations may join a known trunk in an intermediate region and refine only
their requested horizon. Changed/unknown/incompatible hints fall back to the
ordinary bounded search; they are not negative reachability proofs. Corridors,
portal itineraries and their dependency maps have independent retention caps.
The upper-level graph combines intersecting proven regional chains, with
component-aware directed arcs and shortcuts spanning at most sixteen regional
transitions. A new destination pairing can use several retained chains; this
is not restricted to an exact-destination cache. Worker snapshots freeze the
available graph between slices; only server acceptance publishes new trunks.

### Economic estimates versus actual trip preparation (R165, 2026-10-15)

Trade compares candidates using `REGIONAL_ESTIMATE`: a connected directed
regional itinerary and approximate edge count, without refining every region
into a cell path. `ESTIMATED` is a distinct result carrying no movement cells.
Its query/cache/wake identity includes the requested detail; it cannot satisfy
`FOUND`, `SEGMENT_READY`, body-profile admission, arrival or a food reservation.
Known obstacles and missing geometry retain their normal refusal meanings.
Intra-region distance is an estimate, not an upper bound or a food guarantee.

Quotes first establish quantities, prices, stock, funds and receiving capacity
on immutable drafts. Only the selected candidate prepares actual crew, access,
round-trip provisions and transport. Pending preparation remains pending rather
than trying every crew/animal/quote as though the first were impossible. A
definitively infeasible load can backtrack to a smaller dispatchable prefix or
another offer. No draft reserves canonical goods or assigns canonical actors.
Planner diagnostics expose detail kind and requested maximum cell horizon.

The existing movement consumer still refines bounded segments (currently up to
4096 surfaces) and preserves the final goal across continuation. This change
does not reduce that horizon or replace full provisioning proofs with estimates.
Regional cache construction can still be expensive on first use; no assertion
of an empty queue, constant-time estimates or measured server speedup follows.

Whole-trip expedition provisioning remains a complete-route admission consumer:
it must budget the return journey, not mistake the next movement leg for the
whole trip. Its exact path proof is run-length encoded by shared
`PedestrianPathProof`, with up to65534 edges, independently of the4096-surface
timed-leg bound. Run compression changes neither route length, food need nor
geometry validation. Initial forecast selection may request full detail; it is
not a per-tick movement requirement or a promise of zero-cost trip admission.
Schema287 rejects earlier disposable snapshots/WAL; no old-format decoder is
retained. Movement receipts and their recovery bounds remain unchanged.

The adapter owns two bounded calculation workers and at most eight outstanding
slices; no unbounded task queue or caller-runs overload fallback is allowed.
Each slice receives captured immutable knowledge and a deterministic work cap.
Different region builders run outside the common cache lock; one same-region
builder is shared without blocking another search on it. Cached body-volume
lookups hold their lock only for lookup/publication, not geometry computation.

The server publishes completed slices in submission order, not worker finish
order. A changed view can replace the request while its slice runs without
waiting for the search lock; acceptance checks all read-region dependencies
before exposing the result or retaining its shared itinerary. A changed
dependency restarts that calculation; an unrelated revision preserves it.
Workers cannot publish canonical events, assign domain priority, load chunks or
drive bodies. Volatile readiness may take different host turns; actual chosen
routes are retained in existing receipts, and replay never reruns workers to
rediscover them. Shutdown cancels optional work without waiting on geometry.

Presentation demand indexes both an actor's canonical base and every chunk in
its retained COLD movement/meal segment, then applies the existing exact as-of
position and distance checks. Advancing time alone does not rebuild those chunk
memberships. Changed actors/segments replace their footprint; retirement removes
it. Bounded index overflow uses conservative candidates, never hides residents.
This does not force-load terrain, replay missed motion or grant physical custody.
Source/recovery/native evidence and remaining scope are ledger-owned.

### Shared pedestrian quality/throughput cut (2026-10-12)

The five accepted improvements preserve the current adult-pedestrian capability,
UAE/body authority, service permits, durable route/effect evidence and unknown
terrain policy. They introduce neither block destruction nor a second navigation
engine, crowd authority or multi-level terrain representation.

1. A native shortest path rejected by hard scope is not proof of impossibility.
   The common native provider may search a bounded alternative with that same
   scope enforced during expansion. An accepted scoped terrain route still
   passes the common living-body avoidance and physical-path policy. Failure of
   terrain search alone cannot manufacture evidence against a nearby pedestrian.
2. Same-direction motion uses retained-path headway. Actual crossing motion may
   receive a short wait bounded by the existing local retry interval; persistent
   or opposing blockers continue through native detour and registered courtesy.
   Waiting neither grants arrival nor resets a no-motion deadline as progress.
3. HOT may retain derived coordinates/scope and suffix distance for its current
   native path. Check every in-place node replacement and length change before
   reuse. Initial/replaced paths require full admission. The immediate next steps
   and destination still reobserve loaded chunks and fluid; an immutable scope
   proof is not physical-world currency. Native collision/step semantics and
   current execution/body permission remain active. Nearby-body queries may be
   reused only under the same actor pose, path/node and physical turn. These
   bounded volatile caches have no persistence or COLD authority and retire with
   their actuator.
4. Known adult-pedestrian transitions require adjacent clear supports with
   permitted grade plus upper-body clearance above the lower side of a step.
   Region components, border portals, retained-hint reuse and accepted-route
   validation use this same query. A future different body/capability requires an
   explicit corresponding geometry policy, not a family-specific pathfinder.
   This is improved single-surface knowledge, not tunnel/bridge/multi-floor support.
5. The cooperative work account distinguishes regional surveying/component
   construction, an existing regional cache lookup and local path refinement.
   Reusing a component must not spend its construction charge again. Per-slice
   bounds, fair rotation, exact dependencies and all memory/safety ceilings remain
   enforced. Declared work counts are not measured CPU or whole-server speedup.

Source adoption and focused native checks are recorded in CONTINUITY.md; this
section does not certify live deployment, M3, congestion-free movement or TPS.

### Hierarchical known-route planning (2026-10-06, accepted, implementation in progress)

Long-distance goals and local service/field approaches enter one reusable
geometry-only planner. Activities supply explicit goals, capability and legal
facility/task scope; they do not select search radii or own obstacle rules.
Connected regions and witnessed traversable portals form the coarse graph.
Local refinement uses the same known support, clearance and grade rules;
neighbouring tile coordinates alone never prove a connection. Roads may inform
geometry/cost, but are not the only admissible route. Unknown geometry is not
silently declared traversable. No fixed 1024-block search radius defines the
semantic maximum journey distance.

Search has explicit bounded work slices and bounded request/cache memory.
PLANNING, unreachable geometry, missing knowledge and exhausted safety budget
are distinct outcomes. Equivalent immutable-geometry/start/goal/capability/scope
queries reuse derived success/failure evidence; actor/permit occupancy remains
current and independent. Geometry changes invalidate affected derived knowledge.
A failed search is not restarted at the movement cadence without a changed
dependency or explicit transient retry policy. Derived caches own no body,
resource, access permission or domain outcome.

A completed plan can be accepted only under the exact current producer-declared
execution/goal and geometry view. The canonical transition retains its travel
checkpoint; reducer and WAL recovery validate the retained legal route rather
than rerunning an asynchronous search. Interrupted planning/results cannot
overwrite a newer goal. HOT uses bounded physical legs through the existing
shared Minecraft provider, and COLD advances the same goal from route/time
checkpoints without physical chunk loading or per-cell WAL history. Arrival at
a route intermediate cannot complete the activity's semantic goal.

Resident meals and shipments are the initial connected consumers. Meal policy
still owns food authorization/selection, service coordination owns short access,
and generic routing owns distant travel. No courier-only teleport, meal-only
radius enlargement or parallel movement controller is an admissible repair.

Implementation boundary (2026-10-06): `PedestrianRouteGeometry` supplies an immutable
world view; `PedestrianRegion` computes real connected components within 16×16
regions; `HierarchicalPedestrianSearch` searches witnessed border portals and
refines an adjacent support route. `CooperativePedestrianPlanner` bounds requests,
cached routes/components and work per advance, fairly rotating pending searches.
The server owns this calculation lifetime and advances one bounded slice per
ordinary physical turn, including fast-forward turns; no worker owns Minecraft,
canonical time or domain writes. A geometry revision cancels obsolete pending
queries. Repeated same-view rejection is a cached result, not another full search.
Synchronous isolated calculations and remaining local owners use the same search,
not the removed local-versus-journey radius split; their conversion to deferred
admission is not claimed by this cut.

Meals, trade reachability and shipment movement request deferred planning. Query
readiness is not access permission or arrival. Initial COLD movement events carry
`PedestrianRouteReceipt`; exact execution/goal/phase/departure and current legal
geometry are checked before retaining a `TimedKnownRoute`. Recovery consumes that
receipt without needing a warmed calculation cache. The actual retained departure
may refine only its own column by at most one support level, preserving the
existing witnessed-start rule; this is not permission to invent remote support or
clear an observed obstruction. HOT retains the existing shared native leg follower.

Safety bounds remain explicit: 4,096 surveyed regions / 16,384 components per
search, 65,535 route supports, eight pending requests, 128 completed results and
131,072 retained result supports; the shared component cache retains 2,048 regions.
Budget exhaustion is `SAFETY_LIMIT`, not a global impossibility proof. Durable
movement legs remain capped at 4,096 supports. Shipments checkpoint bounded
prefixes under the original goal; intermediate arrival does not unload cargo.
Meals currently explain `MEAL_LEG_RETENTION_LIMIT` rather than accepting a longer
durable leg. This is sufficient for the current 1,024×1,024 world and the focused
3,000-block router fixture, not a claim of unlimited-world meal integration.
Changing event wire shape explicitly advances persistence envelope 97→98; disposable
test worlds use a fresh schema, not compatibility repair. Source/component checks
and live diagnostic deployment are distinct from full-pack product acceptance.

### UAE execution authority (2026-10-03, adoption in progress)

PM-UAE001 separates the current actor execution from movement goal identity and
physical body epoch. A caller submits a goal under its exact admitted execution
(actor, activity kind, owner, generation); navigation validates that authority
before accepting a new actuator command. Observations carry the same identity,
not merely an actor and route revision. Replacing an activity fences its old
locomotion results without discarding outstanding possibly applied resource
operations. The common actor-body lifecycle, not ambient or scene membership,
owns the physical representation. This does not replace pathfinding, supported
surface geometry, task scopes or COLD knowledge guarantees below.

### Single HOT locomotion owner (2026-10-01)

The user requires every target-directed HOT actor movement, including ambient
work/guard/patrol travel, assembly, service, medical, production and tactical
scene movement, to enter the shared navigator. Retained topology families may
still issue their next mandatory checkpoint with an explicit restricted scope;
they may not implement another physical path follower. Ordinary gravity and an
already-arrived stationary work gesture do not select destinations or move an
actor between stations. This supersedes the earlier phased-adoption permission
to retain parallel active custom movement for other families below.

Navigation acquisition retires only the preceding actuator's local directive,
never the route/leg it is acquiring. Repeated same-goal refresh preserves local
leg and in-flight motion. Path exhaustion is not observed arrival and cannot
by itself withdraw physical integration from an unfinished jump. Explicit stop
and ownership handoff retire native movement inputs/jump commands as well as
the path. The implementation is under migration; this decision is not a claim
that all active callers already conform.

### Accepted HOT route-policy correction (2026-10-01)

For goal-migrated pedestrians distinguish hard task restrictions from an
ephemeral route hint and an accepted physical-path corridor. The caller supplies
the versioned semantic order, a bounded known-route hint and the authoritative
world/task scope. It does not select micro-waypoints, build an inflated stripe,
or decide local obstacle avoidance. The shared HOT route follower chooses short
physical legs; intermediate arrival never completes the semantic order. An
unreachable hint support may be bypassed toward a later support of the same
route, never a different work target or mandatory semantic checkpoint.

The registered Minecraft provider searches naturally available terrain and one
shared pedestrian policy validates the candidate against hard scope, loaded
nodes, permitted movement medium and finite path bounds. A valid detour outside
the preliminary route stripe is accepted. Only after acceptance is a discardable
local corridor derived from the physical path; changed native paths pass the
same policy before that corridor is refreshed. An explicit topology/formation
envelope remains a hard restriction for families that require one; it must not
be silently widened or reinterpreted as an advisory hint.

Path unavailability, forbidden scope, unsupported medium, unloaded physical
nodes and exhausted path bounds have distinct explanations. Failed local
queries back off before retry; creating another path is not progress and cannot
renew the same no-motion deadline. A local query miss is not proof that no
global route exists. Domain owners retain work/blocked-goal decisions and the
service coordinator retains station access. Physical navigation owns no meal,
crop, custody, schedule or authority transfer.

COLD continues from retained known geometry without requiring first chunk
loading or reading unloaded Minecraft blocks. An unavailable HOT leg is not
permission to advance a concurrent COLD copy: the existing exact-body checkpoint
and authority-release protocol owns handoff. HOT-discovered detours do not
silently become COLD route knowledge. Unknown natural terrain still requires
the declared autonomous knowledge/approximation policy, not invented evidence.
This amendment supersedes earlier references below to a *precomputed route
stripe* as a hard restriction for goal-migrated actors. It does not waive true
task/topology restrictions or claim completed native/player acceptance.

Separate *what an actor intends to do* from *which physical blocks it walks
through*. The canonical process owns its exact actor, task, semantic work
targets (a revisioned target pool for area work), completed outcomes, custody, capability, authority epoch and
current movement goal. A target is a typed work cell, port or bounded arrival
region with a layout/topology revision and an arrival contract. The physical
micro-path and locomotion state are not canonical work progress.

A shared provider-neutral navigation boundary accepts one current goal and
returns `IN_PROGRESS`, observed `ARRIVED` with the exact legal station,
`BLOCKED` with cause/evidence, or `AMBIGUOUS`. It neither selects the next
task nor awards work, resources or arrival. An ambiguous match of multiple
stations cannot be converted into an arbitrary first arrival. Its HOT
pedestrian implementation uses Minecraft pathfinding and
ordinary entity movement within the declared hard capability/task scope;
Minecraft goals must not acquire an independent task or economy authority.
The path is ephemeral, may be recalculated after a real local obstruction and
is validated against hard scope, not an advisory route stripe. A path that exits
a true restriction is not an authorized detour. A different capability (swimming, flying, rail) requires a
declared provider, never an implicit fallback.
For pedestrian station arrival, the common provider distinguishes an observed
support cell from a settled goal: the body's complete horizontal footprint must
fit the named goal column before its path stops. Merely entering that cell can
leave the preceding station occupied and deadlock a following unit. This is a
shared physical arrival rule, not patrol, warehouse or recipe policy; common body
inspection still records the actual supported position without snapping it.
Minecraft's completed path node is not this semantic arrival. After native
node tolerance ends a path on the named support, the same authorized provider
uses Minecraft MoveControl to settle inside that station, checking physical
clearance and retaining the original no-progress deadline. It cannot award
arrival, select another goal, teleport, or activate a parallel locomotion owner.
The envelope names *support blocks*, not feet blocks: a pedestrian's declared
one-block grade latitude includes support one block below or above the current
support where real collision and headroom permit it. A lower-floor detour is
not flight or a new task goal.

COLD uses the same actor, task, semantic goal and completed work. It advances
only against retained known geometry and declared bounded travel/labour costs;
it does not call Minecraft navigation or inspect unloaded blocks. An observed
player/world edit invalidates the affected knowledge and is binding in both
modes. Unknown geometry uses the family's explicit bounded knowledge/replan or
abandonment policy, not invented exact evidence. The current actor location and
progress are retained at hand-off; entering HOT never restarts the job or
teleports an observed body. A later no-observer admission materializes the
same actor at its current COLD position.

At physical admission the projected COLD cell remains the preferred birth
position, not an exclusive occupancy reservation. If another body occupies it,
the registered movement owner supplies its current known geometry and authorized
passages; shared placement enumerates connected supports within the existing
one-cell local collision latitude. The physical provider verifies actual support,
headroom, living-body occupancy and a connected path back to the retained origin.
Unknown terrain, physical separation or a fully occupied local zone defer admission.
Only the common body owner records the selected actual birth; neither admission
nor formation grants travel progress, semantic arrival, cargo transfer or payment.
This avoids a COLD-to-HOT circular wait where a missing peer cannot appear on an
occupied road cell and its already-present teammate correctly waits for that peer.
Already indexed bodies are never relocated by this admission policy.

Placement proposals are bounded geometry, not a batch of route searches. The
physical selector checks the retained exact support first; it requests the
owner's selected access proof only for a physically usable alternative, before
body insertion. A terminal NO_PATH rejects that proposal, while PLANNING,
UNKNOWN_GEOMETRY and SAFETY_LIMIT retain a placement wait, not permission to
insert or skip to an unrelated route. Admission/replay still validates the exact
selected proof. Ambient purpose selection inspects route-free activity intent;
only the activity producer prepares an executable meal route. Presentation must
not enqueue speculative meal-clearance searches or let ordinary planner
backpressure become a fatal physical-turn error.

Canonical goals are not physical paths. A workstation may be a bounded set of
legal supports adjacent to an interaction target; exact feet-cell equality is
required only when that interaction really has one atomic station. The
registered navigation provider chooses a legal support *within the declared
goal and envelope*. Only a matching observed arrival permits the process to
prepare and confirm a physical action. HOT path recomputation never advances a
work cursor; COLD never fabricates a physical receipt.

### Known pedestrian geometry and service access

A task issues an actor, capability, versioned goal and legal station set. It may
name an authored facility passage or field-work envelope, but may not assemble
its own raw blocked-block set or decide that another moving actor is permanent
terrain. A pure, revision-bound, read-only route-knowledge provider derives
surveyed support and hard physical/structural obstructions from authoritative
plans and exact observed post-states. A `PhysicalDelta` alone records a changed
cell, not its final block state: until that state is known, the provider must
treat an affected route cell as an epistemic gap, not assert that it is solid
or silently walk through it. It exposes one bounded route operation and may reuse
one immutable view while considering several legal stations; it stores no
second map, actor ownership or work outcome. A field crop/work-cell condition
is a typed field overlay, not a generic obstruction inferred from an actor's
position. A changed physical access cell cannot be cleared merely because its
facility passage was authored.

The service-access coordinator independently owns admission to the exact
shared throat/station. Long approaches and exits may overlap in time; a permit
does not reserve the entire journey. HOT Minecraft navigation handles transient
local actor avoidance within the retained envelope. The canonical movement
owner handles COLD timing, HOT hand-off and observed arrival, while the issuing
activity resumes only on a matching outcome. Neither the geometry provider nor
the coordinator may select the next job or award a meal/work effect.

The reusable COLD implementation is `KnownPedestrianRouteKnowledge`: tasks
declare an exact canonical facility and `EXTERIOR` or `PUBLIC_ACCESS` reach;
the provider validates that facility, takes its port from the same
`FrontierTraversalPlan` used by topology, derives structural/observed route
knowledge, and calls one bounded pedestrian pathfinder. The existing hall,
depot, workshop and infirmary ports are accepted without a route-case switch;
only depot/workshop currently have active route callers. Field work adds
its current canonical CellId/soil/crop overlay to that same provider, not a
second pathfinder or caller-assembled block set. New facility services reuse
the contract by supplying a declared `FacilityTraversalPort`; a new kind of
area may add a typed authoritative overlay, never task-owned raw obstacles.
This source architecture does not itself prove HOT movement, route recovery,
throughput or player-visible product acceptance.

## Field-worker policy

- The durable field plan names layout revision and stable CellIds. It accounts
  each cell once as harvested, repaired/planted, already absent, obstructed or
  retired. Completed work is a count of outcomes, never the next layout index;
  the selected CellId is explicit. A route cursor must not be the work ledger.
- The next eligible CellId supplies a work goal. The navigator selects a safe
  supported work position and a bounded local path. After observed arrival,
  the field owner checks the *current* crop/soil and exact actor hand before a
  one-time work effect. A crop removed by a player contributes zero yield.
- A foreign block occupying crop or support remains foreign. A typed
  obstruction observation marks only that CellId unavailable for this pass,
  with coordinates, cause and revision; the farmer continues to other reachable
  cells without walking through it or inventing wheat. Clearing it later may
  make it eligible for a later growth/repair cycle. An obstruction of a transit
  edge is distinct: attempt a bounded legal local replan; if none exists,
  retain a job-owned blocked goal with exact current station, target, cause and
  route/layout revision. COLD cannot consume the blocked edge merely because
  the HOT scene released. The block is cleared only by a new matching physical
  observation or an explicit valid route revision, never by a timer alone.
  A finite path/no-progress deadline establishes the blocked disposition;
  repeated path creation or changing error strings cannot reset that deadline.
  This condition is visible as `route blocked` for the local job, not a whole-
  site reconciliation conflict or an indefinitely false `harvesting active`.
- After the last eligible cell, the same actor carries the actual positive
  batch to an authorized depot service goal. Empty yield closes without a
  synthetic item. Physical hand/chest custody and durable receipt remain exact.
  A full hand pauses further yield until its part is delivered.
- The board/diagnostic projection distinguishes travelling, working,
  obstruction, awaiting evidence, delivery and completed outcomes. It cannot
  display `harvesting in progress` forever for an unreachable goal.

## Adoption and evidence

The existing retained per-cell route and custom `NoAI` actuator remain
historical implementation, not a permitted second long-term path. Migrate in
one connected farmer vertical: canonical goal/work separation; bounded HOT
Minecraft navigation; COLD goal travel; typed arrival/obstruction and replanning;
field/custody/restart continuity. Do not mark this design implemented because a
new interface exists or one route test passes. Other families adopt the same
contract only after this vertical proves it; no fleet-wide rewrite is implied
before that proof.

Minimum discriminators: ordinary multi-cell harvest and depot delivery; stone
replacing one crop and stone blocking only a transit support; no false yield or
whole-site conflict; clearance and later cycle; first ingress after several
COLD work steps, repeated HOT/COLD hand-offs, graceful and hard-crash recovery
at an in-flight effect; irregular/non-flat field and bounded path; no
observed teleport, no one-cell stop/start cadence, no unmanaged vanilla goal;
current worker/CellId, blocker and motion outcome visible in one causal trace.
Focused domain/adapter tests precede a relevant native scenario. Native success
is not M3/player acceptance and a document is not runtime proof.

## Connected migration of the farmer (implementation boundary)

At adoption, `ResourceSiteHarvestJob` persisted `TraversalTopology`,
`cropRouteCursors` and `traversalCursor`. Those fields were a movement
cache/history, not an acceptable permanent representation of the work goal.
The connected farmer migration preserves the CellId, hand and depot receipts:

1. Introduce a typed retained semantic goal derived from the next unaccounted
   CellId or depot service port, with job/worker, layout revision, capability,
   exact arrival contract and a bounded set of legal supported stations. It
   does not contain a path or choose the next task. The work cursor changes
   only on a typed crop outcome, never because a physical waypoint was crossed.
2. Retain the actor's current supported body and current goal at HOT/COLD
   transfer. COLD may compute a deterministic next known support toward that
   same goal and update the actor there at its scheduled travel cost; any
   route cache is derived and discardable, not a serialized work ledger.
   Unknown/invalidated geometry stays blocked or waits for observation; no
   fabricated loaded-world receipt.
3. HOT gives the goal's legal station set and bounded support envelope to
   Minecraft navigation. It may re-path locally but cannot run vanilla task
   AI, select work, award arrivals or leave the envelope. Record one observed
   goal arrival (plus physical work receipts), not one WAL event per route
   support. On demand loss, capture the same actual supported body and
   remaining goal before releasing the scene, including mid-travel; do not
   restart the goal from its original station.
4. Migrate all farmer reducers, admission/scene, diagnostics, WAL and snapshot
   together. Do not leave a second active traversal authority or a fallback
   that silently converts a goal into the old per-block corridor. Keep a
   deliberate format/version boundary for old disposable worlds.
5. Verify a multi-cell HOT field/depot journey, several COLD steps before
   first ingress, HOT→COLD→HOT mid-journey, local obstruction/clearance,
   zero-yield blocked cell, full-hand delivery, graceful/hard recovery and
   irregular terrain. Compare actor ID/body, CellId ledger, custody and
   physical scene, including smooth client motion; one focused green test or
   final-cell skip is not this acceptance.

This is a migration prescription, not an assertion that steps 1–5 already
exist. The earlier bounded Minecraft provider and native final-cell HOT skip
are useful evidence for the movement and obstruction seams only.

Implementation checkpoint (2026-09-25; source integration, **not** product
acceptance): the farmer's normal COLD scheduler now derives an ephemeral known
path from its retained actor body and emits a typed goal-step event, not one
work-cursor event per physical support. The HOT scene asks Minecraft navigation
to pursue the current legal goal station inside a bounded support envelope;
observed arrival is one goal event. Mid-journey HOT release retains the actual
supported body. A missing known COLD path becomes a durable local goal hold,
visible to diagnostics. For a blocked movement goal, HOT now probes a bounded
start-to-goal latitude before falling back to a long, thin known-route envelope;
mere path creation does not lift the block. Only an observed HOT goal arrival
atomically clears it, so releasing mid-detour cannot license COLD to cross
stale geometry. The command boundary no longer admits a new path-plan-only
clearance for a semantic movement block. New per-block HOT traversal commands
are also rejected; at that checkpoint historical route-clear and traversal
events still retained replay reducers. An alternate depot service port is accepted as a real return and as
the next batch's starting body. Crop work still requires its exact CellId and
physical receipt; HOT navigation itself awards no crop or yield. Preparation
and receipt now also require the actual canonical farmer body at that CellId's
legal work station; a stale transitional route cursor alone cannot authorize
either transition. A displaced-body negative regression passes.

Focused domain/codec/fixture and NeoForge unit tests pass for these seams;
focused native local-navigation (24/24, including a two-cell physical detour),
field-turns and harvest-support slices pass.
This does **not** prove a multi-cell HOT field-to-depot journey, repeated
HOT/COLD transfer, crash recovery, smooth client motion or player acceptance.
At this earlier checkpoint, `ResourceSiteHarvestJob` still serialized `TraversalTopology`,
`cropRouteCursors` and `traversalCursor`, and uses the cursor as a transitional
work gate. Legacy per-block reducers and cursor-based diagnostics remain.
The bounded rectangular latitude may be too large for a long diagonal goal;
that case deliberately falls back to known-route latitude and is not proof of
arbitrary local detours. Transit-support knowledge invalidation and TPS under
loaded multi-farmer motion still require evidence.
Consequently step 4 and the full connected migration are not complete; do not
promote this checkpoint to SA-09 or deploy it as accepted goal navigation.

Source checkpoint (2026-09-25, subsequent): `MovementOrder` is now a
provider-neutral bounded order carrying the declared owner, actor, goal
ordinal/revision, capability, arrival policy and legal stations. The farmer
adapts its existing CellId/depot goal to that order. COLD route selection uses
a shared pure pedestrian planner over the farmer's retained field knowledge;
the knowledge inputs no longer come from the legacy traversal compiler. HOT
passes the same order identity to the Minecraft provider so a changed order
cannot inherit an old physical control or retry deadline merely because the
coordinates happen to match. A typed bounded-route miss cannot disguise a
malformed retained terrain survey. Focused order/traversal tests and NeoForge
compilation pass. The order is derived, not a second durable authority; at this
earlier checkpoint the legacy job corridor/cursor and its work gate still existed. This was a
reusable navigation seam, not completion of steps 2–5 or RTS-style arbitrary
long-distance movement.

Latest source state (2026-09-27; **not player acceptance**): the active farmer
job no longer stores a route topology or waypoint cursor. The same retained
actor body and semantic CellId/depot goal drive COLD's known-geometry planner
and HOT's bounded Minecraft navigator. The HOT scene records a semantic goal
arrival or an interrupted actual support, not a per-block work advance. Old
work-target route failure may retarget to another reachable pending CellId;
the failed CellId remains pending, not harvested or skipped. A route failure
with no reachable alternative retains the typed local navigation block. Old
per-block traversal and route-renewal commands cannot mutate a new job;
the current snapshot/envelope schema deliberately rejects old test worlds.
Historic route classes and event registration remain for source/test history,
not as an alternate active movement authority. Focused domain, codec and
NeoForge tests and native local-navigation, field-turns and harvest-support
slices passed. Full field/depot and restart carriers, client smoothness,
obstruction/clearance and hard-crash recovery remain separate acceptance
obligations; no source-only pass proves them.

## Addressed calculation wakes (2026-10-07)

The R36 incident exhausted4096 retained command receipts;2834 were group-wide
navigation-ready notifications. Global calculation progress must not broadcast
durable commands to every LOADING/UNLOADING/refill group.

Each volatile calculation key contains immutable geometry/version, departure and
target. The producing scheduled process observes its own actual pending queries
and binds them to its exact declared successor ScheduledAction. A separate derived
index routes completion, negative result and invalidation only to these waiters,
coalescing repeated signals per continuation before admission. Peek/diagnostics
never register requests. A queued calculation resumes when an existing slot opens;
capacity changes are not broadcasts to unrelated owners.

The closed pedestrian-planning command owner requires an exact engine schedule
binding and can only move that retained continuation's due time. Its original
registered process still owns every decision, movement receipt and resource
effect. Replaced or cancelled continuations need no wake command. Already-due
runnable continuations need none either; an exact due continuation parked on
calculation still requires an addressed wake, fenced by its engine binding.
Technical results and subscriptions are rebuildable memory, not WAL history.
Only ordinary canonical scheduling/owner outcomes remain durable.

### Bounded throughput and eligibility (2026-10-12)

Worker admission, work-permission checks and yield intent inspect nutrition,
source candidates, authority and retained route evidence; they must not request
meal paths. The actual selected activity owns food clearance/path preparation.
Higher-priority work opportunity probes run under the retained-only navigation
inspection capability: READY, UNAVAILABLE and UNRESOLVED are distinct; missing
evidence starts no search and acquires no resident, resource or continuation.
Only a ready higher-priority opportunity fences executable lower-priority work.
Actual family admission still plans and validates its own selected offer.

The cooperative planner spends the existing shared turn budget across queued
searches. A short terminal result releases its remaining budget to peers;
unfinished searches rotate fairly. Active/deferred/result/cache ceilings remain
unchanged. No background unit or route result may advance canonical time.

An actual process blocked on its declared PLANNING dependencies parks its exact
retained successor through common scheduled admission, not repeated WAL retries.
Result/invalidation wakes are coalesced and remain retained under optional
notification pressure. The original family rechecks current facts on wake.
Recovery reconstructs this derived dependency index through the registered
producers; no additional durable route queue or format migration is introduced.

Read-only diagnostics expose active/deferred counts, work/completion counters,
oldest wait age and a bounded oldest-first list with exact endpoints, phase and
per-search work. Age uses host planning turns, explicitly not canonical ticks or
a product timeout. These measurements reveal a long wait instead of declaring
success, silently converting it to absence, or imposing a false failure deadline.
This cut does not claim zero latency, native acceptance or measured TPS gains.

Restart reconstructs dependencies once through explicitly registered
calculation-bearing producers. Owner previews may evaluate their retained review
at its due instant, but their proposed events are discarded: no world clock,
actor, resource or assignment is advanced. Real reconsideration runs normally at
the current canonical instant. Recovery does not replay movement or wake all
caravans merely because they share a mission stage.

Points4–5 extend the same contract: kernel-owned read-only retention capacity
counts expiry exactly as submission does, without checkpoint serialization or
receipt mutation. Optional wakes have a safety ceiling of8 commands per server
invocation and preserve the final quarter of both command-receipt and transaction
capacity for causal work. Completion-order coalesced waiters remain pending until
accepted. Capacity rejection defers optional work; identity/invariant failures
remain explicit. A physical turn/stage waits for quarter-capacity causal batch
headroom before starting; ordinary canonical time remains runnable, so old
receipts expire naturally.
The capacity view is not an atomic reservation for an arbitrary physical batch.
Recovery evaluates receipt retention at the verified replay's final instant,
using the same inclusive expiry cutoff as live admission. A snapshot plus WAL
can legally contain more historical receipts than the active-window ceiling;
expired receipts must not prevent recovery. Active duplicate/capacity violations
still fail explicitly. This changes neither WAL contents nor domain state.

An accepted wake schedules normal reconsideration on the next canonical tick;
it never executes a world outcome inside notification submission or produces a
tick-zero owner review. Already-due/next-tick owners require no optional command.

One typed MovementPermission supplies both navigation gating and explanation:
allowed, inactive participant, spatial/progress formation stretch with exact peer,
mission stop, pending refill or food-stock requirement. The mission Strategy owns
mission reasons; the generic cohesion mechanism owns formation reasons. Group
diagnostics combine observed current HOT bodies and retained COLD projections,
read only cached route evidence, and report loading/refill service waits.
Native path holds retain their separate reason. Performance reports pending/
ready-deferred waits and admission capacity. Diagnostics never start searches,
declare arrival or repair the world. A normal explained hold is not itself proof
of a hang; correlate repeated observations with the existing progress obligation.

### Mixed-provider formation and pedestrian following

Formation consumes current positions as of one decision instant: observed HOT
feet under the exact running body epoch and projected timed COLD positions.
A retained HOT canonical checkpoint is historical, not a current remote peer.
Missing physical observation is explicitly `POSITION_UNAVAILABLE`; no guessed
position may start a background leg or manufacture arrival.

The registered movement provider declares its position dependencies. The common
native adapter supplies their bounded read-only observations; it does not inspect
shipment stages or discover rosters. An accepted mixed-provider COLD route start
retains the exact HOT witness, departure instant and route receipt in one event.
Replay validates that witness and receipt without native reads or another path
search. No per-frame pose history or periodic HOT-position WAL stream is added;
ordinary pure COLD legs retain their existing scheduler and sparse route clock.

Formation ordering and catch-up use one cumulative 3-D along-route progress
metric, including corners and U bends. Spatial separation can enforce the hard
envelope but cannot reverse the ahead/behind ordering using straight-line distance
to the destination. Exact adjusted-progress ties use declared formation slot order.

The common HOT pedestrian layer keeps moving same-direction neighbours out of
the static obstacle graph and regulates local headway on the retained native
path. Stationary/crossing occupants remain physical avoidance/yield candidates;
terrain, task scope and service-access authority are unchanged. Intentional zero
headway pace pauses the local no-motion deadline; released waiting time is not
retroactively a path stall or evidence of actual body progress.

Group diagnostics expose the exact latched current-goal HOT permission,
`decisionSource`, position availability, exact peer and measured progress/spatial
gaps with the actually applied hysteresis limit. Missing HOT decisions are not
replaced with a hypothetical fresh allow. Timed COLD and calculated observations
are explicitly labelled. Requested pace is not measured velocity; native traffic
and path holds retain a separate explanation.

Focused source/kernel/restart verification is not a live TPS, full-trip,
player/HUMAN or M3 acceptance claim.

## R162 — native collision facts and fractional contacts

One platform adapter translates Minecraft collision shapes into immutable local
boxes plus complete block-state identity and a separate safe-medium verdict.
The navigation process owns retained observations and reusable state definitions;
work families contribute current block facts through the geometry capability.
They do not maintain lists of stair/slab exceptions or select native collision
rules. Definitions resolve known COLD blocks without loading their chunks.
Observed samples cannot override a changed canonical source block. Physical
delta restrictions remain separate and cannot be opened by a collision sample.

SurfaceAnchor continues to identify the semantic support block. NavigationContact
is a derived fractional feet pose; actor identity, body custody and movement
authority remain unchanged. The common profile evaluator checks actual body
width/height and continuous swept boxes, including overhead/protruding shapes.
The strategic graph retains one connected contact component per support; it may
conservatively reject a narrow sub-cell passage, but cannot jump between disjoint
ledges. Route serialization validates bounded adjacency, not integer feet height;
current profiled geometry still supplies actual permission to traverse.

Native observation reads only loaded chunks. Changed knowledge is invalidated
before a physical write and refreshed in bounded batches, preserving uncertainty
across crash/recovery. Geometry maps structurally share unchanged regions and
regional route revisions account for shape/state changes even when a coarse
occupied-block set is unchanged. Durable schema288 requires a fresh test world.
If the durable fence cannot be admitted, the write is refused with a diagnostic.
Native destruction preflights this same fence before vanilla creates item drops;
rejecting only its later setBlock would duplicate resources. This is geometry
admission, not a replacement for resource/field owners' mutation witnesses.

Retention is explicitly bounded (262144 observation cells, 4096 definitions;
512 entries per durable event, at most125 pending samples per observation turn).
These are safety ceilings, not an unlimited exploration claim. There is no silent
eviction of unknown fences or source provenance. Reaching a ceiling requires an
explicit retention-policy extension, not treating forgotten terrain as air.

Supported inputs are bounded, state-resolved voxel collision boxes. Dynamic or
entity/equipment-dependent shapes, block-entity queries, missing dependencies,
and shapes beyond the supported envelope return UNKNOWN, never an empty shape.
Position-offset shapes are observed at their actual coordinate, not published
as position-independent definitions. Doors are not automatically opened; fluid
travel, climbing and digging require explicit future movement capabilities.
This is a reusable geometry boundary, not a claim of complete compatibility with
every third-party block or an exhaustive sub-voxel motion planner.

R164 observation correction: unavailable chunks produce no sample, not an
UNKNOWN observation that overwrites retained COLD facts. Bounded pending requests
rotate so unavailable neighbours cannot monopolize observation; actual pre-write
unknown fences remain durable. Self-state block writes fence their changed cell
only; the route revision owner expands its affected collision halo. Regional
comparison invalidates only genuinely changed positions, not every recorded
position sharing a changed chunk. Adapter definitions are revalidated once per
runtime, including previously unsupported definitions. Native support hints are
validated against actual collision contact; unchanged-pose contact may bridge
unavailable unloading terrain, never moved bodies or changed loaded terrain.
These rules do not heuristically repair an already corrupted saved actor pose.

R162 implementation and affected verification completed on2026-10-15 (uncommitted
source over605aa739). Final native local-navigation41/41, focused Frontier33/33,
NeoForge JVM735/735, guardrails and packaged build passed. Full native373/373
passed before the final preflight refinement; its affected boundary was rechecked
by the final slice. Actual mining/haul/closure and file-backed recovery also passed.
Native shape/local movement checks do not establish live full-world performance
or player/product acceptance. Live R161 was not updated.

The aggregate Java check is not green:1574 tests yielded21 failures; two new
test-contract omissions were repaired and reverified, while19 remaining failures
reproduce on unchanged baseline605aa739. Exact classes and baseline receipts are
in CONTINUITY.md and implementation build/r162-full-check-results. They remain
explicit existing verification debt, not waived checks or silently accepted bugs.

## Transit and terminal arrival (R237)

A route hint is an advisory pass-through target, not a work station. The native
provider may hand off near the accepted path endpoint to its next bounded hint
without publishing a domain arrival. The successor is searched from the actual
body and must pass the same scope, profile, collision and observed-terrain checks.
Exact supported/centred arrival remains mandatory at the retained semantic goal.

The shared pedestrian headway calculation supplies the full-pace body clearance
used by both formation spacing and native following. Group policy still owns its
minimum spacing, pace and stretch. Temporary co-flow intent is read from a live
accepted native path; a parked body has no such permission. Terrain and physical
collision remain authoritative. No special donkey actuator or caravan-only path
provider is introduced.
