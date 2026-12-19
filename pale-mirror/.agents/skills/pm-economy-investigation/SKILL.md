---
name: pm-economy-investigation
description: Investigate resident labour, idle time, productivity or planning lag using bounded Labour Observatory captures and reproducible offline reports. Use when static source and retained evidence do not already answer the economic execution question.
---

# Economy investigation

Read the current assignment and canonical `CONTINUITY.md` for the implementation,
actual runtime state and permission to observe. Existing evidence comes first.
A source-resolvable admission rule or a recorded decisive blockage does not need
another game run. This skill does not authorize restarting an OOM-stopped server,
changing resources/assignments/economy, HOT-loading, or an automatic follow-up study.

Use the supported implementation CLI `tools/labour-observatory/labour.py`, not a
new population/DB collector. Read its `README.md` for schema, exact commands and
cost limits; read only the relevant original evidence when the paths are known.
For graph structure use `economy status/graph` only when it answers a concrete
missing dependency; a detailed graph export is unnecessary for a labour balance.

## Choose evidence and stop condition

State the uncertainty, discriminating event and finite stop boundary. Confirm
world/process/version, current roster, relevant schedule and prerequisite owner
readiness from existing evidence. Select a settlement or `all`; do not extrapolate
one resident or two towns to the whole region. Check free disk/host memory before
capture. A short current-state question may need no capture at all.

Only on a separately authorized compatible running server:

```bash
python3 tools/labour-observatory/labour.py capture start --runtime /absolute/runtime \
  --settlement settlement:1 --seconds 300 --mib 16 --events 40000 --subjects 128 \
  --out /absolute/new-capture
python3 tools/labour-observatory/labour.py capture status /absolute/new-capture
python3 tools/labour-observatory/labour.py capture stop /absolute/new-capture
```

The native controller owns expiry; no CLI daemon remains. Status collects a sealed
export. Do not retry an ambiguous mutation or stop a foreign capture. Limits stop
on the next server tick; JVM stalls can delay completion. Do not extend a window
automatically or raise limits to hide loss. `SAVED_INCOMPLETE` retains raw proof.
Use `pm-test-server-ops` only for runtime operations actually authorized by the task.

## Analyze offline

```bash
python3 tools/labour-observatory/labour.py report /absolute/capture/archive --out /absolute/new-report
python3 tools/labour-observatory/labour.py resident /absolute/capture/archive resident:1-1
python3 tools/labour-observatory/labour.py compare /absolute/capture/archive settlement:1 settlement:9
python3 tools/labour-observatory/labour.py blockers /absolute/capture/archive
python3 tools/labour-observatory/labour.py productivity /absolute/capture/archive
python3 tools/labour-observatory/labour.py planning /absolute/capture/archive
```

Use `--json` for machine output; `report --out` exports JSON/CSV/prose. Retained
native JSONL or snapshot/tail input can be imported without Minecraft; the README
has both commands. Keep original sources, checksum and identity; never combine
rollback branches merely because game ticks match.

## Interpret honestly

- Authority+handoff+no assignment+unknown must close the person-tick denominator.
  Schedule, availability and domain×phase are separate axes; never add them.
  Sampled eligibility is not final tool/material/route/work admission.
- Refusal points retain source/time/inputs. They explain that decision, not the
  whole idle interval. Missing evidence means unknown, not no demand/capacity.
- Follow request/result/execution IDs. Repeated plans, transfers, stock credit,
  completed field work and nutrition are different facts. Report unmatched effects
  and receipt-only clocks separately from correlated production.
- Queue/run/ready wall nanoseconds and CPU are cumulative calculation lifetime
  clocks, separate from person-ticks. An unobserved status is not false, and a work
  limit is not proof of physical impossibility. A queue alone does not explain idle.
- Report gaps, start/tail censoring, sample cadence, identity, missing metrics and
  cardinality limits. A complete file is not full observation of every cause.

Default native bounds300s/64MiB/90000events/512residents; detail every100ticks only
while requested. Offline input≤100000events/64MiB; derived intervals≤100000.
Source copy≤128MiB; old codec importer512MiB. These are finite data bounds, not a
measured live overhead promise. Prefer a smaller scope over a new monitor/service.

Conclude with the observed boundary, causal evidence versus hypotheses, actual
server/capture process state, and one missing fact/check if the decision remains
uncertain. Save a compact canonical analysis report and update the single ledger.
Stop after the assigned question; economic tuning is a separate task.
