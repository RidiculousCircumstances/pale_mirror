# Labour Observatory v1

On-demand labour evidence over the existing ActivityTrace recorder. Python3 standard
library only; Node and the pack's existing RCON adapter are needed **only** for
live controls. Java22/Gradle and production persistence codecs are needed only
for the retained snapshot/tail importer. No PostgreSQL connection or daemon.
The tool never starts Minecraft, loads HOT chunks or changes game decisions.

Run from the implementation checkout named by canonical `CONTINUITY.md`:

```bash
python3 tools/labour-observatory/labour.py --help
./gradlew --no-daemon --max-workers=1 testLabourObservatory
```

## Capture (requires separately authorized running compatible server)

Choose an actual runtime and a new output directory under `pale-mirror-work`.
Choose a finite window for the question; do not extend it just because output is small.

```bash
python3 tools/labour-observatory/labour.py capture start \
  --runtime /absolute/runtime --settlement settlement:1 \
  --seconds 300 --mib 16 --events 40000 --subjects 128 \
  --out /absolute/new-capture
python3 tools/labour-observatory/labour.py capture status /absolute/new-capture
python3 tools/labour-observatory/labour.py capture stop /absolute/new-capture
```

`--settlement all` selects the actual current region, not a hardcoded town count.
Default limits are300s/64MiB/90000events/512residents. Maximum duration3600s,
recording64MiB,90000events,8192resident details. Reject an oversized roster before
starting; never silently sample a requested full region. Native time/event/byte
limits stop and export even if this CLI has exited. Limits are checked on server
ticks; a stalled/stopped JVM cannot finish until execution resumes. JFR retention
size is approximate; it can discard old chunks, which is reported as incomplete.
Stop/export is asynchronous, with a45s CLI wait bound. The one diagnostic I/O task
streams evidence and a small integrity summary, not the generic causal graph.

`status` collects an automatically completed export. `stop` validates controller,
world and incarnation; `stop_owned <controller>` checks ownership again on the
server thread. Another trace/HOT controller is neither replaced nor stopped.
Mutating commands are never automatically retried after an ambiguous/lost reply.
A lost start reply is `START_UNCONFIRMED`; native finite limits still apply.

Capture directories contain `capture.json`, retained `source/` JFR+JSONL+integrity,
and normalized `archive/`. An unusable source is retained as `SAVED_INCOMPLETE`,
not silently retried or replaced. After collection, reports/status work offline.
An autoexport remains in the server's existing8-export retention until collected;
collect before starting another trace. There is no collector left running.
Native underlying operator commands: `activity_trace bounded <home-or-pale_mirror:all_settlements>
<seconds> <mib> <events> <subjects>`, `info`, `stop_owned <controller>`, under
`pale_mirror v3` permission4. Existing `activity_trace start` and HOT remain supported.

## Analyze and export

```bash
python3 tools/labour-observatory/labour.py report /absolute/archive --out /absolute/new-report
python3 tools/labour-observatory/labour.py summary /absolute/archive --json
python3 tools/labour-observatory/labour.py settlement /absolute/archive settlement:1
python3 tools/labour-observatory/labour.py resident /absolute/archive resident:1-1
python3 tools/labour-observatory/labour.py compare /absolute/archive settlement:1 settlement:9
python3 tools/labour-observatory/labour.py blockers /absolute/archive
python3 tools/labour-observatory/labour.py productivity /absolute/archive
python3 tools/labour-observatory/labour.py planning /absolute/archive
```

The summary is prose; detailed views are readable JSON. `--json` is machine output;
`--out` saves full `report.json`, `summary.txt`, and separate CSVs for residents,
settlements, timelines, domain×phase, decisions, productivity and planning.
Nested CSV fields are JSON, line endings LF. Existing destinations are rejected.

Import retained native export, without RCON:

```bash
python3 tools/labour-observatory/labour.py import trace \
  --events /absolute/activity-ID.jfr.events.jsonl --out /absolute/new-archive
```

Keep its `.jfr.summary.json` beside JSONL. Without integrity evidence, completeness
is unknown. Do not merge distinct captures or rollback branches by game tick.

## Historical snapshot/tail adapter

```bash
python3 tools/labour-observatory/labour.py import legacy \
  --baseline /absolute/healthy-initial --delta /absolute/healthy-window \
  --pack-root /absolute/minecraft --schedule 24000:12000 --out /absolute/new-archive
```

This adapter reads original `premise.json`, `samples.jsonl`, authority snapshots,
tails and deltas, cultivation and extraction stock deltas (`.tsv` or `.tsv.gz`).
It invokes the512MiB offline Java codec importer through Gradle; no world or database
is opened. `--schedule` must come from retained rules; omit when unknown. It does
not read prepared occupancy/productivity tables. The importer is deliberately for
this retained evidence layout; it is not a new general persistence-export protocol.
A codec mismatch fails, rather than guessing a different serialization.

## Interpretation and limits

- `calendar_ticks` is the full declared roster/window denominator. `scheduled_ticks`
  is the work schedule integral, not availability. Domain intervals are disjoint
  and sum to that denominator, including UNKNOWN. Mean economic concurrency is
  economic person-ticks divided by window ticks; MEAL is a separate domain.
- Native authority owner publications are transitions, roster samples recover
  current state. Idle is only `NO_CURRENT_GRANT`, not missing data. Handoff/death
  are separate. Missing baseline is UNKNOWN; a sequence gap invalidates carried
  authority until a new publication. Changes after the right boundary are excluded.
- Phases and eligibility are independent axes, never added to domain time.
  Native observations every100ticks are held for at most150ticks; longer holes
  are unknown. The life/body/vacancy gate is **not** final route/tool/work admission.
  Continuous confirmed availability is unavailable; confirmed points and estimated
  duration are separate. A retained inactive route is not movement.
- Starts/completions/interruptions are observed committed transition keys, not
  deductions from duration or a promise that all lifecycle events were observed.
- `blockers` counts recorded refusals/decisions, keeps source/inputs/time/subject
  in `decision_evidence`, and never turns a refusal into all idle duration.
  Non-refusal decisions remain visible too. Missing demand/tool/route/owner evidence
  remains unknown; a missing event is not proof of no need or no capacity.
- Confirmed output is deduplicated by owner/result. Transfers, fuel, consumption,
  repairs and nutrition are separate consequences, not new production. A field
  operation is independent of resource credit. `effect_correlated_output` requires
  a matching work result; `receipt_time_only_output` has a stock-publication clock,
  not a proven production tick. This distinction matters for the historical replay.
- Requests retain latest admitted quota plus earliest retained admission, not the
  sum of repeated plans. Retained-plan baselines have an observation tick, never a
  fabricated admission tick; admission latency stays unavailable for those baselines. Request/start/result latency requires actual IDs. Sampled
  assignment latency is labelled observation latency. Whole correlated-execution
  exposure per unit may span other requests; it is not pure work or CPU cost.
- Planning groups by calculation/plan-result key. Queue/running/ready/CPU cumulative
  lifetime counters use max across samples, not sum, and are not clipped to the
  person-time window. Recalculations have different keys; repeated samples do not.
  Delivery observations retain phase/failure/reply readiness/uncertainty. Admission,
  stale/rejection/work-limit status is unknown unless actually captured; absence is
  never converted to success or capacity failure. Refusal events are in decisions.
  No automatic inference that a queue caused the whole labour gap.
- Archive schema1 is SHA256-bound, ≤100000events/64MiB, each line≤64KiB;
  manifest≤4MiB. Offline interval expansion is capped at100000rows and250000
  estimated event×roster work. Partial imports retain evidence; an archive write overflow marks all
  interval exposure unknown because omitted transitions may be out of order; never silently extrapolate an overflow as idle. Raw collection
  copies≤128MiB. Python RAM is bounded by input/derived cardinalities, not a
  proven server heap-overhead number. Large windows should be narrowed, not limits
  raised to hide loss. Fixtures are small; live overhead remains a deferred check.

Compact controlled input in `tests/fixtures/` covers signals absent in old evidence.
See canonical `docs/analysis/labour-observatory-20261219/README.md` for the actual
replay, measurements, revisions and deferred operational acceptance.

## One complete local production choice (opt-in diagnostic)

Add `--choice` to `capture start` with **one exact settlement**, for example
`--settlement settlement:1`. Native command `activity_trace bounded_choice`
has the same finite arguments as `bounded`. It claims the first naturally
submitted `LOCAL_RENEWAL` with positive missing bread and a previous plan.
An active wheat source request is eligible. Queue refusal releases an unsubmitted claim. It changes
neither forecast service priority nor economic work limits and creates no work.

The packet streams the concrete portfolio/Basis inputs, inner batch probes,
work limits/results/statuses and exact advance counts. It records original advice,
current projection, actual Plan and first matching owner/admission outcome under
the calculation result key. The first matching outcome closes the diagnostic;
economic execution/tail continues normally. The wall/tick/event limits remain
upper bounds; no matching event means an explicitly incomplete packet.

Choice data has an independent physical bound `min(--mib, 32) MiB`, **including
partials and manifest**, with at most256 data files. This is additional to the JFR
retention budget. Writes are streamed on the existing economic preparation worker;
finalization uses the existing diagnostic I/O task. No world graph, heap export,
JSON tree of the input, extra background collector or new economic thread is used.
There is synchronous diagnostic I/O on that one preparation: this is not a claim
of zero capture overhead. The deadline is also checked at each sink entry/outcome
independently of game ticks; an already-started bounded write can finish afterward.

The CLI retains `source/choice-<controller>/`, including incomplete `.partial`
files, and returns `choice_complete` separately from the ordinary labour archive
status. Native sidecars follow their own JFR's eight-export retention; collect
before another recording can rotate them. An owner receipt plus arbitrary probes
is insufficient: `complete=true` additionally requires the chosen material query
in a recorded selected witness, not a losing alternative or unrelated trial.

Replay a collected complete packet using the **same source version**:

```bash
./gradlew --no-daemon --max-workers=1 :pale-mirror-neoforge:productionChoiceReplay \
  -PproductionChoicePacket=/absolute/capture/source/choice-CONTROLLER
```

The offline task validates file bounds/checksums and the chosen witness link, then
runs the actual batch/portfolio algorithms at every recorded advance boundary.
It compares all result/status/budget/material/date fields. Only fresh output
invocation UUIDs are normalized; identities retained in the input stay compared.
The codec is version-local diagnostic evidence, not a persistence/migration format.
Incomplete packets are retained and refused as complete replay inputs. Matching
pure choice does not reexecute native projection/admission or reproduce a past
world: inspect their separately captured facts. Do not infer the cause of an old
small programme from a different newly captured programme.
