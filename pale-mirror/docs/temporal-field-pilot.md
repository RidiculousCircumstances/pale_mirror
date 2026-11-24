# Redwillow field-visit pilot

## Connected boundary

The existing economic preparation selects a worker, tool and declared field and
admits a cultivation job. The field owner keeps authoritative cells, sowing
intent and the retained physical job; resource, equipment and resident owners
keep their existing custody/authority. No seeds inventory or new seed recipe is
introduced: sowing still executes the existing admitted sowing plan.

One Temporal workflow adopts each admitted Redwillow visit and owns
`EQUIP → (CULTIVATE → DEPOSIT)* → CLOSE`. Its safe decision boundary is the
existing `SELECT_CELL` state, after submitted effects and resource loans settle.
It chooses whether to continue cells, unload or finish. The local owner validates
that command and executes cell/tool/movement/transfer microsteps. Other homes
retain local coordination. Previously admitted visits are adopted at their
observed macro phase; an unobserved effect is never reported as completed.

The owner receives monotonic, job-specific process grants in its mailbox. A
missing grant waits at the macro boundary. Normal stock/effect acknowledgement,
interruption, death and cleanup continue independently. Derived grants are
reconstructed from Temporal after recovery; owner lifetime publication causes
their reinstallation after an actor restart. Shared snapshots remain unchanged.
EQUIP also gates the first tool reservation and a new pickup. Already submitted
equipment requests still close. A resident with an unclosed process cannot admit
another visit, bounding retained processes during a bridge outage.

`FieldWorkRules` holds a serial derived session per observed field, independently
of whether Temporal manages that settlement. Scalar
cell facts contain soil/crop, accounted state, blocked access, pending player
break and admitted sowing. Consumer shortfall, deadline, recipe/buffer coverage,
worker position and another worker's occupancy are separate facts.
Logical eligibility for preparing/sowing a free cell does not
depend on ripe cells elsewhere. Current owner validation still rejects stale
cells, duplicate work and invalid resources. Scope facts update only on change;
sessions close on host release. No new world graph or route cache is introduced.

Crop demand has its own coalesced owner-worker calculation, independent of
worker/tool route admission. Finished advisory projections are accepted despite
ordinary publication churn, then refreshed from the newest inputs; changes and
the existing harvest-retry cadence also refresh accrued metabolism. The bundle
has its source tick and feeds both action selection and dispatch. It does not
reserve resources, and committed/carried grain does not make a recipe executable.

An uncovered recipe or near-term replenishment buffer gives harvesting a derived
preference before spatial ranking. Already reached admitted seedbeds retain a
local continuation, including immediate resowing after harvest, even under
sustained consumer shortage. This prevents the preference from becoming a global
ripe-field drain. Once the buffer is covered or no preferred target is available,
ordinary spatial ranking chooses among all eligible work. Native diagnostics
record the projection age, coverage and actual selection reason.

## Waits, effects and recovery

Workflow observations and grants include visit identity and a monotonically
increasing macro-step. A delayed deposit acknowledgement cannot close a later
deposit round. An accepted transfer is captured from the original stock receipt
when the field owner adopts it. Empty/exhausted cargo is reported separately,
without claiming a PLACE. After unload the workflow can authorize more cell work
in the same visit. Occupied cells retain an identified local completion producer;
temporary occupancy is not reported as permanent field exhaustion.

The standalone Worker shares its existing bridge/task queue and gains field
endpoints. Workflow code receives value records only; no ActorRef, live world,
rule session or native inventory. Routine cell steps do not send signals or RPCs.
After a confirmed stage the bridge sleeps until a boundary observation or
recovery; callbacks wake the specific cultivation owner. Slow network calls are
asynchronous. The bridge transport is shared with the existing bakery adapter.

The stopped-world snapshot adds `frontier-v3/temporal-fields.json` with active
visit identities, last known macro-step and pending observations, inside the
existing world archive. A restored in-flight deposit keeps its actual step even
before the first bridge query replies; it must never substitute step1.
Order creation uses Temporal's REJECT_DUPLICATE workflow-ID policy, including
already completed histories: a restart retries/querying the same process, rather
than creating another run of a completed visit. Incoming state cannot regress
behind the saved known macro-step.
The joint checkpoint still captures world, owner DB and both Temporal DBs. Worker
release and explicit `fieldsHome` configuration are part of deployment identity.
No per-effect native journal or second agricultural resource ledger is added.

## Deciding checks

- Mixed mature/empty cells: sowing and harvest eligibility coexist; occupancy,
  changed demand and interference retract the affected advice only.
- Missing/stale grants hold new cell work; valid grants permit it, ordinary
  owner validation remains effective, and submitted effects still close.
- Real Temporal test service: repeat cultivate/deposit, reject stale/foreign
  observations, finish without cargo, replay history and recover pending rounds.
- Geographic pilot: use existing mature/empty cells, record actual sowing while
  ripe cells remain and a real macro transition. Use supported acceleration for
  functional windows, ordinary time for latency. A native COLD observation does
  not establish HOT execution or sustainable nutrition of all twelve homes.
- The separate delivery-latency investigation splits selection/route waiting,
  physical travel and stock admission before choosing another transfer boundary.

## Native observation, 2026-11-24

Game/Worker candidate e83ddc86e, packd836f75, same geographic world/owner DB and
incarnation9b7ddd97-6ede-415e-8ffd-03b554878e37. No player, forced worker, route or
resource injection. Ordinary ticking was accelerated to100TPS for the functional
window and restored to20TPS afterwards. In the retained21second capture, native
owners applied17PLANTED and2HARVESTED effects. Resident4-19/visit211 planted at
tick986881 while its field facts still contained97mature crops,97harvest-eligible
and122sowing-eligible cells. Actual Temporal state for that visit confirmed
EQUIP1→CULTIVATE2, with equipment completion supplied by the native owner.

Visit214/resident4-3 later reached actual DEPOSIT_CLOSED at tick990564, then
CLOSE4→DONE5 at992390. Its tool was no longer serviceable; the workflow selected
unloading/closure while other cells remained, and the owner released the visit.
This is one observed native COLD lifecycle; repeated unload/continue, stale
observations and history replay are covered by the real Temporal test service.
It does not establish HOT navigation or sustainable nutrition of the whole world.

Evidence: ignored build/temporal-fields-20261124/{native-result,deposit-workflow-state,
completed-visit,journeys,travel-completions}.json and stopped native recording
activity-3994c64e-6e6a-444c-b1c8-db1743277edb.jfr (1351events/errors0/evictions0).
The first diagnostic parser attempt failed and restored20TPS/stopped its trace;
it was corrected without resetting or changing simulation outcomes.

New travel samples distinguish the retained canonical departure point from
`travelAsOf`, departure/arrival ticks, path edges and ticks per edge. A courier
trajectory in this capture had169edges×10ticks=1690ticks (84.5seconds at20TPS).
Nine observed trajectory transitions occurred within the100tick sampling window
after their planned arrival; this sampling cannot measure precise overrun.
The previous88.7second delivery spent most of its time with travel active. Its
old trace did not retain path timing, so do not claim it had this exact route.
These findings support investigating distance/pace and service admission
separately; moving travel into Temporal would not remove its declared duration.

Final compatible game/Worker candidate 9a0a45700 was installed into the same world
through normal joint checkpoint stop-1795492708-50115fd6; pack d836f75 stayed
unchanged. Fresh deployment verification passed for the installed SHA512, port,
process and world. All 330 resident owners recovered with 0 failures; target ticking
was 20 TPS with no players. The production bridge retried completed visit 214 after
this restart: before/retry/after all returned DONE5 and the same FINISHED evidence
at 992390. It did not start another workflow run. Evidence:
build/temporal-fields-20261124/{deployment-start,completed-visit-retry,
final-native-process}.json, deploy-verify.log and final-status.txt.

There were no active pilot visits at the final stop. Native recovery in the
middle of a deposit was therefore not exercised; pending-round replay and stale
observation handling have component coverage. This is a diagnostic deployment,
not full-pack, HOT, scale or whole-economy acceptance. Focused checks passed 21 tests
with 1 existing conditional database test skipped; the recovery follow-up also
passed the Worker tests and packaged-JAR verification.
