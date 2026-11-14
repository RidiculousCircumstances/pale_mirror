# Native full-image cut: dependency map, 2026-11-14

Status: USER resumed implementation12:49UTC. Native metadata/API family completed in
SOURCE c200ce4d9; old world-runtime family remains. No new fork native proof/deploy.
Source: `/home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror`.
Main implements; no reviewer active. Initial inventory below is retained provenance,
not an up-to-date list of unresolved symbols. All listed deleted native API links
were closed; remaining world-runtime references are separately inventoried.

Verified: main/pilot/test compile +style/isolation.37focused cases composed from
35initial passes and2corrected-case passes (test-only corrections); no full-suite
or native claim. Logs build/tactical-fork/native-cut-{focused-check,corrected-cases}.log.
Reconstruction/adoption bug below FIXED in completeAdmission, regression passes.
Offline body repair tools and deleted-protocol-only checks retired, existing
native IO/identity/owner result cases retained/adapted.

## Boundary and evidence

Accepted boundary: continuous Pekko owner events in PG; complete Minecraft + PG
checkpoint recovery. No separate physical WAL/force/SAVED/retired-receipt ranges,
no backward compatibility, no legacy resident fallback. Hive disabled.

Main source compile PASS12s before the stop request. Pilot/test compilation is NOT
green; earlier pilot compile stopped at javac's100-error presentation cap. Those
messages are predictable dependency failures, not runtime evidence. No new-fork
native run or MAIN deployment. No claimed full dependency/type proof from grep.

Static search now covers all repository roots, source sets, explicit removed
class names, old static readers, instance API changes and Mixin/tool bindings.
It found209 exact old-symbol/API occurrences in32files:31Java consumers and one
historical report. Broad matches were checked by meaning: PG Effect.persist,
actual native write/sync futures (`ticket.saved`), first-admission state changes,
ordinary advance/cleanup methods and resource-domain retired flags remain valid.
Do not delete them because of matching names. Historical reports remain history.

Raw current lists in the owning ignored build/tactical-fork directory:
- retired-native-api-all-roots.txt (exact old references across repository)
- native-method-signature-consumers.txt (changed instance/coordinator signatures)
- pilot-native-api-callers.txt (pilot paths)
- native-cut-additional-edges.txt (readers, registration/stop, receipt codec)
- retired-native-api-inventory.json (initial broad discovery; not a TODO count)

## Connected families and intended order when resumed

1. **Storage and shutdown:** CheckpointData ->32declared full maps -> each family's
   complete NBT codec -> PhysicalStores -> ServerLifecycle.stop -> PersistentHosts/
   PersistentHost.close -> native image -> completed whole-point receipt.
   Production migrated and compiled. Final image follows PG close and draining
   old vanilla IO tasks. Review found no supported ordering loss/duplicate defect.
   Still verify real full save/load and write-failure behavior; do not restore
   JournalStore, paged tables, sidecars or pretend a disk fence is ready.

2. **Body continuation (supported open defect):**
   AmbientCarrierLedger.adopt:598 retains pendingAdoptions -> BodyInsertionPermit
   -> ActorBodyController.materialize -> actual addFreshEntity -> retained
   ActorBodyPresent -> PG acceptance -> BodyOperationIntegration.recover:64-66
   removes body link/native continuation, but DOES NOT acknowledge adoption.
   ActorAdoptionPersistence was the old acknowledgeAdoption caller; its write/
   save-pass entry is now disconnected. BodyStoredRecovery:53 and
   StoredBodyDeparture.confirm:88 reject pendingAdoption. Thus reconstruction
   followed by unload may never resume COLD, including a restored full image.
   Fix only on resumption: connect exact successful admission closure to matching
   adoption acknowledgement in the new owner protocol. Preserve binding/residence,
   positive native insertion/refusal, actual write/read/census return fences.
   Do not re-enable old file observers. Relevant meaningful check: reconstruction
   + accepted PG acknowledgement -> unload -> COLD, also through full point.

3. **Native once/result delivery:** OperationReceipt/Codec -> OperationLedger ->
   MinecraftOperation -> OperationConfirmation -> local family receipts, exact
   menu/pickup/toss/loss, stock transfer/drop, equipment, melee/ranged/fatality.
   ONE sequence/RAM mode compiled; no saved field/whitelist. Test consumers still
   call deleted saved/durable/force/retirement APIs or old overloads. Preserve
   actual owner acceptance, cancellation/partial outcome, fair probes, exact
   incarnation, one effect and result retention until owner acknowledgement.
   Adapt tests to these facts; retire only assertions about the removed mechanism.

4. **Native pilot/fixtures:** body admission/fatality, ambient/scene fixtures,
   containers, ground/hopper actions, field/harvest, shared storage. Retained
   gameplay assertions still matter; per-effect stamped receipt counts, fake
   implicit-save mode and journal-prefix timing no longer define correctness.
   Update fixture setup and expected outcome together, not by adding compatibility
   methods or replacing a real IO wait with a completed-future stub.

5. **Offline tools and selectors:** OfflineActorRecovery/Publication and their
   tests mutate the old file-canonical world/individual body recovery. They depend
   on AmbientCarrierLedger.readFile and must not become a new fallback. Accepted
   recovery is a matched full point. Classify/retire those old tools with callers.
   CrashBoundaryProbe/PilotCrashHooks/DurableCrashWindowMixin refer to old canonical
   commit/effect windows; source bindings include pilot_crash.mixins.json and
   build.gradle:578-583. Stop receipt/native whole-save observation remains useful;
   old per-effect WAL crash criteria cannot establish new checkpoint acceptance.

## Exact remaining old API consumers

- `pale-mirror-neoforge/src/pilot/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3AmbientActorGameTests.java`
- `pale-mirror-neoforge/src/pilot/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3AutomationOperationGameTests.java`
- `pale-mirror-neoforge/src/pilot/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3BodyOperationGameTests.java`
- `pale-mirror-neoforge/src/pilot/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ContainerRemovalGameTests.java`
- `pale-mirror-neoforge/src/pilot/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3GroundPlayerOperationGameTests.java`
- `pale-mirror-neoforge/src/pilot/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OfflineActorRecovery.java`
- `pale-mirror-neoforge/src/pilot/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OfflineActorRecoveryPublication.java`
- `pale-mirror-neoforge/src/pilot/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OperationStorageGameTests.java`
- `pale-mirror-neoforge/src/pilot/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3SharedStorageGameTests.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ActorAdoptionAdmissionTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ActorBirthCommitterTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ActorBirthRuntimeTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3AmbientCarrierPersistenceTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3BlockJournalTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3BlockJournalWaveTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3DurabilityFenceTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3JournalStoreTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3LocalOperationReceiptsTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OfflineActorRecoveryPublicationTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OfflineActorRecoveryTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OfflineFirstAdmissionRecoveryPublicationTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OfflineFirstAdmissionRecoveryTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OperationCheckpointTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OperationConfirmationTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OperationEntitySavesTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OperationLedgerTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OperationPlayersTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OperationTerrainSavesTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PhysicalStoresTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3RecordDurabilityTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResourceHandoffLedgerTest.java`

## Additional changed-signature consumers

These were identified separately from deleted class names; do not rely on the
first exact-symbol list alone:

- `FrontierV3AmbientMotionGameTests.java`
- `FrontierV3BodyAdmissionGameTestFixture.java`
- `FrontierV3HarvestFatalityGameTests.java`
- `FrontierV3ReferenceContainerCustodyGameTests.java`
- `FrontierV3SceneBodyGameTestFixture.java`
- `FrontierV3SceneGameTests.java`
- `FrontierV3WorksiteProjectionObservationGameTests.java`
- `FrontierV3ConfirmedNativeEventTest.java`
- `FrontierV3DurableNativeObservationTest.java`

`ActorAdoptionPersistenceTest`, `EntitySaveBatchTest`, `SceneDeparturePersistenceTest`
contain actual entity write/sync futures, and `ActorFirstAdmissionTest` uses its
permission state transition named saved. These are not removed OperationReceipt
saved acknowledgements; preserve/adjust by semantics, not name substitution.

No new build until the connected dependency list is addressed and checked again
statically. Compilation then checks closure; runtime checks address remaining
native behavior, not source-discoverable missing dependencies. This is a task
map, not a new indexing/reactive framework or mandatory test campaign.

## Ordinary root boundary, source reviewed13:40UTC

Connected bridge family, before old root removal:
- SecurityExecutor.observedDamage must deliver directly to ResidentSecurity.
- GroundPlayerPickup.add/GroundItemDestruction.before use exact/stock services;
  old world lookup cannot gate them. Existing typed pickup/loss/once algorithms stay.
- BlockMutationBridge admits storage removal before drops/onRemove; invalidate
  ResidentWorldContent only after actual committed change.
- ContainerBlockOperation.replace uses OwnedExactMenuMove retained removal context;
  prepareWrites before callback, replace then finish/cancel. PlayerNativeInputs
  captures current persistent host + exact service and polls in existing native pass.
- Old per-runtime ground/physical overloads are source-island cleanup after their
  registry callers retire; do not introduce null/true compatibility stubs.

Next root family: remove RUNTIMES/startConfigured/startModDevFixture/recovery and
CanonicalResumption binding, old tick/stop/fastforward, advance command/pilot API,
old depot click Mixin hooks. Preserve independent start/advance/native turn, typed
source admission/death/leave, native entity IO/return/census guards, chunk packet
presentation gate, owner-close -> physical-image -> whole-point stop sequence.
Port status/actor diagnostics from host/publications; unported scene/field/UI
behavior unavailable rather than old runtime fallback. Registry boundary is
PhysicalExecutors/PhysicalExecutorRegistry -> PhysicalTurn/ExecutionDiagnostic/
SceneBehaviorRegistry plus old Graybox/ResourceSite/Worksite admission checks.
Not every containing class can be deleted: shared physics/native algorithms stay.

Evidence: source build/tactical-fork/native-root-bridge-consumers.txt and
legacy-entry-api-consumers.txt; approved read-only reviewer confirmed source
chains. No native acceptance implied by this dependency assessment.
