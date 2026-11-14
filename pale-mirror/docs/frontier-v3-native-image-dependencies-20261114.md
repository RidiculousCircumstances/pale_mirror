# Native full-image cut: dependency map, 2026-11-14

Status: USER resumed implementation12:49UTC. Native metadata/API family completed in
SOURCE c200ce4d9; world-root cut committed fdf1deca4. No fork native proof/deploy.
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

### Root member execution list13:56UTC

Source artifact `build/tactical-fork/ordinary-root-member-cut.json` records exact
retained/retired root member names and177 direct/static-import consumer entries
across main/pilot/test. Next change rewrites the root to independent hosts only,
then processes recorded old consumers, not compiler-discovered repair. Keep actual
entity IO/read/return, typed source join/death/leave, once and native menu/drop.
Retire old setup/time/frame/registry/runtime lookup, field/scene/UI adapters and
commands until their owned slice. No empty runtime directory or null lookup stub.

Shared departure leaf: old per-runtime SceneDeparturePersistence observer has no
observeWrite/completeSavePass/confirmRecordedDepartures caller. Its SavedBody NBT
decoder is extracted verbatim (normalized comparison checked) as StoredBodyImage,
all main/test constructors rebound. Retire its unused Batch/Ticket and tests of
that disconnected observer; retain image pose/hand/identity and current independent
departure tests. Real OrderedStorageSubmission/DepartureReturnReadFence and
StoredBodyDeparture read/census ownership remain. EntitySaveBatch becomes orphaned
and joins the next dead leaf cut; this is not deletion of Minecraft storage IO.

Focused checks exposed pre-existing stale fixtures: decoder fixtures omitted the
mandatory exact pocket layout; corrected with actual8-slot indexed schema.
ActorBodyLifetimeTest has13 cases constructing residents from legacy empty world
population after8e95 moved all residents to owners. These are not production
regressions from the byte-identical extraction; handle with old world fixture
retirement, do not rebuild a legacy world population just to green those tests.

## World-root closure15:13UTC (WIP, verification running)

ServerRuntime and its root/directory/recovery/registry/time-control paths removed,
140recorded historical writer classes retired; preserved already-ported typed
AutomationTransfers capability fence, ServerDiagnostic/ActorSourceAdmission/
ServerPhysicalInteractions. Explicit unavailable functions do not enter old engine.
JDK-parsed declarations:165runtime-bound overloads in31shared classes and33old
body-world overloads removed. RESIDENT_BODY adopter points to ResidentBodies;
ACTOR_BODY producer stays. BodyResourceSnapshot format4 removes old aftermath
list.23unused private helpers retired after caller scan; actual native geometry,
body observation/contact/IO/census and exact/stock protocols retained.

Old diagnostics36classes only consumed each other+old fixtures; external neutral
quote/prefix moved to new ServerDiagnostic, native player inventory ported. New
schema2 reports world/worldTick and direct owners, never a synthetic revision.
Old world field/scene/service/furniture/clinical/transport/combat adapters stay
absent until their owned slice. Existing retained algorithms and domain types
are not admission/execution fallback. New guard/native protocols remain active.

Removed final orphan file WAL/committer and former global kernel calculation
delegate. ResidentCalculations retains existing PekkoRuntime owner slices/realtime
batching, urgency/fair scheduler; no new scheduler/framework, no stub planner.
Worker completion now signals native ready turn. Stop closes same workers.

Retired obsolete tests at declaration level:184members,42fixture classes left
without cases, plus earlier37global-runtime fixtures. Useful actual Rack/native
slots, exact reconstruction/identity/epoch, physical IO, cancellation and geometry
regressions stay; architecture checks follow existing retained boundaries. Do not
recreate removed world population or per-effect WAL just for an old test.

Current static receipts: deleted-native-class-consumers.json0files;
remaining-old-member-calls.json0calls; Mixin resource lists resolved against
actual classes; git diff --check clean. Main/pilot/test+style/isolation compilation
started15:13UTC, result pending. No game launch/deployment or full-goal proof.
Source remaining-old-member-calls, shared-old-runtime-overload-cut,
legacy-body-member-cut, retired-shared-old-helpers, retired-old-test-members,
retired-unused-private-helpers inventories under ignored build/tactical-fork.

Next: compiler closure result -> meaningful retained owner/native boundary cases
-> review checkpoint -> first ordinary new world/body/movement/item/wholepoint.
Still inspect remaining carrier-ledger old scene/ambient record branches and pure
core old execution modules: removal of the root does not prove all core types
retired or the original full migration complete.

### Verified root checkpoint15:21UTC

fdf1deca4:482files,+400/-64345. Main/pilot/test compile+style/isolation PASS.
Initial pilot helper closure3failures retired; shared ASM helper +its private
byte-reader restored for retained navigation checks. Focused51cases49PASS/2FAIL;
existing owned guard bypassed common navigator.stop, equipment drop floored feet.
Fixed exact captured GoalNavigation.stop and shared BodyObservation.position
(drop/death), affected3architecture boundary casesPASS9s. Combined51cases pass,
not complete suite/native acceptance. Logs ordinary-root-{focused-final,
native-boundaries}.log. Recorded all-changed-member-consumers.json0references.
CodebaseMemory refreshed15:22UTC, fdf1deca4, content_current, semantics moderate,
7partial nonJava files. No game/client/deploy.

Next concrete dependency found in pure core: Native operations use only payload
codecs via RuntimeDefinition, but Java class initialization also constructs its
old PROCESS_REGISTRY.a812f1d85 separates native codec assembly into existing
OperationConfirmation and directs15constant references to FrontierExecutionSubjects.
No native main runtime-package import remains; codec schemas/bytes unchanged.
Receipt native-codec-root-consumers.json, verification native-codec-isolation-check
.log PASS13s: main/pilot/test compile+style/isolation and10checkpoint/confirmation
cases. Remaining pure core RuntimeDefinition/ConfigurationFactory/
Recovery +old carrier-ledger scene/ambient branches require member/caller review
before retirement; whole kernel deletion is not justified by root absence alone.

### First-slice preconditions, static review15:43UTC

Root/native cleanup step2 is closed; no runtime-package reference remains in
production native adapters. Old unreachable pure composition/data is not a second
writer and will retire with its remaining owning slices, per accepted plan.

Before a game: ordinary PersistentHosts.start passes empty equipment/stock input;
only prepared guard fixture supplies them. admitManufactured has no production
caller. Read-only initial-data inspection (textiles-terrain-r32,seed139) yields
12homes/319residents/458containers,72exact tools(6ironaxes,36stonehoes,30stonepicks),
24fungible lots(bread2240,wheat64),all surfacesUNMATERIALIZED; no sword.
Next first-slice implementation must declare finite resource owners and native
source contents. Do not interpret absent guard supplies as combat failure or
substitute an arranged guard for ordinary/economic acceptance. No game has run.
CodebaseMemory refreshed15:42UTC on a812f1d85, current/moderate/7partial nonJava.
