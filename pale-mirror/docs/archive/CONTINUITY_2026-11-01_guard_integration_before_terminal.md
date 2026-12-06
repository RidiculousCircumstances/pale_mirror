# Active continuity — 2026-11-01

## Current assignment — peaceful guards
User accepted the proposed peaceful guard design and authorized implementation
2026-11-01. Main alone, no subagents/Terra/push/APIgoal. Implement end-to-end,
verify meaningful negatives/recovery/HOT-COLD, commit and privately deploy.
MAIN stays explicitly STOPPED; new task does not implicitly revoke that stop.
Disposable test worlds may be reset; no backwards compatibility required.
IMPL /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror, Gitroot parent,
branch feat/baker-carry-orders-20260926, clean source HEAD8e57b805c on top of guard commit9cb3571f1a43f9c70c7696523189162c4efb16a2.
RELEASE clean detached8e57b805c; /tmp/pm-guard-release-final.log in progress.
Prior9cb release build+guardrails/JAR PASS2m59,888NeoForge tests/0fail. No deployment started; PACK trackedclean.
MAIN/100town/50town all remain stopped. No subagents/push/APIgoal.

Target: two existing residents per enabled r31 settlement, peaceful GUARD appointment,
real settlement-owned/actor-held swords. Zero genesis swords. Existing forge recipe
2ingots+1stick→1sword; no combat AI or artificial standing wear. Labour rules target2
creates finite demand before staffing/equipment availability. Shared demand now separates
capability/availability from operation wear; old tool work thresholds preserved.

Implemented WIP: GuardDuty retained in StrategicPlanState; schema314; explicit owner,
role/wire tags, closed process+payload+UAE+movement+service+equipment lifecycle adapters.
Existing staffing/navigation/custody/physical fence owners do actual work. Persistent
assignment survives meal suspension; guard uses actual pose. Unserviceable sword returns
through shared equipment return/storage; appointment releases after clearance; repair
reuses existing forge. Player PREPARED departure uses shared equipment cancellation.
Guard relationships derived, no second resource/actor/route owner. Plan doc
IMPL/docs/frontier-v3-peaceful-guard-plan.md.

Verification: canonical complete forge(materials→two swords)→staffing→movement→issue→two
ready appointments passed. Same sword through meal suspension/recovery; unserviceable
return/repair reservation release; pending native transfer fencing/receipt; source loss,
nonflat contact and exact body death during equipment route/meal passed. Guard death
retires its exact current/suspended execution through common lifecycle, retains causal
appointment until owner cleanup and withdraws only its own move. Named equipment
negative owner/kind/schema/removed-role checks include guard issue+return.

Full guardrails+check PASS9m51 (/tmp/pm-guard-final-all.log) before final runtime fixes;
previous closed-composition/commodity16/fixture catalogue failures corrected.
After final runtime fixes:126kernel+guard tests PASS25s
(/tmp/pm-guard-horizon-kernel.log),11NeoForge navigation tests PASS; shared native
local navigation45/45PASS33s(/tmp/pm-guard-local-navigation-gate.log), economy55/55
previously passed with unchanged physical equipment adapter. Need final build/JAR gates.

Native checked-in carrier disposable-peaceful-guards-restart.json runs actual graphical
pilot on task-owned private Xvfb:91(PID1135464),20FPS,loopback25583/25584. No human
visual/M3 claim. Source/HEAD must not change during active fingerprinted native run.
Fixtures supply finite materials only, zero swords/jobs/appointments. Explicit ignored
build/peaceful-guards/baseline-datapack is PACK agricultural_flat withbiomes.ruleset
frontier-v3-simulation-baseline-r31; runner binds hash. Checkout companion's old flat
pack was mismatched (foreign field block and wrong support) and is not accepted evidence.

Real connected defects found/fixed:
1.Production owner only admitted moving bodies. Added stationary WORK at exact actual
pose, not synthetic arrival/effect, so COLD-arrived worker can interact with held station.
2.ActorMovementNavigation permanently cached an empty asynchronous HOT route hint.
Now bounded reread at native host-clock retry cadence if steering blocks; progressing
paths unchanged. Native client then witnessed actual first sword manufacture+delivery.
3.New guard selection let typed route PLANNING escape, quarantining at4799. Owner
now retains ordinary dependency/retry; new delayed planner test proves zero appointment
before real result and two afterward. Other exceptions are not suppressed.
4.Accelerated COLD run exposed general kernel future READY admissions carried into a
shorter subsequent horizon (at93). Shared index now filters by current horizon and
reindexes future work with bounded metadata work. A read-only exact preparation for
future execution can be cancelled without losing its canonical schedule. New queue
and engine regressions passed; fatal trace now includes action/due/target/exact.

Current native /tmp/pm-guard-pilot-horizon-fixed.log, receipt
build/peaceful-guards/native-horizon-fixed*.json. Scenario explicitly uses6000-tick
ordinary zero-player advance to manufacture/issue, then HOT visual, graceful restart,
15s out-of-dimension drain (native hysteres is200ticks) and return. Prior full HOT
manufacture run showed one sword delivered then guard PLANNING crash; it is NOT a
two-sword HOT acceptance receipt. Long-distance service waiting still caused bounded
native path refusals under load; not classified as another product defect or fixed
speculatively. Do not hide the narrower COLD-manufacture scenario.

Current frozen carrier /tmp/pm-guard-pilot-final.log,
build/peaceful-guards/native-frozen-8e57b805c*.json; clean source8e57b805c.
Do not edit source/HEAD during the active run. Ordinary6000-tick zero-player prelude
needs~250s; finite450s bound, earlier180s was invalid (4398/no stall). Latest9cb
native passed6000 advance, then stayed at0guards: smith held actual manufactured sword
but service waiting used native-only far-buffer paths. Source proved waiting bypassed
shared route guidance and repeatedly dropped its cache. Fixed generically in8e57:
ServiceApproachNavigation reads the same authority-checked ActorMovementNavigation
hint cache, clips before the busy boundary, branches within the common12-support
local-leg bound toward that visitor's pocket. Temporary goal never awards service.
Cache keys service grant state, so grant replans from actual pocket; no per-refresh
cache deletion, synchronous extra planner, task/forge-specific path or bigger radius.
Navigation focus12tests/0fail and native local navigation45/45PASS; far-buffer
regression checks exact order, retained route, visitor-specific branch and hard zone
exclusion. Frozen9cb native stopped normally after diagnosis, all dimensions saved.
Native carrier still starts from material stock only, no swords/jobs/appointments.

Final pending work: frozen native terminal receipt, clean detached release build
(already packaged verification/guardrails passed, NeoForge tests running), pinned
private install/start+health, concise results/ledger. Source implementation and generic wait fix committed; no push. Existing private25581runtime prepared(not started) for terrain-r31/12town,
worldpeaceful-guards-schema314-seed126; prior50townworld untouched. Saved former
server.properties/user_jvm_args in build/peaceful-guards/deploy/private receipts.
Nativepilot25583/4 separate. No deployment may start until actual release gates pass. No push; MAIN remains STOPPED. All prior pilot worlds saved/stopped with
exact native all-dimensions-save before runner teardown. Shared full-check logs and
native failure capsules retained under build/peaceful-guards and /tmp.

Prior trade correction is committed and completed; receipts/limits archived at
docs/archive/CONTINUITY_2026-11-01_trade_planning_fix_complete.md and source doc
frontier-v3-trade-planning-fix.md. MAIN/100town/50town runtimes all stopped;
latest private fifty Java863965 exited after native all-dimensions save.

Key cause findings(source and runtime):
1.Expensive preparation of common geometry runs INSIDE selected trade attempts:
GoodsTripPlanning.Calculation→GoodsTripAssembly.declaration→ShipmentEndpointComposition.
knowledge→KnownPedestrianRouteKnowledge.forJourney→KnownSiteGeometry.forState→
ExtractionKnownGeometry.project.1106/2479advice-thread execution samples(44.6%)
include endpoint geometry preparation;900extractionprojection,589ExtractionGeometryFacts.
Counts overlap, not additiveCPUpercentages. Extraction projection cache keyed
bycompleteextraction/knowledge/geology roots(cap4); refresh loopsall deposits.
ExtractionGeometryFacts globalgeology/knowledgeidentity change dirtieswhole
footprint. KnownPedestrianRouteKnowledge.refresh clears local/field/journeyviews
on broadrootchange; thread-local scratch bases can bouncebetween captures.
Sourceproves broaddependency; individualmiss/root counts notinstrumented.
Shared API exists but currentgeometry is not always cheap prepublished input.
2.One purchase choice has many technicalstages and candidate alternatives.
Concrete settlement22due18118 in planning10and15 changes source route from
(-20979,64,-12300) to(-11566,64,5937),samereceiver(-12173,64,-3448).
Captured8538OPPownerattempts,1736advice tasks(up to297at one partyID).
StableIDs may span successor generations; NOT297complete restarts ofonechoice.
3.Fullreviewresults become stale:319fullreviews,199accepted,120rejected
(98BUYER_INPUT,16OWNER_INPUT,6BUYER_PLAN),10.006completedCPUsecondswastedof24.361.
Guardprotectsrealinputconsent;do not weaken orcallallinvalidationsunnecessary.
NoGEOMETRYfullreviewreject inthiscapture. Incrementalreusedactualdependencies
are futurefixdirection, notacceptingstaleresources/cash/crew.
4.Reported37.1s(now-dueAt) is wholeactionlatenesswhilecurrentlycapacitywaiting,
NOT37sworkerorcontinuousqueue residence. Queue storesnoentrytime; firstCapacityWait
isFIFO,notminimumdue. Calculation-onlynavigationcontinuation intentionallykeeps
originaldueAt. Specificold742tickepisode cannot be fully reconstructedfrom10s
snapshots. Unprofiledbusyadviceavg16.52ms,55.2%twoworkerwalloccupancy;exact18.1%.
17/19waitingsnapshotshostavailable,16/19readyadvice. Morethreadsnotestablishedfix.

Newrecording individualOPPphases:workerqueue mean12.16ms/p9556.26/max149.15;
workerwall33.50/p9599.82/max181.06;ready→owner13.76/p9544.62/max125.84;
revalidation0.098ms;exactworker1.133ms;exactownercallback0.095ms.
These are instrumentedpairedphase distributions, NOT baselineorfull37scriticalpath.
Ownerreadydelivery is notthe primary seconds-long stall supportedbyevidence.

Receipts IMPL/build/simulation-throughput/trade-planning-delay/:
identity/capture,recording.jfr,rawperformance/planning,lifecycle-analysis.json,
rejection-and-stack-summary.json,rejected-cpu.json,lifecycle-report/,
lifecycle-derivation.json,stopped-verified.txt. Same frozen50artifacta600...,
source de7426007,retainedworld scale-50-r31-schema313-seed126-clean,seed126,
2advice/2nav,2G/8GZGC. Directtask-ownedJavaPID683034,cwd/UID/birth/JAR/source
verified,100swarm/noFF/recovery. Nativeall-dimensionssaved,exit0,exactPIDexit,
benchmark25581/25582andMAIN25565/25575closed. MAINneverstarted.

Capture/reportlimits:requested60s/128MiBring retained~50s/10chunks118MiB.
NoJFRDataLoss,butcaptureedgesomit origins. Probeoverheadmaterial,useuninstrumented
50assessmentforbaselineperformance. InitialreportJava22JREfailed(nojdk.compiler);
JDK21originalnormalizationfailed1meventcap(845524ExecutionStage alone),partial
reportsEXCLUDED. DerivedJFRscrubremovesONLYExecutionStage; alltaskpoints/clocks/
pressure/JDKCPU/park/GC retained. Existinganalyzer436508events,clockcoveragepresent,
globalgraphreferencesnotclosed. NOcompleteglobalcriticalpath/serialstagewall
claim. Native record is intact; no shortened/mutated product oracle.

Diagnosis directions (implemented in the scoped correction above):existinggeometryowner
publishesimmutablechanged-regioninputs;tradeconsumesreadyview. Retainprivate
choice progress/measuredcandidatefacts throughtechnicalwaits; cheapfeasibility
beforeanotherwholejourneyproof. Reuseunaffectedreviewparts withexactconsumedinput
tuples. Split queue residence/route wait/CPU/delivery diagnostics fromdueage.
Unknownterrain,collisionprofiles,currentfencesandresource/consentchecksremainstrict.
Unclassifiedeconomicobservation:5sampledpartieshorizons~0.7m→3m/noobservedcompleted
sales inearlyworld. Notprovenasdefectorthisdelaycause; no speculativebalancefix.

## Repositories and identities
IMPL /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror, Gitroot parent,
branch feat/baker-carry-orders-20260926, clean HEAD8e57b805c.
RELEASE /home/rd/proj/pm-r242-economic-release/pale-mirror, CLEAN detached9adef9fcd.
PACK /home/rd/proj/minecraft, HEADf72713382957f1ee1f814165aa3025bc83edbc66,
tracked CLEAN; unrelated untracked.f0v-baseline/ preserved. Publication changed
only ignored hosted artifacts, no empty PACK commit. Independent histories kept.
Governance has extensive unrelated WIP; never bulk stage/commit. Only ledger and
scoped pedestrian_shared_goal_fields architecture property updated this task.

Artifact source48bed7050 SHA512:
b6a0b81bda6075f4140f18c371abf76beba979efc5fb08d1023ee086445192332cfb9a3542acd02f9c587d454dcb999b9d11d663f7e0052effc28dc1fe8b1b3d.
JDK21 /home/rd/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2.
Runtime22JRE /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java
(no jcmd; use JDK21 diagnostics). HTTP18092 serves RELEASE production JAR.

## Implemented boundaries
PedestrianEstimateAtlas owns bounded positive immutable ESTIMATED reads,
2048entries/131072units, persistent snapshot map separate from128delivery buffer.
Selected-leg generic estimate AND exact-itinerary batching are wired into
GoodsTripAssembly and active ExpeditionJourneyProof. Await registration happens
only if all legs remain viable; terminal refusal leaves no phantom dependency.
Market screening, money/title/custody/crew/admission retain their current owners.

PedestrianRegionGraph provides exact directed layered regional geometry, stacked
surfaces/components distinct. PedestrianGoalFields128entries/65536nodes shares
per-region/per-goal work. Fresh fields lazily grow reverse BFS only to the needed
origin; changed immutable graphs seed only settled old labels and repair g/rhs
consistency cooperatively. Unvisited labels are unknown, never unreachable proof.
Nonblocking worker cursors, bounded weak predecessor directory, immutable partial
images and geometric snapshot growth avoid live-map races/history chains.
Region/corridor refinements use fields; planes retain analytical paths. Native
HOT physical actuator, local collision, observation and geometry fences unchanged.
No new hierarchy/ALT or per-resident D*Lite.

## Verification
Existing reusable-route work counters caught an actual eager whole-field cost
regression; fixed with lazy demand growth, not weaker oracles. Independent BFS
comparisons across40changing directed graphs cover cycles, insertions, deletions,
goal removal and partial images. Layered/stacked/old-image, atlas eviction/geometry
invalidation/immutable captured read, batch terminal-refusal negatives passed.
Final connected all*Pedestrian*,IncrementalGoalField,UnitGroup,GoodsTrade,
NeoForge pedestrian/performance+guardrails PASS1m24s:
shared-fields/connected-batch-final.log. Packaged verification PASS14s.
Affected frozen native gates economy55/55PASS54s,local-navigation45/45PASS55s,
body-lifetime25/25PASS47s. Report guardrails PASS12s; diff whitespace clean.
No fresh full graphical client or continuous full production/caravan cycle claim.

## MAIN and previous scale runtime (both stopped)
User explicitly requested stopping MAIN after delivery. Native RCON stop completed;
all-dimensions save, JVM exit and both ports closed verified. MAIN is STOPPED;
do not restart until requested. The following PID/health values are historical
post-deployment evidence, not a currently running process.

MAIN /home/rd/far-frontier-server,far-frontier-v3-live.service,game25565/RCON25575,
active PID1544763 at verification(resolve fresh before operation). Source48bed7050,
exact retained world frontier-v3-owner-throughput-20261030,seed126,12town
terrain-r31,2advice/2navigation,4G/12GGenerationalZGC. Native all-dimensions save,
JVM and bothports exit verified before pinned install; no reset/config change.
Root publication/index158files/preflight/fresh verifier PASS; HTTP8092 published
checksum matches. Final read120883:statusok,debt0,FF0,recoveringfalse,590completed
searches(vs123at120114),no publication wait,recent64host max7.57ms; historical
startup max61.78ms is not a permanent bound. No new ERROR/quarantine/
NO_CURRENT_AUTHORITY. Existing optional class-probe warnings remain.
Receipts shared-fields/deploy-main/,main-deploy.log,main-performance-{first,final}.txt.

SCALE IMPL/build/simulation-throughput/scale-server,
far-frontier-r31-scale-audit.service,game25579/RCON25580,
world scale-r31-schema313-seed126,100town,2advice/2navigation,2G/8GZGC.
Candidate benchmark finished, then ordinary native save/stop verified: JVM gone,
both ports closed, world/evidence retained(shared-fields/scale-stopped.txt).
Do not leave/restart unused high-load benchmark as ordinary MAIN work.
RCON:node build/forestry-native/query-runtime.mjs <properties> command.
Select kind=performance explicitly; planning has no kind envelope. Missing8KiB
sections are UNKNOWN, never zero. compact ownerWork retains phase counters.

## Measured trial and limits
All new receipts/helpers IMPL/build/simulation-throughput/shared-fields/.
Observers additionally output owner-throughput-closure/native-<label>/.
Baseline460803662 JAR retained checksum-pinned(b939bc42...) beside artifact JSON.
Both runs restored complete109file native-saved checkpoint, unchanged flags/
config/seed/profile. No own builds/tests/profiling/control during ordinary windows.
Actual checkpoint causal-sequential-optimization/checkpoint:source6e05ab181c362aea1d44c3c89be8b2a6189d5acf,
revision7796944,tick456001,schema313; manifest/identity beside it.

Baseline shared-baseline-range461001→462115/62.06105s=17.95007/s,debt474→601;
ready28.82294s/38320calls,validation5.51755s/11070;
65.310572mwork/7782searches/11972slices,323advice rejects.
Candidate shared-candidate461009→462120/56.80124s=19.55943/s,debt1525→1550;
ready26.84232s/37738,validation5.25076s/10991;
63.016614mwork/7557searches/11658slices,306rejects.
About9%working-window throughput gain and3.3%less work per tick. Stable20TPS
NOT established; candidate debt still grew25. Asynchronous scheduling allows
state/work divergence; this is same-checkpoint/aligned-life comparison, not
byte-identical execution or host isolation. Cold prefix service-start→aligned
sample was296.47s baseline vs352.22s candidate(~5000ticks). Cause not isolated
from recovery/JIT/advice scheduling/other host load; do not hide slower prefix
or call it a proven field CPU regression. Initial shared-baseline observer missed
its already-passed target; incomplete/excluded, not a product failure.

Candidate window183shared field acquisitions,281repairs,43167initial eligible
seed labels,669713fieldwork. Field capacity128/~31.7knodes; atlas134estimates/
130674units. Atlas2121hits include delivery rereads; detached snapshot lookups
are not counted, so not2121unique avoided searches. Meal reviews and search
completion progressed; sampled harvest terminal lists did not change and are
not evidence of a new harvest cycle. Raw native/field comparisons retained.

Separate controlled actual10buyer CPU ABBA8rounds/fork,serial Java22,pinnedcore,
2Gheap,ActiveProcessorCount2,SCALE stopped. Last4round median CPU seconds:
old1.1816/new1.1941/new1.1627/old1.2182. No large isolated CPU gain established.
All320decision dispositions match,360searches/fork; batching reduces passes
440→432. Work23.805856m→23.829456m(+0.10%). Analysis first incorrectly demanded
equal pass counts, corrected to report intended batching difference; no product
oracle weakened. No full quote equality/host isolation claim. All forks complete.

## Operational helpers and previous context
shared-fields/deploy-main.py preserves current exact MAIN world; reusable only
after checking current paths/identity. Old owner-throughput-closure/deploy-main-final.py
expects deleted r281reset paths: DO NOT reuse unchanged. deploy-scale.py <ref>
<label> restores only exact checkpoint after native save/JVM/ports exit.
observe-range.py accepts explicit start/end/warmup; warmup0requires verified
same-JVM age≥60s. compare-native.py reads compact ownerWork and preserves missing
phases. controlled-trade.py uses original actual-checkpoint Java harness.

Previous optimization details and receipts:
docs/frontier-v3-sequential-delay-optimization.md and owner-throughput-closure/.
Earlier53b5→4608 aligned run16.6158→20.1660/s was a different life interval;
do not substitute that20.16for the current17.95baseline. A previous apparent
23.47/s was actually navigation publication freeze, excluded and fixed by
register-then-acknowledge already-ready facts(c178c52f8). Three advice workers
were worse; keep2. Exact NO_CURRENT_AUTHORITY product cause was arbitrary BODY
retirement-history eviction at4096pressure; asset-owned retention now preserves
until exact same-owner successor fences it. Already-lost history was not invented;
current fresh MAIN had removed it. Old group restart failure was a fixture missing
common continuation binding, corrected without weakening deadline/oracle.
