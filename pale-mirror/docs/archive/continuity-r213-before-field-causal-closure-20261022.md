# Continuity Ledger

## Goal and authority
R213 ACTIVE: storage points 1–4 plus unified Minecraft operation integration,
verification, commit and deploy. Main alone; no subagents. No automatic push.
Plan: docs/frontier-v3-storage-operation-integration.md.
No partial R213 deploy or full crash/release acceptance claim.
Prior implementation/evidence: docs/archive/continuity-r213-before-aftermath-context-20261021.md
and its linked archives. Those are history, not another active ledger.

## Checkouts and live
Implementation /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror,
branch feat/baker-carry-orders-20260926, HEAD 34f41c06, clean checkpoint.
Git root parent; tracked prefix pale-mirror/. Preserve histories.
Previous private checkpoints: 788f4325, 924b44bf, eaef3a21, 7cfc000d,
cbc63a1d, fb54087f, e8d5c080, e4f6c1e7, 650d423d, 01a18285,
38ebd65d, 30909d4f, 3a7118c5, d47c502e, 3572c87a.
None pushed/deployed. Governance has unrelated WIP; preserve.
Pack /home/rd/proj/minecraft tracked clean; preexisting .f0v-baseline/ preserve.
Live R212 unchanged: /home/rd/far-frontier-server, service
far-frontier-v3-live.service, world frontier-v3-r204-r22-20261020 seed125/r22.
Release /home/rd/proj/pm-r192-release.2FdYbP/source/pale-mirror still a856dbca.
Artifact identity archived; no fresh live check this turn. Clients off.
Build Java21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2.
Runtime Java22 /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java.
Focused hand-aftermath checks finished; no live change.

## Implemented, undeployed
- Bounded 64-section LRU/min8, 512 decoded rows, lazy live BLOCKS, durable
  conservative summaries, local mutation/pressure; existing WAL, no second store.
- Typed common operations: exact owner/key/native medium/address/incarnation,
  durable prepare, single attempt, co-saved receipts, independent canonical and
  native durability, positive compressed retirement. Historical APPLIED is NOT
  current native evidence after restart. Positive cancellation distinct from
  ambiguous PREPARED. No count-based replay, fake loss or player restoration.
- Actual terrain/BE/entity/entity-column/player save/read/force bridges.
  Normal meals, bakery/stations, extraction, farmer work/delivery, shipments,
  expedition supplies/replenishment and growth projection use common protocol.
  Body admission uses same coordinator plus family-local actor-row outbox and
  operation-specific asynchronous force receipts. Actual addFreshEntity(false)
  supports positive rollback; absence after restart does not.
- Actual doClick, Inventory.add pickup, ItemEntity merge/destruction,
  container split/drop, NeoForge hopper extract/insert and container-item pickup.
  Exact/fungible custody closures retained before effect. External hopper
  destruction/player edits and unknown capability layouts still need audit.
- Body fatality at actual LivingEntity.dead write, AFTER cancellable event and
  duplicate-death guard, BEFORE loot. Departure is ENTITY_SNAPSHOT observation
  of exact saved image/read/residence proof, not a fake unload mutation.
- ResourceHandoffIndex derives reference counts for ordinary entity/account/
  slot/container/exclusive queries, rebuilt from witnesses; no saved second
  authority. Recovery listing/sorting remains explicit.
- Exact held drops use shared ENTITY_RESOURCE_DROP, native insertion before
  clearing source, endpoint validation after callbacks, real native refusal
  preserves original hand/custody. Pending drops cannot become fictional loss.

## Retained aftermath: 4f39af44, 24350251, 75bf6fc0, d92bb028
OwnerCommand now explicitly declares AUTOMATIC vs EXPLICIT_OWNER closure and
immutable bounded opaque context (256KiB each, 16MiB total retained context).
Operation journal format5, fresh-world-only; receiptformat2/native-marker1.
Canonical acceptance and native save cannot close an EXPLICIT_OWNER operation
until its owner acknowledges aftermath. Accepted canonical receipt stays pinned,
including startup recovery. Replacement preserves closure/context and now marks
its operation write dirty for the async force fence.

Fatality stores pre-loot slot + attached-container snapshots in that same outbox,
not a world backup or restore permission. BodyResourceSnapshot uses actual
ItemStack serialization, immutable copies, strict schema. Registered resource
owners provide explicit recovery and completion capabilities (no permissive
constructor defaults). Personal inventory, settled meal portions, shipment held
cargo and attached storage reuse their normal shared drop path from the snapshot.
Normal removal/cleanRetired cannot discard a corpse with open fatality aftermath.
Body completion validates exact body/operation; unresolved owner list uses the
existing bounded diagnostic suppression. Normal unresolved death throws visibly;
no silent frozen success. This is preservation, NOT full recovery completion.

24350251: conditional child aftermath retained BEFORE fatality, snapshot format2.
Durable cancellationParents consumes only a positive unused child permit; actual
parent native proof unlocks cancellation. Child's living command stays unchanged.
Parent cannot retire outstanding children. Meal/expedition use this common gate.
Historical APPLIED alone never unlocks it; unknown outcome remains unresolved.

75bf6fc0: mining owns retired effects/tool/job closure via registered capability.
Positive applied effect settles ordinary custody without selecting another block;
unused effect clears only its pending step. Generic inventory disposition rejects
existing pending-owner fences. Personal cargo drop precedes exact mining tool
drop and job/UAE retirement. Job cannot retire with pending effect or resources.
The general equipment hook remains weapons-only; mining selects its declared tool,
not item kind. Unexplained absent/substituted tool remains unresolved (not fictional
loss); farmer/bakery claimed cargo still needs work.

d92bb028: shipment pending load/unload uses common conditional aftermath, exact
retired effect reducers and existing resource/title accounting. Unused effects
clear their pending step; uncollected dead carriers release the allocation without
stock destruction. Completion also checks retained hand cargo, not only pending.
ActorResourceTransferComposition/ActorItemCustody now expose explicit retired
observation with exact body/execution, including container/ground adapters. No new
work permission; ordinary attachment and conflict fences unchanged. Dead attached
storage keeps its bound layout after endpoint settlement until its owner drops
contents; releasing it like a living container would lose the drop preimage.
Full native death/partial-reception/group/attachment retirement remains to verify.

db2e5135: bakery hand effects capture the common conditional aftermath before
death. Retired observations settle existing transfers, never move a dead worker.
BakeryDeathSettled atomically closes job/UAE/scene/payment obligations after
positive cargo disposition. Station abandonment releases only allocations,
preserving real input/output and spent heat; carried stock uses the common native
drop and exact/fungible custody accounting. Pending work fences generic inventory
disposal. Completion cannot discard a body with a retained bakery job. Station
availability wake now also handles actual job removal, checking successor state.
No worker-phase logic added to the common operation/body owners.

ba8bf52f: farmer harvest-cell aftermath + carried-yield death settlement wired.
The family callback now pauses only the dead worker; neither the whole field nor
the shared strategic task becomes CONFLICT/BLOCKED. Dead COLD continuations are
consumed before storage selection. Retired applied cell accounting shares normal
yield/custody but retains the same slot until owner retirement; no next work or
body resurrection. Positively unused cancellation clears only that pending cell.
Native harvest captures the same FIELD_WORK declaration and common conditional
gate; actual native proof authorizes the shared family witness confirmation.
HarvestDeathSettled atomically abandons only this job/intent/fence/scene/UAE after
acceptance and actual held-yield drop through ENTITY_RESOURCE_DROP. Stock/title
preserved, no fictional successful delivery/lineage. Family inventory fence and
body completion retain unresolved work. Native unused-witness cancellation uses
the positive common cancellation/owner-close evidence and retained parent context.
Resource-site command declarations moved next to their module (same closed
registry validation), avoiding further growth of the 1000-line central catalog.
Pending depot delivery, hand projection and terrain-only sow/till remain explicit
holds, NOT completed adoption. Do not deploy this partial R213 state.

3d0d9728: active COLD hand projection now uses FIELD_HAND_PROJECTION
and common confirmation instead of direct setOffhand + later kind/count command.
The family witness persists MATERIALIZE_COLD vs BIND_RETAINED with stable tags;
missing/unknown mode is rejected, never inferred during recovery. Retained carry
may only bind existing native proof, not create a replacement. External removal
after application cannot reissue stock. Canonical hand binding is now explicitly
durable-before-effect. Existing exact canonical binding closes a leftover family
witness; normal operation recovery closes its retained command independently.
Ordinary/deferred field delivery now uses PhysicalContainer and its registered
inventory/persistence port, no direct activeChest/ChestBlockEntity dependency.
This is ordinary-path adoption; pending death delivery/projection remains below.

## Evidence
build/r213-aftermath-final-static.log: 31 unit tests (OperationConfirmation7,
OperationLedger7, ActorBodyLifetime11, ActorCarrierComposition6) plus guardrails
and architecture19 PASS14s. Covers accepted-but-open owner across journal
recovery, immutable context, no duplicate canonical consequence, oldformat rejection.
Carrier architecture expectations deliberately updated for body integration's
insertion consume and commitDeath (removed observeDeath); no bypass exemption.
build/r213-aftermath-personal-native.log: player-storage 17 native PASS31s,
includes normal and serialized pre-loot-image personal drop plus real player
pickup, no count-based duplicate. Component fixture, not process crash acceptance.
build/r213-aftermath-boundary-final.log: body-lifetime24 native PASS; overall
build was FAILED solely by stale architecture test, corrected in static run.
No repeat native run needed for that test-only update or final context byte budget
and completion identity guard. Those final guards compiled/static checked.
Initial attempted slice player-withdrawal was invalid (Gradle still returned
success while Minecraft refused startup); corrected to player-storage. Do not
count the failed launch as evidence. Economy task forces economy slice.
Prior focused receipts in archive. No OS/process crash, full release or TPS claim.

New evidence: r213-conditional-aftermath-final.log 18 focused tests PASS17s;
actual ledger journal reopen covers conditional gate and unchanged living command.
r213-extraction-death-static.log 53 Java tests plus guardrails and architecture19
PASS21s. Final r213-extraction-death-command.log mining3 PASS13s, applied retired
block tested through real canonical command composition (modeled domain facts,
not native proof). r213-extraction-inventory-native.log player-storage17 native
PASS32s; regression of common drop/pickup, not mining-specific crash acceptance.

r213-shipment-final-static.log: 29 focused Java tests (GoodsTrade25,
ShipmentDeathEffects1 with pickup/unload applied/unused branches, GroundResource3)
plus guardrails/architecture19 PASS13s. Real command planner/reducers and snapshot
roundtrip, modeled native facts. GoodsTrade mobile pickup fixture additionally
checks dead carrier outcomes and retained native attachment bindings. Earlier
failure identified observed custody incorrectly requiring a living attachment;
fixed via explicit common retired-observation API, not a permissive bypass.
r213-shipment-retired-custody.log compiled NeoForge after final production change
PASS22s; last change only tests. A broad '*GoodsTradeTest' accidentally selected
ConsolidatedGoodsTradeTest long scenario; stopped identified worker, reran exact
FQNs. Do not count interrupted r213-shipment-aftermath-unit.log as acceptance.
No live changes, new native shipment/crash acceptance or performance claim.

r213-bakery-death-final-static.log: 32 Java tests (HOT4/COLD10 bakery, station3,
architecture15) plus guardrails/architecture-debt19 PASS24s, NeoForge/pilot/test
compilation. Existing HOT vertical fixture branches before/after all four hand
transfers, then terminal death settlement, preserving stock/title and roundtrips.
Modeled domain facts/real command composition, not native/process-crash evidence.
r213-bakery-carrier-composition.log: native adapter Java registry6 PASS9s.
No runtime client/server change. Legacy exact station-only pending recipe remains
unresolved, not treated as a body-dependent unused transfer. Also audit bakery's
recomputed operation epochs across an already-DRAINING lease (pending record only
retains phase/lease/slot); no fresh acceptance of that boundary is claimed.

build/r213-harvest-death-verified.log: 42 Java tests (retired field1 with applied/
unused + terminal disposition branches, concurrent field3, live reconciliation8,
progress3, native witness value21, carrier composition6), guardrails and
architecture-debt19 PASS17s; native/pilot/test compilation. Domain facts and NBT
roundtrip, not native fatality/process-crash acceptance. Field callback verifies
three workers' shared task and untouched peer intents; replay rejected, stock
preserved on ground, unresolved acceptance blocks retirement. Earlier failures
were wrong codec group, duplicate BLOCKED task transition (fixed by preserving
shared task), style/central catalog line cap; final checks passed. Native work
confirmation was factored and reused, not copied into death code.

## Next concrete work
7cf0370e: retired farmer delivery now shares the ordinary native declaration,
participants and receipt; positive applied outcome atomically transfers exact
cargo and retires only the dead worker's job/UAE/intent/scene. It does not require
arrival or select another cell. Positively unused cancellation preserves stock
for the actual held-yield drop. Exact closed/prunable common outcome retires the
family delivery witness. Source/container epochs and whole-container image are
validated; no counterfeit loss or duplicate drop. Focused delivery9 + architecture
and guardrails passed (r213-retired-field-delivery.log); native adapter21 passed
(r213-retired-delivery-native-compile.log); final native compile PASS6s
(r213-delivery-final-compile.log). Domain fixtures, NOT native fatality/crash proof.

34f41c06: pending hand projection shares stock binding with an explicit retired
observation. Before fatality's pre-loot snapshot it finishes only the retained
canonical-carry projection through its existing common operation, never a new
harvest action or restored missing applied stack. Already-carried admitted stock
may be bound from its exact carry proof, independently of a closed former scene
or a sibling's pending field-writer slot. The body-owned inventory, exact work
identity/account/quantity and retained native proof are the authority; no fake
scene or additional native cargo is created. A positive child outcome binds the
dead worker's existing stock for ordinary drop, without resuming work.
build/r213-retired-hand-final-static.log: 10 Java tests, guardrails and architecture19
PASS14s, native/pilot/test compilation. build/r213-retired-hand-final-native.log:
9 Java reconciliation tests (including closed-scene binding) + field-turns18 native
PASS37s. Same native fixture now checks absent-marker refusal, retained original
ticket, aftermath NBT roundtrip and refusal after physical removal in both modes.
Component proof, not actual full fatality/process crash. Final capture identity/
pending-work guards compile PASS6s (r213-retired-hand-final-compile.log); no fresh
native run for those guards. Initial style-only long-line failure corrected.

Latest evidence: build/r213-field-hand-verified.log passes 35 Java tests
(field custody6, release barrier3, reconciliation8, harvest process18), guardrails
and architecture-debt19 in 19s. build/r213-field-hand-native-fixed.log passes
18 field-turns native tests in 37s, including both hand modes, repeat observation,
post-application removal and fresh retained-binding refusal for absent cargo.
Native component setup uses an admitted resident with declared offhand stock,
not a full farmer cycle or process crash. Initial native run failed only on a
new fixture's uppercase WorldId; corrected, not counted as passing evidence.
Both runs compile the common-container delivery migration. No new live check.
All tool/build sessions finished; source clean, pack tracked clean with its
preexisting .f0v-baseline/. Governance plan/ledger updated, unrelated WIP preserved.

1. Complete durable owner-specific aftermath:
   - Farmer core death/cell/cargo (ba8bf52f), delivery (7cf0370e) and hand projection
     (34f41c06) are wired. Remaining: terrain-only till/sow and connected native
     fatality/restart acceptance. Do not repeat another helper-by-helper matrix.
     FieldWorkOperation has entity+terrain ports for harvest, terrain-only for
     till/sow. Do not invent an entity participant to bypass the conditional gate.
     Concrete till/sow gaps: ResourceSiteHarvestReconciliation.ownedPending only
     recognizes a handEffect; FieldWorkOperation.deathEffect builds from it;
     ResourceFieldWitness.cancelUnusedWork also unconditionally requires hand.
     Domain retired progress already supports non-yield outcomes with unchanged
     observed hand. OperationLedger.validateCancellation additionally demands a
     shared native participant with the parent. Evaluate an explicit general causal
     dependency for disjoint media rather than fake entity ports; retain original
     unused-permit exclusion, immutable parent context, positive native parent
     outcome, no cycles/nesting and no replay after restart. This is a proposed
     next implementation seam, NOT a changed ledger contract yet.
   - Bakery ordinary fungible death branch now wired. Native fatality/recovery,
     exact station-only legacy recipe and frozen prepared epochs remain to audit.
   - Mining unexplained tool loss needs explicit atomic family closure if
     supported; never delete referenced exact item and leave dangling job.
     Inactive medical/combat/hive remain fenced, no feature expansion.
   - Shipment conditional endpoints now wired. Check actual native ground/mobile
     death and partial reception recovery; unit coverage is not those claims.
     Attached asset/container retirement still needs full lifecycle review;
     snapshot alone doesn't discharge these.
2. External parent terrain/block mutation: container onRemove occurs AFTER
   terrain write. FieldBlockWriteMixin currently only native geometry/owner
   observation before/after. Integrate outer resource-bearing mutation without
   wrapping every bootstrap block or inventing APPLIED.
   ExtractionExternalChanges cancellation already uses same EXTRACTION_BLOCK
   declaration + positive unused permission. Read-only field observation must
   not become a fictitious action.
3. Finish active producer/retention/full-scan audit. Resource handoff normal
   queries indexed; exact item legacy scans and external hopper boundaries
   remain. Shared writer coalesces per journal: submission order is NOT atomic
   cross-file publication. No per-animation transaction.
4. Old pilot scenarios disposable-f03-fungible-player-abrupt and
   disposable-f05-fenced-player-canonical-first-abrupt still describe removed
   Player custody. Update/retire before formal acceptance. Crash hook already
   targets GroundPlayerPickup.add/GroundResourcePlayerWithdrawal.
5. Applicable release gates, clean-ref build/verifyPackagedJar, read server-ops
   skill before deploy, exact fresh-schema-world reset/deploy, checksum/fresh
   startup/no quarantine, scoped HOT/COLD/restart/performance checks.

Skills/protocol retained: pm-engine-source, pm-release-verification + gate matrix,
engineering-agent-protocol and execution-semantics. Server-ops NOT yet read.
Engine snapshot31d2b1d1, MC1.21.1/NeoForge21.1.248; exact native ordering in archive.
