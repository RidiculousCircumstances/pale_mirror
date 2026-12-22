# Economic observatory

Read-only browser dashboard backed by an independent Python3/SQLite collector.
The optional JVM `-Dpale_mirror.frontier_v3.economy_analytics=true` attaches a
post-publication observer. It never changes canonical state or its commit rules.

Current producer: `FrontierV3Observatory` in the independent-owner host.
One settlement's immutable owner publications are captured per admitted native tick,
roughly once per five simulation seconds. Each cut carries its own capture tick
and owner revisions. `revision` in SQLite snapshots is an **observation sequence**,
not a global world revision or transaction. Missing owner data stays unavailable.

Confirmed flows come only from accepted post-persist resource consequences:
extraction, station inputs/outputs/fuel, meals, medicine and ammunition. Repair
consumes inputs without creating a new item. Inventory deltas are never production.
Paid trade is recorded after actual payment and seller completion; partial group
orders use acquired quantity. Road provisions purchases have their own paid receipt
boundary. Policy transport estimates are not reported as paid delivery invoices.

A bounded queue of128 semantic consequences and one coalesced cut feed one
background writer. Projections, JSON and files are off the Minecraft thread;
individual-home capture shares the existing native work budget and is timed.
The spool is bounded to128 files/64MiB, with8MiB batches. Slow collection produces
explicit coverage gaps rather than simulation backpressure. Each observer session
marks its coverage start; it never replays persistence or invents old observations.

Collector imports atomic spool files, commits SQLite, then removes the file.
Receipt deduplication makes a crash between commit/delete safe. Snapshot revision
and tick remain paired. World UUID persists in that world's analytical directory;
new worlds get independent histories. If source is the server runtime, collector
follows its current `level-name` automatically. It never opens canonical saves.

Retention: detailed events30 simulation days, daily trade365 days,4096 snapshots (also128MiB total snapshot bodies),
100000 detailed sales/flows per world,8 worlds, database hard page cap1GiB.
Discarded row history narrows visible coverage. Expired batch replay is rejected
before dedup IDs expire, so retained daily aggregates cannot double. Page reuse
keeps the database high-water allocation bounded; daily rows are independently
limited by date/world and the hard storage cap. Failure/staleness is visible.
No endpoint can send game commands. UI polls5s; queries use bounded result sets.
Graphs are sampled observations, not continuous reconstruction. CSV uses the
same filters/limits; daily aggregate intervals include whole boundary days.

Local run:
```
python3 server.py --source /absolute/runtime --database /separate/path/economy.sqlite
```
For the test host, use the pack-owned `scripts/install-economy-observatory.sh`
with a verified source `tools/economy-observatory/`, separate target directory,
server runtime and private interface address. Default loopback; bind explicit
private LAN or VPN addresses for user access. Server installation and analytical service
are separate; disabling analytics leaves simulation and existing data intact.

Repeat `--bind` to expose the same read-only UI on explicit LAN and VPN addresses,
for example `--bind 192.168.0.103 --bind 100.100.78.29`. The installer preserves
every address. One process shares the database, the three collection loops and
the global eight-request limit across all listeners. All sockets must bind
before collection starts; failure rolls back previously bound sockets. A single
`--bind` retains the existing behavior; omitting it selects loopback.

Checks: `python3 -m unittest discover -s tools/economy-observatory`; NeoForge
`FrontierV3OwnerObservatoryTest` exercises current custody/confirmed-flow projection.
Actual producer/collector/recovery and the browser are checked on the deployed build.

UI follow-up: selecting filters applies immediately. Trade has intersecting seller
and buyer filters, including CSV and daily aggregates. Every table supports column
sorting; monetary columns use raw numeric values. Tables have independent bounded
scroll areas and sticky headers; refresh preserves scroll and chosen sort.

The Performance tab reads `/api/performance`, backed by one background loop calling
the existing `pale_mirror v3 inspect performance` diagnostic over loopback RCON
once per 10 seconds (3-second total response bound, 64 KiB response cap). Credentials
stay local in server.properties; HTTP accepts no command or endpoint parameter.
No browser-triggered game requests, additional Java ticking or new telemetry owner.
This optional read-only poll uses existing bounded diagnostic producers. RCON being
disabled/unreachable produces explicit unavailable/stale metrics, independently of
economic collection. The collector retains up to 360 performance samples in memory;
restart clears this short history. A process-instance, server counter or world change clears
it. Missing samples never become zero-valued queue or latency measurements.
Displayed tick duration is the complete measured Minecraft tick, excluding idle
waiting. Observed tick frequency uses complete-tick counter deltas/wall intervals and is unavailable
on the first sample or across a failed poll, not inferred from processing duration.

The Map tab draws an interactive X/Z schematic with pan, zoom, hover details and
pinned selection. Settlement positions, stocks and finances are from the latest
snapshot; trade arrows aggregate paid receipts for the selected period/resource/
town. They are commercial connections, not Minecraft roads. Active caravan
markers are member-position centroids, not a designated leader. Selecting a group
shows its members and current retained journey. Incoming, returning and preparing
stages remain distinct; a retained route or cargo declaration is not delivery.

Map projection uses the existing off-thread immutable-cut export. HOT positions
are last confirmed canonical observations; COLD uses its current retained timed
route at the cut tick. Human and pack members share the actual body-owner directory. No chunk load, native entity lookup, route
request, new game polling or browser-driven simulation query. Route export samples
at most128 points including endpoints per group, and at most256 active missions;
truncation is explicit. Simplified lines are never executable paths. The UI
preserves viewport/selection across5-second refreshes and does not animate missing
updates. Snapshot freshness/gaps still apply. The period filter changes trade
arrows, not the current positions. Old snapshots without spatial fields display
unavailable instead of invented coordinates. No CDN or new browser dependency.

Coordinate labels are a pixel overlay on the visible viewport edges, independent
of world bounds, pan/zoom and SVG aspect-ratio letterboxing. The bottom separator
resizes map height (drag, arrow keys, Home/End); size survives data refresh and tab
changes. Expand fills the browser window while retaining the details panel;
Collapse or Escape returns to the normal page. These controls are local UI only.

Player map overlay: an independent in-memory collector reads the fixed `inspect
players` diagnostic every2seconds over the same bounded loopback RCON transport.
`/api/players` serves that cache; browser requests never issue game commands.
The native adapter observes only the online player list on the server thread
(up to32players), exact X/Y/Z, dimension and yaw. It loads no chunks, computes no
routes and records no player history or canonical state. World identity comes from the current persistent host namespace; player lookup
loads no canonical files on ticks.
The map accepts only the selected analytical world UUID and its map dimension;
players in other dimensions are counted separately. Missing/stale/failed samples
remove markers rather than extrapolating or retaining disconnected-player ghosts.
The blue direction marker has hover/click details, a player selector, a layer
toggle and a centering button. Position refresh preserves the chosen viewport.
This server-only diagnostic/UI update requires no Minecraft client update.

Terrain forecast is integrated into the Map tab. Biomes / heights / schematic
switches retain the settlement and caravan overlays. The relief checkbox adds
slope shading; moving the pointer over terrain shows biome ID, approximate base
height and sampling spacing. This is explicitly a generator forecast before
features, buildings and player changes, not a rendering of observed blocks.

The optional observatory owns one low-priority `PM-TerrainAtlas` worker. It clones
the actual dimension generator with its seed/registries and reuses the native
column sampler. It never requests, generates, loads or retains Minecraft chunks.
Each16×16-cell tile samples25 shared-edge base-height vertices, interpolates
relief, then samples256 biomes at interpolated surface heights. Small rivers,
peaks and biome boundaries can be missed at a coarse scale. Detail steps are
32/64/128/256/512/1024 blocks. The browser chooses a bounded viewport up to36tiles
and refines at zoom; this is a preview, never placement or navigation authority.

`/api/terrain` admits only generator-preview demand for the selected live world.
It writes one atomic coalesced viewport request to that world's `terrain-atlas/`;
no RCON or simulation command is sent. The background worker validates the exact
world and generation fingerprint, admits at most128 queued tiles, and computes
one at a time with idle spacing. Cache:512 disk tiles (each protocol-bounded64KiB),
128 browser entries. Recently served tiles are retained by file LRU. The manifest
exposes heartbeat, failures, pending/completed/cache counters, height probes and
actual tile timings. Stale/foreign-world results remain unavailable. Changing
artifact/world starts a fresh cache; the same-artifact restart reuses deterministic
tiles. This feature uses standard JDK scheduling, filesystem exchange and Canvas;
no new simulation owner, chunk ticket, mapping dependency or scheduler is added.

BlueMap remains an optional later view for detailed already-generated terrain;
it is not installed. See https://bluemap.bluecolored.de/wiki/getting-started/Installation.html .

Capture the published food plans with `python3 food_balance.py DB --capture WORLD > plans.json`.
Run `python3 food_balance.py DB --compare plans.json` against the same observer session.
Each settlement has its own decision tick and horizon. The comparison counts actual goods and paid
transactions from that tick, flags gaps or expired detail, and calculates differences only for a
complete window. The source-only scenario keeps currently usable tools, surveyed resources and
workplaces. Continued harvest after replanting and repeated settled food sales need observations
across multiple cycles. Sales appear on both counterparties' rows.

## Offline owner journal balance

`OwnerJournalReplay.java` consumes a read-only capture of station, resource,
logistics and settlement-economy owners. Compile it with the matching Frontier
runtime classpath and run it on the workstation. The capture directory contains
`opening-snapshots.tsv`, `events.tsv` (owner ID, sequence, timestamp, hex payload)
and `coverage.jsonl` (initial per-owner cursor and observed world tick). Provide
panel JSONL with observation revision and tick; the optional independent closing
capture contains `snapshots.tsv` and `events.tsv` through the endpoint cursor.
The replay checks the persisted sequence of each owner, retains uncertainty at
cross-owner timestamp boundaries, and emits physical postings, boundary holdings
and sampled station readiness. It makes no game requests and writes no owner
state. A closing snapshot acquired independently of the replay is required for a
checked conservation result.

Run `python3 flow_ledger.py REPLAY_DIRECTORY --branch BRANCH --out RESULT.json`
to deduplicate accepted effects and reconcile the balances by custody, material
and economic owner. Unknown owner coverage or unclassified effects are explicit.

`MaterialProgrammeProjection.java` reads explicitly selected accepted plan IDs
from an existing journal (for example `settlement:7=43901`). It projects the
already validated material witness, not a new schedule. Use
`python3 chain_view.py PROGRAMMES.jsonl --item minecraft:bread --budget 32768 --out CHAINS.jsonl`
for a bounded backwards traversal. Producer/arrival bindings that are missing
stay uncertain, and a budget-limited traversal supplies a resumable cursor.

`python3 depletion_timeline.py PROGRAMMES.jsonl --out GAPS.jsonl` evaluates the
first unsupported material use under current facts and a distinct speculative
arrival scenario. A failed selected programme does not exclude alternatives.
`python3 constraint_report.py STATIONS.jsonl START END --native EVENTS.jsonl --out REPORT.json`
reports non-overlapping known intervals of simultaneous station restrictions.
Exact confirmed stock-operation identities may refine timestamp brackets;
unsupported time remains unknown. Readiness is sampled at the documented
assumed worker speed and is not a receipt of Start.
