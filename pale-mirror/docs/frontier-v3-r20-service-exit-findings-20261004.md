# R20 service-exit diagnosis — 2026-10-04

## Scope and evidence

Read-only live diagnosis followed by connected source inspection, not a fix,
deployment or acceptance run. Implementation: `/home/rd/proj/pm-f06r3-facility-lane-recovery`,
source `aa158ccb2e5ad80a2a8b6880070adaaa6129dc25`, schema247. Live runtime:
`/home/rd/far-frontier-server`, world `frontier-v3-uae-r20-20261004`, service
invocation `debf1b87f4fa42d8bc1c7bef4b1697d2`. Server remains active; canonical
time/revision advance. No fresh quarantine or runtime exception was found.

At revision198948/t129692, Clearwater has154 bread,21 retained meals and21
starving residents. Farmer `resident:7-13` is physically and canonically at
body135,65,14, phaseCLEAR_ACCESS, claim `claim:resident-meal-7-13-51419`,
scheduled due52571. Its body is present, not lost. Its work owner remains
`job:site-harvest-7-wheat-field-4`; work yielded to self-care.

Log18:46:46 records exact bread-take prepare/confirmation, then
`service_exit:no-available-supported-exit`. No following consumption/access-clear
trace was found. The observed failure is a local service deadlock, not proof
that the entire world engine crashed or that the field independently failed.

Saved snapshot revision199922/t130319 was decoded read-only with the existing
compiled production codecs, without WAL replay or live mutation. Snapshot and
log are retained under the implementation checkout's
`pale-mirror/build/r20-service-exit-diagnosis-20261004/`.
Vanilla read-only block tests confirmed the actual local geometry. No client
campaign, test suite, source change, restart, reset or publication occurred.

## Confirmed findings

### EXIT-01 — Waiting reservations exhaust the useful exit region

`ServiceClearanceTargets.exits` selects only cardinal neighbours of the declared
service boundary. `ServiceDestinationClaims.excludedFor` excludes every other
living body and every other meal's retained clearance target, including meals
still in MOVE. Waiting/clearance positions may occupy that same exit perimeter;
there is no protected escape capacity in this connected allocation path.

The exact saved state returns ten unexcluded exit candidates. Seven are removed:

| Support position | Excluding owner |
| --- | --- |
| 133,63,14 | meal resident:7-3 / MOVE |
| 134,64,12 | meal resident:7-4 / MOVE |
| 135,63,12 | meal resident:7-11 / MOVE |
| 135,63,16 | body resident:7-1 |
| 133,63,13 | meal resident:7-2 / MOVE |
| 133,63,15 | meal resident:7-5 / MOVE |
| 134,63,16 | meal resident:7-8 / MOVE |

The service occupant cannot exit; the waiting meals cannot obtain the occupied
turn. `ResidentActivityProcess.admission` returns RETAINED_MEAL before considering
service turnover, and the HOT MEAL branch does not run idle clearance. Thus the
existing idle-area evacuation does not resolve these waiting meal reservations.

### EXIT-02 — Remaining candidates are not the exposed physical support

After exclusions only136,63,14;136,63,13;136,63,15 remain. Live read-only block
tests confirm yellow concrete at Y64 for all three columns, and at Y65 for Z13
and Z15. Y65/Z14 is air. All three proposed supports therefore put the target
body inside the Y64 floor; two are also wall columns. Physical rejection is
correct, not a Minecraft navigation malfunction.

The depot explicitly declares its threshold support at136,64,14. However,
`SettlementPedestrianGround.localSupports` includes public access surfaces,
not this threshold. `FrontierGrayboxPlan.publicAccessSurfaces` returns the
depot's exterior owned service surfaces; `KnownPedestrianGround` consequently
returns natural terrain Y63 for these internal columns. The exit selector does
not reject that wrong-height/walled candidate before offering it to HOT.
Correcting the support alone does not establish healthy throughput: escape
reservation and public-access legality still require coherent treatment.

### EXIT-03 — One blocked clearance stalls food and work

`ResidentMealProcess.reduceHotEffectObserved` advances a confirmed TAKE to
CLEAR_ACCESS. CONSUME requires a witnessed exit outside the service boundary.
`ServiceAccessCoordinator` retains the entrance turn while the actor occupies
it. Consequently resident7-13 holds bread but cannot consume it; other meals
and depot-dependent work wait. Retained EAT prevents the farmer from resuming
harvest. This is the observed causal chain, not a new diagnosis of crop growth.

Eating need not depend on returning home; it does not here. The remaining
dependency is clearance-before-consumption without a guaranteed executable exit.
Do not solve this by falsifying consumption, force-clearing occupancy, teleporting
the actor, dropping custody or hiding the hold.

### OBS-01 — Green verdict does not detect this non-progress

`FrontierV3DiagnosticJson.summary` derives green solely from zero incidents
awaiting review. It does not assess these overdue retained activities. The live
summary remained green while all21 residents starved with bread present.
`FrontierV3ResidentMealNavigation` logs only a reason change; its empty-list
warning does not expose candidates, exclusion owners or physical rejection
reasons. The failure required joining snapshot allocations and physical geometry.
Green is therefore not evidence of working food/harvest throughput.

### COVERAGE-01 — Existing targeted checks leave this connected case open

Inspected `ResidentMealKnownNavigationTest` checks one occupied exit and one
reserved destination; the native meal-navigation test checks a reached-pocket
replan predicate. Those checks do not establish liveness when concurrent meals
reserve the usable exit perimeter and remaining survey targets lie inside the
authored floor/walls. This is a coverage limitation, not a claim that all existing
tests are useless. No new tests were written or run for this diagnosis.

## Repair direction at diagnosis time

Repair the shared service-access allocation and shared known facility geometry,
not farmer/depot special-case movement. Distinguish temporary waiting destinations
from required exit capacity; ensure waiting applications cannot reserve the only
executable escape, and provide owner-safe reallocation/turnover where needed.
Use the declared exposed supports and passage legality consistently in COLD and
HOT; no independent pose writer or physical pathfinder replacement.

Expose persistent non-progress with the exact occupant, reservation owners and
candidate rejection causes. Verify the connected concurrent allocation → take →
physical exit → consume → next applicant/work continuation path proportionately.
Do not repeat unrelated matrices or call startup-green product acceptance.

The prior `aa158ccb` bakery input-departure repair concerns a different missing
observation and is not disproved by this separate meal-exit deadlock. How the
current reservations accumulated historically is not fully reconstructed; their
exact present causal effect is established from the saved/live state above.

## Implemented correction and verification

The user subsequently authorized repair and deployment. Shared service geometry
now exposes a disjoint immediate egress region, filters known-blocked columns,
and excludes it from waiting destinations. Declared facility ingress supports
are part of the shared ground datum; knowledge of support grants no passage
permission. Immediate exits respect actual bodies/committed movement, not future
preferred meal targets. Temporary-area turnover also covers the egress region.
Old waiting pockets are reconsidered in HOT and COLD without changing saved food,
job, person identity or resource claims.

Connected review also found that a sparse COLD entrance stops before the boundary
or at an intermediate boundary station. Its committed leg and actual entrance
checkpoint now retain the service turn. Interior users take precedence over
entrants; distant waiting travel remains concurrent. Authorized entrance steps
are not mistaken for prohibited parking. Existing cohort coverage caught these
connected conditions during implementation; they were repaired, not waived by
increasing test time or weakening nutritional/custody assertions.

Focused run74915 PASS24s:20 functional frontier checks (8 known meal-navigation including
2 added regressions,11 meal-process and1 HOT turn),5 architecture checks and1 NeoForge waiting-leg
navigation check; compileJava/compileTestJava/pilot and guardrails passed.
The existing cohort check requires at least two distinct residents to eat under
ordinary due budget, with exact bread consumption; the sparse single-meal check
and snapshot/recovery checks also pass. Prior failures were used to repair this
connected COLD path, not classified as harness defects.

Checkpoint `62e533d81984ba9a09842505a5c5aeaae5f95a54` implements this correction.
Read-only evaluation of the original revision199922 snapshot with the repaired
production code yields six legal, unoccupied exits and a supported route
135,64,14 → 134,64,14 → 133,63,14 for resident7-13. Its original CLEAR_ACCESS
phase and resource claim remain unchanged; this is route evidence, not a fake
consumption or a runtime acceptance result. Clean detached package/guardrails
run55010 passed in10s; schema247 is unchanged.

The empty-physical-exit warning now lists offered supports and physical rejection
dispositions. OBS-01's summary-green limitation remains OPEN: this repair does
not introduce a general persistent non-progress incident subsystem or change the
meaning of the summary verdict. Live graphical multi-cycle acceptance remains
unproved until separately observed. Deployment identity/outcome belongs in the
continuity ledger and the identity-bound local deployment receipt.
