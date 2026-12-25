# Production batches and dated resource balances

Implements the mathematical part of the accepted fundamental repair, following
[regression audit R1–R6](cp-sat-regression-audit-20261203.md).
The independent forecast/admission repair R7/E1 is described in
[economic proposal admission](economic-proposal-admission-20261203.md). Its
implementation and verification are a separate
part of the same assignment. This document is not a sustainable-economy claim.

## Representation

Goals retain quantity, deadline, permitted new processes and existing-stock
attribution. They do not freeze speculative fuel, material flows or worker
assignments. Each process has optional variable-size batch events with their
own input date, output date, processing time and labour. Positive batches form
a chronological prefix. Material causality uses event ranks; a later batch of
the same process may use a previous batch's product without a causal cycle.

An event receives at least its own full processing duration and at least the
increment in the process's cumulative calendar. This prevents a late input
joining an already consumed operation and prevents splitting batches to reset a
long operation interval into multiple cheap first-output delays. Ordinary labour
counts each event's operations. Owner-declared cumulative labour and finite
opening/tool costs are charged once through the common recipe prefix.

Material output remains part of one source conservation budget. A surplus retains
its origin event, remaining amount and release bound when a successor goal changes
the allowed new process. It is not injected as another stock. Accepted goals also
retain minimum event layout when their output was entirely consumed, so a later
query does not accidentally collapse required early/late waves.

Heat follows one timeline per station: initial burn remaining, incoming fuel,
work consumption and the next remainder. A remainder has at most one successor,
expires over an idle gap and cannot join a causal loop. Its upper bound is
station-wide, allowing transfer between recipes with different fuel catalogues.
The single external fuel kind constraint excludes fuel already in the local port.

`plannedProcesses()` remains aggregated with unique process keys. Existing
manufacturing/valuation consumers do not get duplicate recipe entries. These
planning events are disposable calculations, not additional resource owners or
Minecraft persistence records.

## Bounded optimization and progress

Start with a compact event model, retaining any layout needed by accepted goals.
For each priority obtain an optimistic material bound without dates, machine
calendars, causal ranks or the physical fuel-kind restriction. This result never
becomes executable. A physical witness matching its bound proves the compact
model sufficient for that priority. Otherwise increase event capacity between
native search phases. A compact model's INFEASIBLE result is not a proof that
previously accepted goals became impossible.

The retained computation permits at most512 batch events and32768 material flows.
Hitting those technical state bounds retains a useful witness with incomplete
coverage; absence of any witness remains `ProductionPlanningIncomplete`. Failure
to build an optional material bound uses the requested quantity as a conservative
upper bound and does not erase already backed production. Each continuation visit
still performs at most one native search. Full expansion or a matched optimistic
bound is required for `coverageOptimal`; optimality of a truncated model alone
does not prove complete physical capacity.

## Verification

The exact before-CP baseline and six retained counterexamples are in ignored
`build/cp-sat/regression-audit-20261203`. All six now match the former results.
`ProductionBatchSchedulingTest` adds dated-input, heat expiry, local/external fuel,
surplus conservation through both allocation APIs, repeated/stock-seeded batches,
shared-machine interruption, DAG fan-out and separate worker-operation cases.
Existing checks retain joint fuel replanning, shared labour/finite tools, declared
release curves, source timing and failure rollback. Replay checks let a technical
yield propagate and verify completed UNKNOWN knowledge is not recomputed.

Evidence lives in `build/cp-sat/batch-events/`. A retained 74-recipe fixture with
shared workers/tools supplied requested20/64/64 bread, reporting exact coverage;
the initial exploratory timings were477ms cold and94/91ms warm. These are pure
calculation timings, not live-world throughput, HOT latency or a controlled
performance comparison. Game-server adoption must be checked separately.

## Native adoption and an existing memory failure

92e0348e3 was installed and verified in the geographic world; process
7be6201c-066c-4a80-83e8-31747a184532 recovered330 residents without failed owners.
The predecessor had already exhausted its8G Java heap before installation. Its
last clean world/PostgreSQL point was restored, so cross-restart flow totals
cannot be compared as one uninterrupted simulation. No food/resources were
injected. A process-bound Southgate activity capture completed without data loss,
producer errors or duplicate/conflicting effects:19 transfers,4 fuel effects and
1 recipe effect. This confirms activity, not sustained food or solved admission.
R7/E1 remain observable on the new process.

The retained predecessor heap was analysed locally with EclipseMAT1.17. Its
8.225GB live objects include substantial geometry retention. A source-proven
amplification was found in retained-departure refinement: copying the complete
surface overlay for one column, then rebuilding all regional columns. Refinement
now applies sparse changes through RegionalSurfaceMap, sharing other regions.
On65,536 columns and16 departures, the same-output pure comparison allocated
353,700,368bytes before and1,774,688bytes after. This is not proof all heap
retention is resolved or a steady-state latency benchmark.

Geometry scopes:15 tests pass, including immutable original, sparse replacement,
removal, no-op and untouched regional sharing. The wider legacy route-knowledge
suite has14 fixture failures; missing actor declarations and incompatible authored
contacts are among them. Two representative failures were reproduced with the
exact pre-change KnownPedestrianRouteKnowledge class placed first on the test
classpath (previous-navigation-check.log). The other12 were not independently
reproduced; the suite is not reported green. Packaging checks pass separately.
