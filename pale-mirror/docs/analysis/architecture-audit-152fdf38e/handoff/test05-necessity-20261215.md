# TEST-05 — необходимость оставшихся проверок

15 December2026. User explicitly asked to establish necessity before repairing
any of the remaining28 cases. Source000ba40c5→389c2abfd→6fea84cd8→301f77071.
Original471-finding matrix and59-card queue remain unchanged. The added TEST-05
has a separate complete decision table in handoff/test05-dispositions.tsv:
30 original failures plus2 passing tests with invalid premises.

## Result of this slice

Of the28 remaining failures,25 unreachable positive scenarios were removed and
3 meaningful recovery/index checks were retained with valid inputs. Two passing
but misleading scenarios were also removed. One actual clinical consumer gap
received a new test. No production code, runtime rules, validators, formats,
profiles or test expectations were weakened to support legacy residents.

Diff from000ba40c5:71 added/1211 deleted lines, net−1140 test lines;6 test files
changed, including1 deleted file/class RouteConstructionProcessIntegrationTest.
Deleted private fixture elements:5 methods and2 records. No production type or
file removed in this test-only slice. Source clean at301f77071.

## Service cases

All10 positive cases require a resident in HumanPopulation. Current
FrontierComponentValidation.validateResidentOwnership forbids any nonempty legacy
population. candidate→availableFieldResident only reads that forbidden population.
No valid admitted or recovered service state can reach those scenarios.

| Removed case group | Current obligation retained |
|---|---|
| Atomic admission and forged endpoint | ClinicalOwner session/codec and role checks; ResourceStockNativeRules medical family admission; stock exact declaration tests. No infection-clearing equivalence claim. |
| HOT traversal and off-station recovery | ActorColdTravelTest fractional/intermediate pose, exact incarnation and goal recovery; ActorBodyOwnerState exact retry and foreign epoch rejection. |
| Endpoint consume and unknown result | ResourceStockRecovery exact terminal result/ambiguity/idempotency; ClinicalOwner attended work and one-debit dressing tests. |
| Death, late result and cancellation | ResidentAuthority death fences, body no-resurrection, stock UNUSED vs attempted outcome. A real late clinical consumer gap was added as described below. |

The passing missingExactDepotReagentBlocksInsteadOfCreatingServiceWork did not
reach reagent selection: it lacked a medic first. It was removed as a misleading
repeat of the retained canonicalServiceScanCannotInventALegacyMedicOrAskForARoute.
Treatment-station support geometry remains tested. Three readiness/transition
helpers and two readiness records became unused and were removed.

### The one demonstrated coverage gap

Existing clinical death coverage concerned death BEFORE a debit. The new
appliedDebitSettlesAfterCarerDeathAndRecoveryWithoutSpendingAgainOrRestartingWork
retains the actual stock Consume request, commits its debit, kills the medic via
body and resident authority, snapshots the clinical owner, receives the committed
result and closes the stock loan/session. It checks one dressing, one debit,
no resurrection/restart and completed cleanup after the living patient's release.
Release follows the real activity/physical acknowledgement protocol. The initial
fixture omitted those acknowledgements; that failure was corrected in the fixture,
not by changing production completion rules. One test covers the shared gap of
three removed legacy scenarios. No new harness or production API was introduced.

## Road cases

RouteMaintenanceProcess.admitted selects members from the empty legacy population.
RouteConstructionTeamStateSupport.validate also requires population.resident for
every crew member, so manually inserting/recovering such a crew is not a valid
alternative. The14 failing maintenance scenarios and1 patrol→repair integration
scenario were removed. The empty integration test file and two private helpers
were removed as well.

Current generic resource settlement/recovery, body custody, authority, and
fractional travel contracts are retained in their actual owners. Exact tool
pickup/return is separately covered by current equipment owner tests. Old road
fairness, muster scheduling, scene assembly and terminal road compaction had no
reachable road producer; no new tests imitate those obsolete transitions. Current
navigation is not presented as an implementation of road repair.

The passing nonRouteOrUnknownLossCannotBecomeAControlledRouteRepair could pass
for any input because no crew was available. Its actual negative classification
obligation is already directly covered by routeLossClassificationRequiresTheNetworkAndItsPhysicalLayers.
Four independent route cases remain: typed loss classification, exact source
custody/count, bounded grade and declared protocol emission.

## Three useful checks retained

FencedRecoveryStateTest retains the real generic BODY mutation firewall, full
four-family snapshot and stale-epoch engine/reducer rejection. Tests now select
an actual pack-animal actor from the existing expedition-candidate-r1 fixture,
which already serves TransportFleetTest. This requires no HumanPopulation or
new genesis producer. Initial BIOFORM selection was a mistaken assumption: the
bootstrap explicitly uses Hive.absent. That attempt was discarded after the test
failed; the final tests use the source-confirmed fleet producer and pass.

The worksite index test no longer depends on ExtractionAreaPlanning.proposal's
legacy staffing permission. A bounded explicit declaration fixture extends the
real public ExtractionDeposit/ExtractionSiteState append contract. It preserves
prior keys, checks new point/chunk visibility and checks that depletion alone
does not rebuild the declaration index. Reclassification has its own retained
witness test. No plan-admission, staffing or geology-success claim follows.
An attempted NativeMiningBlueprint.append on an authored-infrastructure layout
correctly failed; the final fixture uses the matching authored declaration
contract without modifying either production guard.

Correction to earlier NBT notes: the original failure at WorksiteWitnessTest:180
was the empty proposal from the staffing gate. The selected quarry deposit DID
exist. A previous report described it incorrectly as absent; that diagnosis is
corrected and linked to this report. The original failure evidence is unchanged.

## Verification

81 distinct selected cases pass across bounded batches:

| Class | Cases | Evidence build/architecture-audit/ |
|---|---:|---|
| SettlementServiceWorkProcessTest |2|test05-service-cleanup.log|
| ClinicalOwnerWorkTest |7|test05-clinical-late-result.log|
| ResourceStockRecoveryTest |5|test05-service-cleanup.log|
| ActorBodyOwnerStateTest |7|test05-service-cleanup.log|
| ActorColdTravelTest |10|test05-service-cleanup.log|
| ResidentAuthorityRulesTest |12|test05-service-cleanup.log|
| ResourceStockNativeRulesTest |3|test05-service-cleanup.log|
| RouteMaintenanceProcessTest |4|test05-recovery-worksite-final.log|
| FencedRecoveryStateTest |11|test05-recovery-worksite-final.log|
| FrontierV3WorksiteWitnessTest |10|test05-recovery-worksite-final.log|
| FrontierArchitectureTest |10|last batch, counted once|

The initial service cleanup batch failed only the new clinical fixture's missing
release acknowledgements; all other cases passed. The corrected clinical suite
passes. Final recovery/worksite batch35/35 PASS. git diff --check PASS. Unchanged
native kernel reused with buildNativeNavigation excluded; no fresh Rust build.
No further repetition of unchanged cases or long game experiment was needed.

All30 original TEST-05 failures now have dispositions, and the added owner test
passes. This closes TEST-05, not the full audit or a full-suite acceptance gate.
Other known generic guardrail failures remain documented in the prior report.

## Delivery and workspace

Only tests changed, so no game artifact/deployment is required. Deployed production
remains5564717e0, SHA25607587e629e295207f1af6988c6469690607c9c5c61a2d50316cfc13a562299b1.
No runtime mutation, client, capture or experiment was started. Separate source,
pack and governance histories/WIP are preserved. Pack tracked clean with existing
.f0v-baseline untracked. Governance protocol/material-flow WIP and original
untracked audit artifacts remain outside these scoped commits. No push or SSH.

Next work returns to the original architecture queue, starting remaining private
helper/cache cleanup with fresh reference checks. Full59-card/471-finding
completion, re-inventory and final architecture comparison remain open.
