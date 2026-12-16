# Native physical admission without aggregate adapters

b5f8d5107 removes four classes: WorldActuationSource, ActorCarryProjection,
ResidentMealHandProjection and ResidentMealItems (all FrontierV3-prefixed).
Current source, Serena references and refreshed Codebase Memory trace confirm the
world-actuation adapter is referenced only by two uncalled aggregate convenience
methods. Live Guard/ActivityNavigation/Courtesy use independently owned Read/Source.
Those live sources and their physical declaration/envelope/fencing remain.

The aggregate carry witness pmv3_carried_resource_witness had no runtime publisher
or reader: its sole external caller was one pilot test. The current body stock
owner used only its Minecraft stack translation. That small unchanged calculation
now belongs privately to OwnedBodyStock. Old aggregate carry/witness, meal-hand
projection and item translation shell disappear; current physical stock quantities,
per-account bindings, exact body hand/pocket departure, pending-operation gating
and duplicate-slot refusal remain. No persistent state or world file is removed.
No new compatibility layer or receipt replaces the unused one.

ActorExactItemProjection retains prepareOwned and private-body/foreign-hand checks;
its two aggregate/test-only prepareNew overloads disappear. The native worn-tool
test now builds a valid current ExactEquipmentState and uses real prepareOwned.
It verifies item identity/condition, exact native owner address, foreign actor
refusal, matching repeat, actual entity save/reload and foreign-hand preservation.
The old global-carry receipt pilot is DELETE; its obsolete receipt protocol has
no current contract. The existing native pocket test KEEP protects actual TAKE
once, addressed pocket persistence, independent work hands, occupied destination
refusal and destination-first/source-release recovery.

Related T4: SupplyValuationReadTest's three cache identity/whole-aggregate recovery
scenarios DELETE. Static FieldSupplyCapacity.quote is a real OwnedManufacturing
consumer and remains. Current mineral capacity uses owned living worker profiles,
not the former SupplyLabourCapacity/global actor map. Useful source invalidation
is covered by MiningProductionContractTest/OwnedMiningSourceSelectionTest and
current OwnedProductionDemand tests, not old assertSame cache obligations.

Four StationEquipmentWorkerTest methods retire: repair/manufacture MERGE into
ProductionStationOwnerTest's current exact repair/birth/recovery cases and
ColdEquipmentUseTest's exact pickup/return protocol; direct relocation of a
reserved repair target DELETE because current menu admission forbids it; old
AmbientLease stationary worker admission DELETE in favor of current body admission.
One hungry repair-worker test deliberately remains PENDING. Current ordinary
traveller meal coverage does not prove yielding while an unfinished repair target
is retained. Resolve the current contract/composition before dropping that check;
EquipmentWorkFixture remains its consumer. Independent reviewer confirmed this
mapping; no new product-defect claim based on the unresolved yield premise.

Net Java change25added/482deleted=−457LOC in11files;five files removed. Initial
focused run77executions:76PASS/1SKIP (database configuration absent). Re-run of
ColdEquipmentUseTest on existing disposable PostgreSQL:3PASS0SKIP4s. Final saved
scope combines69Frontier+5actuation+3cold=77PASS0SKIP,40s+4s. No overall main green
claim. Three architecture guards PASS. Native worn-tool1PASS243.4ms/24s and
pocket/transfer1PASS270.3ms/25s,normal saves/JVM exit. Initial fixture errors
(wrong enum names; omitted required controller) retained in raw logs; corrected
fixture uses actual EXACT_CUSTODY/CULTIVATION controller/FIELD_HARVEST contract.
No production validation changed. Current native tests assert physical effects,
not merely fixture preparation.

Clean paired artifacts PASS. Recursive23JARs contain0/859 actual retired types;
Rust library unchanged. Raw implementation build/test-cleanup-20261215/:
t6-owned-native-hand-*,t6-current-pocket-work-cargo.log,
t6-owned-production-and-actuation.log,t6-current-equipment-journal.log,
t6-native-aggregate-final-results/,t6-native-aggregate-artifact-proof.json.

Delivered and fresh runtime verified; source b5f8d510710f55e7d0f77d386476cc39adc8da6a,
tree ef78907b9291a6d8a93cd55c69b711a4b14cb1cf. Main SHA256
f7de6b587a6799b018f9b4332fa81efbc694936b3d67fdc5291eae1cf69825f8.

Actual Java2417102/wrapper2417077, Temurin22/CWD verified; process
69f1d301-ad9a-4fbe-a7f4-f0a7451c5132, same world namespace. Ordinary compatible
--resume-clean retained previous saved state. Fresh330/330+12/12REGISTERED,
0failed/conflicted at12445. Native RCON stop saved12450/surveys19/pending0,
all dimensions saved,actual JVM/ports exited. Test runtime now inactive.
This is startup/recovery/save proof,not a full gameplay claim. Pack tracked clean.
