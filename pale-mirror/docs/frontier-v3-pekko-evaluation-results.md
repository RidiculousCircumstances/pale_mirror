# Pekko Typed evaluation — 2026-11-10

Pekko Typed 2.0.0 is technically viable for isolated preparation work. This
experiment does **not** justify adopting it for a performance gain. Independent
ownership queues helped both implementations; the extra benefit of the library
was inconsistent. No production migration, server installation or restart occurred.

## Comparison

All controls use the same actual `ResidentActivityProcess.plan`, retained native
checkpoint and two business workers. GLOBAL serializes work through one mailbox;
JAVA and PEKKO use independent owner mailboxes. GLOBAL models a serialization
policy, not the complete production kernel. Admission is capped at 16 outstanding
tasks per owner and 32 overall, with explicit rejection. Pekko's experiment actor
mailboxes are bounded; this does not bound all framework control queues.

The unchanged checkpoint contains 60 residents. The sample selects five actually
admitted residents from each of two settlements. Preparation is read-only;
navigation returns PLANNING without acquiring route searches. Every proposed
event and declared route-demand identity is checked against the direct result.

Median elapsed time per 2,560 resident preparations, milliseconds:

| Independent JVM | GLOBAL | JAVA | PEKKO | Pekko versus Java |
| --- | ---: | ---: | ---: | ---: |
| First | 1,067.7 | 646.9 | 570.6 | 11.8% lower |
| Second | 1,346.0 | 689.0 | 673.2 | 2.3% lower |

Each JVM runs three full unreported warm-up rounds and three measured rounds,
rotating measured adapter order. Each new adapter also warms for eight batches.
Startup, shutdown and result comparison are outside the timed interval. The two
forks check 46,080 measured resident results. Shared-host variability and residual
JIT remain: these are descriptive medians, not a statistical significance claim.

Whole-JVM CPU was lower for Pekko in the first fork (960 versus 1,130 ms median),
but slightly higher in the second (1,550 versus 1,520 ms). Handler allocation
excludes framework work outside the calculation envelope and is not total heap
usage. The detailed report retains ranges, compilation and GC observations.

## Correctness and recovery

Ten checks passed. With the first owner gated and its admitted queue full, both
independent implementations complete the second owner's actual resident work.
The serialized control remains blocked as expected. Accepted tasks drain, excess
work rejects explicitly, and an ordinary failed calculation does not prevent the
next task from completing.

All three modes also run the existing admitted-contract goods shipment fixture:
actual loading, durable journal acknowledgment, abrupt child-JVM halt, fresh-JVM
recovery, actual COLD movement, unloading, one payment, duplicate acceptance
rejection and another recovery. Complete canonical state hashes match across
modes. The initial courier position is a declared fixture precondition; later
travel uses the actual movement process. The existing FileStore, codecs, replay,
validators and reducers own durability; Pekko Persistence is not involved.

These checks do not establish HOT physics, live combat latency, hive behavior,
20-settlement capacity, independent mutable canonical domains, autonomous market
matching, exactly-once physical effects or NeoForge ModLauncher integration.
The existing resident retry storm and long access wait remain unresolved.

## Verification and reproduction

Compilation, guardrails and packaged-JAR verification passed. Dependency insight
finds no Pekko dependency in the production Frontier or NeoForge runtime graphs.
Neither production JAR contains experiment classes or Pekko/Scala entries. The
installed server JAR hash and service invocation remain unchanged. Task JVMs and
recovery children are stopped. Manual memory samples showed no memory PSI
pressure; this was not a continuous memory or peak-RSS measurement.

Run `:pale-mirror-frontier:frontierV3PekkoExperiment` with
`-PpekkoSnapshot=<retained snapshot>`, `-PpekkoOutput=<new private directory>` and
optionally `-PpekkoPhase=CHECKS` or `MEASURE` (default `ALL`). The output directory
must not exist. The local ignored `build/natural-world/native-parity-gradle.sh`
supplies this checkout's pack disabled-mod catalog.

The [machine-readable report](frontier-v3-pekko-evaluation-results.json) records
source hashes, checkpoint identity, exact receipts, dependency versions, raw
measurement summaries and limitations. Local raw evidence is retained under
`build/simulation-throughput/pekko-isolation-20261110/{confirmed,steady,steady-2}`;
earlier exploratory timings are excluded from the table above.

Proceed with the measured preparation/ownership bottleneck correction. Keep
Pekko as a possible runtime choice if a deeper ownership migration is justified;
do not introduce a production actor layer merely to reproduce existing queues.
