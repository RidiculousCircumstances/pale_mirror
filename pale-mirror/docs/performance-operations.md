# Pale Mirror runtime performance

## Native geometry preparation: first use versus reuse (December 6)

The regional batch pilot (`6c8c3ba4d` through `5b0b70dd3`) made repeated frozen
queries cheaper but made their first pass substantially more expensive. The
server continued preparing thousands of regions and exporting missing facts;
the warmed fixture did not represent that stream. The regional Java algorithm
was retained and the experimental batch consumer removed. Exact shape checks,
uniform section encoding and metadata-only column requests remain useful to
the existing native local search and candidate-route validation.

For another offload proposal, include input preparation, first-use/reuse mix,
data lifetime and complete useful requests in the comparison. Wire volume above
a cache budget does not alone establish harmful churn: observe eviction and
reuse, and distinguish new geography or changed facts. A smaller packet also
does not remove the provider reads needed to construct it. Retain the cheaper
production path when a warmed component improvement does not justify adoption.

A restart changes heap pressure, JIT state, queues and achieved simulation
throughput. Reduced GC after restart is not by itself an effect of the code
change. Report CPU, allocation, waits and completed work together; keep a fixed
input comparison separate from observational live evidence. In JFR allocation
sampling, discard each thread's initial lifetime-weight sample or align against
thread allocation counters before reporting a rate.

Retained local/place-route changes (`2fdbdeb49`) matched all answers on the
actual authored-place composition: first-pass CPU -13.4%, repeat CPU -20.8%,
repeat allocation -16.8%. Generic public-route time was roughly unchanged.
These are scoped request results, not a whole-server CPU reduction.

Evaluate native offload together with GC. Thread CPU in `RustReplay` includes
the calling thread's native execution but excludes concurrent collector threads;
its allocation counters cover Java heap allocations, not Rust allocations. Compare
whole-process CPU per completed useful workload, alongside collector-worker CPU,
Java allocation bytes/work, allocation stalls/pauses and retained heap. Collector
wall-clock cycle durations are not CPU time; concurrent phases can overlap.
Mutator barrier costs remain charged to application threads, so collector-worker
CPU is only part of GC overhead. Do not estimate GC savings proportionally from
allocation reduction: object lifetime, surviving data and collection mix matter.

Also account for native allocation/free CPU, retained native data, bridge buffers
and total process RSS/peak memory. Moving bytes off heap can reduce GC while
leaving memory pressure unchanged or increasing it. Count input packing and output
materialization, and distinguish transient allocation rate from retained memory.
Use comparable heap/collector settings, startup state and completed work; report
missing native-memory or matched-GC evidence as unknown. Existing live profiles
establish current GC cost, not the marginal GC benefit of a proposed Rust port.

Evidence: implementation `build/navigation-native-hierarchy-20261206/`, including
matched query receipts and `live-comparison.json`. This is a reusable diagnostic
lesson, not a requirement to repeat a full campaign for every edit.

## Receipt-driven section preparation (R215)

The R214 JFR contains107 distinct worksite-path server parks totalling2257ms
across visits (max41.3ms per recorded park). Duplicate events from an explicit
dump must be deduplicated by type/start/thread. The cause was a synchronous
`BlockJournal.appendAsync` default: each section binding, root declaration,
conservative index update and child image forced separately on the server path.
Those samples do not identify every historical multi-second PM maximum.

BLOCKS now submits one bounded immutable image (16MiB/131072 rows) to its existing
I/O lane. A cooperative continuation publishes indices on the owner thread;
at most eight phase transitions are advanced per poll. New binding precedes root
registration; conservative index additions precede data and removals follow it.
One selected section is pinned, and submitted decoded rows survive cache eviction
until the exact aggregate receipt. Newer edits cannot borrow that receipt.
Failed writes latch storage failure and fail the outstanding receipt.

Ordinary turn exit advances submissions without waiting. Explicit flush, native
save and shutdown drain them. Prepared worksite windows are revalidated after
receipt, before mutation; current preimage and owner/custody remain mandatory.
Custody confirmation and projection withdrawal also wait for durable readiness.
Shared soft preparation admission rotates structures, fields and worksites;
it does not skip recovery, external observations or already-fenced effects.
Point ownership queries use the existing regional worksite view instead of
rebuilding the full declared point index when one mine changes.

Focused failure/cache/recovery checks and native affected checks are recorded in
`build/r215-*`. Nonblocking submission alone is not a claim of shorter complete
scene loading; the measured results and their limits follow below.

The first R215 live run at4412a14a passed both storage visits/re-entry, with zero
retained conflicts. Clearwater visit6.7s, Ironmeadow target1.6s, re-entry0.3s:
no total-loading speedup claim versus R214. JFR `r215-live-ingress.jfr` contains
no worksite-path server parks but exposes45 ordinary structural projection
geology-fence waits totalling995ms. This second structural path had bypassed
the shared planned-write batch used by first visibility. It now prepares one
distinct bounded window through the same native adapter before projecting;
actual block callbacks still recheck current permission. Before/after native
storage protocol and force guarantees are unchanged. A broad NeoForge run was
stopped in unchanged reference first-year simulation, not reported green.

The second capture at3db46fe8 (`r215-final-ingress.jfr`) eliminated the ordinary
structural-fence parks. Projection total fell from4485ms to1702ms across these
visits; full visit latency remained6.8s/1.7s, so this is a component improvement,
not complete ingress acceptance. Ambient actors reached347ms in one stage call.
Thirty synchronous carrier checkpoints were reached through reserved unloaded
ambient closure, outside the old departure-only time admission. The actor pass
now admits complete probes under the same soft time budget and retains every
unvisited candidate in the existing fair queue; it never interrupts a custody
transition or removes its durable barrier.

The same profile attributes90 CPU samples at startup to `Map.copyOf` constructing
the structural column index (12:16:12.218–13.254), principally `MapN.probe`.
Packed X/Z longs have strongly colliding boxed hashes. The index now uses a
mixed-hash primitive-long map behind an unmodifiable Map view, preserving exact
column keys, maximum declared heights and null for absent columns. The startup
cost is separate from player-entry latency and must not be added to it.

Final production code `fffc71c2`, clean detached package verified and deployed
to `frontier-v3-r215-peak-repair-20261022`:

- 75 focused storage/execution tests, 47 shared-storage native cases, 1 extraction
  native case, 12 structural native cases; final 14 actor/budget/ceiling checks.
  Guardrails and packaged-JAR verification passed. This is affected coverage,
  not a new full-suite result.
- Fresh storage run `21657915-cda5-4d8e-bea7-8c061a496f90`: zero retained
  conflicts; visits6.8s/1.3s/re-entry0.0s. The first target chunk arrived around
  12:25:04, while the software client compiled its centre mesh/closed loading
  around12:25:08. The 6.8s includes rendering; it is NOT 6.8s of server blocking.
  Three storage GUI frames inspected, but they are not inventory or economy
  acceptance (immediate menu captures can precede slot packets).
- `r215-peak-repair.jfr`: actor-stage maximum347.3->80.9ms versus the preceding
  same-seed fresh scenario; structural projection maximum51.1ms. No server
  keep-up warning during visits. Warm quiet64-turn mean2.0ms/max3.0ms PM,
  mean2.2ms/max3.2ms through native PM-post. No ready backlog or deferred actors.
- Fresh startup still has a1.94s PM invocation and one2.09s accumulated-lag
  warning, before player connection. Profile shows eager planning-dependency
  restoration and initial geometry in `PedestrianPlanning.tick`, before its
  worker-advance budget starts. Column-index MapN clustering disappeared. The
  startup planner boundary is a remaining separate optimization, not fixed by
  the section/actor changes or disguised as chunk-sender time.
- Graceful stop12:26:47 completed all-dimension saves; same-world restart,
  deploy identity check and render scenario `f5033aa1-7551-4be2-974a-13fd3b7663ca`
  completed with revision4637/instant3562 and zero required/inventory/scene/
  custody conflicts. No keep-up warning in this process through the check.
  Two inspected frames show loaded surroundings; the third still lacks neighbour
  meshes at the short observation window, despite all3x3 chunk packets arriving.
  This is persistence/ingress evidence, not full-render acceptance for all three
  views. The pilot's `wait.ms` currently counts client ticks, so reported measured
  wall timings, not its nominal wait setting, define these observations.

No claim of instantaneous first loading or x30 capacity. Test client and capture
are stopped after checks; current deployment remains running for manual testing.

Post-check incident at12:29:46/instant5619: the existing COLD scout route consumed
a legitimately absent support from the shared geometry provider and dereferenced
it. This was not a storage receipt failure. The legacy consumer now skips absent
edges and reports its existing RouteUnavailable result if isolated; it does not
synthesize ground or swallow unrelated errors. Twelve focused patrol/missing-
support checks and guardrails pass, including detour and isolated-start cases.
Crash fix d2c92041 deployed into the same saved world for recovery verification;
no additional hive feature is activated by this repair.

Recovery receipt: d2c92041 exact deployed hash verified, same world resumed
past5619 to8258 (revision8863), active, no new keep-up/quarantine log entries.
The one retained diagnostic is event revision6442's kernel-quarantine incident,
not a new route/storage conflict; it was not deleted to manufacture green.
Inventory/scene/custody conflicts remain zero. Ready-lag0, deferred actor queue0;
recent64-turn PM mean3.77ms/max56.33ms, host-through-post3.88ms/max56.46ms.



## Frontier v3 current scheduler and diagnostics

Quarry graybox r2 pins a hashed64-action/128-weight execution budget; explicit
policy reviews cost at least8. Only registered stock/trade reconsideration
hints merge by exact owner/kind; facts and physical receipts never merge.
Current queue pressure separates ready/held/future at its observation tick.
Stale owner rows expose last-observed values, not a fabricated current lag.
Host-turn timing includes PM durability exit; native-through-PM-Post timing
does not include later listeners or the idle wait. Immutable extraction geometry
is reused across depletion, and the owned WAL tail is validated incrementally
on append with complete validation on read/recovery. Physical fences remain.
Detailed design and actual verification receipt are owned by canonical
governance `docs/work-orders/PM-RUNTIME-PERFORMANCE-20261010.md`.


Agent workflow, evidence reuse and retry decisions follow
[`engineering-agent-protocol.md`](engineering-agent-protocol.md).
Terra owns performance diagnosis, technical design and verification as senior
tech lead; PM checks promised behavior and system constraints, not each trace,
method or command. No intermediate technical approval is required.
The explicit scale-limit gates below apply when increasing those limits, not
to every bounded-work correction. Such corrections may use existing runtime
diagnosis plus whole-path and focused regression evidence without a fresh
benchmark/JFR campaign; a measured speedup still needs comparable measurements.

## Frontier v3 bounded execution

### Navigation service fairness (October15, R158 implementation)

Accepted follow-up1–5 addresses Hearthvale's retained meal/extraction waits:
seven distant calculations occupied eight active searches while local access
and even courtesy clearance waited behind capacity. One preserved local slot
was not adequate service isolation. This is calculation scheduling, not a new
domain work priority or permission to enter a service station.

1. The single shared planner services CLEARANCE, LOCAL and DISTANT lanes.
   The common clearance caller explicitly declares PASSAGE_CLEARANCE; ordinary
   requests are cost-classified by endpoint distance. No task/actor kind is
   inferred, and query identity/profile/geometry remain unchanged. Weighted
   rotation and active entitlements are2/4/2. Idle capacity is borrowable;
   a waiting class reclaims borrowed capacity only between worker slices.
   Same-class FIFO rotation preserves old requests under immutable-view rebase.
2. Search slices run on bounded immutable workers (default2, operational1–4).
   Host admission can supply up to8 slices per turn instead of2, with the same
   eight-in-flight ceiling and existing host time fence. It is still bounded
   dispatch, not continuous unrestricted CPU use or a guarantee of zero idle.
   Publication is server-owned and ordered within each lane; an unfinished
   independent lane does not fence a completed clearance result. Domain action
   admission/generation checks and sequential WAL remain unchanged. Worker
   finish order cannot commit domain state; restart rebuilds derived waits.
3. Regional refinement consumes its granted budget instead of returning after
   each256-step subpiece. Existing known macro itineraries, corridor reuse and
   incremental movement detail remain; complete provisioning proofs are not
   replaced with speculative straight lines or partial-trip arrival claims.
4. A destination selector starts at most one previously unrequested unresolved
   alternative at a time, while still considering already retained alternatives.
   A successful candidate starts no additional unknown alternatives. Common
   access selection follows the same policy. Exact equivalent demand coalesces.
   Observed selection scopes retire only newly acquired, unretained calculations;
   pre-existing/shared/in-flight requests survive even a geometry rebase.
   This is not blanket cancellation of every historical producer's demand.
5. Access coordination still owns occupancy/reservations; the navigator owns
   paths. Common temporary-zone departure and HOT courtesy explicitly request
   clearance service without acquiring inventory access, changing activity,
   teleporting or treating another resident as permanent impassable terrain.

Bounds:8 active,128 deferred,8 retained suspended searches,8 worker slices in
flight; region/corridor/result bounds remain. Eviction of a suspended derived
graph retains its waiting request and never awards NO_PATH or completion.
Priority promotion shares the original query rather than cloning its search.
Diagnostics include per-lane active/waiting/oldest-turn counts, suspended count,
pool size, queued slices and completed slices. Unknown endpoint height remains
UNKNOWN_GEOMETRY, not an isolated-component negative proof.

Equal-input NavigationPressureProbe against clean46f28dd8:300 distant requests
251 ->131 planning turns;100 warm requests11 ->11;100 requests after one changed
region286 ->120. Work units respectively2749254 ->2589829,122648 ->122103,
2210295 ->2487208. Increased work in the last case is explicitly not a CPU win;
route lengths remain legal but need not globally minimize distance. Raw receipts
are build/r158-pressure-{baseline,candidate}.log. These synchronous measurements
isolate algorithm/admission effects, not actual server TPS, worker throughput or
Hearthvale recovery. Live deployment/acceptance remains ledger-owned.

### Ready-set scheduler adoption (October14)

The canonical pending-action registry owns exact ScheduledAction membership,
generation, deadline and stable ordering metadata. A separate bounded derived
execution index owns FUTURE, CHECKING, WAITING and READY classification, never
jobs, actor authority or economic state. CHECKING uses resumable fair admission;
READY uses deterministic deadline/priority/subject/ID ordering. An unchecked or
waiting older independent action does not fence a known READY action. Actual
causal dependencies remain the owning process's admission/reducer contract.

Classification and execution rechecks have separate portions of the existing
deterministic admission allowance. Exhausting classification cannot consume the
selected READY action's validation allowance. Every selected action is checked
again against current immutable state and exact retained generation before
planning. A refusal demotes that action; cancellation/replacement prevents its
execution. A newly created or addressed-woken action enters CHECKING and may
join READY before the next selection. No batch snapshot grants future execution.

Owner-declared wake addresses target waiting work. Explicitly unaddressed holds
remain in a fair bounded inspection lane, not the head of the execution queue;
they do not acquire invented domain dependencies. Bounded recovery audits detect
missed wake signals independently of execution, not by rescanning every parked
predecessor before each transaction. Runtime calculation completion retains its
existing exact schedule-bound wake protocol. Recovery rebuilds the execution
index from pending canonical actions; no derived readiness survives as authority.

WAL transactions remain sequential, but completion of independent actions is not
global FIFO. Consumed applies to an exact retained due action after live owner
admission, and replay validates exact membership/time without recalculating old
eligibility. Live/replay removal must not rediscover a global eligible head.
Failed validation or WAL append publishes neither state nor schedule removal.
Diagnostics expose all four index populations without invoking business policy.

The host reserves retained-transaction headroom for the entire bounded execution
turn before advancing, including after recovery. If necessary it installs and
confirms a snapshot, compacts its covered WAL and only then releases the same
engine history. A requested action budget larger than the retention ceiling is
narrowed to that ceiling, without changing declared action weights. Commands use
the same capacity boundary. The periodic tick-based checkpoint remains the
ordinary maximum save interval, not a guarantee that a dense READY backlog fits
until that deadline. Snapshot/compaction failure stops execution with its exact
cause, never forgets the tail or invents headroom. Kernel diagnostic events also
obey the commit retention cap: reporting a full-tail failure cannot append an
extra record that recovery would reject.

Implementation cut: isolate the execution index, replace allocation/global
commit-head scans, align exact consumption and restart, retain owner wake ports,
then run focused ordering, generation, lost-wake, saturation and WAL failure
checks plus the saved R150 starvation counterexample. Deploy the exact verified
artifact and inspect live progression/queues. This does not certify all unrelated
food/access or physical-placement defects as repaired.

The October14 pedestrian repair adds adapter-supplied cooperative host admission
to the existing deterministic search-work ceiling. The fence reaches regional
construction and bounded refinement; yielding retains the exact calculation,
not NO_PATH or semantic arrival. It uses runtime.softBudgetMillis and never
changes canonical time, source custody, path validity or durable task priorities.
Site supports reuse the common sparse chunk/column index rather than global
coordinate-table probing. Profiled body volumes cache only their captured
immutable geometry/profile/obstacle view under an8192-entry retention ceiling;
new knowledge has a new decorator and cannot reuse an obsolete clearance.

Short goals first attempt a bounded1024-node positive local proof using the same
layered surfaces, body profile, obstacle, step and scope checks. Failure/exhaustion
falls through to complete regional search, never a narrowed NO_PATH. Probe
dependencies participate in ordinary regional invalidation/rebase. A bounded
local-goal slot remains available while at most seven far requests occupy the
eight-search queue. Long requests retain FIFO continuation and the shared fair
work/time budget; no meal, quarry or caravan-specific route planner is created.
When the positive local attempt fails, regional search first probes the goal
component's incoming edges, cooperatively. A fully known isolated goal is a
bounded negative proof; it cannot trigger a flood through the complete reachable
world from the source. Incoming direction matters for asymmetric drops/steps.
Unknown neighbouring knowledge is not isolation and retains full ordinary search.
All probed regions participate in normal invalidation and recovery re-planning.
Rebuilding equal profiled regional tokens or evicting a view-cache entry cannot
manufacture a geometry change: bounded derived views reconstruct regional facts
under the same bootstrap epoch. Actual support/obstacle changes still invalidate
their affected regions. Rebinding a compatible search to a newer immutable view
preserves its round-robin queue position; repeated view refreshes must not reset
rotation and monopolize the host-yield budget with the first long search.
Scheduler allocation and commit-head reconciliation reuse an already checked
refusal only within one admission pass and the exact immutable state/action.
State or schedule changes invalidate it; another host turn still needs the
owner's complete hold proof or reevaluation. Charging the same held prefix
repeatedly can consume all calculation admission while independent READY work
never commits. A calculation-budget fence remains visible even when its exact
predecessor is execution-held; diagnostics must not label that stall idle.
These are structural cost/admission corrections, not a claim that all latency,
host contention or route backlog has been eliminated.

The [Frontier contract](frontier-v3-contract.md#maintainability-performance-and-observability)
owns current v3 release budgets. Its full profile is a release/scale obligation,
not a repeated campaign for every correction. ARC-001 aligns the structural
work and retention model; it does not certify an unmeasured runtime speedup.

Due work, dirty subjects, semantic slots and naturally available chunks use
bounded indexed work sets. Reuse unchanged immutable topology/static plans;
one changed organ, field generation or actor must not reconstruct unrelated
world plans or scan accumulated history. Bound the complete caller path,
including index validation, callback fan-out, projection and diagnostics.

Separate simulation advancement, physical interaction/recovery and presentation
queues. Budget each with fair scheduling, bounded count/bytes and visible
backpressure. Optional presentation can be deferred/coalesced only when safe;
never drop a critical cause, irreversible effect or recovery obligation to meet
a budget. Expose simulation lag, oldest deferred work, queue count/bytes, active
custody and dirty-set work so starvation is distinguishable from cheap ticks.

Retired cycles compact under referential/recovery fences, not elapsed TTL alone.
Long-running COLD cycles must not make the next first visit replay every cycle.
Multiple arrivals share current indexed work; they cannot multiply canonical
progress. Bounded admission must have an explicit outcome, never invisible
starvation. No thread pool substitutes for eliminating redundant/unbounded work.

## Geometry preparation: accepted follow-up (2026-10-14)

Status: implemented as a7e1339a, focused verification passed, deployed R155;
01c4f76d deployed R155b with a live-discovered navigation FIFO correction. R154 live JFR identified
server-thread cost in KnownPedestrianRouteKnowledge construction and
KnownPedestrianGeometryScopes.revision/changedBlocks, including collection
hashing and comparison. Source inspection confirms that geometry input changes
clear shared views, whose reconstruction scans and partitions broad obstacle
collections. Prior regional-search gains do not close this preparation cost.

1. The shared geometry owner maintains immutable chunk-indexed, multi-level
   snapshots. Reuse unchanged regional data instead of rebuilding whole views.
2. Geometry producers report exact changed supports/obstacles/regions through a
   common update contract. Apply changes once to the derived index; rebuild it
   from authoritative state after recovery. Cover player changes, extraction,
   structures, storage footprints and route topology without caller-specific
   alternate geometry ownership or missed invalidation paths.
3. Use cheap owner-controlled regional versions for dependency checks. Versions
   must remain valid across route-cache eviction and fence world replacement;
   collection hashes alone are not equality or validity evidence. Rebuilt
   derived indexes must explicitly invalidate old dependent calculations.
4. Compose common terrain with bounded task permissions/exclusions and actor
   profiles. Do not copy world obstacle sets per task or invalidate geometry for
   inventory-content changes that leave its physical footprint unchanged.
5. Update only affected derived caches. Workers consume immutable snapshots;
   server-owned publication validates exact query/generation and regional
   dependencies before accepting a result. Preserve collision/body clearance,
   multi-level supports, permissions and boundary-neighbour dependencies.

Ownership: geometry index owns snapshots/versions; navigator owns search and
route caches; domain producers own their facts and report geometric changes.
Acceptance: unchanged queries avoid whole-geometry scans; local edits invalidate
affected dependencies while unrelated regions remain reusable; stale worker
results cannot execute. Use focused existing coverage and a comparable bounded
live sample of preparation cost, host-tick tails and navigation wait age. No
numerical speedup or 20–30x capacity is promised before measurement.

Implementation uses reusable RegionalBlockSet/RegionalSurfaceMap snapshots and
producer-keyed regional composition. Static occupancy is compiled once; physical,
storage, site and road contributions retain separate inputs. Changed regional
unions are rebuilt without copying world obstacle sets per task. Extraction
projects changed deposit inputs independently; changed support/block snapshots
retain unaffected components. Query permission overlays preserve physical
obstacles. Regional keys cache their hash but always retain exact equality;
cache eviction cannot manufacture a change or bypass dependency validation.
Regional directory comparisons/copies remain bounded by known regions; this is
not a claim that every producer emits a constant-time per-voxel delta. A changed
producer snapshot may still be projected once before its regional differences
are applied. Service-target caches validate only their complete local footprint.
Refined/excluded query views retain their captured ground epoch, including when
another world/view has since been published. Existing immutable worker submission
and server-side result validation remain the execution boundary.

Equal-input Java21 comparison against bc32ca82: 12 real graybox settlement service
and profiled navigation views, 75 local physical-scar changes, first15 warm-up,
1000 regional token lookups per settlement. Median preparation27.322ms ->1.243ms
(21.98x); p95 31.075ms ->2.148ms. Same target-count checksum121950. This is a
preparation microbenchmark, not total server TPS or population capacity. Source
build/GeometryPreparationProbe.java and r155-geometry-{baseline,candidate-final}.log.
Focused Frontier85/85 and NeoForge6/6 passed; native local-navigation36/36 passed,
guardrails/build/packaged-JAR passed in40s (build/r155-release-check.log). The nine
previously reproduced unrelated baseline failures below remain open; no full
matrix rerun or wholly-green release claim.

Ordinary exploratory full-pack Hearthvale visit (same R154 world, private display,
20FPS) admitted all four previously blocked bodies; one ate. Three retained
short meal routes still waited while other requests completed. Source inspection
found that refreshing one geometry scope removed/reinserted its deferred
requests at the queue tail. Repeated scope updates could indefinitely favor
newer scopes despite retaining a diagnostic wait age. A deterministic controlled
worker regression reproduces this before the fix. Queue rebasing now preserves
FIFO position; deferred requests also receive capacity freed by invalidation
before new queries. No food-specific priority, teleport or canonical meal reset.
Focused worker/regional/wake/incremental/hierarchical tests, guardrails and
package passed14s (build/r155-admission-fix.log). R155 HOT28actors samples showed
recent64turn means11.06/9.26ms,max43.9/46.1ms; historical R15419–23.5ms means
were at another simulation state, so this is observational, not controlled TPS
speedup evidence. Navigation backlog remained. R155b same-world live follow-up
confirmed all four previously stuck residents NOURISHED/mealNONE; last6-born-3
ate at99680. At99727 Hearthvale still had two other active meals/hungry residents,
so this is not a universal zero-hunger claim. Recent64turn means14.65/21.36ms,
max25.8/88.6ms,28HOTactors; long searches still wait (101deferred,oldest907turns).
Build/r155b-{first-live,hot-followup}.log retains the observations. Ordinary
full-pack pilot connection is exploratory, not full visual acceptance.

## Navigation scaling: accepted directions 1–5 (2026-10-14)

Status: directions1–5 implemented and scoped checks completed; committed as
`bc32ca82` and deployed to the fresh disposable R154 world on2026-10-14.
Startup/preflight/artifact identity checks passed; loaded-world performance and
graphical product acceptance remain unmeasured.
Current source adds explicit compatible geometry sharing, bounded corridor reuse,
a component-aware upper graph, typed incremental detail, segment-spatial
discovery and bounded immutable worker calculations. The integration gate still
has nine independently reproduced baseline failures listed below; this is not
a wholly green release claim. Live capacity remains a separate measurement.
The intended scale is 20–30 times the workload, with independently increasing
population and inter-settlement distance. This is a target to validate, not a
throughput promise. Increasing simultaneous HOT bodies also incurs Minecraft
entity, collision and chunk/network costs outside navigation. This section does
not raise physical limits or resume the paused scheduler implementation goal.

Retain the shared navigator, layered surfaces, unit profiles, UAE ownership and
regional version checks. The current implementation already has regional search,
bounded geometry/result caches and cooperative execution. Remaining structural
costs originally included complete cell-level route refinement before FOUND,
exact-endpoint result reuse, task-scoped geometry representations and
server-thread computation. Whole-trip provisioning intentionally still needs a
complete estimate, now independent of the shorter timed movement-leg grammar.
Cache churn frequency and exclusive live CPU shares have not yet been measured.

### 1. Shared navigation geometry and local invalidation

The geometry owner supplies reusable layered surfaces, directed transitions,
regional portals, clearance/capability facts and explicit regional versions.
Task permissions and hard bounds remain a separate typed query policy; a shared
terrain result never grants facility, inventory or activity authority. Reuse
compatible geometry across jobs and actors without duplicating it per task.
Use explicit navigation profiles; sharing must preserve width, height, step,
drop and transition-sweep constraints, including donkey versus resident bodies.

Update only changed regions and affected neighbouring transitions. Changes to
stock, hunger or assignments do not invalidate unchanged terrain. Derived
geometry, builders and caches have bounded memory and explicit eviction;
eviction cannot become a geometry mutation or a permanent loss of progress.
Do not precompute the entire expanded world to answer one local request.

### 2. Multilevel long-distance routing with incremental refinement

Keep existing local regions and introduce a compact higher-level connectivity
graph for long journeys. Produce a coarse itinerary, then refine the next
needed segments with bounded lookahead instead of expanding the complete trip
into cell-level surfaces before movement can begin. Preserve reusable segment
geometry and costs; route/segment progress has one shared navigation owner.

A traversable abstract edge requires compatible current connectivity evidence.
An approximate coarse graph may guide search only; it cannot authorize motion
through unverified geometry. Unknown knowledge, calculation pending, exhausted
search allowance and proven NO_PATH remain distinct. Local changes invalidate
affected segments and dependencies, not all journeys. Nearby detailed planning
retains its own fair admission so distant requests cannot starve local activity.
Paths must be valid; globally shortest paths are not a new product guarantee.

### 3. Shared corridors and searches toward common destinations

Reuse common route segments across compatible requests with different exact
endpoints; calculate the actual connection from each departure and to its goal.
Coalesce equivalent in-flight calculations while retaining every caller's exact
identity, generation and cancellation/wake relationship. Releasing one caller
must not cancel a calculation still needed by another.

For frequently used destinations, consider bounded reverse route trees shared
by compatible actors. Caravan members share a compatible strategic corridor;
group composition and formation remain with their existing owners, and local
movement remains individual. Goal selection, service reservations, waiting
positions and actual arrival are not owned by a shared route cache. A proven
negative result may be reused only under its exact geometry/policy dependencies;
pending work, unknown terrain or safety limits must never be cached as NO_PATH.

### 4. COLD travel over retained segments and semantic events

Extend the existing movement mechanism to consume the shared itinerary and
segments; do not introduce a parallel COLD movement authority. Retain exact
actor/cargo identity, route version, segment progress, simulation-time origin,
speed and the next relevant event. Position is derived from progress along
known traversable geometry, not a straight line between settlement centres.
Avoid mandatory per-cell/per-tick search and durable position updates solely
to describe uneventful travel.

Arrival, hunger, encounters, geometry changes and physical acquisition may
interrupt travel at their semantic time. A spatial index must discover actors
inside long segments, including entry into player-loaded areas, before the next
settlement arrival. HOT materializes the current lawful position and preserves
time/speed continuity; it does not replay missed travel visibly or double-credit
progress. Existing physical custody takes precedence over COLD execution.
Recovery retains the same journey and exact ownership. Unloaded unknown terrain
needs declared generation/survey knowledge or visible knowledge waiting; this
design does not grant travel through ungenerated or unobserved obstacles.

### 5. Bounded off-thread calculation with server-owned acceptance

Move eligible pure region construction and path search to a bounded worker pool
over immutable captured geometry. Workers cannot read live Minecraft state,
mutate domain state, acquire bodies or emit physical effects. Results declare
their query identity, generation, profile/policy and geometry dependencies.
The server validates current dependencies and ownership before accepting them.
Unrelated world revisions alone must not discard a still-valid result.

Bound submissions, memory, unfinished work and result publication; retain fair
admission, cancellation and visible backpressure. Shared synchronized caches
must not serialize the intended parallel work. Specify deterministic selection
and publication/recovery semantics before adoption: thread completion order is
not domain priority, and replay must not rerun asynchronous calculations to
rediscover a recorded decision. Additional threads supplement work reduction;
eight cooperative searches currently mean eight interleaved jobs, not eight CPUs.

### Delivery order and proportionate verification

Start with shared geometry/local invalidation and corridor reuse (1 and 3),
then long-distance hierarchy/refinement (2), followed by its COLD integration
and bounded workers (4 and 5). Exact implementation slices follow the affected
caller lifecycle; no whole-navigator or whole-simulation rewrite is required.
Full-world flow fields and a Recast/Detour migration are deferred alternatives,
not dependencies of this direction. Local crowd avoidance and service access
remain separate from strategic routing and cannot be replaced by route sharing.

Use one bounded baseline to distinguish geometry construction, search,
refinement, query/rebase overhead, cache hits/misses and invalidation reasons.
Compare the same inputs for many actors toward one destination, an extended
inter-settlement journey and one local geometry change. Include cold versus
warm caches, route wait age, memory and server-thread time. Check profile/permission
separation, obstruction/unknown knowledge, caller cancellation, stale result
rejection and the changed HOT/COLD/recovery boundary using relevant existing
coverage where possible. A larger workload test must show queue progress and
bounded memory, not merely a responsive server while actors wait indefinitely.
Do not multiply independent microbenchmark gains or claim 20–30x server capacity
from fewer path requests. Broaden testing only for a remaining named uncertainty.

#### Implementation measurements (2026-10-14, not live TPS)

Equal-input pure-Java probes compare the unchanged R153 Frontier JAR at source
`5d0f5dfb` with the navigation-scaling working candidate. Java21, `-Xms256m
-Xmx1g`, one synchronous planning owner on both sides; identical flat1024×32
known terrain with one wall/gap and endpoint sets. Every returned endpoint and
edge is checked. The candidate's two-worker adapter is verified separately;
these numbers isolate algorithmic reuse, not parallel CPU gains.

| Scenario | R153 work units | Candidate work units | Other evidence |
| --- | ---: | ---: | --- |
| 30 nearby pairs over960blocks | 3,920,895 | 438,772 | Total path edges29,232→29,328 (+0.33%); same31,232 terrain reads |
| 300 simultaneous requests to a common destination | 35,295,597 | 2,749,254 | All finish;2,147→251 planning turns; peaks7active/128deferred on both |
| 100 repeated requests with warm terrain/corridors | 11,104,889 | 122,648 | All finish;789→11 turns; no terrain reread |
| 100 requests after one regional obstruction change | 11,341,835 | 2,208,574 | All finish;871→286 turns; only256 terrain samples reread on both |

The probes and raw logs are retained under the active implementation checkout's
ignored `build/NavigationReuseProbe.java`, `build/NavigationPressureProbe.java`,
`build/nav-scaling-reuse-{baseline,current}.log` and
`build/nav-scaling-pressure-{baseline,current}.log`. Shared-host wall times are
not a controlled TPS comparison. The separate24,000-block segmented check
reaches the exact final goal after bounded continuations; incomplete detail
cannot satisfy a complete-route caller. No physical actor limit was raised.
Full-world capacity at20–30× population/distance remains unmeasured.

Integration qualification: the full `guardrails check` completed in16m15s;
Frontier1532/1543 passed and NeoForge732/734 passed (one skipped). The nine
remaining failures in `PopulationMigrationProcessTest` (three),
`ResourceSiteColdHarvestReceiptTest` (one), `ResourceSiteHarvestProcessTest`
(one), `RouteConstructionTaskProcessTest` (one), `RouteMaintenanceProcessTest`
(two) and `FrontierProcessSceneSdkTest` (one) were reproduced unchanged against
the clean source baseline `5d0f5dfb`:80 focused tests, the same nine failures,
49s, `/tmp/pm-navigation-baseline-affected.log`. They are pre-existing failures,
not evidence that the new navigation caused them, and are not waived or marked
fixed. This comparison does not decide whether each underlying cause is in
production or its fixture. A separate baseline-repair task must classify them
before claiming a wholly green release gate. Do not launch another full matrix
to reconfirm these known results.

The other original failures were in the empty-account buyer fixture (including
its catalog consumer) and a restart fixture reusing a closed file store. Those
fixtures have been corrected: focused buyer/catalog/architecture33tests and
calendar3tests passed in1m51s (`build/nav-scaling-fixture-correction.log`). The
final guardrails gate passed12s (`build/nav-scaling-final-guardrails.log`).
Core native369tests had367passes; the two invalid physics-test
preconditions were corrected and the affected ambient-physics slice passed
10/10. Local-navigation passed36/36; build and packaged-JAR checks passed.
No full-pack live TPS or new graphical product acceptance is claimed here.

Research references supporting the direction (not measurements of this project):

- [HPA*: multilevel abstraction and progressive refinement](https://webdocs.cs.ualberta.ca/~jonathan/publications/ai_publications/jogd.pdf).
- [HAA*: heterogeneous actor sizes and traversal capabilities](https://harabor.net/data/papers/harabor-botea-cig08.pdf).
- [Factorio: reusing path segments and negative results](https://www.factorio.com/blog/post/fff-121).
- [Factorio: abstract geometry as a search heuristic](https://www.factorio.com/blog/post/fff-317).
- [Supreme Commander 2: shared tiled flow fields](https://www.gameaipro.com/GameAIPro/GameAIPro_Chapter23_Crowd_Pathfinding_and_Steering_Using_Flow_Field_Tiles.pdf).
- [Recast4j: optional Java navigation toolkit](https://github.com/recast4j/recast4j).

## Frontier v3 saved-body departure follow-up (2026-10-08)

Command/scheduled planning and reduction construct unpublished candidate images.
Their full cross-world audit is deferred to the mandatory final pre-WAL
transaction validator; local declarations, exact activity/custody checks and
the publication reference-closure barrier remain enforced. An exception must
restore the enclosing validation scope. Bootstrap/recovery retain full audits.
Ambient release eligibility is a read-only domain query using the same local
release facts and registered owner capabilities as the real mutation; it must
not construct speculative draining and closed world images.

The ambient executor admits saved-body departures against the existing
operational `runtime.softBudgetMillis` (default 3 ms). This is a host soft
admission budget, not a canonical cadence or a total server-tick ceiling.
At least one transition can progress, and an admitted transition completes
without interrupting a save/custody fence. Remaining exact actors enter a
bounded, fair, runtime-only probe queue; selecting a candidate does not consume
its obligation. Ordinary active navigation is not gated by this departure
budget. Recovery reconstructs obligations from canonical leases/body state and
the saved physical ledger, not from this ephemeral queue.

`v3 inspect performance` exposes `ambientDepartureQueue.depth` and
`oldestHostTicks`. These are host admission pressure, not simulation delay or
evidence of completed departure. Required durability remains a fence: merely
submitting a write never authorizes physical insertion or custody release.
The current physical-ledger protocol below separates waiting for that fence
from blocking the server thread.

Positive saved-departure acknowledgement is published once per accepted entity
write batch, not once per resident. The ledger retains each exact identity,
residence and current write/sync/read fence. Failure to publish rolls back new
in-memory saved-proof markers so later work cannot release custody on an
unpublished acknowledgement. This coalesces an existing durability boundary;
it does not postpone a birth intent, canonical WAL or required save barrier.

Initial static chunk presentation uses separate bounded read and mutation
admission. Read checks consume the existing operational `runtime.weightBudget`
(default256) and `runtime.softBudgetMillis` (default3ms). First-visibility mutations
share that operational count ceiling rather than an additional eight-cell cap.
An admitted operation finishes its
safe effect; time pressure stops further admission, not half a block/provenance
transition. CURRENT cells spend no mutation slot. Yielded work retains its
exact next attempt and cannot be classified as a physically blocked pass.
Nearest-player selection alternates with FIFO so package preparation cannot
starve distant pending chunks. Multiple ingress queues retain one obligation
per chunk. Initial static/current-owner handoff remains required before sending;
accepted presentation is retained within this runtime, and natural reload
still rechecks dynamic handoff rather than replaying all static geometry.
Restart retains the initial actual-world check, not a guessed persisted cache.
The full deferred structural projector and field write budgets are unchanged.

## Shared physical journals (2026-10-09 adoption)

All nine current physical SavedData families use the same bounded journal core:
actors, fields, block provenance, depot/player clicks, object boards, hopper
identities, external observations, managed effects and infection provenance.
They remain separate explicitly typed world/dimension/store streams. The family
adapter owns codecs, immutable evidence, physical admission and retirement;
storage never chooses a crop, actor, effect, conflict or canonical transition.
The obsolete stage-field explosion registry and its writer are removed, not
migrated. Canonical transaction WAL and Minecraft region/entity/player storage
retain their existing owners and non-interchangeable contracts.

`FrontierV3PhysicalStoreKind` declares stable store/table wire tags; composition
rejects duplicate table tags, store tags and paths. `FrontierV3PhysicalStores`
registers exact owners, flushes them at physical turn exit and drains every
registered level on orderly server release, including stores opened without a
canonical runtime. An explicit owner handoff drains before replacing a ledger;
ordinary lookup cannot silently replace a competing writer.

Actor streams retain the4096-row/32MiB profile. Other physical streams use the
explicit131072-row/64MiB profile, allowing65536 block/patch records plus headers
without globally increasing actor capacity. The hard recovery ceiling is the
same declared profile; checkpoint NBT accounting permits128MiB structural
overhead for physical streams. The frame, queue and retained-tail bounds below
remain unchanged. Aggregate capacity is checked before durable admission; an
oversized effect fails visibly rather than admitting an unrecoverable witness.
This is a bounded refusal, not a promise that every theoretical combination of
per-effect maxima fits one stream.

Field initialization/ownership use immutable256-cell ID buckets plus small
headers. External/managed observation queues retain immutable256-record shards
and absolute cursors: advancing one candidate changes a header, not a copied
whole remaining list. Tombstones retire completed shards and codec caches.
The player-click stream journals only the exact changed container witness.
Initial population and recovery may inspect the complete image; ordinary
progress does not re-compress/re-encode an unchanged registry. Background
checkpointing still compresses immutable complete images at rollover.

Player edits, external/managed explosion capture and infection replacement
require a forced journal receipt before their non-replayable physical action.
Result publication and canonical acknowledgement remain separate boundaries;
managed effect evidence retires only after canonical confirmation. Infection
replacement retains its exact predecessor in PREPARED evidence. `setDirty` or
queue submission alone is never durability. Co-publication of metadata and
facets is atomic only inside one stream, not across PM/native files.

All live and read-only file readers recover checkpoint plus tail and validate
kind/world/dimension/schema and record key/content. Vanilla failed-load fallback
uses that same recovery and cannot fabricate an empty ledger. Old field15,
observation2, managed-effect4 and infection5 schemas are rejected; deployment
requires a fresh disposable world, with no dual write or compatibility decoder.
Supported unchanged schemas still use the new physical journal envelope.

`v3 inspect performance.physicalJournal` is now an array of registered entries:
`world`, `kind`, `journal` pressure (durable/checkpoint sequence, queued writes
and bytes, retained bytes, force groups, appended bytes). Consumers must not
treat it as the former actor-only object. Legacy simulation startup/preflight
and broad callbacks are excluded before runtime construction during a selected
v3 launch; the actually shared DH service has its own lifetime.

Implementation and verification receipt:
`work-orders/PM-SHARED-STORAGE-20261009.md`. Source63a7c011 is deployed to fresh
test world R76; its delivery receipt records live validation. This adoption has
no comparable before/after TPS or whole-path speedup measurement. The R75 actor
measurement below does not establish a speedup for the other eight streams.

## Physical carrier journal (2026-10-09)

The generic keyed-image journal owns storage ordering, checksummed frames,
durable receipts and checkpoint publication. The carrier codec alone owns its
closed actor facets; the body controller alone owns permission to insert bodies.
Canonical simulation/WAL and Minecraft-world mutation remain single-writer on
the host. This is an I/O lane, not parallel world mutation or a second authority.

Carrier format11 replaces full compressed registry writes with dirty-actor
images and explicit tombstones. The compressed `.dat` is only a checkpoint;
the sibling `.dat.journal` contains the required ordered tail. Every recovery,
offline repair and diagnostic file reader must combine both. Existing disposable
format10 worlds are rejected; deployment needs a new test world, not inferred
migration or a checkpoint-only fallback.

An ordered bounded writer groups up to16 queued requests within one64-record
segment and acknowledges them only after file force and required directory
force. Each request retains its exact sequence and immutable submitted bytes.
The queue admits at most64 requests/16MiB per store; the shared disk executor
is bounded. Writer failure latches visibly and fails outstanding receipts;
capacity pressure never drops a critical cause or silently declares success.
Only one writing store owns a path at a time; offline publication requires a
stopped writer, not simultaneous repair of an active server ledger.

At128 new records a separate bounded checkpoint lane compresses an immutable
image. Atomic checkpoint publication precedes retirement of complete covered
segments; the active tail remains authoritative. Retained journal bytes are
bounded at64MiB; the keyed image is bounded at4096 rows/32MiB and keys at256
characters, so a published snapshot remains within its recovery budget.
Compression may overlap appends; file publication/deletion is
serialized with recovery reads. A truncated final frame is not an acknowledged
cause and is ignored read-only on recovery; the next authorized append repairs
that exact tail. Complete corruption, a sequence gap or missing checkpoint
fails closed. Orderly shutdown drains admitted writes and pending checkpoints.

Body insertion now retains an explicitly declared unstarted ticket containing
exact identity/epoch, admission predecessor, residence generation and receipt.
The first request returns DEFERRED without inserting. A later server turn checks
the receipt, current declaration, geometry and resource projection again before
consuming the ticket and attempting insertion once. A proven unattempted request
can be cancelled on demand loss or shutdown; cancellation itself is durably
ordered. Unknown physical insertion outcomes retain the existing ambiguity
protocol, never a fabricated absence or a retry permission. Required departure,
entity-write acknowledgement and canonical WAL fences still wait synchronously
where their current caller requires the result; their safety is not weakened.

`v3 inspect performance.physicalJournal` reports durable/checkpoint sequence,
queued writes/bytes, retained bytes, forced groups and appended bytes. The
counts are observed work, not a measured speedup. No speculative parallel
navigation/calculation pool is introduced: immutable candidate computation may
be delegated later only for an evidenced CPU bottleneck, with revision-bound
validation and canonical commit on the single owner.

Implementation evidence: active checkout `pm-f06r3-facility-lane-recovery`,
implementation commit `57f0278e` (base `e55cb673`). Focused selection104 cases:
103 passed initially, one obsolete compiled-owner expectation corrected and
its complete five-case suite passed. Generic journal tests cover shared force
receipts (two requests/one force), immutable submission, row/tombstone recovery,
checkpoint preservation, torn tails including a full segment boundary, corruption,
publication failure, background snapshot plus later tail and image capacity.
`guardrails`/`verifyPackagedJar` pass; canonical governance validators pass.
Native `runFrontierV3SceneGameTestServer -PfrontierV3GameTestSlice=body-lifetime`
executed20 nonempty cases, all passed, including real async acknowledgement and
proven unstarted cancellation. An earlier failure exposed the missing world
identity in the ticket key; corrected before the green native run. Storage
capacity hardening and explicit test-only crash-fixture renaming were verified
locally afterward, not claimed as another native artifact run. The native
server saved all dimensions and exited. Clean detached release was deployed as
R75 with a fresh format11 world. Controlled five-pair real-file A/B measured
32 identical synchronous durable actor mutations against the baseline JAR:
median20.824ms old versus2.714ms new (7.67x), encoded bytes291562 versus19904
(93.17% reduction). This excludes checkpoint rollover and is not total TPS,
physical disk-device bytes or whole-pack speedup. Ordinary full-pack boundary
and actual indexed actor-admission scenarios passed; see
`frontier-v3-carrier-journal-r75-20261009.md` for identity, JFR and limits.
No full player acceptance or asynchronous canonical-WAL change is claimed.

Source/focused verification and a read-only same-image preflight measurement
are recorded in `frontier-v3-settlement-feature-audit-20261008.json`.
They do not establish an end-to-end boundary latency or full-pack speedup.

## Legacy runtime and Visuals reference

The following schema-v40/Visuals values describe their respective historical
pipelines, not Frontier v3 simulation targets or current-stage acceptance.

Schema v40 has one server-thread admission controller. Non-critical regional,
railway, settlement and projection work shares a default soft budget of 3 ms
and 256 weighted operations per tick. Safety-critical combat attribution,
reconciliation and an already-started idempotent operation are not abandoned
when that soft budget is exhausted.

Use `/pale_mirror performance` as an operator to inspect the current tick,
deferred work, cumulative overrun count and per-work average/max duration.
The settings live in `pale-mirror-server.toml`:

```toml
[runtime]
softBudgetMillis = 3.0
weightBudget = 256
```

Authored residents have a separate visual-only AI LOD in
`pale-mirror-visuals-server.toml`. All 48 stable entities remain visible, but
only 16 nearby residents run vanilla AI by default.

Fresh-world planning is also bounded. Visuals samples mountain biomes cheaply,
derives nearby foothill candidates and ranks their footprint without constructing
NoiseChunks. The default six-worker genesis pool evaluates indexed terrain-ranking
work and region-feasibility waves concurrently. A bounded two-waves-ahead window
lets a free worker take another candidate instead of waiting for the slowest probe. Nested work runs inline to avoid
pool starvation; final acceptance remains sequential and deterministic. Set
`genesis.plannerWorkers` between 1 and 16 in `pale-mirror-visuals-server.toml`;
`1` retains the serial recovery profile. An accepted region normally spends one exact five-point settlement
survey, two bounded mountain-face and local-pad searches and one bounded railway-corridor search.
For a production-sized batch, each surveyed center may try up to 24 exact
settlement candidates and each MineSite may try at most 24 exact candidates.
The accepted Township then caches a 130-column, sixteen-block-grid relief
snapshot and may evaluate 24 deterministic layout transforms inside one shared
768-probe ceiling. Only the selected rail corridor is verified column by
column; local cut/fill remains current-chunk worldgen work. `performance` reports site, mine
and rail probe classes separately, along with planning and catalog compile
time, worker count, evaluated candidates and discarded speculative attempts. The production output range remains 3/5/6 with a 160-center survey cap,
20,000-block radius and 2,500-block final spacing. Packaged two-start and visual
audit gates may explicitly request one complete region because cardinality and
multi-region spacing have separate tests. The latest full-modpack natural visual
audit on seed `7391842605318702447` planned one strict dual-mountain region in
86.932 seconds and compiled 263 chunk slices before observing exact genesis
stamps. This is an integration/aesthetic fixture, not a production five-region
throughput claim. Production never weakens terrain to force its target.

On the full private-pack seed `7391842605318702447`, the production 3/5/6 survey
fell from 172.745 seconds in the sequential profile to 51.245 and 51.330 seconds
with six workers (3.37x). Both clean starts produced the same probe counts, catalog
hash `f9abf85a50a91e27` and byte-identical genesis SavedData. Equal-distance coarse
height samples use a coordinate-key tie-break so immutable-map order cannot alter
roads or managed-area heights between JVM processes.

For an evidence-grade profile, run the private server on its JDK 22 runtime and capture JFR:

```bash
scripts/capture-runtime-jfr.sh <server-pid> 120s build/profiles/pale-mirror-runtime.jfr
```

The Visuals GameTest and packaged two-start harness use only the current supported
runtime profile; the retired Sable renderer integration is not loaded.

The hot-path acceptance target is: no loaded-chunk static construction, no
full loaded-entity census, no vertical chunk-volume rail scan, no repeated
unchanged projection reconciliation, and no watchdog stall. Worldgen slice timing
is also reported by the Visuals runtime and in
the server log when its immutable catalog becomes ready.

## Frontier v3 physical-scene scale protocol

Geometry refresh reuses the exact immutable authored road declaration instead
of recompiling its complete footprint on each unrelated local change. Route
replacement and bootstrap/hydration boundaries invalidate that view; availability
and witnessed physical damage remain separate current facts, never hidden by
the declaration cache. Independent unchanged support/obstacle components retain
their identities so a local obstacle does not rescan every road column.
Extraction geometry depends on the declared support/body/natural-block query
footprint: a baseline invalidation outside it cannot rebuild every quarry.
Local exclusions and changed declarations still reach their owning provider.

The canonical geological exclusion set uses one immutable base plus at most64
appended positions, with bounded compaction and no retained chain of old worlds.
An exact append proof permits checking newly added positions against the same
bootstrap; compaction, hydration, unknown lineage or a different bootstrap use
complete validation. The persisted set grammar, capacity, before-effect fences
and exclusion meaning remain unchanged. These are structural cost corrections,
not by themselves a measured chunk-delivery improvement.

Initial static and field projection translate one retained window of at most256 planned
native writes through the registered mutation-owner port. The geology owner
validates every exact unindexed baseline position/revision and forces one
versioned bounded WAL fence before the first physical write. A yield retains
that same window, never shifts it by one cell and submits another transaction
per block. Native per-block observation, indexed field/worksite witnesses,
physical claims, operation/time budgets and all postconditions remain active.
The fence only withdraws knowledge; it grants no mining, stock, custody,
materialization completion or permission to overwrite foreign blocks. Failure
before durable acceptance publishes neither preparation nor physical effect.
Schema279 rejects the previous single-position fence protocol at recovery;
no mixed replay/compatibility implementation is retained for disposable worlds.

Initial field presentation and current-image catch-up use the shared operational
write budget, capped at256 and the existing5ms turn fence. Biological growth and
worker processing retain their own cadence; catch-up is not worker processing. Its exact
predecessor batch remains durable before any effect, including partial/restarted
ranges; the registered cross-owner preparation runs again before a recovered
range can write. Failure never advances the cursor or edits the field. The
immutable projection-image proof is memoized on that witness alone; hydration
and any changed witness have their own proof. Growth, harvest, construction,
field activation and chunk handoff keep their existing semantic/time checks.

The v3 world keeps exact people, bioforms, cargo and objects. It must not
answer a large event by turning forty residents into one representative body or
by maintaining a second aggregate combat state. A large operation is instead
split by spatially indexed, bounded HOT subscenes; each subscene retains the
same canonical actor/cargo IDs and durable lease/recovery rules as a small
operation.

Before raising a configured physical-scene or active-mob limit, record a
baseline and candidate using the same commit family, seed, world/profile,
player route, view distance and warm-up. Capture a JFR from the actual server:

```bash
scripts/capture-runtime-jfr.sh <server-pid> 120s build/profiles/frontier-v3-scene-<seed>-<limit>.jfr
```

The evidence bundle must state active scene/subscene count, exact managed body
count, operation/lease/cargo correlation, queue depth and deferral age, p50/p95/p99
MSPT, maximum stall, CPU, allocation/GC and save/recovery result. Pair it with
a checked-in declarative causal scenario at the same seed. The candidate is
rejected on any duplicate/lost exact identity, unbounded queue, silent COLD
fallback, missing post-restart evidence or regression outside normal variance.
TPS alone is not a scale result.

### R195 repeated expedition validation (2026-10-19)

A45s steady-state JFR on the mature R194 world recorded1084 server-thread CPU
samples:629 included GoodsTripPlanning,512 its selected-trip preparation and428
ExpeditionJourneyProof.require (inclusive, not additive). Full collision checks
of the same outward/return paths repeated during dry admission, final admission
and replay. The startup capture separately includes structural initialization;
it is not evidence of repeated steady-state world compilation.

PedestrianPathValidation retains at most128 exact compressed paths and their
complete immutable geometry versions, including profile and access scope.
Unchanged evidence reuses success; a changed version or unknown path performs
full validation. Failures are not turned into successful cached paths. This is
derived calculation evidence, never movement, arrival or custody authority.
On the same retained3898-edge itinerary,20 checks took602ms versus31ms including
the candidate's first validation. This is a warm-validation measurement, not a
20x server/TPS claim. Evidence: implementation build/r195-{steady.jfr,
steady-profile.json,inspection.log}; unrelated host/runtime conditions are not
controlled by this isolated comparison.

Planned-write preparation passes the exact producer continuation through every
registered owner. A pending geology or navigation command wakes that producer only
after its exact durability receipt; an immediate acceptance continues in the caller.
PREDECESSOR backpressure does not fabricate a callback or a completed write. No
caller waits for a later general scan merely because one owner discarded its port.
Current-image field batches amortize these fences while retaining individual native
permissions/preconditions/outcomes. Shared capacity is admitted before beginAttempt;
a waiting field operation spends neither a live attempt nor another turn's budget.
