# Retired aggregate counter-engine checks

Source6eeb7f853 deletes InMemoryFrontierEngineTest38methods/997lines,
DeterminismProcessTest1method/24lines and its exclusive DeterminismFixture57lines.
Total39baseline methods, three files,1078test lines. These were previously
UNVERIFIED rather than known fully failing classes;48/103 count is unchanged.

The counter tests exclusively exercise testFixtures FrontierEngines and
InMemoryFrontierEngine: aggregate revision, command receipts, ScheduledActionQueue,
historical WAL/quarantine, global advancement, compaction and recovery. The pure
committed-consumption case also targets testFixtures ScheduleEffectApplier/queue.
No production Java, pilot, registration or resource entry uses those engines.
The process test runs the exclusive synthetic fixture in two JVMs and compares
encoded global transaction transcripts. Current V3 independent owner persistence
has no obligation to recreate that retired global transcript.

Exact repository references to all three deleted classes were confined to these
files. No special build/tool invocation remains. FrontierEngine factories and
implementation remain temporarily: other legacy tests and the architecture-debt
script still consume them. Their removal requires closing those consumers.
No symbols were deleted based on absent results from a stale/partial graph.

Current persistent resource-stock journal tests retain pending-stop/recovery/replay
checks; CPU service fairness, assigned preparation, live codecs and descriptor
fingerprints are untouched. This is not a claim that current owner tests implement
every historical aggregate policy. Independent read-only review found no unique
live obligation among the39removed methods.

compileTestJava PASS in1s; diff whitespace check PASS. No product code changed,
no new gameplay test or deployment required. Full suite has not been run here.
