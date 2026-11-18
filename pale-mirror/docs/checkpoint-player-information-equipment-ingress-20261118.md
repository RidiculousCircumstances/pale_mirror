# Player information and deposited equipment

User scope: restore building/settlement/resident information and investigate the
three iron swords in authored barrel3480,67,2804. Direct assignment; full migration
goal remains paused. No hive, companies, scheduler replacement or save compatibility.

## Transfer map and confirmed causes

Legacy cleanup fdf1deca4 removed PaleMirrorEvents calls to presentTownHall,
presentResident and presentObjectBoard and the object-board native publisher.
The client payload/card rendering and pure content survived. New path:
PaleMirrorEvents -> FrontierV3ServerLifecycle -> per-host PlayerInformation ->
current ResidentAuthority/Body, household, security, resources, stations, finance,
trade and cultivation publications -> existing context-card payload/client.
Building/field native TextDisplays use the retained physical board ledger and
entity-load fence, deterministic UUID and old rendering grammar. Existing native
interactive doors/containers retain their ordinary click. Empty-hand clicks on
residents, boards and actual claimed building fabric inspect information.

The restored projection does not reconstruct FrontierWorldState or use its
initial household/jobs/inventory as current facts. Pure placement and object
names are reused. Boards follow requested chunks with a retained cursor;
field-catalog refresh and publications use bounded portions. No spectator-only
demand, automatic loading or authority over economic decisions is introduced.

RCON on the exact deployed world read3ordinary minecraft:iron_sword items in
slots0/1/2 at3480,67,2804, without exact-item owner or identity. Existing dynamic
owner creation only admitted ProducedEquipmentOrigin. Thus native inventory
existed but guard recruitment, which reads named exact resources, could not see
it. New shared path: requested loaded storage -> ObservedEquipment ingress ->
ObservedEquipmentOrigin -> generic AdmitEquipment in existing owner directory ->
PersistentExactEquipment -> existing resource/borrower/security publications ->
economic recruitment, reservation, ordinary movement and native acquisition.
No guard is assigned by ingress and no native stack is created. It supports
registered ordinary durable tools, preserving actual native damage/maxdamage;
unsupported custom components are left untouched rather than discarded.

Ingress is indexed by currently requested columns, not a sweep through unloaded
settlements. Independent cursors inspect bounded native slots under the existing
physical time budget. Actual stack receives complete identity and the current
Initialized creation witness before asynchronous registration. Existing exact
menu protocol fences moves while its owner opens. A returning pending witness
can retry the SAME declaration when the complete directory lacks that owner;
foreign world, original source/slot/condition or declaration mismatch does not
create an owner. Source header admission runs before source image classification;
a known pending creation defers that image. Acknowledgment removes witness and
pending marker, leaving ordinary custody/borrow/use/retirement to existing owners.
This is creation provenance in the joint world checkpoint, not a new effect WAL.

Observed origin uses own wire tag4 in current ExactEquipmentOwnerCodec FORMAT6;
no earlier-save migration. Recovery retains definition and current state through
the existing SQL directory discovery. New focused test covers a near-broken
item, exact reservation, snapshot recovery, repeated initialization and foreign
world-incarnation rejection. Initial main/pilot/style compiled; targeted
recovery test passed. Reviewer found the early pending-marker-without-owner edge;
the retained creation witness plus source-header continuation addresses it.

## Delivery status

Implementation is committed at280151724 +8750bb077. Focused recovery and the
literal authored barrel regression pass, together with connected main/pilot
compilation and style; clean packaged artifact verification passes. MAIN delivery
is complete (receipt below). The inherited full guardrails/check remains red on obsolete
removed-executor tests/scanners and architecture size ceilings; no formal release
or HUMAN acceptance is claimed.

## Exact user container discriminator

R113 clean280151724 fresh geographic bootstrap completed14:44:25UTC, then
registered59. New read-only container lookup returned unknown_container for
3480,67,2804. Layout identified the site as Stonefield/settlement2 forge, not
Northwatch. Current MAIN bounded1core/25loadedchunk diagnostic read the actual
block entity id minecraft:barrel; original three raw swords were already read.
Region stopped/drained0tickets/0bodies with savedtrace, no input or inventory edit.

Exact retained forge_5 content has barrel local9,2,8 and zones=empty.
AuthoredStoragePlan.connectedInventoryPorts filtered candidates by optional
BuildingStorageZones.at(...).isPresent(), removing all unzoned native inventories
before its real reachability check. This is a second connected cause beyond
missing exact-item ingress. Required correction admits all supported authored
inventories through existing connectivity/reach calculation; optional zones keep
their filter/priority and unannotated containers use existing default policy.

R113 stopped normally14:44:57UTC, all dimensions saved14:45:12,
quiescedpending0/JVMexit, joint capture stop-1795013113-edfd5ec3PASS. All8frozen
rootsmatch. No client launched and no UI/deposit/guard success claimed; source/
build freeze released. Next R114 must use fresh world/DB after this content-policy
change. New exact-barrel regression checks local9,2,8 against real forge_5 content.

The exact local9,2,8 barrel regression failed under the old zone filter
(forge-barrel-old-zone-regression-20261118.log, expected reachable port absent),
then passed after removing that admission filter. Connected main/pilot/style +
barrel and observed-item recovery checks PASS31s
(information-equipment-barrel-focused-20261118.log). SourcePhase was added to
existing read-only container diagnostics to wait for real HOT inventory admission
before the native player deposit, avoiding initial-endowment setup races.

## Native interaction, equipment and recovery evidence

R114 at8750bb077, normal geographic seed140, full pack/Java22, ordinary20TPS,
existing native pilot at20FPS. Correlated receipts:
`build/information-r114-20261118/evidence.json` and `armed-guards-observed.json`.
The player received three ordinary iron swords as arranged inputs, then moved
one per ordinary QUICK_MOVE packet into the exact user barrel. No economic
appointment, equipment custody or guard outcome was injected. Deposit finished
15:08:58UTC, all three observed equipment owners acknowledged at15:09:03, and
all three economically appointed guards actually held their own current exact
native weapon while ON_DUTY at15:10:48.193. Residents2-16,2-22,2-4. The source
catalogue had190 HOT sources and0 conflicts. The initial deposit manifest is
retained as FAILED solely on a later invalid camera approach to a miner; its
successful deposit/appointment and Hall evidence are not called a whole-run pass.

Town Hall board plus native empty-hand context-card interaction produced a
viewed readable frame. A separate short SAME-artifact restart run
61efe119-1a1b-4a1c-b7b4-e94e32bbbbc3 passed in full: an ordinary click on actual
resident2-4 Noel Wells displayed current GUARD/MOVING role, skills, attributes
and nourishment. All three native armed guards and duties recovered. This run
reused the settled sword outcome rather than injecting or replaying it.

Both completed runs released the diagnostic region with0 tickets and0 bodies
and saved activity traces. Final normal shutdown saved all dimensions, quiesced
pending0, exited and captured joint pointstop-1795015194-90c69b2f. All8 native
class/resource roots matched the retained candidate hashes. Task client and
private Xvfb were stopped. Earlier pre-client launch-permission failure and its
immediate-abort drain timeout remain separately retained, not a green cleanup
receipt or a proven general COLD handoff defect.

## MAIN adoption

Published the verified8750bb077 JAR through the pack publisher (181 indexed
files match), preserving the accepted Visuals artifact. Installed through the
pack server installer, with new natural world
`natural-information-seed140-20261118` and database
`pm_main_information_20261118`, seed140, Java22. Actual heap2G/6G, service
MemoryHigh8G/MemoryMax9G. The previous world/database remain intact.

The first player-excluded bootstrap registered59 resident owners, saved all
native dimensions and quiesced pending0. Joint pointstop-1795015543-a7034ad4
captured PASS. Exact original whitelist/ops/access were restored, then the same
artifact/world restarted through the ordinary before-start restore hook: PASS,
fresh Done/registered59, no new quarantine. The read-only pack deployment gate
passed. Final read-only inspection confirms the user's exact barrel is a
settlement2 source, current stock ready,0 source conflicts and no diagnostic HOT
region. No pilot, forced economic outcome or test swords remain on MAIN.

Receipt: `build/main-information-20261118/receipt.json`, with installer/publisher,
fresh startup and runtime records beside it. Address100.100.78.29:25565,
final invocatione003c86dfcab439b9ab9da89a02cbd65, native JavaPID3241120 at
observation. JAR SHA512:
`0f84ef98900e182f2181b660a2bfdd263dc51184c4b05f1016adc939e37efc13d3e2f66d702d28c50028e48d69e4cc06e29f314ab9973f822277fb6f0d864716`.

Source code is committed; the subsequent documentation-only commit records
these receipts without changing the verified artifact. No push. The outer pack
repository retains its previous dirty index.toml, pack.toml, deployment verifier
and .f0v-baseline; histories are separate and no broad staging was performed.
This is a scoped technical test deployment, not full migration completion or a
formal release/HUMAN acceptance. The inherited full-check limitation above
remains explicitly open. The new world starts without the old donated swords;
the player must place desired equipment into a settlement-owned container again.
