# Pale Mirror continuity

Implementation: /home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror

## Active labour-formulation investigation

User said Приступай: examine intrinsic labour phase cost and reduce repeated solves if supported, preserving eligibility/budgets/reservations/JVM and foreign WIP, no push. Main maps owning CpSatLabourEnvelope, tests raw-only maximal observed violation selection vs first violation; same constrain semantics/calendar/absence/cap, at most1cut per worker per round. Need compare whole CPU, quality, terms/model growth; max observed excess is not globally dominating. Read-only Sol adviser reviewed premise and cautions. No production edits yet. Raw /home/rd/proj/pale-mirror-work/labour-formulation-20261216/experiment.json, two sequential offline replays max120wall/60CPU/2GiBRSS each, same captured12model+companion. Native server remains stopped. New report docs/analysis/labour-formulation-20261216/README.md. Decision after A/B, not an automatic long run.

## Latest follow-up completed

User approved bounded CP-phase discriminator after P1. Report continuation: docs/analysis/simulation-performance-20261216/README.md#продолжение-выполненная-проверка-одной-cp-фазы. Raw /home/rd/proj/pale-mirror-work/simulation-phase-20261216 (28.2MB,82-file manifest). Same8149/runtime/world/DB, no game source/config/JVM changes. Pre-run scoped checkpoint00036d47e.

One live capture UTC17:19:34 launch,17:20:05 diagnostic READY,17:21:07 stop decision. Stopped EARLY after62s on GLOBAL_DIAGNOSTIC_BUDGET_EXHAUSTED: source captureProblem retains only first8globalqueries while enabled; models belonged to9/11/10/12/2/5/3/1, not8. Exact8DOMESTIC6813 (6slices,5.27s CPU,39.55s queued) and PORTFOLIO6814 had no captured model. Waiting longer would not reset quota; no repeat run. Targeted8 check remains unavailable, explicitly communicated; not silently substituted.

Narrower offline check used ONE captured12/task3391/query39ec189d-f8d7-46da-974b-725634236cb1 essential phase, selected for largest measured query Solve-wall among8captures (7.61s). Correlated same-thread EconomicPreparationPoint RUNNING/SLICE_END with Problem/Solve. Existing FrozenLabourReplay restore reused in raw PhaseRoundsReplay; old experimental variant/deterministic timing/repeats removed. Current policy1worker/seed1/probing0/wall0.2→0.8→2s, original labour separation; assert restored PB identical.5CpSatLabourEnvelope class bytes match installed jar. External bound120s wall/60s CPU/2GiB RSS plus80calls.

Replay finished exit0:14calls,11labour-refinement rounds,23.746s solve/23.808s phase,24.44s process wall/25.35s sampled process CPU,162MiB peak sampled RSS. Variables3534→4097, constraints6611→7214 including objective fixation, datedTerms90. VALID_FEASIBLE only for essential phase with no new labour violation, not full plan/admission. OPTIMAL then new cuts is expected relaxed-model optimum, not solver defect. First live UNKNOWN vs offline FEASIBLE shows wall-capped trajectory differs; no direct offline/live speedup ratio or exact invocation reproduction claim.

Decision: substantial intrinsic labour-separation cost is directly evidenced without Minecraft, but no correctness defect or unbounded growth established. No production patch warranted. Long nutrition run still premature. Next engineering priority is labour constraint formulation/phase-sequence cost on retained model; exact8/retention needs addressed model capture with filter/reserved budget, not another first8global run. No further experiment active or automatically planned. Host isolation remains separate infra recommendation, not sufficient cure.

Final UTC17:24:23: service inactive/dead Resultsuccess/exit0; JVM399763/wrapper399726 absent,25565/25575closed. Clean save tick118334, native owner receipt/clean marker retained. Linux collectors399794/399963 stopped; replay419369 finished; sessions15451/71376/91555/68438 collected, all exit0. No task-owned processes left. DB/foreign services untouched. Free~79GiB>64GiB reserve. Source clean; pack tracked clean with preexisting.f0v-baseline/. Governance foreign WIP preserved. Only report/ledger delivery, no push.

## Current result

2026-12-16 P1 attribution completed. Report: docs/analysis/simulation-performance-20261216/README.md. No code/config/JVM changes, new build/deploy or push. Verified existing clean/detached source8149ac3a6d816883dbf3ff7bebcdf16a07adb658 and installed SHA25672f18fa7c95f68b3b133887707e2de97b80d90c40cb457d450582d966cba99c4.

Historicalbc7 slowdown involved both host CPU contention and direct JVM allocation stalls. Found sysstat: idle4–18%, CPU PSI15–37%, guest8–30%, runq20–48 on16logical CPUs. Old GC tail: full6128M, Server thread stall max2.075s. Relative contributions and retaining owner remain unknown; leak is not established. Deduplicating cached performance by JVM uptime gives reliable late4–6TPS with heap around6GiB.

Current8149:60s stopped baseline, then720s READY UTC16:52:34–17:04:35 on the same world/DB, ordinary background. No HOT/player/acceleration; heap2/6GiB and cgroup12high/16max unchanged. Median19.997TPS, min14.93; no3–7TPS collapse. Mean JVM7.45cores, last5min6.13. Foreign QEMU1.21cores and aggregate stream-miner-co1.59 in last5min. Last6min host idle around32%, while two forecast threads each consumed99% of one core. No CPU quota/throttling or memory events; MemAvailable min4.85GiB, disk not saturated. Kernel sched_schedstats=0 makes pidstat %wait unavailable. Old-generation live set grew again to4.0–4.3GiB; stable plateau not established. Server allocation stalls max267ms, total12.84s over boot.12minutes do not establish long stability.

Internal economic service limitation is separate: PORTFOLIO tasks7/8/10 around650s old,620–632s queued,24–27s CPU, not ready; slices progress. DOMESTIC8 has68slices/78s CPU/566s queued. Other paths accepted continuations: sequences7:472→510,10:319→356,11:460→555. Economy is not wholly frozen. Source confirms queuedNanos measures between slices, not dependency/result-adoption wait. Two fixed FORECAST workers, settlement serialization, Finished→pump; native CP-SAT phases take0.2–2s before yield. JFR60s:182solves,91FEASIBLE/84OPTIMAL/7UNKNOWN, total107.94s wall across two threads, max2.048s. This explains queueing despite spare host cores. No lost wake or concrete correctness defect established; do not enlarge pool/budgets as a workaround.

## Earlier decision / evidence limits

P1 originally proposed bounded capture/replay of8; approved follow-up above found diagnostic quota blocker and narrower intrinsic-cost evidence. Do not reopen a long run or call one phase a whole continuation/retainer replay. Read-only Sol adviser reviewed both attribution and follow-up claim boundaries. Main checked actual source, exact task/model linkage and process lifecycle.

## Evidence / runtime / delivery

Raw: /home/rd/proj/pale-mirror-work/simulation-performance-20261216 (~170–180MB): historical sysstat/GC copies, baseline/run Linux stats, performance/economy JSONL, JFR/tables, production-solves JSON, thread dump, final GC/clean-stop receipts. analyze.py generates analysis.json; SHA256 manifest retained. Original prior economy/Mossbrook evidence preserved. Exclude own JFR analysis interference conservatively UTC16:54:11–16:55:10 from causal comparisons; last6min unaffected.

Runtime /home/rd/far-frontier-server, world economy-observation-current-seed140-20261216, incarnation0203ae44-2db0-4025-bb6e-ed3ca6dfe92a, DBpm_economy_observation_20261216. At prior17:08UTC service far-frontier-v3-live.service inactive/dead, Result=success/exit0; JVM244243 and wrapper244218 absent, ports25565/25575 closed. Prior clean checkpoint tick117215 retained in P1 raw; latest state is tick118334 above. All task-owned finite collectors, JFR, analysis and capture completed; sessions collected. No experiment remains running. Existing DB container and foreign services left alone. Free around79GiB exceeds64GiB reserve.

P0 retained in docs/analysis/mossbrook-recovery-20261216/README.md (governance27998fcb4): next6bread/18wheat effect102277 confirmed; exact historical mining revocation predicate unknown, capture implemented. P1 did not reopen this task.

Implementation clean. Pack tracked clean with preexisting untracked.f0v-baseline/. Governance preexisting docs/engineering-agent-protocol.md, docs/analysis/material-flow-continuation-cut-20261214.md and frozen untracked audits preserved. P1 pre-run checkpoint9979acc29; final delivery is a scoped docs commit containing this ledger and report. No push.

Last substantive update17:24UTC: bounded follow-up finished, server/collectors/replay stopped, intrinsic phase cost measured with exact8 capture limitation. Report and ledger updated; scoped docs commit next, no further live run needed.
