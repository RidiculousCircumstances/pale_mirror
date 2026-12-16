# Need-clock test retirement and starvation owner gap

0e144cb82 removes three old classes / six methods /199 lines; adds55 lines and two
portable checks in ResidentNutritionNeedTest (net−144). Three scheduling-only
methods are DELETE, three methods MERGE into actual profile recovery and pure
interval/rate/modifier checks. No production code changed and no deployment due.

The old need/metabolism/death-clock scenarios require populated HumanPopulation
and resident ActorLocations in FrontierWorldState. Current component validation
forbids that competing ownership, as InitialResidentOwnershipTest independently
checks. Current persistence uses ResidentAuthorityState.profile and household
SettlementActivityState.Person.nutrition; SettlementMealReview applies confirmed
receipt/debit exactly once. The engine's ResidentNeed/ResidentActivity schedules
and rescheduling-after-food transaction are not that runtime protocol.

Preserved checks: bootstrap-declared distinct bounded personal rates without
rerolling, actual ResidentAuthorityCodec recovery with typed modifier, exact
old/new-rate interval fractions and next threshold, refusal of past integration.
Existing current meal tests protect no nutrition at pickup, exact debit before
credit, stale/repeated receipt denial, source failure, death and restart. No old
population is reintroduced. Current three pure nutrition/model/owner groups plus
declaration ownership and architecture guards:44 executions PASS0FAIL0SKIP in44s.
Raw t5-current-nutrition-contract.log and t5-nutrition-final-results retained.

## Explicit open code/contract gap

ResidentStarvationProcessTest's two methods remain unmodified and PENDING with
FIX_PRODUCT_OPEN. Independent read-only source review confirms the old starvation
integration is called only by aggregate population/need/meal/metabolism paths.
Current independent meal owner retains nutrition without a starvation condition;
no current independent starvation mutation producer was found. Pure
ResidentStarvationTest covers mathematics, not actual lifecycle integration.

Canonical architecture.yml frontier-v3-bounded-satiety and resident-life contract
section Independent starvation condition (2026-10-01) require bounded severity,
fractional exposure/recovery, exact interval and isolated health facts, jointly
recovered with nutrition. They expressly require no damage, speed/work penalty or
death consequence. Do not infer physical vitality changes or restore global
HumanPopulation to satisfy these tests. This is a preexisting owner-extraction
gap, not a regression from deleting the six unrelated obsolete methods. Its
current owner/persistence integration still needs a separate connected correction;
this report does not withdraw that product obligation or count it as complete.
