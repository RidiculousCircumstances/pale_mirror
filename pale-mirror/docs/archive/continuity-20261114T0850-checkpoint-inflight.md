Implementation: /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror

# Authority and current request

User resumed implementation: "ок берем в работу" after accepting the checkpoint
transition plan. Prior pause revoked by that instruction. Goal API still reports
paused and exposes no resume/replace-objective operation; do not mark old full
goal complete or bypass its lifecycle. Execute the user's current assignment.
Current slice: plan step1 coordinated stop + whole world/PostgreSQL capture,
restore-before-start, real joint recovery. Keep existing physical journal until
this first cut works. Analysis complete; [plan](docs/frontier-v3-checkpoint-recovery-transition.md).
Approved adviser checkpoint_stop completed: ordinary OwnerStop/Effect.stop +
DeathWatch, native/file teardown BEFORE owners; no global Read/Freeze framework.
First cut retains existing physical recovery for durable pending obligations.
Main implemented 9 owner Stop handlers/directories/root CoordinatedShutdown and
stop receipt. Pack baseline schema3 includes pg_dump/restore, startup/stop hooks,
partial-restore launch block. First-cut native R125 joint rollback now PASS (scope below). ALL task JVMs stopped,
25589 closed, MAIN untouched. R124 initial stop failed: watchWith replaced watch
without unwatch; fixed across root/two directories, compiled/style PASS9s.
New R125 source a3026e7d0, DBpm_checkpoint_native_r125/worldcheckpoint-r125-seed139-20261114
proved joint checkpoint/restore; no journal deletion yet. Next: choose minimal
step2 common physical execution change, avoid a second framework. Approved
adviser progress_reviewer_live_snapshot completed: reuse existing RAM state +
checkpoint. Main implementing that step2; first-cut source WIP below.

Accepted user recovery direction 2026-11-14: KEEP Pekko Typed, Persistence /
PostgreSQL/R2DBC and local Drools. Replace per-effect crash recovery with rollback
of BOTH world files and PG to the last completed joint checkpoint; lose later
progress. Initially capture at orderly stops, initial point before players;
periodic online capture later. Continuous actor event persistence remains.
This supersedes previous durable-before-every-native-effect/crash-reconciliation
requirements, not live ownership, economics, HOT/COLD, resource conservation or
CPU/fairness. Source still uses OLD policy; plan is not implementation/readiness.
Update affected normative clauses with the code cut, preserving foreign WIP.
Changed deploy FRESH world; recovery SAME frozen artifact/config/namespace.

Original FULL scope: independent canonical owners, one native executor, actual
CPU/urgency/fairness/history/anti-starvation, bounded slices/asleep waits.
A ordinary startup/native/saved recovery proved under OLD policy. B security/
resources INCOMPLETE; C non-hive production/supply/transport/agriculture/meals/
care/leisure/kernel; D joint HOT/COLD/combat/failures,20towns x5 CPU/ready-age/
queues/persistence/GC/RAM, gates and verified clean-ref MAIN fresh-world deploy
remain. Hive migration/scheduler replacement deferred. Snapshots do not close
full migration. Canonical AGENTS + engineering-agent-protocol govern.
Main sole executor; only approved advisory progress-reviewer GPT6.1Sol/high,
read-only/no checks/runs/edits/delegation/gate. Prior/checkpoint_stop/live_snapshot advisers completed. Sole executor main.
Active-work reports <=60sec material / >=each10min substantive with full stage,
remaining, problems/decisions/next result and supported estimate. Last substantive
analysis report ~06:08UTC. No recurring reports while paused/idle. Elapsed
forecast unsupported; plan gives6 increments and recalibration evidence.

# Checkouts and preserved WIP

SOURCE HEAD4759ee9f4(step2 owned transfer checkpoint),priord4d935f4d(RCON stop fence fix),priora3026e7d0(DeathWatch unwatch),e4a4677d4(coordinated owner stop), prior6652c01d1(native-menu acknowledgement),ebdf55995 (ordinary persistent pilot without prepared weapons),
73e0b420b(COLD materializer/shared destruction),8674d1d9a(slot delegation),
47d4319cf(manufactured handoff),ec735c0af(actor definitions/discovery),
e7275d110(pure material transform),039f98b9e/98e3ac695(return/recovery).
Git root implementation parent. Prior TWO native-menu acknowledgement WIP files
reviewed and checkpointed on resume, reused main/pilot/style PASS9s
b/owned-menu-native-ack-check.log; not native proved. Own code WIP starts clean. Six FOREIGN MARKET files untouched:
GoodsProcurementTransport,GoodsSaleQuotes,ProcurementTravelForecast,
SettlementSourcingMarket,expedition/ExpeditionCrewAdmission,
test/model/GoodsProcurementTransportTest. Binary diff SHA MUST remain
331a6ab21f873823eccae435f2c764eaaaab4053c618ec4fd3ad9d3e6c0e39ec.
Both .serena dirs preserved. PACK /home/rd/proj/minecraft HEADad816af(whole-world size/ops docs),prior2cd7629(launch admission),a96b443(joint tool/hooks); tracked clean, unrelated.f0v-baseline/. GOV foreign staged architecture SHA MUST remain
1366ceef52a4d7b09190b6eb721599bea28df824588d4dc8caceb10c8127b045; many foreign
unstaged docs/AGENTS. Commit own plan/ledger/archive via alternate index, reset
ONLY own paths in real index. No autopush/whole-file foreign staging. Scratch
only owning ignored build/ or /home/rd/proj/pale-mirror-work/.

# Analysis findings and implementation plan (not yet executed)

Traced PG owners; legacy FrontierFileStore under world/frontier-v3; common
physical operation/confirmation/markers/native save hooks; bodies/HOT-COLD;
11 concrete JournaledSavedData subclasses; pack capture/restore/launch. Physical
protocol45 keys; lexical direct refs OperationLedger65/MinecraftOperation76/
OperationConfirmation56 include embedded main GameTests, not runtime reachability.
Inventory build/checkpoint-transition-analysis-20261114/source-inventory.json.
Baseline copies WORLD ONLY, not PG. Current stop flags STOPPING and eventually
system.terminate(), no application drain/ack barrier. Pure ownership events/codecs
still carry native ticket/proof. Kernel PhysicalIntent* flags select
DURABLE_BEFORE_EFFECT. Ledgers also hold LIVE namespace/block/field/body facts;
do not blanket-delete them or weaken HOT/COLD.

Planned order: (1) coordinated stop + joint checkpoint/restore/start gate using
existing baseline runner/Pekko Coordinated Shutdown/pg_dump/pg_restore;
(2) full menu/warehouse/guard transfer with process-local dedup/results and no
physical force; (3) security/combat/body connected chain completing B;
(4) remaining non-hive physical families; (5) remove replaced WAL/markers/outboxes/
hooks, retain still-owned facts; (6) relevant combined validation/fresh MAIN,
then outstanding full C/D. No second generic journal/framework or new scheduler.
Dedicated runtime DB required for whole restore; existing task PG has historical
namespaces and cannot simply be wiped. Drain results, not entire jobs/routes.
Unknown live partial effect prevents publishing a new checkpoint, never permits
blind replay. Plan contains exact source anchors, boundaries and tests.

# Retained evidence / prepared probe (do not launch while paused)

b=Implementation/build/persistent-owner-migration-20261112. Current aggregate365,
exact equipment17/envelope4/resource8. 73e0b420b COLD output/shared destruction
code+model verified, NOT native proved: shared-provider-boundary-check.log PASS45s
production/allocation/storage/move + static gates; provider-preflight-clean-stop-
check.log PASS13s realdisk clean-stop + main/pilot/style. ebdf55995 pilot compile/
style PASS6s. No game since latest schema. Native R119/R120 return-drop and
R121/R122 definitions/recovery PASS only at their earlier frozen sources; not
current output proof. PG integration separately proves no-bootstrap discovery.
No full-B/performance/release claim. Known old full-gate RED GoodsTradeTest1015/
ProcessCatalog1019; SceneDeparturePersistenceTest12 lacks pocket witness.

R123 PREPARED NOT LAUNCHED: b/launch-produced-owner-r123.mjs and
b/produced-owner-r123-scene.json. Fresh produced-owner-r123-seed139-20261114,
ordinary_persistent_world=true,persistent_guard=false,textile-world. Native player
finite RAW2iron+1stick+1coal -> forge sword -> pickup -> authored warehouse.
Warehouse filter/actual economic guard still need checking. Old prepared probe
is not new checkpoint acceptance. Do not run under paused goal. No source/
classes/fixture edits or builds while task game live. All task games/clients/
watchers previously stopped normally; none launched during analysis. MAIN
/home/rd/far-frontier-server,far-frontier-v3-live.service UNTOUCHED.

# Tools/resources

Serena manual read/exact source queries used. Codebase Memory last indexed04:38UTC
at8674d1d9a, stale hints verified directly; no docs-only indexing campaign.
ModLens1.21.1/NeoForge21.1.248 snapshot
ac5901effb63c8add2e7c49e51ec16803ded5b4fa4ce09c982f62b9aa90c1075;
verified native saveEverything/stopServer/player save, not live mixins.
Applied pm-repository-context and pm-release-verification for analysis/docs;
pm-engine-source for preceding vanilla explanation. No server launch.
PG task pm-persistent-owner-combined-20261112,512MiB/1CPU/55438,
label pale-mirror.task=persistent-owner-combined-20261112,
ID1ffd21c026e9ca3daecc74eb4bcc31fc5f2462d51816d1317ddc8d8bd15e4693 retained.
Last RAM49GiBavailable,swap6/8GiBretained,disk18GiBfree,rawproofcap64GiB.
JDK21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2(system17).
Gradle no-daemon/maxworkers2. Never print private commandJSON credentials/args.

[Archived preceding ledger](docs/archive/continuity-20261114T0612-before-checkpoint-plan.md)
contains superseded source/WIP statuses and detailed retained receipts;
[handoff archive](docs/archive/continuity-20261114T0354-manufactured-handoff-checkpoint.md).

Current first-cut evidence: owner-stop-compile.log main/pilot PASS11s;
owner-stop-boundary-check first failed style256columns, wrapped line;
r2 PASS10s, actual PG integration1case1.535s/zero skipped: Stop immediately after
Change before reply -> owner terminates -> actual journal replay exact state.
owner-stop-static-check.log isolation/architecture PASS6s. Pack filesystem9
cases PASS, bash/py syntax PASS. Real PG17 temp DB export/restore:64->7->64 and
post-point table removed; database dropped, proof at build/checkpoint-transition-
analysis-20261114/postgres-export-restore-proof.json. No native checkpoint proof.
Last substantive report ~07:09UTC; next native joint capture/restore. No games
live; don't edit/build source once task game launches.

# Latest native checkpoint result / next seam

R125 runtime b/checkpoint-native-r125, servicefar-frontier-v3-checkpoint-probe,
sourcea3026e7d0/pack2cd7629, Java22 frozen fullpack devlaunch, not clean-ref release.
Namespace0c134f8c-58a5-4c6b-bb71-7417ad883567. Pointstop-1794640845-fa5c1a53:
world7906198bytes/SHA9f135293391e0ac50ee7bc0322b60f38d0da81a3ad837ba657110699f3783f5e,
PG archive df1ed50014fcce2b888079ac436882c2a8dca867528d464955ef5dfc70dd3bcd,
13 actual journal rows hash8032e154483e1a731fa180a1056de176. Initial bootstrap
native gold0,99,0 in OVERWORLD (physical dimension0,70,0 was unloaded, not proof).
Automatic orderly stop created paired checkpoint. Later gold->diamond + save-all
flush, isolated JVM3621452 SIGKILL -> same point selected -> launch restored gold,
no diamond, coretick311,same13PGrows/namespace. No newer PG events were observed
in this idle native story; separate actualPG test64->7->64 plus later-table
removal proves DB rollback. No resident HOT/combat/pending-effect acceptance.
b/checkpoint-r125-joint-recovery-proof.json, point-proof.json, after-point-native.json,
crashed-world-proof.json retain precise scopes. Existing physical journal remains.
Final old RCON helper queued list after stop: native/owner save completed, then
vanilla RconClient.executeBlocking vs Server thread.join deadlock (jcmd capture
build/checkpoint-transition-analysis-20261114/r125-final-stop-threads.txt).
Exact JVM3627276 terminated after TERM did not unwind; stop hook captured paired
pointstop-1794641498-ae0c4b73 after process exit/PGidle. RCON fix d4d935f4d sends
no post-stop fence; targeted transport5cases PASS. Reuse native recovery evidence
at its frozen scope; corrected helper gets native exercise in next slice, not
another unchanged checkpoint campaign. Earlier failed RCON say assertion looked
at wrong output channel; its crash JSON explicitly marked invalid for after-save
proof. Actual gold condition had succeeded in log. No fake pass conversion.
Frozen runtime2685files SHAa45987e3654d50d73facb769c5b6935af7c29bf0b0167cd69fd2d2b13b7dd9d8
matched before/after entire native exercise. ALL task games/clients stopped,
25589closed. R124failed world/db retained, R125point pair retained; no main deploy.

Step2 source seam: OwnedExactMenuMove includes BOTH Prepared menu and DropPrepared;
only menu+EquipmentExecutor transfer in first vertical, don't lose shared
provider destruction. Existing pending/result/Closed already live in owner states
and channel fields, native UUID/fingerprint in codecs. Fresh separate RAM executor
would need body fences + stop-result draining; adviser evaluating whether reusing
existing operation RAM/codecs and saving only necessary unfinished state at
joint point can avoid that new mechanism. No implementation of either yet.
Melee outcome also retained in fighter native ATTEMPT NBT; old recoverOutcome
currently inspects per-file markers. Any new snapshot-only design must make
native final image and unfinished-result snapshot coherent; existing shutdown
runs worksite callbacks AFTER native save, inspect actual mutation before relying
on it. Do not just return true from methods named durable or silently retain all
per-op crash states as new framework. Preserve live authority/HOT-COLD and economics.
Last substantive report ~07:34UTC; current full scope B/C/D still incomplete.


Step2 WIP after07:58UTC: OWNED_MENU_MOVE / OWNED_EQUIPMENT_TRANSFER explicit protocols
use same existing OperationLedger RAM with checkpoint rows excluded from old tables.
JournaledSavedData supports selected RAM rows + stopped recovery-image hook; old
families keep journal semantics. One stopped .continuations image holds current
pending/results; unknown partial effect blocks point. Separate checkpoint sequence
avoids forcing retired-marker history; native output identity remains request+UUID.
Selected Closed retained until actual domain acceptance then forgotten. Common
applyCheckpoint performs existing current before/preparation/after guards with no
markers/force/SAVED. Menus still share DropPrepared: adviser caught accidental
mechanical replacement of drop applyDeferred -> applyCheckpoint; corrected only
drop back to old path. No new executor/global drain framework. Plan updated to
allow retaining exact undelivered result in whole point instead of mandatory
per-effect delivery drain. Need native in-flight point recovery before readiness.
Main/pilot/style compile PASS13s (first attempt wrong pack catalog path failed
before compiling, corrected to config/graybox-disabled-mods.txt). Storage tests33
PASS13s after counterexample found restored immutable participant set; fixed mutable
copy. New3 cases: no per-effect journal rows/result replay; mixed old writes and
unused resume; unknown effect forbids point. Existing30 ledger/storage casesPASS.
Native actual PG/component issue-return + revoke/actor restart ran via
runFrontierV3SceneGameTestServer slice persistent-equipment, env config private
build/checkpoint-transition-analysis-20261114/native-transfer.conf uses retained
probe DB/new UUIDs, no historical rows cleared. Source/classes/fixtures FROZEN while
game live. Initial native log checkpoint-transfer-native.log failedphase11: outdatedfixture lacked CLEARING_SERVICE arrival. Added explicit supported arrival/actual body observation (not navigation acceptance); first point guessed inside actual footprint failed, replaced with boundary-derived candidate. R3 checkpoint-transfer-native-r3.log PASS2 in29s, actual fixture callbacks restored actor twice and retired guard. Component does not establish ordinary
menu/economy adoption or process recovery. MAIN untouched. RAM48GiB available,
swap6GiB retained. Last substantive report~08:01UTC; full B/C/D still outstanding.

Step2 committed SOURCE4759ee9f4 (14files387insertions76deletions). Corrected developer
branch test brittle exact-count assertion to test actual building branch registration.
New menu_result_delivery boolean operator command restricted to pilot.run_id runtime,
process-local fault injection only, no canonical mutation. Holds actual menu Observed
while existing RAM receipt retains APPLIED; restart resets debughold. Source/storage33
checks+compile/style/isolation/architecture PASS15s; building command casePASS8s.
Index refreshed08:06UTC content-current; vendorpartial7 knownnonJava parse ranges,
no unusableJava, source edits since confined to diagnostics/control/test.
Current isolated R126 runtime b/checkpoint-native-r126 freshworldcheckpoint-r126-
seed139-20261114, dedicatedDBpm_checkpoint_native_r126(schema-onlyfromprobe; no
historicalrowscleared). Source4759ee9f4, frozen classes2688files SHA473367e673cb5115fae1545a451d97b979b47a3665fbbf1a788ff62d71346ddb.
Servicefar-frontier-v3-checkpoint-probe, PID3823097, Java22, MemoryMax8G/swap0,
port25589. Boot ordinary textile-world/no preparedequipment, namespaceae375fca-
49fa-48e3-baf5-bd0399febe79/319residentowners. Empty whitelist/ops, initialplayers
excluded. First clean stop justrequested via corrected RCONhelper (no trailinglist);
wait actualexit/stop hook firstpoint beforeadmission. MAIN untouched. No source/
classes/fixtures builds/edits while R126 game live. Private frozen client launch
wrapper a/launch-frozen-pack-client.mjs uses existing preparedLaunch+same pilot and
fullpack moddevlaunch files; no Gradle build duringgame. R126scene preparedfrom
R123 ordinaryforge 2iron+stick+coal -> produced sword -> wardrobe depot, with
menu_result_delivery hold beforewarehouse move. Need run client afterinitialpoint,
prove actual APPLIED/PENDINGthen stop/point/restart and no secondmovement.
R126 launch manifest/native credentials not printable. RAM43GiB available/disk17GiB.
Last full report08:10UTC, next substantive by08:20UTC. Full B/C/D incomplete.

R126 outcome: first pointstop-1794644220-76f22a4d captured/restored normally; fixed
RCONstop helper proved clean exit(nojoin deadlock). ordinary native manufacture
PASS14actions: 2iron+stick+coal -> produced independent iron_sword -> player.
a/native-r126-manufacture-client-r3.json. Original R123 whole scene was prepared,
not validated; new injected command in actions rejected beforeJVM; split input/
held-menu scenarios use existing setup command slot. Frozenclient wrapper initially
passed duplicateusername (argument parsing crashbeforeactions), then mod inventory
expected5 vs actual8 (preflightrejectedbeforeactions); use installed-pack envcap8
and validate existing programargs instead ofappending. Subsequent14actionsPASS.
Rackdeposit failedbeforeeffect: realWindowRack usesSlotItemHandler but exact source
onlyChestMenu/bench. No PMV3_MENU_RESULT_HELD, no native movement. Source proven
existingContainerMenuTarget maps exact leaf handlers includingtworacks; actual
MineColonies1.1.1411 javap ContainerRack confirmsnativequickmoveorder andtwohandler
max54. ModLens immutablecompilehasnoContainerRack, notabsenceclaim; pinnedruntime
JARinspectedlocally, a/minecolonies-ContainerRack.javap.txt.
ALLR126gamesstoppednormally andpoint retained; beforecodeedit. FixSOURCE3904b778a:
reuseexistingmenu members/local slots, initialreferencecustodyadmission+resource
observation sameaslegacyfirstinteraction, broadcastunchangedserverimageifpending.
No guessednewrackadapter. Compilemain/pilot+3checkpointcases/stylePASS12s.
CurrentR127 freshworldcheckpoint-r127-seed139-20261114/dedicatedDBpm_checkpoint_native_r127,
servicefar-frontier-v3-checkpoint-probe, port25589/MemoryMax8G swap0. Sameordinary
textile/no preparedgear. Frozen2689filesSHA3de86d7a45c3bf3c8d8664e9b2bd60bcd4e944754ec142a5c313005bc9ccf4e1.
Bootstrap/initialstop+restart+admitplayer script running execsession pending below;
checkcompletion beforelaunchclient. Newruntimepreparedviaa/prepare-native-r127.py,
a/start-r127.sh. R126 historicalpoint/world/db preserved. MAIN untouched. No source/
classes/fixtures edits/buildswhileR127taskgame live. Use existing validatedsplit
R126manuf/held-menu inputcases onthisfreshserver; theirnamesarenotartifactproof.
Lastsubstantive08:18UTC; lastmaterial08:31UTC. FullgoalB/C/Dstillincomplete.

R127 firstvertical ordinarymanufacturePASS14actions and RackdepositPASS6actions,
source3904b778a actualnative. a/native-r127-manufacture-client.json and held-menu-
client.json. HeldAPPLIED ticket4e728e8e-b1a5-45ca-9651-f086a609d6ff,
itemlot:station-output-ed825de2-a542-355f-b47c-627baaa79240. Beforepoint actor
inputEquipmentMenuMovePending=true/custodyPLAYER; targetphysicalmoved/servermenuack,
slotsdelegated1, originalplayercount0, debugheld resultAPPLIED. NativeownerStopped
QUIESCEDpending1; jointpointstop-1794645364-48788d10 capturedPASS; namespace451f9d2b-
f4f8-4614-98d2-8eda6d02509c. HoweverrestorationFAILED actualDirectorysource355:
key(new SubjectId(address.persistenceId())) triesnamespace:path parse of technical
exact-equipment-<namespace>|<hash>. ExistingPGintegration usedspawnAnonymous and
missedthisordinarydirectorypath. a/r127-produced-owner-recovery-failure.log.
Nativehostrootfailed; no falsePASS/newpoint. ExactfailedJVM3918320 TERM thenexited,
ALLtaskJVMsnowstopped/25589closed; MAIN/unrelatedJava1293960 untouched.
CurrentWIPonefileSecurityOwners: hashrawstorageaddressStringdirectly, existingUUID
namehelperoverload; no storageformat/compatibility migration. Compilemain/pilot/
styleinprogress, loga/produced-owner-address-check.log. NextfreshR128mustreproduce
nativeinflightrecovery, cannotreuseR127underchangedcode. Forfewerclientstarts,
holdresultatfirstordinaryforgepickup viaexistingsetupcommand (productionstill
actual2iron+stick+coal); sameOWNED_MENU_MOVEpending/APPLIEDboundary. Afterjoint
restoreexpectedcustodyPLAYER/closedpendingfalse; actualnativequantity1 thenmove
intoauthoredRackandtakebackwithcanonicalclosedchecks between. R127alreadyproved
racknativeintercept, snapshotcontinuationnotyetprovedinordinaryprocess.
ExistinginputEquipmentNativeStoredCount diagnosticreadsseedFORGE, notcurrentrack;
do notassert1there. Nativeclientquickmove1/actualplayercount+canonicalcustody establish
quantitywithoutaddingsecondNBTparser. BadR126InjectedactioncasewasneverruninJVM;
actualvalidatedsplitcasesandfrozenwrapperkept. R127point/dbretainedforcauseevidence.
FullscopeB/C/Dstillincomplete; noMAINOdeploy. Lastmaterial08:40UTC.

SOURCEe41ec705f committed: storageactorname hashesrawtechnicalpersistenceId,
not SubjectId; existingdomainkeyhashunchanged. Sourceonefileaddressfixcompilemain/
pilot/stylePASS10s. AddedreadonlyopenContainerItemCounts to existingplayer_inventory
diagnostic foractual quantity assertions(legacycontainerdiagnostic excludesowneditems);
compile/stylePASS7s. No pointlesshashunit test; ordinarydirectoryrecoveryis discriminator.
R127failedJVMterminatednormallyafterTERM, servicefailed/MainPID0, no actors/writers
left; stopreceiptclearedonrestart sofailedbootdidnotreplacepoint. Allsourcecommits
preserve6foreignMARKETWIP; MAINstilluntouched.
CurrentR128 launchedfresh sourcee41ec705f, worldcheckpoint-r128-seed139-20261114,
DBpm_checkpoint_native_r128(schemaonly), taskservicefar-frontier-v3-checkpoint-probe,
port25589/MemoryMax8G swap0. 2689frozencompiledfilesSHA8121d4f3eade31252d25ffad040b5d44497ec3c2ed9a6803ae4674427b002a6b.
Execsession35055? use live toolreturnedid, don't assume: bootstrap firstclosedpoint/
autorestore+whitelist/op orchestration running. Source/classes/fixtures FROZEN
whiletaskgame live. Newvalidatedcases a/native-r128-held-pickup.json (ordinary
forgeinput and holdfirsttypedpickupresult beforeactorack) and native-r128-
recovered-rack.json (afterrestore PLAYER/closed, depositintoRack/closed, actualopen
menucount1, takeback/closed/playerexactcount1). These reducetothesecondsetupclient
without rerunningwarehouseheldcasealreadyprovedR127. Mustcapturebeforepointactor
custodyCONTAINER/pendingtrue/actualplayerheld, andafterrestore PLAYER/pendingfalse.
Needsamefrozenartifactandworld+PGrestore; no fakePASS basedonlypacktool.
FullgoalB/C/Dstillincomplete, step2actualprocessrecoverypending. Lastfullreport08:46UTC.
