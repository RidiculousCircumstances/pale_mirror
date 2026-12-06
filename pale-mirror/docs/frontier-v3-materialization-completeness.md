# Frontier v3 materialization completeness contract

Status: normative completion gate and active gap register.

R192 dynamic-farming amendment (implementation, not acceptance):
`frontier-v3-dynamic-farming.md` owns the current feature cut. Verify visible
separate tilling, sowing and harvest on both initial and newly admitted land,
without irrigation. A reduced sowing plan must leave existing plants intact;
COLD-to-HOT projection displays current plants/bare ground rather than replaying
historical work. Multiple fields share real workers and conserved harvest custody.
Current acceptance evidence and unresolved boundaries belong in CONTINUITY.

This document closes a recurring ambiguity in Frontier v3: a canonical process
can be deterministic, conserve exact actors/items and have a correct physical
postcondition while still not exist as a believable Minecraft process. A wheat
stack appearing in a depot after all field blocks change is a correct endpoint;
it is not evidence that a farmer harvested the field.

The player promise remains stronger: when a process intersects naturally loaded
space, the player sees the same process continue through Minecraft bodies,
objects, movement and effects, can interfere through ordinary play, and sees the
result reconciled back into the same canonical state. COLD execution may omit
rendering and use bounded calibrated physical approximations; it must retain
the same process identities, conserved resources, causal order and declared
exact/statistical outcomes. The execution-semantics contract defines this
boundary; it does not promise bit-identical HOT/COLD physics.

## Evidence levels

PM-UAE001 amendment (accepted target, adoption in progress): a materialized
process references the exact current executions of its participants. Scenes
coordinate effects and presentation, not alternate NPC body ownership. Work,
food and clearance must preserve the same actor/UUID and supported position;
HOT/COLD switches provider without replaying historical activity or replacing
the observed body. Migration closure needs real interruption, successor and
restart evidence; a new controller API or final stock is not M2/M3 acceptance.

Every implementation and report must use the strongest level actually proved.
Evidence never promotes itself to the next level.

| Level | Name | What it proves |
|---|---|---|
| M0 | Canonical | The process, ownership, quantities, schedule and outcome are correct without Minecraft. |
| M1 | Physical endpoint | A loaded-world executor performs and reconciles an exact block, entity or inventory postcondition. |
| M2 | Continuous HOT process | Exact participants or physical actuators execute observable start, progress and completion/failure while the area is naturally loaded; player interference changes that same process. |
| M3 | Player-comprehensible | A player-height native scenario and product review show that an unbriefed player can identify what is happening, who/what is doing it, its progress, interruption and result. |

Diagnostics, boards, captions and screenshots are supporting evidence. They do
not turn an M0/M1 mechanic into M2. Generic wandering near a workplace is not
evidence that the named worker performed the named job.

## Materialization classes

Every new or existing canonical process must be assigned exactly one primary
class before it can be called complete. A process may compose several classes,
but each applicable requirement remains binding.

### A. Baseline and persistent state

Examples: a fresh-world building, a road surface, an already-grown organ or an
idle storage chest.

The desired-state materializer may project this state without acting out its
history. It still requires stable object/part IDs, semantic provenance, exact
baseline preconditions, visible conflict on drift and no overwrite of player or
unknown changes. This includes the current result of legitimately completed
COLD work; it does not replay old harvests, build steps or explosions on entry.
It never authorizes compressing ongoing HOT work into an endpoint or discarding
an unresolved irreversible effect. Projection, physical interaction and deferred
aftermath follow their separate execution-semantics contracts.

Readiness of presentation, eligibility for physical interaction and exclusive
mutation authority are separate facts. Projecting a completed COLD result is M1
evidence for that result, not M2 evidence for how loaded work is performed.

### B. Atomic local interaction

Examples: one hand-to-chest transfer, opening one cocoon, issuing one tool at a
service port or firing one already-prepared projectile.

An interaction may complete in one physical turn only when every required actor,
item and target is simultaneously present at the same semantic station, the
interaction is ordinarily visible/interceptable, and its exact postcondition is
observed. It may not teleport a person or item, mutate a remote endpoint, or
compress a duration-bearing job into the interaction.

### C. Actor- or machine-owned work

Examples: field preparation and harvest, workshop production, building repair,
decontamination, loading, medical work and construction.

The canonical job must retain its exact worker/team or exact autonomous machine,
input custody, output destination, facility ports/work stations and bounded
progress. HOT owns the same participants through a lease and shows at least a
start, an in-progress state and completion/failure through actual movement,
interaction and effects. Killing a worker, stealing an input, breaking the
station or blocking its route changes or blocks that same job. An executor that
directly changes all result blocks/items without the retained actuator is only
M1.

### D. Movement and coordinated operation

Examples: patrol, caravan, migration, raid approach, escort, retreat and a hive
expedition controlled by an Overseer.

The operation owns one exact roster, formation/topology, cursor, target and
command authority. COLD advances that cursor; HOT moves the same bodies through
ordinary Minecraft navigation/collision and commits only observed arrival.
Ambient role movement or a generic body near the destination cannot substitute
for the operation. Departure, march, arrival, contact, retreat and losses must
form one retained continuity chain.

### E. Distributed environmental process

Examples: crop growth, infection spread/retreat, hiveroot nutrient flow, fire,
collapse and territorial recovery.

An actor is not mandatory, but the process itself is physical. It requires
bounded spatial work units, direction and retained partial progress. A loaded
player must be able to observe more than only before/after states, and ordinary
block loss, obstruction or counter-action at the active frontier must change the
same canonical process. Updating an entire field, infection cell, structure or
network in one adapter loop is M1 unless the canonical action is genuinely one
instantaneous effect such as a single explosion.

Initial HOT projection and return from COLD show the current retained partial or
terminal state; they never replay missed history for spectacle. Incremental HOT
requirements apply to work that continues or begins while naturally loaded.

### F. Lifecycle, care and consumption

Examples: provisioning, birth, healing, dormancy/waking, feeding, digestion,
death and biomass conversion.

The process retains every affected exact individual plus the relevant household,
bed/cocoon/treatment/feeding station and exact resources. HOT represents its
meaningful stages and exposes interruption. Consuming an item and later spawning
an adult body, changing a health number or adding an organ without an embodied
transition is not complete materialization. A new body may appear only at the
process's observed physical transition, never merely because its chunk loaded.

### G. Decision and information

Examples: doctrine, market price, quarantine policy, shortage, contract choice
and strategic threat assessment.

The internal decision need not be acted out by a mob. It must, however, produce
at least one distinguishable gameplay consequence through the applicable
classes: changed work/facility state, cargo flow, deployment, closure, behaviour
or physical outcome. A diagnostic value or board text alone is not a gameplay
materialization claim.

## Execution-mode ownership

For every duration-bearing class, the canonical process exists and begins from
domain causes whether or not its area is loaded. Presentation demand and
physical interaction eligibility select bounded execution/custody independently:
COLD advances bounded semantic progress without Minecraft bodies,
while a physical lease lets the process-specific HOT driver advance the same
next steps from observations. The lease is not a second process and owns no
independent progress or outcome.

Apply `frontier-v3-execution-semantics.md` at every completeness level: exact
identity/accounting is not exact physical fidelity; COLD knowledge and allowed
approximation are explicit; scenes have no causal walls; recovery distinguishes
confirmed consequences from ambiguous custody. A visible endpoint cannot prove
unknown-terrain causality, observer-free transfer safety or hard-crash durability.
M2 remains continuous visible work; M3 still requires unbriefed comprehension.

Acquire, checkpoint and release must atomically bind one process version, its
exact participants/resources and its authoritative cursor. Returning to a
loaded area shows the retained current state; it never starts the work, resets
its clock, recreates a participant or reenacts missed history. A process cannot
reach M2 if viable off-screen work waits for a player, or if leaving and
returning loses its actuator even though canonical work remains active.

For an exact actor, safe physical release retains one bounded inactive carrier
with the canonical actor ID, stable Minecraft UUID and physical revision. The
carrier is reconstruction/reconciliation evidence only: it is neither a live
physical custodian nor a second owner of identity, vitality, assignment,
movement, process progress, schedule or inventory. COLD may advance only after
the live binding is fenced. Natural return re-adopts or reconstructs the same
actor and UUID at its later canonical state under one current epoch; it never
chooses a replacement or reports that retained eligible actor as missing.
Missing, duplicate, foreign, stale or revision-mismatched carrier evidence is a
typed local ambiguity. Continuity requires the same person and UUID, not the
same in-memory entity object, and forbids a visible position jump while the body
is observed.

This rule does not force every class into a scene. Class-B atomic effects use a
durable intent and observed postcondition; class-E environmental work owns a
spatial frontier; class-G decisions use downstream consequences; ambient bodies
may hold presence custody without becoming a work operation.

## Universal definition of done

A spatial process reaches M2 only when all applicable conditions pass:

1. one canonical owner retains exact participants, objects, resources and the
   authoritative progress/cursor;
2. domain causes schedule and begin the process independently of player/chunk
   demand, and a registered COLD driver can advance its same progress model;
3. HOT admission leases those same identities and authoritative process version
   before any body/effect appears;
4. semantic access, work, input and output ports are explicit and terrain-aware;
5. start, progress, blocked/interrupted state and terminal result are visually
   distinguishable at player height;
6. ordinary player actions can kill, steal, break, obstruct or counter the
   relevant physical subject and generate typed evidence for the same process;
7. COLD and HOT advance the same progress model without teleport, duplicate work
   or a fabricated reenactment on return;
8. HOT acquire, observed checkpoint and release atomically update the lease and
   owning process, leaving no independent scene cursor or terminal outcome;
9. graceful and abrupt restart recover the exact partial state and inspect
   non-replayable postconditions rather than replaying them;
10. a non-flat case and a blocked/damaged port or route fail visibly;
11. bounded diagnostics and one correlation chain explain owner, lease, progress,
   physical action, observation and terminal result;
12. focused never-loaded, arrive-mid-process, leave/return, intervention and
    restart tests pass, followed by one native
    scenario that asserts the domain result and captures the process in progress.

M3 additionally requires a clean player-height review in which an unbriefed
player can explain the cause, current activity, threatened value, available
intervention and outcome. Graybox colour, particles, pose, carried item and local
object state should carry the explanation; text is a supplement.

## R264/R265 forestry — class C work with shared B transfers and A natural provenance

Forest accounting retains exact tree generations and sparse losses; forestry owns
worker/tool/source/labour/cargo intent. UAE, navigation, dynamic storage, native
operations and source journals remain the shared authorities. Initial canopies
belong to chunk generation; vanilla owns leaf decay. Subsequent felling is not
bootstrap projection: an exact worker labours at the trunk before bounded child
receipts award logs and wear once. COLD runs the same retained consequences.

Native growth/intervention passed (`growth-final-candidate.json`); ordinary
sapling/bonemeal register an actual new source, and removal neither awards work
output nor restores player blocks. `handoff-post-power.json` passed two workers,
HOT felling,4kCOLD, graceful restart/HOT return, retained tools/cargo and source
release,5->38logs. Source/custody semantics are unchanged by the final work-access
correction. The interrupted power-loss run is not acceptance.

`external-reserve-final-continuation.json` passed15actions in the retained
world: actual HOT felling, ordinary player64log deposit, all earned cargo stored,
259stock,0jobs and tools returned; real open-chest frame reviewed. This is a
continuation, not a new full primary carrier pass. Player stock alone was254,
so it could not meet the256target. It proves partial delivery/external-stock
cutoff, not autonomous0->256production. Normal live R264 separately made2axes
and earned167logs,125stored/42carried, without fixture supplies.

Final source also closes exact unused intents on normal shutdown through the
shared protocol (observed cancellation+resumed extraction), and shared work
access covers the body's lateral support footprint. Native hit reach is not
extended. Forge/tool/source tests and final affected47Frontier+864native checks
pass; the known unrelated baseline hive GameTest failure is retained. Clean
R265/r28/schema306 delivery and full-pack preflight passed (6actions, two reviewed
forest frames, client stopped). No M3 or blanket80ms claim.
See PM-FORESTRY-20261025 and source docs/forestry-r264.md.

## Confirmed current gaps

### R226 automatic smelting — scoped native evidence

Scope: classC machine work plus classD internal transport, one explicit
settlement-initiated operation, existing resource custody and processing clock.
The new SMELTER block exposes actual input/output/fuel ports and processing UI;
no stationary resident is used as evidence of automatic processing. Focused
canonical checks cover partial input, exact energy, reserve stop/resume, recovery
and generic output hauling. Full-pack live supply run
b7f12001-757e-4d6d-8eb2-5b1061bb7a9a confirms physical warehouse input, common
haulers, automatic machine processing UI and3ingots returned to the warehouse.
Graceful restart run e6a54626-e206-41c5-9bd5-df73f837e2f0 retains3ingots and1000heat.
Frames reviewed; no M3 human acceptance or native destructive mid-smelt
replacement claim. Source docs/smeltery-r226.md binds artifact/world and limits.

### Active production-station increment (2026-10-13)

Accepted order: `frontier-v3-production-fuel-specialization.md`. Schema282/r9
WIP adds the installed production bench, actual three-port inventory/menu,
recipe/fuel catalog and station-owned processing clock. Finite mixed coal cells,
shared fuel hauling and grain/bread buying advice are wired. Focused domain
checks cover energy/quantity conservation, attendance, prepared receipt replay,
input/output loss and fresh replacement identity. This supports scoped M0 facts,
not blanket native continuity or product readiness. Durable player run/pause
intent is separate from expiring physical attendance; machine output-port
occupancy is separate from general container packing capacity. Both boundaries
have focused snapshot/recovery checks and retain the sole resource ledger.

`disposable-fuelled-bench-player-restart.json` declares ordinary menu inputs,
attendance, COLD pause, graceful restart, physical bread and ordinary collection.
Ordinary native run `production-fuel-player-check-7.json` PASS: actual coal/input
menu transfers, station attendance, unchanged paused input after2000 COLD ticks,
graceful restart, actual3-to1 conversion and ordinary output collection. Both
linked UI frames were inspected. This establishes that bounded M1 station flow;
Later connected native12 observed the named baker, increasing station labour,
exact COMPLETED output-delivery task and actual coal extraction across graceful
restart. Its long COLD observation window failed before its final assertion;
that manifest remains failed. A bounded continuation of the same saved world
and unchanged prepared product identity passed actual paid/fulfilled coal
contracts and current physical station custody with zero final inventory,
scene or custody diagnostics. These are segmented M1 and bounded station M2
facts, not a pass of the revised whole scenario. The mining frame shows the
named worker's head at the work front, not a complete player-comprehensible
mining presentation. Initial bakery fuel was bootstrap coal; these receipts do
not prove that newly mined coal powered that first batch. Schema282 player
intent and output-port corrections passed focused13checks and native player12:
all30ordinary actions, actual output and collection, explicit pause across
COLD2000/restart, three inspected UI frames and zero terminal inventory/scene/
custody diagnostics. Ordinary break/replace negative2 completed its22actions:
accounted wheat drops, retired empty old instance and registered replacement
with empty ports/zero heat; both physical/UI frames inspected, zero terminal
conflicts. Its original progress classification is INCONCLUSIVE because known
closed retirement was called RECOVERY_UNKNOWN. That read-only classifier and
snapshot check were corrected afterwards; do not relabel the retained native
receipt or claim the final packaged bytes were graphically rerun. This supports
bounded M1 causal facts with the recorded identity/reuse limits. M3,
full-pack preflight and live deployment remain open. Earlier MAT-002 facts certify only the historical implementation,
not the replacement bench/heated recipe. Ledger, cargo, UAE, navigation and
custody owners stay authoritative; diagnostics/progress monitoring are read-only.

The accepted UnitGroup/TransportMission extension (2026-10-06) is class D,
composing the same atomic class-B shipment endpoints. It reuses individual
UAE/native bodies rather than creating a group scene/body controller. Initial
roles are a carrier plus an optional noncombat guide; no armed escort, cargo
vehicle or expedition consumer is implemented. Focused M0 queue verification
covers actual formation, receipt/payment before return, same-roster in-flight
checkpoint recovery, purpose release and reference-closed retirement. Source
732eb1e5; state255/envelope99. Previous single-courier native5 evidence does
not promote coordinated group motion/return to M2 or M3. Native HOT/COLD group
continuity and clean player-readable formation acceptance remain open.

PM-TRADE001 Step2 introduces recipient-neutral `ShipmentState` and the registered
shipment physical executor, composed from shared UAE bodies/navigation/item
custody rather than a new scene body owner. Primary materialization class: D
(transport), composing atomic class-B endpoint handoffs. Current WIP schema253
has M0 kernel journey/acceptance, partial-capacity/recovery, actual meal/resumption,
observed casualty disposition and bounded retirement checks. The checked-in
`disposable-goods-shipment-hot-cold-restart.json` passed in native5, receipt
`build/trade-step2-native5.json`, run4e86c2dc-5dff-4f23-bee9-45e032b4bd9c.
The nominal flow has M1 physical source/hand/receiver effects and narrower M2
exact courier-motion/HOT→COLD/graceful-restart evidence, with SATISFIED canonical
progress and separate accepted/payment terminal32. Reviewed receiver chest UI
shows64 initial plus32 delivered. The clean courier frame does not clearly
isolate the loaded worker: M3/full-pack/HUMAN remain open. Meal/resumption,
partial-capacity and casualty tests remain M0, not native disruption acceptance.
Step2 logistics is functionally complete within that scope; autonomous policy,
second commodity and whole-trade/player acceptance are not implied. The failed
full aggregate remains a release debt despite focused corrections and cargo19/19.

These are implementation debts, not evidence that their canonical models are
incorrect. Existing exact inventory, receipt and recovery work is retained as
the foundation for the missing HOT layer.

The audit is anchored in the following current-source boundaries:

- `FrontierSceneBehaviors` and `FrontierV3SceneBehaviorRegistry` register the
  closed logistics, settlement-assault, engineering-worksite, medical-treatment,
  resource-harvest, production-work and service-work scene families. The
  service-work adapter is intentionally inert until its canonical planner emits
  an exact retained-worker lease; it may not reuse another family executor;
- `FrontierV3ResourceSiteExecutor`,
  `FrontierV3ResourceSiteHarvestExecutor`,
  `FrontierV3ProductionTransformationExecutor`,
  `FrontierV3StructuralRepairExecutor` and
  `FrontierV3DecontaminationExecutor` perform the listed aggregate endpoint
  mutations;
- `RoutePatrolProcess` owns exact patrol members/waypoints, while
  `AmbientActorProcess.goalFor` maps ordinary resident security work to a
  settlement-local generic goal;
- `PopulationBirthProcess`, `SettlementProvisionProcess`,
  `HiveNutrientTransferProcess`, `HiveGrowthProcess` and `HumanHealthProcess`
  own the listed canonical transitions;
- hive-growth and hive-nutrient pilot scenarios still assert terminal
  diagnostics/receipts and result frames, not their missing in-progress actors
  or physical frontiers; `MAT-001` is the implemented exception below.

V3-AUD-043 and the F0.1 traversal foundation remain accepted. MAT-001 had been
classified M2 from its continuous HOT/death/restart evidence plus never-loaded
COLD progress, repeated hand-offs and recovery over the same farmer. The exact
deployed revision-15 human history now overturns that complete classification:
after the final crop the worker idled, then disappeared on re-entry while the
field reported `farmer is needed`. The earlier evidence remains valid only for
its narrower observed stages. MAT-001 is reopened at M2 until one natural story
proves terminal closure, inactive-carrier hand-off, later COLD progress and
return of the same canonical farmer and Minecraft UUID without replacement,
reset, replay or visible teleport. M3 remains unaccepted.

The system-wide carrier correction changes an evidence dependency, not every
previously proved local behavior. Before MAT-006 resumes, `XACT-001` inventories
all production body creators/adopters and applies a closed composition guard.
MAT-002 through MAT-005 retain their local M2 facts, but any path that depends
on changed live-body/inactive-carrier behavior is `NEEDS_TARGETED_REVALIDATION`
until the smallest representative lifecycle passes. Do not treat either a
blanket retained-green status or a blanket native rerun as dependency analysis.

All remaining rows additionally follow
[`frontier-v3-materialization-hardening-pipeline.md`](frontier-v3-materialization-hardening-pipeline.md):
their natural story must cross visible progress, terminal and declared
successor, ordinary leave/COLD/restart/return, exact identity/custody and one
player intervention. A proof ending at an intermediate receipt is
`PROVEN_NARROWER`, even when every component assertion in that receipt is true.

The broader F0 correction programme in
`docs/frontier-v3-seamless-foundation.md` is now a mandatory predecessor to new
MAT breadth. MAT-001 supplies the paired-driver reference, but does not by
itself close replica/custody separation, deferred unloaded aftermath, fungible
resource custody, bounded operation fronts, local navigation, fenced recovery,
failure taxonomy, observer neutrality or first-visibility readiness. MAT-004
and later rows remain paused until the complete F0 gate passes.

| ID | Priority | Current strongest evidence | Gap and closure requirement |
|---|---:|---|---|
| MAT-001 | P0 | M2 reopened; M3 not accepted | Earlier schema-114/envelope-26 HOT/death/restart evidence, accepted F0.V/F0.1 traversal evidence, four-worker run `34124239973` and proof-harness commit `8217f246079acc9220279ce66386b687c4a7441c` remain valid for their narrower stages. Exact deployed revision-15 human evidence rejects the complete duty cycle: the farmer idled after the last crop, then vanished on re-entry while the field reported `farmer is needed`. Closure now requires one natural terminal/successor story across live-body release, one inactive carrier, COLD progress and return of the same canonical actor and Minecraft UUID, including negative carrier/recovery cases and no replacement, reset, replay or visible teleport. No unbriefed player-comprehension evidence exists, so M3 also remains open. |
| MAT-002 | P0 | M2 closed; M3 not accepted | Fresh-world schema 120/envelope 34 retain staged work and one bounded immutable worker-to-workshop topology/cursor through a semantic port with distinct input/work stations, headroom and public-circulation join. The two station supports are immutable, provenance-owned, traversable cyan/magenta floor cells; they are neither containers nor alternate inventory/movement authority. An observed arrival atomically advances both the job cursor and the persisted HOT lease's exact body position; a split recovered lease fails closed, and old schema/WAL bytes are rejected rather than inferred. Typed reducers accept only a matching HOT lease plus the observed exact worker at the retained station; no executor mutates a job directly. The registered class-C `PRODUCTION_WORK` executor materializes only that worker, advances observed approach/input/processing, and defers exact chest replacement until `OUTPUT_READY`. A loaded full block at the exact next retained worker body produces the persisted `ProductionWorkTraversalBlocked` fact, then `ROUTE_BLOCKED`/task `BLOCKED`/lease `DRAINING`; it cannot choose an alternate edge. A blocked job remains attached through durable release, then `ProductionWorkSceneFinalized` removes it and releases its exact reservation without a zombie lease. The player-driven input-theft scenario `disposable_materialized_production_input_theft` passed on a fresh world: the exact HOT worker drained, the job/order became `BLOCKED`/`CANCELLED`, and the exact wheat moved to player custody. A physical loss of an owned workshop station routes at the physical-observation boundary to the same job's immediate `FACILITY_UNAVAILABLE` block and HOT drain; it cannot wait for a strategic timer. Focused normal, forged-observation, cursor-recovery, theft, station-loss and route-block planner tests pass; the dedicated Scene GameTest proves approach/input/processing, durable current-station retention, exact body death/finalization and full-next-body collision without test force-loading (55/55 Scene slice); Economy 17/17 passes. Native `disposable_materialized_production_work_restart` run `652d7777-f5c8-4a40-adcb-b572c953275d` proved the exact `INDUSTRIAL WORKER`, a live `PROCESSING` stage on the exact magenta work station, terminal `FULFILLED`, then graceful recovery with the exact bread receipt intact. Fresh native `disposable_materialized_production_route_blocked` run `b3f63718-0566-48f4-9fbd-98e230396664` placed ordinary gray concrete at a read-only immutable future body anchor, then reached `CANCELLED`, no active job/reservation and task `BLOCKED`; it neither selected an entity nor altered the canonical plan. The filesystem runtime-restart test retains `PROCESSING(17)` and the exact work cursor before explicitly quarantining that one HOT lease to `UNKNOWN_AFTER_RESTART`, without creating output or releasing the job. Its camera reads only scene topology and cannot select or move a body. The graybox workshop now has a three-wide, two-high loading portal while retaining one canonical centre traversal edge; this is an M3-oriented geometry improvement, not M3 acceptance. Its newest player-height frame contains the worker and both distinct station colors but leaves the worker partly behind the right wall. M3 therefore still requires a reusable semantic presentation pose/grammar, not a hard-coded seed camera. |
| MAT-003 | P0 | M2 closed; M3 not accepted | The canonical decontamination scan retains one exact `SettlementServiceWork`: qualified medic, intact infirmary, active exact depot slot, two immutable stations/topologies/cursors, input-issue intent and endpoint intent. The closed `SERVICE_WORK` scene admits only that retained worker, advances only the next observed body/cursor, issues the same held reagent at the retained source station, performs 80 observed work ticks and enables the terminal effect only at `EFFECT_READY`. A one-edge recovered physical arrival is reconciled only to the retained immediate next cursor; every other body/cursor mismatch is a bounded return to the retained surface or a visible conflict. Each accepted edge atomically updates the work cursor, scene recovery anchor and the sole canonical actor body, so input/effect validation cannot read a stale worker location. The terminal adapter changes only its observed overlay cell and consumes the same exact held reagent; completion atomically drains the lease. A graceful restart quarantines the same work/lease to `UNKNOWN_AFTER_RESTART`, then exact naturally loaded reclaim resumes the retained work rather than replaying its transfer/effect. Focused normal, forged-cursor, one-edge recovery, exact-actor-custody and restart tests pass; the dedicated Scene slice passes 56/56. Fresh native `disposable_service_decontamination_restart` used one ordinary test player and disposable seed 41: pre-restart run `109f8a50-5a47-4090-8ad9-75685310745b` observed the exact named `MEDICAL WORKER` in the active HOT scene; post-restart run `18840c72-2979-402e-8e83-58ccdee13b2f` reached the sole `CONFIRMED` decontamination receipt, consumed the exact reagent and closed the same work. The narrow clean frame is causal/identity evidence only: the medic remains visually indistinct among graybox residents, so it is explicitly rejected as M3 player-comprehension evidence. `STRUCTURAL_REPAIR` remains on its direct path until separately admitted. |
| MAT-004 | P0 | M2 closed; M3 not accepted | Clean schema/envelope `152/62` candidate `aa12f919` replaces the old waypoint/body-rewrite patrol with one exact retained task, ordered roster, individual ingress, distinct formation and immutable pedestrian topology/cursor. COLD advances one retained edge atomically; the registered `ROUTE_PATROL` scene and shared provider commit that same formation only from observed exact-roster arrival. Focused pure/codec/non-flat, ordinary/blocked/body-loss and demand-loss evidence passes; candidate-bound native run `b6e334d4-022d-41c6-ac44-1f9060485a7e` proves ordinary demand, active-scene graceful restart, same exact HOT roster, ordinary-player obstruction and terminal typed block without generic guard substitution or replay. Its player-height graybox frame is only M2 continuity evidence; unbriefed direction/result comprehension and natural-terrain hardening remain M3/release scope. |
| MAT-005 | P0 | M2 closed; M3 not accepted | Clean schema/envelope `154/64` candidate `741d4dda` retains one exact Overseer-led expedition operation, four-member roster, formation, immutable `GROUND_BIOFORM` topology/cursor and command authority from mobilisation departure through COLD/HOT approach, contact and owned retreat/return. Focused evidence covers non-flat progress, snapshot/WAL restart, typed obstruction, body/controller loss and demand return; Scene passes 77/77. Candidate-bound native run `8a2c700f-6997-43cd-beb1-19dceece457c` observes the exact HOT roster and terminal typed occupied-next-body result in one 18-line PMV3 trace; the final critical gate passes 324/324. The graybox frame proves physical presence only: unbriefed Overseer, direction, command-loss, contact and retreat comprehension plus natural-terrain hardening remain M3/release scope. |
| MAT-006 | P0 | M1; target contract accepted; XACT-001 predecessor | Settlement provision consumes exact food then updates several named residents; birth consumes exact food then later adds a resident whose Villager is projected on load. There is no mess/feeding action, return of the same temporary recipient to its retained duty, or atomic household/bed/birth-to-body carrier lifecycle. `frontier-v3-recipient-provision-birth-contract.md` requires class-F exact-recipient allocations, bounded physical batches, duty return and exactly-once child emergence without one loose entity per food item. Implementation/evidence remain pending. |
| MAT-007 | P0 | M1; target contract accepted | Hive nutrient transfer has exact source/target receipts and a COLD corridor but no HOT vascular flow or mixed-mode carrier, while growth consumes biomass and atomically adds an organ, bioform and infection cell. `frontier-v3-hive-metabolism-morphogenesis-contract.md` requires interruptible directional hiveroot flow, irreversible exact digestion and retained organ/bioform morphogenesis with exact conserved biomass, emergence identity, complete-footprint activation and cocoon/attachment dependencies. Implementation/evidence remain pending. |
| MAT-008 | P1 | M1; target contract accepted | Crop and infection projection apply batch block replacement at an aggregate stage. Extent is visible after the fact, but direction, active frontier and complete multi-chunk visible envelope are not necessarily observable. `frontier-v3-spatial-frontier-contract.md` requires bounded retained work units, partial progress, intervention/recovery and truthful multi-direction first visibility for crop, infection and root environmental fronts; a genuinely instantaneous blast remains exempt. Implementation/evidence remain pending. |
| MAT-009 | P1 | M0/M1; target contract accepted | Markets, companies, shortages, quarantine and doctrine can be inspected and may affect canonical choices, but coverage does not yet prove that each decision class has an unambiguous operational consequence in play. `frontier-v3-decision-consequence-contract.md` requires every checked-in causal-matrix row to reach its real exact task/operation, terminal or blocked fact, physical result and delayed aftermath; native sampling by presentation family cannot make an unexecuted row green. Implementation/evidence remain pending. |
| MAT-010 | P1 | M0/M2 partial; target contract accepted after MAT-009 | Exact resident health and nutrition affect assignments, quarantine and medical work, but ordinary ambient presentation exposes profession/tactical function rather than hunger, exposure, infection or recovery. `frontier-v3-resident-condition-presentation-contract.md` binds composed readable cues, COLD deterioration, exact same-body return, physical treatment and duty resumption to one `ActorCondition`, with HOT/COLD neutrality and no second health state. Implementation/evidence remain pending. |

## Existing reference verticals

### Finite extraction and internal hauling — accepted 2026-10-09, adoption in progress

The new `frontier-v3-quarry-graybox-r1` profile declares six exterior finite stone
deposits, real starter tools, site storage and separate haulers. Extraction uses
shared UAE/work rates/goal navigation, `BlockExtraction`, actor/container custody
and ordinary internal shipment reception. Source depletion and player changes
are retained; geometry is not regenerated at recovery. Cobblestone reserve
imports use the public goods-trade owner, not a quarry-specific market.

Current evidence: M0 connected kernel mining/tool-return/internal-hauling and
negative/snapshot tests passed in the active checkout's `build/quarry-*.log`.
M1/M2 are not yet accepted: the declared ordinary-player scenario
`disposable-quarry-mining-hauling.json` is exploratory and must reach actual
native depletion, site deposit and home delivery. It is not an outcome fixture.
Source/cargo identity through unload/restart, player removal or blockage,
capacity and causal split recovery remain required evidence. M3 requires
reviewed player-height quarry/work/transport frames and user comprehension.
No tool manufacture, durability simulation or underground planner is claimed.

These are reusable foundations, not blanket M3 acceptance:

- logistics retains exact people, cargo, custody, HOT/COLD travel, theft and
  restart;
- engineering worksite retains the exact crew, tools, material, approach,
  physical cell receipt and return journey;
- medical treatment retains patient, carers, treatment stations, supply and
  HOT/restart lifecycle;
- migration retains one exact person and one shared HOT/COLD cursor;
- settlement combat and the Bomber use real bodies, combat and unrestricted
  observed effects;
- cocoon release/assembly and purposeful Scout patrol prove identity-preserving
  mobilization and sensing foundations.

Each new class should extend the nearest reference vertical rather than add an
endpoint-specific executor or a parallel movement/ownership authority.

## Planning and reporting rule

The implementation plan owns closure order. `MAT-*` remains open until its
native M2 evidence exists; a correct M1 postcondition may close a causality bug
without closing materialization. Progress reports must name the evidence level.
Wave 6 and v2 removal cannot complete while any P0 `MAT-*` gap is open. P1 gaps,
including `MAT-008` through `MAT-010`, must close before the clean-room M3
product gate.

## Peaceful settlement guard appointments — schema314

The guard owner retains an appointment and equipment goal; existing station work
manufactures an individual sword, and shared equipment effects transfer it through
real storage contact. Shared UAE/body/navigation alone owns movement and HOT/COLD
continuity. A meal retains the same appointment and weapon. Standing guard duty
has no combat, patrol, wear or fictitious duration-bearing work effect.

COLD material-to-sword-to-two-guards, exact loss, meal/resumption, damaged return,
prepared handoff and persistence have focused tests in `GuardDutyTest`. The new
`disposable-peaceful-guards-restart.json` carrier starts with finite forge inputs
and no swords or appointments. Native execution/restart and player-comprehension
acceptance are not inferred from those canonical tests; record their actual
receipts and limits in the active ledger before promoting that claim.

Native technical evidence (2026-11-01, clean `de34b065f`): the checked-in carrier
completed with two manufactured swords/two ready appointments, graceful restart,
client visibility, witnessed physical departure and HOT/COLD return. Terminal
settlement receipt is revision15080/instant11048, Finn Brooks and Finn Moss.
`IMPL/build/peaceful-guards/verification-summary.json` links the identity-bound
manifest, reviewed frame and independent Minecraft HandItems read (one exact
manufactured iron sword in Finn Brooks' main hand). M1/equipment-continuity
evidence is established. Manufacture includes a COLD prelude; neither continuous
two-sword HOT manufacture (M2) nor human visual/comprehension acceptance (M3) is
claimed. Test client/private Xvfb are stopped after the scenario.


## Settlement security and outlying batch logistics — schema316

This cut extends the peaceful appointment through retained patrol/watch/respond/
return missions. UAE/common navigation owns every move; SecurityState owns dated
contacts, persistent UUID hostility, readiness and exact pending strike. Native
weapon attributes feed MELEE_ATTACK through the existing non-replayable operation
protocol, including separate PLAYER_HEALTH and item witnesses. Exact target native
incarnation fences replay. COLD creates no phantom opponents or player combat.

Confirmed one-shot native facts use the same indexed operation journal and canonical
confirmation/recovery mechanism across predecessor/durability waits. OBSERVED_EVENT
is a durable event witness, never a physical mutation port or saved-health image.
Passive victim identity does not require current-job actuation. Response redirection
uses the shared interruption planner and exact native handoff checkpoint. Stale
contact retains only bounded investigation, never unseen live targeting or a strike.

Mixed freight reuses the existing group, finite animal/container and exact parcels.
One atomic admission reserves real material and combined receiving capacity; normal
transfer/return/retirement owners release cargo, guide, group and animal. Site grants
are distinct from resource ownership. Surveyed cultivation actually acquires free
known cropland; initial mines/forests retain explicit allocations. Bound operating
grants cannot disappear under live work; decommissioning/new mine/forest acquisition
policy is outside this first implementation. Ordinary local storage has no mandatory
original-depot binding; approach candidates remain separate from one exact station.

Real queue/save evidence covers patrol/watch/successive posts, response bookmark,
stale/forged arrival/strike negatives, safe interruption, native-fact recovery, exact
free-land acquisition, mixed delivery/return and full mission/group/asset retirement
without money change. Final checked-in `disposable-settlement-security-restart.json`
PASSED clean b622c42d6: finite forge inputs without swords/appointments → ordinary
manufacture/issue → player fist attack → offence → sword health20→14 → departure/
bounded investigation/return → graceful restart → remembered player without second
assault → sword health20→14 → departure/patrol. Receipt
`IMPL/build/security-native/native-security-current-pose.json`, its PMV3 trace and
reviewed frame are linked by `IMPL/build/security-native/verification-summary.json`.
Client/private Xvfb/disposable server stopped;25583/4 closed.

This is one-guard native endpoint/recovery evidence, not full-cohort M2, continuous
industrial/mixed-freight M2, human M3 or scale acceptance. Two inactive legacy native
assault/patrol failures recur on the clean de34 baseline and remain explicit gate
debt. Serial clean release check and affected subsequent negatives passed. Packaged
private deployment uses schema316 seed129; current exact source/hash/JVM/fresh health
receipts live under `IMPL/build/security-native/deploy-final/`. MAIN stays stopped.


### HOT hardening of security — 2026-11-02

The same schema316 cut now has a successful four-guard native lethal-contact carrier
on source41742c731: actual fist incident, shared response, health40→0, named kill,
durable contact termination, no pending strike, retained PATROL missions. A normal
same-world restart retains hostility11/no contact; source27d9cc85e then passes the
corrected patrol carrier with the same exact native guard UUID and65 motion samples
covering23.85blocks over320ticks. `IMPL/build/security-hot/deploy-footprint/verified.json`
binds source/artifact/PID/world and bounded advancing health; MAIN stays stopped.
Detailed causes, connected fixes and proof limits are in
[the HOT findings](frontier-v3-security-hot-findings-20261102.md).
This adds cohort endpoint/contact and retained-motion recovery evidence, not full
industrial/mixed-freight M2, human M3, formation visuals or scale acceptance.


### Independent bounded security responses — 2026-11-02

Schema317 adds exact per-home/target contacts and duty/contact allocations; a pure
bounded policy retains responders and patrol reserve. Explicit INTERCEPT/SEARCH/
RETURN uses the same UAE/body/navigation owner. Search retains sighting revision,
finite distinct probes and observed pauses. Contact loss/retirement/pending hit
closure and snapshot/queue negatives are covered at the canonical boundary.

Segmented native before91ba59a5e and aftera3c701b12 evidence is retained in
IMPL/build/security-response/resumed-before-current.json and memory-after-final.json.
Real fist ->3armed/1responding/2patrol ->native health100->94 ->distinct search probes
->contact0/RETURN; ordinary same-world restart ->remembered UUID without another
assault ->native health100->94 ->contact0/no pending strike/retained patrol. Reviewed
night frame shows one entire armed native guard; no visual cohort/M3 inference.
The original isolated aggregate failed setup; it is not relabelled passed. Existing
restartSegments/run-scenario supplied the halves without resetting the failing world.
Two adjacent actual HOT/recovery failures were repaired on saved inputs: station
attendance release after completed work under physical hold, and exact field-clock
suspension while its site remains CONFLICT. Productive effects remain gated.
Detailed classifications and limits: docs/frontier-v3-security-hot-findings-20261102.md.
Native multi-enemy, full industrial/freight M2, human M3 and scale remain unclaimed.

### Local guard reactions and coordinated reinforcement — schema318

Source7d952077e persists personal native observer/target poses, recent harm and exact
response purpose/envelope. Generic local reaction owns self/ally/area defence;
SecurityDispatch limits only distant help. Enough local guards release distant
reinforcements. One UAE mission/navigation/hit protocol and strict pending effect
closure remain. Blind incidents invent no target location; old sightings recruit
nobody. Civilian combat and interruption of other current activities are outside
this guard-readiness cut.

Full canonical/adapter check and package gates passed; native before-half confirms
real fist -> SELF_DEFENCE -> player health100->94 -> bounded search/return. Same-world
restart confirms memory and another native hit without a new assault. After-half
aggregate failed its unsafe exit; a later read-only same-world restart confirms
contact/response/pending-hit closure. Do not relabel failed carriers green. Exact
receipts, world identities, method limitations and MAIN318 delivery are in the
schema318 section of docs/frontier-v3-security-hot-findings-20261102.md.


### Reusable melee mechanics and guard integration — schema319

Source799435d7d extracts one CombatState/CombatCapability/process/codec and generic
native executor. Guard policy nominates exact orders; common tactical positions use
shared geometry/navigation and declared unit/weapon dimensions. UAE remains the
sole actor/body controller; existing native operation receipts own hit/wear/recovery.
COLD supports approaches, never damage. Shared station attendance suspension now
preserves a pending physical-effect identity across scene restart without extra work.
Native real hit/departure plus same-world restart/no-new-assault halves pass on the
retained seed41 world through existing declarative scenario segments. This proves
those physical effects and closure, not full-cohort tactical M2 or human M3. Initial
invalid entry aggregate remains failed; two inactive baseline GameTest failures
remain visible. Exact evidence and reviewed-frame limits are in the schema319
section of docs/frontier-v3-security-hot-findings-20261102.md and
IMPL/build/combat-module/retained-carrier.json. MAIN delivery is bound separately in
the current ledger and build/combat-module/verified.json after deployment.


## Schema320 shared HOT melee tactics — 2026-11-02

The existing combat family retains exact stance, cancellable windup/recovery and
expiring dimensional position claims; the registered guard adapter owns bounded
search/post return. Common navigation/UAE and native operations remain the sole
actuators. Unknown geometry/queued navigation is pending, never confirmed no-path.
No new process family, alternate body controller or COLD damage is introduced.
Focused exact/stale/competing-execution, wire-format, interruption/lease and
registry-path checks pass. Real private-client dodge100->100 and same-world
restart/no-new-offence hit100->94 plus terminal contact/responders0 halves pass
on source73ddfc4d0; see HOT findings and build/melee-tactics/retained-carrier.json.
The reviewed frame is an extreme body close-up. This is scoped physical-effect/
closure evidence, not full-cohort tactical M2, full-pack human M3 or a global
performance claim. Initial invalid-oracle and setup failures remain classified
in retained receipts. MAIN deployment binding is build/melee-tactics/verified.json.

## Schema321 threat movement and resident safety — 2026-11-02

Registered evasion owns a bounded threat episode and safer-point selection;
UAE owns the bounded exact continuation chain, common navigation owns all
motion, inventory/meal/work retain their resources and native operations own
physical facts/effects. A physical scene must acknowledge release before safety
can acquire movement. Confirmed harm and actual native LOS knowledge are the
only threat inputs; no COLD opponent tracking or damage is invented.

Source3d585586d focused negative/handoff/resource-loss/wire checks and current
Frontier2268/NeoForge896 build/package pass. Fresh seed41 real-client harm ->
SAFETY same UUID ->60consecutive poses -> normal restart -> quiet closure and
restored FIELD_HARVEST authority passes; existing remembered-hostility native
hit/terminal contact closure after-segment also passes. Full retained evidence
and failure classifications are in HOT findings, schema321, and source-checkout
build/threat-movement/. Frame has foreground guards obscuring the farmer.
The field already had a separate lifecycle conflict before harm, so productive
post-resume harvesting, full-cohort tactical M2 and M3 are not established.
No full-pack graphical preflight, scale or global80ms claim. MAIN exact binary,
new seed134/schema321 world and Java22 service bind in verified.json.

## Schema324 cooperative melee encounter — 2026-11-03

Source344d29b5f adds the canonical common CombatEngagement plan (M0), not another
physical process or body owner. Existing registered guard capability declares
party/target permission; the common plan owns exact participants, stable tactical
roles and single-use body-fenced attack windows. Existing melee/native journal,
UAE and shared navigation alone own physical execution. COLD damage stays off.

The existing melee family has scoped continuous HOT evidence: checked-in
`disposable-coordinated-melee.json`, seed41, actual player harm, two naturally
armed guards, measured second-body movement with PRESSURE/FLANK_LEFT plan, native
QUICK/LUNGE, normal open-fight save/restart/reconnect, renewed engagement and
terminal group/contact release. Final15/15 native receipt and exact source/JAR
reuse binding are retained under IMPL/build/combat-engagements; detailed findings,
limits and deployment are in `frontier-v3-coordinated-combat-20261103.md`.
Frames were reviewed but show one foreground fighter and a second sword at the
edge; no full-cohort visual tactics, full-pack M3 or global performance claim.


## Shared manual passages and service turnover — 2026-11-05

Source438099a82 adds a movement capability and native reversible interaction,
not a new canonical work process, movement owner or resource-operation family.
The existing common navigator retains all path/actuation authority. Exact native
wooden-door and fence-gate opening, player-close reopening, safe passage and
closing have focused native coverage; actual collision/semantic station and
nonoperating/iron-door negatives retain their hard boundaries. Bounded ephemeral
close claims are invalidated by external writes and never replayed after restart.
COLD transit can use only explicit native-compiled alternate geometry; no
background door-animation claim is made. Schema337 rejects earlier actor/geometry
wire state. The shared service clearance uses native egress before parking search
and does not mark a meal, equipment pickup or job complete.

See `frontier-v3-manual-passages-and-access-20261105.md` for build, real-client
evidence, deployment identity and limits. No new M3 or whole-life promotion.


## Schema344 crossbow supply and HOT ranged combat — 2026-11-07

The r33 content cut adds forge crossbows and arrowheads, cloth-fletched arrows,
and explicit mixed guard appointments. Common station executors own all recipe
work; it introduces no instantaneous parallel manufacturing executor. Personal
ammunition is an existing actor resource account, never an independent ammo count.
The guard-owned supply process uses the common container transfer operation and
whole-container confirmation. Its selected/prepared/completed/cancelled/aborted
states retain exact role, owner, source and actor declarations across hydration.

The shared ranged family retains a complete CROSSBOW order, observed firing lane,
prepared shot, profile and weapon/ammunition preimage. Existing UAE owns every
approach or retreat. Native reload and aiming occupy the exact permitted actor;
vanilla Arrow owns subsequent collision and damage. The actor emission receipt,
arrow debit and weapon wear use the common native operation journal. Projectile
flight is calibrated vanilla persistence, not a new canonical process: a crash
can lose an unsaved transient projectile; absence never authorizes replay,
refund or a fabricated hit. COLD performs production and logistics, no combat.

Canonical evidence covers real COLD supply, interrupted acquisition, exact owner/body
permissions, prepared-shot recovery, and all three real station transforms with
input consumption and duplicate-receipt rejection. Native boundary checks cover
vanilla arrow collision/damage, one arrow/one wear, ally/cover refusal and actual
registry durability. The common physical journal now tests durable ammunition
load/abort and emitted/cancelled shot outcomes through file recovery.

Whole-settlement full-pack carriers were executed on the retained r33 world.
`live-crossbow-equipment-recovery` confirmed 32 actual arrows on the same guard
after recovering an interrupted native transfer. `live-crossbow-support-fire`
confirmed retreat and emission. `live-crossbow-reload-and-exact-shot` confirmed
31 retained arrows after restart, a prepared shot, then30 arrows. Its complete
combat trace records that guard's vanilla arrow dealing 4.5 damage to the player;
weapon wear changes 1 → 2. The linked frames were reviewed; the preparation frame
has a sword guard partly occluding the shooter, so this is targeted native/M2
mechanism evidence, not full player-comprehension/M3 acceptance. No whole native
manufacturing, balance or long-duration mixed-force claim follows from those
checks. Exact identities, failures repaired and remaining gates are in
[the delivery receipt](frontier-v3-crossbow-delivery-20261107.md).
