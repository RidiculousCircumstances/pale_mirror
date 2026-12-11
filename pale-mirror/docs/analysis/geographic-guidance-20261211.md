# Geographic guidance before physical preparation

## Scope and causal map

The requested correction is a shared navigation accelerator, not an alternative
movement model. The native forestry request584956 spent4.599s CPU/4.765s wall
in the existing planner. Queue time was0.119s. Exact regional preparation,
including unrelated cave components, dominated that request. See
[the production-route investigation](production-route-latency-20261211.md).

The resident activity still supplies physical start/allowed targets/profile and
owns progress. `CooperativePedestrianPlanner` owns admission/publication and its
world-scoped region/corridor caches. After local/place/warm-route attempts, the
same `HierarchicalPedestrianSearch` now:

1. Builds a bounded coarse geographic suggestion with existing JGraphT-backed
   `GeographicPassageDetour`, using32/64-cell spacing and a384-cell halo. This
   variant keeps the1024-vertex bound; the existing caravan factories are unchanged.
2. Uses captured support/collision columns first. For missing facts it can ask
   the world's existing generator forecast through `PedestrianGeographicSurface`.
   Known native wet/hazard cells take precedence. The provider is injected into
   the planner and retained across its place-to-exact refinement.
3. Rasterizes the suggestion into preferred region tiles plus a one-tile halo.
   Targets remain included. The existing physical graph proves every actual edge.
4. Retains outside candidates. On exhaustion it drops the suggestion, returns to
   the ordinary expanding rectangle, and continues the same saved search.

The helper shares the caller's work allowance, cancellation and worker CPU
slice. Endpoint selection, graph/column work and rasterization share a32768-work
ceiling. Proximity does not bypass guidance after cheap local preparation has
already failed: native inspection found an89-cell demand still doing millions
of regional work. The short-river replay above exhausted the same23552local
work in both versions before comparison. Failed/exhausted advice yields the ordinary search, never NO_PATH or
physical movement permission. Its memo is bounded8192; active state is charged
to retained-memory accounting and released after preparation/close. Native
world/owner/WAL/checkpoint formats and Rust ABI are unchanged.

The NeoForge provider reuses `FrontierV3GeographicTravel.surface`: shared8192
surface cache, worker-local noise samplers, generation outside the short cache
monitor. It loads no chunks, joins no future and publishes no terrain observation.
World registration enables this producer before navigation starts; existing
world close/cancellation retires it. A first worker miss can construct its noise
state synchronously; column/work counts are not a CPU-time guarantee.

## Verification and matched replay

Ignored proof directory in implementation:
`build/geographic-guidance-20261211`.

87 selected tests passed, including existing worker planning, knowledge
continuation, invalidation and component boundaries. Seven new checks cover a real
dry crossing, a short goal requiring a distant crossing, misleading guidance requiring an outside detour, a dry lower path
under a wet upper level, cooperative total work, native water defeating a dry
forecast, and forecast advice across an uncaptured gap. In the last case the
physical query still returns UNKNOWN_GEOMETRY with actual missing facts, no
usable route and unchanged captured geometry.

Matched baseline is ee75da092. The probe overrides only the three modified
baseline classes; inputs and profile are identical within each comparison. The
full work count includes guidance. A12-million-work cap bounds the experiment;
PLANNING means unfinished, not NO_PATH.

| Input | Baseline | Guided captured-geography version |
| --- | --- | --- |
| River fixture,1024-cell span | PLANNING after12,001,280work/1278regions;0.750s CPU | FOUND physical1601-support path;3,624,192work/399regions;0.590s CPU;5295guidance work |
| Nearby river fixture,80-cell span | FOUND657-support path;4,280,556work/453regions;0.592s CPU | FOUND same length validated path;1,506,535work/161regions;0.491s CPU |
| Saved native584956 contacts | PLANNING after12,001,280work/831regions;19.388s CPU | PLANNING after12,001,280work/830regions;19.740s CPU;empty4997-work suggestion |

These are cold single-process query measurements, not a whole-server speedup
or a timing distribution. CPU excludes checkpoint decoding and includes search
initialization. The native replay used checkpoint5342247 and71 original target
contacts from the real request. `forFrontier(...).forProfile(VILLAGER)` is not an
exact capture of the live facility/departure permission scope; it must not be
compared directly with the4.765s live latency above. Input hashes are retained.

The empty native suggestion was investigated rather than advertised as a win.
Endpoint ground was dry. Refusals contained water and absent support columns,
including1774,3135 near the source. Halos384/768/1536 and source/target lattice
alignments all exhausted without a hint. A catalogue fallback found no additional
surfaces in those columns. This justified connecting the existing generator
forecast instead of enlarging the physical search or pretending unknown land
was confirmed. The table predates that provider connection; it does not prove
the final native query's resolution or its end-to-end speedup.

## Delivery

Source commits f5206bcb1,6b54261ca andc24463ca5 (final tree
d92eec421b2a000d00a473478364c8b0311438da). Clean identified package verification
passed. Published/installed through pack scripts, with native clean stop and
joint compatible resume of world `natural-joint-food-seed140-20261208` / database
`pm_main_joint_food_20261208` / namespace7248c987-6f98-4b2e-9dd4-b6070124a6ed.
Installed SHA25630289d58f2151f7d3a0f59d36c0db038c94dc30a21d449837e8b93b7e075b438.
Final process f51a8aee-a2f5-43c9-8cc5-9fab80a8c4f7 registered330 residents at5476854.
JVM2523126/wrapper2523083. Final deployment proof is in the final-delivery subdirectory.
Native adoption and final process checks are retained alongside deployment proof.
Broader economic sustainability and universal navigation acceleration are not
acceptance claims of this slice. No push.

Native adoption on6b54261ca: snapshot calculation444022855, start(-456,71,5244),
14contacts:5776guidance work,40preferred tiles,guided=true. Another snapshot
426498702 consumed7183guidance work and5generator columns; it later used the
ordinary window. These worker-captured snapshots establish production wiring,
not terminal completion of those requests. Native check recovered330/failed0,
20TPS, P99≤1.5ms in short idle-player samples; not a load benchmark.

Final c244 native snapshot63712396 consumed8587guidance work and8forecast
columns, then used ordinary fallback (no hint). At5477337 the final process
had330recovered/0failed,20TPS, P99=1.3ms over100ticks, zero players/native bodies.
No tick acceleration, grants, assignments or resource edits were used. This does
not establish a native speedup: failed suggestions still fall back and the
original584956 remains unresolved. No task-owned trace/JFR or observation remains
running. Proof1.8MiB; filesystem free122GiB. Source and pack tracked state clean;
longstanding pack .f0v-baseline preserved.
