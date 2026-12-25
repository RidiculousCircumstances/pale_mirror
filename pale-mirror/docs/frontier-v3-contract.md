# Pale Mirror Frontier v3 contract

Status: accepted target architecture, including the 2026-09-18 execution-model
amendment. Implementation conformance is recorded separately in the ledger and
ARC-001; this document does not certify the current build.

## Retired hive-supply feature (2026-10-07)

The obsolete settlement-to-hive bread-supply feature is retired, not disabled behind a flag. Its contracts, RouteOperation/OperationAssembly/OperationTravel state, interception knowledge, cart projections, payloads and development profiles have no production or recovery owner. Current goods trade uses GoodsTradeContract, Shipment, TransportMission and UnitGroup, generic custody, UAE and shared goal navigation. The independent hive assault, physiology and internal nutrient transport remain supported. Retired wire tags are reserved holes; incompatible snapshots and WAL are rejected before runtime admission. Removal uses state schema 258 and persistence envelope 102; disposable worlds are recreated, never migrated.

This document is the stable contract for Frontier v3. Implementation details may
change, but changing an invariant or player promise here requires an explicit
product and architecture decision in the same commit.

The mandatory ownership and recovery refinements needed before further
materialization breadth are specified in
`docs/frontier-v3-seamless-foundation.md`. They are part of this contract, not
an optional implementation note.

`frontier-v3-execution-semantics.md` specifies the accepted knowledge,
physical-activity, cross-scene and crash-confirmation boundaries and their F0
acceptance criteria. It is normative, not a claim that current code meets them.

## Player promise

### Expedition supplies and cohesive travel (accepted 2026-10-07)

Units can carry bounded personal supplies alongside their work cargo. Resource
custody, economic title and claims remain in the existing ledger; retained
personal placement is presentation metadata, never resource identity or proof
of physical pickup. Food consumption confirms only the eaten portion and leaves
the rest in inventory. It neither completes work nor requires a return journey.

Before dispatch, provisioning must reserve and actually load a forecast for
outward travel, work, return and a declared margin, using roster metabolism,
satiety, nutrition and route duration. Transport follows the actual combined
load and each assigned carrier's capacity. Long distance alone does not require
an animal. Animal transport uses an identified chest donkey with goods and
supplies distinguished by claims, not fixed slots. Bootstrap one finite animal
per settlement; exclusive reservation lasts until actual return/disposition.
Loss does not create a replacement or teleport its load.

Travellers eat personal or physically local group supplies. Their ordinary
hunger selection cannot send them independently home. The mission decides
rest, paid replenishment, itinerary changes or return. Foreign replenishment
always uses money: a bounded sender-treasury budget is a reservation, not a new
balance. Actual receipt settles the purchase; cancellation returns its hold to
the budget and termination releases unused funds. Residents have no money.

Generic groups own route progress, pace and formation slots without a required
leader. Local avoidance cannot silently split the group indefinitely. Casualties
change the live roster and feasibility while retaining exact cargo consequences.
Shared UAE/navigation remains the only actuator, with actual HOT/COLD/restart
positions and no teleport, historical replay or per-tick position WAL.

These are required outcomes, not current-build acceptance. The active order
`work-orders/PM-EXPEDITION-PROVISIONING-20261007.md` owns this implementation cut;
the continuity ledger distinguishes implemented source from missing integration
and native evidence.

The world develops without the player. Settlements, the hive, people and
resources retain their identities and history. On approaching, the player sees
current activity and can intervene through ordinary Minecraft actions. Leaving,
returning and restarting do not themselves create resources, reset work or undo
confirmed consequences. HOT/COLD remains an internal execution detail, not a
visible switch between two worlds.

The graybox proves that promise with readable placeholder geometry. It is not a
separate diagnostic simulation and cannot use labels or operator commands to
hide a missing world process.

## Execution model and document ownership

Frontier v3 is one autonomous domain simulation with variable execution detail,
independent physical custody and two-way Minecraft observations. HOT and COLD
name execution strategies over that simulation, not separate world states or a
settlement-wide switch. Each affected actor, asset or bounded front independently
has presentation demand, physical interaction eligibility and execution authority.

The domain owns goals, exact identities, relationships, resources and semantic
progress. Minecraft navigation, collisions, damage and transfers supply real
facts that the domain must reconcile. A scene coordinates bounded physical
execution; it cannot own another job, economic result, schedule or progress
history. An actor's lifetime is independent of any job or scene using it.

Materialization has three distinct contracts: current-state projection,
irreversible physical interaction and deferred causal aftermath. Projection may
supersede obsolete presentation work after validating ownership and world
preconditions. Interactions require their own confirmation/recovery boundary;
aftermath retains the consequences and knowledge needed for lawful later
realization. None may replay completed history or overwrite unexplained changes.

Every owner, durable semantic type, capability key, authority epoch and
behavior-dispatch identity that affects those contracts is explicit. Its
authoritative producer supplies the typed value and persistence stores its own
stable non-reused wire tag. Runtime code never reconstructs authority or type
from another kind, an identifier prefix, coordinates, object class, collection
membership, adjacent state or a convenient default. Missing, unknown, stale or
mismatched identity is a visible fail-closed boundary before mutation or replay.
Decoding the value's own tag and validating an explicitly declared compatible
pair are not inference. Derived labels or indexes are allowed only when they are
read-only and cannot select behavior or acquire authority.

Durable physical evidence is self-describing. A known semantic cell change
carries both the exact subject identity and an explicit typed semantic target
supplied by the authoritative projection/observation producer; an unclassified
change carries an explicit non-authoritative unknown variant and cannot be
promoted to a structure, organ, route, worksite or actor by later lookup. The
same typed target is copied through observation events, snapshot/WAL recovery,
deferred aftermath, repair admission and terminal/late-input disposition.
Those consumers may validate it against the current canonical subject and plan
revision, but cannot choose its meaning from the subject text or the collection
where that subject happens to be found. Under the fresh-world-only policy,
persisted evidence missing this identity is incompatible input, not a migration
or guessing opportunity.

The normative sources have distinct responsibilities:

| Source | Owns |
| --- | --- |
| This contract | Player promises, interface responsibilities and product limits. |
| `architecture.yml` | Component ownership, dependency boundaries and invariant identifiers. |
| `frontier-v3-execution-semantics.md` | Execution, handoff, projection/action/aftermath and confirmation semantics. |
| Domain-relations, diagnostic-plane and runtime-verification contracts | Durable relationship lifecycle, causal explanations and read-only semantic progress verdicts. |
| Implementation plan and hardening pipeline | Adoption order and stage exits, not alternative semantics. |
| `CONTINUITY.md` and active order | Current assignment and evidence status; targets are never implementation receipts. |

Resolve contradictory normative statements explicitly. Briefs and instructions
link to these owners rather than restating a competing protocol. Historical
slice restrictions and run-specific fixes are evidence, not current design rules.

## Target and exclusions

Frontier v3 is a greenfield Java implementation. It is not a continuation of
the Python parity port or an adapter over `ReferenceGrayboxSimulation`.

- The new pure-Java module is `pale-mirror-frontier`; its stable package root is
  `io.farfrontier.palemirror.frontier.v3`.
- It depends only on the Java standard library. It does not import
  `pale-mirror-domain`, `frontier.reference`, Minecraft, NeoForge, persistence
  adapters, wall-clock APIs, or ambient random APIs.
- Python, `docs/frontier-reference-*`, source checkpoints and v2 calibration
  fixtures are historical evidence only. They do not gate v3 behavior or
  require parallel development.
- Frontier v3 supports fresh worlds only. It does not migrate or reinterpret a
  v2 save. This applies equally to Frontier v3's own schemas, WAL envelopes
  and immutable projections: a format change requires an explicit world reset,
  rather than an in-process compatibility reader or semantic migration.
- Existing v2 runtime remains frozen and isolated until the v3 cutover gate.
  There is no v3-to-v2 fallback and no shared canonical state.
- A launch with `pale_mirror.frontier_v3.enabled=true` exclusively owns
  `pale_mirror:frontier_graybox`: v2 ticking and source-graybox commands are
  disabled for that launch, including after a v3 quarantine. v2 remains
  independently runnable only on a non-v3 launch; it may never republish into
  a v3 physical world.
- General techniques learned from v2 may become new requirements or tests, but
  production v3 code may not import or delegate to v2 implementations.

The accepted post-graybox industrial direction is defined by
`frontier-v3-create-direction.md`. Create remains a future physical provider,
not a dependency or second simulation inside the current pure domain. Its
accepted transport scope is rail only; road freight and aeronautical transport
are excluded until a later explicit decision. Current v3 facilities, exact
cargo, routes, construction and physical leases must preserve the
provider-neutral seams required for future extraction, energy, metallurgy,
warehousing/rail logistics and construction/engineering mechanisms. Actual
Create implementation is not an exit condition for the current graybox goal.

## Authority and mutation

Frontier v3 has one canonical world state and one ordered mutation lane per
Minecraft world. NeoForge invokes that lane on the server thread; no worker,
renderer, entity AI, adapter, or persistence callback mutates canonical state.

Every mutation follows this flow:

```text
typed command or due action
  -> validation against one revision
  -> deterministic domain events
  -> durable transaction when required
  -> atomic state transition
  -> immutable projections and physical intents
```

The domain owns the meaning of settlements, people, companies, resources,
routes, operations, territory, infection and the hive. Minecraft is not a
second strategic simulation. However, a confirmed physical result is immutable
evidence: an actual death, explosion, stolen item, blocked route or changed
block must enter through a typed observation and cannot be denied or repaired
away because the former desired state disagrees.

Commands may be rejected; accepted events may not. A rejected command returns
a typed reason and changes nothing. Invariant failure quarantines the affected
frontier instance visibly and stops its advancement; it never regenerates or
falls back to v2.

## Stable interfaces

The pure module exposes immutable values and narrow ports, not mutable
aggregate internals:

| Contract | Responsibility |
| --- | --- |
| `FrontierEngine` | Submit commands, advance due work under a budget, publish a revision and checkpoint state. |
| `FrontierCommand` | Versioned intent with command ID, world ID, expected revision, actor/cause and payload. |
| `FrontierEvent` | Versioned accepted fact with event ID, transaction ID, simulation instant and cause chain. |
| `ScheduledAction` | Persisted future work with stable ID, due instant, priority and deterministic tie-break key. |
| `FrontierProjection` | Immutable revision-bound current-state view; not an executable history or authority to overwrite physical drift. |
| `PhysicalIntent` | Durable request for one identified physical effect or authority/custody transition with preconditions and confirmation semantics; not a queue of past COLD animation steps. |
| `PhysicalObservation` | Deduplicated evidence of the actual Minecraft result, including changed blocks, entities and items. |
| `FrontierStore` | Append/recover domain transactions, snapshots, schedules, physical leases and bounded receipts; it does not make Minecraft/player saves atomic with the domain WAL. |

These are responsibility contracts, not a mandate for new Java types or a wire
rename. Execution semantics defines the distinct deferred-aftermath responsibility;
its existing owner and representation remain reusable when they satisfy it.

`ScheduledAction` is the sole durable timing record. It remains in the
engine-owned schedule portion of `CheckpointImage`; a process aggregate owns
its meaning, cadence and legal replacement policy but does not copy `dueAt` or
queue contents into `FrontierWorldState` or a scene lease. A HOT/COLD hand-off
uses a typed engine-owned continuation binding: an immutable exact view of the
current schedule identity, kind, subject, due instant, ordering fields and
process/authority version. The engine validates that binding and all resulting
schedule effects in the same transaction as the process cursor or lease change.
Missing, duplicate, stale or mismatched continuation evidence fails closed.

A release that commits no semantic process step preserves the bound
`ScheduledAction` exactly; it may not reconstruct a replacement from release or
observation time. A HOT checkpoint that does commit a semantic step applies the
same process-owned cadence transition from the validated continuation that the
COLD due-action planner would apply. The binding is not a second schedule and
does not expose the complete queue to model policy.

`PhysicalIntent` lifecycle is canonical recovery state, not scene readiness.
`PREPARED` records an effect that has not begun; `RUNNING` records that its
non-replayable physical effect may already have begun and therefore activates
postcondition inspection and ambiguity handling after restart. A scene may not
promote an intent merely because its chunks are loaded or a player requests
presentation. In a traversal-only capability profile, a neutral HOT visit and
release must retain the same intent kind, status and observation binding as the
equivalent COLD history. Once an effect-capable slice is admitted, only its
registered physical-effect owner may enter `RUNNING` at the durable-before-
effect boundary.

The effect capability and the traversal driver are separate gates. While the
crop effect is unavailable, observed HOT arrival still advances the same
process-owned traversal cursor and continuation that COLD would advance; only
the irreversible crop/output transition stays disabled. A feature flag or
intent status may not turn a traversal-only HOT scene into a body that moves
without committing its due semantic checkpoint.

A disposable non-restart proof ends its semantic evidence at the authenticated
terminal assertion. Cleanup begins only after that boundary: the exact client
disconnects normally, the server processes ordinary bounded demand loss and a
safe checkpoint/release/fence, and only then does the supervisor request normal
Minecraft shutdown. Cleanup state remains separately attributable and cannot
rewrite the terminal projection. Restart/crash scenarios preserve the exact
state named by their recovery contract instead. Neither path may replace a
durable-save receipt with a timeout, forced unload, sleep or test-only canonical
mutation.

NeoForge implements storage and Minecraft ports. It may submit commands and
observations and consume projections/intents, but it never receives mutable
domain collections. Public API types contain stable IDs, enums, fixed-point
values and immutable records only.

## Identity, quantities and geometry

Every long-lived object has a typed stable ID scoped by frontier world ID. IDs
are never derived from list position or a current Minecraft entity ID. Events,
commands, schedules, effects, cargo batches, containers and materialization
claims also have stable IDs and bounded retention rules.

The initial production profile is:

- one finite 1024×1024-block frontier world;
- twelve autonomous settlements;
- twenty to forty exact residents per settlement at bootstrap;
- one resident equals one canonical person and one managed Villager when HOT;
- one distributed hive with two seed nests and one shared organ/economy graph;
- one canonical bioform equals one managed hive creature, represented by a
  Zombie in graybox;
- one ordinary Minecraft item equals one matching canonical item; there is no
  hidden stack or cohort multiplier;
- graybox roles and object kinds differ through colour and geometry, not
  population aggregation.

Buildings, settlement structures and hive organs are domain objects with an
ID, type, footprint, semantic parts, capacity, integrity, infection state and
operational state. Their blocks are indexed by object and semantic part so a
physical effect can damage the correct subject without reducing a building to
one arbitrary health number.

Territory, navigation and infection use separate spatial resolutions. The
initial infection surface is a sparse 4×4-block cell field. Each seed nest
begins with a real 3×3 cluster of those exact cells (saturated core, active
cardinal cells and infected corners), giving its initial territory a readable
12×12 physical footprint without a presentation-only population or area
multiplier. Each materialized cell is one complete sixteen-column surface patch whose measured physical
positions are retained as bounded provenance, while its intensity remains one
canonical value. Before its first block write the surface patch records those
exact columns as `PREPARED`; recovery may activate only a complete matching
patch, retry an entirely absent patch, or visibly conflict a mixed/foreign
patch—never complete or stack an interrupted write. Strategic territory uses larger cells; actors and physical
effects retain fixed-point block-space positions. Baseline terrain plus a sparse
physical-delta index records scars, obstructions, craters, player construction
and infection overlays without copying the entire Minecraft world into
canonical state.

### Terrain, traversal and facility ports

The flat graybox is a development provider, not the spatial model. Production
movement must remain valid on slopes, terraces, stairs, bridges, tunnels and
buildings whose entrances and working floors have different elevations.

- Spatial values are role-specific. A semantic surface/support anchor, a
  body's feet position, a facility entrance/threshold, an interaction or work
  station and a transport node are distinct typed values. A generic
  `BlockPosition` may not silently stand for several of them.
- Canonical movement retains one bounded immutable three-dimensional traversal
  topology. Every edge has stable identity, exact endpoints, traversal kind,
  grade and clearance, required mobility capabilities, provenance, revision
  and explicit `OPEN`, `BLOCKED`, `DAMAGED` or `UNKNOWN` availability.
- A facility exposes one or more semantic ports. A port owns orientation,
  exterior approach, threshold/throat volume, interior connector, bounded
  work/formation stations and its capability requirements. A structure centre,
  fixed compass direction or coordinate offset is never an implicit entrance.
- Pedestrians, ordinary ground bioforms, heavy bioforms, flying bioforms and
  rail vehicles consume different capability views of topology. Sharing an
  endpoint does not grant a vehicle permission to use a pedestrian edge.
- COLD advances only the exact retained topology edge and cursor. HOT delegates
  local path execution to a registered Minecraft movement provider for the same
  next node and advances the canonical cursor only after observed arrival. A
  local navigator may not teleport, choose a hidden entrance or create a second
  route truth.
- Loaded obstruction, destroyed threshold, crater, fluid, infection or player
  construction becomes typed edge/port evidence. The owner may wait,
  deterministically replan over known topology or schedule exact engineering
  work; desired-state materialization never clears or bypasses the condition.
- Settlement and facility placement compiles an immutable terrain adaptation
  plan: local datums, bounded cut/fill, foundations, stairs/ramps, retaining
  structures and connections to public circulation. Runtime movement does not
  repeatedly query a heightmap to invent geometry.
- Long movement uses a compact strategic graph and bounded local corridors;
  it does not retain the entire Minecraft world as nodes or run an unbounded
  global search per actor.

The current flat provider may set every traversable datum to the same height,
but it must implement these interfaces and pass non-flat and blocked-port
fixtures. This preserves one movement contract for later real-terrain and
Create-backed providers without making either provider canonical authority.

## Time and event execution

`SimInstant` is a monotonic signed 64-bit integer. One normal simulation unit is
one running Minecraft server tick; 24,000 units are a nominal Minecraft day.
There is no indivisible daily phase and no loop over every object each tick.

- The engine executes persisted actions whose due instant has arrived.
- Processes schedule their next meaningful transition. Periodic bounded pulses
  are allowed only for systems whose continuous state cannot be represented by
  a known next event, such as local infection diffusion or market clearing.
- Stable priority and ID order resolve equal due instants; collection iteration
  and thread completion order never do.
- The server continues COLD simulation while it is running with zero players.
- A stopped server advances no time.
- Completed player sleep submits an explicit elapsed-time command for the
  skipped interval. `/time` changes presentation time only and do not advance
  the simulation.
- Operator fast-forward invokes the same due-action engine and event rules; it
  is not a second fast simulation or a daily shortcut. A bounded verification
  request may name an absolute target `SimInstant`, but that target is admitted
  and evaluated only on the server thread against the current canonical
  checkpoint. Delivery latency never becomes extra requested progress: the
  engine reaches the exact target or rejects an already-crossed, unbounded or
  physically unsafe request visibly.
- Work budgets may defer execution, but never discard pending actions or merge
  exact facts. Deterministic due/priority/subject/ID order applies to currently
  READY actions, not a global FIFO over independent WAITING/CHECKING work.
  Owner-declared causal dependencies, exact-generation/current-state validation
  and sequential WAL remain mandatory. Readiness is a reconstructible index;
  recovery may defer reassessment but never changes confirmed history or grants
  readiness from a snapshot. Classification and execution have bounded separate
  allowances. Simulation lag and all four index populations are visible.
- If a known due action has become obsolete because a prior durable fact changed
  its domain precondition, its planner emits one persisted `Cancelled` effect.
  An unknown action kind or invalid planner state remains fail-closed; neither
  case may be silently discarded.

All canonical arithmetic uses integers or named fixed-point value types with
checked overflow and explicit rounding. Random decisions use a counter/keyed
generator derived from world seed, subsystem, subject ID, decision kind and
decision ordinal. Adding an unrelated random call cannot perturb another
subject's sequence.

Determinism means that the same v3 input command/event stream produces the same
canonical events and state. It does not mean numerical equality with Python or
v2.

## Autonomous humans and hive

Settlements own named residents, households, capabilities, work permissions, assignments,
organizations, exact disease state, quarantine policy, facilities, inventories,
production processes, needs, governance, security, companies, contracts,
credit, investment, prices, trade, migration, diplomacy and operations. A
company or institution owns real accounts and custody; resources do not exist
as an unowned global pool.

The accepted resident-life cut is specified by
[`frontier-v3-resident-life-resource-contract.md`](frontier-v3-resident-life-resource-contract.md):
settlement schedule policy, an exact resident need and one current activity
are separate from a retained work assignment. The old settlement-wide
provision cycle is superseded as nutrition authority. Personal self-care is a
local activity under settlement policy, not a new strategic decision authority.

The normative human capability and unit model is defined by
`frontier-v3-human-capabilities.md`. A resident's profile/condition, learned
skills, work authorization, current assignment, equipment and organization
are separate canonical concerns. Tactical functions such as scout, sapper,
rifle fighter or fixed-weapon crew are derived from those facts, never permanent
human classes. Mobilizing an exact worker therefore suspends or terminates
their conflicting civilian work explicitly and removes that labour from its
settlement capacity; it cannot produce civilian output and military action at
once. The existing six-value `ResidentRole` is provisional bootstrap affinity,
not the final assignment model. Accepted2026-10-09: residents have no profession
field or profession-based admission; displayed roles derive from current work
or group membership, independently of the resident's current activity.

Accepted labour/economic cut (2026-10-06): settlement-owned work permissions
declare enabled kinds, per-resident priorities and the minimum local roster to
retain when admitting a long group mission. Profession/skills are persistent
profile facts; they neither imply permission nor constitute current assignment.
The shared selector compares only executable family-supplied opportunities.
An unavailable higher-priority job does not make a resident wait instead of
performing another permitted action. Family providers own target/resource/station
readiness; allocation never interprets crop, bakery or shipment phases.
Family-owned demand assessments feed a common deterministic staffing policy.
Settlement DecisionAuthority alone retains resulting permissions and priorities.
Ordinary event/scheduled reconsideration replaces insufficient local rosters from
capable residents and releases surplus permissions. Retained work/group actors
keep their existing permission and execution until their owner releases them;
reassessment cannot steal their body, cancel work or invalidate live task epochs.
Configured targets, reserves and priorities belong to the hashed ruleset.
Mission admission checks the whole proposed roster atomically against the same
policy used by production, including remaining living local staff. A group
commitment is retained in the existing UnitGroup/UAE owners, not a new task queue
or shadow personnel register. Meals and safe interruptions keep their existing
activity/owner protocol. Initial staffing enables three farmers, two bakers and
logistics; it protects at least one local authorized farmer and baker from
simultaneous mission withdrawal. New permissions may overlap without changing
profession. This is not an implementation of military mobilization or arbitrary
expedition missions.

Accepted public economic model: settlement production and food distribution are
moneyless. Residents have no monetary balances, credit, wages or food purchases.
Work permission/priority is not an offer of payment; a depleted treasury must not
block public farming or baking. Public production carries an explicit nominal
rights mode and needs neither employment agreement nor financial reservation.
Personal resource title, custody, quantities and provenance remain exact and
independent of monetary accounts; a zero-money title registration is not a wallet.

Companies remain optional legal/resource/trading agents, not mandatory wrappers
around settlement jobs. Settlement and company monetary accounts, external goods
payments and optional inter-owner service invoices remain under EconomicLedger.
Company agreements authorize the exact worker and retain commercial invoice
terms, not resident wages. Company own-account processing creates no internal
payment; an accepted service invoice reserves and settles buyer-to-company money
once, including irreversible committed work after agreement termination.
Explicit work authority/home remain separate from resource title. UAE/family
jobs and groups remain assignment authority; no economic record can grant a
second execution. This supersedes the earlier direct-settlement payroll cut.

The first concrete tactical organization is an assault-owned exact settlement
defender unit: it retains one ordered member list and leader identity, derives
the sole `SETTLEMENT_DEFENCE` assignment from the active assault, and admits
living, nourished residents with no conflicting claim, plus a deliberately
released COLD production worker when the same fresh sighting requires defence.
That interruption atomically returns the exact input, releases its invoice
reservation and cancels its market order before the unit claims the person. It
is not a global second roster. Other committed work, materialized/running
effects, exact equipment and return/recovery remain separate mobilization work;
they block admission rather than being silently reassigned.

Migration is an exact-person Transit journey, never a population-counter
adjustment. A displaced resident retains their origin household and settlement
during a bounded immutable corridor of adjacent positions, carries an exact
cursor and owns one destination-bed reservation. The compiler uses the visible
route network but excludes semantic building/organ volume and every other
living actor's canonical hand-off cell; a graybox route is a thin visible
surface and Transit uses its adjacent clear lane. COLD advances only a small bounded distance when
no HOT or scene executor owns that body; a later HOT journey executor must
continue the same cursor, resident identity and
reservation rather than create a second migration truth. Home changes only at
the arrived cursor. Quarantine, loss of the reserved destination housing or a
known route loss make that same journey visibly blocked; they never spawn a
replacement person, teleport one through an obstacle, oversubscribe housing or
silently erase the journey.

The distributed hive owns biomass, energy, nutrients, organs, brood, bioforms,
adaptations, infection, territorial knowledge, logistics and operations. The
two seed nests are topology roots of one polity, not independent scripted
encounters. They are not, however, a magic global inventory: an exact nutrient
crosses stores only through one retained organ-network transfer with an exact
source, target, cargo identity, bounded continuation and terminal receipt.
Growth and brood consume a local store input or that completed transfer, never
an item silently located at another nest.

The normative physiology, control and visual model is defined by
`frontier-v3-hive-physiology.md`. Infection surface, destructible hiveroot and
attached organs are three distinct layers. Hiveroot is one physical graph with
independently degradable vascular and synaptic capacities. The whole
distributed intelligence is the `HIVEMIND`; its local integration organ is a
`GANGLION`, not a heart. Connected stationary `RELAY` organs coordinate the
territory, while every coordinated expedition beyond their coverage requires
an exact mobile `OVERSEER`. Exact mature bioforms remain in owned cocoon slots
unless current work or a perceived threat mobilizes them; chunk loading never
causes awakening or ambient wandering.

Both sides use the same three-level decision boundary:

1. deterministic utility selection chooses a strategic objective from facts
   available to that side;
2. an HTN-like process expands the objective into durable tasks with
   preconditions, resources, dependencies and failure branches;
3. HOT actors receive bounded local goals for Minecraft movement, work and
   combat.

Decision ownership is first-class without requiring one monolithic AI class.
Each settlement and the one whole `HIVEMIND` have exactly one canonical
`DecisionAuthority` scope over their perceived knowledge, doctrine, current
commitments/objectives, reconsideration epoch and bounded decision trace. The
authority is not a second copy of objectives, tasks, rosters or resources: it
owns their decision provenance and references the existing canonical owners.
Its world-bound descriptor retains a stable policy ID/version. One common
decision protocol dispatches to distinct registered settlement and hive
policies; a generic policy may not erase their asymmetric knowledge,
physiology, governance or failure rules.

Every coordinated operation retains one canonical `TacticalPlan` within its
operation/front ownership. It names the tactical phase, bounded objectives,
roles, formation constraints, permitted local behaviours, rendezvous and
fallback/retreat conditions without becoming a second roster or custody
ledger. Closed tactical and individual-behaviour policy registries turn that
plan and typed observations into bounded actor directives through stable
descriptors. Scenes, entity AI and
movement providers execute those directives and report observations; they may
not select a new strategic purpose, formation, reinforcement, retreat or
semantic destination. Every objective/task/order is traceable to exactly one
decision authority and decision epoch, and every local directive to exactly
one tactical plan/front and current actor lease. Stale epochs fail closed.

AI cannot inspect hidden enemy state or Minecraft objects outside observations.
Decisions are triggered by events and scheduled reconsideration, not one global
daily planner. The initial balance grants settlements a one-to-two-day grace
period before serious hive attacks and targets a long struggle rather than a
scripted guaranteed outcome; exact balance constants remain profile data.

## HOT and COLD execution

HOT/COLD shares canonical truth and rules, not identical physical fidelity.
Exact accounting and progress coexist with bounded COLD approximations and
calibrated combat outcomes as defined in `frontier-v3-execution-semantics.md`.
Every exact actor, cargo batch, operation and building remains canonical in both
states.

Scenes are not authored timelines or pre-placed encounters. A production scene
exists only when its owning canonical process emits a current typed `SceneCause`
from current perceived facts, exact actors and retained spatial state. A
disposable development fixture may construct such a state solely to make one
causal/recovery proof fast and deterministic; it is unavailable to a normal
world start and is never an alternative AI/planning path. Fixture builders,
their profile catalog and their selecting bootstrap provider exist only on a
dedicated moddev/test classpath and are absent from the production JAR;
production startup cannot select one through JVM properties.

A scene is a temporary physical execution session for an already-existing
canonical process. It does not own that process's purpose, schedule, phase,
participants, resources, topology, progress, outcome or next transition. A
player loading a chunk may change only the eligible execution mode; it may not
create, start, restart, accelerate or otherwise become the cause of the domain
work. The process must therefore be able to exist, begin and retain meaningful
partial progress without any player or Minecraft entity present.

Every duration-bearing process has one authoritative process aggregate and
paired execution drivers over the same state model. Its COLD driver advances
bounded semantic work while no physical lease is held. Its process-specific HOT
driver executes the same next semantic step through Minecraft and advances it
only from typed observations. Acquiring a HOT lease, checkpointing observed
progress and releasing back to COLD are atomic compare-and-set transitions over
the process version and exact identities. There is never an independent scene
cursor, outcome or recovery history that can diverge from the process.

This is a universal ownership and hand-off protocol, not a universal behavior
algorithm. Farms, production, combat, transport and treatment retain distinct
registered drivers. Genuinely atomic local effects use a durable
`PhysicalIntent` without inventing a duration scene; distributed processes such
as infection or collapse retain a spatial frontier rather than a fictitious
worker; strategic decisions remain canonical and become visible through their
downstream processes. Ambient physical presence may use a custody lease without
pretending to be an operation.

All scene kinds share one generic lifecycle (`candidate → admission → PREPARED
→ HOT → DRAINING → CLOSED/UNKNOWN/CONFLICT`) and one persisted `SceneLease`.
A closed NeoForge `SceneBehavior` registry dispatches each known typed cause to
its own candidate, physical admission, local goals/effects, drain, recovery and
diagnostic rules. Generic infrastructure owns deterministic ordering, lease identity, actor
exclusivity, persistence and failure policy. Ordering is not a global scene
lock: every registered behavior gets one bounded turn, while canonical actor
admission alone resolves ownership conflicts. A behavior may submit only its
own typed canonical commands/observations; it may not coerce another cause into
logistics, invent cargo, substitute an actor or bypass loaded-world admission.
Adding a scene kind therefore adds one registered behavior plus its canonical
cause and negative/recovery evidence, rather than scattering type branches
through the lifecycle.

- COLD execution advances exact actors and processes through domain events
  without Minecraft entities or force-loaded chunks.
- Naturally loaded non-spectator player demand selects detailed presentation
  for existing eligible work. Physical interaction eligibility is a separate
  input: an active container or mechanism may retain physical custody without
  a viewer. Absence of demand permits COLD only after the affected physical
  authority is safely released; it never pauses unrelated canonical work.
  One persisted scene lease names its revision, members, custody and hand-off
  instant before any body or container appears. The broad hand-off point is
  demand/readability metadata only: the lease separately snapshots one exact
  canonical `BodyPosition` (the mob's feet-air cell) for every member.
  Current transport missions and formations retain `SurfaceAnchor` rendezvous
  and journey stations; resource owners retain exact cargo custody. The retired
  cart-specific wrappers do not establish a second placement authority.
  A support surface is not a body position: the single explicit support-to-body
  conversion happens at admission, and materialization verifies the same
  two-cell-clear column rather than reinterpreting or offsetting either datum.
  Materialization may not arrange a formation around that broad point or offset
  a carrier for convenience.
- While HOT, the domain chooses intent and constraints; Minecraft movement,
  collision, combat, inventory and explosion results supply the physical facts.
  COLD rules do not execute the same action concurrently.
- Natural physical availability gates immediate Minecraft execution; demand
  selects presentation, never the existence or liveness of its owning process.
  Canonical consequences require the family's declared evidence policy. A HOT
  world-effect executor first checks naturally available physical evidence at
  the exact origin and uses a durable-before-effect receipt. If the region is
  unavailable, the canonical consequence advances from known facts and emits a
  bounded chunk-indexed deferred aftermath record. Natural later loading shows
  the current result without replaying the old action; unclassified drift is
  observed before any write and blocks only its smallest owner.
- Current goods movement is owned by the exact TransportMission and UnitGroup roster. Each member uses UAE and shared goal navigation; admission preserves actual actor locations. Cargo custody and recipient acceptance remain separate from movement. No legacy hive-supply route, assembly cursor or cart is retained as a second authority.
- HOT-to-COLD waits through bounded no-demand hysteresis, verifies release is
  safe despite any observer-independent physical activity, then captures exact
  surviving bodies, positions, health, inventories, damage and unfinished
  intents. Durable lease epochs fence every physical binding. A current exact
  binding may be reclaimed; a completely checkpointed lease may be revoked and
  resumed COLD under a newer epoch. An older body or carrier loaded later is a
  stale projection and is removed/reconciled without emitting a second death,
  item or effect. Ambiguous non-replayable effects remain locally unresolved
  until their postcondition can be inspected, but never freeze unrelated work.
  A late Minecraft entity-leave callback is evidence only and cannot itself
  close authority.
- COLD-to-HOT first advances the scene to the lease instant, then reconstructs
  its current state. Dead actors and completed effects are never replayed to
  make a cinematic history.
- A body UUID is deterministically derived from its canonical world and actor,
  never from a scene or ambient lease. Lease revision/tags grant execution
  authority, so an ambient-to-scene hand-off adopts the same body rather than
  cloning or recreating it. Missing, duplicated or obstructed bodies fail
  visibly and do not imply death.
- The existing ambient restart path (to be generalized by F0.5) recovers an
  ambient body whose HOT lease was made `UNKNOWN_AFTER_RESTART`
  only from a naturally loaded exact hand-off column. An owned saved UUID
  returns that same lease to HOT. If that loaded column proves the UUID absent,
  the runtime records a typed restart-absence observation, closes only the
  failed physical lease and retains the living canonical actor unchanged; a
  later ordinary demand prepares its same UUID again. An unloaded column or a
  foreign/mismatched UUID remains explicit UNKNOWN/CONFLICT and is never
  replaced. A normal player-caused death is still its own durable death
  observation, never an absence inference.
  F0.5 must additionally allow safely checkpointed fenced COLD resumption under
  the confirmation rules above; this historical inspection path is not a
  permanent requirement that a player revisit every old projection.
- If a naturally loaded player-demand point disproves recovery of a logistics
  scene's complete exact body set or cargo carrier, the runtime persists the
  exact missing identities as recovery evidence and blocks that delivery. It
  does not recreate actors, infer deaths, duplicate the cargo, or reschedule
  the same unknown scene forever; unrelated settlement work continues.
- A strategic operation owns one or more bounded disjoint spatial fronts. Each
  front may hold one scene-level lease so its local participants, cargo and
  effects cross the boundary atomically; the complete operation is never one
  unbounded physical transaction. Exact reserves and transit actors remain
  canonical people/bioforms at their real positions, not cohorts.
  Disjoint custody is not immunity: cross-front effects, pursuit and transfers
  use one bounded canonical ordering/deduplication protocol with exact causes,
  source/target identities and epochs as specified in
  `frontier-v3-execution-semantics.md`.

If a player leaves a battle and later returns, they see current survivors,
positions, damage, infection and structures produced by COLD continuation. They
do not see frozen mobs, a reset scene, or a reenactment of already committed
events.

## Materialization and physical causality

Materialization completeness is governed by
`docs/frontier-v3-materialization-completeness.md`. Canonical correctness and a
loaded-world postcondition are necessary foundations, but they are not evidence
that a duration-bearing process exists in play. Every process is classified as
baseline state, atomic local interaction, actor/machine work, coordinated
movement, distributed environment, lifecycle/care or decision/information.
When naturally loaded, every applicable non-baseline process must retain and
expose the same participants/actuator, semantic stations, progress and
interruption path used by COLD execution.

A duration-bearing job may not be completed by an endpoint executor that omits
its named worker, team, machine, carrier or physical frontier. Generic ambient
wandering, final block/container state, board text and diagnostics do not count
as the job. One-turn execution is reserved for genuinely atomic local
interactions whose exact participants, item and target are simultaneously
present at one semantic station, or for intrinsically instantaneous effects
such as a single explosion. HOT completion requires observable start, progress
and terminal result plus ordinary player interference and restart recovery.

NeoForge keeps four independent responsibilities:

1. the desired-state materializer projects current actors, objects, containers,
   routes, infection and readable graybox cues into naturally loaded chunks;
2. the physical scene executor drives bounded local actor goals and transport;
3. the causal effect executor performs persisted non-replayable physical
   actions such as projectiles, explosions, construction or decontamination;
4. the observation bridge converts actual entity, block and inventory results
   into typed evidence for domain reconciliation.

The desired-state materializer may update only an exact still-owned claim whose
observed baseline matches its precondition. Unknown or player-changed blocks are
recorded as conflicts/deltas and are never silently overwritten to restore a
template.

Persistent physical presence and current execution custody are independent.
An owned chest, body or structure may remain serialized after a lease closes,
but its last emitted revision is only a replica fingerprint. Canonical work may
not branch on whether that replica was ever materialized. A new HOT lease first
matches the current physical fingerprint and authority epoch; changed evidence
is reconciled before any projection update.

A naturally demanded engineering scene may additionally materialize a small
project-owned temporary worksite floor under each exact worker. These floors
are distinct from completed route surfaces: they provide real support for the
same retained bodies, have their own provenance and are visible in a separate
graybox colour. A player/world loss of one is durable `WORKSITE_STAGING`
evidence that conflicts that one construction project and prevents any silent
restoration or route credit. When the work front advances, the materializer may
remove only its own still-intact temporary floor after a naturally loaded exact
postcondition; a changed block is left as conflict evidence.

Physical effects have no protected settlement, player, parcel or operation
boundary. A bomber's projectile follows ordinary Minecraft flight, collision
and explosion geometry; it may hit its target, an unrelated building, a player
base, terrain, infrastructure or another actor. The executor persists cause and
lease before invocation, then records every actual affected block/entity/item.
Known subjects receive semantic damage; all other changes enter the bounded
physical-delta/scar index and can affect later pathing, infection and building.

This distinction is invariant: materialization cannot overwrite unknown
reality, while a legitimate causal effect is allowed to change any physically
reachable reality and must account for it afterwards.

A COLD legitimate effect uses a durable bounded aftermath footprint justified
by valid known facts and the family's declared approximation. Event time,
observation time, provenance and preconditions remain distinct. Natural loading
inspects current evidence before idempotent realization: unknown shielding or
construction is not permission for blanket destruction or an exact earlier
casualty. No ownership class is protected from a justified effect. Contradictions
are reconciled locally, without rewriting confirmed unrelated consequences.
The old projectile, explosion or fight is never replayed for presentation.

Infection materializes as an obviously foreign dynamic surface and visible
contamination of structures and organs. Growth, retreat, removal and spread
remain canonical processes; the adapter does not paint infection merely for
appearance. Graybox may substitute semantic colours and cubes, but it must make
extent, direction, severity and affected objects readable from player height.
An affected object board derives its warning only from current infection cells
intersecting that object's semantic geometry; this is a readable projection, not
a second mutable infection state.

## Physical economy and custody

### Production equipment, fuel and specialization — accepted 2026-10-12

The active scoped order is
[production stations, coal and specialization](frontier-v3-production-fuel-specialization.md).
Recipe/material definitions, installed equipment, processing operations, worker
labour and resource accounting have separate owners. A real player-usable
station retains ingredient/output custody and its processing/combustion clock;
fuel remains stock until ignition and then supplies a finite burning interval,
including idle time. The accepted 2026-10-26 extension replaces indefinite
prepaid heat credit; temperature/cooling remain separate capabilities. Recipe identity and
balance are explicit and pinned across recovery. Installed instances do not
inherit old effects/progress by coordinate. Equipment may later be crafted,
hauled and installed through the same registration path as genesis; NPC
construction and arbitrary external-machine compatibility are not promised.

Finite coal pockets and stone share existing extraction/front/hauling owners.
Byproduct storage is required for clearing rock to access coal. Mining settlements
have smaller fields; production differences, actual reserves/consumption and
processing feasibility create grain/bread/fuel demand. Protect local essential
fuel from export through shared stock policy, not a coal-specific private ledger.
These are accepted requirements, not a declaration that code or native evidence
already conforms.

### Distributed extraction — accepted 2026-10-16

The [distributed extraction order](frontier-v3-distributed-extraction-r174.md)
separates finite three-dimensional geological deposits, explicit settlement
knowledge and operating worksites. Geological declarations are initial material
distribution, not a second current-stock ledger: mined or externally changed
blocks cannot be regenerated from them. Known deposits may have several worksites;
the settlement compares work opportunities against shared unmet demand and its
finite workforce. Independent accepted jobs may operate concurrently without
sharing an exclusive tool, source cell or work station. Waiting for a route is
not depletion and must not conceal another executable opportunity.

Switching worksites retains the worker, execution and tool at a safe boundary;
held output goes through ordinary custody/delivery before reassignment. Navigation,
block extraction, storage and logistics retain their existing sole authorities.
A worksite does not require its genesis chest: equipment storage is bootstrap
content, and tasks select suitable current storage under shared policy.
Graybox content is multiple finite coal deposits with distinct extent/access and
incidental stone. Other mineral definitions must reuse these mechanisms, but metal
production, exploration gameplay and tunnel/support construction are not activated.
These are obligations; the order records actual verification and release status.

The accepted [autonomous trade/logistics contract](frontier-v3-trade-logistics-contract.md)
adds independent settlement/company goods orders, commercial obligations,
reserved funds and recipient-neutral physical shipments. First content is bread
and stone. Trading, carriage, resource title and financial settlement have
separate owners; all reuse the existing resource, financial and actor systems.
The production-service work orders described below are not goods-sale contracts.
The current implementation has inter-settlement goods trade and shared physical shipments; this is not a claim that every planned commodity, company or trade feature is materialized.

Canonical storage retains exact integer quantities and custody even while COLD.
Fungible resources live in bounded lots and custody accounts; exact allocations
bind quantities to contracts, cargo, equipment and process reservations.
Physical slots are temporary bindings while HOT, not permanent identity for an
otherwise interchangeable Vanilla stack.

Resource-processing recipes execute at an explicitly declared production
station, not in a worker's hand, a remote container or an abstract work point.
The station has bounded canonical input/output custody and a real HOT physical
holding/processing surface; a worker moves inputs to it, loads them, operates
it, unloads its output and delivers that output to its declared destination.
The resource's economic owner does not change merely because the worker or
station temporarily holds it. Recipe consumption/output is one station-local
accounted transition with explicit provenance and observed physical effect
when HOT. COLD uses the same station custody and process progress; a loaded
station's current physical custodian excludes a concurrent abstract writer.
Future furnace, mill, bakery and other recipes reuse this station/actor
handoff contract, with explicit intermediate transfers between stations.
For ordinary bulk stock, the container's authoritative image is the exact
quantity per item kind plus any separately identified exact items. Moving,
splitting or merging the same fungible stock between slots changes only its
temporary HOT bindings, never its lot, owner, reservation or replica identity.
Declared production stations retain fixed input/output ports: moving an input
to the output port is not the same machine state. Actor orders name a bulk
container account or a declared station port; the physical adapter resolves
the current source slots only at the fenced effect boundary. See
[`frontier-v3-material-containers.md`](frontier-v3-material-containers.md) for
the implementation boundary and unresolved player-interaction cases.

An inventory reconciliation conflict is durable evidence anchored to one known
physical container slot. It may also name the exact item that was observed, but
that item reference is historical evidence rather than a second live-custody
claim: later legitimate consumption, destruction or transfer must not erase the
conflict, resurrect the item, or make snapshot/WAL recovery invalid. New
observations still require a current known exact item or the container itself as
their subject; an unknown item is never adopted merely because a prior conflict
exists.

An economic need is not permission to fabricate work or money. The bounded
market aggregate retains one exact buyer demand (resource kind, exact count,
maximum total price, durable reason and expiry), zero or more deterministic
seller quotes, and at most one accepted work order. A quote names its active
legal company, its exact offer and expiry; a work order binds the winning quote
to the producing task and immutable accepted total. This commercial service
path is optional: direct settlement production is explainable by its settlement
need, declared public authority, authorized worker and exact resource custody, and does not
fabricate a company quote or market work order. Ordinary goods trade remains
independent of the producer's operational worker authorization.

Accepting a work order creates one named financial reservation before any
physical or COLD transformation begins. Confirmation consumes exact input,
delivers exact output to the named buyer and settles that reservation; failure
before irreversible work explicitly releases it. An effect that may already
have happened stays inspectable and unresolved until its physical postcondition
is known; it is never silently cancelled just to free funds. Market clearing is
a bounded deterministic due action ordered by demand urgency, expiry and stable
ID. It may leave a demand unfilled, expire stale quotes or reject an
unaffordable offer, but may not mint credit, choose an unknown seller, overwrite
player custody or create a second order for the same demand. Terminal records
compact only after no job, reservation, cargo or physical intent refers to them.

- One iron ingot is one canonical iron ingot; one stack is sixty-four units.
- HOT warehouses and depots currently use ordinary Minecraft containers as
  interaction surfaces for the same stock, not a second stock counter. Bulk
  resource slots are temporary; exact items and station ports remain named.
- Player deposits, withdrawals, split/merge, partial transfer, theft,
  destruction and delivery become exact zero-sum versioned observations.
- Transport uses identified batches in real carriers while HOT and exact
  canonical custody while COLD. It never creates an entity per resource unit.
- Production blocks, spills or schedules new capacity when no valid storage is
  available; it cannot deposit into a hidden aggregate.
- Foreign items are never deleted or adopted silently. Mixed or invalid custody
  becomes a visible reconciliation conflict.

The economy is calibrated so meaningful player supply can require tens or
hundreds of real stacks without changing the one-item-to-one-unit invariant.

## Persistence and recovery

NeoForge stores each v3 world in a versioned v3 namespace using periodic
snapshots plus an append-only write-ahead log. Snapshot and WAL records include
schema, world ID, revision, transaction bounds, checksum and deterministic
codec version.

Transactions have two durability classes:

- `BATCHABLE` contains purely canonical progression and may flush at a bounded
  interval before acknowledgement to external systems;
- `DURABLE_BEFORE_EFFECT` covers player custody changes, physical leases and
  non-replayable Minecraft effects and must be flushed before the effect is
  acknowledged or invoked.

This flush acknowledges a prepared intent, not completion of its physical
effect. Recoverable confirmation must account for every participating owner,
including chunk/container and player saves. WAL and arbitrary Minecraft state
are not one atomic transaction. Each family declares its postcondition and
partial-save reconciliation protocol under `frontier-v3-execution-semantics.md`;
ambiguous external custody cannot be replayed or rolled back by fiat.

Recovery loads the newest valid snapshot, replays complete WAL transactions in
order and rejects gaps, checksum errors, duplicate conflicting IDs or invalid
references. A prepared/running physical intent is inspected against the real
world when required and is never blindly replayed. Authority epochs permit a
safely checkpointed physical lease to resume COLD without waiting for an
unrelated future player visit; a later old binding is fenced as stale. Only an
ambiguous non-replayable effect remains isolated pending physical inspection.

Checkpointing atomically writes a new snapshot, verifies it, then compacts only
WAL segments fully covered by that snapshot. Detailed terminal events,
observations, schedules, deltas and receipts have explicit count/age bounds;
compaction retains deterministic causal summaries. Shutdown drains accepted
server-thread commands, flushes durable state and reports failure visibly.

V2 files, SavedData and schemas are neither read nor overwritten.

## Maintainability, performance and observability

New process families compose the existing appropriate execution archetype and
registered providers. Shared code must not gain crop-, site-, actor- or scene-
specific lifecycle branches. An abstraction needs one named responsibility and
a concrete duplication or invariant it removes; no second mutable registry,
generic workflow engine, database or distributed runtime is required by this
amendment. Technical design remains the senior tech lead's responsibility.

For every waiting or failed object, bounded inspection must expose its canonical
owner, exact process and stage, custody/epoch, reason, next eligible transition,
relevant relationships and confirmation state. Canonical reasons survive restart;
derived trace loss is explicit and never changes execution.

Every eligible duration-bearing process additionally publishes one bounded
owner-declared semantic progress obligation: exact subject/generation and
participants, baseline revision and simulation instant, permitted next
checkpoints or terminal/successor facts, canonical cadence and complete typed
non-progress dispositions. The read-only runtime verifier in
`frontier-v3-runtime-verification.md` consumes the existing diagnostic envelope
and automatically distinguishes satisfied, violated, still-pending and
inconclusive finite observations. It may reject a test or promotion and capture
evidence, but never advances, repairs or reclassifies canonical state. Domain
liveness uses `SimInstant`; wall-clock time diagnoses only server/client/harness
health. Missing or truncated evidence cannot produce a green result.

The event engine does no world-wide per-tick scan. Spatial queries use bounded
indexes; due actions use an ordered queue; projections are incremental by
revision and chunk. No simulation, audit or materialization path force-loads a
chunk.

Ordinary update cost follows due work and the affected dependency set, not all
historical cycles, actors or plan cells. Initial indexing and recovery may scan
their declared bounded input once; they are not hidden recurring tick work.
Queue admission, per-turn work, retries and retained bytes have explicit limits,
fair service and observable overload dispositions. Critical consequences are
never dropped to meet a budget. Superseded projections can be coalesced only
under the execution contract; unresolved effects and causal evidence cannot.
Safe compaction prevents completed cycles from accumulating future replay work.
Adding threads is not a substitute for bounded ownership and incremental work.

Before feature expansion, Wave 1 pins a reproducible benchmark on the project
test machine. The default cutover budget is sustained 20 TPS for sixty minutes,
mean server tick below 35 ms, p99 below 50 ms, Frontier v3 p95 work below 5 ms
per server tick, no watchdog event and no monotonic heap, WAL, receipt or delta
growth after compaction. A later profile may tighten these values but may not
silently relax them. This is the release/cutover profile, not a fresh campaign
for every correction or documentation amendment. Structural boundedness and
measured latency are distinct claims; `performance-operations.md` owns the
applicable measurement procedure.

Metrics expose due/backlogged actions, simulation lag, command rejection,
events by subsystem, projection work, active HOT leases, reconciliation
conflicts, WAL/snapshot size, recovery result and per-stage timing. Metrics and
operator commands are read-only unless they submit an ordinary validated v3
command. Exact high-cardinality subject identity belongs in bounded diagnostic
events and incident capsules rather than metric labels. Structured logs, OTel
and JFR are optional off-thread projections; exporter failure cannot block the
mutation lane or change canonical hashes, recovery or acceptance truth.

## Graybox and product acceptance

Graybox uses normal Villagers and Zombies, coloured cubes/rectangles, visible
route corridors, storage containers, object-local boards and strongly distinct
hive silhouettes. Infection surface, raised hiveroot trunks, vascular flow,
synaptic pulses, severance and organ silhouettes remain visually distinct.
Bioform markers expose chassis, important mutation and current assignment and
prevent only vanilla daylight ignition; actual fire and explosion effects
remain physical events to observe and reconcile. One board belongs to one
object. Geometry and motion must
communicate function before text; labels explain state, cause, risk and possible
action without exposing opaque IDs to ordinary players.

Boards are a pure projection, not a second state store: their deterministic
identity, position, scope and content come from the current canonical object.
Landmarks orient an approach; object-local facts are compact, use a local view
range and are occluded by physical geometry, so a settlement does not become a
wall of text or a remote HUD. The loaded-chunk executor owns a bounded
provenance record. A moved, replaced or missing claimed board is a visible
presentation conflict; it is never silently recreated over an unknown world
entity.

Evidence is graded separately:

1. contract/types and architecture exist;
2. deterministic domain, persistence and GameTests pass;
3. the process remains visible and continuous in a real Minecraft world;
4. an unbriefed player discovers it, changes it and correctly explains cause
   and delayed consequence.

Frontier v3 is not complete at level 1 or 2. Production cutover requires full
scope tests, long-run balance/performance, crash/restart recovery, real-display
manual HOT/COLD and physical-causality audits, and user acceptance of the
graybox's seamlessness/readability. Release readiness additionally retains the
clean-room comprehension and cooperative-player gates defined for Living
Frontier.

## Shared block-resource work boundary

Resource-producing block work uses the reusable prepared-effect contract in
[block extraction](frontier-v3-block-extraction.md). Work policy selects the
source/profile; the Minecraft adapter owns loot evaluation and bounded block
mutation; the existing durable work witness fences the effect; existing
resource accounting alone records accepted output. No farm/settlement branches
belong in the common adapter or resource ledger. Sowing, biology, navigation
and inventory transfer remain their separate owners. Native HOT output must
agree with the explicitly declared deterministic COLD rule. The first farming
profile preserves one grain and separate seed-free replant, not complete Vanilla
wheat/seed economy; arbitrary mod loot and future quarry tooling are not implied.

## Legacy removal gate

V2 runtime may be removed only when all of the following are true:

- a fresh v3 world bootstraps the complete twelve-settlement/two-seed profile;
- the full human and hive domain matrix is implemented without a legacy import;
- exact HOT/COLD battle, logistics, infection, destruction and player feedback
  survive unload/reload and restart;
- deterministic, negative, recovery, performance and manual product gates pass;
- deployment selects v3 as the sole Frontier runtime and no production command,
  config or save path can activate v2.

The removal deletes `frontier.reference`, `SourceGraybox*`, v2-only commands,
fixtures and runtime wiring. Historical documents may move to `docs/archive/`;
Git history remains the recovery mechanism. Unrelated Pale Mirror systems are
not deleted merely because they predate Frontier v3.
