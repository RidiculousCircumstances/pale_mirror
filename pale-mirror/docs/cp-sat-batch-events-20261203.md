# Production batches and dated resource balances

Implements the mathematical part of the accepted fundamental repair, following
[regression audit R1–R6](cp-sat-regression-audit-20261203.md).
The independent forecast/admission repair R7/E1 remains a separate unfinished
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
