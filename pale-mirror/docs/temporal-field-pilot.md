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

`FieldWorkRules` holds a serial derived session per observed pilot field. Scalar
cell facts contain soil/crop, accounted state, blocked access, pending player
break and admitted sowing. Harvest demand and another worker's occupancy are
separate facts. Logical eligibility for preparing/sowing a free cell does not
depend on ripe cells elsewhere. Current owner validation still rejects stale
cells, duplicate work and invalid resources. Scope facts update only on change;
sessions close on host release. No new world graph or route cache is introduced.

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
