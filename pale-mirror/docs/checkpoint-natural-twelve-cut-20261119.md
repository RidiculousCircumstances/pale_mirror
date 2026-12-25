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
  same declared survey links. A corridor supplies knowledge, not an
  artificial built road or permission to ship. Current accepted policy below
  supersedes the original all-world connectivity requirement.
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
negative checks (ambiguous network, unavailable individual journey, unsuitable plot,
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

Candidate selection: four isolated seed140 queries retained15 distinct sites;
the southern window correctly returned zero suitable candidates. A connected12
site proposal with maximum connection4096 covers14088 exact planned columns and
11 links. Reports and selection provenance remain under build/natural-twelve-20261119;
packaged seed140-twelve.properties is still a PROPOSAL until native admission.
No second seed or weakened land/building criteria were used.

The named native chunk-window check on e1acb2e94 passed1/1:65 columns spanning
two batches release their own updating/pending native custody; real gold-block
writes survive reload and game time does not advance. Native exit/root hashes
are retained in native-window-exit.json. The total native-loaded count includes
the GameTest's other regions, so3548 is not a64-column-only memory claim.

MAIN incident discovered during preparation: code052 stopped09:13UTC after a
five-second PersistentResourceStock.Change reply timeout escaped from
OwnedStockSources.advance.pending.join. It had slow native ready turns and DB
connection waits; the cause of the complete load spike is not established by
the later JFR. Earlier guard conflict is independently exact: a retained security
response preceded the guard's first mission, but advanceCurrent320 unconditionally
called missionOrder. Search already supports that no-mission predecessor.

MAIN was restored on unchanged052 using the previous valid joint point; ordinary
Done09:33:20, real service/listener/SHA/world verification PASS in
main-incident/restored-verify.log. No old data was relabelled with changed code.
The candidate retains exact immutable stock asks across lost timeout replies
through the existing Pekko ask/scheduler and chunk-load executor; canonical owner
dedup/refusal remain authoritative, no native write is retried. Confirmed peer
failure and non-timeout errors still fail visibly. The guard's common optional
mission arrival returns false before assignment or during supply work.
scale-incident-check.log PASS50s: lost reply after one actual pure state change,
peer failure, actual refusal; missing/resupplying guard mission; description
negatives; main/pilot compile, style, package/JAR. No live timeout or combat
performance improvement is claimed from those local checks alone.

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

## Advisory layout forecast and scale-memory failure

The accepted heightmap trial shares SettlementLayoutPlanner and its actual
content/plot/site/frontage geometry through SettlementLayoutTerrain. Exact
TerrainSurfacePlan callers retain their existing preparation and cache identity.
The estimated provider is query-local and produces no WorldTerrainSurvey.
`terrain forecast <ruleset> <one-based-settlement>` shares the existing single
search worker, source fingerprint, cancellation and report owner. Radius192 at
step16 takes625 native columns, then bilinearly interpolates dry ground. Reports
retain heights, contours, facings, approximate earthwork and connected streets;
both fit/no-fit outcomes are estimates requiring exact native admission.
Two connected grid/water/cancellation/content cases and existing vegetation-site
cases, compile/style/JAR checks passed in forecast-package-check.log35s.
Native generator forecast comparison remains outstanding.

R140 on packaged013 failed during generation with heap8GiB. Original evidence:
build/natural-twelve-20261119/r140/oom-incident/first-failure.log. A same-artifact
restart of this disposable interrupted genesis was diagnostic only; no recovered
gameplay or successful admission is claimed. It provided all12preflight assets
and a native heap snapshot, then was stopped. No MAIN code/world changed.
Eclipse MAT1.17.0 live_Leak_Suspects.zip identifies DedicatedServer's ordinary
ConcurrentLinkedQueue retaining3,434,384,704bytes (64.87% of sampled live heap).
Its queued TickTasks contain ServerLevel notification closures; pinned MC source
onStructureStartsAvailable schedules a server task retaining ChunkAccess.
The synchronous genesis window serviced only the separate chunk task queue.
Thus FULL-count1186 did not bound retained chunks: histogram includes26014
LevelChunks and19153 ProtoChunks. This is the evidenced primary memory root,
not the secondary unload deadline failure afterOOM.

The correction services the existing server task queue through managedBlock
between pre-admission batches and during unload. It changes neither game time
nor tick count, processes rather than drops ordinary notifications, and has the
same finite drain deadline. Active-game window callers do not bypass normal
server scheduling. The existing native save/unload case additionally queues
real chunk-retaining server notifications and checks their completion with an
unchanged clock. Actual same-description scale memory verification is pending.
MAT also finds~761MB in BuildingSpatialPlan's weak projection cache; strong
candidate-site cache keys explain retained candidates. Do not label this bounded
secondary cost an unbounded native leak or claim it fixed without evidence.


The first real generator forecasts took15.4–21.6s/site (12 reports), with8 fit
and4 false negative estimates on already preflighted coastal patches. Source
analysis found an input-model defect: the estimator treated wet sample squares
as missing ground, stopping street assembly before the shared pedestrian geometry
could remove impassable branches. Forecast v2 retains interpolated sea-floor
support and explicit sea level, with unsafe water above. A sea/ocean still fails;
a coast can retain its connected dry component. Reusing the same7500 native
height samples, all12 full building programs fit in13.9s total layout CPU/wall
(elapsed separately from original noise sampling). This is advisory comparison,
not proof of false-positive rate over rejected sites or final world admission.
Native query format v2 and its sea-level data are explicit; no old report/schema
is accepted as authoritative state. Rescore outputs retain their old source report
IDs and explicitly label no new native query.

Fresh R141 on775, same seed/description/heap8GiB: after7–8patches, live histogram
shows314LevelChunks+1368ProtoChunks versus26014+19153 in the earlier mid-generation
capture; total live heap1,612,731,360bytes versus4,254,801,144. Counts are samples,
not identical-timing benchmarks. Retained native chunks no longer accumulate
across old windows; actual server queue service addresses the demonstrated root.
R141 is stopped as diagnostic/preparation evidence; no economic adoption claimed.

Before final capture, the12 saved patches total7500tiles/9,559,567runs/55,805,389
encoded bytes. Extrapolation to14088selectedtiles is~17.96mruns/~105MB (100MiB) asset.
The previous16.78m run cap was inconsistent with this selected-area size despite
its128MiB byte allowance. Raise the finite global run bound to24m (25,165,824,
~96MiB compact run arrays); retain16384tile/128MiBasset/192MiBmanifest bounds.
This changes capacity admission, not terrain, residents, patches or walking
criteria. A fresh candidate world is required; do not relabel R141's artifact.

R142's exact local preflight passed all12settlements/330residents. At8704/14088
columns it exposed an introduced drain-completion race: generation8704 logged
16:20:35.320 and the notification failure16:20:35.345, only25ms into a30s wait.
managedBlock had observed an empty queue, but a concurrent producer posted before
the caller's second pending-count read. That read incorrectly fabricated timeout.
The correction retains the predicate's actual exit reason. Only an observed
expired deadline fails; later callbacks remain ordinary work for the next window.
One deterministic late-producer/late-consumer case verifies that neither can
change an already observed exit reason; main/pilot compilation, style and packaged
JAR checks pass in startup-drain-race-check.log15s. No timeout was enlarged and
no notification was dropped. R142neverstarteditsowner/economicruntime; MAIN052
remains unchanged. Fresh R143 is required for the corrected packaged candidate.

## Accepted correction: connectivity is local to journeys

R143 completed all14088 native columns and the final18,751,890-run post-feature
survey without OOM. All12 building/ingress preflights passed (199 buildings,
330 residents). The global connectivity admission then refused startup before
fabric/owner creation. Read-only reconstruction of the saved exact survey proved
links6–7 and8–12; nine others returned UNKNOWN_GEOMETRY with
NO_CONNECTED_KNOWN_REGION_PATH. These results do not prove physical impossibility:
known survey corridors can omit possible detours. Evidence remains in
build/natural-twelve-20261119/r143/connections-analysis.log.

The user accepted that all settlements need not form one pedestrian network.
Genesis now admits independent settlements without an all-links walking gate.
Description validation accepts isolated groups and empty explicit links, while
still rejecting duplicate/absent endpoints and unbounded survey selections.
No implicit two-town corridor is synthesized. The optional read-only
NaturalSettlementConnectivity audit remains available to explicitly prove links.
Individual owned trade/group transport planners retain their actual route,
contact and return checks; no unavailable journey receives cargo or completion.
The compact distance-connected selection remains a placement preference, not a
world validity or walking guarantee. Site/layout/resource-access checks remain.

Next fresh candidate must establish actual12-owner economic progress, then
bounded HOT/combat and paired recovery before MAIN adoption; R143 is not an
accepted economic world and is not reused after the code change.

Focused description/isolated-survey cases (3) and the existing unknown-seam
walking-refusal case (1) pass; main compilation, Java style and packaged JAR
verification pass in optional-connectivity-check.log (55s). This is component
evidence; fresh12-town economics/HOT/recovery remain unproved.


## R144 forest capacity and offline full-genesis proof

R144/e288 passed all12 sites, all14088 generated columns and the final survey,
then stopped before manifest/owners at the old16384-tree forest capture bound.
The adjacent ForestState4096-region bound was also insufficient for this exact
world. Read-only inspection of stopped region files with nbtlib2.0.4 retained
27348 raw candidates/267343 logs/6672 occupied regions; these are upper bounds
before post-feature, fabric and overlap filtering, not admitted timber.

A shared SimulationCapacity.MAX_SPATIAL_REGIONS=16384 now supplies both terrain
and forest storage bounds. Forest initialization retains finite aggregate caps
65536trees/1048576logs; per-region256trees, per-tree4096logs, terrain128MiB and
manifest192MiB bounds remain. No candidate is clipped or silently omitted to
satisfy a budget. Existing exact-state/fabric selection is factored unchanged
into retained(), used by both native capture and saved-input diagnosis.

CheckNaturalGenesis.java (ignored build diagnostic) reconstructs the exact saved
R144 survey and native feature declarations, calls production retained() and
unambiguous(), then production FrontierV3NaturalGenesis.encode/decode with all
518271 real fabric preimages. Result:26416trees,6543 owning regions,254578logs.
Manifest136167680bytes (129.86MiB), encode1717ms/decode5205ms; exact forest,
preimages and bootstrap digest restored. The existing log cap was NOT proved
exceeded after filtering; it was near capacity. The two proved failures were
tree count and regional storage. Raw source/history and output remain under
build/natural-twelve-20261119/r144/{native-forest-counts.json,native-trees.jsonl,
full-genesis-roundtrip.log}; no chunks, canonical owners or native world files
were mutated by this offline diagnosis.

The focused unambiguous-overlap case and a20000-tree/6667-region no-truncation
case pass, compilation/style/package checks pass in forest-capacity-check.log29s.
The full manifest roundtrip above checks actual strict codecs before spending
another fresh native campaign. R144 has no accepted economic runtime or initial
canonical checkpoint; all observers were stopped after its JVM exited.


## R145 native placement callback and reduced survey coverage

R145/016 completed all12 plots, all14088 native columns and the forest manifest:
518255fabric cells/136159262bytes, prepared18:39:15local (13:39UTC). It passed
complete native fabric preflight, then failed at ordinary Level.setBlock during
fabric-apply: CarvedPumpkinBlock.onPlace searched for a golem and dereferenced
BlockInWorld.getState()==null at an unloaded neighbouring chunk. This is native
placement gameplay during initial structure assembly, not another capacity/OOM
failure. Crash/evidence remain under r145/runtime/crash-reports and logs.
No economic owner runtime started. The prematurely armed JFR is partial because
the JVM exited; no COLD profile is claimed.

ActualMC1.21.1/Neo21.1.248 sources show UPDATE_KNOWN_SHAPE does not suppress
LevelChunk.onPlace. Natural genesis now uses NeoForge captureBlockSnapshots only
around each exact initial cell mutation, discards only that transient capture,
restores the flag in finally, and runs markAndNotifyBlock for normal
state/POI/client bookkeeping with the same known-shape flags. Native chunk
heightmaps/light/block-entity creation still run. Ordinary block placement is
unchanged; this scope is initial-manifest application only, not another journal.
The named native initialFabricRetainsGolemShapedDecorationsWithoutPlacementGameplay
case passes1/1required in433ms (total32s): both carved-pumpkin and jack-o-lantern
iron-T decorations remain intact/no new golem; capture state/list are restored;
subsequent ordinary placement still consumes its iron-T and creates a golem.
Compile/style PASS8s. Evidence fabric-callback-native.log and compilelog.

Following the accepted optional-connectivity policy, seed140-twelve.properties
now retains all12 original sites but only survey links6–7 and8–12, previously
proved in R143. These remain knowledge proposals, not road/trade grants or fresh
world walking certificates. The finite union falls14088→9060 native columns;
local192-radius preflight and per-operation journey checks are unchanged. The
original11-link selection evidence is retained as historical proposal provenance.
No lazy on-demand geography mechanism was implemented or claimed. A fresh world
on the new artifact is still required; R145 is not reused after code changes.

## R146 completed geography, owner startup acknowledgement failure

R146/b8b built all12sites/199buildings/330residents, generated9060columns,
retained11,882,867survey runs and applied the full genesis manifest. Minecraft
reported Done at14:25:50UTC. At14:26:09 OpenSecurity exceeded its10-second ask;
only88/330residents had recovered at the next observation. ActorSystem shutdown
preceded the subsequent pool-closed errors. No sustained COLD/HOT acceptance is
claimed. The stopped R146 world is retained as diagnosis input, not reused on a
changed artifact. Cgroup peak10.14GiB/high7131/noOOM shows startup reclamation;
the120-second startup/failure JFR is not a steady330-resident CPU measurement.

The resource directory formerly acknowledged Open only after equipment discovery,
recovery and construction of its complete address catalogue. That variable-duration
work is now represented by catalogueReady; Open acknowledges only the directory
header. The host waits for catalogue completion before wiring native consumers
or exposing diagnostic/equipment/body-resource bindings. Stop/failure before
publication completes that wait exceptionally. The short ask deadline remains10s;
no repeated Open or cancellation assumption is introduced.

The existing Pekko persistence recovery permit gate now defaults to the configured
R2DBC connection-factory max-size (4 in this installation), rather than queuing50
recoveries through4connections. Installation overrides remain authoritative.
No extra database pool, dispatcher, persistence implementation or thread is added.

The ignored CheckOwnerCatalogue diagnostic decodes the real R146 manifest and
starts actual ResidentOwners/SecurityOwners using their real108equipment and
12stock genesis inputs against an isolated PostgreSQL schema with the same pool
configuration. OpenACK1.122s precedes catalogue readiness; all342actor handles
(330residents+12transport animals),12home and12stock-owner addresses recovered
in4.139s. A separate ordinary Stop before readiness fails the partial catalogue
future instead of exposing it or hanging. Evidence:
build/natural-twelve-20261119/catalogue-probe/{probe.log,stop-before-ready.log}.
This is owner-start/failure component evidence, not Minecraft economics, HOT,
combat or joint checkpoint recovery acceptance.

## Chunky/C2ME preparation cut

The accepted next change replaces serial per-column getChunk waits with Chunky
1.4.23 and selects C2ME NeoForge0.4.0-alpha.0.124 CPU/DFC acceleration. Native math
in that C2ME build is compiled forJava25; the server remainsJava22 and disables
native math. No OpenCL, new generator or additional PM worker pool is introduced.
The pack owns mod pins/configuration and installer defaults; PM compileOnly calls
the pinned Chunky API, never shades it. Dev/runtime checks receive the sameChunky.

Natural preparation now runs at LOWEST ServerStarting, after Chunky's NORMAL
initialization and before ServerStarted/resident admission/gameplay. Chunky owns
actual GenerationTasks on its scheduler and uses a finite custom shape/loop
iterator for the exact selected columns. PM retains64-column native windows,
submits their asynchronous requests together and validates actual FULL chunks
before native readers/writers. Temporary UUID tickets pin only that window;
existing native saves and observed unload remain required. The outer initial
world preparation barrier remains; per-settlement lazy admission is a separate
architecture change, not claimed here.

Exact Chunky1.4.23 code exposes two important seams: finish events precede the
last in-flight callback, and task errors otherwise count as progress. The adapter
waits for enumeration plus atomic final count and observes exceptions in the
returned chain before Chunky's counter callback. On abort it stops/interupts only
its runner and drains its tracked per-column continuations, spanning a negative
isGenerated answer through the following async load. Active or paused saved
same-dimension tasks are refused; completed task state may be replaced by the
next ordinary task. No global scheduler cancellation or foreign ticket release.
Startup services both server and chunk task queues without a world tick.

Chunky saves task progress beneath config/chunky/tasks. That derived operational
state is excluded from generation provenance; actual config/chunky/config.json
and all other effective generation inputs remain included. Otherwise normal
preparation would invalidate its own generation fingerprint on restart.

The existing native65-column save/write/queued-callback/unload/reload case now
uses real Chunky GenerationTasks first and checks refusal without replacing an
existing task. All1required nativecasePASS3.380s (generationwindow2.500s), with
unchanged gameplay time and actual persisted gold blocks after reload. This
flat component case is not a natural-world throughput comparison or C2ME proof.
Focused generation-config coverage (including new saved-progress exclusion),
compile/style/package checks PASS15s. Source inputs/evidence under
build/chunky-c2me-20261119/; actual fresh natural-world result follows separately.

### R148 startup watchdog and cooperative bootstrap correction

R148/802 actually enabled C2ME/Chunky and generated successive625-column patches
in10.717/7.712/7.603s versus81.760/68.287/67.933s onR147. These are component
observations, not a completed-world speedup. At15:30:30UTC the ordinary60-second
watchdog stopped it inside terrain capture. DedicatedServer starts its watchdog
BEFORE firing ServerStarting; moving the entire synchronous genesis there was
therefore invalid despite faster per-chunk work. The world never reached owner
startup or accepted COLD. Crash input remains under r148/runtime/crash-reports.

The final lifecycle keeps the watchdog unchanged and uses one virtual coordinator
for preparation orchestration/file work. It submits bounded64-column native
windows to the ordinary server executor and awaits completion off-thread. All
block reads/writes, native callbacks, registration fingerprint capture and final
native save still run on the server thread. Pure layout/manifest work runs on the
coordinator. Normal Minecraft ticks occur BETWEEN windows; no game clock is reset
or artificially advanced. The resident host waits for prepared completion.
Player negotiation explicitly rejects entry until preparation is ready. Stop or
level unload interrupts only the pending coordinator and cancels queued submits.

A native window running inside a server task also needs managed SERVER callbacks
while releasing its columns, even after vanilla isReady. Restricting that service
to !isReady caused an actual30-second unload failure in the first asynchronous
native case. Release now services both queues within this pre-admission window;
it does not execute an extra gameplay tick. The same65-column nativecase, extended
with a real virtual-coordinator request, passes1/1required in1.678s: native saved
writes/reload survive, foreign task remains untouched, and ordinary server time
advances BETWEEN coordinator calls. Original synchronous-window time stays fixed.
Evidence async-native-window.log (failed boundary), async-native-window-fixed.log
(corrected boundary). Full fresh-world/paired-restart evidence remains separate.
