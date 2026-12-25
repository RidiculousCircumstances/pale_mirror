# Settlement navigation improvement plan

Status: kernel, bounded worker continuation and compact shared topology are deployed.
Native ordinary-time HOT observation confirmed four meal pickup/clearance/consumption
lifecycles with no COLD substitution; it also exposed a separate retained partial-support
departure defect addressed in [execution](navigation-execution.md). Existing reverse
fields show actual reuse; an extra settlement-wide field layer remains conditional
on compatible repeated demand, not a required new mechanism. Identical-input CELLS
replay was17% slower cold and16% faster warm, so no universal search speedup is claimed.
Baseline Java source is `5e78f0cf0`; the measured causes and attribution limits are in
[the diagnosis](navigation-expensive-search-analysis.md). Regional autonomous-food and
paid-trade acceptance remains the active larger task.

## Outcome and boundaries

Eligible local work should obtain a useful route/estimate without repeatedly
paying expensive geometry checks and thousands of admission round trips. A
ready first movement segment should wake its actual consumer promptly. Optimize
shared domain-neutral navigation; do not special-case export, food or one town.

Keep distinct:

- Settlement-local loading, warehouse transfers, meals and work approaches:
  pedestrian geometry/route preparation, including body size and building floors.
- Inter-settlement geographic corridors: the existing forecast graph. This plan
  does not replace it with detailed regional searches or redesign COLD travel.
- Native HOT movement and local traffic: Minecraft collision/application and
  existing avoidance/coordination. A direction field is not traffic arbitration.

There is no migration to Go, new dispatcher/pool, replacement navigation
framework or full-world preprocessing in this plan. A change to those decisions
would require a measured missing capability, not the existence of a slow search.

## 1. Reduce the measured cold geometry kernel

Map already established: `KnownPedestrianRouteKnowledge -> request -> shared
planner -> HierarchicalPedestrianSearch -> region/topology cache -> detailed
region builder -> column scan -> profiled body checks -> section cell provider`.
A concrete consumer is export staging's local loading-dock/source selection.
Its attribution to historical IDs8481/31131 remains inferred, not traced.

Implement one connected kernel increment:

- Reject provably buried/blocked supports before enumerating expensive body poses.
  Preserve unknown knowledge and partial/protruding shapes; height alone is not
  proof of blockage. Keep multilevel floors, steps and directed drops.
- Reuse a derived result containing the needed knownness/contact facts, avoiding
  two independent standing-volume calculations for one unchanged support/profile.
  This must preserve the distinction between known blocked and unknown.
- Remove repeated `ThreadLocal.set` from the cell-hit hot path; use a fixed
  per-worker holder with a small bounded recent-section neighborhood if the
  identical-input check supports it. Do not infer a stale-key leak from JFR.
- Retain geometry facts by their actual immutable scope/profile/revision and
  relevant collision halo. Scope is not simply a settlement ID; private access
  restrictions and changed facts must remain distinguishable.

Add missing diagnostic context alongside this increment: actual requester and
operation purpose, complete bounded targets/body profile, search generation,
phase work/CPU and continuation queue intervals. Capture a faithful immutable
input receipt through existing tooling where feasible; do not relabel genesis
as the old live view or create unbounded per-cell logs. No separate instrumentation
project or mandatory extra game run precedes source-grounded corrections.

Acceptance: identical input semantics, fewer expensive body/cell operations and
lower cold-build CPU; no new missing/blocked/partial-shape mistakes. Existing
kernel probe is a mechanism check; exact live requests need new full receipts.
Report instrumented counts separately from warmed timing measurements.

## 2. Reduce continuation latency without monopolizing admission slots

Re-measure after the kernel change: fewer CPU portions may already remove many
owner visits. Where continuation cost remains material, separate a short worker
CPU grant from a mandatory owner poll/adopt/re-admit cycle. Continue the same
saved pure search through worker requeue while its captured input and memory
permission remain valid. Avoid a full owner round trip every four quanta merely
because a counter expired.

The current four-quanta limit also releases admission capacity: replacing it
with unlimited worker continuation is wrong. Keep a bounded admission checkpoint
so new/deferred requests, other owners and urgent work can obtain active slots.
At checkpoints reconcile changed input, memory promotion and reuse opportunities,
and expose early survey/progress. Completion, failure and actual knowledge waits
have explicit addressed publication/wake paths. Cancellation/close and terminal
validation prevent an old flight from reviving a retired request.

Acceptance: less cumulative continuation wait at the same worker count, with
bounded progress for a new short request while expensive searches fill all active
slots; no busy polling, lost wake, slot leak or starvation. Record CPU service,
slot residence and waiting separately. FIFO fairness among admitted workers alone
is insufficient evidence of fairness for deferred demands.

## 3. Expand shared goal fields only where repeated demand pays for them

Use the updated receipts to count distinct origins sharing compatible destinations,
body/access scope, portal goals and revisions; quantify current field hits,
construction cost and useful lifetime. There is already a region/topology/boundary
cache and reverse `PedestrianGoalFields`/`IncrementalGoalField`; this is not a
blank-sheet flow-field project.

If recurrent compatible demand is material, extend these mechanisms across
regions for a real connected consumer, then the other consumers through that
same API:

- Reuse exact known inter-region connectivity and body-profiled local topology.
  A query should discover a region, not privately own its reconstructible facts.
  Build missing used regions cooperatively; do not scan all towns at startup.
- Share reverse distances/directions to recurring entrances, warehouse approaches
  and region exits. Local exit seeds must include onward cost, otherwise the
  nearest exit can lead to a longer total path. Preserve directed/multilevel edges.
- Goals such as a particular chair, machine or currently usable container keep
  their actual reservation/capacity rules. Use common approach fields before final
  selection where valid; do not generate every possible volatile goal subset.
- A shared field must have compatible access scope. A field with broader access
  may only be a hint: rejecting its selected path is not a NO_PATH proof for the
  requester; another permitted path may exist.
- Changed region facts invalidate the affected topology, boundaries and dependent
  field labels; unchanged facts remain reusable. Moving people alone should not
  rebuild static geometry, but native occupancy checks remain authoritative.

A new field does not remove the first detailed geometry build. If compatible
repetition is low after steps1–2, retain ordinary searches for these demands
instead of imposing settlement-wide fields as an obligatory extra deliverable.

Acceptance: actual compatible consumers share work, common destinations cost
less across origins, fields invalidate correctly, and unique queries do not pay
for an unused full field. Compare against the improved kernel/continuation
baseline, not just the older slow implementation.

## 4. Verification and deployment sequence

Reuse existing tests/probes and add permanent coverage only for a distinct changed
failure: unknown versus blocked supports, partial shapes/multilevel/directed
movement; concurrent completion/cancellation and deferred fairness; shared-field
access or changed-boundary recovery where that behavior changes.

Measure identical inputs with distinct cold-cache and warm-cache cases, fixed
worker count and comparable JVM warm-up. Record CPU, geometry/body/cell work,
region builds/reuse, flights, worker and owner waiting, first usable segment and
request-to-consumer latency, including p50/p95/p99 across actual requests. Do not
compare a cold/JIT-active JVM against an unrelated warm workload as a speedup.
Existing unexplained running-minus-CPU time remains separate; take bounded OS
scheduler evidence only if it still materially limits the conclusion.

After a coherent production increment, deploy through pack scripts into the
preserved ordinary geographic world. Validate actual loading/transfer plus a
recurring meal/work approach and native HOT application/traffic at ordinary time.
Use no acceleration for latency claims. A missing setup redirects the check;
do not wait for an unrelated harvest. No new world or day-long food balance run
is needed to establish a navigation improvement. This does not close the paused
regional self-sufficiency/trade goal.

Report the changed mechanism, before/after evidence, correct physical outcome,
installed identity and remaining bottleneck. No numerical speedup or delivery
time is promised before the first same-input comparison. The nearest milestone
is the connected kernel increment; its result determines the remaining scheduling
and goal-field scope rather than a speculative full rewrite.
