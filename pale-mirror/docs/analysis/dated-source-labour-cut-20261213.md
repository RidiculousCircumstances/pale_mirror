# E2 source release dates and shared labour — investigation

At64c302af0, farmer admission/cell preparation use shared continuation contracts;
this does not establish sufficient production. Retained normal20TPS field trace
measures choices median2.477ms and material→source7.711ms,so don't blame those
queues for half the missing food. Work/travel/renewal consume real capacity.

## Actual producer / consumer boundaries

FieldWorkForecast.source quotes biological delay, actual tool/skill labour and
amortized source travel. FieldSupplyCapacity.assessCrop runs RenewableWorkForecast
with ALL quoted potential workers, calendar and finite toolwear; output release
curve and cumulative labour/wear limits become SupplyPlanner.Process. Selected
SourceProductionRequest retains its witness/quantity; actual field owner claims
workers/tools and performs cells independently. Actual later skill/tool/scope
checks remain authoritative. Production planning CP-SAT uses these source release
curves, downstream recipe inputs/fuel, shared workers/toolcapacity and deadlines.

CpSatProductionPlanning.constrainLabour (319–363):without absence entries, sums
all work labour perprocess andallocates it across allowed workers under each
worker's total planning-window budget. Source work end is bounded by an independent
release curve generated for its full candidatepool;several source options mayshare
that pool. Dated path constrains before/after absences but doesnotyetestablish an
exclusive distribution of eachworker's service before competing early deadlines.
No demonstrated healthy/failed chain may be inferred from this source gap alone.

## Minimal discriminator / scope

Test in existingProductionChainAllocationTest:two independent source outputs each
need100worker ticks and canindividuallyrelease at100;one workerhas1000ticks overthe
longer planning horizon. Combined by100 must not exceedone,whiletwo workers or
acompletiondeadline200 allowboth. This tests a physical deadline/resource invariant,
not the chosen solver formulation. Loge2-dated-labour-witness.log. No server changes,
gifts orlong biological wait required. If counterexamplefails,trace every producer/
consumer ofdatedlabour,including reservations,calendar absences, machine work and
planning continuation beforefix. Avoid reserving a worker for the whole biological
waiting interval or claiming a necessary prefix bound is an exact schedule.

Other distinct potential model gap:FieldWorkForecast.travel amortizes full64items,
actualurgent dispatch loads inretainedtrace1–14. Need reconcile actuallocalbuffer
policy/cost beforeassigning any measured share ofunderproduction to this discrepancy.
No correction or regional causality established yet.


## Counterexample confirmed

Targeted test37308 TERMINAL/FAIL:actual2 vs expected1 forcrew1/deadline100.
This is an actual model contradiction,not timeout or nativefailure.10otherdependency
checks passed in same Gradle invocation;not a fullplanner suite claim. Initial56349
was only a testcompilefault (Integer::longValue on Long quantities),corrected.
Evidence e2-dated-labour-witness{.json,.xml,-final.log}. The test stops onfirstcase;
2worker/deadline200 positive cases have not run yet. Preserveknownfailure privately,
not a release acceptance. This establishes missingdatedsharedcapacity,not its
quantitative contribution to regional underproduction.

Before choosing formula, map existing query horizons/accepted reservations,
FieldSupplyCapacity's workerpool release assumptions, SourceProductionRequest/
staffing and current calendar availability. No variable-demand reservoir shortcut:
OR-Tools Java ReservoirConstraint accepts constant level changes. Existing optional
intervals/NoOverlap support exclusive service, but don't reserve workers through
biological waiting or silently replace preemptiblework by indivisiblemultidayjobs.
Official references: https://developers.google.com/optimization/scheduling/job_shop
and https://or-tools.github.io/docs/java/classcom_1_1google_1_1ortools_1_1sat_1_1ReservoirConstraint.html.

## Implementation decision / caller inventory

Use the existing CP-SAT and cooperative Calculation.advance, not another scheduler.
A neutral immutable LabourCalendar wraps the already authoritative settlement
schedule and captured tick-of-day. Add it to allocation Basis, compiled Definition,
EconomicSnapshot and replacement-cost Basis; preserve it through all copies/query
keys. Pure offline fixtures with no calendar mean continuous real time,not unlimited
parallel work. Real producers supply schedule/phase explicitly:
- OwnedProductionDemand.scoped and foodOutlook source-only planner; fresh compiled
  Definition and execution reproject use inputrules/tick, immutablecopies preserve.
- SettlementEconomicPlanning + OwnedProductionDemand economic projection snapshots;
  EconomicExportPlanning forwards to its shared allocation.
- GroupTrade.replacementBasis and personal-food adjustment preserve that definition's
  same calendar through ProductionBatchValuation.forProduct/supplyQuote/calculate.

Current worker budgets already subtract ProductionCommitments.workerTicks, and
excludingLabour separately carries actual absence intervals. Keep total budget;
compare prefix with min(remaining total, scheduled work untildate minus the UNION
of scheduled overlaps with absences). Do not subtract absence fromremainingtwice.
Undated reserveLabour contributes only to totalworkerbudget,never inventitsdeadline.
Always retain per-Work worker contributions; constrain each contribution by available
work between event start/end. Biological waiting never becomes a reserved interval.
Calendar arithmetic uses periodic quotient/remainder and clipped WORKsegments,not
one variable/constraint per game tick. Reuse already typed source dates,not worldreads.

Avoid Work×worker×all4096releasepoints eager expansion. Validate every exact
candidate's per-worker contribution over all observed release/deadline windows.
For a violating subset add sum(use) <= A(maxend)-A(minstart), with variable dates,
to the SAME retained CP model. Yield before another bounded solve. Variable subset
cuts avoid a one-tick fixed-date ladder during cost/date refinement. Per-process
private worker capacities and global remaining budgets both apply; undated reserved
work consumes those total budgets without acquiring a fabricated early date.
All exact priority/cost/date/portfolio phases validate; relaxed bounds stay optimistic.
Old witnesses supply hints only for variables present in their solver response,
since later cuts may append auxiliary variables. Bound retained subset terms by
32768 and explicitly report incomplete rather than silently ignoring violations.

Human service may span FREE windows: end >= start+service and per-contribution
available work bounds. A physical machine interval spans actual elapsed time,
so pausing a human operation does not free its machine for another operation.
Queries without an explicit deadline get a conservative finite bound past known
absences and sufficient scheduled work, instead of a false continuous-time deadline.

This is a necessary dated shared-capacity envelope, not an exact assignment of
indivisible physical cells or a guarantee that late-maturing harvest work fits a
narrow later window. Biological stage readiness remains a distinct question.
The adviser identified old-hint/new-aux mismatch, long-work rejection, missing
per-process crew cap and a fixed-date cut ladder; all corrected in current WIP.

Connected check99490:55PASS,1newfixture failure from reversed Arrival(quantity,
afterTicks); corrected to2unitsat900. Follow-up36256PASS including that window and
NeoForgecompile (old ThreadDeath deprecation warning). Owner integration62806PASS (110selectedtests; 10architecturetestsoutsideourreportedselectedscope
arenotpartofthiscount). It includes long-operation/no-deadline counterpart, OwnedProductionDemandTest and
EconomicPlannerTest after conservative horizon correction. Initial26483 original
regression and its two-worker/later-deadline positive counterparts PASS.
Commit5cfdf14a4;package72672PASS/collected, includingisolatedruntimeandJARverification.
Deployment71312PASS/collected via normalpack scripts/cleanpairresume; no gifts.
Native80078PASS/collected:e2-dated-labour-native/finding.json,1919completeevents,
3harvest/1sow,5transfers/2starts/1breadrecipe;no gaps/errors. Ordinary20TPS after
100TPStoWORK,noHOT. Recurrence59248nowRUNNING48kCOLD100TPS,all12homes,nostartergrants.
No native regional throughput or balance claim yet. Retained old48k run
still establishes unsustainable production; this correction has no measured share
of that deficit yet.

## Native cost / recurring observation in progress

60s narrow JFR e2-dated-labour-live/solver-observation-finding.json:177 solves,
67OPTIMAL/85FEASIBLE/25UNKNOWN,111.823summedwallseconds across2forecastworkers,
median3749/max41904variables,maxsolve2.213s. Repeatedsamequery/phase withnewauxvars
confirms retained window refinement executes in live composition. This is not an
old/new CPU comparison;UNKNOWN is bounded search,not infeasibility. No crashes or
MODEL_INVALID observed. Diagnostic underacceleratedCOLD,not ordinarylatency proof.

Duringgraph1 at112235:sourcequotaexhausted570wheatneeded;currentSupplywait8419ticks,
localRenewal10505ticks,portfolio22406ticks;independentpublications,notexactwallwait.
At123241sample4,home1hasnew495wheatquota/494remaining and307maturecells;oneactual
newharvest. So earlierquotaexhaustion wasnotpermanent. Home9still215mature/remaining0
withtoolrenewalandpreparationspending;followtheactualnextWORK/counters.
Do not label zero diagnosticprogressvisits asactualexecutorstarvation without
checking whether that retained snapshot iscurrent. Existingnative tasktrace can
join identity if this becomes decisive;normalroutequeue hadonly1pendingdemand.

Read-only adviser reviewedexperimentpremise:validforrecurrence,notallfieldsfull
newbiologicalcycle oratomicmassbalance;no newrun/instrumentation needed justfor
thoseinterpretations. Continueoriginalsameidentity observation untiltarget or
actualdiscriminator,not a second run because hungerinitiallyworsened.

## Next mapped common boundary: calculation service versus waiting

Actual FrontierV3ResidentCalculations.prepareSlices creates the shared
FrontierV3CalculationFuture identity, emits QUEUED/RUNNING/SLICE_END through the
existing optional DelayTrace, and submits into existing Pekko retained queues.
FrontierV3PekkoRuntime.Coordinator re-enqueues unfinished work after each slice;
FORECAST has2workers, per-settlement queues and existing CPU accounting. Forecast,
owner preparation and assigned-action futures share this producer adapter.

FrontierV3PreparationContinuation.observation currently reads only future.done,
failed/cancelled, otherwise QUEUED_OR_COMPUTING. EconomicPreparationState, graph
calculation/part nodes and current wait evidence inherit that ambiguity. Economic
progress is copied by OwnedProductionAllocation.describe into a volatile diagnostic
map; a saved zero-visits value alone doesnotprove currentexecutorstarvation.

Small prospective correction: retain technical service phase on the same future
(queued,running,yielded/queued,terminal inferred fromfuture), producer updates at
existing admission/run/finally boundaries. Read only by shared continuation/graph;
no new queue,executingdomainstate,dependencyownership or gameplaypolicy. Preserve
result-before-registration,cancel-during-slice,exception,partialpart and retiredcallback
semantics. Extend graph's two explicit pending-state evidence switches. Use existing
preparation/graph tests for meaningful lifecycle/cancel/completed-before-wait cases.
Only add timing/CPU metrics if needed for actual attribution; don't turn optional
recording into an execution requirement. Confirm all common future producers and
all state consumers before editing. No implementation started; preserve current
5cf runtime/48kexperiment identity until its result.
