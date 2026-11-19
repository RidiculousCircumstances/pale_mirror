# Twelve-settlement natural world

Accepted result: one reproducible geographic world with twelve settlements and
roughly the old graybox's 350 residents; ordinary economic production, recruitment
and trade; hive disabled. Try wider seed140 first. This is a direct assignment;
the broader paused migration goal is unchanged. No automatic push.

## Dependency map before implementation

- `NaturalTerrainSearch` samples a supplied generator/seed, ranks biome, dry land,
  gentle connected ground and water proximity. Reports are pre-feature hints,
  never building admission or land grants. The existing worker is bounded and
  cancellable. Run it in an isolated packaged process, not MAIN.
- `NaturalWorldProfile` embeds two positions/names/styles and fixed preparation
  data in Java. Move these to packaged world-description data; the resolved
  immutable ruleset and existing content digest remain recovery authority.
  No dynamic mutable ruleset registry or alternate save store is needed.
- `NaturalPreparationAreas` only accepts two towns and draws one survey corridor.
  `NaturalSettlementConnectivity` only proves that pair. Both must consume the
  same declared connected network. A corridor supplies knowledge, not an
  artificial built road or permission to ship. Native exact walking proof and
  complete building/ingress admission remain mandatory.
- `FrontierV3NaturalGenesis` owns selected native generation, post-feature survey,
  ordinary `FrontierBootstrapper` preflight, initial fabric and its manifest.
  It must not retain a whole-world scan or manufacture fit, resources or routes.
- Current global survey bound4096 tiles cannot contain12 disjoint192-radius
  patches (7500 tiles before corridors). Current MAIN survey is9.4MiB and its
  manifest13MiB. Derive the finite selected-area budget and inspect retained
  memory/serialization boundaries before changing capacity; this is not a reason
  to remove limits, load all towns HOT or duplicate terrain per resident.
- Bootstrap already enumerates declared settlements and produces20–40 residents
  each with real authored buildings. Independent owner registration, local stock,
  economic staffing, navigation and finance must be audited for hidden pair
  assumptions; stock inputs remain explicit and finite. No assigned professions,
  deliveries or perpetual resource injections.

## Verification and evidence

First complete the connected description/network/generation path and meaningful
negative checks (disconnected network, unavailable corridor, unsuitable plot,
bounded survey and mismatched recovery). Retain existing unchanged gameplay
evidence. Measure geography generation separately from steady COLD, then one and
multiple HOT towns, combat with economy, and matched stop/recovery. Compare real
work progress and queue ages as well as tick/CPU/GC/RAM; TPS alone is insufficient.
Do not replay every unchanged supply chain or build a mass seed-search platform.

MAIN remains code052bc3e5f during preparation. A task terrain query on MAIN was
cancelled after a user lag report; the later clarification accepts search load,
but further searches remain isolated. The40s after-cancel JFR and thread dump are
in `build/main-lag-20261119/`; a short post-cancel tick query was3.4ms average,
P95=8ms, P99=14ms. Earlier lag predates that search, so no
exclusive attribution is established. No speculative gameplay fix was made.

`5613afdc2` exposes the existing `pale_mirror terrain` branch outside the
resident-owned `v3` gate. Focused command check, Java style and packaged JAR pass
in `build/natural-twelve-20261119/search-command-check.log` (11s). Search runtime
uses that packaged artifact with PM owner execution disabled, loopback ports
25595/25596, heap1–4GiB, cgroup high5/max6GiB and CPU quota200%. It shares no
mutable class directories with the checkout or canonical DB with MAIN.

Status: dependency map established; world-data/network implementation and actual
site selection in progress. No twelve-town performance or deployment claim yet.

Source checkpoint: world description/network admission and native chunk-window
implementation are connected. All selected local boundary cases pass except the
pre-existing fixed r38 hash assertion in NaturalWorldProfileTest. The exact
unchanged deployed052 JAR independently prints20eea466...fa878, the same as the
candidate, rather than that test's82324e96...9205. The assertion is untouched.
Logs: geography-check.log; descriptor2/network2/connectivity1/profile3 plus
architecture10 and native-genesis unit5 passed, main/pilot compile and style
passed. This is not native chunk-window or twelve-town evidence yet.

Native retention analysis used actual MC1.21.1 ServerChunkCache/DistanceManager/
ChunkMap dependency sources: UNKNOWN tickets need at least two purge turns;
chunk-cache tick(false) processes native tasks/unload without gameplay tick.
The pre-admission64-column window waits for its own columns to unload using the
existing stored-terrain owner;30s bounds a failed drain, not per-call CPU time.
Generation finishes all selected areas before the final post-feature survey.
Forest history is checked against that exact final survey rather than requiring
all tree chunks concurrently loaded. Fabric full preflight, write, postimage and
attachment phases use the same windows; the final flushed save before applied
remains. Global finite ceilings are16ktiles/16mruns/128MiBasset/192MiBmanifest;
the selected description separately bounds the actual prepared union. Native
verification and measured encoded size/peak loaded chunks remain required.
