# Aggregate scheduling closure

Source a0682e9e2 removes66baseline methods in9test classes and the exclusive
DeterministicStagePlan fixture:2130Java lines. Build task frontierV3ScaleAudit and
its tag exclusion/conditional are removed; there are no remaining scale-audit
carriers. Two old engineering documents explicitly label those results historical.
Git diff overall13files,+9/-2145 (net-2136); this is test/build/doc cleanup,
not a production gameplay change.48/103fully-failing classes remains unchanged:
these66were unverified baseline methods, not that failing class registry.

Independent source review established the unsupported subjects:
InMemoryFrontierReadiness3, ScheduledCalculation6, ScheduledAdvisoryKernel16,
FrontierV3ScaleAudit1, DeferredTransactionPublication5, ScheduledActionQueue24,
ScheduleAdmissionIndex5, CommandReceiptRetention3, DeterministicStagePlan3.
The first four use the testFixtures aggregate engine. Scale requires its global
one-action ordering, actor growth and hive interception/assault, which current
NativeWorldContent rejects. Deferred publication targets its TransactionCommitter.
The remaining queue/index/receipt/topology implementations are testFixtures; their
policies are not called by current independent owners. Their self tests do not
establish a supported product obligation.

Real current preparation flows through FrontierV3PekkoRuntime CpuServiceScheduler,
ResidentEnvironment calculations, preparation continuation/pump/native phase.
PersistentResourceStock persists before reply; its journal integration covers
pending-stop/recovery/exact-request replay. These suites remain. Their roles do
not imply equivalence with old global transcript, seven ordinary advisory slots,
receipt pins or aggregate quarantine policies. No replacement tests are needed
for those retired private policies.

Engine/factory/queue fixtures still have other historical consumers and the debt
analysis tool; they were not deleted blindly. DeterministicProcessRegistry and
main codec/fingerprint seams remain outside this deletion proof.

Four live primitive methods separately reviewed KEEP: KeyedRandom3 protects
bootstrap determinism/independent keys/valid bounds, PreparationSliceBudget1
protects expired-grant progress, finite checkpoints and exception-safe nested
binding. Native/Pekko and Bootstrapper callers confirmed.14PASS/0FAIL/0SKIP21s
includes10architecture checks; raw XML archived t6-kernel-live-primitives-results.
Final compileTestJava PASS1s; removed class outputs absent, diff check PASS.
No deployment required; runtime remains stopped on previously verified17bf5fc30.
