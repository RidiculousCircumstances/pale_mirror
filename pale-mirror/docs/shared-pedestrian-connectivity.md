# Shared pedestrian connectivity

COLD travel, HOT route preparation and economic estimates use one derived graph
under `CooperativePedestrianPlanner`. Region keys include the exact local
geometry, body profile, bounds and access policy. A change elsewhere does not
replace a region. Missing geometry remains a knowledge dependency.

`PedestrianRegionTopology` compiles forward/reverse adjacency, components and
directed inter-component arcs into primitive arrays. This image can serve exact
local refinement as well as regional decisions. `PedestrianRegionGraph` is a
thin goal-field adapter; it retains no second object map of cells or edges.
The topology cache's byte accounting includes its travel witnesses and weights.
A bounded Guava weak-value directory also finds evicted images still held by
active searches or goal fields. It pins no graph memory, respects the same exact
keys and scope retirement, and falls back to ordinary preparation after collection.
Thus strong-cache pressure does not force another copy of a live compiled image.

`PedestrianCompiledGeometry` lets bounded local searches read completed images
and seams. It never starts a build or waits while reading. A missing image uses
the original bounded geometry probe. That path preserves short legal routes
when an unrelated dense part of the tile exceeds a full-region build limit.
Warm interchangeable local contacts use one reverse goal field. Economic
estimates count the path chosen on this same graph, including internal detours;
they are not promises of optimality, inventory capacity or arrival.

## Directed regional reachability

After the bounded local probes, regional A* prepares two resumable frontiers:
forward from the source and reverse from every known admissible goal component.
Reverse expansion reads incoming component arcs and incoming seams; it never
reverses a drop or an individual's first-edge restriction. Both frontiers share
one slice, retention limits, compiled images and preparation leases. The frontier
with the smaller complete-path lower bound is served first, with alternating ties. Queue cardinality cannot
keep a narrow expensive frontier ahead of cheaper opposite work. A meeting
provides a usable witness; at the end of that expansion it proceeds to
refinement through the original directed portals. It does not wait for an
optimality proof or observation of unrelated alternatives. This is regional
cost selection, not a promise of shortest physical travel.

Compiled components retain a four-bit border-contact mask. A component that
never reaches a given border cannot cross it in either direction, so its neighbor
interior is not prepared. Only uncertainty incident to the reached component
prohibits its closed proof. An
uncertified/uncompiled image conservatively checks the ordinary neighboring graph.

An exhausted, fully known forward set cannot be left; an exhausted, fully known
reverse set cannot be entered from outside. `PedestrianReachability` shares these
closure proofs across compatible requests, using exact regional component IDs,
body/access geometry scope, bounds and local revision facts. Its dependencies
include tested neighboring borders even where no portal existed. Changes to a
passage invalidate the affected proof; unrelated world edits do not clear every
region or recompute connectivity. Different sets alone never prove disconnection.
The index is bounded by proof count, total members and total dependency facts.
A directed closed set is sufficient here; no whole-world SCC rebuild is required.
Positive reuse continues through the shared itinerary cache.

Each frontier has its own knowledge footprint. Unknown geometry on the opposite
side cannot invalidate a proven closure. Unknown geometry on the exhausted side,
or an unobserved alternative goal, returns an addressed knowledge dependency,
not a cached refusal. Cancellation discards the same search cursor; a temporary
builder wait or a partially published expansion cannot masquerade as exhaustion.

## Shared upper connectivity

`PedestrianSectorCache` groups 4×4 chunks (64×64 blocks) into a reconstructible
upper image. Existing compiled component transitions and directed seam portals
are its input. JGraphT's existing `UnionFind` merges only mutually connected
members; one-way connections remain directed edges. An area stores component
and portal witnesses, not a second cell geometry. Local refinement and physical
execution still use the ordinary component/cell path.

Images use geometry scope, baseline identity, bounds and the exact 6×6 chunk halo
facts. Individual origin restrictions and task exclusions remain part of those
facts. A remote edit leaves an image reusable; an edit to a passage invalidates
its image and dependent witnesses. All incoming edges to an individual's original
origin stay forbidden, including paths that return from another sector.

The strong image cache remains bounded to32MiB. A bounded weak directory lets
new requests reuse exact images still retained by active searches after strong
cache eviction; scope retirement clears both directories. Diagnostics distinguish
strong eviction, live-image reuse and approximate first/repeated/version builds.
These miss categories are bounded history hints, not validity evidence.
Shared-field validation memoizes only the same immutable revision identity and
same published dependency list. A grown footprint or changed revision is checked
again; the revision reference is weak so validation does not retain the world.

The upper graph is shared under the planner's existing preparation ownership.
There is no new thread pool, actor, persistence store or movement authority.
Any compatible reader can advance an unfinished image under an ordinary work
grant. Both nested preparation work and witness reconstruction consume that same
grant; contention preserves the cursor and reports already-spent work before
suspending on the existing readiness signal.

A short direct search need not construct whole cold sectors. Ready endpoint
images are usable immediately; cold promotion requires broad frontiers on both
sides and a proven lower-bound diversion exceeding two sector widths. This
keeps ordinary direct-corridor and early-observation progress on the first level.
The threshold chooses preparation strategy, never rejects a route or limits
its legal length. Interchangeable goals inspect ready alternatives first and
rotate bounded cold preparation; one expensive contact cannot monopolize them.

`PedestrianSectorGoals` shares resumable goal-side search across compatible
origins. Each reader validates its exact fact footprint and supplies its current
immutable geometry; the field retains images and immutable portal witness chains,
not the provider/world. Different local policies use compatible variants or
independent fields. A ready goal suffix joins the origin's own search and is
refined through original directed portals. Upper costs include block distance
between the actual incoming and outgoing portal anchors; minimizing the number
of area crossings alone can create a physically longer zigzag. Goal anchors are
part of the shared field identity and immutable witness. Representative portal
placement can still add distance; this is not an optimal-path guarantee. Different area identifiers alone do
not prove disconnection. Only exhaustion without reachable unknown transitions
publishes a closure into the existing reachability index. Unknown edges retain
concrete observation dependencies and the existing optional survey-ahead wakeup.

Bounds: 32 MiB ready images, eight resumable image builders; sixteen goal fields,
at most four variants of one goal set, 8192 labels and 4 MiB image payload per
field. The image allowance also accounts for images surviving cache eviction.
Capacity exhaustion cannot become `NO_PATH`; the private forward search may
continue. Exact dependency and ordinary per-search retention limits still apply.
Diagnostics add sector images/builders/hits/work, shared goal fields/hits/work,
and per-query sector/area/queue/work counts. Work units are scheduling accounting,
not CPU time; cold preparation and reuse must be measured separately through the
complete planner, including its existing itinerary/corridor caches.

## Reachable knowledge frontiers

`PedestrianTransitionKnowledge` distinguishes an open directed hop, a known
refusal and an uncertain hop with bounded concrete missing block facts. Endpoint
clearance alone is insufficient: the swept volume can be unknown between two
known supports. `NavigationBodyGeometry` records these reads through the same
contact-selection rules as normal traversal, without reusing cached refusals.
Actual departures use the actual contact; service/access and no-reentry rules
also apply to unknown candidate columns.

`PedestrianRegionFrontiers` derives incoming or outgoing uncertain transitions
for one confirmed regional component. It scans adjacent columns only over the
physical support-height envelope, including partial and protruding block shapes.
Unknown buried layers outside that envelope cannot turn a closed surface graph
into a knowledge wait. A partial nonempty support catalogue is not assumed
complete: missing possible support blocks are requested at their actual heights.
The region-wide catalogue hint is retained only for safe image reuse, never as
a negative connectivity proof.

This sidecar shares existing cooperative preparation leases. Ready metadata keeps
bounded endpoint pairs, not a geometry view. Keys include profile/access scope,
component/direction, bounds and the central plus eight neighboring regional facts.
The cache allows at most 16 MiB / 4096 entries, 64 builders and 4096 gaps per
entry. Preparation and scanning consume the existing search slice. A limit or
unfinished build cannot certify closure.

Regional search keeps reachable uncertain edges separate from its known graph.
A competitive gap requests its concrete facts before flooding a large known
basin. The existing planner registers the same demand's knowledge wait; native
observations and addressed readiness resume it through normal dependency checks.
Changed topology invalidates the affected preparation; compatible compiled
regions remain reusable. No new business job, scheduler or persistence owner is
introduced. Existing routes and one bounded nonblocking survey-ahead request can
progress independently; all planning services use this protocol.

## Shared preparation waits

Regions, topology projection, seams and goal fields use `SharedPreparationLease`
for their short exclusive producer slices. A contender retains its cursor and
awaits a JDK `CompletableFuture` for release of that slice. It leaves the worker
and uses the planner's existing suspended admission; a busy builder is never a
one-unit retry loop, an unknown geometry result or a completed route.

Release detaches the current signal under the short lease monitor and completes
it outside the monitor. Registration after release observes an already-ready
signal. Waiting for a slice rather than the entire build lets another consumer
help if the original requester withdraws. Nested departure/base preparation keeps
the base signal and releases outer leases while unwinding. Owner callbacks only
schedule readiness; ordinary admission and dependency/cancellation checks resume
the saved calculation. A waiting request retains its existing memory/fairness
accounting and consumes no execution slot. Reset removes its obsolete wait;
a cancelled request cannot be recreated by late readiness.

## Individual departure

An observed body may stand off-centre or on a changed partial support. Its real
first edge still needs the original footprint, support/descent, swept collision
and service access checks. This is not a new reusable terrain fact.

`ObservedDepartureGeometry` exposes shared profile geometry separately and binds
first-edge evidence only to its origin tile. `OutwardServiceGeometry` keeps its
own restrictions on both views. `PedestrianDepartureTopology` derives a bounded
connector over the compiled base image, checking actual first edges and removing
all incoming edges to the original origin. It rebuilds only component metadata;
it does not rescan other cells' physical geometry. Unknown actual footprint
cannot borrow the base graph's clear centre. The pinned base image is charged
conservatively in the connector's byte allowance.

A non-centred contact that can leave only to A must never use a shared path
A -> original origin -> B to invent another departure. This restriction also
applies to warm goal fields and cross-tile seams. Shared itinerary suffixes omit
the individual origin tile when they can be published independently.

## Execution and observability

Existing `TimedKnownRoute` / `GeographicJourney` retain the journey clock.
`ActorBodyTravel` retains activity and exclusive body custody. HOT materializes
from that progress and confirms physical motion/arrival through the existing
native provider. A forecast or a prepared route does not transfer goods, finish
work or acknowledge activity arrival.

Residents can use typed `WaterCrossing` transitions between verified dry shores,
with at most64 horizontal blocks of continuous water and a slower travel cost.
Wet positions remain unsupported spatial poses. `WaterJourney` retains the full
crossing and original activity across native residence, unload and restart; only
positive native absence enables its COLD clock. Native movement consumes the
same trajectory pace, current collisions and actual bank contact. Revalidation
includes the actual-pose connector after an impulse. A refused exit can return
along a separately validated remainder to the entry shore; landfall ends this
transition, never the activity or cargo transfer. The common body owner owns
this handoff, so professions do not create their own swimming controllers.

Planning diagnostics retain topology bytes/builds/hits plus compiled refinement,
local graph/geometry edge reads, actual departure edge reads and connector builds.
Weak-image hits distinguish surviving-image reuse from a rebuild; separate
region/topology/boundary/goal-field/frontier busy counters expose unsuccessful builder-lock
acquisitions without treating them as evidence of useful search progress.
Directional expansion/queue counts, reachable unknown-frontier counts, sidecar
cache hits/builds/entries and shared closure hits/member/fact counts distinguish
graph search, knowledge waits and reused connectivity. These counters do not drive the simulation. Compare ordinary COLD CPU together
with completed outcomes and work progress; lower CPU from stopped work is not
an improvement. HOT handoff and obstruction checks are separate from COLD load.

### On-demand connectivity inspection

Use `pale_mirror v3 inspect planning_search settlement:7` to select the widest
pending calculation subscribed by that settlement. Repeat the same query to
collect its worker-produced image. `inspectionOwner` identifies this selection;
queue counters remain global. Switching between global and scoped inspection
clears the previous image, so another settlement's graph is never presented as
the selected one. Selection and inspection do not start or wake a route.
The retained sector graph is checked up to 8,192 vertices / 32,768 edges /
65,536 inspected portals; only 256 arcs are serialized. `graphTruncated` must
remain part of interpreting `knownGraphHasPath`: a negative limited snapshot
cannot prove disconnection. These are diagnostic limits, not search limits.

`pale_mirror v3 inspect planning_queue` also requests one bounded inspection of
the widest retained calculation. A later read returns `queue.connectivity` from
the worker's ordinary grant/publication boundary. The operator reader never
locks a running search, starts a route or reads Minecraft geometry. Only one
request is outstanding; the selector is weak and the last image contains no
reader, search or world reference. Reset/discard cannot publish the old graph as
a new generation.

The image identifies its calculation, work, restarts, endpoints, profile and
scope/baseline identities; both frontier heads, meeting/intersection and overlapping
tiles distinguish progress on different components. Up to six retained regions
include bounded node samples, component height bounds, boundary masks and internal
arcs. At most 64 already-retained directed seam portals are included. Field
column legends and omitted counts accompany compact arrays. `NOT_RETAINED` and
`BUILDING` describe cache visibility, never a blocked passage or negative route
proof. Inspection does not advance builders, change their retention order or
increment lookup counters. No periodic topology capture is enabled by default.

The native 64 KiB response envelope drops oversized optional graph detail while
preserving the queue counters (`connectivity.state=OMITTED_BYTE_LIMIT`).

Mining-source advice shares a pending opening search between departure contacts
only when the current immutable graph proves their exact mutual component. The
other contacts remain fallback candidates if the representative calculation
hits a safety limit; geometry refresh removes the old equivalence. Unknown or
different components still receive independent admission. This coalescing does
not prove an opening inaccessible or change a previously accepted investment.
