# CAP-01 / SAT-01 / ECO-05 · 15 December 2026

Base: ba2a72e027c449a3816dfd019d16c523f212fe61. Result: 761918646b4babfcd5a8d5ee5996d1de98fa3dbb, verified and deployed.
Original matrix/queue remain the 152fdf38e baseline. No source/schema/format migration.

## Actual process and simplification

CAP-01/H09: the existing allocation owner receives an immutable partial food or full
forecast publication, reads the prior accepted publication, asks EconomyHandle to
accept it, then notifies preparation, export consumers and trade in that order.
Two existing notification mechanisms now each have one method. Separate counters,
getAndSet, owner acceptance and prior reads remain in their original positions.
Early food cannot revoke exports; selectionsChanged stays separate.

| Case | Partial food | Full forecast |
| --- | --- | --- |
| Refused/stale publication | No counter or callback | No counter or callback |
| Accepted unchanged food | Counter, then trade if present | Counter, export diff if nonempty, then trade |
| Accepted changed food | Counter, preparation, trade | Counter, preparation, export diff, trade |
| Removed export item | No export update | Union of old/new keys includes removal |
| No trade owner | Preparation still notified if changed | Preparation/export still notified; no trade wake |

Temporary static expansion of the two helpers reproduces both original method
bodies exactly modulo whitespace. Evidence: wave5-cap-equivalence.json and
cap-equivalence.py under the implementation's ignored build/architecture-audit/.
This source equivalence proves retained branch/callback order without a permanent
test of private helper structure. EconomicAssessment owner tests verify acceptance.

SAT-01/H03: CpSatHeatTransfers now owns initial station heat, heat bounds, heat
conservation, dated non-forking transfers and selected HeatTransfer capture. The
caller still owns the one CpModel, integer serial, material needs, ranks,
objectives and search policy. No second optimizer, scheduler or resource authority.
Fuel needs retain p.fuels iteration order, not the returned TreeMap's order.
Work receives the populated fuel map. No search budget/objective/rank change.

A temporary constructor probe captured six models: same station, two stations,
and delayed material, each full/relaxed. Variables including order/names/domains
match; all constraints including multiplicity match. Text protobufs are NOT
byte-identical: the original IdentityHashMap outgoing/successor iteration already
has unspecified identity order; those final conservation/at-most-one groups
reorder. The extraction preserves those map types and their call positions.
This establishes mathematical equality, not identical bounded-search tie results.
Evidence: heat-probe-before/, heat-probe-after/, wave5-heat-equivalence.json,
retained HeatModelAuditProbeTest.java. The temporary probe is removed from sources.
The probe initially exposed two setup errors (incomplete price keys, missing
OR-Tools loader); both corrected before collecting baseline models. The first
candidate compile caught a local variable shadowing the local-stock field; fixed.
None was a hidden production/test failure.

A permanent behavioral case checks a real upstream product plus residual heat:
same station succeeds and captures predecessor/consumer/scope in the witness;
two stations cannot transfer heat even though the product may move. Existing
real-gap expiry and shared-workplace/fuel-negative cases remain intact.

ECO-05: CanonicalProduction is a pure typed view of one immutable Input and its
exact admitted plan. Admission equality and source progress each have one reader;
no mutable cache, new allowance, quota union or source of truth. URGENT retains
support → station → material → source evaluation order; source progress stays
on demand, after the earlier protection cases. COMPATIBLE and LOCAL_RENEWAL
remain different policies, not modes of a merged boolean decision.

## ECO-05 decision table

| Snapshot fact | COMPATIBLE remainder | URGENT incumbent | LOCAL_RENEWAL |
| --- | --- | --- | --- |
| No plan, admission differs, or stock plan differs | Unknown/not published | No canonical fence | Existing current-input qualification and owner receipt still required |
| Live matching untransformed operation or promised preparation | Capture exact material/source remainder if known | Protect unless earlier confirmed support-loss branch rejects | New work solves real stock/station/worker constraints; no URGENT-only fence |
| Material progress missing/incomplete/different programme | Unknown | Protect | No invented fulfillment or union of old/new quotas |
| Known unfinished material event/output quota | Exact pending event outputs | Protect even if source output counter already complete | Actual programme backing and common witness required |
| Known positive source remainder | Exact remaining source quantity | Protect | Existing bounded new-work comparison |
| Missing source publication | Unknown; cannot certify coverage | Protect, UNKNOWN is not exhaustion | Does not grant source capacity |
| All quotas fulfilled, no earlier live station/material remainder | Empty known remainder | Release | Eligible real new work may renew |
| Rate drift with physical backing intact | Capture remaining quantity; new comparison sees actual rates | Preserve ongoing work; reforecast separately | Uses current rates |
| Field layout change or depleted mining support | Physical progress does not pretend fulfillment | Allow replacement even with unknown tool image | Actual available source constraints |
| Confirmed lost tool/support, all referenced tool images known | Remaining obligation may still be positive | Allow repair/replanning | Existing repair/material/work constraints |
| Missing tool publication alone | Progress remains independent of tool image | Unknown tool is not confirmed loss | No invented tool or new executable work |

COMPATIBLE adoption re-reads current remainder and requires preserved.covers(current):
completion may shrink the obligation, but a different/new programme needs a new
comparison. Receipt-before-retirement at allocation advance is unchanged.
Existing crop cases cover live bakery, recovery before producer turn, source
exhaustion, backing loss, unknown producer/tool, compatible publication, local
renewal and road-food commitments. Four added assertions distinguish a known
unfinished harvest, lost backing without fulfillment, unknown progress and
known source completion using the existing recovery scenario.

Historical owner-mismatch asymmetry is explicit: a source row records both raw
progress and producerMatches. COMPATIBLE requires matching owner; URGENT retains
its former raw-progress rule. Normal capture selects home-bound handles, their
publication guards reject foreign owner, and plan construction checks source
world/home. No reachable mismatch was found; no speculative policy change added.
Canonical progress now computes raw facts before rejecting an artificial foreign
Input; this is not a supported owner-publication path.

## Verification and delivery

120 distinct checks PASS: ProductionBatchScheduling10, ProductionChain37,
ProductionContinuation3, OwnedForestry8, architecture10, OwnedCrop44,
EconomicAssessment8. The temporary constructor probe is diagnostic evidence,
not another product test. Main/test/pilot compile, JAR and verifyPackagedJar PASS.
Evidence in implementation build/architecture-audit/wave5-{frontier,neoforge,
station-heat,package}.log and wave5-verification.json. Six changed files,
181 lines added / 103 removed, net+78; one new Java file. This series reduces
responsibility coupling and duplicate policy reads, not source line count.

The exact live runtime was stopped normally BEFORE solver checks; no native
server or second heavy solver JVM competed for memory. --max-workers=1 used.
164 GiB filesystem free before staging; no new checkout or large capture.
No reset/rollback this time: clean compatible resume of the same world/database.
Preflight,183-file pack index,publication and shared installer PASS.
Installed SHA256: 36a7097932864f133a1d64d9cd75c1135e7e34105330b39625af736b63d0c7b8.
SHA512: f045872ac8c43044f305c7219c71d99d2b81fd86e3fed31154aafc87f2f14bb114cdf447dbd27dbc4b6cb723bc2c9d0cd2678b5cb645d9645497be801171324e.
Fresh deploy verification PASS, notBefore1797346328, port25565,
far-frontier-v3-live.service MainPID1816232, actual Java1816257.
Process1d8c8155-a443-48a9-9296-5e9ca566adb6;
worldInstance3b6f6706-4880-47a0-be14-44ab30f5b3d1.
At22311 fresh REGISTERED, recovered330/failed0/conflicted0,
security12recovered/failed0. Runtime /home/rd/far-frontier-server;
world natural-causal-handoff-seed140-20261214,DBpm_main_causal_handoff_20261214.
Visuals unchanged; native navigation kernel unchanged/reused.
Receipts wave5-{deploy-preflight,publish,install,deployment-verify}.log,
wave5-live-status.json and wave5-final-receipt.json. Host available11GiB,
service memory13.16GB after startup. No task-owned test/client/capture remains.
Source and pack tracked clean; unrelated governance WIP/untracked audit preserved.

No full-suite, performance or native physical-gameplay acceptance claim. Existing GEO-02 projection discrepancy is unrelated and remains
open. Native kernel reused, not rebuilt. Read-only independent reviewer found no
blocker and caught the need to preserve fuel-Need order before implementation.
All mutations/checks/delivery were performed by main. No SSH or push.
