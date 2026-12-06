# Active continuity — 2026-10-26 R274 performance and HOT continuation

## Assignment and authority
User requires systematic fixes for unacceptable tick peaks (target80ms), HOT
caravan/resident pauses and long waits before selecting another action. Main alone;
no Terra/subagents/new goal/push. Standing commit/deploy authority; no source-only
finish. Preserve same R274 to prove recovery, no grants or erased incidents.
Full-pack client20FPS, one at a time, stop between checks. Source evidence first;
no speculative fixes or wall-clock benchmark tests. Canonical AGENTS/protocol and
performance/server-ops/release/client/engine-source skills have been read.

## Current discussion — wood use and accepted combustion model
User reports server seems working, requests design/code audit for wood as fuel
and crafting material, interoperability with other mods, carpenter/station and
sticks+metal tools. Read-only review so far; no implementation/newgoal authorized
for the full wood chain yet. Main alone. pm-modding-research applied/announced;
version-matched NeoForge docs and actual MC1.21.1 fuel/recipe resources inspected.
User explicitly ACCEPTED: fuel stays an item in its slot until ignition; after
ignition it burns for a duration, including idle time; wood burns less time than
coal. Shorter burn is not lower temperature. Temperature/cooling are separate
mechanics if processes need them, not part of this accepted combustion slice.
Replace indefinite storedHeat credit rather than adding a second parallel model;
recipe processing/supply/economic fuel forecasts must agree on timed combustion.
HOT/COLD should use the same simulation clock and retained burn interval, no
per-tick disk writes. Exact ignition/consumption still uses common resource and
Minecraft operation ownership. No source changes since06e399640.
Verified current source: ProductionStations.Machine adds fuel heat immediately
and subtracts recipe committedHeat at START; no time cooling/burn duration.
ProductionCatalog fuels only coal1600 in active chain; custom recipes, not live
vanilla RecipeManager import. ProductionRecipe has ONE ingredient group (set of
alternatives), station ONE input slot: cannot express ingots+sticks correctly
without general multiple-input/port/claim/logistics and planner work. Tool recipes
currently only metal/stone; axe3iron, no sticks. Forestry reserve256/resume192,
not yet a whole wood-consumption economy. No IEnergyStorage/FE integration found.
External: NeoForge1.21.1 IEnergyStorage capability is common electric interface;
Create kinetic speed/stress and burner heat levels are distinct. No universal
thermal/FE/EU conversion implied. Actual recipes:1oaklog->4planks;2planks->4sticks;
ironpickaxe/axe3ingots+2sticks, hoe2+2,shovel1+2. Native fuels logs/planks300ticks,
coal1600, litTime decrements during idle after ignition. Suggested carpenter bench
and crafting chain discussed; multi-input explanation requested. User explicitly
AUTHORIZED starter AXES to bootstrap wood chain (no starter wood, no return of
unrelated starter picks, no manual-logging workaround). Quantity/allocation not
specified yet; choose minimal actual forestry starter equipment during scoped
implementation, not an unrelated live resource grant. Keep mandatory logging axe.
Explain current single ingredient requirement and one physical input port versus
multiple simultaneous ingredients, rather than suggesting a different station
for each ingredient or another executor per resource. No code changes yet.

## Current incident — 21:24 human entry crash (supersedes earlier ACTIVE receipt)
Actual ff4dcf080 server crashed21:24:40 after rd entered at275/74/4 then433.58/71.70/-8.90,
near settlement7. Full crash preserved build/r274-runtime-repair/scheduled-suffix-crash/.
NPE ScheduledNativeTicks.restore predicate from LevelChunkTicks.removeIf. Actual
serverLithium0.15.4+mc1.21.1 mixin loops0..size but OrderedTickQueue getTickAtIndex
isabsolute while poll retains consumed firstIndex prefix: null + missed tail.
This was our earlier b14da2f60 scheduled-update optimization, not newactorwake.
A nullguard alone loses original due ticks behind later duplicates; rejected.
06e399640 replaces bulkremove with public hasScheduledTick/poll/schedule, polling
only through duplicated keys and retaining unrelated exact ticks. No Li internal
API/remove/suppression/reset. Existing nativefixture nowregisteredBlocktypes,
partial samepriorityqueue tail; OLD code+exactLiJAR reproduced identical NPE in
lithium-suffix-before-fix.log; FIX+Li56PASS lithium-suffix-fixed.log; vanilla56PASS
andguardrails/JAR/packagePASS native-suffix-vanilla-gates.log. Localinitreceipt
lithium-native.init.gradle adds installed pinnedJar via runtimeOnly existing native
harness. Earlier fixture didn't load serveronlyLi and clientdidn'ttriggerbranch;
previous scopeinsufficient. No newtestsuite/pack dependency. Report committed.
IMPL clean06e399640, RELEASE clean detached06e399640 releaseguardrails/package
PASS build/r274-native-suffix-recovery-release.log. Already-stopped crash recovery
deploy PASSnative-suffix-recovery-deploy: process1724603, SHA512
101b4cbad78160401a80069fd7d189339ec707a3599e0828e6adbdf5165b38087f1785361e885274c9615de54b884f95f899f13ae6afbc2e4ca02d1e1284bd8e.
Same R274 world/UUID/schema as below; no reset. ServerUP withLiunchanged.
Initial native-suffix-live-result FAILEDmethod: targetY72wasair, creativeobserver
felltoY64, exactvisitneverready120sec. Source confirmsvisitrequiresactualfeet.
No product crash/quarantine duringthatvisit; NOTcountedPASS. Ownclientautostopped.
Corrected native-suffix-grounded-live-result PASS11actions/run988c2ad7-6035-463c-a6de-81d2e7e98fd2:
x433/y64/z-9 actualloadedfeet (sameX/Zcrashregion),60secvisit, knownfar-575/64/24
10sec+visitsettle,return60sec. This proves two spatialvisits, not a separately
asserted allactorcanonicalCOLD boundary. summaryat400074/401842: oldkernel1unchanged,
scene0/inventory0/no newquarantine. Both frames inspected: fullyrenderedClearwater
townhall/field; exactresidentanimationnotassessed. One20FPSclientautostopped, no
ownclient/gradle/JFRleft. Terminal native61.757ms/ready50.893ms; ordinarydebt667
(earlier854): residualsimulationthroughputNOTclosed by crashfix. Postclientmetrics
native-suffix-post-client-performance.json retained. Source/releaseCLEAN06e399640;
roottrackedCLEAN with unrelated .f0v-baseline untracked. ServerACTIVE1724603.
No automaticpush06e399640 (sourceoneahead); priorff4dcwasexplicitlypushedalready.
No goal/agents/reset/grants. FinalexplainLioptimizesnativeMinecraft, our integration
assumedbulkremove semantics, oldfixturesdidn'tcoveractualserveronlyscheduler+partial
queue; exactreprobeforefixandbothnativevariantsafterfix. Don'tclaimallpauses or
universal80msclosed. Currentcrashrepaircompleteanddeployed; residualdebt/older
spikesremainknownbroaderwork.

## Exact locations and deployed identity
IMPL /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror, Git root parent,
branch feat/baker-carry-orders-20260926 CLEAN HEAD06e399640 (one ahead origin).
RELEASE /home/rd/proj/pm-r242-economic-release/pale-mirror CLEAN detached06e399640;
build/r274-native-suffix-recovery-release.log guardrails/JAR/package PASS.
PACK /home/rd/proj/minecraft HEADcfdc160 tracked CLEAN; unrelated .f0v-baseline retained.
Governance has unrelated WIP; edit only this ledger, never stage all.
Runtime /home/rd/far-frontier-server, user unit far-frontier-v3-live.service.
World frontier-v3-r274-hot-continuation-20261026, UUID2716ea9c-3358-49af-8ac1-ac5fd4c5bb78,
seed126/profile frontier-v3-forestry-graybox-r28, schema307/nativefield11/journal6,
definition a30bc402d50e55bf803066fb5913e138b828b4a5c1fa5aa3e4b205d375432fa6.
06e399640 stopped-crash same-world deploy PASS build/r274-runtime-repair/native-suffix-recovery-deploy;
MainPID1724603. SHA512
101b4cbad78160401a80069fd7d189339ec707a3599e0828e6adbdf5165b38087f1785361e885274c9615de54b884f95f899f13ae6afbc2e4ca02d1e1284bd8e.
No reset since R274 creation; R272 preserved offline.

## Durable report / completed repairs
Source report docs/runtime-boundary-r274.md owns detailed causes, fixes and
verification references. Ignored receipts/scenarios/JFR under build/r274-runtime-repair.
Earlier fixes: exact unused field/meal effect departure recovery, actor inventory
fences; startup cleanup; expected storage images; async ordinary cleanup/autosave
while preserving pre-effect force; native scheduled environmental callback admission
and exact vanilla pending-tick suffix restoration; forestry empty-region fastpath;
complete geometry/passages and field obstruction proofs; worker ActorMovement
progress and HOT harvest retained hints only. One old kernel incident75502 remains
first=last; no claim of zero retained conflicts or deleted history.
73acaa598 fixes ambient post-publication arm and AbstractHorse grazing outside NoAI
under exact shared goal permission. e09e7a651 wakes existing actor probes on exact
ActorBodyPresent and budgets boards between updates. fd55a0b1e local land/read-witness
reuse preserves unknown/protected facts and exact-state admission;65015f42f corrects
production descriptors reconstructed by value, and adds exact continuing navigation
orders through existing activity capability port.8c11d56ab revokes field goals during
pending work/mutation/conflict. No field branch in generic navigator or larger TTL.
d73092332 removes nested scene pass whose unfinished suffix was lost by outer pass;
all7 closed scene families are separate stages in ONE physical registry and budget.
173605553: bounded cooperative suffix review BETWEEN complete mining source regions
on HOT exit. Fresh state/chunk checks; partial proof never grants COLD. Native unload
still captures final complete image, shutdown still drains. Retryable ambient
cancellation uses exact-actor durability polling, not a global blocking persist.
One-shot body release and actual unattempted insertion rollback keep their separate
barriers: not claimed eliminated.20focused cancellation/durability/cursor/witness
checks +56native shared-storage/lifetime/field and guardrails/package PASS in
departure-scoped-check.log. Initial accidental broad default scene suite exposed
fixed-tick patrol fixture failures then was stopped(143), not counted PASS; those
inactive patrol fixtures were not changed. Report retains this limitation.

## Actual evidence / remaining limits
Early ordinary debt grew despite native ticks below80; ready callbacks separately
reached84.8 and112.06ms. Never hide ready work behind native max. JFR proved costly
land discovery; fixed actual production cache identity errors, not smaller searches.
Clean d730 three-minute HOT exploratory flat-pass-hot-result PASS10actions:
236713/debt109/native2458 ->239224/debt57/native4917 ->240246/debt238/native6120;
native67.743ms/ready44.965ms, no new scene/inventory conflicts. Afterwards one84.26ms
body-release tick. Close farmer exploration farmer-close-result PASS8actions,
linked frame inspected,600actual poses resident:6-13 Rosa Stone exactUUID
1cb128e9-c97e-30d3-a5ec-a8eba8defbfe. All600 HARVESTING:RUNNING/work animation,
canonical labour/cell stages continued; only0.0625physicaldistance. Do not classify
all stationary labour as waiting for activity selection. Canonical actor.position
also need not be the current native body position; use observedExact/motion samples.
final-departure.jfr matches clean disconnect19:20:36 native136.90ms,83.89ms in
worksite projection: beforeTurn/captureDeparture decoded many paged witnesses.
Also10.69ms join ambient abandonPreparedForReservation->ledger.persist. These led
to173605553. Earlier19:20:31 380ms includes JFR startup, not a clean product measure.
No hard80ms maximum or universal next-action latency established yet.

## Latest delivered continuation fix and current check
173605553 HOT/COLD exploration departure-budget-hot-result PASS15actions but
FAILED performance target: transition native508ms and1926.94ms outside measured
PM stages; these remain unproved causes. Native source projection longest4.8ms,
not inferred to own entire508ms. Mandatory body rollback still generated80ms
ambient stage. Profiled warmed repeat transition-native.jfr and fresh-process
same-world first-entry.jfr did not reproduce those two big transitions. Initial
JFR-start native99/92ms are separate. Profiles retain ready146.87ms production
fuel transaction (full state/relationship validation, allocations) and120.95ms
production work (cold path linking/deoptimization and traffic clearance search),
plus10–17ms rollback joins. Do not claim all80ms closed or invent one explanation.
No new scene/inventory conflicts. First-entry instant280280/debt320 ->281531/debt122;
recent native maxima6.86/8.26/12.98ms. Farmer6-13 did eat at269502 and return to work,
but meal MOVE was long (overdue1407/3082 before completion), not a latency pass.
Both linked broad scene frames inspected; distant city view is not actor acceptance.
cddd050c2 source-proven next-action fix: physical ambient release returned on
pending DRAINING publication with no continuation, waiting for another actor-probe
round. Existing afterCommand now re-enters same owner after exact lease/body-epoch
revalidation; all physical/cargo gates re-observed, old pose not reused. Final
release publication updates carry cache and wakes existing actor queue, no activity
grant. Two caller-owned duplicate forces removed; sole BodyOperationIntegration
still forces sealed refusal BEFORE undo and complete actor rollback row. No new
queue/TTL or parallel release owner.46focused runtime/actuation/cancellation/probe
checks +56native lifetime/storage/field,guardrails/package PASS:
release-continuation-check.log. Clean detached release and normal same-world
publish/install/fresh verify PASS. Implementation/release clean, no push.
cddd050c2 clean HOT/COLD/HOT release-continuation-hot-result PASS15actions:
native53.472ms/ready45.585ms, ordinary debt131->2, no newconflicts; client stopped.
This is a finite improvement, not a universal80ms guarantee. Both linked frames
inspected earlier; no actor-level visual acceptance inferred from distant views.
f8cb353f2 then fixes meal MOVE native permission expiring after20ticks despite
retained exact meal execution. Existing capability port now can validate one of
its permitted current goals; meal validates exact portion claim/generation/phase,
service/waiting destination and access/exit claims. No meal branch in genericnav.
HOT order now names claimId (actual activity owner), not resident surrogate. COLD
saved-route schemas unchanged.32focused incl architecture+45native navigation PASS
meal-order-final-check.log, clean release/deploy PASS meal-order-deploy.
Actual targeted retained-meal-motion exploration FAILED: exactresident6-12 MilaMoss
UUID2fb26d31-89f7-381a-93e3-b2b4807de1f9 had NO body/BLOCKED admission, not harness
fault. Old retained meal claim:resident-meal-6-12-48087, starving from oldsimday;
canonicalpose(-611,65,-19); reconstruction wrongly proposedgroundsupport63.
Read-only RCON under naturally loaded client confirmed stoneY63, blue_concreteY64,
airY65/Y66. blocked-body-column-confirm-result PASS4diagnosticactions records
actualBLOCKED; no acceptance claim. blockqueries blocked-body-native-block.json.
88c8b5105 common body controller now preserves positive native original contact
before considering verticalsettlement toward older surveyedfloor; diagnosticuses
samepolicy. Native body-contact fixture tests blueblock forbidsfall; removeblock
thenexisting reconstruction togroundstillworks. No horizontalrelocation/birthgrant.
Also source-proven shared layering defect: HOT actor-movement and meal waited on
COLD known-route queries although those should be advisory hints. Shared new
FrontierV3NativeRouteHint makes typed unavailable hints optional; exact goal,
service/movementpermission, nativeboundaries/collision/pathproof still mandatory;
invalidcontractexceptions propagate. ActorMovement arrival usesdeclaredlegalgoals
whenhintabsent. COLD routes/validation/schemaunchanged.15focused carrier/actuation/
mealtests +25native bodylifetime,guardrails/JAR PASS native-origin-hint-final-check.log.
Source/release clean88c8b5105, normal sameworlddeployverified. No push/reset.
88c8b5105 near meal check materialized Mila at(-610.5,65,-18.5), still MOVE/STARVING;
not an eating pass. Camera LOS occluded earlier observation. Logs prove
native_approach:awaiting-permitted-destination. Source contradiction: meal no-hint
branch canReach preflights bypassed common courtesy and repeated up to8 searches.
50c659fc5 routes this through existing ServiceApproachNavigation.waitOutside, with
geometry-only destination availability, outside-service scope and stable bounded
waiting selection. Shared waiting goal carries exact caller execution owner/phase/
generation so activity capability can grant continuing native movement. Never
awards service arrival; meal direct entrance still requires admission+near target.
14focused scope/actuation/meal +45native navigation, guardrails/package PASS
build/r274-runtime-repair/meal-shared-approach-check.log. Initial compile missed
existing native waitingGoal fixture signature; updated, failed run not counted.
50c659fc5 normal same-world deploy PASS shared-meal-approach-deploy:
MainPID1530045; SHA51222a3bd18a98acf5faf53b22ce80c9e0209d5d2fc3a7d24486d100ead74f8d8165a3117c7dc298e608dc885d19f53e8121b9e0efa640ac05ea031a2a20ff71e99.
First terminal shared-meal-approach-result failed (not waived): Mila moved to
waiting area but serviceholder6-15 still TAKING. It later ate/cleared access.
Continuous meal-service-continuation-result PASS10actions/run344499b3-624d-4c18-a6c4-43af33c35d2b:
at364078 MilaNOURISHED/satiety888/mealNONE; native65.801ms/ready50.532ms, debt425.
Earlier debt671->176 at361660 was finite recovery, not monotonic/entire debtclosed.
Both frames inspected; show settlement/field from partially obstructed observer,
not exact actor animation acceptance. Client stopped automatically.
ff4dcf080 then fixes common inspectCurrent Pending:DURABILITY returning without
continuation. Callback validates living indexed same object/bodyepoch/captured
residence and wakes existing observer only. Connected admission audit: ambient
lease prepare now wakes exact unchanged lease on publication; common native
insertion prepare+applied receipt futures wake current world/body/residence on
server thread (no insert/grant). Existing cursor distinguishes coalesced exact
wakes from budget-deferred census and alternates ACTUAL probes between lanes;
selection alone doesn't consume, repeated awake actor can't starve census. Same
observer owner, not another scheduler/activity queue. Source report updated.
25focused probe/lifetime/actuation +25native bodylifetime, guardrails/JAR PASS
ready-body-continuation-check.log. Earlier inspection-only25native pass retained;
changed-connected gate above is final. RuntimeDurability/BodyInsertionJournal
name filters matched no tests; NOT claimed as extra checks. Tests actual6+11+8.
IMPL cleanff4dcf080; RELEASE clean detachedff4dcf080 guardrails/packagePASS
build/r274-ready-body-continuation-release.log. Normal sameworld deployment PASS
ready-body-continuation-deploy/deployment.log/deploy-verify.log, exact world/SHA above.
Final fullpack20FPS ready-body-continuation-result PASS8actions,
runaf51e053-443e-4522-a24b-d5c5c04a5955.35serial actor samples over41.75sec after
setup: Mila alreadyHOT/INDEXED first sample, remainedNOURISHED; actual native
positions/targets changed, assignmentCOURIER->IDLE. Do not call that independent
proof a shipment settled (assignment alone insufficient). Origin/custody changed
since earlier65sec multi-roster admission, so NOT a matched65x timing comparison.
Terminal mealNONE/NOURISHED, no newscene/inventoryconflicts, retainedkernel1 stays.
HOT terminal native51.466ms/ready54.637ms, debt30 (intermediate0); after disconnect
ready-body-cold-performance.json native76.635ms/ready54.637ms, debt0 at377884.
Both linked frames inspected: settlement/field view, no claim exact actor animation
acceptance. Client stopped automatically; no task client/gradle/JFR left running.
Source/release trackedCLEAN. PACK trackedCLEAN, unrelated .f0v-baseline untracked.
User subsequently authorized push: origin/feat/baker-carry-orders-20260926 now ff4dcf080, HEAD/upstream divergence0/0, sourceclean. No reset/newgoal/agents. Server ACTIVE; native connection-reset at clean pilot
exit is retained as transport log, not kernel/scene quarantine. No newquarantine.
These finite HOT/COLD checks meet80ms in current process, not a universal bound.
Earlier nonreproduced508/1926ms native and historicalready146/120ms remain retained
unresolved evidence; first materialization/any resident's selection latency not
universally established. Follow actual next symptom/profile, no speculative broad
rewrite or repeated proofs with no new question. Final report must name actual
commits/deploy/current finite result and avoid claiming all pause sources closed.

## Tools
JDK21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2; runtime22
/home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java. jcmd/JFR work;
strace OS denied, no escalation. Streaming JfrAudit.java/JfrWindow.java available;
never expand entire JFR to JSON. Exact task-owned JVM only; exclude profiler startup
from clean comparison. ModLens MCP absent; CLI governance/tools/engineering/modding/modlens.mjs
--query JSON uses actual MC1.21.1/NeoForge21.1.248 frozen compile dependencies.
RCON SERIALIZE: node build/forestry-native/query-runtime.mjs
 /home/rd/far-frontier-server/server.properties 'pale_mirror v3 inspect ...'.
Never print properties/credentials. PMV3_DIAG prefix10chars; split once.
resident_life needs exactID; no inspect conflicts. Analytics192.168.0.103:8093/api/view
(latest.map.missions/latest.jobs), /api/performance; not127. Filter large payloads.
Client wrapper: FRONTIER_V3_PILOT_PORT=25671,
FRONTIER_V3_NATIVE_PROCESS_ROOT=IMPL/build/r274-runtime-repair/private-process,
FRONTIER_V3_PILOT_PROFILE=pack, FRONTIER_V3_PILOT_PACK_DIRECTORY=/home/rd/f06r3-r9-fullpack-client,
JAVA_HOME=JDK21 scripts/with-private-xvfb.sh node tools/frontier-v3-test-pilot/src/run-scenario.mjs
 scenario result. Creative observer; spectator does not demandHOT. Safe citycamera
(-570,64,45); close actor offset6/0/6 works. Exact motion observer requires workerId
and UUID, no nearest fallback. Group observation uses unit-group counterpart.
Deployment helper normal RCONstop/all dimensions saved -> pack preflight/publish/
install -> service start -> fresh verify45s; clean detached RELEASE first.
