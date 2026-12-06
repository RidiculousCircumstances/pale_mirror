# Continuity Ledger

## Goal and authority
R213 storage points1–4 + unified Minecraft operations. ACTIVE, main alone,
no subagents. Commit and deploy coherent completed integration; no automatic push.
Plan: docs/frontier-v3-storage-operation-integration.md.
Prior details/evidence: docs/archive/continuity-r213-through-carried-drops-20261021.md
and docs/archive/continuity-before-r213-player-integration-20261021.md.
No partial R213 deployment or full crash/release acceptance claim.

## Checkouts and live
Implementation /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror,
branch feat/baker-carry-orders-20260926, HEAD 788f4325, clean at checkpoint.
Private checkpoints: 7cfc000d body admission/async operation receipts;
cbc63a1d ground automation/current native proof;
fb54087f native automation; e8d5c080 retired effects/ground custody; e4f6c1e7 entity drops;
650d423d inventory drops; 01a18285 merge; 38ebd65d destruction;
30909d4f clicks; 3a7118c5 player/ground; d47c502e protocol; 3572c87a storage.
None pushed/deployed. Git root parent, tracked prefix pale-mirror/.
Pack /home/rd/proj/minecraft tracked clean; preexisting .f0v-baseline/ preserve.
Governance unrelated WIP preserve. Release
/home/rd/proj/pm-r192-release.2FdYbP/source/pale-mirror remains a856dbca.
Live R212 unchanged: /home/rd/far-frontier-server,
far-frontier-v3-live.service, world frontier-v3-r204-r22-20261020 seed125/r22.
R212 artifact identity archived; no fresh live check this turn.
Graphical clients stopped; no checks running at checkpoint.
BuildJava21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2.
RuntimeJava22 /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java.

## Implemented, undeployed
Bounded64-section LRU/min8,512decoded-row cache, lazy live BLOCKS tables,
durable conservative summaries, local mutation/pressure; existing WAL.
Common operations: typed protocol/owner/key, exact medium/address/incarnation,
durable prepare, one attempt, co-saved native receipts, separate native durability
and canonical confirmation, compressed positive retirement. No TTL/count replay.
Actual terrain/BE/entity/entity-column/player write/read/force bridges.
No transaction per movement frame. Family-local projection outbox.
Wired normal meals, stations/bakery, extraction, expedition supplies/replenishment,
farmer work/delivery, shipments, growth projection (two force groups).
Container doClick, actual Inventory.add pickup, Entity.setRemoved destruction,
private Vanilla ItemEntity.merge, container split/drop, attached storage death,
personal/meal/shipment drops consume common protocol.
Typed click/drop outcomes retained before mutation. Exact ingress and container
closures atomic domain commands. No restoration from absent player save marker;
cursor-bearing saves omit receipts without erasing runtime obligations.

Latest e8d5c080:
- Positive durable CANCELLED distinct from APPLIED/unknown. Only live unattempted
  permission can seal cancellation; recovered PREPARED cannot. No fake native stamp.
- Owner command retains full typed consequence until native save/retirement,
  cached fingerprint. Operation ledgerformat3, receiptformat2, native-marker1.
- Meal fatality uses SAME normal MEAL_TAKE/CONSUME declarations. New
  CONSUMPTION_UNAPPLIED wire13 preserves stock, grants no nutrition.
  Retired TAKE now closes source in same domain transaction.
- Expedition fatality uses SAME SUPPLY/REPLENISHMENT declaration with exact
  marker proof or positive cancellation, submitRecovery. Removed
  pmv3_expedition_retired_transfer_v1 count/tag recovery. Retained typed death
  outcome reconciles without physical lookup. Surviving containers close
  atomically; dying carrier keeps bindings for subsequent native loot.
- Personal/meal/shipment drops now ResourceCustody.Ground with actual position,
  not WorldCarrier. Shared pickup/merge/destruction/hauling now owns continuation.
  GroundDispositionCodec format2 explicitly rejects UUID-only outcomes.
- Unknown death-effect outcomes logged; no invented loss/success.

## Evidence
build/r213-meal-cancellation-native.log native14 + exact meal domain1 PASS31s.
r213-expedition-native-closure.log commonunit7 + expeditiondomain1 +
architecture19 PASS13s (includes cached OwnerCommand).
r213-death-ground-native.log native14 + domain6 + handoffunit3 + guardrails
PASS34s. Actual personal pocket/drop followed by real player pickup checks
title/count/removal/no-marker negative/cancellation cut.
r213-expedition-death-atomic.log domain1 PASS9s: registered planner closes
surviving source only for applied transfer.
r213-fatality-final-compile.log PASS6s, final diagnostics only.
Native dimensions saved normally. No full LivingDeathEvent, client, process-restart,
OS-crash or performance claim. Earlier evidence in archives.
Method fixes: extracted existing meal assertions from1000line class without
deleting coverage; fixture had revisionZERO below retained replicas, now recovers
at actual max emitted revision. Expedition nested type import corrected.
No repeat of unrelated long consolidated trade tests.

## Next concrete work
fb54087f removed all three count/proximity departure scans from the fungible
observer. NeoForge extract/insert hooks now enclose the actual selected native
callback in NATIVE_INVENTORY_TRANSFER, retaining source/destination BE receipts.
Shared FungiblePhysicalHandoff.transferToSlot supports partial new/existing-slot
transfers. Provider maps InvWrapper, SidedInvWrapper and CompoundContainer leaves;
unknown managed endpoints refuse before mutation, no alternate transfer algorithm.
One-call ejection guard prevents Vanilla retry after a refused NeoForge attempt.
Native hopper identity uses explicit pm_v3_automation_carrier UUID + native epoch,
WorldCarrier/HopperSlot custody, no item tags/old position ledger.
Native15 + CrashBoundaryProbe22 + guardrails PASS31s in
build/r213-native-automation-final.log. New native scenario tests real NeoForge
partial extraction/merge, native return, title and mismatch-before-callback.
Old fabricated hopper/drop positive tests now reject uncaused matching stacks;
their ACTIVE fixture lacked recovery binding, corrected through existing transition.
No end-to-end running-world automation/restart claim; no TPS claim.

Pilot crash hook now targets GroundPlayerPickup.add before reconcile with
GroundResourcePlayerWithdrawal, not removed observeOneWorldPickup. Two historical
JSON/carriers (disposable-f03-fungible-player-abrupt, disposable-f05-fenced-player-
canonical-first-abrupt) STILL describe old player custody; retire/replace them
before using that acceptance. They were not run and are not current evidence.

cbc63a1d adds actual HopperBlockEntity.addItem(Container,ItemEntity) wrapping
with MixinExtras WrapMethod and empty-source discardConsumed. Partial native
pickup returns false despite moving stock: the wrapper preserves that boolean
but validates/commits the complete before/after outcome. Generic
FungiblePhysicalHandoff.transferToSlots retains one source/destination result
across multiple slots; existing single-slot method delegates, no alternate
native insertion algorithm. Native admission declaration check is shared and
independent of operational eligibility; a fenced endpoint cannot become untracked.
Unknown/untracked ingress into managed stock is refused, not silently adopted.

Also fixed historical APPLIED being mistaken for current native evidence after
restart. OperationLedger.currentNative is transient, bounded by pending participants,
empty on load; only actual current marker observation or acknowledged disk saves
satisfies unverifiedNative. Common recoverOutcome resolves missing ports only,
never force-loads/replays/restores. Both confirmation entry points gate on it;
ground loss/handoff, container/entity drops and player clicks use the shared
recovery path. OwnerClosed remains distinct from native proof. Startup canonical
receipt reconciliation may acknowledge prior acceptance but cannot retire unsaved
native obligations. No universal compensation or full restart acceptance claim.

Evidence: build/r213-ground-automation-final.log native16+guardrails PASS34s;
r213-mixed-native-generations.log OperationConfirmation5+OperationLedger4+
guardrails PASS12s; r213-current-native-evidence.log native16 PASS31s after
common confirmation changes; r213-handoff-layout-final.log domain3+guardrails
PASS12s after stack-capacity guard. All native worlds saved normally. No current
checks running. Full staged diff reviewed, pack tracked clean.

Remaining automation boundaries: destruction/player edits of external hopper
stock and non-registered capability layouts; do not claim these covered.
Exact-item observation still has separate
legacy scanning; audit target relevance. ExactInventory.releaseCargoToWorldCarrier
has no main caller; inactive rail/hive stay fenced. Do not expand inactive features.

Engine source via pm-engine-source/ModLens snapshot31d2b1d1,
MC1.21.1 NeoForge21.1.248:
HopperBlockEntity.tryTakeInItemFromSlot248+ removes1 BEFORE addItem and restores
on failure; addItem(Container,ItemEntity)267+ copies/inserts then replaces/discards.
NeoForge VanillaInventoryCodeHooks.extractHook/insertHook usually bypass that
vanilla path; selected Optional<Pair<IItemHandler,Object>> map wraps the real
callback. insertHook(false) otherwise falls back to vanilla ejectItems.
Containers drops and LevelChunk.setBlockState timing archived.

Other remaining: outer player/world block mutation (onRemove AFTER terrain write),
field/bootstrap audit, body admission/departure/fatality/playerdeath,
remaining target custody boundaries. No per-frame transaction.
FieldWorldChangeExecutor was source-reviewed this turn: its external observation
does not replay a physical write or create crop loot. Do not mechanically turn
read-only observation into a new action. Common wrapping of every observed block
was considered but NOT implemented. Its before/after hold and foreign observer
still need classification in the final producer audit.
Mixed native-save generations now retain missing-evidence outcomes rather than
accepting historical APPLIED; complete lifecycle/restart validation remains.
Full owner outcome retained, no universal compensation implemented.
Crash between body fatality and binding retired outcome not fully covered yet.
No counts-based replay/synthetic player restore; don't block all items until autosave.
Audit capacity/retirement/payload bounds and remaining whole-registry mutation work.
Then applicable release gates, clean-ref build, server-ops deploy/fresh schema
world, fresh startup/checksum/no quarantine, scoped HOT/COLD/restart/perf.
Read server-ops before deploy. Engine/release skills+gate matrix read;
execution protocol and execution semantics retained authority.

## Latest body admission integration (7cfc000d)
Actual ActorBodyController.materialize now consumes BODY_ADMISSION through the
same MinecraftOperation executor, not a parallel native-effect algorithm.
Body-owned outbox (BodyAdmissionOperation) is co-written in the exact actor row
with first/adoption permission and positive rollback. Explicit world/binding/
residence/typed Undo/native participant; native lifetime retained across the two
private-body construction calls, installed BEFORE dependent resource projection.
Carrier format12 is deliberate fresh-world-only. No deployment yet.

JournaledSavedData supports async immutable submissions for resident tables only;
paged eviction still synchronous. Actual force future, not dirty=false, grants
permission. OperationLedger retains bounded per-operation write futures so a
later unrelated append cannot delay an already durable insertion. Same generic
applyBatch algorithm supports deferred prepare/result forces. Positive live
native refusal can seal CANCELLED only inside its consumed attempt; exceptions,
timeouts/recovery/matching counts cannot. Cancellation is forced before exact
owner undo; undo+rejected outbox atomic in actor row; common retirement then
outbox cleanup. Native marker pruning also requires durable retirement.
BodyPresent uses common confirmation when an admission outbox exists; existing
saved returning bodies retain their separate residence observation. Startup and
death reconcile known admission closure without dropping native save obligations.
Partial independent publication remains explicit AMBIGUOUS, no replay. If a
common prepare survived without actor publication, it can reattach only exact
declared identity, never create a new in-process insertion ticket. Final orphan
publication branches source-reviewed/compiled, not a full crash recovery claim.

Evidence build/r213-body-admission-final.log: unit20 + native23 body-lifetime +
guardrails/architecture19 PASS58s. Native join cancellation is real NeoForge
EntityJoinLevelEvent, followed by actual successful retry, common BodyPresent,
and unacknowledged native-save obligation. Existing native tests include async
admission, cancelled unstarted custody, actual saved-body serialization/return,
non-flat reconstruction and lifetime continuity. All dimensions saved normally.
No client, process/OS crash, whole-host or TPS gain claim. Final partial-publication
classification compiled in r213-body-publication-compile.log PASS8s; final tiny
capacity preflight source-reviewed after compilation. No checks running.
Unit fixture corrections: controlled writer needed PHYSICAL profile; recovery
test wrongly reused a stale pre-recovery writer; mocked force now explicitly
acknowledges dirty state. Initial native failure exposed missing world component
in operation key, fixed in production, no test weakening.
Engine source (same ModLens snapshot) ServerLevel893–941 and
PersistentEntitySectionManager69–105: addFreshEntity(false) refuses before
onAddedToLevel; event cancellation before UUID registration, duplicate UUID
before section insertion. Callback-local refusal + unindexed/unadded object is
positive evidence, unlike later UUID absence.

Latest eaef3a21: body fatality now wraps actual non-cancelled LivingEntity.dead
field write before loot, not cancellable LivingDeathEvent. Pre-effect typed owner
consequence is forced; recovered intent cannot replay death. Indexed bounded/fair
protocol probes recover positive native outcomes. Departure uses an explicit
ENTITY_SNAPSHOT durable-observation participant, validated against existing actual
body-save/read/residence fences; no fabricated unload mutation or marker. Body
admission retirement is retried for loaded native evidence on dead actors.
Extraction external-change cancellation now requires the SAME declared operation's
positive unused live permission, not matching hand counts. Recovered uncertainty
remains explicit. No per-frame transaction.

Evidence: r213-body-snapshot-boundary.log unit15/native23/guardrails PASS55s;
r213-body-fatality-native.log native24 PASS47s; r213-body-extraction-final.log
unit15/domain ExtractionExternalChangesTest/guardrails architecture19 PASS14s.
Final identity guards compiled with compileJava/compilePilotJava PASS7s.
Native fatality fixture wraps real die in the template dimension; it does NOT
prove physical-dimension mixin cancellation ordering or OS/process recovery.
Full staged diff reviewed before checkpoint. Pack tracked clean, only preexisting
.f0v-baseline/. Live unchanged. Plan documents native mutation vs saved observation.

Next: resource aftermath still has ephemeral AfterFatality closures. Crash after
canonical death but before resource child preparation can leave held resources
without durable disposition; cleanRetired/vanilla death removal must not silently
discard these. Owner-specific durable pre-loot plans/recovery needed, not inferred
hand-count replay or job dispatch in body coordinator.
ActorEquipmentDeathExecutor still filters weapons, missing active mining tools.
Also remaining external terrain mutation boundaries, then target audit/release.
Shared writer is one bounded thread,
but per-journal coalescing means cross-file submission order alone is NOT a
durability transaction or a proof that independent publication completed.

## Latest exact drops and local resource queries
924b44bf: ExactHeldItemDeath uses the existing ENTITY_RESOURCE_DROP coordinator,
not direct custody-before-clear/spawn. Owner supplies exact source and detached
destination images (custody tags may change, kind/count cannot). Generic drop
now inserts before clearing, revalidates both endpoints after native callbacks,
and preserves the source on actual addFreshEntity(false). Positive refusal seals
CANCELLED; reconciliation retires it WITHOUT submitting successful transfer.
Unknown exceptions remain unknown; no fictional destruction after failed birth.
Existing changed/missing-hand loss policy not broadened or fully audited here.

788f4325: ResourceHandoffIndex derives entity/account/exclusive/slot/container
reference counts from bounded retained witnesses. blocks/blocksAccount/dropsFrom
no longer scan every pending record per ground-item/container query. All five
add/retire paths update exact footprints; updates retain immutable footprint.
Fragmented transfers keep the shared account fenced until its last reference.
Index rebuilt from authoritative records on load, not saved separately; schema
unchanged. Recovery listing/sorting and semantic projected() remain explicit.

Evidence: build/r213-exact-native-drop.log runFrontierV3EconomyGameTestServer
PASS47 native tests/37s (task forces economy slice, supplied narrower property
did not narrow it; no rerun). Real NeoForge ItemEntity join refusal preserves hand
and custody, seals cancellation; normal exact tagged drop confirms shared transfer.
Old out-of-template weapon fixture moved into its own interior, cleanup added.
Final endpoint revalidation compiled in r213-exact-drop-final.log: unit9
(OperationConfirmation6/ResourceHandoffLedger3), guardrails/architecture19 PASS12s.
r213-handoff-index.log: expanded existing HandoffLedger3 + guardrails/architecture19
PASS12s. No new native run for a derived index, no measured TPS claim.
Full staged diffs reviewed. All checks stopped. No deployment/push; pack unchanged.

Important rejected approach: do NOT replace an active MEAL/EXPEDITION operation's
normal owner command with a death-only recovery command before fatality is proved.
A crash before the actual death would strand a living owner behind a foreign
consequence. An exploratory retainRecovery refactor was fully reverted BEFORE
commit/tests; no such API or meal/expedition changes remain. Durable aftermath
planning needs a separate typed conditional intent bound to the body death, or
equivalent owner-preserving protocol. Existing AfterFatality closures are still
ephemeral; this is next functional gap, not a reason for another broad test run.
