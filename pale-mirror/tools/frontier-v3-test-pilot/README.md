# Frontier v3 test pilot

This tool proves a normal player's causal effect on Frontier v3. It is not a
simulation control plane: it sends ordinary client packets and read-only
`/pale_mirror v3 inspect` commands only.

## Profiles and isolation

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

| Gate | When | Evidence |
| --- | --- | --- |
| Fast | each small edit | `npm test` and focused JUnit tests |
| Minecraft boundary | changed executor, client packet, persistence or physical observation | relevant GameTest server |
| Live flow | changed one causal flow | one matching isolated scenario |
| Milestone/commit | critical Frontier code | repository full critical Gradle gate, then the relevant visible scenario; full-pack visual only when its compatibility/art is in scope |

The repository guardrails still require the full critical Gradle gate before a
commit touching canonical/materialization/test-harness code. The matrix avoids
running unrelated visual or third-party-pack suites on every local edit; it
does not weaken that final gate.


For a source checkout separated from its current companion pack, select that
pack explicitly with `FRONTIER_V3_PILOT_GRAYBOX_DATAPACK_DIRECTORY`. The isolated
runner passes the directory to world preparation, checks the installed dimension
against it and records its SHA-256, generator and biome ruleset in the manifest.
Recovery must retain the same dimension configuration. An older neighbouring
checkout may contain a vanilla-flat fixture pack: that does not prove the current
agricultural generator, genesis structures or source provenance.
