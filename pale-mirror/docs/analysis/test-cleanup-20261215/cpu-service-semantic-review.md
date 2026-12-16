# Current CPU scheduler review

Nine existing CpuServiceSchedulerTest methods retained KEEP at a0682e9e2.
Current FrontierV3PekkoRuntime.Coordinator creates one scheduler per executor
resource; CPU debt belongs to the actual owner and leases enforce concurrent
exclusion. These are not tests of the retired aggregate scheduled-action queue.

Per-method live obligations are recorded in methods.tsv: bounded account retirement,
CPU rather than message fairness, service-class starvation prevention, owner weights,
retained sleeping debt, concurrent lease reservation/zero-cost return, sole-owner
borrowing, queued sibling entitlement and foreign/capacity refusal atomicity.
Each setup contains the actual participating requests. Finite loops execute real
select/complete work; the tests assert service measured in simulated CPU nanoseconds
and resulting lease admissions rather than waiting for a generated world.
Overlapping-looking fairness tests cover different competition/weight/wake states;
no semantic duplicate suitable for deletion/merging was established. No new tests,
product APIs, expected-value changes or wall-clock sleeps were added.

19PASS/0FAIL/0SKIP19s includes9scheduler and10architecture checks. Raw XML in
 t9-cpu-service-semantic-review-results. No full-suite or performance claim.
