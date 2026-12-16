# Pale Mirror continuity

Implementation: /home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror

## Active task

2026-12-16 P1: attribute prior simulation slowdown to host resource competition vs Minecraft/both; check8149 on existing world and recommend whether nutrition/harvest cycles can proceed. No foreign process/service stop/reconfiguration; no balance/resources/worker/JVM/heap/limit/timeout increases, no multiday run or push. Fix/deliver only demonstrated active code defect. Canonical report in progress docs/analysis/simulation-performance-20261216/README.md.

P0 result retained docs/analysis/mossbrook-recovery-20261216/README.md (governance27998fcb4): source8149ac3a6d816883dbf3ff7bebcdf16a07adb658 clean/detached, installed SHA25672f18fa7c95f68b3b133887707e2de97b80d90c40cb457d450582d966cba99c4. New plan92739 and next6bread18wheat effect102277 confirmed. Exact historical mining925f revocation predicate unknown, capture now implemented. No resumption of that diagnosis.

## Current evidence and next action

Historical sysstat FOUND /var/log/sysstat/sa16, snapshot raw/sa16.snapshot and host-history.json. UTC12:50–13:50 hostCPU idle4–18%, runq20–48/logical16, CPU PSI some interval15–37%, guest8–30%. This establishes competition but not sole cause. Preserved gc-r309.log.2 oldbc7 tail18:52local: Major Collection(Allocation Stall)6128M→6128M, server/action/forecast/owner allocation stalls. Latest8149 GC log from P0 final5min also has Allocation Rate major GC, old live3718M and individual server allocation stalls up to~79ms. Internal pressure is now evidenced, not yet a leak/root allocation owner.

Raw /home/rd/proj/pale-mirror-work/simulation-performance-20261216. Read authority/protocol retained and relevant reports, server ops skill applied. No source changes. New report/ledger checkpoint before bounded run. Baseline stopped-server existing Linux tools sessions7827(pidstat ALL),13695(mpstat cores),82045(vmstat), each60s, likely complete; collect outputs before start. Kernel sched_schedstats=0 means pidstat %wait cannot prove absence of per-task scheduling delay. Parent cpu.max max100000; actual leaf limits to capture after start. Host16logical/8physical Ryzen8945HS, RAM59GiB, available15GiB before start; disk80GiB free, leave64. New raw budget<1GiB.

Next experiment contract raw/experiment.json: unchanged8149 jar/current world economy-observation-current-seed140-20261216 incarnation0203ae44-2db0-4025-bb6e-ed3ca6dfe92a DBpm_economy_observation_20261216; noHOT/player/acceleration. Start same service with existing native checkpoint hooks and heap2G6G/cgroup12high16max. At most720s READY observation, early stop sustainedTPS<8for60s after120s plus final60s discriminator, MemAvailable<2GiB, or runtime failure. Synchronous host core/process/thread CPU, PSI/cgroup accounting/limits, GC, perftick+4town preparation age/service/result/admission. Conditional internal JFR60s only after current evidence points inside. Always stop exact native server and all finite collectors, retain clean receipts. Do not leave a long economy experiment active.

## Runtime/repositories

At task entry server STOPPED, no runtime JVM/listeners, clean-stop marker present from P0. Before start checksum/settings/properties confirmed; original sysstat/GC evidence copied before rotation. Original raw economy diagnostics and Mossbrook evidence unchanged. Existing shared-host processes/services untouched. Implementation clean; pack tracked clean with preexisting untracked.f0v-baseline. Governance preexisting protocol/material-flow WIP and frozen untracked audits/review tasks preserved. No push.

Last substantive update16:50UTC: both host contention and direct GC allocation stalls found in historical evidence; bounded contemporaneous check planned. Nearest milestone:12min observation+short analysis, contingent on earlier discriminator. No long-run stability claim possible from this bounded sample.
