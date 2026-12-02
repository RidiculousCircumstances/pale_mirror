# Navigation calculation and publication

Navigation uses immutable geometry. Minecraft owns physical execution, current
world observations and the wait index for gameplay continuations. The disposable
planner owns requests, search cursors, derived connectivity and route answers.

## Event-driven calculation

`FrontierV3ResidentNavigation` schedules a coalesced `FrontierV3PreparationPump`
on the existing Pekko preparation service. A bounded portion polls completed
searches, checks their dependencies, publishes derived answers and admits ready
searches. It does not wait for a Minecraft tick to renew algorithm credits.
Its volatile scheduling owner has kind `NAVIGATION`: unlike finite terrain-column
owners, it keeps its actor and CPU-service history while sleeping.
The existing scheduler accounts for preparation CPU; local search workers retain
their short CPU grants, weighted service/owner rotation and bounded executor.

Each local flight has a finite algorithm bound. Contested flights return after
at most four short executor quanta; uncontested flights may continue for up to
32 quanta, still rejoining the worker queue between grants. New or urgent demand
revokes extension through a volatile hint. A finite checkpoint exposes progress,
new knowledge and memory promotion, and allows deferred owners to reclaim slots.
Eight flights, 128 saved cursors, sixteen heavy graphs, protected-result capacity
and the regional caches remain bounded. Removing the native algorithm allowance
does not remove these bounds. The retired `navigationSlicesPerTurn` setting and
`PedestrianPlanningAllowance` no longer control production work.

A portion always completes its future. If it made progress and immediately
serviceable work remains, it schedules another portion. In-flight-only waits and
protected publication waits sleep until their actual producer signals them.
Admission refusal remains dirty for a normal native-turn retry; it does not
recursively enqueue native retries. Failure is surfaced to the native owner.

New demand, flight completion, relevant geometry/coverage and changed consumer
retention wake calculation. In particular, delivery of protected results releases
capacity for parked publications and must signal the planner. Merely including
all blocked publications in a runnable predicate would cause busy spinning.

Minecraft drains published changes and wakes the actual gameplay continuations.
The pump signals this boundary **after adoption**, not just when a worker finishes.
Scheduling reads an immutable map of demand owners; worker code never calls the
native `PedestrianPreparationWaitIndex` under the planner lock. Closed pump epochs
and exact-future checks reject late callbacks. Search cancellation/dependency
validation and the existing physical authority checks remain in force.

## Avoiding repeated broad negative searches

One incoming portal does not establish connectivity to the start: a finite island
can cross a region boundary. A bounded reverse goal probe now applies to distant
single and multiple targets too. An already-performed local reverse probe is not
repeated. Work/node limits remain inconclusive and fall through to regional search;
only exhausted known connectivity proves `NO_PATH`. Missing facts produce an
ordinary geometry wait with the observed missing positions.
A bounded cache also remembers inconclusive optional goal probes by component
and consulted dependencies. It skips repeating the optimization on unchanged
facts; it never substitutes a path or negative result for the regional search.

The region cache retains at most 64 closed-component proofs, each derived from
an exhausted local search of at most 1024 nodes. Forward closure can reject goals
outside the source component; reverse closure can reject a start outside all ways
into its goals. Reuse checks bounds, scope/profile and the complete consulted
regional dependencies. Changed ingress invalidates the proof. A limited or
unknown probe never becomes a reusable negative-connectivity fact.

## December 1 comparison and evidence limits

Baseline diagnosis and retained evidence are under ignored
`build/navigation-parallelism-20261201/`. The original 30-second sample used
~2.41 of four navigation cores; executor queue p95 was 0.848 ms. Native algorithm
credits were below one new-flight reservation in nine of twelve snapshots.
This motivated correcting admission, not blindly increasing thread count.

A bounded Go experiment exported a directed graph from the current geographic
genesis: 76,667 nodes, 270,202 edges, 48 single/multiple-goal queries from three
settlements, including disconnected pairs. It deliberately clips the finite
window (2,042 boundary edges); it is not a whole-world reachability verdict.
Java and Go execute equivalent A* on identical arrays with the same tie order.
Both use four execution threads/CPUs; the Go worker uses one goroutine per request.

After two warm-up batches, five alternating batches of 384 queries matched every
cost, expansion count and path checksum. Median Java wall/CPU was 53.693/170 ms;
Go including response transfer was 71.697/235.3 ms. Initial Go startup was 35.532 ms,
with another 31.643 ms for graph transfer/decode (3.39 MB). The host was shared:
wall-clock spread is substantial, and this does not isolate language/compiler
speed or test gameplay urgency/cancellation. The result does not justify a
production Go migration. No Go runtime service or game dependency is installed.

Regression coverage includes distant two-region goal islands, changed ingress,
unknown ingress, independent continuation without tick credits, cancellation,
idle parking, full protected-result release, refusal and late completion/failure.
A wider navigation selection found two pre-existing failures: HintChurn expects
one specific successful path implementation, and NavigationScope's trade fixture
rejects multiple usable machines. The former reproduces using predecessor
`HierarchicalPedestrianSearch`; the latter reproduces with the installed predecessor
JAR (the ad-hoc baseline launcher also lacks a Minecraft class for another case).
Neither is presented as a green whole-suite result or repaired in this task.

The [remaining expensive-search diagnosis](navigation-expensive-search-analysis.md)
separates exact elapsed intervals, statistical per-phase attribution and a bounded
saved-geometry mechanism check. It identifies cold detailed-region preparation
and cumulative continuation waits; it does not establish a pool-size limit or
attribute every off-CPU pause to one cause.

## December 1 kernel and continuation increment

Standing clearance checks a decisive local overlap before scanning the complete
collision halo. Unknown/partial/protruding shapes retain the complete calculation.
Immutable profiled views share standing-volume answers between knownness and
contact checks; plain and operated-passage answers remain separate whenever a
consulted cell has conditional passage geometry. Physical observation uses direct
uncached overloads. The per-view cache stays bounded to8192 volumes.

The section-cell hot path uses one fixed thread-local holder with eight recent
sections; switching sections no longer repeatedly sets the ThreadLocal. Identity
checks include the opaque view, and retained sections contain no terrain loaders.

Native route acquisition supplies the actual scheduling owner/command to tracing
when its original preparation scope has ended. Request receipts include all
bounded targets and declared body profile; batch receipts include phase, work,
regions and quantum count. Opaque geometry scopes are never stringified.

On the retained geographic genesis/12 requests, both rounds matched baseline
statuses, work, regions and route estimates. In one paired comparison, cold CPU
was9482.950→8867.870ms and warm1456.896→1201.517ms. Without standing-volume reuse,
the same mechanism probe took9149.980/1254.492ms. Shared-host/JVM timing is not a
native gameplay speedup proof, and these are not exact replays of the old two
partially recorded requests. Receipts: ignored build/navigation-improvement-20261201/.

## Shared connectivity for movement as well as estimates

Versioned regional exploration now consumes the same compact topology for CELLS
and ESTIMATE requests. Previously actual movement refetched full cell graphs for
every explored region even while its compact connectivity remained cached. Exact
refinement loads the current selected region separately, so explored alternatives
do not pin detailed adjacency. Unknown/directed connectivity, dependency tokens,
body/access scopes and final exact-cell validation retain their existing meaning.

Full refinement and shared local/corridor/itinerary reuse all require the existing
heavy-memory reservation. A search waiting for that reservation publishes
PLANNING_HEAVY_CAPACITY and resumes the same cursor after admission. Summaries
remain lightweight only within their existing byte bound and while no full graph
is retained. Certified planes require no detailed graph. This is the existing
hierarchy and cache, not another planner or a cache-size increase.

Equal-height mutual body traversal shares its symmetric sweep. Different-height
transitions still check both directions: a legal drop must not invent an ascent.
The pack-profile saved-query comparison (12 queries, two rounds) retained all
statuses/work/regions; CPU was20.655/2.731s before the kernel increment,
21.621/2.734s after the first increment, and14.391/1.749s with the symmetric sweep.
These shared-host results are mechanism evidence, not a whole-server speedup.

Focused topology, worker admission/cancellation/fairness, layered geometry, shared
goal-field and shape checks pass. Two capacity fixtures now explicitly use
unversioned full graphs: versioned exploration no longer fills the heavy window
merely by visiting regions. Their original cancellation/progress assertions remain.
The new movement regression explores a warmed 82-region corridor, pauses at actual
refinement admission, then returns a valid first segment without fetching all its
detailed regional graphs. Native integration remains the next verification step.

## Native a17 result and remaining handoffs

The preserved world/DB restarted with330resident owners recovered,0failed.
Source a17da2529, installed SHA-512
ed7b1bce5c1782d751a4190c8adaebe0002291fc12277cf88c4d54aa213d8ed9109b5f79abae27782bbc1dcacd114db2fe77956899eabfeaaa9c5e3bdf83f019.
Receipts: ignored build/navigation-improvement-20261201/deployment-topology/.

The completed same-input CELLS comparison (12saved geographic queries, two rounds,
activity prefixes, all24terminal statuses equal) used6.243/0.235s CPU before and
7.297/0.197s after. Cold topology projection costs more; warm reuse costs less.
An earlier128slice cap shifted unfinished cold work into the warm round and is
not a valid independent warm-speed comparison. This change is justified by
retaining connectivity through detailed-graph pressure, not a universal speedup.
During subsequent native warm operation:5802full builds,337recent-evicted rebuilds,
5456compact entries/113838hits/0compact evictions. Older runtime had26881/19891
full/rebuilds. These different workloads/durations do not establish a speed ratio.

Ordinary player-free HOT in Mossbrook:156core/272FULL columns,30tracked bodies,
120s active. Complete activity capture3a62c5eb:5960events,0loss/errors/conflicts.
Confirmed HOT harvest7/replant6, wooden hoe manufactured, courier10-12 took8birch
planks then placed the same8 at storage. Meal10-10 took2bread, but remained at
CLEAR_ACCESS through554727; repeated native arrival alone did not complete that
meal while HOT. After unloading COLD's distinct fallback completed it. Therefore
HOT meal/parking continuation remains a real open boundary, not a passed check.
Tickets released and all bodies drained, scopeSTOPPED, traceclosed.

Thirty-second native navigation queue p95/p99:0.585/0.960ms before HOT,
1.852/5.975ms during HOT; HOT maximum946.692ms. Native ready-turn queue p99
23.851ms/max770.871ms. No causal claim that all spikes are navigation. No ordinary
or accelerated regional renewable/trade acceptance follows from this short check.

The parking handoff still used a global structural identity to cancel an in-flight
local computation. Replace it with existing PreparedNavigationGeometry local
proofs: finish the immutable calculation, then check its physical footprint and
current destination policy. A selected point must still satisfy today's parking
policy before it can suppress replanning. Both meals and courier release consume
this shared mechanism. Additional bounded meal-clearance facts distinguish native
arrival, pickup clearance, public parking and the retained parking future; the
old trace lacks those facts and does not prove which predicate caused10-10's wait.

The same HOT profile attributes substantial owner-worker work to
RetainedNavigationGeometry.project (repeated HashMap insertion). Its contextual
index expanded49horizontal neighbours for every observed block, including many
heights at the same X/Z. Build the column lists first, then expand each unique
column once. The resulting detailed-column set is exactly the same; no observed
state, height, shape or dependency is discarded. Existing shape/proof/meal checks
exercise this geometry boundary; it adds no cache or pool.

Parking rejects and replans a completed positive result whose current policy is
no longer valid. It does not cache an empty policy result forever: subsequent
ordinary wake can search again, without an immediate empty-result retry loop.

### Regional soft-cost units

Regional A* scores tile spans and Manhattan heuristics in cell-step units
(`span * tile side`), then adds the same cell penalties used by local search and
exact refinement. An obstacle preference of12 must not become12 tiles of detour
cost. This graph remains an approximation for itinerary choice; exact path
validation and movement authority are unchanged. Progress diagnostics expose
frontier tile, g/h, largest observed portal penalty and penalized-portal count.
The long two-corridor regression rejects128 extra walking steps to avoid24 cell
steps of soft cost; it exceeds the local probe cap and exercises regional choice.

### Departure after a partial support changes

A retained native pose names its original semantic cell, exact X/Z and feet
height. Tilling can lower the named top by1/16 while the body either falls or
remains supported by another block under its footprint. Requiring the old named
block to retain the exact old height incorrectly made both departures final
NO_PATH, even with current clear farmland geometry.

`ObservedDepartureGeometry` resolves one effective first-edge contact from the
current immutable collision view. It first accepts the original contact when
still valid; otherwise it examines real supports under the same X/Z, accepting
the same feet height or a lower contact with a proved bounded vertical sweep.
The original semantic origin, native evidence and version identity remain intact.
The effective contact is derived planning geometry, not a native observation,
body-state mutation, arrival, centred placement or permission to reenter.
Excluded supports, unknown cells, obstruction and upward projection still reject.
The contact and its missing facts share one resolver, so a missing descent fact
produces a concrete geometry wait instead of a false final refusal.

### Finishing a cancelled meal

The historical return position is not a mandatory destination for cleanup.
When a cancelled meal is stopped outside safe public parking, its owner reuses
the shared service-parking search to select a reachable nearby exit. The result
is bound to the same execution, current origin and previous exit. Adopting it
updates only that meal's movement target; ordinary HOT arrival or COLD travel
checkpoint is still required before releasing authority and resuming retained
work. Storage pickup clearance uses the same source boundary in movement and
household completion.

### Delivering carried equipment

An exact-item courier uses the shared capacity-aware equipment receiver search,
including temporary route exclusions. A reachable full box is not a replacement
destination. Unknown capacity remains a wait. Until the logistics owner has
adopted a usable receiver, arrival at the previous receiver cannot restart PLACE.
Already submitted item operations still settle; interruption can restore the
approach without releasing or duplicating the carried item. The published usable
destination closes the selection wait and its temporary rejection cursor.

### Local attachment to an adaptive geographic atlas

The atlas chooses its cell size from world extent. A failed coarse connector
may still have a real pedestrian approach to a neighbouring reachable cell.
Pass the existing bounded neighbouring-cell set to the local planner; derive
the query envelope from those contacts and the origin with a local detour halo.
A fixed 96-block cutoff cannot represent a 128-block atlas neighbourhood.
Missing geometry keeps its ordinary dependency/wake, and a ready answer supplies
only the first 64 movement points. This is a local bridge, not a detailed route
between towns or a claim that the coarse contact has already been reached.

If a current member's matching route finally fails before cargo pickup, the
transport owner receives that outcome even when a historical group journey is
retained. It uses the existing cancellation and return protocol. Pending stock
receipts finish first, and actual carried/exported cargo prevents the unloaded
cancellation path; destination receiving/return recovery retains those goods.
The continuation diagnostic exposes its current field/selection and bounded
negative connectors, separately from the body's original departure choice.
