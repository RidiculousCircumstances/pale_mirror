# Expensive navigation searches: December 1

Diagnostic of source `5e78f0cf091aff3049cdb432061fb14de3e7a558`, using the
existing 30-second `native-final` JFR. No new game run, runtime mutation or code
change was needed. This is a diagnosis, not proof of regional food stability.

## Exact requests and elapsed-time accounting

Both queries returned `ESTIMATED:CONNECTED_REGIONAL_ESTIMATE`, with extent
`maximumSurfaces=2, detail=REGIONAL_ESTIMATE`.

| Instrumented interval, milliseconds | 8481 | 31131 |
| --- | ---: | ---: |
| Request to publication | 7619.072 | 6040.166 |
| Summed worker CPU | 2823.449 | 3087.872 |
| Running interval union minus CPU | 1751.794 | 825.430 |
| Submitted queue intervals excluding running | 1401.377 | 676.292 |
| Outside submitted intervals | 1642.452 | 1450.572 |
| Initial request to first submission, included above | 6.360 | 0.590 |
| Last computed to publication, included above | 1.047 | 0.805 |

The first four components below total elapsed partition the wall-clock span.
Do not add individual worker wall times: requeue/future completion can start
another envelope before the previous envelope emits COMPUTED. Union intervals
avoid that overlap. CPU measures the traced worker envelope, including its small
tracing/scheduling overhead, not just the A* loop. Thread CPU and elapsed are
separate measurements. The off-CPU residual is not automatically lock waiting.

8481 starts at `(3435,66,4350)` and has 14 targets; the planning snapshot's first
target is `(3325,64,4282)`. Work: 201483, 3522 quanta, 881 flights.
31131 starts at `(1908,72,3015)` and has two targets; the first is
`(1816,67,3180)`. Work: 249017, 3880 quanta, 970 flights.
The old trace records only target count and demand/view hashes, not every target
or the body profile. The snapshots provide one target only. Therefore replaying
genesis with this first target would not reproduce these exact live requests.

## Per-stage cause

1. **Initial admission:** sub-millisecond to 6.36 ms. No seconds-long initial
   queue is present in these two cases.
2. **Optimistic local search:** both exhaust 11776 units before regional search.
   Exact-quantum/thread-correlated samples contain this branch 13/115 and 11/117
   times. This is paid speculative work which did not finish either request.
   Multiple goals suppress the separate reverse-local probe. Sample shares are
   statistical evidence, not exact per-phase CPU timers.
3. **Target preparation:** `initializeTargets` eagerly obtains the source and
   target regions and classifies goal components. 8481 is observed at 34234 work
   with three regions while still in ENDPOINT_REGIONS. There is no evidence that
   14 independent full route searches were run: this remains one multi-target
   search. Exact time for each target and optional destination probe is absent.
4. **Regional expansion:** the snapshots reach only 25 regions/25 graph nodes
   for 8481 and 38/35 for 31131 before their final answers. The expensive branch
   is `expandStep -> region -> topology -> detailed region build`, not a huge
   ready-graph priority queue. On a cold compact-topology miss,
   `PedestrianRegionTopologyCache.lookup` calls `detailed.apply` first; the compact
   projection saves retention and later queries, not this initial detailed build.
5. **Detailed region preparation dominates:** 95/115 and 101/117 correlated
   samples include region construction. Survey accounts for 85/115 and 83/117;
   connection for 8/115 and 12/117. Survey obtains every raw solid support,
   including buried/blocked levels, calls `clearanceKnown`, then calls
   `blocked -> clearBody -> contacts`. Knowledge and contact checks can separately
   traverse the same body volume. Fractional/edge poses additionally require
   swept-volume checks to establish one connected contact component. This is
   correct collision work multiplied by too many candidates and repeated reads.
6. **Cell-provider overhead:** 26/115 and 29/117 samples stop in
   `ThreadLocalMap.cleanSomeSlots`, through `SectionNavigationCells.cell:46`.
   Its one-section recent cache calls `RECENT.set` after section/view switches;
   body halos/sweeps repeatedly cross those boundaries. These stacks establish
   where ThreadLocal maintenance is paid. RECENT is a single static final key:
   they do not prove it creates stale keys or that another key's leak exists.
7. **Cooperative continuation:** every ~0.75 ms CPU quantum returns to the
   executor; after at most four, `PedestrianSearchTask` completes its flight and
   the shared navigation owner polls/adopts/re-admits it. Small waits repeat
   thousands of times. For 844/881 and 904/970 flights, the next submission is
   matched to its actual owner RUNNING interval by thread and timestamp.
   Between those flights, 1332.883/1197.965 ms overlap that owner's own
   QUEUED-to-RUNNING interval; another 192.510/149.792 ms is inside its processing
   before submission. This is real cumulative continuation latency. It is not
   evidence that every owner operation is unnecessary or that all unmatched
   gaps have the same cause. 8481's explicit SERVICE_YIELD lasts only 1.778 ms.
8. **Completion:** these requests are estimates, so no detailed itinerary
   refinement follows. Last computed-to-publication takes about 1 ms. There is
   no long final publication blockage in either case. Planning snapshots show
   zero search resets; global invalidation counters stay zero in this window.

Inclusive sample frames overlap and must not be added as independent costs.
The 115/117 samples identify dominant branches, not millisecond precision.

## Bounded mechanism check

Ignored `native-final/kernel-probe/` compiles diagnostic copies of the unchanged
production region builder/column/body/cell algorithms with counters. It builds
four source/first-target tiles from the immutable genesis, for villager and
donkey profiles, then repeats against the same view. This is a **mechanism
check**, not a reconstruction of the missing live targets/profile/access scope
or a controlled latency comparison. Warm-up and the counters perturb timings;
the profiles share underlying immutable terrain cells.

For tile `(207,267)`, villager first pass:

- 256 columns expose 1253 raw supports; only 309 remain walkable (maximum 18 raw
  levels in one column).
- 1253 known-clearance calls plus 3456 contact-pose checks cause 7735 clearance
  evaluations and 1347 sweeps.
- 255066 cell reads, 18830 section switches, only 4399 lower-layer loads:
  98.3% of reads already find a cached cell. Expensive access does not mean
  every request reaches Minecraft or even the survey provider.
- Repeating the same builder/view needs no cell loads, but still performs 60530
  reads and 1211 sweeps while rebuilding graph edges.

For tile `(113,198)`, donkey first pass: 1606 raw supports become 413 walkable;
39584 clearances, 4431 sweeps, 1555917 cell reads and 186012 section switches.
This illustrates the body-envelope multiplier; it does not identify the live
queries' missing profiles. Both probes complete without safety limits.

## What remains unknown

Within the two running unions, JFR records 0.109/0.271 ms of ThreadPark and
0/20.987 ms of JavaMonitorEnter. The latter is cache accounting at
`PedestrianRegionCache.advance:273`. There are 143 GC pauses across the whole
recording, total 1.846 ms, maximum 0.028 ms; no recorded allocation stalls or
DataLoss. These cannot explain the 1752/825 ms off-CPU residual. Most of that
residual has no recorded blocking event. OS scheduling/JIT competition is
consistent with the shared, post-restart busy host, but exact attribution needs
scheduler evidence; do not call the whole residual GC, locks or a pool-capacity
limit. Sub-threshold/unrecorded waits are not excluded.

The snapshots show cache eviction, but no recent-evicted rebuilds and no topology
evictions. They do not prove every region miss was unavoidable or every cache
key ideal; equally, they do not support blaming repeated full search invalidation.
Missing target/profile/phase receipts prevent exact per-target/probe timings and
an identical saved-input replay of these historical requests.

## Correction order suggested by the evidence

- Reduce cold region work: reject provably buried/non-walkable supports before
  expensive pose enumeration, reuse one result containing both knownness and
  contacts, and preserve partial shapes/unknown geometry/directional edges.
- Reduce per-cell overhead: avoid repeated ThreadLocal.set and use a small
  bounded neighborhood of already-resolved sections. Check with identical
  inputs; do not present cache cleanup attribution as a memory-leak diagnosis.
- Reduce needless coordinator round trips while preserving short fair CPU grants,
  cancellation, memory admission and early-geometry notifications. A quantum
  need not force re-acceptance by the owner every four portions if pure work can
  safely continue. Increasing a pool alone does not remove this protocol cost.
- For further exact phase timing, capture full bounded request inputs/profile
  and phase/work counters prospectively. This is instrumentation, not another
  navigation framework. No speedup magnitude is established by this diagnosis.

## Reproduction receipts

Under ignored `build/navigation-parallelism-20261201/native-final/`:
`parallelism.jfr`, `trace.ndjson`, `planning-{0..11}.json`, `pinned-analysis.py` and
`.json`, `pinned-samples.json`, `flight-analysis.py` and `.json`, and
`kernel-probe/{KernelProbe.java,results.log}`. The analysis pins route IDs, joins
samples by thread AND quantum interval, and distinguishes initial admission,
executor residence, interflight continuation and terminal publication. No new
recording, forced region, player or timing acceleration was used.

## Caller clarification: local export preparation versus macro travel

Do not describe the two measured searches as detailed construction of a caravan's
inter-settlement macro corridor. Their request contains start/targets/extent and
pedestrian geometry; no macro corridor is passed to this calculator. A subsequent
bounded genesis read finds **both starts exactly equal to pack home stations**:
8481 belongs spatially to settlement:10, 31131 to settlement:9. Receipt:
`native-final/consumer-locations.log`. This identifies the locations, not an absent
JFR operation edge.

A concrete reachable consumer is `FrontierV3OwnedExportStaging.Task`: stage2
calls `route(pack, input.packHome(), goalWindow)` to choose a loading store;
stage4 estimates porter travel between that dock and source containers. Its
`route` explicitly uses `forLocalTransferEstimate -> knowledge.estimateToAny`.
This local loading preparation is separate from the geographic macro corridor.
Group trade's ordinary `estimateLeg` chooses geographic estimation if any target
is farther than96 blocks; the first targets in both measured searches exceed96.
These facts strongly indicate local export staging, but the old JFR has no
ROUTE_WAIT dependency for either ID, so exact caller attribution remains an
inference, not a traced fact. A full target/profile/requester receipt is still
needed for an exact replay.

Geographic execution itself is also more nuanced than “COLD never refines”:
`FrontierV3OwnedBodyTravel.prepare` first handles local departure and then calls
`geography.nextLeg`. That method checks the **current** macro leg and one
lookahead through `PassagePreparation` using generator height/wetness forecasts;
known explicit passage areas can invoke `GeographicRouteRefinement`. These are
separate mechanisms from the measured compact regional estimates. None proves
that every future macro leg builds a detailed collision graph in advance.
