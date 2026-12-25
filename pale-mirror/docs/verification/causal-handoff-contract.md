# Causal handoff in production and food

The current station slice carries the identity of an accepted order through real
execution. It does not infer an order from a destination container.

## Authoritative path

`StationSupplyOrder.intent()` identifies the producer, output/repair subject and
order sequence. `DeliveryObligation` adds contribution role, item and quantity.
`StationDeliveryNeeds` puts it on the neutral request. The preparation key includes
the identity; `LogisticsJob` and stock `Borrow` retain it through partial cargo,
interruption, return and recovery. The same order is retained by
`ProductionOperation` across binding, attendance, transformation and saving.

A replacement order cannot consume an old preparation merely because it reuses
the request ID, repaired item or destination. The stock allocation remains the
authority for resource spending; an intent reference grants nothing. Loaded cargo
keeps its original cause even during cleanup. A later operation may actually use
its lot, which is a separate material relationship.

Shared calculation futures measure queue wall time, running wall time, completed
slice CPU, yields and ready-but-unobserved wall time. Waiting does not occupy a
worker. These measurements exist independently of optional trace recording.

## Trace and graph

The ordinary `activity_trace` export also writes `<capture>.jfr.causal.json`;
the summary and text report name it. No extra capture command is needed. Existing
retention removes this file with its recording. The exporter projects declared
intent/result identities and actual lot quantity maps from the existing JFR
window; it owns no business state and never schedules work.

The chain is order → delivery preparation/transfer → recipe consumption/output
lot → actual portion consumption → separate nutrition consequence. Transfers do
not create product credit. Recipe and consumption effects are deduplicated.
Nutrition names the exact confirmed stock operation, not merely a resident.
Shared stock extraction contributes incremental yields, never the cumulative
carried stack a second time. Stock revisions establish the first captured yield
independently of JFR buffer order. Preexisting quantities remain explicit gaps.
Large trade route details have a separate observation; diagnostic failures are
counted individually rather than misclassified as repeated game effects.
Each node carries its last phase/reason and bounded transition history; calculation
service includes actual queue/run/CPU measurements. The live economy graph uses
exact current intent and retained continuations, reports uncommitted remainders
and cycles rather than hiding a branch behind another successful request.

## Honest limits

Identity keys are scoped by the world/incarnation/capture metadata. An origin
outside the capture, a missing join, or a truncated window is explicitly partial.
Initial stock is not presented as production in the recording. Mixed output and
successor buffers without an accepted order remain undeclared. Lifecycle state
is not evidence that an effect was applied. Parallel component durations overlap
and must not be summed as a critical path or converted to hypothetical lost bread.

This change provides the reusable contract and connects the station/logistics/meal
slice. It does not prove sustained regional food balance, autonomous resource
renewal, all-domain causal coverage, HOT physical execution or increased capacity.
Checkpoint grammar changed; use a fresh paired world/database, without save
migrations. Component checks cover replacement generation, partial cargo/cleanup,
codec recovery, slice timing, duplicate effects and split portions in the report.

## Admission before a field job exists

`OwnerAdmissionDecision` is a neutral value of the predicate consumed by execution:
state, first reason, actual dependency (when one exists), evaluation tick and bounded
counts of examined exclusions. It grants nothing and stores no workflow. The field
adapter retains this value even when no job/calculation was admitted. The graph
and optional JFR project it; switching off recording does not remove the decision.
Their shared scalar projection avoids reflecting into Java Optional internals or
serializing navigation geometry/providers. Dependencies are separate typed graph
nodes; observations never serialize the entire execution object graph.

The connected field boundary covers missing owner publications, household/demand
inputs, work schedule, the exclusive owner reply lane, calculation admission and
failure, queued/running/ready calculation, missing navigation input, retry deadline,
worker/body/authority/staffing/readiness, source/tool/return access, current field
work, tool serviceability, pickup contacts and route rejection. Source/quota checks
for harvest remain distinct from useful soil and sowing work. Route progress and
candidate counts describe examined choices; unexamined candidates are not refused.
One unobserved resident excludes that candidate rather than cancelling the whole
worker capture; the economic demand snapshot still requires its whole household.

`CultivationWorkReview.batch` evaluates final admission against each sequential
owner preimage. Its receipt retains the actual refusal per resident; one accepted
input cannot turn a sibling's refusal into acceptance. The adopter retains the
review's resident and offered execution identity separately from the current gate.
A late reply/calculation cannot overwrite a newer off-work decision. A direct
Pekko ask names its actual reply address and has no fictional calculation origin.

The no-attempt schedule uses the same predicate as execution and publishes its
real next review boundary. Retry/executor deferral is included in the adapter's
next deadline; an existing reply wakes through its completion callback. Missing
publications without a created operation are `NOT_EVALUATED`, not an invented
calculation wait. Current field/source revisions and exact source Uses link this
new-worker gate to accepted requests without saying it stops every existing worker.
An admission observation is not a productive source pursuit or a supply guarantee.

This extension changes no durable checkpoint grammar; a normal clean joint
save/resume preserves the prepared geographic world. It covers field-worker
admission, not every domain or every transition of an already running job, and
does not itself establish sustainable food production.

A reply gate is derived from the actual retained future: pending → ready →
adopted. Adopting it removes the gate; its old address cannot remain a blocker.
Ready and adoption observations name the same actual reply result key, including
response and ready-to-adoption timing. A rejected new-worker offer wakes a new
admission review; a no-change review of existing work does not busy-poll itself.

## Exact field preparation lineage and timing

Field selection receives its actual CalculationFuture identity before enqueue.
A cursor's first real request names the selection; each resumed calculation names
its own attempt. Queue refusal terminates its allocated future and is not a CPU
wait. Selection/exclusion/input-wait/consumption observations carry those keys.
An immutable OwnerPreparationOrigin follows the exact offered ActorExecutionId
through ReviewWorks, including growth's self-requeue and retries, to the owner's
persisted decision and actual reply adoption. No extra durable workflow is added.

Optional lifecycle STATE rows are repeatable observations, not uniquely applied
business effects. Repeated slices must not trigger effect-conflict deduplication.
They distinguish queue, running slices, yields, result ready,
first observation, consumption and retirement. CPU/wall of the last slice finishes
before result publication; readiness is stamped before callbacks, without invoking
callbacks under the metrics monitor. Monotonic process time, wall timestamps and
world ticks have separate meanings. A read offer is not yet an accepted job.
Native input subscriptions and readiness use their actual callback; a runnable
resubmission is not an input wait. Recording can start after a stage: that earlier
history remains outside capture, even though lifetime service counters exist.

Bounded OwnerAdmissionEvidence names examined subjects and their revisions or
explicitly unknown revision, plus generation/body sequence or tool requirements.
EquipmentAdmission is the same assessment consumed by serviceability decisions;
wrong ability/grade, wear and maintenance reserve have distinct observed values.
Evidence samples are limited and marked truncated; counts cover all examined
exclusions. No tool or worker is accepted because it was logged.

## Ready field admission continuation

A completed worker preparation wakes the existing bounded result-adoption lane.
It is read before unrelated native observations and current-job housekeeping.
The future retains a positive offer until that exact actor is included in the
owner's ReviewWorks command; observing readiness is not consuming or accepting it.
The same bounded continuation can prepare the already selected offer's fresh
Input alongside current workers, using fair turns and the unchanged final owner
predicate, schedule, staffing, body, tool and stock checks. Origin follows that
actual command. A closed work window retires a late offer. A failed or empty
result cannot block current jobs. Candidate discovery and new route calculation
submissions stay in the ordinary lane, including resumption after input readiness.
No completed diagnostic observation grants work or inventory ownership.

## Selected field execution versus potential capacity

CultivationWorkload.assess remains the potential forecast/equipment view. The
live staffing adapter uses admitted(), with the source owner's typed execution
scope from the stock-admitted crop requests, current preserved layout prefixes,
remaining output and in-flight whole-cell harvests. A cell is counted once;
growing crops are not present labour. Current work/stock/cargo retains its worker;
idle SELECT_CELL offers are yieldable when their selected work disappears. Soil
preparation and sowing still follow their own admitted sowing intent and do not
need a harvest quota. Zero current permissions do not remove prospective workers
from the future economic capacity assessment.

Actual source quantity/scope and growth/sowing changes enter staffing readiness,
so an unchanged raw-item name cannot hide a replacement quota. A new harvest-only
job also requires the actual source admission predicate; abstract food demand is
not a grant. Diagnostic rows expose admitted harvest-cell and active-worker counts.
The allocator still chooses the economic programme; staffing grants no extra
source output and does not force a bread or repair decision.
