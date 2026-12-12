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
