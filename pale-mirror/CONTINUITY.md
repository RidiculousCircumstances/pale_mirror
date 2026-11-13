# Authority and current work

Implementation: /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror

The FULL unbudgeted Pekko Typed / Persistence-R2DBC-PostgreSQL / local Drools
migration goal remains PAUSED by the user (Nov13 05:23UTC). Do not resume game
implementation, compilation, native tests or deployment without a resume.
Sole executor; NO subagents or auto-push. Hive and scheduler replacement deferred.
One native executor/journal; no legacy mirror, compatibility or save migration.
Every changed-code deployment uses a NEW world. Recovery checks keep the SAME
code/classes/world/PostgreSQL. Existing Nov12 game tests are frozen; new checks
must cover distinct product, negative, recovery or progress risk.

Separate authorized tooling work is COMPLETE: connect and actively use the current
repository MCP indexer, refine its freshness rules and enable semantic edges.
User accepted Nov13: no synchronous refresh before every query/test/task closure;
preserve the native graph and update incrementally when changed graph facts are
needed. Stale answers are labelled navigation hints, verified in current source.
Semantic/similarity edges remain normal functionality. See updated AGENTS,
engineering-agent-protocol and repository-context-engine docs. Last substantive
tooling report 06:35UTC; ordinary updates <=60s, full progress reports <=10min.
No defensible full migration elapsed forecast; remaining work below.

# Checkouts and preservation

MAIN implementation above (Git root parent), branch
feat/natural-world-settlements-20261109, HEADadf6a7017 (tooling-only); last accepted game commit11e2d48d3 (R34 perception). Extensive
own uncommitted group coordination WIP retained; latest arc/intercept changes
UNVERIFIED. Six foreign MARKET files must never be staged: GoodsProcurementTransport,
GoodsSaleQuotes, ProcurementTravelForecast, SettlementSourcingMarket,
expedition/ExpeditionCrewAdmission, test/GoodsProcurementTransportTest.
Their prior binary patch SHA331a6ab21f873823eccae435f2c764eaaaab4053c618ec4fd3ad9d3e6c0e39ec.
Preserve .serena/ and ../.serena/.

PACK /home/rd/proj/minecraft HEADa2164ea tracked clean during tooling work;
.f0v-baseline/ is unrelated. GOV /home/rd/proj/pm-governance HEAD6bdc693f2 has
extensive foreign WIP. Pre-staged architecture patch SHA
1366ceef52a4d7b09190b6eb721599bea28df824588d4dc8caceb10c8127b045
remains unchanged. Never stage entire architecture/AGENTS or foreign paths.
Tooling-only changes belong to MAIN tools/engineering/context and GOV own rule
hunks/ledger/archive. Scratch stays owning ignored build/ or pale-mirror-work/.

# Tooling completion / evidence

Source commit adf6a7017 changes ONLY tools/engineering/context (5files). Canonical
rules/doc hunks and this ledger/archive belong to the tooling governance commit;
foreign WIP is preserved. Evidence: MAIN build/context-indexer-20261113.
Focused Python suite19cases PASS10.092s in tests-final.log; diff checks PASS.
Actual native Java fixture proves lexical and semantic search, a nonempty
similarity edge, source changes marked stale without reindexing, and incremental
rename removing the old node/adding the new one (1.535s). These are library/MCP
tooling checks, not game or migration acceptance.

Live advertised MCP verified selected root, semantic candidates and a real
SEMANTICALLY_RELATED neighbor through trace; stale result is explicitly labelled
and does not trigger indexing. Current-checkout full moderate index34.537s:
68390nodes/716213edges, SIMILAR_TO2013/SEMANTICALLY_RELATED37. An explicit unchanged
refresh3.575s end-to-end; rename delta timing above is for the small fixture,
not a promise for this entire repository. Final current-ref MCP refresh34.728s
reported HEADadf6a7017/content_current:true/refresh_required:false. Backend coverage
is honestly PARTIAL:7 Gradle/script/TOML files, no skipped/unusable files. Native
mode excludes some dirs/suffixes by design; never infer absence from the graph.
Parser gaps are distinct from freshness and do not request repeated rebuilds.

Index root comes from the sole canonical Implementation declaration. Fingerprint
covers non-ignored Git-listed files within that scope, not HEAD/staging or outer
files. Native SQLite persists and chooses incremental work; persistence:false
only disables source artifact export. One nonblocking OS lock; before/after
content checks prevent certifying raced bytes. Failed refresh keeps labelled
hints without false readiness. Static ownership context remains available
without graph readiness. F06R3 task routing is labelled a historical template;
current continuity is execution authority. RPC errors now preserve the request
ID (earlier null-ID failure made clients wait the whole timeout).

Pinned local Codebase Memory v0.12.1 / MCP0.12.1 / source
 a7158ac2f48ca646b4527341b76f930f2aeff87e, executable SHA
77745491f0a9c346d6da23eed4d92b5feaa31a27a883c9faa4fa9f47c8183705,
archive SHA8c3d0341064301e78ecc84cf7348d4e2c6562a0f57448243ea560aaa34de36c1.
Downloaded/attested binary only, no vendor install/update hooks or source patch.
Root cause of slow first builds: old one-worker workaround selects sequential
cross-file path, which omits shared Java registry initialization; exact pinned
pipeline.c parallel path initializes java, pass_lsp_cross.c sequential does not.
With2workers native Java registry preparation70ms; sampled worker RSS~1.1GiB,
not a measured whole-run peak. Single-worker v0.12.1 was still in cross-LSP after
several minutes/~5.3GiB. Old v0.8.1-labelled/MCP0.10.0 fast and moderate exhausted
180CPU; longer run SIGSEGV269s. 8GiB AS cap caused explicit mimalloc allocation
failures on intermediate candidate. AS is not resident RAM. Perf attach denied;
GDB parent-child source diagnosis worked; no kernel permissions changed.

Final configuration: moderate mode (semantics enabled),2workers/native memory
budget10GiB/AS16GiB/CPU1200s/index wall660s/read wall90s. Common inherited CPU
ceiling avoids a read-started daemon imposing60CPU on a later index worker.
Private short Unix runtime path isolates other apps; UI off; no owned native
index worker/daemon remains after session closure. Codex config launch uses
python -B -u and tool_timeout_sec720; final reload verified through actual MCP.
No update of game source, Java builds, live server, worlds or deployment config.

# Paused migration: proved and remaining

Detailed code/WIP/native identities and source fingerprints are retained in
[pre-tooling ledger archive](docs/archive/continuity-20261113T0616-indexer-policy-and-paused-migration.md).
A startup/action/full-process recovery scoped proved. B ordinary appointments,
equipment, combat closure, patrol/rotation/no-player recovery, melee guidance,
search/reacquisition/return, HOT reinforcement, COLD-to-HOT reinforcement,
pending response and idle hostile reentry scoped proved. Latest committed R34
one assault HIT0.657s, peaceful post, hostile reentry HIT0.974s, exact sword wear3;
full capture/frame/normal stop. Single latency observations, not percentiles.

Group WIP uses independent persistent combat-coordination owner, existing shared
Formation/Engagement algorithms, durable exact operation commitments/cap2,
recovery/read-model incarnation replay and per-resident combat/item owners.
EncounterRecoveryProgressTest2cases plus unchanged mechanics/style passed BEFORE
latest unverified edits. R35 invalid escape; R36 actual23HITs/two distinct roles
but terminal predicate was counter-only false positive. R37 EXPLORATORY same
R36 code/world/PG recovery proved all3 actual original Forgeposts epoch2/gen1,
exact one sword each and wear11/11/1. NOT checked-in midcommit crash acceptance.
No permanent return bug established. All task Minecraft/client/helpers stopped.

Latest unverified edits: shared MeleePositions outer-arc approach rank/retains;
OwnedGuardPlanning uses it and peers; native pace uses CombatLocomotion;
GuardInterceptPermission/Drools SelectMission narrows global home revision to
relevant target contact/response/policy/current tick. On resume trace ALL current
callers and meaningful renewal-vs-move/revoke/other-contact edges before compile.
Strengthen checked-in group scene to wait each actual native body at original/
current post, choose a safe outside-perception witness location, then NEW R38.
Preserve later-boundary unused-melee cancellation coverage: old fixture moves
target away BEFORE Prepare, so new cooperative admission may refuse too early.
Group midgrant crash/DB failure and scaling remain unproved.

Remaining B: group mechanical coordination, ranged/ammunition, equipment/storage,
broader failure/liveness/recovery. C: all reachable nonhive production, supply,
transport, agriculture, meals, care, leisure, kernel/host. D: joint HOT/COLD/combat,
failures/recovery and20towns x5 CPU/queues/ready-age/persistence/GC/RAM, then clean-ref
MAIN deployment NEW world. Never shrink/complete by component count.

# Operations

MAIN live far-frontier-v3-live.service /home/rd/far-frontier-server port25565 is
UNTOUCHED (Nov12 artifact SHA183bbd0912c4c02ba111bc57b6b5727376f00f149ef96bf43e67d0913d8d8def,
world natural-owner-ranged-actual-range-seed140-20261112). New migration NOT deployed.
Task PostgreSQL container pm-persistent-owner-combined-20261112 ID
1ffd21c026e9ca3daecc74eb4bcc31fc5f2462d51816d1317ddc8d8bd15e4693,
labelpale-mirror.task=persistent-owner-combined-20261112,port55438/512MiB/1CPU remains.
Verify exact ID/label before operations; never print credentials. No game service,
world, deployment config or game-source mutation during tooling work.

# Accepted checkpoint policy and indexer assessment (Nov13)

User accepted scoped checkpoint commits before task switches/long experiments,
with unverified work labelled; recorded in engineering-agent-protocol. No
commit/index coupling and no retrospective commit of paused migration WIP.
Read-only alternatives research: CBM remains selected; Java call-target precision
has not been measured by the19adapter checks. Current pm_context_impact only
searches filename stems, not transitive dependencies. Serena get_current_config
reported no active project; tool presence is not current Java-backend readiness.
JetBrains/Serena and compiler-backed SCIP are precision candidates; Augment is a
retrieval alternative. No alternative installed, source uploaded or engine changed.
