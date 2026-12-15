# Production planning consolidation — 15 December 2026

Base22e4fbab0c55fbd39f23fcc81c57917475ce2ee5;
resultba2a72e027c449a3816dfd019d16c523f212fe61.
TEST-06,GRAPH-01(H14),CYCLE-01(S1619),DEM-01(H02),MKT-01(H08).
Original152fdf38e matrix/queue unchanged. No public wire/schema change.

## TEST-06: current obligations and root causes

All four original cases protect reachable, useful obligations. None deleted.

1. Late recurring food delivery: real describeSelected defect. The earliest
consumption deadline previously made ALL replenishment urgent; later delivery
capacity became0 even for later recurring meals. Reuse DatedStockCoverage:
stock arrivals plus selected releases at their actual releasedAt and
batches*outputPerBatch. Selected purchases are not credited against their OWN
urgent need. A late selected output cannot erase an earlier shortage. Production
input dates are classified separately from consumption; the existing conservative
whole-purchase bound for a genuinely critical input is retained. Unrelated
aggregate-shortfall callers keep their old arithmetic. Existing horizon/date/
no-physical-food assertions now pass; one direct early5/late200 regression added.

2. Fuel quote capacity: valid admission/price/expiry/recovery checks, but the
fixture combined capacity clipping with approval revocation. Offer.lot
intentionally revokes organizer consent; ConditionalProcurementTest preserves
that contract. Current capacity fixture now publishes its explicitly approved
selected lot before varying capacity. Losing the selected units still rejects;
unselected suppliers are never qualified. Price discount/duration/withdrawal/
cash/expiry negatives remain.

3. Previously named proven-shortage trip: bounded optimization legitimately
returned UNKNOWN. An unfinished maximum is not proof of INFEASIBLE. Renamed to
anUnresolvedTripCannotReserveTheHouseholdsUrgentBread, retaining the actual
negative contract: no FEASIBLE/covered obligations, no consumption reservation,
no transport admission. Lower-level finite material shortage proofs remain.

4. Sale coal then buy grain: two distinct input boundaries.
The bakery-only fixture omitted its unrelated current first-aid reserve.
It now carries a real unclaimed bandage, without changing medical policy or
dropping a demand after calculation. That alone did not fix financing.
Actual defect: calculatePortfolio checked executable wheat purchase0 at cash0,
so 0<0 returned before considering the sale which could finance it. The existing
quotingSupply projection retains nonbinding make-or-buy inquiries. Use it only
for the unfunded-demand check and EconomicExchangePlanning.cycles discovery.
The complete dated/common witness, value comparison, actual first-step custody/
cash calculation and ordinary native admission remain unchanged. Future proceeds
never become current money/title. Positive first-sale-only assertions, crew return,
empty immediate purchases, unchanged physical stock and independent food capacity
all pass. No larger solver budgets or retry loops.

Additional two baseline failures found in the selected OwnedProductionDemandTest:
- resumedBaking compared whole Result records including independent random query/
  invocation UUIDs. Compare requests,supply,chain,workplaces and material event/
  transfer outcomes instead; require distinct query identities. Suspension/
  preparation reuse and exhausted-fuel negative remain.
- the shared bakery fixture asserted saleable warehouse wheat0 even when a second
  oven consumed its own local wheat and3warehouse wheat genuinely remained.
  Assert saleable wheat within actual warehouse quantity, preserving zero when
  all grain is station-local; retain the closer-ready station and one-batch checks.

Both additional failures reproduced after restoring ALL changed production files
to22e4fbab0, before repairing their expectations. See wave4-baseline-frontier.log/
wave4-baseline-results. Resumption's first difference is the query UUID; station
case fails0vs3 in the original code too. No obsolete gameplay restored.

## CYCLE-01 / DEM-01

ProductionCatalog now owns its exact station/equipment/recipe compatibility
predicate. requireEquipment still runs first, then capability,equipment capability
and processing mode checks. All internal and adapter consumers migrated; public
OwnedProductionDemand.supports wrapper removed after current source,28unchanged
installed addons and installed Visuals showed no external class consumer.
HouseholdFoodDemand/Buffer no longer depend on the optimizer for compatibility.

New and continuing repair use one private closed process constructor for the
service product/station identity and one-unit repair-target limit. Callers retain
their own materials,remaining work,burn,labour and completion binding calculations.
Template.inputs is exactly the former materials map passed to process(recipe,...).
No change to service keys,sorted alternatives,local stock scopes,completion
predecessors or target deduplication. Existing repair/stock/recipe cases pass.

## GRAPH-01 / MKT-01

Graph reading map: sourceExecutionPursuits reads actual retained producer work;
materialCommitments reads stock-acknowledged material events. These are different
facts and remain separate. sourceCommitments reads admitted source requests and,
for renewal,may read the SAME request again from a newer economy plan.
sourceView therefore memoizes the immutable projection by COMPLETE request
record(quantity and witness included),inside one graph builder/snapshot only.
The two bounded plans allow at most512entries. No cross-tick cache,new authority
or loss of source identity/revision. Existing19graph cases cover quota3of3,
renewal,pending/missing publication,edges and retained waits.

Two identical selected-publication paths share publicationsFor(selected,qualify).
Key generation stays at each caller. Qualification runs on the worker; published
reads preserve their previous fallback. Full qualification and current-stock's
purchase-only capture remain separate because merging them would invoke export
suppliers in a different mode. No new synchronous solver or supplier read.

## Verification

213 distinct selected cases PASS across bounded connected batches:
HouseholdFoodDemand3,architecture10,ProductionStationRecipe2,
OwnedProductionDemand91,ProductionChainAllocation37,ConditionalProcurement7,
OwnedCropDemand44,EconomyGraph19.
Evidence under implementation build/architecture-audit:
- wave4-current-results and wave4-checks.log: initial170cases/3failures
  (financing fixture was initially attached to another identical literal; fixed
  and unrelated fixture restored before final verification).
- wave4-exchange-fixture.log: medical backing alone was insufficient.
- wave4-baseline-frontier.log/results:2additional failures also baseline.
- wave4-corrected-cases.log:2frontier/2neo exact cases PASS.
- wave4-final-integration.log/results: complete37material/7consent/44crop suites
  and architecture PASS after discovery correction.
- wave4-verification.json: deduplicated213case outcomes,none failing.
- wave4-addon-proof.json:28addon hashes match baseline,0OwnedProductionDemand
  class references in addons/installed Visuals.
- wave4-package.log:main/test/pilot compile,jar/verifyPackagedJar PASS.
- git diff --check PASS. No full-suite or native gameplay acceptance claim.
Unchanged verified native kernel reused:
c3b8d3d1bde78133bdd7d05a80cd06c626f82ecaaa004df302b4157205995928.
No fresh Rust claim. Read-only reviewer examined fixes and caught the misplaced
fixture wiring;main corrected it. Reviewer ran no tests/mutations.

No production file/type removed in this slice;13files121added/46deleted.
The gain is one owner for compatibility,one repair-process construction,
one selected-publication branch,one projection per exact request/snapshot,
and correction of recurring/discovery demand semantics.

## Runtime recovery and delivery

Before installing the new artifact, previous22e4fbab0 JVM1534568 had been killed
by GLOBAL host OOM at19:15:46+0500(14:15:46UTC),during parallel solver checks.
This was not a clean native shutdown or a failure of the not-yet-installed build.
Kernel log wave4-previous-runtime-oom.log certifies global_oom; service peak16.5G.
Exact memory contributors beyond the retained kernel evidence are not established;
do not claim a specific application leak. For the next heavy solver checks stop the exact disposable server normally
first and use --max-workers=1; do not assume that this worker flag alone proves
enough host/native-memory headroom. No runtime memory cap/timer was raised.

Recovered BOTH world and database through the existing pack baseline restore:
stop-1797240366-70600550,423MiB paired image,464MiB displaced live world.
wave4-joint-restore.json/log PASS in3.7s; tree
f398ee661bf68a6d6ef7c03705dc32d35c8a11e3e750923f0f330d1cad62ea0a.
The restored owner-stop receipt certified a clean stopped pair before compatible
artifact installation; no unclean world was called a clean save.
Rollback loses simulation progress after that checkpoint,as authorized.
No JVM/gameplay run was used to fabricate a save marker.

GameSHA256ed2ba124f2f9dabeb94fc3f79163569789c8ab27c5922ad4e9e116bfcf744aff.
SHA51282cdc30fe3d368a6760c3828dd206543f76865e03c34770a07055cb47d13ae22b4e2a000aea7b4e34202a7b9efeb4b4298e1e4256b3a174a11eec4e830dac124.
Preflight and183-file pack publication passed; Visuals/native unchanged.
Installed through shared pack hosted-artifact installer; compatible clean resume
from restored old artifact76122645... . Fresh deploy verification PASS,notBefore1797344789,service MainPID1674526,
Java1674587,port25565. Process13e4b8e6-804d-4d4a-bd19-538b2dc769b7;
worldInstance3b6f6706-4880-47a0-be14-44ab30f5b3d1.
At4549fresh status REGISTERED,recovered330/failed0/conflicted0;
security12recovered/failed0. Same natural-causal-handoff-seed140-20261214 and
pm_main_causal_handoff_20261214,with explicit paired rollback of later progress.
Proof wave4-deployment-verify.log and wave4-live-status.json.
Fresh cgroup current16.04GB;host available8.7GiB after startup. No further heavy
checks overlap this process. No application-memory-leak resolution is claimed.
Source/pack tracked clean;pack .f0v-baseline untracked retained. Governance
protocol/material-flow WIP and original untracked audit preserved. No task-owned
client/display/capture/experiment/monitor remains.
No SSH/push/config edit.174GiBfree before recovery/staging.
