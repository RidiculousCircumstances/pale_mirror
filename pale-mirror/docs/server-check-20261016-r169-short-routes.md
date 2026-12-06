# R169 short-route investigation — 2026-10-16

Scope: read-only diagnosis requested by the user. No production code changes,
deployment, restart, advancement or client launch. Source/deployed commit:
`5fdbac7a1485e286849482a157b6c43f6d5a22c8`.
Implementation: `/home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror`.

## Confirmed findings

1. Live performance inspection retained two SEARCHING queries from support
   `(403,60,1)` to `(399,59,-1)` and `(398,59,-1)` near Ironmeadow quarry,
   not Mossbrook. Their accumulated work reached 426.5/421.0 million units.
   Work units are not CPU time or unique visited nodes.
2. An isolated probe against the deployed JAR and copied canonical snapshot at
   tick 95200 reproduces pathological exploration for both endpoint pairs.
   On fixed geometry both searches terminate at slice 1283 with
   `SAFETY_LIMIT / REGIONAL_SEARCH_SAFETY_LIMIT`: 4093 regions and
   15,115,447 / 15,115,468 work units. Isolated wall time was about 5 seconds
   each; this is not a live tick-duration measurement. The probe uses canonical
   geometry and these endpoints, not a captured complete live request envelope.
3. Reverse local search exhausts a five-support component but reports unknown
   clearance. The retained geometry explicitly lacks a collision fact for
   `(401,61,0)`, which falls in the clearance halo of neighbouring supports.
   Unknown is not evidence of air or an impassable block. The current physical
   block and the producer responsible for this missing observation were not
   established by this saved-state diagnosis.
4. `PedestrianLocalSearch` cannot prove disconnection when unknown neighbours
   exist. `PedestrianRegionBuild` retains region-wide uncertainty;
   `HierarchicalPedestrianSearch.probeDestination` treats an unknown destination
   region as potentially accessible. Search then floods the reachable world
   instead of retaining an addressed, bounded geometry-knowledge wait.
5. Regional dependencies grow with surveyed territory. In asynchronous
   `PedestrianSearchTask.poll`, an incompatible geometry rebase creates a fresh
   search while preserving accumulated work. A second read-only experiment
   replayed 1124 real copied WAL events over snapshot tick 98800. Geometry scope
   remained the same, but rebase failed for dependencies at tiles `(25,0)`,
   `(24,-1)`, `(25,-1)`. This proves real updates can trigger the reset path;
   it does not count the resets of the two live queries or attribute every
   accumulated work unit to them.

## Additional source-level lifecycle gap

`PedestrianPlanningWakeIndex.remove` removes the last dependent without releasing
the planner query. Same-call `discardUnobserved` cleanup does not constitute
ongoing consumer ownership. A detached query can therefore outlive its waiter;
whether these two live queries are detached is UNCONFIRMED.

## Recommended correction, not yet implemented

- Retain exact unknown-geometry dependencies and distinguish knowledge waiting
  from active exploration and proved NO_PATH. Preserve legitimate detours;
  do not turn a distance cap or missing geometry into false unreachability.
- Resolve the owning geometry observation boundary; never invent air or force
  load chunks merely to satisfy a diagnostic/query.
- Bound and reuse search work across relevant geometry changes rather than
  repeatedly flooding the world. Expose resets, stage and missing facts.
- Tie query lifetime to all real consumers; release when the last one leaves.

## Local evidence

Ignored files under the implementation `build/`:
`R169ShortRouteRead.java`, `r169-navigation-snapshot.bin`,
`r169-short-route-terminal.log`, `r169-short-route-unknown.log`,
`r169-short-route-cells.log`, `R169NavigationReplay.java`,
`r169-navigation-replay-input/`, `r169-navigation-replay.log`.
Probes only read copied state. No new regression-suite or client campaign.
