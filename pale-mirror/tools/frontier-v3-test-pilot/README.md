# Frontier v3 test pilot

This tool proves a normal player's causal effect on Frontier v3. It is not a
simulation control plane: it sends ordinary client packets and read-only
`/pale_mirror v3 inspect` queries. Explicit operator prerequisites arrange player
inputs separately from the subsequent gameplay assertions.

## Native combat controller

`scenarios/live-native-crossbow-position-continuation.json` checks the supplied
Northwatch crossbow guard after the ordinary equipment setup. Its read-only
fixture requires `resident:2-4` to be a healthy, nourished CROSSBOW guard with
32 arrows and no earlier shot. One ordinary player hit must be followed by
motion of that exact body away from contact, a real shot with weapon wear, and
release of the response after the player leaves. A fixture mismatch is not a
combat failure. This scenario does not use the melee progress oracle or infer
projectile hits from another defender's damage; retain the ordinary combat
capture for the exact shooter's emission and ammunition accounting. Its
`rangedProgress` review counts displacement only within a single combat movement
issued after that player's hit, on the same physical body and owner, before the
first confirmed emission. Knockback and an older patrol leg cannot satisfy it.
The review reports first-emission time; passing progress does not accept latency.

`src/run-native-combat-controller.mjs` connects the pinned, unmodified
`mineflayer-pvp@1.3.2` combat policy to the existing VibeCraft NeoForge client
bridge. It opens no additional Minecraft connection. The full-pack client owns
mod networking, entity identities, collision, reach, cooldown and attacks.
The policy's follow goal becomes local forward input; the adapter does not
provide obstacle navigation, block breaking, equipment management or shields.

Build `tools/vibecraft/client-mod` and inject its JAR through the existing
`tools/vibecraft/native-smoke.init.gradle`, with `VIBECRAFT_NATIVE_COMBAT=true`.
Prepare a fresh native build identity after changing the injected JAR/config.
Run the normal native pilot with `scenarios/live-native-combat-controller.json`,
then run this companion against that same disposable pilot:

```sh
VIBECRAFT_CLIENT_TOKEN='<local bridge token>' node \
  tools/frontier-v3-test-pilot/src/run-native-combat-controller.mjs \
  --player=pmnativebot4 --target-uuid='<physicalAdmission.entityUuid>' \
  --duration-ms=4000 --output=build/native-combat/controller.jsonl
```

Get the target UUID from a fresh actor diagnostic. Use a fresh pilot identity
for each fight: hostility and damage persist. The companion requires the exact
pilot in survival and an acknowledged active server combat trace, then binds
one target and dimension. It records observations, input and acknowledgements;
success requires accepted attacks and observed target damage. Correlate them
with the complete server trace and pilot manifest. An attack packet alone is
not proof of damage or retaliation. The scenario asserts terminal security
release; existing responsive guard scenarios retain their retaliation checks.

The bridge requires `allowAiControl`, `allowCombatControl` and a token. One
WebSocket connection owns a session. Stale/repeated input is rejected; input
expires after 300 ms without renewal. Disconnect, a changed connection/world,
missing target, a menu, health floors or the bounded duration retire control.
No NPC teleport, item grant or canonical repair is available through this API.
Stop the task client after the check and remove its temporary operator grant.

Check the actor's current duty and clinical state: `guardMethod: MELEE` alone
does not mean it is currently serving as a guard. A patient retaining that
method is a different fixture. Controller failure, an invalid fixture and a
product response failure remain distinct.

When authorized test setup needs equipment, use
`scenarios/live-native-combat-equipment-setup.json`: an ordinary creative test
player contributes two swords, a crossbow, 32 arrows and 16 bandages to the
registered settlement depot through normal inventory clicks. This changes test
stock deliberately; retain its manifest and verify the resulting appointments
and current duty before the fight. Choose a received free floor cell beside a
container for `visit`, rather than teleporting into its solid block.

## Profiles and isolation

`scenarios/live-owned-body-birth.json` and `live-owned-body-recovery.json`
are the two ordinary-server segments for persistent resident body adoption.
Use a fresh packaged server with seed139 and `frontier-v3-textiles-terrain-r32`,
PostgreSQL persistence, and the full-pack client. Do not use the isolated runner's
fixture bootstrap for this claim. The first segment naturally loads Leon Moss's
home, checks the new owner's first body incarnation, then delivers one ordinary
empty-hand player hit and requires both native and owner health19. Stop the
server process normally after that client exits, retain the same JAR/world/DB,
start a fresh server process, and run the recovery segment. It requires the same
body UUID/epoch at health19 and another real hit reaching18. Retain the process
exit/start evidence and both manifests together; either client manifest alone
does not prove process recovery. These checks establish physical observation and
continuation, not voluntary work, guard response, COLD handoff or load capacity.

The retained economy observation is split into
`retained-hot-cold-economy-soak.json` and
`retained-hot-cold-economy-soak-followup.json`. Run the follow-up on the same
retained world, not a newly created fixture. Together they request 120,000 COLD
ticks in bounded 6,000-tick portions, with ordinary-time HOT visits between them.
The split preserves the runner's wall-time ceiling and the server's per-request
advance bound; it does not enlarge either limit. These scenarios observe retained
conflicts and linked frames, not continuous economic solvency or every production
completion. A resumed partial run must retain its earlier receipt and be reported
as a continuation, not a fresh full pass.

`runFrontierV3PilotClient` is the default **lite** profile: NeoForge and the
current Pale Mirror source, with no installed modpack. It must connect to
`runFrontierV3PilotServer`, which has the same minimal dependency set. The
server receives an explicit seed, a per-run level name and a generated
offline-mode operator identity for the declared pilot. A run never shares its
world directory with the deployment server or another scenario.

An isolated scenario may additionally declare a `server.profile` of
`settlement-assault`, `defender-equipment`, `defender-equipment-return`, `engineering-equipment`, `hive-growth`, `hive-mobilization`, `hive-nutrient-transfer`,
`hot-scout-patrol-recovery`, `health-quarantine`,
`resident-transit` or `route-maintenance-cold-source-fairness`. These fail-closed development fixtures are available
only to the named disposable pilot runner. `hive-growth` stops the real
twelve-settlement schedule at a durable exact-biomass receipt, so an ordinary
visit to the owned chest must cause the named organ, bioform and infection
advance. `health-quarantine` begins with a contaminated infirmary and requires the
ordinary first strategic review to create the exact exposure and quarantine
facts. `hive-nutrient-transfer` prepares two absent hive STORE endpoints: a real
`hive-mobilization` begins with exactly one already selected waking group but
no released cocoon or HOT body; an ordinary visit must open the four owned
cocoons, including its exact Overseer controller, admit the same four IDs
together and keep them through a restart.
`hive-nutrient-transfer` prepares two absent hive STORE endpoints: a real
exact stack must leave one loaded chest, cross the retained COLD corridor, then
enter the other loaded chest after recovery. `resident-transit` begins with one genuine displaced resident, a bounded
reserved-bed corridor and no HOT body; an ordinary visit must materialize and
advance that same journey. `settlement-assault` stops at a real Scout-rooted COLD battle: a visit must admit only its exact cargo-free attackers and defenders. `defender-equipment` retains an approaching real assault and one exact depot sword, but no issue intent, active chest or resident body; an ordinary visit must make the normal surface, ambient-actor and equipment executors complete the hand-off. `defender-equipment-return` begins only with that same exact resident-held sword after a resolved assault; a visit must make the normal executors return it to one named free active-depot slot. `route-maintenance-cold-source-fairness` retains two independent PM-owned route losses: the first source is intentionally COLD, while the second already has its exact cargo and team. An ordinary visit may repair only the loaded second target; it must leave the first pending without force-loading or inventing provenance. The normal `world` profile remains the default. No profile gives the pilot a canonical mutation API or force-loads chunks.

Run the checked-in isolated terminal-harvest regression on the visible `:0`
display:

```bash
DISPLAY=:0 npm run scenario:isolated -- scenarios/disposable-redwillow-harvest.json
```

The runner creates `pale-mirror-neoforge/build/runs/frontier-v3-pilot-server/<unique-world>`,
starts one local server on port `25575` (override with
`FRONTIER_V3_PILOT_PORT`), then stops and removes that exact generated world.
Set
`FRONTIER_V3_KEEP_DISPOSABLE=true` only when preserving a failed world for
diagnosis. It never resets a live/server-pack world.

The harvest regression is deliberately strict: at present it exposes a real
strategic-objective starvation defect rather than yielding a false green
result. A passing run requires the complete domain result described below.

`FRONTIER_V3_PILOT_PROFILE=pack npm run scenario -- ...` remains available for
the final full-pack compatibility and visual gate. It is deliberately not the
default loop.

## Scenario contract

All scenarios declare a server and pilot. Isolated scenarios additionally use:

```json
"isolation": { "mode": "disposable_lite", "seed": 41 }
```

Setup actions may arrange a deterministic test location. Evidence actions are
normal player actions. `wait_until_diagnostic` is useful for a stable single
canonical predicate. Do not use it to wait for a transient phase such as
`READY` when testing an end-to-end operation.

`wait_until_harvest_result` waits for all three terminal facts together:

- the named physical intent is `CONFIRMED`;
- the confirmation retains its immutable receipt and names the exact 64-wheat
  identity; the stack may subsequently be consumed by ordinary production;
- the named site entered its next `GROWING` epoch.

This is the pattern for future domain waits: model the player-meaningful result,
not one internal waypoint.

`/pale_mirror v3 inspect intent <id>` adds `physicalReadiness` for a pending
resource-site harvest. It reports loaded field/depot chunks, canonical depot
surface state, exact owned chest presence, mature-block match and output-slot
emptiness. It reads the naturally loaded world only; it does not load chunks,
write blocks, change WAL or repair a mismatch.

`inspect_client_chunks` captures client-local evidence at the current camera pose:
`{"type":"inspect_client_chunks","id":"fixed-view","radius":7}`. Radius0..7
bounds the square to225 chunks. The receipt includes received chunk membership,
nonempty section build flags, surface samples and pose/fog/radius. It never turns
the camera, requests terrain or schedules mesh work. Correlate it with native
`first_visibility` and actual frames: a built-section flag alone does not prove
that terrain was drawn, and outer chunks can legitimately be outside view.

## Evidence and gates

Resident inspection uses an empty-hand ordinary entity interaction; Town Hall
inspection uses an empty-hand ordinary click on an owned building block.
`disposable-resident-townhall-cards.json` captures both contextual cards.
The negotiated `player_context_card_v2` channel is needed on the client;
resident names require fresh snapshot schema263 and remain durable profile data.
Camera/entity actions may select `nameContains` from an explicit read-only
diagnostic: `actor/name`, `scene/primaryActorName`, or `site/workerPresentation`.
They must not search for retired profession labels. Motion evidence still binds
to the exact actor's admitted entity UUID, not its potentially duplicate name.

Each scenario emits a manifest and a sibling `*.pmv3.jsonl`. JSONL contains
only PMV3 records such as `run_started`, `action_started`,
`diagnostic_received`, `action_completed`, `frame_captured` and `run_finished`.
Every evidence action has a stable `scenario:<run-id>:<step>` correlation ID.
Third-party Forge/modpack warnings are intentionally not copied into this
stream.

For a new combat damage assertion, capture the actual player packet health with
`wait_until_player_health` and `captureAs`, then use `belowFrom` with that label.
An absolute ceiling can already be true for a wounded returning pilot. `belowFrom`
requires strictly lower health in this run; `minimumFrom` instead verifies that
an escape caused no further loss. Both fail without their current-run baseline.
`live-pekko-guard-response.json` uses this distinction on the current live world
without assigning residents or changing their health, stock or clocks.

Use the cheapest sufficient gate while iterating:

To diagnose one existing native test without running its entire batch, use
`:pale-mirror-neoforge:runFrontierV3SceneGameTestServer`
with `-PfrontierV3GameTestSlice=body-lifetime` and, for example,
`-PfrontierV3GameTestName=scheduledresidentbirthadmitsitsownfirstminecraftbody`.
The exact name must select one test in the chosen slice; an unknown name fails.
This explicit diagnostic run also logs the original exception stack, which
Vanilla's default reporter omits. It uses the same test and disposable native
runner. A passing named test proves that case, not its batch or ordinary startup.

| Gate | When | Evidence |
| --- | --- | --- |
| Fast | affected logic while iterating | relevant Node or focused JUnit checks |
| Minecraft boundary | changed executor, client packet, persistence or physical observation | relevant GameTest server |
| Live flow | changed one causal flow | one matching isolated scenario |
| Milestone/release | relevant integration milestone | applicable full critical Gradle gate and causal scenario; full-pack visual when compatibility/art is in scope |

The canonical engineering protocol governs gate selection and evidence reuse.
A private checkpoint uses focused checks of the changed boundary; it does not
establish milestone or release acceptance.


For a source checkout separated from its current companion pack, select that
pack explicitly with `FRONTIER_V3_PILOT_GRAYBOX_DATAPACK_DIRECTORY`. The isolated
runner passes the directory to world preparation, checks the installed dimension
against it and records its SHA-256, generator and biome ruleset in the manifest.
Recovery must retain the same dimension configuration. An older neighbouring
checkout may contain a vanilla-flat fixture pack: that does not prove the current
agricultural generator, genesis structures or source provenance.


## Repeatable live simulation setup

`src/run-live-simulation-setup.mjs` runs an existing checked-in declarative
scenario against the explicitly selected live disposable server. Copy
`fixtures/live-simulation-target.example.json` to an ignored local target file
and supply absolute paths to the runtime, exact prepared native client, pack
repository and local baseline store. Client/server artifact hashes must match.
For the installed Far Frontier server, also prepare the **full pack** client
with `fixtures/northwatch-access/mods.init.gradle`. Point
`FRONTIER_V3_AUTHORED_MODS_DIRECTORY` at the runtime's `mods` directory, and
set `FRONTIER_V3_NATIVE_PACK_CLIENT_DIRECTORY`,
`FRONTIER_V3_NATIVE_PACK_SERVER_DIRECTORY` and `FRONTIER_V3_NATIVE_PACK_JAVA`
to the pinned pack inputs and Java launcher. If the case uses the combat bridge,
include `tools/vibecraft/native-smoke.init.gradle` in the same preparation.
Run `src/prepare-native-build.mjs --output=build/<fresh-identity>.json` with
`FRONTIER_V3_GRADLE` pointing to a Gradle wrapper that passes those init scripts.
The minimal client can have the correct Pale Mirror JAR and still be rejected
by the server for missing mod channels.

The runner uses one existing native pilot at 20 FPS, grants a fresh temporary
operator, verifies removal, and retains separate preparation/action receipts.
It never writes canonical state or world files.

```bash
node tools/frontier-v3-test-pilot/src/run-live-simulation-setup.mjs \
  --target=build/live-simulation/target.json \
  --scenario=tools/frontier-v3-test-pilot/scenarios/live-native-combat-equipment-setup.json \
  --output=build/live-simulation/armed-setup-001 \
  --capture=armed-basis-001
```

The equipment scenario contributes actual swords, arrows and bandages through
ordinary player/container actions. Staffing remains economic/canonical work.
For a stocked economy basis, use `scenarios/live-native-economic-input-setup.json`
in the same command. Its first managed click can reacquire a released store;
the scenario verifies custody before adding the remaining inputs. Use the
subsequent owner diagnostics to distinguish accepted stock from completed work.
A `nativeCombat` declaration composes the ready policy and native pilot, requires
both to succeed, and checks exact current activity, clinical role, health and
entity UUID before connection. `--combat-actor=resident:2-22` explicitly binds
that template's exact actor identity; it does not select or alter an NPC.
An active server trace must be acknowledged by the scenario before attacks.
The generic controller scenario proves native input/damage, not every stronger
retaliation, navigation or HOT/COLD claim. Use the matching semantic assertions.
If the bridge explicitly rejects an expired observation, the controller can
refresh the same active session twice consecutively. It makes a new decision
from a fresh tick. A repeated sequence, lost session or uncertain delivery
still fails the run.

Optional `--capture` calls the **pack-owned**
`scripts/frontier-v3-simulation-baseline.py` after client/permission cleanup.
It normally stops and saves the server, captures the whole opaque world
(native data and canonical journals together), then verifies fresh startup.
Capture, verification and restore pin artifacts/configuration and hash every
world file. Never combine a native save from one point with another WAL.
A baseline currently restores only to the same artifact/configuration; prepare
a new basis after a verified gameplay update. Baselines do not promise identical
future scheduling or replace behavioral evidence.

Use the pack script's `verify` or `restore` with the same `--runtime`, `--source`,
`--images`, `--name` and a fresh `--report`. `restore` intentionally replaces the
selected disposable world. After a server failure, `restore --already-stopped`
requires the service, listeners and runtime JVM to be absent; it does not claim
a fresh save of the displaced failed world. Preserve evidence needed for diagnosis
before restoring. The tools share an operation lock and refuse competing owners.

Start a diagnosis from an explicit basis when it removes repeated preparation;
retain setup changes separately from the ensuing behavior. First verify that
the basis actually restores, then run the relevant HOT/COLD, intervention and
recovery scenario. A PASS setup or byte-exact restore alone proves none of those
behaviors. Failed runs remain failed and retain fresh output directories.


The checked-in `scenarios/live-native-melee-single-hit.json` isolates one
ordinary player hit to the declared on-duty guard, waits for native reply damage,
then leaves and verifies release of the threat. Run it through the same live
setup runner against an exact prepared full-pack client. Pair the combat capture
with `tools/performance/simulation-delay.jfc` when attributing latency; use the
existing bounded JFR procedure and stop the recorder/client after the case.
A successful health predicate alone does not identify the replying combatant:
correlate the exact guard UUID, strike attempt, damage source and complete trace.

Combat captures keep the latest 16 JSONL files in `debug/pale-mirror/combat`.
Before opening the next file, the sole disk worker deletes the oldest closed
capture, including files interrupted by a previous process exit. The active
writer is never evicted. Copy evidence outside this directory when it must
outlive automatic rotation.


### Exact-subject pursuit review

`live-native-melee-pursuit-continuation.json` exercises the current seed140 main
world with a declared resident (default Noel resident:2-4; `--combat-actor` may bind a fit guard).
The setup waits for the exact body to be RUNNING under a HOT lease. The first
player waypoint is eight blocks from that received native body, with current
client collision, support, a three-by-three open contact patch and line of sight;
it awaits the actual player teleport acknowledgement. Distant waypoint selection checks
64 bounded angles around the received body so a narrow street between compass rays
is eligible under the same collision, support and line-of-sight checks. A second received-body waypoint
opens another eight-block gap before the moving-player window. Ordinary movement keys
then move the player around that waypoint; the guard must actually close this new gap. The complete trace checks
positive health damage from that actor, including damage followed by ordinary
food regeneration, rather than requiring a low final health sample. Fixed coordinates proved unsuitable: a guard
can resume a distant COLD patrol during client preparation and legitimately lack
permission to chase back to the initially chosen arena. Use the exact-subject
review to reject a crowded/obstructed local fixture; a failed fixture is not itself
a diagnosis of navigation starvation.
The setup runner automatically reviews the exact-subject capture before PASS.
The server rotates its sixteen-file combat buffer automatically; a full directory
does not block the client launch. The runner copies the completed capture into
the run's evidence directory before review, preserving it outside that buffer.
The disposable player declares full native knockback resistance during setup so
residual combat motion cannot strand the terminal visit acknowledgement outside its point.
Actual native damage, ordinary movement keys and both guard approach requirements remain mandatory.
Player Resistance IV is an explicit disposable fixture aid that still permits positive damage;
NPC equipment, reach, tactical authority and damage ownership are unchanged.

After the existing setup runner, review the complete server combat capture:

```bash
node tools/frontier-v3-test-pilot/src/review-native-melee-progress.mjs   /absolute/combat-capture.jsonl resident:2-4 /absolute/progress-receipt.json
```

This read-only check requires two positive native replies from the exact attacked
actor, paired movement evidence and no outside-contact stop over3seconds. A peer's
reply cannot satisfy that actor's obligation. Use this threshold for the declared
open fixture; `SPACE_OCCUPIED` in a narrow room needs causal review of geometry
and claims, not a diagnosis of worker starvation. Incomplete/dropped captures
cannot establish acceptance. Preserve the runner receipt, capture and bounded JFR;
this check establishes neither a scale result nor full product acceptance.

## Owned guard ammunition discriminator

`live-owned-guard-ranged-supply.json` uses the existing economic guard input with
`pale_mirror.frontier_v3.pilot.ranged_guard_input=true`,
`pale_mirror.frontier_v3.pilot.economic_guard_stock=3` and the declared
`pale_mirror.frontier_v3.pilot.profile=owned-ranged-guards` profile. The existing
fixture selector resolves both worldgen and simulation to
`frontier-v3-ranged-guards-r34`; do not leave an older simulation override. The input
contains two swords, one crossbow and 64 arrows; native source creation is a test
prerequisite, while appointment, pickup and ammunition transfer use the real
owners. Recovery preserves the observed input and never refills it. This scene
checks supply, return to the actual post and saved HOT/COLD/HOT pocket retention;
it does not establish shooting or full-process crash recovery.

`live-owned-guard-ranged-combat-return.json` extends that same input with an
ordinary player attack on the supplied archer, an actual projectile emission,
withdrawal and return to a post. The attacker stays outside observation range
while that still-loaded guard searches and returns: revisiting the guard with a
hostile survival player would legitimately renew combat. Its ranged-progress review requires recorded
travel under the guard mission and a mechanical emission in world-clock time;
the runner result alone does not establish resource reconciliation. Retain the
native trace and compare actual indexed pockets and weapon damage with the
published stock/equipment outcomes. The scene does not establish crash recovery,
scale or full security acceptance.

`live-owned-guard-ranged-combat-recovery.json` is a recovery consumer, never a
fresh-world setup: first complete the ranged combat/return scene with exactly
31 carried arrows and weapon damage 1, stop with native save confirmation,
then restart the same artifact, world and PostgreSQL namespace. The consumer
checks retained mechanical history, borrowed stock, actual reconstructed pockets
and weapon condition without another attack or refill. Its player rendezvous
uses the existing received-body visit to choose a supported clear line of sight;
a fixed offset from a walking resident does not establish a visible observation. Preserve independent
native inventory/source witnesses; this quiet restart does not prove recovery
of an interrupted shot or an ambiguous native effect.

`live-owned-guard-ranged-cover-window.json` declares two finite weapons (one sword,
one crossbow). Its setup-only `bind_combat_actor` reads the complete current home
roster, inspects every candidate and requires exactly one matching supplied,
ON_DUTY archer. It binds that actor once throughout the client script, assertions
and ranged review; `subjectBinding` retains the roster and observed readiness.
There is no wait for a patrolling guard to stop at a post: current duty, supplied
resources and the received-body rendezvous establish the focused prerequisites.
An unread candidate cannot establish uniqueness; ambiguity/truncation fails
visibly. Selection never appoints, equips or replaces a resident.

The focused `exercise_ranged_cover` action captures the actual native attempt and
preparation start, then chooses a reachable, supported ordinary door position
whose actual `DoorBlock.getStateForPlacement` collision shape intersects the
received shooter-to-player ray and whose opened shape clears it. The predictor
uses the same click point, surrounding blocks and player facing as the ordinary
placement. Vanilla transmits that chosen rotation before the use packet; neither
hinge nor world blocks are forced. It scans four real player orientations rather
than requiring both hypothetical hinges to clear a diagonal ray. It uses ordinary placement/use packets, requires a
fresh blocked-lane observation with the same reload clock and unspent resources,
opens that exact door with prediction acknowledgement, then requires the same
attempt APPLIED with 31 arrows and weapon damage 1. A changed attempt/clock/body
fails; the action never retries on a successor. `interventions` retains each
correlated stage. This scene proves a cover intervention, not interrupted-shot
recovery or the whole migration. The standalone economic appointment/supply story
remains separate evidence.

The cover scene ends after its paired resource closures. Patrol return belongs
to `live-owned-guard-ranged-combat-return.json`; its player departure must preserve
the selected guard's required observation scope. A fixed withdrawal coordinate
from a different roster cannot establish that scope.

The opt-in `ResourceStockJournalIntegrationTest` runs the real production stock
owner with the installed R2DBC journal and PostgreSQL, stops the whole ActorSystem,
replays its event into a new system and checks duplicate-request idempotence.
Provide `PM_OWNER_JOURNAL_TEST_CONFIG=/absolute/disposable/persistence.conf` and run
`:pale-mirror-neoforge:test --tests '*ResourceStockJournalIntegrationTest'`.
It uses a fresh UUID namespace; it never resets another world's rows. Without the
explicit config it is skipped, which is not journal/recovery evidence. The test
checks the storage-plugin boundary; native crash/effect recovery remains separate.

Preparation, intervention and outcome are separate contracts. `failedPhase` and
last observed diagnostic data explain which condition was absent; that phase is
not an automatic product-versus-harness classification. Use minimal actual
owner/native inputs for a focused mechanism; retain full economic scenarios for
their own end-to-end claim. A bounded `position.offset` remains available for
ordinary player actions, but a guessed offset is no proof of firing geometry.

The reusable controller is `src/run-ranged-emission-crash.mjs`. It consumes the
ordinary producer client's log and the exact standalone-server launch identity:

```bash
node tools/frontier-v3-test-pilot/src/run-ranged-emission-crash.mjs \
  --runtime=/absolute/task/server \
  --source-file=/absolute/task/source.json \
  --pid-file=/absolute/task/server.pid \
  --client-log=/absolute/task/client.log \
  --client-manifest=/absolute/task/client.json \
  --database-id=FULL_64_HEX_CONTAINER_ID \
  --database-task=EXACT_PALE_MIRROR_TASK_LABEL \
  --output=/absolute/source/build/new-emission-fault.json
```

The source identity carries `run`, `world` and `source.sha256`. The PID must carry
that native run nonce and run in the declared runtime/world; PostgreSQL must have
the exact ID and `pale-mirror.task` label. Output is reserved exclusively under
this checkout's ignored build directory. Ordinary interruption unpauses the task
database; failed preparation stops the declared native server normally. Use this
instead of the normal terminal-client stop watcher for the fault producer.

Raw `getPersistentData()` markers live under `NeoForgeData`, e.g.
`NeoForgeData.pm_v3_crossbow_preparation`, `NeoForgeData.pm_v3_crossbow_emission`
and `NeoForgeData.pm_v3_operation_receipts`; `pmv3_indexed_pockets` and `HandItems`
are separate top-level serialization surfaces. The controller validates the exact
preparation owner/ordinal/start before pausing PostgreSQL. An unavailable raw
witness cannot be replaced by a canonical count. Its actual fault core was proved
by R72/R73; target admission also has a real wrong-process refusal test. The pair
proves this saved emission window, not every crash placement or lost-file case.

`live-owned-guard-ranged-unacknowledged-emission.json` is a fault producer: an
external exact-task controller pauses PostgreSQL only after the paired grants and
native preparation are observed. The existing native executor can then emit while
its canonical acknowledgement is blocked. Retain the exact actor/body/attempt,
native pocket, hand, emission and common-operation markers; save native state,
crash only the nonce-owned JVM, then resume the same task database. A transient
READY or an intentionally interrupted client is not a successful terminal test.
`live-owned-guard-ranged-emission-crash-recovery.json` consumes that SAME frozen
artifact/world/database and SAME retained actor via `bindActorIdentity`, with no
new selection or refill. It requires APPLIED history,31 native/owned arrows,
weapon damage1, closed pending operations and80 native observation ticks without
another attack. The complete producer/consumer result remains unproved until
both actual native segments and resource witnesses agree.

Before reusing a captured standalone server command after changing fixture
declarations, build `:pale-mirror-neoforge:pilotClasses`. `compilePilotJava` alone
does not update the pilot resource catalog. Place a VM profile override after the
generated VM argument file and before the Java main class; an earlier override
can be replaced by that file's default profile.

A scenario may declare a plain player prerequisite between gameplay phases with
`{"type":"command","nativeInput":true,"command":"/gamemode spectator"}`. This
uses the existing operator command transport. The bounded allowlist accepts player
gamemode, plain `/give @s namespace:item count`, and plain main-hand replacement;
it rejects other targets, item metadata and canonical mod commands. These records
arrange input conditions and are not evidence of the subsequent domain outcome.

The `live-owned-storage-egress` scenario uses the existing persistent-guard input
fixture with `economic_guard_input=true`, `economic_guard_stock=1`,
`ranged_guard_input=false`, and `storage_egress_input=true`. The last flag only
adds64 finite owned arrows to the same declared input chest; it appoints no
worker and grants no effect. With the wood-production-world profile, guard
staffing remains absent. An ordinary player break must move both the exact
weapon and all quantity fragments to their existing owners' ground custody.
The paired recovery scenario opens the same frozen runtime/world/database and
must retain the absent chest and both outcomes without refilling the fixture.
This proves that input path, not complete security or abrupt-crash recovery.

### Finite tool-renewal prerequisites

For an ordinary persistent disposable world, the exclusive opt-in
`-Dpale_mirror.frontier_v3.pilot.tool_renewal_input=true` starts home one's
existing axes at3remaining and mining picks/shovels at1remaining (maintenance
reserve, no working capacity). It removes
starting bread and adds24wheat,1coal,12iron_ingots,4cobblestone,16sticks through
ordinary eligible warehouse custody. Other initial stock/settlements remain.
It is mutually exclusive with food/guard/forestry input fixtures, supplies no
replacement tools/jobs and is excluded from the packaged mod. Use existing
activity_trace to correlate newly manufactured item identity, actor custody,
condition wear, actual domain effect and later release. Arranged materials are
prerequisites, never proof of raw-material self-supply or steady-state balance.

### Finite clinical supplies

For an isolated medical adoption check in a fresh ordinary natural world, the
existing pilot bootstrap accepts
`-Dpale_mirror.frontier_v3.pilot.clinical_input=true`. It uses the shared
`FrontierV3PilotStockInputs` preparation to add eight finite bandages to the first
settlement. Other ordinary capital remains unchanged. This setup is exclusive
with the other stock input flags and exists only in the pilot source set.
It appoints no doctor, changes no health, creates no activity and fabricates no
consumption/healing. Use ordinary native damage and the existing `hot_region`
and activity trace to inspect the ensuing economic appointment and actual care.
Treat these arranged supplies separately from textile production evidence.
`hot_region start` owns its activity trace; do not start a separate trace first.


## Ammunition self-supply input

Ordinary natural pilot worlds may select
`pale_mirror.frontier_v3.pilot.ammunition_supply_input=true` as their sole finite
stock setup. It supplies two swords, one crossbow, one magazine of 32 arrows,
32 cotton, 16 raw iron, 32 spruce logs and 32 coal through real initial storage.
Economic staffing, recipes, labour, movements, transfers and output remain
ordinary work. It proves no natural extraction merely by providing these inputs.
Use existing hot_region/activity_trace and separately declared native targets;
acknowledged `ammunition/SHOT_APPLIED` records name the actual consumed lot.
Distinguish initial magazine from manufactured reloads. No input applies to MAIN.

For an economic bulk-transport investigation, the existing finite trade input can
also take `-Dpale_mirror.frontier_v3.pilot.trade_initial_treasury=10000`. It declares
that finite opening balance for each existing settlement through the ordinary
finance owner. It changes no quote, tariff, pace, work permission, mission, route,
receipt or output and is not a production balance setting. Keep its value in the
native launch/basis receipt; omitted means the ordinary registered ruleset balance.
Use ordinary elapsed game time (including an explicitly recorded vanilla tick
sprint, if needed) to form demand. A richer initial balance alone does not imply
bulk demand or prove that economics selected a group.

The same trade input accepts `pale_mirror.frontier_v3.pilot.trade_buyer_satiety`
(0 through the registered stomach capacity). It declares each actual buyer
resident's initial stomach contents at tick0, through the household owner.
A zero value is a hungry demand basis, not a procurement order or a dispatch
override. Treasury, stock and stomach inputs must be recorded separately from
subsequent economic choice and native transfer evidence.

The same finite trade basis can enable
`pale_mirror.frontier_v3.pilot.trade_carried_input=true`: each declared human
starts with one cobblestone, spruce log, coal, raw iron, string and stick in six
explicit personal pockets. These real finite possessions reduce free carrying
space; they do not reserve a resident or select a carrier. The ordinary market,
funding, staffing and path/vehicle cost comparison still choose courier, human
cohort or pack animal. Record the occupied slots as arranged inputs separately
from actual economic choice, loading, journey and payment. Default is disabled.

### Preparing a stock deficit without a client

For an explicit operator-authorized resource deficit, use the existing resource
owner directly instead of launching the native pilot:

```text
/pale_mirror v3 prepare_stock withdraw settlement:4 container:example minecraft:bread 64
/pale_mirror v3 prepare_stock status
```

This permission-4 setup command consumes the exact unclaimed quantity in one
positively detached/never-written fixed container account. Loaded, loading,
leased, reserved or concurrently changing stock is refused. `PENDING` is not
success: inspect `status` for `APPLIED` and confirm the ordinary stock projection.
The current source-loading protocol projects the reduced contents on the next
load. The request creates no resident, meal, production output or trade outcome.
`operator-preparation/STOCK_WITHDRAWN` records the intervention in activity traces;
keep it separate from subsequent economic behavior. A player-container interaction
question still needs the native pilot. No direct database or world-file edit is used.

### Player-free prepared movement

`pale_mirror v3 prepare_walk request <resident-id> <x> <support-y> <z>`
submits one explicit operator walk through the existing personal owner.
`prepare_walk status <resident-id>` reports the request/admitted phase. Only a
free actor or ordinary PRESENCE can admit it; active work, meals, hunger, threats
and pending handoffs still prevent admission. Economic priority membership alone
does not block this prepared scenario. It has a finite12000tick walking window
and releases on actual arrival, concrete need, threat, handoff or expiry. Ordinary
leisure selection/cooldowns remain unchanged. It does not grant movement, supply
a path or acknowledge arrival. Requests are bounded/ephemeral; the admitted
operator purpose and goal use existing persistence across restart. A completed
request can be replaced after its job ends.

Prepare a free/fed actor and a suitable public contact, observe actual WALKING
admission, then use existing `hot_region` and activity tracing to test movement.
Prefer a joint baseline when it provides those conditions. Supplying this goal
proves navigation/owner execution, not autonomous selection of that destination.
For a mixed route, only a walking prefix is retained as a hint when it actually
reaches the semantic goal; swimming is never encoded as a pedestrian path.
