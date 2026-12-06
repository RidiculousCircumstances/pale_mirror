# R22 bounded HOT-path correction

Accepted 2026-10-05. Main alone implements all four corrections; no subagents.
Evidence: the 136-second R22 JFR in implementation build/profiles/
r22-lag-20261005-0717.jfr and the Continuity Ledger diagnosis.

1. Separate stable object geometry from changing board content. Retain unchanged
   geometry across stock, work and nutrition transitions. Update changed local
   board content through a bounded physical cursor, preserving first visibility.
2. Batch a bounded set of growth projections: persist all exact per-cell
   predecessors/intents before any block change, then persist individual results.
   Partial application recovers by inspecting each original witness, never by
   treating the batch as one applied effect. Harvest/cargo protocols stay separate.
3. Reuse derived service-point demand/geometry indexes and park held harvest
   continuations on explicit actor/site/depot wake dependencies. Changed immutable
   inputs invalidate derived answers; release, interruption, geometry and resource
   events wake affected waits. A bounded audit remains the safety net.
4. Replace one-file-per-transaction WAL by versioned bounded append-only segments.
   Group BATCHABLE flushes inside a server turn, force the entire preceding prefix
   before every DURABLE_BEFORE_EFFECT boundary and flush remaining records at turn
   exit. Snapshot/recovery validate order/checksums; compaction removes only covered
   segments. Reject old storage format explicitly; disposable worlds may be reset.

Keep one canonical writer, registered family ownership and all physical witnesses.
No database, parallel simulation writer, fsync disabling, hidden TTL completion or
client FPS change belongs to this cut. Verify changed caller paths with focused
cache/invalidation, wake and partial-write/restart coverage. No full matrix merely
for confidence. Runtime speedup is unclaimed until comparable evidence exists.

## Implemented boundary — 2026-10-05

All four source paths are connected in the ledger-named checkout. Stable geometry
is reused and only eight selected local boards are formatted/projected per turn;
the existing separate added-hive overlay and first-visibility fences remain.
Growth prepares at most eight cells before effects and publishes their independent
results. Demand queries reuse one immutable-state/point result; immutable depot
ports are bounded, and registered family planners declare park/wake dependencies.
The store uses bounded format-2 WAL segments, checksummed frame headers/payloads,
critical-prefix force, turn-exit flush and explicit handle closure.

Focused cache/board/wake/scheduler/runtime/store checks and guardrails pass.
Field-turns native component slice: 14/14, including saved pending claims after
one of two physical cell effects; ordinary shutdown completed. This is component
evidence, not a full-pack acceptance or measured live speedup. Final WAL coverage
includes corrupt-header rejection, torn-final-frame resume, rollover and current
snapshot/compaction recovery. Logs: implementation pale-mirror/build/
r22-perf-final-focused.log, r22-perf-field-boundary.log and r22-perf-wal-final.log.
Live R22 remains on fad218a0 with its old store; deployment needs a fresh world.
