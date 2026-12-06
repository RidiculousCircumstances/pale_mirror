# Caravan birth and bakery boundary repair, 2026-10-08

Main alone in `/home/rd/proj/pm-f06r3-facility-lane-recovery`; no subagents.
Scope: actual stalled caravans and all evidenced connected bakery defects.
Excluded: hive, combat and inactive feature expansion. No manual canonical,
WAL, inventory or conflict repair. Old corrupted world is preserved offline;
the live test world was recreated under the user's disposable-world authority.

## Causes and implementation

- The two Northwatch groups at the reported road had coincident COLD checkpoints.
  One HOT body could not be admitted, and cohesion correctly held the other.
  Commit `7fa212413b2fc197ae88c70b10dd02a41dc583ee` uses the registered movement
  provider's known geometry for bounded connected body-birth alternatives.
  Actual support, collision, native connectivity and common body observation
  still decide admission. No semantic travel or work progress is fabricated.
- Live Southgate 9-15 and Mossbrook 10-27 repeatedly closed bakery scenes for
  no presentation demand and immediately readmitted them because the depot
  still held physical inventory custody. Actual unload then raced body insertion.
  Admission now uses the shared demand/readiness selector, not depot custody.
- Body insertion could still be pending, or its native section already draining.
  Common body admission now defers exact pending insertion and disallows birth
  into hidden/unloading/unrestored or unobserved non-ticking sections. A positive
  synchronous insertion refusal with successful exact rollback is retryable;
  interrupted unknown effects retain their durable fences.
- Successful native save can acknowledge insertion before supported admission
  moves canonical body PREPARED to RUNNING. Previously the same saved PREPARED
  body was no longer recognized once its pending ledger entry was acknowledged.
  The common owner now recognizes its exact current epoch/residence and recorded
  lifetime for indexing. Only subsequent supported indexed observation grants
  execution readiness. Competing carriers/departures/foreign bodies still veto.
- Bakery conflict recovery may request ordinary body presentation at a safe
  station checkpoint through the existing common body owner. It never resets
  authority, replaces an existing body or replays a recipe. CONFLICT remains
  until the existing exact family receipt proves station batch, cargo and
  physical-effect closure and opens ordinary drain/release.

## Linked native expedition evidence (R71 Java source)

Retained private world `v3-disposable_accelerated_expedition_bo-f71c5756`, seed41,
ports26720/26721, ordinary20TPS HOT segment, private Xvfb92/20FPS client.
Prepared artifact SHA256
`2f6a461ebdd4e00301a51ec422a02d0813607b52676312848bde838da271a0f0`
has dirty precommit metadata: not the identical clean live artifact bytes.

- `build/caravan-r71-retained-before.json`: PASS run63cb7ca0-51a5-4077-8037-1a3461043ace.
  Actual donkey provisioning and HOT motion, release to COLD, normal save/stop.
- `build/caravan-r71-retained-after.json`: partial failed carrier runf18924a1-a001-4a1c-be18-47e1afeb15be.
  Same-world restart, actual paid delivery16bread/32money, return and participant,
  animal and mission/budget release completed. The scenario omitted the final
  summary-read action required by its own assertion; exact client was terminated
  and server saved/stopped normally. Do not call this manifest green.
- `build/caravan-r71-retained-terminal.json`: PASS run5d17d2cd-a15b-49fd-a78e-fd86a817627e.
  Only the missing terminal subset ran on that same saved world. Seller132 and
  buyer68 from100 each, no active mission/animal reservation/budget, same living
  donkey UUID `60c79a93-cc39-3460-b31b-342c50275e25`, actual home frame and green
  summary. Both client and server exited normally. No whole-trip confidence rerun.

Future checked-in expedition scenario now reads summary explicitly and bounds
real loading/assembly at300seconds, the existing ordinary-wait ceiling, without
weakening terminal assertions. Linked segments establish this executed flow,
not a fresh all-green original manifest, exhaustive caravan validation or M3.

## Bakery verification and remaining work

Focused body admission/residency/first-admission/adoption and bakery domain checks
PASS; native production-work2 PASS. Native body-lifetime18 PASS, including actual
serialized PREPARED-body return after modeled save-ack ordering; it is a component
boundary check, not an entity-region crash/durability acceptance claim. Two old
pending-first native assertions were updated from CONFLICT to DEFERRED while
preserving the no-duplicate insertion requirement. Architecture/guardrails PASS.

R72 source `d1a9b513874fd3c867c0b3d0cd288980875a8b35` was committed clean.
Detached `/home/rd/proj/pm-bakery-body-r72-release-20261008` passed guardrails,
JAR build and packaged-JAR verification. Pack validation, preflight, pinned install
and fresh deploy verification PASS. Same live world
`frontier-v3-common-inventory-r65-20261008` retained, seed20260918065.
Service invocation `52744821a9f642dc880121a05bb9989c`, startUnix1791483262,
wrapper2414300/Java2414336. Installed+hosted PM SHA512
`0f9af309b3f30dd019785402b66f36edf769e6fe89b13033d859c5436e5ce946dd277445c2b9ad9445b83dad86ca8a7653227cde1ea977c73b3294e44983668f`.
No new quarantine; all four preexisting scene conflicts remain before client visit.

The first live full-pack pilot copied43GB of server worlds and timed out before
connecting. Actual Gradle stack showed copying then whole-root fingerprinting;
this is invalid harness preparation, not a native product result. An unconnected
second attempt was deliberately stopped to avoid redundant hashing. Commit
`d61122d3` limits Sync to mods/config/defaultconfigs/resourcepacks/shaderpacks
and removes redundant unfiltered inputs.dir; the task's own filtered tree remains
tracked. Ordinary Sync removed only generated copies, not source/live worlds.
Separate preparation PASS80seconds including the one-time old-output fingerprint
and cleanup; final client profile245MB. Existing preflight check PASS after
correcting its stale source path to the actual extracted FullPackPreflight owner.
Java source is unchanged from R72; the pack-native pilot uses those source classes,
not the identical installed JAR bytes.

Both originally reported groups70718fce and3f7c9c60 are now missionCOMPLETE,
groupCLOSED revision6/goal2, with home participants released in normal live COLD.
This is not proof of the exact overlapping HOT birth on those groups.

## Retained-world recovery limit and fresh deployment

`build/r72-bakery-live-connected.json`, runf953f8ad-1cb3-4d44-861b-b03d2c05cd22,
FAILED the first actual live recovery visit: Southgate9-15 stayed absent/CONFLICT
after90seconds although its placement was physically available. Saved ledger
inspection for all4 finds ESTABLISHED physical_history, current residence marks,
but no inactive carrier/pending insertion/body departure authorizing current
PREPARED incarnations. Read-only addressed entity-region inspection finds none
of those4 bodies in the selected graybox dimension; repeated after normal
save-all-flush/stop gives the same result. This diagnostic is not a global
absence/reconstruction permit. Do not infer fresh creation or manually clear
their conflict. The older lost history is NOT declared repaired.

Fresh-world-only policy applies: old world retained offline for the exact
diagnosis; new selected world `frontier-v3-caravan-bakery-r72-20261008`, same
seed20260918065, exact unchanged clean R72 artifact above. Managed graybox
datapack copied from the pack-owned source before genesis. Preflight/fresh deploy
verification PASS, service invocation5687d208c62b44e29242c9b8d8defecb,
startUnix1791484036/wrapper2443498. Ordinary advance hold released; no manual
canonical/WAL/inventory edit, no old-world deletion or push.

## Complete bakery native result

`build/r72-bakery-complete-restart.json`: PASS, run
790f6e30-2b94-4f2e-8b93-6161f13d68b1, clean source12f650be,
prepared artifactSHA2565797889391f23466803bff3d33908b352b9341dda5230b5508b153b59d255e44.
Java implementation unchanged from deployed d1a9b513; harness-only commits differ.
Private ordinary20TPS world `v3-disposable_bakery_full_cycle_restart-b68637ac`,
seed41/ports26720-26721/private display92/20FPS. Actual baker1-9 takes wheat,
walks to the station and loads it, visible named BAKER and station confirmed;
linked clean frame inspected (close camera, not M3/human acceptance). Graceful
restart split after action8 retains the same exact job/input/station; processing
continues to80, bread physically unloaded and carried to the depot. Exact job
retires, output lot64bread remains canonically in depot, physical chest slot0
contains64bread/OBSERVED_CURRENT/custodyACQUIRED/no mismatch or pending inbound.
Private client exited and server port closed by runner-owned final cleanup.

Initial full-cycle attempt FAILED a stale test visit coordinate: declared feet65
vs actual64 after gravity. The product had taken grain, loaded the station and
started processing while the pilot waited for an impossible camera arrival.
Commit12f650be corrects those declared heights and releases the ordinary canonical
hold explicitly before/after restart. No timeout weakening or fake arrival.

## Live full-pack boundary result and remaining performance debt

`build/r72-live-boundary.json`: PASS, run
7ee66a12-93ad-4cb3-a2d8-289081e0aa96, clean source2d4e6a02/Java unchanged.
Checked-in `live-settlement-boundary-diagnostic.json` SHA256
cffdf0fede635b0811a7e528262e051e4ec21d863f0af31af7f9d55e3a5b228c.
Ordinary20FPS full-pack player visits Clearwater→Ironmeadow→Clearwater,
observes naturally loaded depots as OBSERVED_CURRENT, then exits to overworld.
Terminal instant6719/revision2812: green/sceneConflicts0/requiredConflicts0/
inventoryConflicts0/replicaCustodyDiagnostics0. Client disconnects normally
23:35:59; no task client or private scenario server remains. Live service stays
active, Java2443547. Later instant10188/revision3843 has the same green zero
conflict result. This is a narrow entry/unload/reentry diagnostic, not an
entire new caravan expedition, harvest cycle or player-comprehension gate.

Two native boundary lag warnings remain:23:35:34.940 reports2028ms/40ticks,
23:35:52.487 reports2025ms/40ticks. No performance closure is claimed.
Cumulative PM instrumentation after the visit has physical ambient maximum
295ms, validation18ms and WAL31ms; those separate cumulative maxima do not
attribute the2s stall or exclude native chunk/entity storage and uninstrumented
callbacks. A future latency correction should profile this exact boundary,
not repeat the already terminal caravan/bakery cycles for confidence.

Actual overlapping caravan HOT reentry has component/pure coverage but has
not been observed on the originally reported groups. No exhaustive all-caravan,
HUMAN_CANDIDATE or M3 acceptance claim. Old four conflicted baker histories
remain preserved offline, not reconstructed or declared recovered.

## R73 bounded boundary profiling and saved-proof publication

User2026-10-09 authorizes profiling the observed boundary lag and its correction.
Retained actual-server JFR `build/profiles/r72-settlement-boundary-20261009.jfr`
is paired with full-pack scenario `build/r72-boundary-profile-20261009.json`,
PASS/run e923fe4e-8f2d-4519-87c0-844510d886f3. Same live world/seed/artifact,
ordinary20TPS/private20FPS client, Clearwater→Ironmeadow→Clearwater→overworld.
Warning07:40:07.114:2252ms/45ticks. At terminal587787/revision656922 all conflict
counts remain0. The client exited; connection-reset log coincides with that exit,
not quarantine. JFR stopped after the bounded visit (about65seconds,2MB).

The transition window02:40:04–02:40:12Z has117 server ExecutionSample/
NativeMethodSample events:47 include body-ledger save,7 WAL force,4 field-ledger
save,59 other. These are sample counts, not exact wall-clock percentages.
Two nearby GC events have durations6ms/226ms, not a2s GC stop. Deep stacks name
SceneDeparturePersistence.Batch.acknowledgeBodies→ledger.persist/save among
the actual writes. Source loops publish the entire ledger per exact saved body;
independent birth/adoption, departure fences, return reads and WAL writes remain
separate safety-required boundaries. Do not attribute all lag to one function.

Commit587b6cd4e53584b107b98e53878c23097d1f809c batches only saved-departure
acknowledgements. Exact receipt/current incarnation/write/sync/read checks remain;
one successful batch publishes once, unchanged proofs do not rewrite. On failure,
new in-memory saved markers roll back before another server-thread consumer can
release custody; positive entity writes and physical history are not erased.
Focused43 checks PASS11s, including two-body one-publication and failed-publication
retry/recovery; existing stale/write/sync negatives retained. Native body-lifetime
18 PASS20.93s with normal server save/exit. Guardrails and packaged JAR PASS;
clean detached release build/guardrails/package PASS11s. Initial added fixture
omitted admitted lifetime metadata and failed2 tests; fixture corrected, not
production admission weakened.

Same-world R72 save-all-flush/normal stop/all-dimensions saved07:46:50, old
Java2443547/wrapper2443498 gone. Preflight PASS; exact hosted+installed R73 SHA512
b496a0c075e0a7982abb4cd691bc5b4ebeaa523134bd9ea1e4119da1677e9e653c2b6cf8d02c7ae60c81d51233b16f2127885bfbc534c0acd30db5a29665cce6.
Visuals unchanged. Fresh deploy verifier PASS, invocation
abf497463b2344268e7217518b297e07/start1791514050/wrapper3303060/Java3303084,
same R72 world/seed, no reset. Startup summary green/zero conflicts at595711.
Candidate `build/r73-boundary-profile-20261009.json` PASS, run
67fb4d00-3839-4735-a904-3b133f97b038; paired90s JFR
`build/profiles/r73-settlement-boundary-20261009.jfr`. Same checked-in scenario,
full-pack20FPS client, ordinary simulation, same world/seed. Terminal597847/
revision664554 green/scene0/required0/inventory0/custody0; subsequent599784/
revision665886 also green/0. No keep-up warning in the fresh service invocation.
Netty connection-reset coincides with client exit07:50:02, not quarantine.

Whole action window02:49:16–02:50:02Z has501 server CPU/native samples:33
body-ledger save,28 WAL force,19 field-ledger save,421 other. None of those33
body-ledger samples includes SceneDeparturePersistence acknowledgement. First8s
has175 samples:1 body-ledger,4 WAL-force,10 field-ledger,160 other. These counts
are not exact saves, elapsed percentages or comparable total work: baseline
window8s vs candidate actions46s differ. Other actual saved-ledger callers are
body admission, return-read fences and independently required save boundaries.
Cold native block-cache generation and chunk unload/spawn work are also sampled.
Largest sampled GC duration125ms; cumulative PM ambient max618ms, not a total
server-tick duration or complete attribution of player-perceived latency.

Client action timing still reports21.6s and16.8s for the first two visits,
then0.8s for reentry. Source `FrontierV3TestPilotClient.visit` waits for the
position AND actual received target chunk, not only server teleport acknowledgement.
The server acknowledged first teleport07:49:16.730; client ingress completed
07:49:38.233. Exact cause of this remaining client-side readiness wait is
UNCONFIRMED. The correction eliminates a concrete redundant publication, but
does not establish end-to-end latency closure. Candidate JVM restarted, so
JIT/cache warm-up differs from the8-hour baseline; no general speedup percentage
is claimed. Existing profiles are the starting point for further attribution,
not a reason to repeat completed caravan/bakery scenarios.

The graphical client exited, recording auto-stopped and private display92 was
stopped. Live same-world R73 service remains running. Implementation587b6cd4 is
locally committed, not pushed; current governance additions remain WIP.

## R73 chunk-ingress diagnosis (2026-10-09)

User asks for cause only. Production source remains587b6cd4. One temporary
exploratory scenario visits an unobserved settlement9 using the same ordinary
20FPS full-pack client; no restart, forced chunk load or canonical edits.
Artifacts in active implementation `build/r73-chunk-wait-diagnostic.json`,
`r73-chunk-wait-result.json`, `r73-chunk-wait-poll.log`,
`r73-chunk-wait-client.log`; runba37e8f2-dde6-403a-8ee0-7cc90d11d008 PASS,
terminal606059/revision670910 green/scene0/required0/inventory0/custody0.
This temporary diagnostic is exploratory attribution, not formal native release
acceptance or a player-visible whole-cycle claim.

Server teleports07:56:30.149; client visit completes07:56:47.873 (17.699s).
Read-only one-second samples of target chunk-22,21 show PENDING from arrival;
field initialization is READY by07:56:37, but presentation remains false until
static visibility READY by07:56:47. Target has58 static cells. Depot chunk-22,22
has dynamic container READY07:56:35 while static visibility stays PENDING until
07:56:53 (155 static cells). Later short field/container interaction waits do
not re-hide admitted chunks, as the READY record correctly permits presentation.

Connected source cause: `FrontierV3ChunkPresentationMixin.collectChunksToSend`
returns only chunks accepted by `chunkPresentationReady`; unready chunks remain
queued, not sent. `observePlayerIngress` retains a complete settlement package,
including adjacent roads. `projectPendingFirstVisibility` spends the global
MAX_FIRST_VISIBILITY_CELLS_PER_TICK=8 on every inspected cell regardless of
CURRENT vs APPLIED. It rotates partially checked chunks through the shared
queue. Initial read-only revalidation of already correct cells therefore
competes with materialization and delays nearby player chunks behind other
package work. Original R73 saved visibility revisions for Clearwater664027 and
Ironmeadow664383 are just before corresponding client completion diagnostics
664038/664393; that agrees with the fresh addressed discriminator.

The first~7seconds of this new field visit include legitimate initialization;
the additional~10seconds are evidenced static-queue admission delay with the
dynamic field already current. Do not label all17.7seconds as CPU work or fsync.
Retained JFR periodic tick averages during the earlier first visit drop to
2–4ms while the client remains waiting; no17s main-thread stop is established.
No claim that client rendering or native generation has zero cost: the held
presentation gate is the confirmed cause of the long extra wait in this case.

Recommended correction: separate bounded read-validation throughput from actual
write/durability budgets, prioritize player-near/target chunks, and use exact
current-revision/invalidation evidence to avoid rechecking unchanged packages.
Keep initial physical/current-state ownership checks and classified conflict
visibility; simply disabling the presentation barrier is not a correct fix.
No production implementation or deployment is performed in this diagnosis turn.
Client and private display3320994 exited; read-only poll3321189 stopped.

## R74 first-visibility admission correction (2026-10-09)

User accepts the preceding correction. Main alone; no subagents. Commit
b7154266273cf2334dfeaded5c98d191dad575ef separates read-validation admission
from actual initial mutations: existing operational weight256/soft3ms for
reads, unchanged ceiling8 for mutations. Player-near priority alternates FIFO;
one chunk obligation is deduplicated across ingress queues. Current ownership,
foreign obstruction protection, READY cache/invalidation and actual restart
geometry validation remain. Other structural/field write budgets are unchanged.
Adapter-only YIELDED preserves work without inventing a conflict. Final static
review found a concrete edge where tail requeue after a yield could miscount a
blocked pass; e55cb6735a671e3d126b3036485743740703292b resumes that cell first.

Final affected checks14 PASS11s; guardrails/architecture checks/JAR/package PASS.
Log build/r74-final-visibility-focused.log. Clean detached release
/home/rd/proj/pm-first-visibility-r74a-release-20261009 build/guardrails/package
PASS10s, build/r74a-detached-release.log. The attempted old graybox-projection
GameTest slice executes ZERO tests (No test functions were given), despite
Gradle success; build/r74-graybox-native.log is not accepted native evidence.
No broad confidence matrix or completed whole-feature campaign was repeated.

Normal saves/stops confirmed before each affected artifact install; same world
frontier-v3-caravan-bakery-r72-20261008/seed20260918065 retained, no reset/manual
state repair. Final hosted and installed SHA512:
366f37afd8ac4cfd95117455c68220732731c50b0feae916ec3577d71f12ceb871192066cb6701b775bf10eca3301939f7102c6d87c606aaee3a1d3083053cbd.
Visuals unchanged. Fresh deploy verifier PASS; final live invocation
844d7a1e61f8495983371c76d9576cd8/start1791518320/wrapper3436284/Java3436312.

Final unchanged checked-in full-pack boundary diagnostic PASS:
build/r74a-boundary-profile-20261009.json,
run3d2b2368-5d4a-414e-b2f5-52993b5ac7a2. Scenario SHA256
cffdf0fede635b0811a7e528262e051e4ec21d863f0af31af7f9d55e3a5b228c.
Same world/seed/view8/simulation6, ordinary20FPS private-display client, normal
simulation, no fast-forward. First Clearwater visit2.800s vs prior21.6s;
Ironmeadow0.900s vs16.8s; reentry0.500s vs0.8s; overworld exit0.900s.
These are observed ingress timings, not a generic percentage guarantee:
canonical time/state advanced naturally and restarted JVM/cache/JIT differ.
Actual target chunk receipt and exact client feet were checked, depot owners
OBSERVED_CURRENT. Terminal679641/revision720839 and postexit680039/revision721128
green/required0/scene0/inventory0/custody0; retained incidentIndex1 is historical.
No screenshots/M3/HUMAN or exhaustive farmer/caravan closure is claimed.

Read-only poll build/r74a-boundary-gate-poll.log shows Clearwater static state
STATIC_CURRENT08:59:32 while current container ownership still waits, READY by
08:59:35; Ironmeadow READY08:59:36. Later interaction waits do not re-hide
admitted terrain. The long static queue wait is removed for visited geometry.
However warning08:59:36.173 remains2019ms/40ticks behind: not all-lag closure.

Intermediate b715 evidence is separate: build/r74-boundary-profile-20261009.json
PASS with2.9s/3.1s/reentry0.3s, warning2064ms. Its recording
build/profiles/r74-settlement-boundary-20261009.jfr has216 server CPU/native
samples in the12s action window:50 body-ledger,16 WAL-force,2 field-ledger,
148 other. Stacks identify admission/birth/return-read/departure persistence
fences. Samples are neither exact elapsed shares nor a final-e55 profile.
Residual synchronous work is a distinct follow-up, not grounds to repeat this
completed boundary campaign for confidence.

Client exited; task display3427180/poll3437497 confirmed gone. No private test
server remains; live Java3436312 stays running. Source and final detached
release are clean/local commits, not pushed. Governance changes remain WIP;
original pack .f0v-baseline and original nested source23 WIP paths preserved.
