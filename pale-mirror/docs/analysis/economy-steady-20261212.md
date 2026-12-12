# Connected economy diagnosis — 12 December 2026

Scope: twelve geographic settlements, ordinary wood/fuel/grain → baking → actual
consumption and renewable repeated operation. No food gifts, assignments or route
success injected. Previous water/forestry evidence stays separately scoped.
Implementation source initially4bb38450f; world namespace93227ec2-7f82-4c3f-84bc-bba5537ef238.
Evidence in ignored build/economy-steady-20261212/.

## Connected owners and gates

Economic demand/CP-SAT process choice → accepted plan/raw shortfalls → source owners
select exact worker/tool/project → authority grants execution → body/navigation
approach → sparse labour → extraction/resource credit → buffer/cargo receiving →
logistics supply → stock-confirmed station materials/heat → worker attendance →
station output credit → meal pickup/consumption → next demand and source/tool renewal.
One owner owns each mutable fact. All preparation uses shared assigned-action
slices. A promise/prospect is not inventory, and an active job is not evidence of
progress. Calendar pauses must agree with forecast work completion, while real
source invalidation/permission withdrawal still cancels work normally.

## Fresh observations

All12 publications captured at~707k. Initial prior24000tick view:529bread outputs
against~660 maintenance;193/330 hungry. Many ovens hold grain but await heat/supply.
Northwatch grain37/log49/planks62; Clearwater grain252/no fuel/no forestry jobs,
mining cleanup jobs; Southgate grain262 and forestry/courier jobs. These are
snapshots, not proof of persistent technical stalls. Different publication ticks
and FREE periods cannot be merged into a false continuous failure.

Clearwater accepted programme actually contains coal3→bread12. Diagnostic
selectedSources[] is a trade field, not absent mining demand. Coal deposits have
available material; source admission reads the same accepted shortfalls. Axes
have0 and3 usablewear, not total lack of serviceable tools. No phantom-stock or
missing-demand defect established by these facts.

Control traceNorthwatch709832–734630 (actualJFR until734751) observed production,
stock transfers and frequent small freight.30bread outputs/13operations;224grain
extraction credits. Existing stock/grain/heat/courier/worker gates must be traced
peroperation before attributing throughput to any single gate.

## Proven cross-domain mismatch and coherent correction

OwnedMiningWork.releaseBatch calendarizes labour with workCompletionTick across
FREE, but MiningWorkReview called drain() on !ordinaryWork, deleting partial work.
DRAIN also deleted retained next work offshift. A cut straddling a boundary lost
already spent labour and incurred another tool/approach cycle.

CultivationWorkReview similarly sent incomplete WORK through depositBeforeReturn,
which deleted CellWork/intent. Fully completed labour had a protection; partial
labour did not. ProductionStationClock already pauses without deleting operation;
forestry already retains partial work. No equivalent production patch is needed.

Correction reuses WorkProgress and existing owner continuations: mining pauses
into DRAIN retaining exact work/tool; FREE does not start the next cut or return
the loan. Actual permission withdrawal/changed source/tool still cleanup normally.
Cultivation retains an earned partial WORK intent and uses its normal attendance
pause. Both domains release unused Borrow access, preserving shared stock-client
progress. Submitted EFFECT/ACK/transfer protocol is unchanged. No new framework.

Meaningful checks cover half-finished work, no FREE accrual, snapshot roundtrip,
same intent/source/tool on resume, shared stock access released, and actual
withdrawal cleanup.38executed checks pass,2PostgreSQLconditional checks skipped.
This is source-proven; attributing current coal throughput specifically to lost
work needs correlated live boundary progress, not just postshift DRAIN.

## Measurement limits and next discriminator

100TPSrequested for functional one-day observation (~85delivered); restored20.
The first admin query clipped its to from734630 to730324 because collector lagged.
Requerying the SAME interval later yielded full709832–734630. Northwatch output30
matches actualJFR credits, grain224 likewise; no new game run was needed. Snapshot
skips are recorded separately; gaps and flow coverage must remain visible.
Full regional output376/that24800tick interval is not directly comparable to the
prior529/day as a code regression: no code changed, acceleration/phase/source state
and asynchronous preparation differ. Do not tune economics from incomplete
telemetry or claim performance from this functional accelerated run.

Next: install the partial-work fix; follow ordinary coal/fuel recovery and
several actual baking/meal cycles. Break down accepted-order → supplied heat/grain
→ worker → completed output, separating work time, movement, preparation and stock
waits. Fix common execution/planning discrepancies; then assess sustainable
capacity from repeated matched intervals without starter depletion.

## Installed correction and recurrence discriminator

13e7010bb installed into the same paired world/database;330 recovered,0failures.
Clearwater746657–771172: actual coal1/dirt2 and11bread across4operations.
Job7-100 admission751442→tool751596→WORK753068→effect753318→deposit753651
→return755912→release756203. Earned work~165ticks; physical120block trips
consume most of the4761tick lifecycle. No relevant half-work calendar crossing
occurred, so this trace proves production, not a measured gain from the patch.

Post-fuel region754759–778759:485bread,1802grain,515bread consumed,213hungry.
Against daily maintenance~660, stable balance remains unproved. Three consecutive
24k windows now record independent inventories, outputs and meals, with per-day
Northwatch/Dawnbridge/Mossbrook activity traces. First day786523–810847 retained.
Day1 exporter event window truncated to100000 of101588; no internal sequence gaps
or JFR losses, producerErrors5 require interpretation. Do not claim full JFR
coverage; regional flows require an unclipped API interval and explicit gaps.

## Three-day outcome and next systemic boundary

Recurrence completed on13e, no resource/assignment intervention. Exact full API
intervals (requeried after collector caught up):

| interval | bread | eaten | wheat harvested | wheat used | maintenance/day |
|---|---:|---:|---:|---:|---:|
|786523–810847|503|470|1479|1509|667|
|810847–835214|474|503|1367|1422|667|
|835214–859399|460|477|1236|1380|667|

Sequential boundary inventories: wheat1676→1640→1591→1447;
bread32→61→31→19. Boundary graphs differ by~200ticks across settlements, so
these are stock trends, not exact simultaneous conservation equalities.
End hungry186/330. An earlier chat sum603 forday1 was arithmetic error, corrected
to503; retained flow data did not change. This does not establish sustainability.
Timing restored20TPS; exec65676 completed/collected; no active trace/HOT/client.
Results build/economy-steady-20261212/recurrence-results.json.

Live correction witness: resident1-13, field-work:settlement-1-648,
site:cultivation-settlement-1-2/cell46/gen3 retained72080/100000 labour through
FREE (sample791925). Resumed792023 at1360; real PLANTED effect792046. No new
intent or fabricated harvest. Day2 trace producerErrors0/all91573events; day1
export limited100000/101588 with5producererrors, so no exhaustive absence claim.

Next source-proven model seam: repair choices add real ingredients to targets
(OwnedProductionDemand1027–1029), so inputs are not lost. But restores keys tool
items, roots key repair ingredients; finite portfolio service counts only
quantity×values[item] and ignores old Request.priority. Thus common choice loses
the meaning of restoring exact productive capacity, valuing iron/cobble merely
as stock. Physical feasibility of every Clearwater repair remains unproved;
source options are forecasts, not ore execution receipts.

Correction direction: exact-item bounded repair service, using existing CP
physics for full inputs/heat/labour and station/worker competition. Credit only a
complete repair, cap by equipment-pool deficit, project into existing
Request(maintenance=target); exact owner alone changes condition on receipt.
No ingredient bonus, new tool inventory or unconditional priority boost. Need
map optional-root/incumbent interactions before coding to avoid double-crediting
or preserving the old ingredient allocation as a hard obligation.

## Complete repair-service integration

22e132299 implements the mapped boundary before the first domestic allocation,
not as an ingredient priority bonus or a second planner. FiniteProductionService
provides internal solver-only output, complete recipe physics and common max1
across workplace aliases. Exact repair identity includes target+capturedcondition
and recipe. Optional ingredient quantities are removed from both free roots and
free material service limits. Common portfolio value travels through the native
adapters and refinement, and equals max(useful-wear monetary service, required
restored units valued by current commodity service), avoiding double payment.
The concurrent-unit component preserves guard equipment needs with no work-wear
forecast. Selected service alone generates a new exact maintenance request;
existing canonical custody/condition checks and repair receipt remain unchanged.

123 focused checks pass. Coverage includes full/missing-input/missing-heat
bundles, same target across two stations, common choice and exact projection,
unfunded wish without allowance, no marker/public inventory or early condition
change, and guard repair without forecast wear. The r41 hot-repair fixture was
adapted to current r43 cold repair; its former unbacked repair/heat expectation is
incompatible with complete-service admission. Generic heat negatives remain.
Source/package clean22e/tree5c9741c881df0ff128c1770dc92d9cba970117bb deployed into
same namespace93227...;330recovered/0failed. No migration, gift or assignment.
Actual ordinary repair and productive successor now observed with retained
Mossbrook trace, start890408, exec65781; no outcome claim yet.

## Live renewal and remaining agricultural question

Ordinary exact tool lot:station-station-structure-6-forge-1582 had remaining1 at
890381; repair operation2305 completed905962 and same item had remaining66.
Later trace907705–931814 joins field loans actor6-23/job593 and6-7/job601 to20
actual wheat resource credits; remaining reached46 by last equipment event.
Proof verified-repaired-field-tool.json. Repair predates the focused JFR and is
linked by machine/condition snapshots, not claimed as full-JFR/native HOT proof.
No resources, condition or assignment were injected. Regional907705–931814:
375bread/382eaten/1167grain,236hungry. Stable balance not achieved.

Scope switched from Mossbrook because current plan there chose manufacture,
whereas Hearthvale had real repair inputs. Observer65781 stopped/exported
normally with SIGINT/finally20; focused85525 completed,81044events/errors3. No
exhaustive no-stall claim from that capture.

Source review rejects an inevitable3worker loop: OwnedCultivation passes all
capable residents to land planning; admitted sowing becomes actionable and
FieldWorkDemand can request>3. Hearthvale actually had4occupied cells. There is
a conservative forecast limit in potentialWorkers while current permissions<=3,
but its causal role is unproved. Next cheapest discriminator is one captured
workload/target/selected/published-permission cut with mature/sow cells and tools.
70a5feb47 adds those read-only facts to existing tracing; no staffing policy change.
Northwatch6000tick WORK window940575+ now records them (exec98439), NOT a whole-day
production comparison. Source/package verified and same paired world restarted.

## Followup and frozen-choice diagnosis (11:38UTC)

70a5 full intervals962888–987183:462bread/453meals/1417grain;
987183–1011581:409/383/1392. Both below667dailymaintenance.
3695cbb8d adds shared aggregate mining-crew work across mineral sources; focused
mining/allocation tests pass. Not a proof of early-deadline crew schedules.
4f719f962 adds full crop-state and exact-tool usable-wear counts (detail list32).
Healthy33rdtool regression passes; pre-existing graph cyclicWearDependencies...
fails on unchanged70a5 as well; baseline logs retained. Artifact verified/deployed
4f719,processf8593b44-956e-4fc3-9c12-b75b0da63537,sameworld/namespace,330recovered.

Correction: full renewal-followup-model-1 at1006638 already includes wheat829,
9workers/607wear. A truncated prefix hid it. There is no demonstrated missing
wheat source or restart-only freeze. Current1038390 baseline targets430bread
and accepted105, so a fixed100 household cap is also disproven.

Frozen solver models captured by existing ProblemEvent, read-only60sec20TPS,
fuel-choice-capture-live/recording.jfr (2.6MiB). Capture completed; generic causal
reporter failed because this solver-only config intentionally has no monotonic
simulation anchors. Raw CP models extracted/replayed successfully. Five economic
programmes mostly close restricted-model optimum; some can physically serve more
food at lower policy score. Roots exclude early quantities, so root0 is NOT
zero total bread. Query/settlement identity must be joined before town claims.

Concrete source contradiction: native domesticBaseline prepares early-only
comparisonFrame. PortfolioProblem retains early due as hard goal. A single event
has one output-ready time; hard urgent load therefore caps all aggregate output
at that early deadline. PortfolioCalculation only progressively expands event
slots for two-world trade comparisons; a single local programme is omitted.
Main implementing common expansion for single programmes, stopping expansion when
all events already represented or objective upper bound reached, retaining useful
witness and all physical budgets. Reviewer independently confirmed source premise.
Regression must reproduce native nearTerm=early.quantities() wrapper; initial
fixture omitted it and failed on null nearTerm, not on product defect. Corrected
fixture pending original-code failure and fixed-code verification; no claim yet.

Current stock92608 separately confirms logs42 in warehouse,19+2 in oven fuel,
5 carried courier. Earlier67owned/0stored cut was not permanent lost custody.
Short activitytrace f8f1a730... recorded ordinary5+21log PLACE to ovens; no gifts.
All captures/trace stopped and collected; no HOT/client. Test exec61682 active.

Original/fixed proof now complete: corrected native-equivalent urgent10@12,
ordinary32@200 one-oven case returns12 on original4f719,32 on063ee6421,
retaining10nearTerm and consuming32grain.124focused business tests pass,0skips.
Shared progressive expansion now applies to domestic single frame too; fully
expanded models are not rebuilt for a mere solver gap. Useful witnesses, hard
urgent commitments, resource budgets and CP event-retention bounds stay intact.
Exact originalfailure urgent-batch-original-test.log; fixed urgent-batch-fixed-tests.log.
Package/deploy and actual repeatable production still pending.

## Early execution during local refinement (11:52UTC)

063ee6421 deployed,process7bca3416-c4f8-486b-9f4f-677bc97a5a81,registered1053550.
Observer1054376→~1073k interrupted deliberately at decisive upstream blocker;
finally20TPS and trace43ac8ded... retained as urgent-production-interrupted.*.
No completed24kday; not a recurrence result. Northwatch had generation0 through
1065826 while preparing events8/4; new current-supply update superseded the
unpublished calculation. First acceptance1072331, no prefix publications.

Source: ready due-frame was only published AFTER full domesticBaseline optimizer.
24f6e020d publishes physically solved nonempty urgent chain before optimization,
through existing DomesticPrefix/adoption/current-stock reprojection. Existing
confirmed-supply checkpoint remains publishable later. Domain-neutral continuation
adds one monotonic stage integer; Market owns URGENT/SUPPLY stage semantics.
Nested/replayed counterfactuals cannot republish or regress to an earlier stage.
No queue, actor or alternate resource store introduced. Unfunded/empty frame is
not published as early physical work.
37NeoForge market/crop checks pass,18frontier continuation/portfolio checks pass,
0skips/failures. Native-equivalent early chain is available while whole calculation
is suspended, stock unchanged; later confirmed food still handedoff exactly once.
Earlier plainorderedpublish attempt emitted8prefixes; replaced by monotonicstages.
Earlier fixture was not hungry; prepared oneelapsedday so urgent output actually
exists. A brittle private-progress.phase assertion removed in favour of actual
funded chain/pending optimizer/unfinished future and stock checks.
Package/deploy/renewed recurrence pending; no wholebalance claim.

24f6e020d package/deploy verified, SHA256
90dc0536e6bb33a3b57267294c9651c7636da63f55547ac3c194e0c74104ff68,
process54a5f950-77e8-4eb3-a57b-f9931c1ba0e1,registered1080057,330/0failed.
No resource/world changes, ordinary pairedsave/restart.
Observer99416 starts1080388,100TPS/finally20. First Northwatch prefix accepted
1080323 fromcapture1080134 (189tickdelta); fulloptimizer stillpending.
Oldprocess7bca firstaccepted1072331 withnoprefix aftercapture1053581 (18,750ticks);
clock modes/state differ, so this is handoff lifecycle proof, not controlled
wall-latency speedup. Partial1080388–1084741 has105bread/152meals/370grain
region,Northwatch5/9/57. Not a full day or balance evidence.

## Repeated output and paid-mining deadlock (12:12UTC)

Full exact intervals1080388–1104556:435bread/471meals/963grain/1305grainused;
1104556–1128594:329bread/349meals/1100grain/987grainused. Maintenance667/day.
Sequentialregioncuts wheat3005→2701→2780,bread66→28→12,coal2→0→0; latesthungry224.
Observer99416completed/collected,finally20; no HOT/client/trace. StablebalanceNOTmet.

Reviewer found exact paidworker stall in Clearwater day2trace: resident7-1,
mining-work:settlement-7-114,all236body samples atgoal(-574,64,5123),no travel,
completedMilliWork=required40000,phaseTO_FACE inWORKwindow,DRAIN inFREE.
64stockBORROWED/RELEASED prove attendance/source/tool gates passed; noeffect.
Source cause: MiningWorkReview DRAIN retains paidcut then resumesTO_FACE. Complete
progress immediatelyborrows, but earlyacceptedBorrowguard releases outsideWORK;
nativeeffect adapters also prepareonlyWORK. Neither branch promotes fullypaid
arrival toWORK. Forestry already normalizes this; cultivation calendarpause
retainsWORK, no demonstrated same producer there.
MainWIP2files adds same completedarrival→WORK transition in miningowner before
Borrow. Connected regression runs through acceptedloan(no immediateRelease),
actual cold effect, toolwear, materialcredit and depositcutcompletion.
Focusedtestexec77956,paid-mining-resume-tests.log; package/deploy pending.

Separate concrete mismatch retained: initial/forecast order complete wanted
projects, followingCut chooses among all compatible neededcuts and site-wide
exclusion prevents a secondworker from serving alreadyopened other-tool mineral.
Clearwaterjob122 dirt82(-500,66,5187)→remote59/60/61/62 near(-451,71,5219), then
newpickjob123 takescoal83 atoldface1115418. Fix paid114first; projectidentity/order
needs separateconnected design/codecimpact map, no unfounded quick quota change.
NaturalTimberContent registers all7speciesfuels/recipes; oak-only hypothesis
from historicalGrayboxWoodProduction disproved. No content fix indicated.

## Paid mining continuation and productive target (12:33 UTC)

47caba deployed, exact old job114/cell102 resumed and produced coarse_dirt at
1152245 in COLD, ownerrev8324. Capturea007ae7b-f873-4a13-ab6b-692cfccc4913,
paid-mining-native-witnesses.json. Probe34463 completed,finally20TPS,no trace.
This disproves ongoing paid-cut Borrow/Release deadlock for the exact subject.

8aec60726 retains Candidate.targetCell in MiningJob.Work; all Work transformations,
resume and MiningJobCodec preserve it. ExtractionOwnerCodec6 covers snapshot,
JobChanged expected/next and ChildApplied. Unfinished project continuation only
uses remainingCuts(target); retool via ordinary drain. Completed targets keep
ready same-contact/same-product cargo batching≤64. Domain owner remains singular;
no extra claim owner/map/framework. Read-only adviser found no material issue.
35other focused checks passed, final connected clearing check passes. Test setup
corrections: additional coal block must be adjacent; retained demand must remain
on fixture stock after its synthetic fresh reconstruction. Neither setup failure
is claimed as an observed product regression.

Full NeoForge build exposed failures in legacy unrelated fixtures; stopped exact
task-owned Gradle processes after useful output, no complete-suite claim. Scoped
jar/verifyPackagedJar running56860. New owner format needs fresh disposable joint
world/DB, no backward-compatible decoder/migration. Prepared deployment script
uses same natural seed140/catalog and no resource/worker intervention.

Scoped jar/verifyPackagedJar PASS8s on clean8aec. Full-suite predecessor evidence:
build/nav-scaling-20261128/neo-baseline-test-results/ already has identical
HarvestRetainedHandEvidenceTest Index1/Size1 via fixture started.get(1),
InspectionCardsTest resident missing, NavigationScopeTest competing machines.
Read-only adviser matched exact stacks without rerunning. Remaining broad-suite
failures not classified; no suitewide green claim. Freshdeploy12394 underway.

Deployment resumed seed140 as a new namespace/database because MiningJobCodec
format changed. This is not a same-state economic before/after comparison; use
flow and stock over repeated cycles for balance. Preserve exact old paid114
witness, do not erase it by merging new-world observations. Natural initialization
has no AUTHORED_GRAYBOX starter bread branch; current initial public stock must
still be measured in the opening cut. No provisioning/equipment/worker gifts.

Fresh8aec delivery completed12:38UTC. Installed SHA256f1e33eac93d3c4608894a7b06cf00bfd91660f0a2eaad1ee6fa4e84ad19dc383,
namespace4f8b66e5-9fa0-4467-93d8-04c4f3001cbe/processc642b79c-96f6-4a24-b31f-5834d1528d04,
REGISTERED3318/330recovered/0failed/0conflicts. Initial native jointpoint, restored
playeraccess, cleanresume verified. Oldworld/DB retained stopped; no gifts.
Newworld natural-project-cut-seed140-20261212,DBpm_main_project_cut_20261212.
Observe-project-production.py starts first24k COLD chain observation at100TPS,
finally20; no stablebalance claim from this startup day.

Live target proof within fresh observation: project-production-mid-mining.json
retains exact interim recordingbc792e02...; project target12 stayed fixed through
11dirt cuts by job7-1, then pick job7-3 extracted raw_iron cell12 at11094. Native
owner/equipment/resource receipts, no supplied tools or assignments. Other project
job7-2 retained target9 through clearance1/dirt2–8, returning tool at12245.
This proves productive retool handoff for one actual new-world project, not whole
economy balance or HOT physics. Opening all12 cuts recorded0bread/0wheat/0coal/
0iron_ingot (sequential publication ticks),dailybreadmaintenance667.

First fresh interval4031–28121: APIexactcoverage,no within-interval gap (listed
restart/backfill gaps before3316).0grain/0bread,6rawiron,2ingotsproduced/2used,
1woodenhoe,228planks/136sticks. All wheat growing/noMATURE at sequential endcuts,
64cells perhome exceptStonefield0. This startup window cannot assess baking
throughput without raw harvest. Next probe32555→56555 traces home4 through
expected first harvest;100TPS/finally20,bound480s,exec55829. Source forecast
subtracts actual growthStage; retained model's42kfirstRelease alone does not prove
a full-growth forecast bug. Initial3hoes7→4 real manufacturing; prior14+tools
disproves permanent3cap. No crop-priority patch from the opening cotton-first cut.

## Independent crop refill offers (13:11 UTC)

Second fresh interval32555–56921:120wheatEXTRACTION,27used,9breadproduced/eaten.
A chosen4trace saw no grain (others3/5/8/10 harvested), so it cannot diagnose bakery
in those producers. Both exact API endpoints/collector complete,no intervalgaps.
New targeted3capture85e9f298-be7e-4170-af2d-db570ece0a5d,61176–76029,100TPS/finally20,
74436completed. Eastorder35 materials6/heat0 →approachready61783 →worker62460 →
operation~62465 →640000workcomplete62973. Main143 starts~62767 and completes~63070.
3bread produced/eaten here; no cancel-loop established. Revisions are not counts
of new supply orders. Actual handoff progressed. Positive events valid; recording
not fully complete due generic producerErrors (source unclassified).

Concrete additional seam: OwnedCropDemand.dispatchProducers under low coverage
called urgentProducers(normal-replenishment-target,ready), accepting no subset
unless whole target was simultaneously SELECT_CELL-ready. At75890buffer87,
stored8,downstream3,cargo18,dispatch63. Source permits useful3/5-item offers to
be repeatedly rejected because other producers are briefly ready on other ticks.
This is avoidable delay, not proven infinite deadlock; full pockets/shift end can
eventually drain. Read-only adviser endorsed changing only artificial reserve
cohort target; preserve real first-recipe restart and normal covered-buffer cases.

2b3bf999d caps low-coverage refill target by actual ready cargo, only if useful
part≥consumer minimum; largest-first/committed/downstream and normal bulk remain.
Shared function serves every registered crop/all settlements; no new queue/owner.
New asynchronous-offers regression fails on8aec (ready3/target18), passes fixed;
coverage accumulates via admitted shipments and then stops additional recalls.
41/47related checks pass (7dispatch,11surface,4area,10architecture included);6legacy
CultivationPlanningTest checks fail outside changed dispatch path (fixture/old
engine land assumptions); no full-suite green or retained-baseline reproduction
claim for these6. Source call map: dispatchProducers only via owned dispatch and
its focused test; old CultivationPlanning process does not call changed dispatch.
Scoped jar/verifyPackagedJar pass15s. Compatibledeploy32815running; no stateformat
change and no reset/resources/assignments. Follow actual refill then baking/meal.

2b3 delivered compatible sameworld/DB,32815collected; installedSHA256
6ac7220a4574dc93183e8e380ed5704d05d055356969754b31fe48db289e9d73,
processb36ee0d0-28d7-4858-acb6-9731444d015a,REGISTERED90961/330/0fail/conflict.
Codebase indexcurrent2b3(7nonJava partial,0unusable). Observer13308completed,
92293–116650exactAPIcoverage/0intervalgaps:485grainEXTRACTION/525used/175breadoutput
=175MEAL. Wheat140→100,bread0→0;318hungry.12newwoodenhoes.116totalhoes/83usable
with4325wear;WheatABSENT3502/GROWING2220/MATURE474 in FREEendcut. No claim of
ignoredMATURE duringWORK or causal19x speedup vsstartup9bread; conditionschanged.
Stabilitynotmet (need667/day). Next2growth/harvest windows trace1then7 to separate
youngland rollout from recurring productive loss; stop on concrete block.


## Renewal and downstream discriminator (13:57 UTC)

2b3 observer70983 completed:120040–144451 wheat711/used732,bread244/meals246;
144451–168879 wheat1015/used876,bread292/meals282. Need667bread/day not met.
Observer89433 exact witnesses same site/cell/crop position+generation: Northwatch
385 and387 HARVEST gen2→PLANT gen3 at120860/120573→HARVEST gen4 at193289/193402.
Growth repeats autonomously, climate stage periods1..3 imply21k..63k, not universal
48k proof. Native20TPS168879–180119 exactAPI:1124wheat/648used/216bread/210meals.
Sequential end cuts wheat687=186stored+364ovenINPUT+137other; all grain trapped in
farmer pockets hypothesis disproved. No drain redesign implemented.
Current198k graph all12 westbakery revision0; not yet a proven defect. Northwatch
main/east at200060–201995 run actual work at essentially their declared rate,
partial delivered orders already supported by StationSupplyOrder/Planning. Main
10bread work3200000,1170rate; east4 then3bread1370rate. No all-batch-start gating
or general clock stall proved. Existing2b3 change not causally benchmarked against
prior state (tools/land/stocks differ). Current104? no use guessed totals.
Next bounded scope4 capture00208f67-929f-4904-8091-7c66dd73264c follows accumulated
grain through next day boundary216000,100TPS/finally20. Read-only adviser examines
third workplace nonselection and finite decision capacity. No speculative fix.


## Retained C2ME inactive columns (14:25 UTC)

Native root: Maya10-17 stayed TAKE_TOOL202993..219963 at depot goal, settled
reservedaxe/no pending action. Depot HOT but nativeabsent/no FULL, column not
fullyunloaded. BODY_UNAVAILABLE from HOT navigator is normal in COLD and not the
cause. Later diagnostic736f at225083 establishes retainedholder current/target34,
initialize_light, no pendingunload. Restart briefly detached depot; that recovery
alone is NOT a behavior fix.

019c connects common coldReadable snapshots to stock/field/forest/mining. Native
C2ME completedFULLdowngrade marks exact weak Imposter wrapper, both current/target
mustremain belowFULL andno nativeFULL/pendingunload. Reader serializes immutable
inactive image on owner; no older backingdisk fallback or new writer. Shared
cachekeys weakly reference native origins; snapshot fenceswrapper/holder/write
stamp; beforeFULLinvalidatesstamp before private projection (ABA). Prefetchedraw
FULL with pendingpostLoad is not marked, avoiding entity-loading by inspection.
Source/unload owner checks and ownchannel.pending ordering remain; no extra HOT
refreeze (could deadlock actual pending native effects). Independent adviser
confirmed these boundaries and weakref equality condition.

Native019c two20TPS cycles pinned depot209,270 with forcedneighbor212,270 keeping
targetpartial34 afterdowngrade. HOT239739→DETACHED239852 despiteholderpresent/
columnUnloadedfalse; secondHOT239875→DETACHED240851, gen10537→10727, eight exact
native slots preserved. BothregionSTOPPED/zeroremainingbodies, neighborforce
removed/queryconfirmed. No resource gifts/forcedjobs. Evidence inactive-source-
native-probe.json/log. ActualC2MEmixin applied; no speculative engine-only claim.
Five existing focused checks pass; packageverified and deployed sameworld.

Followup cea4decea retains downgrade release after observer cancellation via
existing CompletionStage/Rx owner boundary. Two new edge checks (cancelled interest
still releases on owner; native failure never grants COLD), plus two existing
thread checks pass. Packaged and deployed compatible same world, process7dae4e71,
SHA25624b2c2e85a56a16ebc1e61331d82be7ed24a6bab98c3398bba061cc334e284a8.
Ordinary scope10 trace242719..264610 completed. Maya finished woodwork→store→tool
return→jobremoved by250451; sourceHOT81→4/COLD151→228 by264610. Full exact
240000..264000 flow1048wheat/1113used/371bread/370meals vs667needed. Mossbrook94grain/
25bread;248hungry latest cut. This is not a controlled causal throughput comparison.

## Immediate food shortage versus reserve replenishment (14:42 UTC)

Source map: HouseholdFoodDemand computes net wheatSafety after ALL actual owned
bread/wheat. OwnedCropDemand.read retains at least this amount even when imports
are quoted. Advice previously discarded the distinction between that immediate
shortage and reserve/recovery deficit. FieldWorkRules then retracted HARVEST
priority whenever a small current buffer was covered. Actual scope10 trace had
missing268/deadline0/359eligible ripe cells but SPATIAL choice. At277870+ graph
Mossbrook owns119wheat/0bread; breadImmediate77 implies231wheat, net immediate112.
A small buffer cannot cover this residual requirement. Inventory downstream or
in producer cargo does not itself imply usable food, but is already counted once.

Rejected broader fix: removing the buffer condition for every dated deficit
would apply the earliest meal deadline to the entire long reserve. Instead a17cbfbce
projects generic immediateMissing by crop into the existing Drools Demand.
Positive residual immediate demand survives buffer coverage; reserve-only/other
crop behavior remains. Local reached-cell renewal, occupied cells, claims,
recipe/resource authority and owned-stock arithmetic are unchanged. No new owner,
queue, framework or persistence format. Trace includes the separate fact.

Connected regression uses actual HouseholdFoodDemand→Advice→Drools cell selection:
30grain with a non-immediate reserve selects near sowing; current hunger with the
same30grain selects ripe harvest; enough actual bread retracts that urgency while
reserve demand remains. Old urgency predicate fails; fixed passes. All44 affected
checks pass (38crop-demand,5field-rules,1yielded-cohort). Existing local-renewal and
no-double-booking checks retained. Scope jar/verify pass15s. Compatible deployment
completed sameworld. Runtime3b0574c5-ea05-4a85-93e0-2f00a4312ed8,
REGISTERED280793/330/0failed/0bodyconflicts;
SHA256410ad5174587828fe95c0bdd7c2bda9b9b75705b9befddde8d78bc4ddff6e166.
Receipt immediate-crop-deployment.json. Adviser corrected its initial overly broad
deadline suggestion and confirmed separate net-immediate fact/access limitation.

Observer60216 completed/collected:100TPS functional281192..305514,finally20,
capture9b0cb696-557f-4d81-993d-438b927ea7c6. All85 observed urgent cell decisions
had UNCOVERED_CONSUMER_BATCH, no harvest-eligible unprioritized decisions.86unique
HARVESTED/73PLANTED effects; no TILL during scope. Exact API requery same interval
(after initial42tick clipping)1419wheat/1173used/391bread/396meals.55snapshot_skipped
gaps in requested interval retained; these are not proof of lost flow events.
Latest publication307139 has222hungry (not the requested endpoint). No controlled
causal throughput comparison, no sustainablefood/trade claim.

Next boundary mapped: endcut10 has344ripe/3fieldjobs, but endcut is FREE. ActualWORK
field-selection had14..17eligible people and repeated0tool candidates, not a proven
work-permission cap. Four usablewoodenhoes/3loaned,25otherwoodenhoesusable0. Forge
idle, woodshop order386 sticks3 holds unboundcharge; remaining0means admitted,
NOT already produced12sticks. Acceptedprogrammegen4 stillallows6newwoodenhoes.
11unclaimedplanks exist; courier10-23 carries planned6planks TO_SOURCE, admitted
304648/route304652→306802/215edges. This snapshot alone is not a stall. Do NOT
infer source distance from displayed receiver target while courier heads to source.

Adviser independently found no circular prohibition on these alreadyaccepted hoes.
Field capacity forecasts only actualtools; futuretool coupling remains a forecast
limitation, not established cause of nonexecution. Discriminator: exactwoodshop386
sixplanks delivery→sticks→newhoe→ordinaryfieldadmission. Observer88814 started311597,
100TPS +12000tick/max240s, scope10 capture65bc153c-b37f-412c-99b8-d87cf21832d3;
finally20, stop on a newly produced usable hoe under CULTIVATION custody at worker.
No resource/role gifts. Nearest milestone2–3min; wholebalance ETAunknown.


## Partial economic answer versus accepted programme (15:08 UTC)

Renewal observer88814 completed/collected311597..323910/100TPS/finally20,
capture65bc153c-b37f-412c-99b8-d87cf21832d3; no newhoe at worker by boundedend.
Order386 had completed before trace started: firstcut311604 has12sticks/1plank,
woodshop400; by321561 stock44planks/12sticks, woodshop437, forge still506idle.
Thus no claim of a failedplankroute: material production/delivery actually ran.
At307158 acceptedGEN4 stillallows6newhoes. Model322155 GEN6 contains only
field94/bread40; nohoe/plank/stick recipes. Full trace contains19hoe process
batches through4147around316k, then disappears. NewprogrammeGEN6 accepted317430
while DOMESTIC capture313646 stillpending. Exact past checkpoint was not exported;
cannot attribute GEN6 definitely toURGENT versusSUPPLY from these data alone.

Source-reachable defect: Market publishes an URGENT due-only witness before
ProductionPortfolioChoice.optimize, thenSUPPLY after common comparison. Allocation
previously discarded this distinction and opened a fresh wholeprogramme for either,
replacing unchargedrestoration work without comparing its remainder. Localrenewal
also exists and is a completed commondomesticchoice, not necessarily this bug.
No circular prohibition of alreadyacceptedhoes established. Fixedactualtool-only
capacity also lacks futuretool credit, but that is a separate forecast limitation.

412eb5dcb carries typedURGENT/SUPPLY/COMPLETE through qualification/adoption/advice.
URGENT cannot erase an actuallycontinuable, unexpiredprogramme with positive
recipe allowances. Uses the SAME continuationGate/selectedGate as ordinary resume.
Bootstrap, invalid, expired and recipe-exhausted incumbents still allowearly work;
unchargedvirtualfieldlimits alone do not keep a programme alive. SUPPLY/COMPLETE
canreplace normally. No merging old/new budgets, inventedresourceclaims, or priority
swap forcingtools. Sharedboundary applies allsettlements/productionchains.
Existing diagnostic/trace now exposescheckpoint/pendingassessments onacceptance
andexplicitdeferredcheckpoint+retainedremaining.38focusedchecks pass, including
realMarketearly frame/bootstrap/expiry/source-only residual andlaterconfirmedSUPPLY.
Scopejar/verify pass20s. Cleanidentifiedsource deploymentinprogress, sameworld/DB.
Next verifyactualtypedcheckpoint/progression, then keep diagnosis of capacity
investment separate if fullcommonchoice still omits replenishment. No stableclaim.


## Shared-boundary delivery and claim limits (15:18 UTC)

412eb deployed, then251e77174 fixesreviewer's reachablepartial-bind edge: observe
stationbinding/refund before decidingincumbent exhausted, usingexistingordinary
resume mechanism. ExistingpartialBindingReturnsUnusedAllowanceOnceButMissingWorkAndOldGenerationsDoNot
passes. A smalleractualbinding canreturn5ofcharged6; stale0remaining mustnot let
URGENT erase5stillunstartedorders.38crop/Market checks hadpassed; scoped251e jar/
verify pass20s. No newpersistenceformat. Independentreviewerconfirmsstage1SUPPLY
callback/wake notlost. Explicitlivenesslimit: an unbacked butsemanticallyvalid
remainder maydelay freshurgentwork untilcommoncomparison/expiry. No currentnative
example established; thisisnot universal immediate-urgency handling.

251e installed samepairedworld, process96b65467-38f7-4faa-9a1a-bb0eecc62eed,
REGISTERED345966/330recovered/0fail/0bodyconflict.
SHA25695bb82a7e2554d2907026684bedd481ce04e77d2a18963535761bcd48c751406.
Receipt programme-refund-deployment.json/afterstatus/deployverify. Indexcurrent251e,
7nonJava partial/0unusable. Sourceclean, packtrackedclean/.f0v-baseline preserved.

Probe23250 ended immediately: its old323915baseline meantnewhoes507/525/543 were
ALREADY atfarmers in initial338839cut (plus561courier). Thisprovesautonomous
replenishment sinceoldcut, NOT post-installcausality or their fullmanufacturing
lifecycle insideprobe. No repeatlongtoolrunusedtohidebadpremise. Model340064 actual
COMPLETEprogramme2newhoes, onebound581/oneleft, showsordinarycurrentmanufacturing.

Targetedcheckpointprobe63832 completed346108..352167/100TPS/finally20,capture
033edac8-bd07-4bc7-a306-7c095db39987.9288events;42ACCEPTEDcheckpointsURGENT,
allcontinuation=true, noDEFERRED/newchoice transition. Generation1 retained and
breadremaining19→12. Thisprovesactualcurrentcontinuations/diagnosticwiring,
NOTnativeguardexercise or fullfoodbalance. Endmodel retainsDOMESTIC_OPTIMIZATION.
No othertrace/HOTregion/forceleft, allcommandhandlescollected. Latestexactdaystill
281192..305514:391bread versus667needed, so remainingglobalgoalopen. Next measure
connectedrenewal/production withoutrestartingagain; source-supported/shared fixes
areinstalled, noarbitrarygearpriority/unsafeold+newgrantunionintroduced.
