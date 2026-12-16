# Pale Mirror continuity

Implementation: /home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror

## Active follow-up

User approved the bounded phase discriminator after P1. Raw /home/rd/proj/pale-mirror-work/simulation-phase-20261216. Contract experiment.json: same8149/currentworld, max300s READY, early stop on sufficient correlated settlement8 CP-phase capture or blocker, memory floor2GiB; native stop finally. Offline replay max120s wall/60s CPU/2GiB RSS. Existing FrozenLabourReplay restore reused, experimental deterministic timing/variant runs removed from task-local PhaseReplay; current CpSatLabourEnvelope class bytes match installed jar. No game source edits. Server currently stopped; prepare bounded collector before start. Preserve prior P1 evidence; no multiday run or push.

## Current result

2026-12-16 P1 attribution completed. Report: docs/analysis/simulation-performance-20261216/README.md. No code/config/JVM changes, new build/deploy or push. Verified existing clean/detached source8149ac3a6d816883dbf3ff7bebcdf16a07adb658 and installed SHA25672f18fa7c95f68b3b133887707e2de97b80d90c40cb457d450582d966cba99c4.

Historicalbc7 slowdown involved both host CPU contention and direct JVM allocation stalls. Found sysstat: idle4–18%, CPU PSI15–37%, guest8–30%, runq20–48 on16logical CPUs. Old GC tail: full6128M, Server thread stall max2.075s. Relative contributions and retaining owner remain unknown; leak is not established. Deduplicating cached performance by JVM uptime gives reliable late4–6TPS with heap around6GiB.

Current8149:60s stopped baseline, then720s READY UTC16:52:34–17:04:35 on the same world/DB, ordinary background. No HOT/player/acceleration; heap2/6GiB and cgroup12high/16max unchanged. Median19.997TPS, min14.93; no3–7TPS collapse. Mean JVM7.45cores, last5min6.13. Foreign QEMU1.21cores and aggregate stream-miner-co1.59 in last5min. Last6min host idle around32%, while two forecast threads each consumed99% of one core. No CPU quota/throttling or memory events; MemAvailable min4.85GiB, disk not saturated. Kernel sched_schedstats=0 makes pidstat %wait unavailable. Old-generation live set grew again to4.0–4.3GiB; stable plateau not established. Server allocation stalls max267ms, total12.84s over boot.12minutes do not establish long stability.

Internal economic service limitation is separate: PORTFOLIO tasks7/8/10 around650s old,620–632s queued,24–27s CPU, not ready; slices progress. DOMESTIC8 has68slices/78s CPU/566s queued. Other paths accepted continuations: sequences7:472→510,10:319→356,11:460→555. Economy is not wholly frozen. Source confirms queuedNanos measures between slices, not dependency/result-adoption wait. Two fixed FORECAST workers, settlement serialization, Finished→pump; native CP-SAT phases take0.2–2s before yield. JFR60s:182solves,91FEASIBLE/84OPTIMAL/7UNKNOWN, total107.94s wall across two threads, max2.048s. This explains queueing despite spare host cores. No lost wake or concrete correctness defect established; do not enlarge pool/budgets as a workaround.

## Decision / next useful check

Do not begin long nutrition/harvest study yet. First capture one correlated heavy CP phase from a comparable DOMESTIC8 query and use existing frozen model/labour replay. Bound live capture to5min, replay to120s wall/60s CPU/2GiB RSS. This tests intrinsic phase cost separately from queue time; it cannot establish total invocation cost or retained Java state. Full continuation sequence is a separate missing observation, not an existing replay capability. Existing JFR contains Solve events, not the full past query; a future capture is not exact reproduction. Stop the next capture on sufficient comparable inputs/result or first decisive blocker. No additional run is active or automatically planned. A host CPU resource window is a separate infrastructure recommendation, useful but not shown sufficient.

Read-only Sol adviser reviewed causality. Main checked source queue semantics and actual native stacks. Specific algorithm/state-owner fix is not yet justified. See report for remaining alternatives and the single proposed discriminator.

## Evidence / runtime / delivery

Raw: /home/rd/proj/pale-mirror-work/simulation-performance-20261216 (~170–180MB): historical sysstat/GC copies, baseline/run Linux stats, performance/economy JSONL, JFR/tables, production-solves JSON, thread dump, final GC/clean-stop receipts. analyze.py generates analysis.json; SHA256 manifest retained. Original prior economy/Mossbrook evidence preserved. Exclude own JFR analysis interference conservatively UTC16:54:11–16:55:10 from causal comparisons; last6min unaffected.

Runtime /home/rd/far-frontier-server, world economy-observation-current-seed140-20261216, incarnation0203ae44-2db0-4025-bb6e-ed3ca6dfe92a, DBpm_economy_observation_20261216. At17:08UTC service far-frontier-v3-live.service inactive/dead, Result=success/exit0; JVM244243 and wrapper244218 absent, ports25565/25575 closed. Clean checkpoint tick117215 and clean marker/owner receipt preserved. All task-owned finite collectors, JFR, analysis and capture completed; sessions collected. No experiment remains running. Existing DB container and foreign services left alone. Free around79GiB exceeds64GiB reserve.

P0 retained in docs/analysis/mossbrook-recovery-20261216/README.md (governance27998fcb4): next6bread/18wheat effect102277 confirmed; exact historical mining revocation predicate unknown, capture implemented. P1 did not reopen this task.

Implementation clean. Pack tracked clean with preexisting untracked.f0v-baseline/. Governance preexisting docs/engineering-agent-protocol.md, docs/analysis/material-flow-continuation-cut-20261214.md and frozen untracked audits preserved. P1 pre-run checkpoint9979acc29; final delivery is a scoped docs commit containing this ledger and report. No push.

Last substantive update17:14UTC: runtime and collectors stopped, source explains forecast queue, final report prepared. Report reviewed, raw hashes verified, scoped delivery prepared. No further live run needed for this task.
