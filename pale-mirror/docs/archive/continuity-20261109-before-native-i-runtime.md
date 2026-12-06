# Active continuity — 2026-11-09

ACTIVE goal: implement/verify/deploy natural-world first vertical. Main alone;
no subagents; no budget. User asked push first then work. Canonical AGENTS/protocol
and docs/work-orders/PM-NATURAL-WORLD-20261109.md apply. Goal NOT complete.

Initial push DONE: IMPL526commits through0375cad25, GOV124 through550b2a0f8 to
existing RidiculousCircumstances/pale_mirror. PACK no remote. No new automatic push.
IMPL /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror (Git root parent),
feat/natural-world-settlements-20261109 HEAD09e9b6903. Large OWN uncommitted WIP;
unrelated .serena retained. PACK /home/rd/proj/minecraft branch
feat/natural-world-20261109 HEADff95b23, OWN dirty docs/natural-world.md + index.toml/pack.toml (refresh/validate177 PASS); unrelated .f0v-baseline.
GOV /home/rd/proj/pm-governance main1699df83f extensive unrelated WIP: only own
ledger/order/archive and precise architecture keys; never stage whole architecture.yml.

Economy chooses production/employment/fields/trade. No supplier/buyer roles, quotas,
forced shipment/route or injected shortage for acceptance. Geography can differ;
needs/care/safety/exact commitments retain existing owners. Grain->bread this cut.
Future approved3wheat->1bread/~2bread daily meal/4x baking NOT implemented; milling later.
Full goal still requires TWO actual settlements, ordinary economically funded first
fields/specialization/food link, negative/restart/native performance+graphical proof,
scoped commits and clean verified deployment. Diagnostic placement is not release.

Pack MC1.21.1/NeoForge21.1.248/Java22; Terralith2.6.2 IY93YaEe,
Tectonic3.0.26-neoforge-21.1 vNrkxC3z, Lithostitched1.7.13 qPASucBM pinnedSHA512,
installed/checksummed/native startup verified. C2ME optional/off, FastNoise active,
Structurify retired. Rootff95b23 installer --worldgen natural merges common PM datapack
and noise/Overworld override, graybox default. Existing provider swap refuses exit2;
same provider exit0; validate.sh PASS177files; docs/natural-world.md experimental.
LIVE not updated. Earlier evidence links in archive below.

Source WIP schema354/terrain asset2: bounded immutable RLE actual3D cells/depth/climate,
full provenance; unknown/caves/contextual shapes stay unknown, current observations/
deltas supersede initial facts. Max4096tiles/4M runs unchanged. Cold layout/planning
uses actual cells, no synthetic height/stratum fallback. Capture loaded-only; genesis
alone can generate finite declared areas. r38 hash remains82324e96c1064addd97de789d731700260527ed95081cc73367ecfa9019a9205.
Experimental r39 now seed140, centers(3584,2368),(3328,4608), both furnished max;
hives(512,512),(1536,512) still UNAPPROVED. streetExtent112, radius192/hive48/corridor32,
max2304chunks/depth8/landParcelChunks4; compiled geography1977chunks.
No authored fields/quarries/grove, no resource injection. Seven vanilla native-tree
harvest profiles, but non-oak work/market/recipe capability integration UNVERIFIED.

Genesis lifecycle: Level.Load before watchdog/runtime; exact source context before
writes, foreign physical region/entities/poi history refuses. Full native survey ->
bootstrap/stable baseline -> durable checksummed manifest+exact preimages -> native
writes/attachments -> save -> applied SHA receipt. Applied world never repasted.
New early preflight: compute whole budget first; generate/capture one town patch625,
run SAME FrontierBootstrapper.settlement including resident ingress, then second.
Diagnostic preflight-N assets survive refusal; never read as authority. Only then
remaining hive/corridor; recapture ALL (neighbour features) before final full bootstrap.
Native h full apply and same-artifact normal restart PASSED; first HOT visits exposed field/rack defects below. Not final acceptance.

Actual connected-paving repair now uses SettlementPavingGeometry/shared profiled
pedestrian body/sweeps on exact planned fabric/preparation/foundation +native cells.
Discard disconnected UNUSED grid proposals; mandatory entrances/frontages must join
proven component; full layout validation checks physical bidirectional connectivity.
No terrain flattening or separate navigator. Native captured d asset read-only probe
first home FIT19 at(3584,2368),(3552,2336),(3616,2336). Full ingress then exposed
same-owner earthwork/foundation conflict: FrontierGrayboxPlan now composes own
preparation/footing/fabric before strict inter-owner merge, so footing can replace
its own fill and cannot overwrite neighbours. Full probe FIT19+37 residents at
(3584,2368), /tmp/pm-native-town-full-preflight.log.

Meal fixes: ResidentMealOpportunity checks indexed bindingsAtAccount and existing
custody owner for personal/storage source; CHECKPOINTED bound pantry cannot begin
new meal (stale selection also rejects); unbound COLD still allowed. Reducer strict
custody guard retained/indexed. Source-loss forfeiture now releases exact unused
RESERVED seat before execution retires; occupied/pending seat remains refused and
forfeiture validator checks pure permission. Recovery/stale/menu/chest-loss tests pass.

Agronomy wired: FieldBalance Legacy vs SURVEYED_RAINFED complete hashed tuple;
rainfed thresholds temp200/650/1800,downfall150/600,growth1..3,yield1; dry/frost/unknown
deny, no biome-name fertility. NaturalSiteUsePlan unclaimed actual suitable crop land,
no ready fields/grants. First-field discovery from actual eligible FARM exterior port,
exact state-bound geometry/read/origin retained; admission untilled soil+facility+rights.
Removed empty-field evaluation gates, FieldSupplyCapacity provider-aware.
Native forest observation handoff needs audit (TreeCapture already queues direct
owner BEFORE runtime, do not assume absent). CONFIRMED downstream forestry gaps:
ForestryStockDemand.enabled still requires authored patches (native declares none);
ForestKnowledge.knownBy dynamic headers require authored patch radii; NativeSiteUsePlan
has only CROP areas, no native FORESTRY rights. ForestryWorkSelection requires existing
operation/grant before selecting tree; ForestryColdWork.SELECT_TREE currently updates
forest only. Need actual geography knowledge +unclaimed forest areas and prospective
exact SiteUseState.admit at safe source selection, retain current continuation rights;
no predefined supplier/title. Remaining non-oak work/market/recipes also audit.
Native mineral discovery/first excavation land admission incomplete. Existing geological
catalog supports256deposits×64exactsections; native RLE actual ore available but not
registered. ExtractionAreaPlanning still gates geology().isEmpty. No arbitrary ore
boxes or grants. Also audit LOCAL_ACCESS economic/transport path continuity before
claiming actual inter-town trade; not yet proven or diagnosed as defective.

SEARCH IMPORTANT CORRECTION: initial batch sampler aquifers-disabled approximation
is WRONG in some native columns. Search8655ac74-2e9e-4b04-bc69-b06bcfdf96c6 seed140
origin2048,4096 failed closed: parity mismatch1045,5073; NO report/result published.
ModLens actual MC1.21.1 NoiseBasedChunkGenerator.iterateNoiseColumn and Aquifer
computeSubstance confirm aquifer pressure can add solid barriers at negative density.
Current SOURCE removes approximate row sampler; exact generator.getBaseHeight
OCEAN_FLOOR_WG (no chunks), search owner still budgets/caches unique columns.
Report samplingMethod=NATIVE_OCEAN_FLOOR_WG/nativeColumnSamples. Prior18/35second
speed claim NOT current exact sampler performance. Native exact benchmark pending.
Also fixed connectivity: dry forest biome is not a gap; crop percentage independent.
Policy64coarse/12refined, max8192height/16384biome unchanged; current shortlist floors80%dry/60%gentle;
bounded assessments preserve reasons. Before sampler removal corrected biome graph
native searchc8b76685-9b46-4aa6-a56b-ccc7327c45a2 seed140 origin4096,2048 shortlisted
savanna3584,2560 (100%dry/65%agri/100%connected) and6656,-1536 highlands100/78/95.
Far second would exceed current corridor budget3135, so NOT selected.
Second3328,4608 plains was rejected by old95%dry/90%connected shortlist despite
actual complete town+ingress approval (16buildings/22residents). SOURCE shortlist
floors now80%dry/60%connected/30%agri: wider patch can contain river/forest around a
complete town. This changes only shortlist estimates; final physical approval unchanged.
Strict cliff-fragmentation negative retained; /tmp/pm-natural-riverside-search-checks.log PASS.

OWN PROBE STOPPED NORMALLY /home/rd/pm-natural-world-probe-server, user unit
pm-natural-world-probe.service invocation8c8c080887334109b74418c525b16603;
loopback25585/RCON25586, world natural-genesis-seed140-h, seed140/r39/schema354.
Current installed SHA256162d2fc7fac45c57f026b006c7eb84d934cbdb74442937a3eabfb802d1bc0c3b,
frozen IMPL build/natural-world/evidence/candidate-h.jar. SOURCE NOW HAS UNBUILT
field/rack changes after h; next candidate needs fresh world, never repaste h.
Native h applied1977chunks/2488064runs/78046structural cells; surveySHA
da4b4874337186362010bfcb2722a1b71382218799a893dee53460ef74d2198d,
appliedSHA5d66a54ae81a5c110ae91589be0b49925d96aab592af77753c9bc489e23b94df.
First Done~328s including generation,2towns59residents2sites0conflicts before stop.
Normal stop saved all; same JAR normal restart Done3.399s, no new apply, exact manifest
identity retained. native-h-{before,after}-restart.txt. Ordinary unheld runtime.
Probe authoredEnabled=false matches LIVE. Java22 JRE /home/rd/.local/share/
far-frontier/java/temurin-22.0.2+9/bin/java; JDK21 jcmd under /home/rd/.gradle/jdks/
eclipse_adoptium-21-amd64-linux.2/bin. Query node build/forestry-native/query-runtime.mjs
<probe>/server.properties '<command>'; never print password. CandidateHTTP18093 stopped;
preserve8092/8094/observatory. HTTP8092 serves PACKroot directly (/pack.toml).

g normal restart failed because FastNoise properties auto-generated date comment
changed raw config hash. h FrontierV3GenerationConfigBytes hashes effective sorted
Java Properties entries (comments/order/escapes ignored; changed options differ;
malformed refuses), other formats remain raw; prefix pm-native-generation-inputs-v2.
3unit tests + actual h restart PASS. /tmp/pm-natural-config-provenance-checks.log.

Real full-pack private Xvfb pilot completed12images, manifest
build/natural-world/visual-h/manifest.json run38f782db-9be3-4458-a49c-bc6f4efd01eb.
Checked-in tools/frontier-v3-test-pilot/scenarios/live-natural-world-layout.json;
client build/natural-world/client-pack-h, username pmnaturalaudit, port25585.
No client active. VibeCraft bridge unavailable. Eye views coherent; TWO OVERVIEWS
UNUSABLE (mostly blue/unrendered coverage); need bounded focused recapture longer
render settle/oblique camera, not claim holes without actual block evidence.
PNG paths build/frontier-v3-scenarios/live_natural_world_layout-<run>-natural-town-N-*.png.
Pilot status ok applies only current assertions; requiredConflicts2 means NOT accepted.

Actual HOT conflicts: FIELD restart on first visit, missing_cell_owner/non_neutral
for cultivation-settlement-{1,2}-1. why PHYSICAL_EFFECT/site:<id> retained evidence
native-h-{field-conflict,field-restart-why,status-after-visual}.txt. Existing ordinary
per-cell owner already adopts exact SURVEYED original-soil/crop-absent preimages;
restart dispatcher ran earlier and demanded legacy flat baseline (below soil nonair).
UNBUILT patch hands surveyed claimless sites to SAME ordinary per-cell owner;
no dispatcher writes/unchecked physical adoption. Need positive + foreign negative.
Rack sockets separately blocked: actual MineColonies updateShape joins neighbours,
rotates facing/NO_RENDER blockrackair, all variants fullcollision and independent
27-slot leaves. Existing optional rack integration already owns leaf inventory,
combined native menu maps leaf offsets; DO NOT duplicate it. UNBUILT patch normalizes
five known rack variants/four horizontal facings as same material, foreign unchanged;
AuthoredStoragePlanTest updated. Need paired-rack native test proving leaf separation.
Actual pinned MineColonies1.1.1411 bytecode /tmp/pm-native-minecolonies-rack-*.txt,
not in ModLens compile snapshot. Focused guardrails/JAR/AuthoredStoragePlanTest PASS; native field-turns24/24 + container-socket9/9 PASS, exact logs /tmp/pm-natural-{field,rack}-native.log. h stopped via RCON with all dimensions saved03:24:54+05; native-h-final-summary.txt retained.

e and f are STOPPED/all saved, NO applied manifest/towns/canonical runtime. e both
native preflights passed; final capture refused Terralith negative downfall(-0.5)
shield_clearing/steppe/valley_clearing. Actual JAR JSON confirms this native fact.
SOURCE SurfaceClimate permits signed bounded raw downfall, no clamp; agronomy still
rejects below150. Codec signed recovery/unsuitable-crop tests PASS.
f completed survey1977chunks/2488408runs/terrain03103df3a1b90cdc5f1fe608c54c68428fd8fe28ee36664a07229158e78d0e0e,
generation25d0f2d3874c2d88c9547483edd0e7428f892e6aecad4f5bea3bf006dd21bbd1.
Before initial-state construction failed FrontierRouteNetwork.footprint: widened
local route created a second lateral deck under actual paving at3524,66,2367.
SOURCE FIX: SettlementLandIndex reserves whole finished street column for prospective
route widening; route point/surface/foundation queries +construction requirements
use same reservation. Global external roads remain projected, no terrain flattening.
Full production bootstrap/initial/stable structural baseline on f actual asset now
PASSES offline:2towns/59residents/109actors,0resourceSites,132UNCLAIMED crop areas,
78046structural cells; exact snapshot recovery14871411bytes.
/tmp/pm-natural-native-full-bootstrap.log; ignored NativeBootstrapProbe.java uses
production bootstrap/initial/structural compiler+codec. NOT native materialization.
Asset prefix <probe>/natural-genesis-seed140-f/frontier-natural-genesis/survey;
now reuse read-only diagnostics to test full model before another native regeneration.
f native normal shutdown all saved02:43:24+05; first dirty physical save63.6s;
not ordinary incremental runtime save measurement. e63.5s likewise, no forced kill.

Ignored NativeResourceInventory.java bounded read-only f preflight assets: prospective
nonparcel/nonpaving soil, no route/contiguous-field grant; blocks are raw observed
ore/logs (can include native village timber, NOT proof of biological harvest rights).
Home1 soil128649/climate-suitable82148, periods{1:8542,2:32652,3:40954}; home2
soil128091/all climate-suitable, periods{1:1,2:126022,3:2068}. Raw coal ore~13.9k
blocks per patch; other ores and native logs present. Evidence /tmp/pm-natural-native-
resources-home{1,2}.log; f preflight terrain hashes145cb3e4f6b79e549eb9057d2390ef9d166db064e28e283d10c59cc89fddd442
and454f9714865d69d91ab0395dfd32bc9282387b1f6ff6b4c98630e6057aa974ca.
Actual natural contrasts exist; still NO economic/native production acceptance.
Offline ordinary engine first exposed HiveScoutPatrolProcess null support beyond
48-block surveyed hive patch. Fixed typed RouteUnavailable + existing safe refusal,
no unknown movement. Focused scout tests PASS; /tmp/pm-natural-scout-unknown-checks.log.
NativeBootstrapProbe on f realgeometry now6000ticks/1593turns/43047ms ACTIVE,4actual
sites; landreviews town1target126/selected110/planted46/reserve64 DEVELOPMENT_LIMIT,
town2target75/selected75/planted46/reserve29 DOMESTIC_RISK. No roles/orders/stocks
injected. /tmp/pm-natural-native-ordinary-cold-scout-fixed.log. Offline COLD proof,
not native HOT acceptance.

Earlier d diagnostic asset16MB/2819979runs persists; source/path details in archive.

Verification: /tmp/pm-natural-exact-columns-checks.log PASS guardrails+adapterJAR+
focused search/patch/profile/paving/layout; exact XML copied build/natural-world/
evidence/exact-columns-junit. Earlier /tmp/pm-street-meal-search-integration.log PASS31
and land-layout integration41 tests. /tmp/pm-natural-native-e-preflight-checks.log
PASS23tests+guardrails/JAR. /tmp/pm-natural-foundation-composition-checks.log broad
run exposed5 old FrontierGrayboxPlanTest failures; frozen-d comparison DONE /tmp/pm-graybox-frozen-d-baseline.log: same five exact
selected tests fail; additional unrelated discovery error from new tests/missing
new baseline API, so no aggregate baseline claim. XML copied evidence/graybox-baseline-frozen-d.
Latest /tmp/pm-natural-route-owner-checks.log PASS25tests +guardrails+adapterJAR,
XML evidence/route-owner-junit. /tmp/pm-natural-signed-climate-checks.log PASS;
XML signed-climate-junit. /tmp/pm-natural-exact-column-native.log native GameTest1/1
PASS (56 native column comparisons/2seeds incl counterexample coords/cancellation),
not full-pack search latency. PACK docs/natural-world.md now OWN modified to retract
invalid old18s interpolation speed claim; PACK no longer tracked clean.
Do not parallel Gradle builds or change sources during tests: earlier overlapping
compile caused a transient discovery classpath error, superseded by clean serial PASS.
Known meal baseline six historical failures also reproduced on frozend candidate,
XML build/natural-world/evidence/meal-baseline-frozen-d; resource-loss retained-seat
failure was real and is NOW FIXED. No full check/release aggregate green claim.

NEXT: verify exact field handoff positive/foreign-negative and rack join/leaf native
coverage. Preserve h diagnostics, fresh world for changed source. Repair HOT field
physical mismatch through existing owner, no overwrite. Recapture only bad overview
views, review all remaining eyes. Exact-column fullpack bounded benchmark pending.
Then resource geography/forestry/mining integration, ordinary economy/food exchange,
negative/restart/performance proof, baseline fixture repairs, reviewed scoped commits,
clean detached release/root publish/install. Goal remains ACTIVE.
LIVE still STOPPED from old meal-custody quarantine: /home/rd/far-frontier-server,
far-frontier-v3-live.service; northwatch-restaurant-seed139-20261108 seed139/r38/schema352,
network10. Last verified detached /home/rd/proj/pm-restaurant-release-20261108/pale-mirror
0375cad25; receipt docs/verification/northwatch-restaurant-furniture-20261108.json.
Fresh disposable world authorized. Final only verified clean detached ref via PACK.

Skills/manual/protocol already read: worldgen-performance, engine-source/ModLens,
product-review, release-verification, test-server-ops+operations-map, Serena manual.
Reuse unchanged instructions. Earlier exact history/evidence:
docs/archive/continuity-20261109-before-native-town-preflight.md and linked archives.

Latest prior ledger archive: docs/archive/continuity-20261109-before-native-h-field-rack-repair.md.

Current SOURCE additionally has UNVERIFIED native forestry integration WIP: unclaimed
surveyed forestry parcels (not trees), native review/demand schedules, seven species
work definitions, known biological trees tied to declared free parcels; prospective
SiteUseState admission at existing start/SELECT_TREE reducer, strict retained grants.
Boundary trees spanning parcels refuse; no new stocks/roles/trade orders. Existing
optional starter-equipment policy applies to selected native homes too (not a new
equipment grant rule). /tmp/pm-natural-forestry-checks.log session89375 running;
previous compile failed compound-var fixture declaration, corrected. Potential real
fresh-source defect: generation metadata survives initial building clearing; ingress
must check current loaded log preimages before admitting a fresh tree, otherwise
COLD can consume removed sources. Fix through existing ForestryObservation owner,
no world/metadata editing or biological inference from raw log blocks.
