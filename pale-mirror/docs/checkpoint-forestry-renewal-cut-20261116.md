# Owned forestry tool renewal cut

Direct user authorization2026-11-16: close wood/fuel -> smelting -> replacement axe
-> actual forestry pickup/use, COLD and HOT. Then pick/shovel as following scope;
no hive/repair/trade/compatibility work or automatic push. Prior hoe COLD chain
proved R49; that does not prove supplier-tool renewal.

Static connected map before edits: finite native trees/land -> ForestryOwnerState
sources -> OwnedForestryEquipmentDemand -> FrontierV3OwnedManufacturing ->
OwnedProductionDemand / shared EquipmentStockProjection + SupplyPlanner -> raw
shortfalls -> mining/wood; production request -> generic production/station ->
exact StationEquipmentOrigin -> EquipmentSourceAccess -> owned forestry worker
reservation -> common cold/hot equipment owner -> tree work -> ToolUse + finite
resource children -> source depletion/cargo/depot. Existing ColdHeld source gate
already fixed777d; no new inventory/lease/planner/executor needed.

Concrete mismatch: demand min(missingLogs,knownLogs) says1wear is enough while
native work requires a whole tree's remaining wear. EquipmentDemand.usableWear
only checks ability/grade and remaining-reserve, ignoring its operation's minimum
wear. Multiple weak axes may count as usable concurrent workers although none
can start the batch. Fix shared operational serviceability and derive forestry
wear from a finite prefix of whole admitted harvestable trees, matching native
ID order and actual parallel worker count. Do not declare arbitrary spare axes
or synthetic renewable forest quantities. Cost/material choice stays shared.

Existing EquipmentRenewalForecast is aggregate legacy financial reserve input,
not an independent-owner executor; don't bring aggregate state back. This cut
uses existing shared demand/supply primitives. Retained forestry route preparation
has older status polling; don't claim it fixed or change it speculatively. If
native new-tool route fails, classify its actual gate with existing tracer.

Native setup will expose worn finite starting axes (not generated replacements,
ore/ingots, manufacturing orders or worker assignments), preserve the existing
finite food starter basis, fresh geographic world+DB. Observe exact new axe ID
through pickup, real wear/tree effects and return; HOT evidence requires work
while its semantic work window is active. Stop/saved proof before any source or
build change, no game/client JVM left while editing.

Read-only reviewer found second reachable boundary: three6-logtrees/need13/two
axes usable10+8. Minimum6 alone still sums18, but after two trees remainder4+2
cannot execute third. Actual demand+coverage regression fails before fix
forestry-batch-remainder-before.log. Shared usableWear now credits only whole
operations (remaining rounded down to its required operation wear). Largest
selected forestry batch is a conservative common service requirement; varied
batch sizes can leave uncredited fragments, not invented usable work. No packing
solver/new stock manager. Three forestry boundary tests +two owned manufacturing
checks PASS forestry-renewal-final-check2.log. Mainpilot/stylearchitecture/jar/
nativeprep PASS; prior final check stopped on long fixture log line, wrapped only.

Opt-in pilot fixture composes existing finite food inputs factory and wears only
existinghome-one2starteraxes32remaining each (ironreserve1→31usable). No new tool,
metal, jobs, worker or growth shortcut. Runtime logs actualday/workwindow for
later HOT scheduling. Added one existing ActivityTrace forestry-effect point
AFTERpersisted/adopted ChildApplied with per-log output/position/HOT-COLD; unlike
cargo total this quantity is the actual cut. No new tracing transport/state.

First native discriminator is COLD newaxe manufacturing→pickup→treeeffect/wear
→return in ordinary fresh geographic world. Keep that COLD receipt before HOT;
choose HOT target and WORK window from actual resulting state rather than repeat
R48's FREE-only window. COLD native and HOT adoption remain UNPROVED until traces.

## R50 found continuing-capital gap; not accepted as completed renewal

Fresh85a4c949d/worldforestry-r50-natural-seed140-20261116/DBr50,
namespacefd2ce461-d81d-40ed-89fe-3b1522a5f4c6. Fixtureactual2wornaxes32,
24wheat4coal/nojobs/metals/replacements. TraceRECORDING15:43:41capture947acd65.
Atstage1axesremaining24/27;stage2remaining5/16;stage5remaining5/1. No axe recipe
in retained source-selection demand snapshots while wood inventory backed fuel.
Immediate missingLogs-only demand vanished even though productive tools were
wearing out. Native+static finding, not a successful axe-renewal acceptance.
Explicit observer stop then rate20ack/traceclose/native stop. Finalcapture9cddcf73
19397events/complete/0errorslossgaps; allSaved15:50:02/quiescedpending0/JVM0.
All8roots rehashed unchanged BEFOREedit, stopped-reorder-gap.json. Earlierclosed
stages remain archived; finalrawtrace retained. No HOT performed.

Correction: separate immediate timber deficit from continuing-industry capital.
Actual published residents' bread reserve target + installed fuel-burning bakery
establish continuing wood/fuel need; not a fabricated manufacturing order.
Known remaining harvestable trees still bound demand. With timber covered,
maintain executable batch capacity for actual workers; during needed extraction,
retain one next batch per worker after the funded current queue. This is wear
capacity derived from tree size/workers, not one arbitrary spare axe per worker.
Healthy durable tools can cover both; no work/known-source/continuing consumption
means no idle capital demand. Shared recipe/material/source/assignment owners
still decide execution. No unconditional infinite forest, metal or tool creation.

New counterexample enters actual demand+coverage: covered timber with last axe
below fullbatch cannot hide lost productive capacity; last6usable axe/current
6-logtree triggers missingWear6 while missingUnits0; a12usable axe covers work
and retained capacity without ordering a spare item. Four forestry boundary tests
+twoOwnedProductionDemand cases PASS forestry-continuing-capital-check.log;
mainpilot/stylearchitecture/jar/nativeprep PASS. All read callers changed, no old
API overload/compatibility. R51native COLD+laterHOT remain next proof boundaries.

## R51: prepared iron sources lost to unrelated mining progress

Runtime01860be, freshworldforestry-r51-natural-seed140-20261116,
DBpm_forestry_natural_r51_20261116, namespace80c1ade7-bbb5-45fb-bbcf-fddf32ebfc0e.
Early economic axe request atinput48644/15:57:14.271 while initial axes retained
10/15wear in stage2. Continuing-capital fix therefore exposed actual demand before
exhaustion, but did not complete renewal.27individuallycompletecaptures343050events,
no manufactured axe. One rawiron/ingot; iron source proposals prepared atinputs
153264/299458/424077/710962/921352 without subsequent source admission. Coal
sources did advance. Do not infer iron candidate starvation: iron plans existed.
Native allSaved16:14:28.696/quiescedpending0at.934, both owned services inactive,
8compiledrootsunchanged afterstop/beforeedit. Retainedadoption-gap.json.

Connected static map: NativeMineralProspects/NativeMiningBlueprint + retained
pedestrian preparation -> FrontierV3OwnedMining prepared result guard ->
PersistentExtraction.Offer -> ExtractionOwnerState.Offered -> independent land
owner -> LandAnswered -> source capture -> actual work. Two overbroad invalidators:
main compared entire source-map identity (changed by SourceCaptured/ChildApplied),
actor required global revision (also changed by independent worker progress).
Both discarded expensive valid preparation rather than allowing a new face.

Fix: compare immutable admitted source declarations (IDs/layouts/origins) on
main and actor admission. The actor stamps the persisted Offered event with its
current revision after semantic validation. Source addition/extension invalidates
preparation because candidates and next IDs depend on it; ordinary depletion,
load/capture and worker state on another source do not. Exact extension
predecessor, pending proposal, ownership, world, source budget, field layout,
land grants and subsequent physical capture/work checks remain. No revision
relaxation for persisted events, schema migration, new planner or resource grants.
An actor refusal still triggers a fresh selection; ordinary unrelated revision
changes no longer cause that refusal. Existing ActivityTrace gains one
mining-admission decision with acceptance or concrete invalidation reason.

Regression enters the exact state.offer factory used by the actor, roundtrips
its event/snapshot, and proves a shifted new face survives old-source capture
and depletion while preserving them. Pending/changed declaration/duplicate ID
are rejected. Existing extension test also rejects an exact predecessor change
with unchanged declarations. Local tests are not native axe/HOT proof.

mining-admission-dependencies-check.log:6ExtractionOwnerSource+4ForestryRenewal
counterexamples PASS, main/pilot compilation, Java style, architecture, JAR and
native preparation PASS. Full shared guardrails retain known unrelated deleted
SceneExecutor debt; this is a scoped check, not full-green readiness.

## R52: actual remaining field invalidator

Fresh07bc5b700/worldforestry-r52-natural-seed140-20261116/DBr52,
namespace4ef45299-bc3e-41d2-b1f5-2c7f40b436bd. The first coal source accepted.
Prepared iron candidate32 then explicitly discarded FIELD_LAYOUTS_CHANGED at
owner revision63(prepared63): not an actor revision race in this instance.
Stopped early after this discriminator instead of repeating a known rejection.
7completecaptures107071events inclstopped-final; field-admission-gap.json.
Observerstopped/rate20ack/traceclosed, allSaved16:36:54.477/quiescedpending0at.684,
JVM0 and all8compiledrootsunchanged beforeedit. No axe or HOT proof.

Static field dependency: NativeMiningBlueprint.compile reads PUBLIC permission
from DevelopmentGroundKnowledge; LandUseExclusions projects managed crop/soil/
irrigation into protected columns. Prepared route to the entrance uses ordinary
pedestrian navigation, not this development exclusion. Main admission now uses
NativeMiningBlueprint.avoidsFields: compare current managed field columns with
existing ExtractionLandProtection.developmentColumns of the selected layout
(cuts, access surfaces, fixed blocks, retained substrate). A far-away field
change cannot invalidate an opening; actual overlap still produces explicit
FIELD_COLUMN_CONFLICT. Existing land admission and work/body/collision/preimage
checks remain. The selection's field snapshot stays immutable; no main-thread
recompile, synchronous route search or new field authority.

Counterexample enters that actual admission predicate: remote new field allowed,
field above underground source rejected, irrigation above entrance rejected.
This preserves the existing whole-column protection even at different heights.
The discarded R52 plan's footprint was not retained; do not retrospectively
assert it did not intersect. R53 distinguishes actual overlap from overbroad
map comparison through the new admission reason and subsequent source adoption.

mining-field-footprint-check.log:7ExtractionOwnerSource checks PASS including
current-field admission and unchanged exact-predecessor cases; main/pilot,
style/architecture, JAR and native environment preparation PASS.

## R53 result and selection-progress correction

Sameff894afca R53 resumed unchanged at20TPS.31completecaptures9855events,
no new axe or rawiron.1coal11dirt7cobble,2grainharvest+1plant; existinghoe
188->190damage. Two Offer receipts accepted1432/prepared1403,1435/prepared1434;
actual sourcecount7->8, so these are not two completed new source admissions.
Two miners directly inspected in COLD travel reached depot on their reported
arrival schedule. UNOBSERVED review mode while travelling was not a deadlock.
Native allSaved17:28:23.893/quiescedpending0at.971/JVM0;8compiledrootsrehashed
unchanged before any edit. Retained real-time-final-analysis.json/31captures.

Source-selection trace exposed >1000 terminal route rejection counter, chiefly
NO_CONNECTED_KNOWN_REGION_PATH; this is not a CPU-time measurement or a count
of independent searches because trace snapshots may repeat. Chronologically
sorted records establish two actual samecandidate departure resets75->0 and
100->0. JSONL export order alone is not chronology. The exact changing geometry
writer was not traced; do not invent it. User accepts fixing this and then
integrating suppliers' picks/shovels, with a short arranged use setup where
appropriate instead of waiting through unrelated resource production.

Connected changed path: owned manufacturing immutable shortage -> existing
NeoForge Preparation -> OwnedMiningSourceSelection -> NativeMiningBlueprint +
KnownPedestrianRouteKnowledge/plannedBetween -> existing captureStep/read-phase
retirement/native wait index -> main current source/field guards -> independent
PersistentExtraction/land -> source capture/work. Model owns pure selection;
NeoForge retains capture, clock, trace and publication. No second planner,
executor, actor, persistence protocol or resource authority is introduced.

Three changes: (1) completed negative routes continue in the existing128-unit
cooperative slice instead of forcing another host round trip; an actual await
still publishes its exact route dependency. (2) Known forbidden/blocked target
entrances are rejected before trying the other facility origins; this uses
geometry facts, not parsing diagnostic reason strings. (3) Search retains its
immutable image and cursor. Only a selected positive is recompiled against the
current blueprint and its route rechecked against current navigation. A changed
selected entrance/layout withdraws the advice; remote changes do not rewind old
origins. Current source declarations/field-column guard, actor exact pending/
predecessor/land checks and actual source/work validation remain. A negative
complete selection is ordinary next-review advice, not timeless proof of absence.

The actual selector moved out of the adapter into the model to exercise these
boundaries with a controlled route-result port. Tests use adjacent-edge route
receipts and real source compilation: ready failure followed by ready success
finishes without another host pass; a remote observation preserves the selected
origin but still checks its current route; changed selected entrance cannot
borrow the old positive. They do not prove actual pedestrian movement.
mining-selection-progress-check3.log:3selector+7sourcechecks, shared native
preparation-retirement regression, main/pilot compilation, style, architecture,
JAR/nativeprep PASS. Earlier attempts exposed missing geometry imports and an
invalid two-point test-route hop; corrected test input, no production relaxation.
No measured native speedup or new-axe/HOT acceptance claim yet.

## R54 discriminator: serial acquisition still dominated

Freshbd4cbfdcf/namespacebbc9ede7-828d-4006-9f68-fdcc8711802a. Warmup60kticks,
then20TPS. The initial coal offer accepted, but iron-origin scans still advanced
roughly100terminalorigins/minute because each unresolved request was acquired
alone. Stopped the probe early once this was clear; no sufficient native speedup
or iron/newaxe/HOT acceptance claim.8completecaptures25847events, savedstopped-final,
serial-route-gap.json. Native allSaved18:42:39.128/quiescedpending0at.373/JVM0;
all8compiledrootsunchanged before next edit.

The existing PedestrianPreparationWaitIndex already wakes a retained caller on
ANY matching delivered result. Selection now keeps at most4pending origin
indices over that same shared planner. It tries ready alternatives within the
same cooperative budget, and registers their pending dependencies only if no
ready origin was selected. A selected result never waits for an unused pending
alternative. No new scheduler/thread/route authority. Known terminal failures
retire their completed read phase as before. Source/target changes still withdraw
advice; global geometry refresh recompiles the one current blueprint and keeps
its origin window if the plan is semantically unchanged. Routes are queried in
the current geometry. This supersedes the previous fixed-image description:
coherent current images and local plan comparison preserve progress, not a
permanently old navigation view. Complete negative selection is reviewed again
normally, never timeless absence authority.

mining-origin-window-check.log:4selectorcases (including pending-origin/ready-
alternative with no stray dependency),7sourcechecks, native retirement regression,
main/pilot/style/architecture/JAR/nativeprep PASS. Native timing/adoption still
requires the next scoped source probe. Current product and paused full migration
remain incomplete; do not substitute source Offer acceptance for material supply.

## R55 and completed-component reuse

Fresh99f85e3fd/namespacea7d1509e-4645-45f1-a298-ab016f2e938c also failed the
six-minute iron-Offer criterion after warmup:8completecaptures25487events,
714rejectedroutecounter, cursor12/256, pending4. selection-analysis.json.
Receipt finished18:57:17.933UTC after native saved/quiesced stop; all8compiledroots rehashed unchanged before further edits. This is
not native completion or a measured speedup. Sole scoped read-only reviewer
confirmed that terminal UNKNOWN/NO_CONNECTED_KNOWN_REGION_PATH dominates the
retained event sample; these are event counts, not unique independent searches.
No simpler dominant source-path break was found in that scoped review.

New read-only knownComponent capability exposes only already-completed immutable
PedestrianRegionCache graphs. It builds no region, reads no terrain, acquires no
search, and changes no cache capacity. Keys include exact query scope, geometry
scope and actual graph/component identity; different disconnected parts of one
chunk are not interchangeable. Cold/evicted/unversioned/certified-plane-without-
retained-graph cases simply lack this optional hint and use normal route queries.
The common live planner, detached preparation view and retained-read wrapper
forward this same cache fact; no duplicate navigation graph is introduced.

For one current opening/image, the mining chooser remembers components which
already exhausted their known route search. It skips only NEW equivalent origins,
not already in-flight requests. Both NO_PATH and non-awaitable UNKNOWN are local
negative known-route advice; their statuses are not converted to physical
unreachability. SAFETY_LIMIT is not reused as disconnection. Target or geometry
refresh clears these negatives. Only same-chunk mutual components are grouped;
there is no claim of one global settlement component or optimal search count.
Existing exact positive/current blueprint and route/land/effect checks remain.

A regression also caught CPU-deferred unqueried origins being labelled as
in-flight. Their next-unseen cursor now rewinds only the reserved but unprocessed
suffix; actual pending origins retain their existing dependency. This preserves
reuse across CPU yields without dropping acquired waits.

mining-component-reuse-check4.log:6actualselector cases (terminal UNKNOWN reuse,
SAFETY_LIMIT alternative, budget resume, pending/ready and current-entrance
boundaries),2shared-cache/reader cases (no build, disconnected/scope/revision/
bounds fences and detached live-planner graph),7sourcechecks, native phase
regression/mainpilot/style/architecture/JAR/nativeprep PASS. Controlled route
receipts use adjacent edges including elevation; these are not native movement
proof. Native adoption/performance still needs the next focused fresh-world trace.

## R56 bounded native source result

Current a037afd08, namespace a1623a7b-e100-4029-bcc2-0652353abcf5,
world forestry-r56-natural-seed140-20261116. Six individually complete captures,
23480 events; build/natural-forestry-r56-20261116/selection-analysis.json owns
chronologically sorted identities and compiled-root hashes. Warmup ended
19:24:13.764UTC/tick60534 at acknowledged20TPS. Iron source OFFERED at
19:27:47.868 and main admission ACCEPTED at19:27:47.967, prepared63/current64.
430 equivalent origins were skipped. This is a bounded positive Offer result,
not a latency target: real-time phase still took about3m34s; no isolated speedup
ratio can be inferred from differing source schedules. R55 had not reached this
boundary within its six-minute real-time observation. No iron output, replacement
axe/use or HOT acceptance is claimed by R56. Native saved19:28:20.750,
quiescedpending0 at.997; both task units inactive/MainPID0. All eight compiled
roots rehashed unchanged BEFORE the next source edit. MAIN was untouched.

## Operational forestry renewal boundary closed with R61/R62

The connected tool-economy cut owns the producer-output and pending-acknowledgement
repairs, actual mixed mining tool demands and proof identities. R61 (95fd9096a)
confirmed newpick2coal/wear2, newshovel6dirt/wear6 and newaxe13individualCOLDlogcuts
with settled unreserveddepot returns. R62 (2e73a5dd2) confirmed actual newironaxe
lot:production-resident-1-27-11 underresident1-10,8nativeHOTlogcuts/wear8 and
unreservedreturn. Its20TPSevidence starts20:59:30.880UTC; complete7310eventcapture
eea7daa5-9da5-4885-89ef-68758d170d77. RegionSTOPPED with0heldTickets/0remainingBodies,
then nativeallSaved21:04:31.567/quiesced0at.774/JVM0/eightrootsunchanged.

See build/natural-tool-renewal-r62-20261116/hot-adoption-receipt.json and
hot-stop-receipt.json; docs/checkpoint-tool-economy-cut-20261116.md describes
scope, counterexamples and gate reuse. These are distinct fresh worlds and must
not be summed into one uninterrupted economic run. Finite materials arranged for
this adoption test do not close full iron/fuel self-supply, long-term forestry
renewal, scale or the paused full migration. No visual/HOTmanufacture matrix claim
is inferred from new-tool physical work alone. MAIN was not changed.
