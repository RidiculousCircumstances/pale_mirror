# Natural terrain search and captured facts

These tools prepare geography. They grant no production, route, land or trade
orders and do not establish completed natural-settlement integration.

`pale_mirror terrain ...` exposes the same search/capture owner before a resident
simulation exists. Use the actual noise dimension; the pack's Overworld may be
flat while `pale_mirror:frontier_graybox` uses natural noise. Run sustained searches
in an isolated packaged server with resident execution disabled, rather than
competing with players on MAIN.

`select-natural-world.py --reports REPORT... --output PROPOSAL.properties`
combines reports from one exact generator context into a finite connected site
proposal. It retains source-report hashes and rejects mixed seeds/configurations,
duplicate sites and a disconnected selection. `--maximum-connection` declares
the intended neighbourhood distance, not an executable route. The packaged
properties contain placements/styles, seed, survey limits and connection links.
`NaturalWorldDescription` loads these as immutable profile data; exact native
building and local ingress admission is still required at fresh genesis. The selector
prefers a compact distance-connected proposal; this does not promise a walking
network. A description may declare separate groups or no survey links. World
startup does not require pedestrian connectivity between settlements. Individual
transport operations must still prove their actual routes before admission.

With operator permission4, from the intended noise dimension:

```
execute in minecraft:overworld run pale_mirror v3 terrain source
execute in minecraft:overworld run pale_mirror v3 terrain search 140 0 0
pale_mirror v3 terrain status
pale_mirror v3 terrain cancel
```

There is one cancellable background query per server and no waiting queue.
Each query constructs a fresh generator/RandomState for the supplied seed,
not the currently generated world's chunks. Its initial policy searches an
8×8km window using finite biome/column budgets. Native interpolation row reuse
is query-local and bounded to four rows. Independent native-column agreement
checks must pass before a report is written. Unsupported generators, exhausted
budgets, missing biome candidates and cancellation remain visible.

JSON reports under `debug/pale-mirror/terrain-search` bind seed, origin, policy,
generator codec and a SHA256 of loaded generation resources, actual mod files
and config. They explicitly describe generator density before surface features,
structures and physical observation. Sampled connected components are estimates;
they are not cultivable block counts or a building/route admission certificate.
At64retained reports the operator must archive old results before another query.

Capture a chunk that is already loaded in the actual selected world:

```
execute in minecraft:overworld run pale_mirror v3 terrain capture draft_name 224 144
```

The last arguments are chunk coordinates. This command refuses an unloaded
chunk; it never requests generation or loading. It writes a bounded checksummed
terrain asset and source-session header under `debug/pale-mirror/terrain-drafts`.
It reads full columns through the existing native shape adapter. Contextual or
unsupported collision is retained as UNKNOWN, not air. A draft cannot silently
mix different seeds/dimensions/JVM sessions or replace an existing tile.

`SurveyedTerrainCodec` is also the schema353 bootstrap-header representation.
It retains complete bounded RLE columns and explicit source-state/collision facts,
including multiple independent support levels. Outside captured coverage, support
and collision are UNKNOWN. Current owned observation and physical-delta fences
still supersede pristine facts. An asset is a historical snapshot and is never
permission to repair or overwrite player changes.

Worldgen preparation may generate selected bounded areas through its own named
genesis owner. A diagnostic, capture command or acceptance fixture may not acquire
chunk tickets to manufacture read-only evidence. Ordinary economy/navigation and
physical ownership remain with their existing PM owners.

## Preview a declared settlement before chunk generation

On an isolated full-pack server with the same generator/dimension, run:

```
execute in pale_mirror:frontier_graybox run pale_mirror terrain forecast frontier-v3-natural-twelve-r42 1
pale_mirror terrain status
```

The existing single search worker also owns this command; `terrain cancel`
stops sampling or layout evaluation. Resident execution need not be enabled.
The report under `debug/pale-mirror/terrain-search/` includes the seed, generator
fingerprint, ruleset digest, retained height grid and sea level, requested content,
placed building contours/facings, approximate earthwork and public paving.

Default preparation radius192 with step16 uses625 native density-column probes,
then interpolates between them. The sea floor remains known support; water above it stays unsafe for pedestrians. `FIT_ESTIMATE` and `NO_FIT_ESTIMATE` are both
advisory: sub-grid cliffs, vegetation, caves and later features are unknown.
Neither result replaces the exact post-feature building and resident-ingress
checks, or the route checks of individual journeys. This command creates no chunks, land, residents,
orders or native blocks and never changes the world-description coordinates.
