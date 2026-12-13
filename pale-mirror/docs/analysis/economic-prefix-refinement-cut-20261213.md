# E2 progressive economic witness delivery — map

Current90255db70 live, ordinary20TPS JFR60s in
build/economy-causality-migration/e2-economic-first-plan-live/.
1726events;417complete RUNNING→SLICE_END segments,118.418summedworkerwall,
118.351JavaCPU,115.758CP-SATwall. Two forecastworkers saturated. 42economic tasks
consume115.473wall;111trade tasks2.945wall. Complete requeuegaps median1.439s,
max51.360s;window-clipped initial/final waits excluded. These are service gaps,
not proof of lost wakeups or native navigation costs. No new queue/pool justified.
Northwatch task313 portfolio gets2complete2s solves separated40.973s. Newlocal
preparations195690/195626 also consume7.73s duringminute. No overclaim that all
latency is scheduler: calculation itself repeatedly occupies the two CPUs.

Execution map:
Market.domesticBaseline builds ONE frozen physical frame/value set and calls
ProductionPortfolioChoice.optimize with checkpoint callback. PortfolioCalculation
retains a completed feasible programme before expanding event model; evaluate
replays it through the callback while child is incomplete. Market projects it,
checks obligations/localwork, and publishDomesticPrefix uses publishStage ofthe
same DomesticCheckpoint ordinal. ProductionPlanningContinuation currently returns
for stage<=publishedStage, so an improving bounded witness of SAME baseline/stage
cannot reach native AtomicReference prefix until terminalcompletion. Laterhigher
SUPPLY still passes; earlier replay must not replace it. This is sourceproven
suppression, but size of native throughput effect is not yet proved.

Native owner drainsactualprefix and rechecks current source/market/generation and
projects through current custody/charged programme before ResourceStock admission.
After its own prefix acknowledgement, samePreparation.choiceGeneration advances;
other accepted choices must still invalidate oldfuture. URGENT prefix currently
keeps ANY valid incumbent with recipe remainder, then discards candidate; distinguish
its own admitted calculation refinement from a different due-only baseline if
allowing progressive same-stage replacements. Actual stock/outputs must remain
counted once by existing projection/request lifetime. No unconditional quotaadd,
producedBefore rebase, crosscapture score comparison or global incumbentkeep.

Proposed narrow cut underreview: publish only strict improvements under the same
captured portfolio comparison, suppress replay/regression/lowerstage, retainlatest
bounded candidate with normaladdressedwake; allow samecalculation refinement without
revoking independent incumbent guards. No diagnostic-driven business state, new
workflow, service pool, canonical store or invented stock. Need meaningful connected
counterexample through Market callback, before/after outputs and exact generation/
reprojection fence. Optional earlierdate-only checkpoint separate unless needed.

Adviser read-only confirms allthreeboundariesrequired;onepublisherfixinsufficient.
ImplementationWIP: explicitDomesticWitness(baseAlternative,finitevalues,evaluation)
onlystrictlyimproves thesamebase+values;generictransientpublishStage slotaccepts
producerpredicate, lowerstage/equalreplaystayretired. Choice.origin isactual
OwnerCalculationDependency fromitsassignedfuture, preservedonphysicalcontinuation.
Onlyowninvocationrefinement bypasses unrelatedURGENTincumbentfence. Programme.refine
receives FULL proposal, retains exactspent charges (includingcompletedmissingorders),
updatesceilingsmax(newcap,spent);remaining applied onceinprojectExecution. Reprojected
residualmust NOT beinputtorefine:thatwoulddouble-subtract. Ordinary independent
capturestillopensfreshprogramme. Semanticgeneration/stockgatesremain. Actualreceipt/
executiondiagnosticscarrysameoriginresultKey forcorrelation, norecorderauthority.
24730targetedPASS:publicationpending/replay/laterstage, completedorderallowance,
3existingrealMarketchains/ready-supplierhandoff. 34076:60frontierPASS,NeoForgecompilefailMap.of11pairs corrected.98454:41crop/4fail;
43409 exact902baselinecomparisonrunning,4ce0acf26privatecheckpointrestoredinfinally. No
nativeperformance ornew regionalfoodclaim. Earlierjoint-value/date checkpoint not
included;don'texpandthecutbeforeconnectedresult.

4ce0acf26 committed,CLEAN. 34076frontier60PASS;diagnostic11-pairMap.of compile error
corrected withMap.ofEntries.98454crop41/4fail.43409EXACT902source+tests baseline
reproducesALLSAME4failures (26s), candidate4ce restoredCLEAN in finally;notnew
regressions,stillopenE3 obligations. Baseline-finding.json andcandidateXML retained.
Names:lateFoodDeliveryCapacity; sellingCoalFinancesGrain; unusedQuoteApproval;
jointTripProvenShortage. The latter returnsUNKNOWN,notINFEASIBLE;donotrelaxchecks
orpretendunknownisprovenrefusal. No blanketoldtestrewrite. Newcutpackage pending.
