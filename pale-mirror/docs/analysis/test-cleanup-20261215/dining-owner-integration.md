# Current household DINING integration: active causal map

This is implementation work in progress, not a passing product acceptance report.
Current baseline shared-approach T1099 remains open. No historical simulator is
being restored; existing independent V3 owners remain authoritative.

## Immutable partition

BuildingSeat has one zoneId; BuildingDefinition validates exact map ID, unique
chair cell, existing zone with one DINING/REST purpose, and table for DINING.
SeatPlace.Id includes globally unique building ID; layout validates separate
fabric. REST selector and DINING selector already read disjoint authored zones,
even inside one building (furnished kitchen has both purposes). Exact approach
is NOT a reservation key: distinct chairs may share it legitimately.
Add immutable exact authored-place validation to current owner admission and
recovery. No shared mutable board or cross-owner handshake is required by the
current disjoint purpose contract. Reconsider only if an actual rule allows one
purpose to take the other's seats.

## Current path and missing link

ResidentEconomy reads household person/authority/body/resource projections and
uses assigned worker preparation in OwnedMealPlanning. Storage TAKE and later
CONSUME use the resource owner's existing borrow/preparation/native effect/
receipt/release chain; meals hold no stock loan while walking or waiting.
After leaving pickup, planner currently ranks DiningArea floor points;
household serializes exclusion by station. No household SeatUse exists. Native
body capability MEAL currently allows departure/birth without a seat fence;
seatExit/localPosePending currently handle only behaviour REST. Movement order
revision is constant1 even after dining reselection. These must change together.

## Connected implementation required

- Household meal retains optional exact DINING SeatUse; its serial reducer
  excludes exact seat ID among meals. Owner configuration pins authored DINING
  set, validates incoming choice and recovered state. Household schema changes
  must be explicit; do not default a pending physical operation away on load.
- Planner chooses authored DINING chair approach/egress where declared, standing
  floor only for seatless area/fallback. Worker yields retain stable preparation
  identity and revalidate physical availability before final admission.
- Reuse once-only native contact protocol with current body/authority facts,
  extracting only neutral contact logic needed by both real consumers. Keep
  household policy out of behaviour owner. Positive current seating starts
  eating time; recovered historical intent never grants ENTER or elapsed eating.
- Once a diner has arrived at its shared approach, seat entry precedes courtesy
  yield for another chair's approach. Occupied support still fences all movement.
- Retained portion/claim survives unused reservation reselection or standing
  fallback. Changed seat/route identity must invalidate previous navigation;
  exact revisions must agree through HOT/COLD retained travel validation.
- ENTER/EXIT fences, current action handoff, saved-body local exit, unload/departure
  and native operation quiescence include meal. Never COLD-enter over a retained
  physical passenger. Death retires seat intent but pending food consequences
  still settle at their resource owner; no refund from chair release.
- Verify two real diners sharing an approach but distinct seats: each gets its
  own acquired portion, enters, consumes once, exits and admits the next; include
  owner replay/checkpoint split and denied foreign/stale evidence. Preserve
  distinct resource failure and physical corpse cases already checked.

## Active prerequisite

Checkpointa77ffafce adds SeatPlace.authored(bootstrap,home,purpose), exact REST-owner admission/
recovery validation and Job target==chair approach; current planner unchanged.
Also moves attempt-map death invalidation off actor publication callbacks onto
server-thread advance (callbacks only wake work; no non-thread-safe map writes).
First focused run22executions20PASS2FAIL: new test used default unfurnished
bootstrap, so neither actual seat purpose participated. Corrected new fixture
uses pinned furnished r38 content, as the existing authored shared-chair test;
no fictitious global residents or validation relaxation. Final22executionsPASS0SKIP38s;main/pilotcompilePASS;privatecheckpointa77ffafce,notdelivered.
No DINING feature completion claim from this prerequisite.


Current unverified continuation adds optional SeatUse + routeRevision to household
Meal and strict FORMAT13, preserving them across transitions/continuation;
neutral ResidentSeatProgress validation and shared native SeatAttempt.progress
(behaviour consumes it). Positive exact standing after external displacement
terminates old REST pause without remount/credit. New component check added but
not run. Planner/reducer/economy/body interfaces still need the coherent DINING
connection; no feature or green-build claim from these uncompiled edits.

## Implemented and verified current result (16 December, 07:12 UTC)

The preceding sections retain the causal analysis, not current missing-code claims.
Private checkpoints a77ffafce, 8f99d3c47 and 5c1f52f45 implement the connection.
Household Meal now retains exact optional SeatUse and routeRevision; strict
SettlementActivityCodec FORMAT13 rejects FORMAT12. Authored DINING declarations
are pinned at admission/replay/snapshot. Per-home serial owner excludes chair ID,
never the shared approach. Pure ResidentMeal destination selection is reused.
REST independently validates its disjoint authored set; no global seat board.

Current household review observes existing contact before stock settlement but
starts a preparation only with no stock loan. Current exact seated proof gates
CONSUME; pending resource receipts retain phase/portion through closure. Applied
food effects settle once even after displacement. Saved-body exit retains logical
reservation until exact household acknowledgement. Movement/clearance/departure/
birth and common local seat exit now include MEAL and its changed route identity.
Actual body courtesyReady suppresses courtesy when a reserved diner has reached
its own approach, so preparation of ENTER has priority over yielding that support.

Neutral ResidentSeatProgress validates current owner/body/authority/evidence;
actual SeatAttempt.progress is shared by REST and DINING. Fresh accepted receipt
grants exactly one invocation, consumed before callback; recovery observes only.
Authority/body facts are reread at native invocation. Uninvoked unavailable
furniture closes with exact no-effect evidence; an abandoned ENTER returns the
same acquired portion to destination selection instead of reentering the old
chair. Stable seated observation must not mask requested EXIT; settled RESERVED
must not request another EXIT. Both defects were found and fixed before closure.
No historical physical outcome or current pose is invented from pending intent.

Assigned OwnedMealPlanning ranks actual authored chairs, invalidates its retained
cursor after published exact-seat exclusion changes and keeps finite native
unavailability separate from standing-area exclusion. DiningInput now contains
only destination inputs: no resource stock/nutrition/source-admission dependency;
retained supply's exact source supplies relevant departure passages.

Verification:
- 64 JUnit executions PASS, 0 failed/skipped, 49 seconds; includes actual PG
  queued stop/replay, household food, portable meal, authored boundary, lifecycle,
  once-only attempts, slice selection and architecture. Logs/results retained in
  owning build/test-cleanup-20261215/t5-dining-owner-complete-*.
- Six actual contact GameTests PASS, 996.5ms test time / 40s Gradle invocation:
  current ENTER/EXIT/no repeated EXIT, displaced recovered ENTER, grant revoked
  between inspection and effect, removed furniture, DYING passenger and unload.
  Native outcomes come from the production adapter, not fabricated SeatUse events.
- Actual assigned two-cursor planner GameTest PASS, 8.589s / 39s invocation:
  both provisional choices race for the same chair; first publication forces the
  second cursor to choose the other real chair at the same approach; both choices
  pass actual household reducer + event/snapshot roundtrip; stock stays two.
  First run reached these outcomes but failed an invalid final fixture assertion
  requiring ALL aggregate actors absent. Genesis legally contains hive/transport;
  corrected assertion forbids aggregate residents. Failed log retained.
- Four architecture checks and main/pilot compilation PASS. Both packaged JAR
  verifiers PASS; 23 recursive JARs contain none of 859 retired types; native
  library hash unchanged. Global JavaStyle remains an unrelated existing line104
  failure in PedestrianTransitionKnowledgeTest; no suppression.

T1099's unique obligation is transferred to the actual planner, household and
native contact boundaries. Its sole remaining aggregate method/file is removed
(71 lines). Full geographic two-diner NativeHome end-to-end execution was NOT run
and is not claimed. T3307's fixture now reviews completion at its actual done
clock rather than earlier NOW; product validation unchanged. Ten other original
SeatedLeisure methods and remaining broad cleanup remain open.

Delivery is being prepared from clean 5c1f52f45. FORMAT13 requires an explicit
fresh disposable namespace. New runtime test-cleanup-dining-runtime-20261216,
world test-cleanup-dining-seed140-20261216, schema-only database
pm_test_cleanup_dining_20261216; existing owner-life and original worlds/DBs/
backups preserved. No data copied or deleted. Final startup/stop proof pending.

Delivery completed from clean5c1f52f45. Exact proof t5-dining-owner-delivery-proof.json:
new namespace8bbe9ce2-b22d-4cf3-ad9b-845c9b119a79;330+12REGISTERED0fail/conflicts;
firststop5269,ordinary same-world resume5269→6117,finalnativepending0/all dimensions
saved/JVMexit. Selected paired archive remainsinitial5269,manifest/identityverified;
no actualrestore. InstalledmainSHA256014bce4e16c20970956fe4b5d204354ab54c30b380ee9e2a24ed948df2f1d683.
Oldowner-life7521andoriginal12450worlds/DBs/backups untouched.
