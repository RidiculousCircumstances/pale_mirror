Implementation: /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror

# Authority and current request

FULL migration goal PAUSED by explicit user action, confirmed by get_goal.
Do not resume implementation, launch prepared R123, deploy or mark complete.
Separately authorized request: analyze v3 and plan joint Minecraft+PostgreSQL
checkpoint recovery. Analysis COMPLETE; [plan](docs/frontier-v3-checkpoint-recovery-transition.md).
No runtime-code edits, builds/tests/game runs/deployments during this analysis.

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
read-only/no checks/runs/edits/delegation/gate. All reviewers completed.
Active-work reports <=60sec material / >=each10min substantive with full stage,
remaining, problems/decisions/next result and supported estimate. Last substantive
analysis report ~06:08UTC. No recurring reports while paused/idle. Elapsed
forecast unsupported; plan gives6 increments and recalibration evidence.

# Checkouts and preserved WIP

SOURCE HEADebdf55995 (ordinary persistent pilot without prepared weapons), prior
73e0b420b(COLD materializer/shared destruction),8674d1d9a(slot delegation),
47d4319cf(manufactured handoff),ec735c0af(actor definitions/discovery),
e7275d110(pure material transform),039f98b9e/98e3ac695(return/recovery).
Git root implementation parent. Own TWO UNCOMMITTED neoforge main files:
FrontierV3OwnedExactAddress.java and client/FrontierV3PilotInventoryActions.java.
Require actual menu server acknowledgement before owned quickmove completion;
b/owned-menu-native-ack-check.log main/pilot/style PASS9s. Not committed/native
proved. Preserve while paused. Six FOREIGN MARKET files untouched:
GoodsProcurementTransport,GoodsSaleQuotes,ProcurementTravelForecast,
SettlementSourcingMarket,expedition/ExpeditionCrewAdmission,
test/model/GoodsProcurementTransportTest. Binary diff SHA MUST remain
331a6ab21f873823eccae435f2c764eaaaab4053c618ec4fd3ad9d3e6c0e39ec.
Both .serena dirs preserved. PACK /home/rd/proj/minecraft HEADa2164ea tracked
clean, unrelated.f0v-baseline/. GOV foreign staged architecture SHA MUST remain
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
