# Active continuity — simulation throughput and graybox goal, 2026-10-27

Current user assignment: implement the accepted simulation-throughput and graybox
plan, using a system goal. Goal ACTIVE (created1793080174); no token budget.
Main alone, no subagents or push. Scope: remove sustained canonical debt, timed
station-work movement, useful WAL batches, local fact reuse, non-blocking advice,
then baseline/terrain/100settlement scale profiles (world100k square,2k–4kpeople,
up to5player demand footprints). Hive implementation excluded. Plan in IMPL
`docs/frontier-v3-simulation-throughput-and-graybox-plan.md` (committed in fd33c7e2b).
Standing scoped commit/deploy/reset authority continues. Source baseline3d6; live r276 remains unchanged. Implementation A/B/C/D/E/F is
committed through a40bc1169; G actual sustained throughput/HOT/deployment remains.
See source plan for ownership and commits. Full scoped detached a40 gate passed
14m11: Frontier1960/NeoForge878, zero failures/errors. Only the previously recorded
inactive hive retained-parent method excluded (unchanged source). Native economy
55required and station-work2required passed. No graphical client/current deployment.

Scale integration found two concrete additional defects; current four-file WIP:
1. Actual full-pack100town server stalls at canonical2. Diagnostic has5251advice
completed,9accepted,0rejected,5235cancelledReady. Bounded advice map evicted completed
results before fair owner polling consumed them. Kernel now retains admitted
results under capacity pressure; exact held/obsolete owners release slots.
Focused bounded20owner/cancellation and kernel/market checks PASS.
2. Canonical100town6000->30000 audit failed2GB OOM in ExtractionGeometryIndex.add:
each local extension draft copied all world source/fixed blocks. Index now shares
immutable per-site parts and constructs only thin world directories; co-located
source conflicts remain checked. Focused geometry/extension/recovery PASS;
final extra source-conflict/sharing tests and guardrails PASS17s in scale-fix-final.log.
Long scale audit not yet repeated. Prior1000/6000 reports and snapshot retained;
6000 early phase had100plans,3029people,0hungry, not economic acceptance.

Private scale stand IMPL/build/simulation-throughput/scale-server, world
scale-r31-seed126, loopback25579/RCON25580, a40/schema309/scale-r31, no public impact.
RCON stop completed with All dimensions are saved13:14:54, JVM/service exited.
Must install verified queue fix and restart same world for before/after evidence.
Private config authoredEnabled=false matches live; initial root installer default
true caused irrelevant authored-genesis attempts. Analytics spool has no private
collector: turn off private analytics for this capacity check, no UI coverage claim.
Candidate loopbackHTTP18092 session62692 serves RELEASE/build/libs; stop after use.
No task client/display running. No native scale readiness or speedup claim.
G also needs representative full-pack HOT/terrain and main fresh terrain-r31
scoped deployment with exact checksum/identity verification. Work main alone.

## Exact repositories and delivery

IMPL `/home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror`, Git root parent,
branch feat/baker-carry-orders-20260926, HEAD117a7f1b8; untracked terrain pilot scenario only.
3cb096a5a implements demand/forecast;3d6 declares quote-fixture prices/docs.
RELEASE `/home/rd/proj/pm-r242-economic-release/pale-mirror`, clean detached117a7f1b8; priora40 full scoped gate PASS, df94neoforgebuild/test878 PASS3m05,117jar/packagedJAR PASS16s; previously accepted
3d6; sourceTree cbc8fb3798eb9069e851c895b1bf1191b87a7a1e.
PACK `/home/rd/proj/minecraft`, HEADf727133; dimension/README select r31 terrain, index refreshed (158local hashes valid),
preceding3712f3c fixes hashes and adds full indexed-byte validation. Unrelated
.f0v-baseline/ retained. Preserve separate histories. Governance has unrelated WIP;
never stage all. Canonical AGENTS/protocol remain the sole workflow authority.

LIVE `/home/rd/far-frontier-server`, far-frontier-v3-live.service, native PID2284897,
25565/Java22. Fresh world `frontier-v3-r277-throughput-terrain-20261027`, seed126,
frontier-v3-simulation-terrain-r31, schema309. Source117a7f1b8, SHA512:
3b1297ae24f4bb37bf6912be856c6d1238307981d939dec688d15832f29d89fdebde891b2de71d430c0ab5c2a6d81b1f2aa9913e431c2adee6240be5c17a8c0c.
Root preflight/publish/install/verify PASS; receipts build/simulation-throughput/deploy-r277/.
Old r276 retained for diagnosis. New ordinary twelve-town early samples1260/1871/
3095 show debt0 (temporary73 at2409 recovered), native max59ms before client.
This is early ordinary progress, not sustained late-economy/100town acceptance.

117a7f1b8 restricts advice dependencies to own input generation, peer published
terms, geometry/expiry and actual conditional-offer buyer envelopes. Peer stock
observations are dated forecasts, not supply promises; exact trade rechecks all
resource/cash/crew rights. Focused market/advice/conditional quote+guardrails PASS36s.
Native100 same-world run df94 accepted202/rejected1066;117 accepted481/rejected23
at49, but still initial debt3203. Need assess after startup and close scale cost.
Private100 service active (same world/ports), analyticsfalse,117artifact.

Long100town117again OOM under stable classes; exact2GB heap retained. MAT1.17
headless report scale-live-retained_Leak_Suspects.zip identifies FieldDevelopmentLand
273MB and32global column sets320MB, not its last route allocation. a9b207e24 shares
regional protection/land components and compact local witnesses for agriculture
and extraction;71focused checks+guardrails PASS45s. IMPL long audit session67429
runs a9 at6000->30000; do not compile in its build directory while running.
RELEASE full affected Frontier gate session1771 runs a9 (old scoped hive exclusion);
jar/packagedJAR already passed, test still running. No source edits there.

Native100117still has debt13779at2395,1851advice/1806accepted/37rejected. Private
same-world stand remains117; bounded JFR60s build/simulation-throughput/
native-scale-validation.jfr shows80%CPU samples in preparation: repeated global
resident filtering, station lookup and procurement. Current IMPL WIP adds derived
HumanPopulation.residentsIn and ProductionStationDirectory used by measured callers,
including station validation's old nested all-container scan. No eligibility/life/
food/access/stock permission is cached. Focused checks running in isolated temporary
verification worktree /home/rd/proj/pm-r31-index-verification/pale-mirror session
a new handle (see indexed-economic-lookups.log), matching exact WIP patch plus
new Directory source; no subagent. Necessary to avoid recompiling live annual
classes (earlier NoClassDefFoundError was method interference, not product).

One full-pack graphical run117passed26actions with5terrain visibility assertions;
frames retained in terrain-client-complete-pack.json. Reviewed all6: nature chunks
present, but settlement frame is sky (no visibility assertion after look), tunnel
frame too close. a9 checked-in scenario improves cameras and adds field visibility
before capture. Repeat only those changed views after next deployment; do not claim
full visual acceptance. Client/display:1107 stopped; no task graphical process.
Initial client rejection was my missing explicit Visuals installer pair, corrected
through root pinned library. No product defect or bypass. Native economy55 and
station-work2 acceptance remains applicable to unchanged physical effect boundaries.

Main117ordinary debt later1921at19221; not sustained throughput acceptance.
6000tick actual COLD operator request completed to25221; later25347/debt3252.
RCON outputs may contain interleaved observatory players diagnostics; parse the
line of requested kind, not the first PMV3 JSON or the entire response as one JSON.
No main/latest-memory-fix speedup claim. G still requires sustained ordinary-time
closure, long100scale, representative real work/HOT and current-artifact delivery.

## Fixed behavior and verification

R30 retains complete recipes, material dependencies and batch bounds, removes
unconditional logs256/resume192 and planks64/sticks64. Zero stock policy retains
recipe authorization; accepted economic demand owns production. Shared attended/
automatic batch sizing rounds positive needs up to a complete bounded recipe
(e.g.2needed sticks admits4output). No free wood or extra starter equipment.
Bakery forecast previously charged one recipe while supply grouped21; valuation,
capacity and reserve lead now charge full operation work like ProductionStationClock.
Transport/service latency remains separate; no invented timeout was added.

Focused demand/forestry/allocation/station/fixture tests and adapter/pilot compile
PASS. Bakery clock agreement PASS. Corrected costs changed a conditional-quote
fixture's preferred tool from stone to iron; explicit historical high iron prices
now establish its stone-negotiation precondition. Same no-phantom-stock, cash/
own-provisions, feedback and codec assertions PASS; production not bent to a test.
Clean detached scoped guardrails/check/build/packaged-JAR PASS10m10:
Frontier1950tests/387suites, NeoForge877/200, zero failures/errors/skips.
Unfiltered3cb check was interrupted after8minutes CPU-bound in untouched inactive
HiveMobilizationProcessTest.oneRetainedParentSurvivesAssemblyTravelHotContactRestartAndReturn.
Scoped final gate explicitly excludes ONLY that method via retained init script;
source preserved. Do not call the unfiltered gate green. Counts/logs in build/
wood-demand-and-latency/{release-counts.json,release-scoped-verification.log}.
Previous broad native smoke remains red3(old execution-order diagnostic, fixed-tick
patrol readiness, inactive hive timeout); earlier relevant storage/body56 and
production/economy55 passed. No new native campaign for this policy follow-up.

Updater root cause: hosted bytes changed without refreshing index.toml/pack.toml.
3712 adds scripts/validate-pack-index.py, publisher/validate wiring and refresh.
Verified all158 indexed files by actual HTTP; again afterr30,0mismatches.
Current index SHA256769166e4c2ad0f6f957c2207cd09d37021d4c5a9e3e2d548491f1196e7a2f8b8.
No checksum validation disabled.

## Established lag diagnosis / remaining work

Retained oldr275b/r29 world, UUIDff96cde5-c509-4bb3-9bd5-5e00b4ae5dba,
runtime7406a8b8f. Evidence build/server-economy-r275b-check/ and
build/wood-demand-and-latency/{findings.json,cold-before.jfr,predeploy-delta.json}.
Minecraft20TPS while canonical17.21ticks/s and pending2100->2824 over260s.
Later1295s counter delta:23913canonical vs25896host ticks;106362WAL forced groups
(~4.45/canonicaltick),19353preparations/225.76sexecution; pending3988->5971.
Canonical engine yields on pending calculation or unpublished WAL predecessor.
Server thread stays available; frequent serial publication gates still limit time.
StationWorkProcess COLD moves one cell per20-tick work wake instead of common timed
ActorMovement. It DOES use shared route geometry; this is temporal execution
inconsistency. Source proof explains baseline slowness, not every observed delay.
Bakery load/delivery stages lasted3500-5400ticks with real grain/fuel available.
45s same-JVM JFR: economic reviews survey retained field/forest land; commit/
validation cost; recorded FileForce5.34s; navigation workers mostly parked. Server
parks were natural tick waiting, no blocking future join proved. Exact cache
churn and additive component attribution remain UNCONFIRMED. Correct next repair
is coherent common COLD movement + publication frequency and review/terrain reuse;
no speculative fix or claim that demand change removed lag.
Old economy: persistent hungry Red/Hearth/Iron, bread carried/claimed; real jobs
advance, not global freeze. Money conserved1200, concentrated in3towns. Autonomous
COLD wood production1544planks/900sticks observed. No iron output observed, not a
proven defect. Current iron reserve already0(inheritedr25), previous64claim corrected.

## Operational lessons and tools

Initial systemctlstop closed old JVM without native save confirmation; guard
stopped deployment before installation. Old world recovered statusok at376468,
then Minecraft RCONstop confirmed all dimensions saved and exited before install.
Oldr275b retained; operations-map now documents native stop before clearing unit.
Never run old r275-specific helpers. Task helper deploy-r276.py is identity-bound.

Prior r29 wood physical proof:54actions/5inspected frames,1log->4planks->8sticks->
1ironaxe, arbitrary INPUT7/8, idle burn expiry/reopen/resume, exact pickup; isolated
restart and live full-pack pass. Details docs/wood-production-and-combustion-plan.md
and build/wood-native/. Quark replaces vanilla stone-tool recipe IDs; explicit
ordered alternatives validated against complete inputs/output, no alias inference.
Split native runs require explicit current pack via
FRONTIER_V3_PILOT_GRAYBOX_DATAPACK_DIRECTORY; neighbouring fixture pack is stale.

JDK21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2; runtime22
/home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java.
RCON serial: node build/forestry-native/query-runtime.mjs <properties> '<command>'.
Never print secrets. Client on-demand20FPS, stop client/display after named check.
Selected release/serverops/client/engine/performance skills read; reuse unchanged.
ModLens MCP now available (pm_modlens_project); exact engine NoiseColumn/Heightmap code inspected for terrain generation. CLI fallback also available.
