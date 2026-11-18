# Player information and deposited equipment

User scope: restore building/settlement/resident information and investigate the
three iron swords in authored chest3480,67,2804. Direct assignment; full migration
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

Implementation exists; final coherent compile/style and native UI + packet deposit
-> actual ordinary guard appointment/acquisition are pending. No new deployment
or player-visible completion is claimed yet. MAIN remains previous d6 artifact
and natural-behaviour-seed140-20261118. Full baseline guardrails/check remains
red on previously documented obsolete tests/scanners/size ceilings.
