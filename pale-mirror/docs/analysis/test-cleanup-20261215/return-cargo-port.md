# Return port after personal food purchase — 17bf5fc30

Real current defect uncovered while reviewing remaining ExpeditionSupplyFlowTest.
A previously passing current regression now exposes it; baseline registry records
FIX_PRODUCT for that method. Original four-method global supply class remains
pending (47/103 fully-failing dispositions unchanged).

Native group planning957/1365 stores home from asset.homeStation or selectedPath.home
independently of pickup/receiving. SOURCE_DELIVERY resumes RETURNING after road
food. The completed purchase remains retained for exact spending/obligations;
TransportJob.allCargo includes its Carried permit. Native route Task.advance60
previously evaluated permit.receiving() while scanning every permit. If no primary
warehouse equals the home staging point, it reaches Carried and throws deliberately:
"carried receipt has no warehouse endpoint". The query was before the task's route
failure try/catch. No invariant requires home to equal a warehouse. Independent
read-only adviser confirmed native construction and continuation reachability.

TransportJob now provides the small immutable cargoAt(station) query consumed by
that native planner. It checks pickup for every permit, then receiving only for
Stored. Manifest order/first match and pickup priority stay the same. A Carried
permit still has its real pickup; it never gains a fabricated warehouse endpoint.
The completed purchase is not cleared, so cumulative spending/receipt lifetime
remain with their authoritative owner. No new mutable state, scheduler, abstraction
layer, legacy compatibility or wire field was introduced.

Existing returnFoodPurchase... case now uses a distinct home, real completed road
purchase and actual RETURNING phase after its already accepted warehouse delivery.
It asserts absent cargoAt(home) plus both positive primary ports and retains all
previous billable-receipt checks. Moving the original unsafe predicate unchanged
into that real runtime query reproduced the exact exception (RED); adding the
Stored discriminator resolves it. This tests the causal query on actual retained
job state; it is not native pathfinding or physical return acceptance.

28PASS/0FAIL/0SKIP in30s:10procurement+7transport+1group+10architecture.
Release compilation/pilot/packaging/architecture/isolationPASS16s. Same unchanged
native library;23recursiveJARs0of852 actual retired types. Installed source17bf5fc30,
sourceTree8c2fe39ee5363c4db07e2cefdffa1828d72f7946;
mainSHA256500fb5afd8b6a74c5472b7c47993327a7bb6957eed829ffccb70de846afedae2.
Paired Visuals unchanged. Normal pack publication/install/preflight/verifyPASS;
start1797379819,actualJava1124356/Temurin22/CWD verified,process
7e425d12-94e0-4148-a2a5-6d4bc9bc8898;REGISTERED330/330residents12/12security,
zero failed/conflicted;inspecttick6310. RCON stop saved all dimensions,checkpoint
6414/surveys5/overlays0,quiescedpending0;unitinactive/PID0/new clean receipt matches
artifact. Same namespace/world/DB, no reset or restoration.

Ancillary observation retained, not hidden as green: a players diagnostic issued
before host stamp readiness logged world namespace not ready, then registration
succeeded. Stack is diagnostic render→host.incarnation, not the cargo query. Queued
in progress.tsv for T9 readiness cleanup; no broad exception suppression/empty
players placeholder added. Usual third-party optional-mixin class warnings are
also present. Full suite still pending; no full native caravan-return claim.

Raw red/green/release/artifact/process/status/stop proofs:
ignored build/test-cleanup-20261215/t6-return-cargo-port-*.
