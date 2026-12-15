# TEST-05 — первые два сбоя

15 December2026. Source5564717e0 → cf79c6284 → 000ba40c5.
Changes affect four test files only. Production sources and architecture are
identical to deployed5564717e0. Baseline matrix/queue unchanged.

## Navigation

remoteChangesReuseFoundResultAndComponentsWithoutAnotherSurveyButChangedRouteDoesNot
compared full planner work with PedestrianRegion.BUILD_WORK2304. That constant is
a flat-world slice/build budget, not the bound for a complete1530-block route.
Warm reuse still assembles route surfaces in PedestrianCorridorJoin and finalizes
them in PedestrianPathComposition.Finalization. Source inspection establishes
that those two accounted walks alone can exceed2304 without surveying/building
another region. This is not an observed region-rebuild defect.

cf79c6284 replaces the proxy with direct existing diagnostic counters: unchanged
buildsStarted and increased completedHits. reads==0, reuse of the prior result
without work, FOUND for the new endpoint and changed-region invalidation→NO_PATH
remain. The existing finish helper now separately checks each advance spends
0..grantedBudget. No arbitrary larger threshold and no production cost accounting
or caching was changed.

## Sanitary legacy scenario and current obligations

cooperativeWarehouseAdmissionDefersAndReplaysItsSelectedRoutesWithoutReranking
never queried routes. candidate→availableFieldResident→SettlementWorkforce read
an empty HumanPopulation and returned no candidate, producing BLOCKED+next scan.
HumanPopulation.bootstrap intentionally does not create residents.
FrontierWorldState construction calls FrontierComponentValidation.validateResidentOwnership,
which rejects ANY nonempty legacy people.residents(). Adding an explicit medic
and body to the fixture cannot satisfy the current invariant. Bypassing validation
would fail snapshot decode and manufacture an invalid case.

The old positive scenario is removed. Its registration in a legacy process module
is not a valid producer of persons. Expectations were not changed1→2 to keep the
same misleading scenario green. A replacement reachable negative scenario checks
that a canonical unstaffed scan with an available reagent cannot ask for a route,
create work or claim a person, and emits the typed task block and next scan.

Current reusable obligations are checked in their actual owners:

- FrontierV3SupplyWaitIdentityTest.anUnavailableOriginClosesItsProposalWithoutFailingTheSharedNativeTurn
  now covers PLANNING/UNKNOWN_GEOMETRY/SAFETY_LIMIT as unresolved, in addition to
  conclusive NO_PATH and observable unexpected errors. No transfer is authorized
  by an unresolved preparation.
- ClinicalOwnerWorkTest.recoveredSupplyKeepsItsExactSourceWhenAnotherStockSourceAppears
  persists a real typed container order, adds another available dressing source,
  advances TO_SUPPLY→TAKE→Borrow, round-trips the owner again and checks original
  source/order/station/destination account/lots and no premature source debit.

ClinicalOwner/OwnedClinicalPlanning treat wounds with dressings. They do not
implement infection-cell decontamination. The removed legacy full-route replay
contract is not claimed as an equivalent current clinical capability. No active
clinical owner is routed through the legacy population and no retired producer
or API was restored. Remaining legacy sanitary cases are still listed for
separate reachability/obligation review; no blanket deletion was performed.

## Checks and delivery scope

- test05-navigation.log PASS:13 regional-invalidation cases plus10 architecture
  checks. This includes the corrected case and per-advance budgets.
- test05-service-owners.log: NeoForge supply-wait6/6 PASS; frontier compilation
  initially failed because the AutoCloseable binding needs throws Exception.
  Corrected the test signature; no production failure was hidden.
- test05-service-owner-frontier.log PASS:6 clinical owner cases,1 canonical
  sanitary-negative case,10 architecture checks.
- 36 distinct checks pass; architecture checks were run twice and counted once.
- git diff --check PASS. Source committed and clean.

No new game artifact is needed for test-only changes. Live deployment remains
5564717e0, installed SHA25607587e629e295207f1af6988c6469690607c9c5c61a2d50316cfc13a562299b1.
Read-only status confirms far-frontier-v3-live.service active, MainPID734422,
processb6c179c3-fd70-4132-9072-d212496882f4, REGISTERED at240370,330residents recovered,
failed0/conflicted0. Same worldInstance3b6f6706-4880-47a0-be14-44ab30f5b3d1,
world natural-causal-handoff-seed140-20261214, DB pm_main_causal_handoff_20261214.
Evidence test05-live-status.json. No client, experiment or monitor started.

Independent read-only review established both premises and the invariant.
Codebase graph was stale, used only as hints; current sources are decisive.
Pack tracked clean, existing .f0v-baseline remains untracked; governance unrelated
protocol/material-flow WIP and original audit files preserved. No push or SSH.

TEST-05 remains partial: these2 of30 recorded failures have decisions and fixes,
28 still require classification. No full-suite-green claim. The next bounded
slice can review the remaining10 legacy service cases against the same resident
ownership invariant, preserving distinct current obligations before deletion.
