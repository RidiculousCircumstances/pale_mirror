# Continuity — natural-world cut, missing-chunk cause isolated

Main is SOLE EXECUTOR; NO SUBAGENTS. Broad goal is PAUSED by user, incomplete.
Latest user explicitly authorized FIXING the isolated queue/catch-up defect. Scoped
implementation, regression tests and private same-world validation are active. Broad
natural-world goal remains paused; no unrelated main-server deployment is inferred. Initial requested push was done;
no later automatic push is authorized. Standing scoped commit/deployment authority
still applies when implementation resumes and acceptance is actually met.

Canonical AGENTS/protocol and `docs/work-orders/PM-NATURAL-WORLD-20261109.md` apply.
Prior full receipts/state are archived at
`docs/archive/continuity-20261109-before-town2-diagnostic-result.md`, which links
older archives. Only this file is the active ledger. Retained skills: Serena initial,
server ops, release, performance, visual, engine source, Foundry, client investigation.
VibeCraft bridge absent; private Xvfb is diagnostic, never human/M3 acceptance.

## Scope and checkouts

First cut: real NeoForge1.21.1 terrain, pinned generation, bounded seed/site search,
two contrasting connected settlements and terrain-aware buildings/fields/routes.
Existing economic owners choose production, labour, land and exchange. No assigned
supplier/buyer roles, injected shortage/stock/orders, forced shipment, blanket
flattening, diagnostic force-loading or second authority. Existing wheat→bread;
milling, changed ration/baking-work balance and automation are later scope.

IMPL Gitroot `/home/rd/proj/pm-f06r3-facility-lane-recovery`, source `pale-mirror/`.
Branch feat/natural-world-settlements-20261109 HEAD31a35fcc2 (full ref in current clean/deploy receipt). Scoped commits: e61708246
consume-driven queue/client read-only snapshot, 7abf273ea strict generation-neutral
artifact compatibility, db92badbc view-only matching-source fast path. 6e47656fa adds bounded per-chunk dequeue diagnostics; 0b510a33a prioritizes
tracked not-yet-presentable chunks on preferred turns, preserving fair HOT work.
Tracked source is clean.
Unrelated `.serena/` preserved. Detached clean build at
`/home/rd/proj/pm-natural-world-queue-fix-20261109/pale-mirror`, latest exact4c2a build completed; current deployment identity is in
`evidence/queue-predecessor-identity.json`.
C7 baseline retained read-only `/home/rd/proj/pm-natural-world-release-cache-20261109/pale-mirror/pale-mirror-neoforge/build/libs/pale_mirror-0.3.0-SNAPSHOT.jar`,
SHA25602856570676994fa23907a50bcdb6f27ad36620659ec41c608d82643af738edf.
Do not delete/change it: current private runtime uses it as verified generation input.

PACK `/home/rd/proj/minecraft` HEAD0431dbe, feat/natural-world-20261109, no remote.
Tracked clean; unrelated `.f0v-baseline/` preserved. Last scoped commit corrects
terrain-search measurement claims; all177 Packwiz indexed-file hashes verified.
GOV `/home/rd/proj/pm-governance` main1699df83f has extensive unrelated WIP.
Index contains ONLY two owned architecture clauses (2+/1-); never stage the whole
architecture file. Own ledger/order/r39 report/current-cut archives remain pending.
Report `docs/frontier-v3-natural-world-r39.md` is a draft, not final acceptance.

## Missing-chunk diagnosis, same server/world

Evidence root IMPL/source/build/natural-world/. Earlier report
`evidence/c7-town2-field-expansion-analysis.json` captured82 all-ready server samples;
those did not exclude intermittent holds in different chunks/times. New joined report:
`evidence/c7-town2-exact-root-analysis.json`, including precise claim limits.

Added bounded READ-ONLY `inspect_client_chunks` to the existing pilot, radius0..7:
actual ClientChunkSource.hasChunk, surface block samples, nonempty/compiled sections,
pose/fog/radius. Never moves camera, requests chunks or dirties meshes. Server stayed
exact c7; client uses c7 plus this uncommitted diagnostic. Compile and51 existing pilot
schema JVM tests PASS; Node carrier validation and invalid-radius controls PASS.
No new client/server mixin remains; temporary packet-event instrumentation was removed
before compilation/use because correlated server evidence answered that branch.

Four diagnostic runs PASS (manifests `visual-c7-town2-*`): client-matrix
20d90806-6a32-4b43-b6ba-aaa610d4d10f; client-matrix-long
bb3705a1-1c15-4db3-84c8-07cfb01ec606; client-matrix-wide
d4bd1dad-6ac8-4418-9b98-921cb03e78f9; view-tick-boundary
be523d90-9e24-489e-bb42-8d2d973ebfee. Key final frames reviewed; not every new frame.
At fixed pose, six missing client chunks became two, then zero in the inner matrix.
The two missing chunks222,178/221,179 were server-native-ready but PM STATIC_CURRENT,
WAITING/worksite_canonical_physical_boundary for named forest trees, nativePending=true.
When forest handoff became READY they arrived and12 neighbouring top sections built.
Wide225-chunk snapshots found12 missing chunks consistently over43s; all10 unbuilt top
sections in inner11x11 had a missing neighbour. Actual Sodium0.8.13-beta.2 bytecode
ChunkTracker.updateMerged requires data+light for all nine chunks; this explains why
one withheld chunk produces a larger rectangular hole. No renderer defect established.

Decoded checksummed saved snapshot2030133/instant135509 and bounded copied WAL using
existing pure codecs. Blocked trees are revision2, one log, extracted mask[1]; expected
air, native3429,66,2803 stillacacia_log (read-only RCON predicate, during received visit).
This is unapplied COLD forest geometry, not an injected field/building edit.
A32-block observer shift did not clear selected chunks by the20s snapshot, though later
WAL showed first PREPARE/CONFIRM for three selected trees. Withdrawal-cycle hypothesis
was NOT established: captured WAL had157PREPARE/154CONFIRM/64RELEASE/2WITHDRAW.

Source-proven queue defect: PendingProjection.batch lines84–89 rotates ALL offered cells
and chunks before WorksiteProjection.tick lines85–89 consumes only a time/write-bounded
prefix. Unconsumed cells can repeatedly lose their turn. Bounded minimal reproduction
compiles the actual production queue, not a copied implementation: offered256/actual1,
1000turns visits only first cell; offered1/actual1 visits all three. Receipt
`evidence/c7-projection-batch-starvation-repro.txt`; carrier ProjectionBatchRootProbe.java.
This establishes the fairness defect independently. No live per-cell dequeue trace was
added; do not claim a measured skipped-cell count or that every live hold is attributable
to that defect alone. Runtime withholding/forest discrepancy/client-neighbour chain IS
correlated. Next repair must advance fairness on actual consumed probes and preserve
unconsumed work, budgets and custody/preimage/durability rules; no gate bypass or repaint.

## Scoped fix progress — live acceptance STILL FAILS

e617 regression RED before fix; 13 queue tests PASS. Fresh affected gate PASS10m52s:
guardrails,946 NeoForge JVM,487 required native,jar/packaged verification. Receipt
`evidence/queue-fix-affected-gates.json`. Includes bounded client chunks/schema checks.
First install exposed strict whole-PM-JAR generation fingerprint rejection before sim.
7abf resolves only explicit verified neutral entry changes against retained packaged C7;
no rewrite of preparation-source/manifest/surveys and no generation guard bypass.
All generation/resources/dependencies/modmetadata remain byte-identical, all other
mods/config/resources use LIVE inputs. 5 focused positive/negative compatibility tests.
World source SHA345f2276d446d2b9f2e3c8d7e9418efecfbd9bf8b545c85b1dcf68269b920fcb;
manifest SHA2e51116ff62a828365ac2ff73bb133855baa6bd65b9d6bf82b32788e7ff46507.
Strict same-world startup accepted; ROOT installer + fresh runtime verify passed.

7abf graphical retest5971556f-192a-4b37-b835-fba158486a99 FAILED: town2 first
214,175 never presentationReady within60s. Do not widen timeout as fix. Saved cut
`evidence/queue-fix-live-cut-decoded.txt`: target tree38916620 revision2/extracted1,
LEASE NULL. Runtime withdrawal loop NOT established for this target.

db92 removes needless source custody acquisition only for actual matching current
SETTLED view-only cells. Ticking transition still requeues and acquires HOT custody;
all changed geometry still requires original owner/preimage/durability. Native positive
and negative fixture RED old then GREEN: 5 forestry-observation native +28 focused JVM,
guardrails/jar verification PASS53s. `evidence/queue-observation-green-gates.json`.
Private normal stop saved all dimensions; exact clean db92 installed through ROOT.
Second graphical retest ALSO FAILED14:39:19 at step4 /214,175 within60s:
782→1180 turns,1→7070 probes,2 prepared/applied/settled globally; chunk pending8,
canonical boundary still tree38916620. Log /tmp/pm-queue-observation-same-world-client.log.

6e47656fa read-only diagnostic uses max256 per-chunk recent samples, forget-on-level-end;
no mutation/authority. Its clean artifact a1f8ce0d0d3de2fcd587802d0f732057ad51fb39ae369b0ca54e09ba2c804b07
installed, fresh ROOT verification passed, same world normal save/restart, invocation
06d1d0193da14b7b8b601c290c9cd87e. Diagnostic carrier30c93f29-0db0-4252-a651-71c66ecc4bea
completed4 samples45s. Four old chunks became READY in15s;214,175 remained blocked,
no retained sample until30s and a5-probe recent sample by45s, lastprobe a healthy revision1 tree/owner_wait.
Global4416 probes versus that recent sample; the max256-sample LRU may evict counts,
so null does NOT prove never visited and5 is NOT a total per-chunk count. Actual packet demand is starved
by already-presented nearby HOT custody work on preferred turns; fair traversal alone
is too slow across broad loaded source queues. Exact rows preserved in
`evidence/queue-probe-client-diagnostics.json`; native sample also retained.

0b510a33a fixes preferred priority to tracked not-yet-presentable chunks; presentation
is a cached scheduling hint only, all original mutation fences remain. Already-presented
HOT work stays in fair turns. New300-chunk bounded regression plus old queue/custody/
compat tests28 JVM PASS, guardrails/jar verification PASS26s. Clean detached build PASS.
Normal stop ALL dimensions saved14:45:40. Exact0b510 installed through ROOT, JAR
SHA25670409ae42793130a5423f4df6b2f775110d3fb512e8dfe7296c88483b5bf9822,
invocation d4ea2b3e84094ac9843c1da272f0c660, Java407219. Fresh ROOT verify PASS.
Carrier2458fbda-f849-47e3-becd-41bbc8d6f6b5 completed42actions/9frames; five old
blocked chunks READY (214,175 ~4s from first query), native naturally loaded checks
proved4 stump AIR postimages. BUT overall visual acceptance NOT met: six other tracked
native-ready pending chunks remain missing across entry/return:217,169;218,169;213,171;
213,172;214,172;213,175. Three inner-edge top sections wait on those neighbours.
Their native per-chunk probes18–373 show owner_wait, so this is another admission hold,
not only distance fairness. Source snapshot after visit shows8/9 blocked trees LEASE NULL;
withdrawal cannot explain those as a proven loop. No unsupported withdrawal fix made.
`evidence/queue-delivery-outer-controls.json`, outer-cut-decoded.txt (latest WAL after
visit contains no boundaries; NOT a full visit trace). Only first town2 stable frame
reviewed;9-frame manifest success is NOT overall visual acceptance.

New source contradiction and native RED: WorksiteProjection continues consuming/rotating
queue probes after beforeTurn or a preceding cell has started an unacknowledged canonical
append, although Runtime.submit refuses new commands as PREDECESSOR. One actual delayed
store GameTest canonicalPredecessorMustNotConsumeUnattemptedProjectionWork failed old
path with an unwanted consumed probe; other5 native passed. /tmp/pm-queue-predecessor-red.log.
4c2a279bd now prevents new preparation/consumption while awaiting canonical predecessor;
retained fenced windows still complete under original checks. Native6 +focused28 JVM,
guardrails/JAR PASS55s; saved red/green logs andreceipt queue-predecessor-gates.json.
Reviewed/committed, clean detached JAR build PASS9s. Normal private stop saved all14:53:12.
Exact4c2a ROOT-installed SAME world; JAR SHA256d6d43d62a5ca435ae5d0580fe783f4f7ff92eaa5e7c8a8c2ae2f28e53e6510a9,
invocation1032f76c76e64233a64fd3a272f4b4bf; fresh ROOT verify PASS.
4c2a extended54-action live carrier FAILED at217,169 after60s. No graphical client
remains. Bounded90s/128MiB visit WAL capture completed WITHOUT rotation gaps, receipt
`evidence/queue-predecessor-visit-wal/capture.json`. Pure checksummed decoding of a stable
captured prefix now ESTABLISHES a real withdrawal loop for OTHER border sources, not
for the original lease-null target: two trees d94bdfde-741e-41f2-9764-0428d4e4da3b and
da6a07e3-8255-4b86-8bf3-7e62a04b3603 at220,168 made19/18 WITHDRAW_PROJECTION cycles
among78PREPARE/37CONFIRM/40WITHDRAW overall. Their advancing epochs to26/24 appear in
`evidence/queue-predecessor-withdraw-prefix-decoded.txt`. Source beforeTurn treats all
non-ticking trees as withdrawable despite view demand, while WorksiteProjection begins
preparation for every loaded neighbour; this repeat load consumes command admission.

31a35fcc2 reviewed and committed coherent fix: admit NEW worksite preparation only for native-ticking
or actually player-tracked chunks; retain existing independent fenced window completion.
Forestry and extraction owners do not withdraw PREPARING geometry while its footprint
is tracked; once demand leaves, existing unwritten proof/release rules apply unchanged.
Strict generation-neutral artifact allowlist deliberately adds ONLY those two reviewed
post-generation owner classes; all generation/resources/dependencies remain exact.
New native viewed-non-ticking hold→leave withdrawal and no-demand/no-transaction checks,
plus6 previous cases: all8 required PASS. Focused29JVM/guardrails/JAR gate PASS;
extraction native4/4 also PASS /tmp/pm-queue-demand-extraction-gates.log.
Clean detached candidate building before ROOT same-world install.
Main/private both OFF after normal same-world save14:59-ish; no clients active.
Next: finish clean build, ROOT install SAME world, repeat all11 chunks, native
loaded controls, actual frames, bounded WAL discriminator. Acceptance still OPEN.
RAM watcher session37594/PID32866 bounded until15:49, available44GiB/fullPSI0.
No reset/publication/push/force-load/stock or provenance edits.

## Retained acceptance and open work

Clean c7 full gate finished44m01s: guardrails/JAR verification,324domain,942NeoForge JVM,
487native,79Visuals JVM+40native PASS. Frontier2509/151FAIL; all names previously failed,
147 exact messages, three collection display-order differences, Clearwater later assertion
independently reproduced. Four old cache-identity failures now pass. Actual original-baseline
reproductions cover150/151; remaining unchanged extraction fixture also failed305 but was
not separately rerun. Never call the full gate green or151 baseline-reproduced.
Receipts: frontier-full-gate-c7d0f7590.json, head-baseline-frontier-debts.json.
Four full-Node failures reproduced at baseline; separate legacy authored Visuals harness
budget failure remains explicit. See archive for exact scopes/paths.

C7 initial genesis strictly verified80177 block/NBT postimages in1363 chunks and566
pedestrian route edges. Initial lower-door neighbour-update defect fixed using complete
known-shape application and postimage checks; completed worlds never repaste.
C7 fixes repeated immutable survey snapshot identity changes and clustered tile lookups;
same-checkpoint repeated clearance16–37ms→2.4–3.8ms, not a whole-world speed claim.
Old profiler506/850 navigation samples; new different-phase JFR217 samples with only1
KnownLocalAccess sample. No active profiler; do not compare these as a speed ratio.

C7 layout scenario47actions/12frames passed before and after an extra COLD day without
restart; overall overview-hole acceptance remains OPEN. COLD-return run6942f064-4a5d-43c7-
a870-225332c99cf8; only3 of its12frames reviewed before pause (later diagnostic frames
are separate). Relative request1 owned22257→46257 and COMPLETED exactly; native100TPS
was temporarily used for functional time compression, restored20 before clients.
Not ordinary-TPS evidence. Both parties retained paid48oakplanks+35sticks at48219+, with
zero retained/inventory/scene conflicts. Food trade and current-candidate own-harvest
bread terminal lineage remain unverified. Earlier305/p bread evidence is identity-bound,
not current-candidate acceptance. Normal c7 save/restart, final loaded workload and
ROOT publication/install/fresh startup verification remain required.

## Live processes and RAM

MAIN far-frontier-v3-live.service `/home/rd/far-frontier-server` remains INACTIVE.
Selected northwatch-natural-seed140-20261109 has installer datapacks only, never booted;
old305 staged JAR and old restaurant world preserved. Read-only c7 deployment preflight
passed; no final publish/install/start has occurred.
Private runtime/process details are in scoped progress above. Old C7 watchdog crash
occurred under severe concurrent host RAM pressure; precise cause remains unestablished.
All graphical clients exited. No profiler or test JVM active at last scoped update.
Future heavy gates use2 workers and never overlap with a graphical client. Swap7.8GiB
used is not active pressure by itself; monitor available RAM and PSI.

Java21 `/home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2`;
serverJava22 `/home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java`.
RCON existing `node build/forestry-native/query-runtime.mjs <runtime>/server.properties
'<command>'`, sequential, never print passwords. Normal stop requires all dimensions
saved and JVM exit. Retain disputed worlds/evidence; no provenance rewriting or repair
world edits. Pilot full-pack launch/cap6G/private-display commands are in the archive.
