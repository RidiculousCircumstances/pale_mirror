# Active continuity — 2026-11-09

ACTIVE goal: implement/verify/deploy natural-world first vertical. Main alone;
no subagents. User asked push first, then work. No token budget. Canonical AGENTS,
protocol and docs/work-orders/PM-NATURAL-WORLD-20261109.md apply. Goal NOT complete.

Initial push DONE: IMPL526commits through0375cad25, GOV124 through550b2a0f8 to
existing RidiculousCircumstances/pale_mirror remote. PACK has no remote. No new push
authorized automatically. IMPL /home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror,
Git root parent, feat/natural-world-settlements-20261109 HEAD09e9b6903. Large OWN WIP
below; unrelated .serena retained. PACK /home/rd/proj/minecraft branch
feat/natural-world-20261109 HEADff95b23 (new installer checkpoint), tracked clean,
unrelated .f0v-baseline retained. GOV /home/rd/proj/pm-governance main1699df83f has
extensive unrelated WIP; own ledger/order/archive and precise architecture keys only.
Never stage whole dirty architecture.yml. Preserve histories/checkouts.

Economy must choose production, specialization, land and trade. No supplier/buyer
assignments, quotas, forced routes/trades or injected shortages for acceptance.
Survey geography can differ naturally; needs/care/safety and exact commitments
remain existing owners. Existing grain->bread chain this cut. Approved future
3wheat->1bread, ~2bread/daily meal,4x baking work NOT implemented; milling next slice.

Full goal still needs two actual settlements/buildings/fields/routes on real
terrain, autonomous first-field/economic specialization/food link, ordinary and
negative/restart/performance/graphical native evidence, scoped commits and clean
verified deployment. Current diagnostics are not a shipped first slice.

Pack: MC1.21.1/NeoForge21.1.248/Java22, Terralith2.6.2(IY93YaEe),
Tectonic3.0.26-neoforge-21.1(vNrkxC3z), Lithostitched1.7.13(qPASucBM), SHA512 pinned.
All installed/checksummed/native startup verified. C2ME optional/off; FastNoise active;
Structurify retired/unneeded. Root ff95b23 adds --worldgen natural, merges common
PM datapack +noise/Overworld preset override into managed pale-mirror-graybox. Graybox
default remains. Existing world generator swap refuses, dimension SHA unchanged
(actual installer exit2 /tmp/pm-natural-installer-refuses-generator-swap.json).
Same-provider update exit0 and cleans private temp staging. validate.sh PASS177files;
docs/natural-world.md explicitly experimental. LIVE not updated.

Committed09e9: bounded no-chunk generator search, actual3D survey/known-geometry
foundation. Search139 individual~96s vs batch~18s;140~17s,3912columns; independent
native parity50columns/2seeds PASS. Exact evidence/archive below. Shortlist is ONLY
an estimate: seed140 highlands(3584,2304),90%gentle, vs savanna(1024,2048),20%gentle.
Both failed exact city approval. Current search lacks a minimum gentle-component
quality filter; do not treat a ranked poor candidate as a suitable town.

Current source354/terrain asset2 WIP: immutable actual RLE collision/block facts,
per-tile depth +surface climate, complete producer/world/seed/generator provenance.
Unknown/caves/contextual shapes never become a plane/stratum. Max4096tiles/4M runs
unchanged. Actual Native2k capture is16MB/2,819,979runs (within bound). Native tile
capture only loaded chunks; production genesis alone may generate its bounded areas.
Snapshot354 restores exact terrain/plots; current observations/deltas override initial
facts. Scope/grammar/unknown/depth/climate/recovery tests PASS before later work.

WIP r39 experimental profile: seed140, above2centers, furnished max style both,
no authored field/quarry/grove. ForestryRules explicit NATIVE_TREES +7vanilla harvest
capabilities, old authored constructors/hash preserved. Initial stocks retain the
base per-town amounts for the two actual homes; absent ten homes removed.
WorldGenesisSpec declares closed provider/worksite tuple, finite preparation depth,
2hive anchors(current512,512/1536,512 still not approved), landParcelChunks(default4),
streetExtent(current112; historical72). NativePreparation radius192/hive48/corridor32,
max2304chunks/depth8; current region list2079. No safety ceiling raised.

FrontierV3WorldGenesis closed registry prepares on physical LevelEvent.Load BEFORE
watchdog/ordinary runtime; authored owner remains separate. Natural compiler binds
preparation-source before generation, rejects changed/foreign source/history, surveys,
compiles full initial structural fabric incl hive, forces checksummed bootstrap+
complete preimages BEFORE writes, attaches existing generated-structure receipts,
forces native chunks before applied receipt. Applied recovery never repastes.
Positive/partial-write/native-restart proofs NOT done. Physical history means actual
PM dimension region/entities/poi files, not global level.dat (Overworld can create it
before fresh custom Load).3adapter tests PASS manifest corruption/roundtrip, changed
partial source, Overworld-vs-custom history (/tmp/pm-natural-physical-history-checks.log).

All owned Minecraft servers are STOPPED. Probe /home/rd/pm-natural-world-probe-server,
unit pm-natural-world-probe.service inactive/MainPID0. Last d generated2079chunks,
surveyed at00:58:16+05, rejected no plot for housing-6; all dimensions SAVED00:59:30.
Preserved worlds a/b/c/d and crash evidence. a watchdog: prep was wrongly in
ServerStarted; corrected early Load. b aborted on one unknown parcel; search now
skips pending candidates while strict site compilation still refuses them. c false
freshness guard used global level.dat; corrected as above. d has NO admitted town,
NO genesis manifest/canonical runtime, only preparation context +diagnostic survey.
Never resume d as fresh source under new binary/rules.

Native diagnostic asset:
/home/rd/pm-natural-world-probe-server/natural-genesis-seed140-d/frontier-natural-genesis/
survey.terrain and survey-source.txt. Actual world frontier:graybox/seed140,
generation2fdc6f397229b0c733989df204022096c270dc6d33f04f135245401bbdc368a8,
terrain6738a12536459f3f2af9446b27df181453db47c5b5ba806bb4174d497564f0e7.
Frozen d JAR build/natural-world/evidence/candidate-d.jar (IMPL). It predates new
agronomy/street112. Installer negative/positive checks restored HOSTED OLD source352
JAR in stopped probe, so rebuild/copy a new candidate for a new exploratory world.
Loopback25585/RCON25586; credentials only properties, never print. No client/bridge.

Offline exact probe build/natural-world/NativeParcelProbe.java (ignored diagnostic,
uses actual asset and shared production settlementProgram/plan/validation).
/tmp/pm-native-parcel-candidates.log:25centers per home, street72,0approved.
/tmp/pm-native-parcel-candidates-spacious.log:street112 +early own-frontage checks,
Home1 fits building capacity but all rejected disconnected paving; Home2 mostly
no hall/depot due terrain. Full Native world regeneration not needed to diagnose
layout logic: reuse this asset as read-only evidence, never physical authority.

Latest agriculture WIP IS WIRED: FieldBalance declares Legacy vs SURVEYED_RAINFED
complete hashed owner/data tuple. Rainfed thresholds200/650/1800 temperature,
150/600downfall,1..3growth periods,yield1 per declared crop; frost/dry/unknown deny,
no biome-name/fertility fallback. NativeSiteUsePlan registers unclaimed observed
suitable land parcels, no ready fields/grants/resources. InitialSiteUsePlan closed
worksite-owner registry replaces hardwired graybox path. First-field discovery uses
actual eligible FARM exterior ports, retains exact facility in state-bound Survey;
admission preserves untilled soil +exact facility relationship, then uses existing
work/rights owners. Removed empty-field gates from cultivation/economic evaluation;
FieldSupplyCapacity consumes explicit agronomy provider. Regional cache retains
origin +geometry/read witnesses. No local available area skips expensive flood.

Tests /tmp/pm-natural-first-field-final-checks.log PASS before latest street112 edits:
Native first field from zero (real farm, untilled soil, exact recovery/stale-proof
negative); economic owner can evaluate undeveloped land without creating it;
dry/frozen climate denies; source tuple negatives; legacy cultivation +bootstrap
regressions. Old r38 SHA unchanged82324e96c1064addd97de789d731700260527ed95081cc73367ecfa9019a9205.
Latest /tmp/pm-natural-land-layout-integration-checks.log PASS:41focused tests/7suites, guardrails and NeoForge compile after street112/shared settlementProgram extraction. Exact JUnit copied to IMPL build/natural-world/evidence/land-layout-junit; summary land-layout-checks.json. First attempt only failed
one253-column line, wrapped and rerun. Earlier guardrails/codec/capture tests PASS;
not release aggregate. No new source/GOV commit this phase.

NEXT actual source problem: current street planner drapes an entire fixed five-wide
cross/spine on terrain. Ravines/grade changes create stranded paver islands; choosing
one of them for a plot/frontage makes full city validation fail. Do NOT flatten or
weaken connectivity checks. Build/admit a connected prospective paving component
using actual terrain +planned fabric and shared ProfiledPedestrianGeometry/body
checks; keep every admitted plot access/public entrance connected. Discard only
unused invalid decorative proposals, retain at least one valid extension front;
reject a candidate when mandatory ingress cannot join. Candidate frontage must
respect actual declared port heights, not direct terrain-Y interpolation through
walls. Current early own-frontage collision check is already added; width112 is
hashed data. Improve seed/site filtering/try other seeds if second site genuinely
cannot fit. Road algorithm needs actual3D connectivity, not another navigator.

After placement: native tree capture happened before runtime, so wire its existing
observation owner handoff; native mineral discovery/land admission remains incomplete
(initial natural site areas currently crop only). Prove funded autonomous cultivation
and food exchange without scripted roles. Existing LIVE meal source custody incident
must be fixed (opportunity admits bound nonoperational custody; reducer correctly
rejects): inspect retained evidence, use indexed bindingsAtAccount +existing custody
owner, retain strict reducer. Native scenarios/negatives/restart/JFR/visual acceptance,
reviewed source/GOV commits and clean detached release/deploy all outstanding.

LIVE remains stopped from pre-existing meal-custody failure, world preserved:
/home/rd/far-frontier-server, far-frontier-v3-live.service;
northwatch-restaurant-seed139-20261108,seed139/r38/schema352/network10.
Last verified detached source /home/rd/proj/pm-restaurant-release-20261108/pale-mirror
0375cad25; receipt docs/verification/northwatch-restaurant-furniture-20261108.json.
Java22 /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java.
Preserve HTTP8092/8094/observatory. Normal stop/save/exit before mutation; fresh
world authorized; final deployment only verified clean detached ref via root scripts.

Skills/manual/protocol already read: worldgen-performance, engine-source/ModLens,
product-review, release-verification, test-server-ops+operations-map, Serena manual.
Reuse unchanged instructions. Earlier exact pins, foundation receipts and provenance:
docs/archive/continuity-20261109-before-native-paving.md and its linked archive.
