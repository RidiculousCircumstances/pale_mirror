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
