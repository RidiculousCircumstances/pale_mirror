# Continuity — missing-chunk fix verified in private world

Main is SOLE EXECUTOR; NO SUBAGENTS. Broad natural-world/economy implementation remains
PAUSED and incomplete. Latest user explicitly requested deploying the verified world
onto the MAIN server. This authorizes the scoped world/artifact transfer and main
startup for player access, overriding the prior MAIN-off restriction; it does NOT infer
resumption or completion of broad economics work or any push. Canonical AGENTS/protocol
and active work order apply. This is the sole active ledger.
Detailed investigation/older acceptance receipts:
`docs/archive/continuity-20261109-queue-fix-investigation.md` (links older archives).
Retained skills/manual: Serena initial, server ops, release, performance, client
investigation, engine source, visual, Foundry. Private Xvfb is not human/M3 acceptance.

## Active correction — sterile terrain and plants inside floors

Latest user requires NO external settlements/mobs (sterile as before) and reports grass
inside ALL first floors, including through stone. User supplied3515,78,2986 for the
external houses. Main rd is in the custom dimension; previous provided entry3520,2816
is Stonefield, NOT Northwatch (3584,2368). Correction communicated.

Read-only bounded Anvil inspection625 existing chunk addresses/four saved region files
proves minecraft:village_savanna at start220,187, box3442,66,2931..3576,76,3066 containing
reported XZ. Also native mineshafts/trial chambers/stronghold/Terralith ruins. Receipt
IMPL/source/build/natural-world/evidence/sterile-village-anvil.json. Private SOURCE
server.properties had generate-structures=true; MAIN false cannot remove/policy-convert
already generated saved structures. This was a world-preparation/delivery defect.
No deletion, repair or outcome injection performed while diagnosing. Main31a35 remains
running for human inspection; private OFF. Current bounded RAM watcher session94021
(memory-watch-sterile-fix.py,60min cap) is ACTIVE; don't overlap heavy gates and pilot.

Source-proven grass gap: BuildingSitePlan.compile only clears non-EMPTY collision
above max(grade,natural). Short/tall grass have EMPTY shape; V1 InitialSitePreparation
names trees/leaves only, so thin plants are not initial AIR work. Known-shape genesis
placement intentionally suppresses plant neighbour updates to preserve complete doors;
leaving grass after its support becomes stone explains unsupported plants. Need focused
reproduction/actual sampled plants, versioned plant-clearing permission, reusable owned
site work, original foreign-solid/fluid/unknown refusal, intact r38/r39 histories.

Implementation complete, pending clean build/private world/client and MAIN deployment.
New r40 preserves r39 and adds V2 initial plant AIR preparation, including EMPTY-shape
native grass/flowers. Saved WorldOptions must disable structures before genesis; actual
flag is fingerprinted. Selected V3 server suppresses original noise mobs and rejects
unverified Mob admission in all dimensions, preserving exact canonical actors.
ROOT installer sets generate-structures=false for fresh worlds. No baseline override for
this actual generation change. New fresh seed140 world will preserve current r39 save.
37 focused JVM tests PASS; packaged JAR verification PASS. Native building-authoring
12/12 PASS, including actual unsupported tall grass over stone followed by explicit AIR,
and retained complete-door/foreign-postimage checks. guardrails PASS in same55s run.
Logs /tmp/pm-sterile-{focused,native}-gates.log. Actual old saved plants receipt
build/natural-world/evidence/sterile-house-plants-before.json proves short grass over
cobblestone, e.g.3519,67,2377, undeclared plant but authored stone below. Broad economics
remains paused; no subagents. Source and PACK have scoped WIP awaiting reviewed commits.

## Checkouts and current candidate

IMPL Gitroot `/home/rd/proj/pm-f06r3-facility-lane-recovery`, source `pale-mirror/`,
branch feat/natural-world-settlements-20261109. HEAD
31a35fcc22b63ddce54a03fc4e00dea0dd9c5f6c, tree
cbf7afbc6d9fa1dc94cb55d28ec56490025023a6. Tracked CLEAN, unrelated `.serena/` preserved.
Clean detached build `/home/rd/proj/pm-natural-world-queue-fix-20261109/pale-mirror`
at exact31a35, JAR SHA256
0b287d9b4b75569ef656b0f95cea73dff22f67d8a70c4dd96583ab6bd4aa7b7c.
Scoped commits: e61708246 consumption-driven queue/client snapshot;7abf273ea strict
neutral-artifact compatibility;db92badbc matching view-only fast path;6e47656fa bounded
probe diagnostics;0b510a33a withheld-chunk priority;4c2a279bd canonical predecessor
admission guard;31a35fcc2 view-demand/source preparation lifecycle.

PACK `/home/rd/proj/minecraft`, HEAD0431dbeabdc148809d947237e467658ee6d5a6c6,
branch feat/natural-world-20261109, no remote; tracked CLEAN, unrelated `.f0v-baseline/`
preserved. No source/hosted publication; private install/preflight/verify use ROOT scripts.
GOV `/home/rd/proj/pm-governance`, main1699df83f, extensive unrelated WIP retained.
Index STILL only preexisting architecture2+/1-; never stage the whole architecture file.
Owned ledger/order/report/archive edits remain WIP. r39 report is a draft.

## What was fixed and proved

Initial missing chunks were server-native-ready but PM handoff waited for unapplied
COLD forest geometry (extracted log still native log). Sodium requires data/light in
all9 neighbouring chunks, explaining larger rectangular holes. No renderer fault proved.
Original offered256/consumed1 queue reproduction starved cells indefinitely. The queue
now rotates only consumed work and preserves an unconsumed suffix. Current tracked
not-yet-presentable chunks receive preferred turns; presented HOT work retains fair turns.

Further source/native RED established that canonical PREDECESSOR refusal still consumed
queue turns. New preparations/probes now wait for the predecessor; already fenced
windows retain their own authority/durability completion. Matching actual SETTLED
view-only sources need no custody; native ticking transition requeues HOT admission.

An actual bounded visit WAL finally proved a DIFFERENT border-source withdrawal loop:
d94bdfde-741e-41f2-9764-0428d4e4da3b and da6a07e3-8255-4b86-8bf3-7e62a04b3603
at220,168 made19/18 WITHDRAW_PROJECTION cycles in one stable prefix. Earlier lease-null
sources were NOT proof of that loop. New preparation admits only ticking or actually
player-tracked chunks. Forestry/extraction retain PREPARING source geometry while its
footprint is tracked; leaving demand preserves the old proven unwritten withdrawal.
No force-load, world repair, foreign overwrite, new loot, gate bypass or schema change.
Per-chunk diagnostic samples use256-entry LRU: null is not proof never visited; retained
sample counts are not whole-session totals.

Whole-PM-JAR generation fingerprint initially rejected the compatible update. Explicit
property `pale_mirror.frontier_v3.generation_baseline_jar` now uses retained exact C7
bytes ONLY after bounded ZIP hashes prove all changed entries are specifically reviewed
post-generation scheduling/owner or client/provenance-tooling classes. All generator,
bootstrap, mixin, resource, dependency and metadata inputs remain exact; other mods/config
remain LIVE. Both identities log. No provenance files rewritten. Retained read-only
baseline (DO NOT delete/change):
`/home/rd/proj/pm-natural-world-release-cache-20261109/pale-mirror/pale-mirror-neoforge/build/libs/pale_mirror-0.3.0-SNAPSHOT.jar`,
SHA25602856570676994fa23907a50bcdb6f27ad36620659ec41c608d82643af738edf.
Preparation-source SHA unchanged345f2276d446d2b9f2e3c8d7e9418efecfbd9bf8b545c85b1dcf68269b920fcb;
manifest SHA unchanged2e51116ff62a828365ac2ff73bb133855baa6bd65b9d6bf82b32788e7ff46507.

## Verification and evidence

Evidence root IMPL/source/build/natural-world/evidence. Final result:
`queue-view-demand-fix-result.json`; gates `queue-view-demand-gates.json`.
Current29 focused JVM +8 forestry native +4 extraction native PASS, guardrails/JAR
verification PASS; clean detached build PASS12s. Includes viewed non-ticking hold→leave
withdrawal, no-demand/no-transaction, matching HOT admission and delayed canonical append.
Ancestor e617 fresh full affected gate946NeoForge JVM/487native PASS10m52s remains
identity-bound reused evidence, not a full latest-candidate/milestone green claim.

Final graphical run8df48f15-07cd-44e8-aad0-066c2e1af45e PASS54actions/9frames, actual
frames/contact sheet reviewed. ALL11 previously blocked chunks READY. First/stable town2,
stable town1 and ready/stable town2 return each received225/225 queried chunks, with
zero uncompiled top sections in inner11x11. Native loaded/tracked controls prove four
stump AIR postimages, six further border chunks and cycle chunk220,168 READY.
Current90s visit WAL had each cycle source exactly1PREPARE/1CONFIRM/1RELEASE and NO
withdrawal. Global1 withdrawal is not a repeated loop. Capture ends before final stable
return; do not claim full-session transaction totals. Entry still needs normal loading:
first cold entry→ready42s; town1 stable and returning town2 have zero missing chunks.
This closes persistent-hole recurrence, NOT instantaneous cold-entry performance.
Client analysis/controls/decoded journal/contact sheet paths are in final result JSON.

## Live state — user-authorized MAIN transfer complete

Latest user “разверни мир на основном серваке” explicitly authorizes MAIN transfer/start
for access, independently of the paused broader feature. Private source server was
normally stopped15:46, ALL dimensions saved, no players online. Its world remains intact
and private service is OFF. Source world was NOT recreated:1126 files copied atomically
to `/home/rd/far-frontier-server/natural-cache-seed140-20261109`, every SHA256 verified
before rename AND after installer. Previous northwatch selection/older worlds preserved.
Existing operators retained; no new grants, player inventory edits or forced economics.
Main runtime rollback inputs archived under its `.far-frontier-installer-cache/main-world-transfer-20261109T104635Z/`.

ROOT installer/preflight/fresh verify PASS for exact clean31a35/unchanged Visuals. Active
mod hashes/config match private; two properties files restored to source bytes after
installer (order/comments differed). C7 read-only baseline pinned inside MAIN runtime
`.far-frontier-installer-cache/generation-baselines/pale_mirror-c7d0f7590.jar`; same bytes,
all strict provenance checks passed. World generation source/manifest hashes unchanged.
MAIN `far-frontier-v3-live.service` is ACTIVE on all interfaces25565, invocation
692364cf42024c8497ae9b48ed1ea85a, wrapper via systemctl, JavaPID926697. Start15:46:42.
Native20TPS, actual2–6GiB heap verified; existing main generational ZGC retained.
Final native save-all flush succeeded, requiredConflicts0/preparingReplicaScopes0,
2 settlements/60 residents. Idle0.2ms is not a loaded-workload claim.

Main full-pack run87220e12-2eb7-483e-9ded-0736cdeb6058 PASS54actions/9frames; contact
sheet reviewed on actual main endpoint. Stable town2/town1/return225/225 chunks, no
uncompiled top sections in inner11x11. Exact artifact/world/service binding in
`evidence/main-world-transfer-result.json`; world-copy.json, deploy-verify.txt,
final-verify.txt and contact-sheet.png share prefix main-world-transfer.
One final RCON `list` returned a performance diagnostic unexpectedly; marked invalid for
player-count evidence, no cause established and no production fix inferred from it.
All task pilots/displays/HTTP/test JVMs exited. Deployment RAM watcher28348/PID915326
stopped after final capture:40samples, minimum available32.2GiB/final37.7GiB, zero pressure
alerts. No active task profiler/sampler. Human clients untouched. Broad cut acceptance
remains open; this is an authorized world deployment/retest, not complete economic release.

Connect LAN192.168.0.103:25565 (usual main port, no SSH tunnel). Source custom dimension
`pale_mirror:frontier_graybox`; a newly joining human may start in Overworld. Existing
operator rd can use `/execute in pale_mirror:frontier_graybox run tp @s 3520.5 67 2816.5`.
Actual main client matrix observed stone-brick road floor at3520,66,2816; highest native
surface66, so entry feet67. No automatic login transport was added.

Java21 `/home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2`; serverJava22
`/home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java` (JRE lacks jcmd;
Java21 jcmd attached successfully). RCON existing Node query helper, sequential; never
print password. Installer appends4–12GiB heap overrides: restore/recheck2–6GiB on install.
Source/PACK tracked CLEAN; unrelated .serena/ and .f0v-baseline/ preserved. No code or
pack metadata/installer edits, hosted publication or push; unchanged client-required
assets/protocol reuse previous client pack. GOV staged architecture2+/1- untouched.

## Broad paused goal / remaining work

Real terrain/two settlements exist, but food exchange, current-candidate own-harvest
bread terminal lineage, ordinary loaded workload and complete graphical product story
remain unaccepted. First cut uses existing wheat→bread; milling, ration/work rebalance,
automation later. Existing economy alone chooses land/labour/production/trade: no assigned
supplier/buyer, forced shipments, injected shortages/stock, flattening or diagnostic load.
C7 broader full gate Frontier2509/151FAIL known debt remains open; do not call full project
green. Four full-Node baseline failures and legacy Visuals harness-budget debt remain.
Earlier305/p breadth and C7 compressed100TPS outcomes are identity-bound, not new acceptance.
MAIN transfer is now explicitly authorized independently; broader economic acceptance is still open.
