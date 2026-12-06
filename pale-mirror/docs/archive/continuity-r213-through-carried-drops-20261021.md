# Continuity Ledger

## Active R213 goal
User accepted storage points1–4 + unified Minecraft operations. Goal ACTIVE,
main alone, no subagents, commit + deploy coherent completion; no automatic push.
Plan: docs/frontier-v3-storage-operation-integration.md.
History/evidence: docs/archive/continuity-before-r213-player-integration-20261021.md.

## Checkouts / live
Implementation /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror,
branch feat/baker-carry-orders-20260926. HEAD e4f6c1e7 carried-resource-drop checkpoint;
previous 650d423d inventory-drop checkpoint;
previous 01a18285 ground-merge checkpoint;
38ebd65d ground-destruction checkpoint;
previous 30909d4f native container clicks and 3a7118c5 player/ground checkpoint;
earlier d47c502e common-operation checkpoint and storage3572c87a.
Implementation clean after shared personal/meal/shipment death-drop handoff; none deployed.
Pack /home/rd/proj/minecraft tracked clean, preexisting .f0v-baseline/ preserve.
Governance other WIP preserve. Release /home/rd/proj/pm-r192-release.2FdYbP/source/pale-mirror
still a856dbca. Live R212 unchanged, no R213 deploy/reset/livecheck.
Runtime /home/rd/far-frontier-server, far-frontier-v3-live.service,
world frontier-v3-r204-r22-20261020 seed125/r22. R212 identity in archived ledger.
Both graphical clients stopped; native tests use disposable GameTest worlds.
BuildJava21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2.
RuntimeJava22 /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java.

## Implemented, not deployed
Bounded64-section LRU/min8,512decoded-row cache, lazy live BLOCKS tables,
conservative durable query summaries, local mutation/pressure work; existing WAL.
47focused storage/recovery PASS; build/r213-storage-gates.log.
Common typed native operations: exact participants, durable prepare, one attempt,
co-saved receipts, separate native durability and canonical owner confirmation,
positive compressed retirement intervals, no TTL/replay by matching counts.
Rejected commands release absent pins; accepted canonical receipts stay pinned
until durable owner closure. Family-local receipt outbox for projection owner.
Native terrain/BE/entity/empty entity-column actual write+sync bridges; removal
receipts preserve old incarnation and require absence in actual serialized image.
Reuses existing body save observer, not a parallel persistence engine.
Wired: meals, bakery/stations, extraction, expedition supplies/replenishment,
farmer work/delivery, shipment transfers, field growth projection.
Field growth batches disjoint operations (two force groups), field format20
requires deliberate fresh-world deployment.
Single/double player edits share domain accounting and same canonical closure.
Removed unsafe item restoration from absent player save marker. Exact ingress
migrated; count-inferred external observers NOT migrated.

## Latest evidence
r213-native-entity-retirement.log native42 PASS59s.
r213-integrated-followup.log focused operation/recovery+harvest, guardrails PASS23s.
Old harvest helpers omitted WorkSuspended labour-clock settlement; fixed helpers.
r213-projection-native.log unit18PASS/native41of43; wrong projection/work intent
fixed separately (workIntent remains strict).
r213-growth-player-followup2.log native17/17PASS; Gradle failed unrelated test
compilation subsequently fixed.
r213-player-closure2.log domain4PASS10s via registered planner/reducer.
r213-player-safety.log focused local receipts/player safety + guardrails PASS12s.
r213-player-native.log native player/container7/7PASS30s.
r213-confirmation-pin-pressure.log focused owner-confirmation PASS11s.
Native batch assertion checks two force groups and no replay after partial throw.
Checkpoint not release: no full native lifecycle/client/OS-crash or R213perf claim.
Do not deploy partial integration; goal not complete.

## Current next work
Oct21 continuation: PlayerDataStorage actual file read+force adapter implemented.
Separate player marker bag; actual save image with nonempty cursor omits receipts,
without erasing runtime obligations or forcing inventory/menu changes. File and
directory force + exact UUID/lifetime receipt validation, not saving-event proof.
GroundPlayerPickup now common PLAYER + ENTITIES(partial) / ENTITY_COLUMN(last item)
native effect + canonical confirmation. Handoffs format6 table6 exact operation
links for owner-retirement crash cut. Removed ground pickup recovery by matching
counts. Current applied proofs/canonical receipts do not claim all mixed-save
dispositions solved. build/r213-ground-player-followup2.log native9 PASS32s;
unit resource-handoff2 + player-file1 PASS in r213-ground-player-native.log.
Initial native fixture wrongly expected Inventory.add=true after partial insertion;
actual Vanilla returns last loop result false; test corrected, behavior unchanged.
Container single-member payload codec still required two: fixed and roundtrip
covered; r213-player-closure-codec.log domain4 + guardrails PASS14s.

Committed container callback: redirect actual AbstractContainerMenu.doClick after
admission, common operation over all physical member containers + PLAYER.
Captures full typed outcome DURING callback into owner WAL before native markers;
recovery never reclassifies by current counts. Exact ingress in same compound
domain command as resource accounting + all container fence closure; individual
exact-item accounting/disruption policy reused. Payload format2; clicks format4.
Local no-op owner outbox shares existing LocalOperationReceipts, no domain revision
or lease release. Removed old separate exact-ingress submit/recovery and old
count-comparison CompositeClickExecutor; obsolete helper/observe methods and
per-member duplicate after fields/test helpers removed. One transaction outcome.
build/r213-click-operation-compile.log domain5 + main/pilot compile PASS15s.
build/r213-click-native-common.log native9 and unit20 PASS32s.
build/r213-click-noop-and-closure.log native9 + domain5 + unit20 + guardrails
PASS33s, includes actual no-op preserving acquired epoch. Final cleanup
compile/pilot/unit20+guardrails PASS12s build/r213-click-cleanup.log.
No release or live client claim. Pack freshly checked tracked clean.

Ground destruction now replaces admitted Entity.setRemoved with exactly one
native callback under common GROUND_DESTRUCTION operation and ENTITY_COLUMN
receipt. Exact UUID reentry guard, not a second removal engine. Removed old
TAIL/absent-entity confirmation. GroundLossOperation shares common owner link,
confirmation and retirement with player pickup; producer supplies typed protocol
and recovery ports. No count/absence-based replay or retirement. GroundDestroyed
requires durable canonical commit. Resource-handoff schema remains6 (explicit
compatible protocol validation extended). Native player-storage10/10 PASS30s
including actual destruction, unload exclusion, missing-proof negative;
build/r213-ground-destruction-native.log. Compile/unit/guardrails PASS12s
r213-ground-destruction-compile.log; link recovery/wrong-protocol unit2 PASS8s
r213-ground-loss-recovery.log. Server shutdown saved all dimensions normally.
Actual MC1.21.1 Entity.setRemoved3473, ItemEntity.merge275-290 inspected via
pm-engine-source/ModLens; no live runtime/client claim.

Ground merge now wraps the actual private native merge via static @Invoker,
exact source UUID reentry guard; source ENTITY_COLUMN + destination ENTITIES.
NativeHandoffOperation retains exact owner operation links before effect, APPLIED
before canonical confirmation, and positive retirement/cancellation cuts. Common
ParticipantLookup resolves only declared native medium/address/incarnation without
chunk forcing; pickup/destruction recovery now reuse it. Resource-handoff format7
table7 handoffOperations (prepared/applied link), validated unique ticket and owner
witness; old format rejected. FungibleHandoff canonical command forced durable.
ContainerDrops native-linked branch delegates common handoff; old container drops,
location observation and attached death are NOT migrated yet.
Native merge first run found a real integration ordering defect: common prepare
was dirty when applyBatch pruned markers. Force common prepare after owner witness
before applying; this also removes secondary click failures. r213-ground-merge-
followup.log native11 PASS29s including cancellation-before-owner-retire cut,
actual private Vanilla merge, exact/click/player cases. Shutdown saved normally.
r213-ground-merge-final-focused.log unit resource-handoff/physicalStores+guardrails
PASS12s. Final unique native-owner link validation unit run:
build/r213-native-handoff-link-closure.log unit2 + compilation PASS9s.
Earlier recovery compile failed ambiguous JUnit/NBT Tag import; qualified NBT Tag.
No need repeat unchanged native slice for the final duplicate-link validation.

Inventory drops migrated in650d423d. Engine LevelChunk.setBlockState confirms block
already changed before onRemove, but old BE is still present. Vanilla Containers
splits before addFreshEntity; wrapping spawn alone was too late. New drop adapter
runs Vanilla split/randomization on a PRIVATE stack, captures detached ItemEntities,
declares source + each exact entity BIRTH port, forces plan/common intent, then
empties original and inserts planned drops. Receipt travels with every dropped
entity; an initial column-only proof was insufficient after later chunk crossing.
PhysicalInventoryTransfersObserved is one bounded COMMAND, expanding existing
resource/exact owner events in one atomic canonical transaction (not a composite
event hiding nested diagnostic consequences). Pure preview never publishes.
Resource-handoff format8/table8 containerDrops links exact plan/native receipt;
removed table5 exactDrops and old count/tag-based exact-drop reconciliation.
Pending fragments cannot merge/pickup/disappear before confirmation. Container
effect fence covers exact-only pending drops as well. Cancellation cut uses only
positive common retirement, never a matching empty source/destination count.
AttachedStorageDeathResources now only captures admission/fatality ordering and
delegates managed slots to the SAME operation; removed custom WorldCarrier/tag/
count-recovery implementation. Full native fatality still needs scoped verification;
current native result covers fixed inventory drop, not complete donkey death.
Initial registry omission exposed by tests: diagnostic and codec ownership both
needed explicit command registration. Fixed without weakening registry. Initial
catalog1002line guard fixed by retaining existing PHYSICAL events and adding command
in physicalCommands/codec ownership, not raising limit. Domain batch ordinary+bad
second-fragment/codec check PASS, unit handoff2 and body lifetime PASS; guardrails
19 PASS13s build/r213-inventory-drop-integration.log (domain reused unchanged pass).
Native12/12 PASS34s build/r213-container-drop-closure.log; additional no-marker /
cancel-before-owner-retirement negative PASS12/12 build/r213-container-drop-recovery.log.
All dimensions saved normally. Final monotonic native-link/slot bound compile+unit2
PASS9s build/r213-drop-final-link.log. No live deployment/client/perf claim.
Important remaining boundary: native onRemove is after the terrain block write.
Drop admission/backpressure currently fails visibly, never silently skips loot;
the outer player/world block mutation still needs its common operation boundary
and explicit mixed-save disposition. This checkpoint does not claim that seam
closed. Exact tool drop retains exact identity; unsupported splitting of a
multi-count exact stack rejects during detached planning, before the original
stack changes (active exact tools normally count1; no arbitrary exact-stack claim).

Carried-resource drops migrated in e4f6c1e7. UnitInventoryDeathResources,
ResidentMealDeathResources (portion disposition only), ShipmentDeathResources now
delegate one ENTITY_RESOURCE_DROP source-entity + birth-entity operation. Removed
their separate custom drop NBT tags and tag/count-based population reconciliation.
Each domain owner retains pre-loot/fatality/claim/outcome decisions. Generic adapter
does not inspect job phases. Existing ResourceHandoffLedger format9/table9 entityDrops
retains complete typed consequence before effect and APPLIED link before canonical
confirmation; validates monotonic identity, competing owners, bounds and canonical
NBT roundtrip. Native fragments are blocked until owner confirmation, not inferred
from source absence or current quantity. Meal/personal dispositions now require
durable canonical commit. Normal reconciliation uses the shared pending outbox.
Native13/13 PASS33s build/r213-entity-drop-followup.log; new targeted pre-loot
personal-inventory scenario exercises actual entity/pocket/drop + canonical death
and checks title/quantity/no repeated settlement/no-marker negative/cancel cut.
This is not a full LivingDeathEvent, player-client, process-restart or OS-crash claim.
Unit handoff3 + confirmation2 PASS; recovery tests cover declaration corruption and
phase regression. Final recovery guards: unit3 and architecture19 PASS in
r213-entity-drop-domain.log. That command's frontier test task was intentionally
stopped: '*GoodsTradeTest' accidentally selected long ConsolidatedGoodsTradeTest
(jcmd confirmed unrelated kernel simulation); no success claimed for cancelled task.
Replaced with exact class/method selection: domain6 PASS8s in
r213-entity-drop-owner-closure.log. Initial native compile failed only two wrong
fixture import namespaces, corrected before the passing native run.
Pack freshly checked tracked clean; .f0v-baseline/ preserved. R212 unchanged.

Next concrete death gaps: ResidentMealDeathResources.prepareEffect still infers
TAKE/CONSUME from counts and directly submits its retired consequence, bypassing
the already migrated MEAL_TAKE/MEAL_CONSUME envelope and owner closure. Extract
the SAME declaration construction from ResidentMealPhysicalEffect, use actual
operation evidence and submitRecovery for an exact fatality outcome; do not
invent a second operation for an already attempted effect. ExpeditionTransferDeathResources
similarly stamps pmv3_expedition_retired_transfer_v1 after count observations while
normal expedition transfer now uses common operations. Exact-held equipment/service
hooks remain separate; preserve inactive feature boundaries, trace active callers.
Retention/recovery audit also must address that handoff/container/entity owner
outboxes currently retire after canonical acceptance even if native participants
have not all saved. Common operation itself remains until native durability, but
mixed-save disposition may need retained typed owner outcome/preimage, not merely
its fingerprint. Do not claim native durability or solve this by blocking all
items until the next ordinary autosave; separate pending-effect admission from
retained recovery history. Inspect actual save cuts and owner needs first.

Next source audit: FungibleResourceObservationExecutor still scans matching nearby
hopper/item/player counts in observeOneExternalDeparture / observeOneWorldPickup /
observeOneWorldContainerDeparture. Replacing these requires actual native callbacks,
not just deleting promised active behavior. GroundResourcePlayerWithdrawal already
exits managed stock (same as container clicks); WorldCarrier observer still tracks
player custody separately. Trace retained active producers before removing it.
Attached storage no longer produces WorldCarrier; active personal/meal/shipment
death drops now use the common operation above. Their pending-effect fatality
paths still need the same exact native evidence as ordinary effects. Existing
inactive hive exact-item observer is outside active-v3 breadth;
do not accidentally expand the hive feature. Canonical WorldCarrier also has
ExactInventory.releaseCargoToWorldCarrier and FungibleResourceLedger death-release
callers; inspect active call chains rather than guessing from the type name.

NEXT remaining: old count-inferred WorldCarrier/minecart/player observers and
other body death drop owners; external field
changes and bootstrap; common body admission/departure; mixed-save dispositions.
Container and player migration must be reviewed on actual causal callbacks,
including unsupported external changes; no full integration/deploy claim.

Prior boundary notes (some now implemented above):
Player persistence and real interaction wrapper. MC1.21.1/NeoForge21.1.248
PlayerDataStorage.save writes temp + safeReplaceFile (void), fires event, catches
errors. Event/return is not durability. Cursor is not normal saved inventory.
NeoForgeData holds persistent NBT. ServerPlayer.restoreFrom only copies
PERSISTED_NBT_TAG; inspect before setting death/copy policy.
GroundPlayerPickup/Destruction and container clicks have been migrated above.
FungibleResourceObservationExecutor guesses WorldCarrier/minecart -> player by
counts. Personal/meal/shipment death drops still create WorldCarrier: cannot simply
remove observer without causal replacement. Attached storage uses container drops.
No invented player restoration.
Remaining: body admission/departure common envelope; field/player/world-change/
bootstrap paths; mixed-save owner dispositions; capacity/retirement audit;
clean release/deploy fresh world; scoped HOT/COLD/restart/perf verification.
EntityStorage saveAll drains native mailbox, not arbitrary server.execute queue.
Read pm-engine-source for engine seams; ModLens snapshot exported31d2b1d1 is
dependency source only. Skills AGENTS/execution/release/engine retained read.
