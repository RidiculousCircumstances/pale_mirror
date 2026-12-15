# Planned terraced quarry development

Accepted2026-10-11. Main alone implements the user's goal; no subagents.

## Product and scope

An existing exterior quarry develops into lower adjacent benches connected by
walkable one-block descents. Each opening is produced by actual block extraction,
not construction, instantaneous air projection or resource regeneration.
Existing supports, storage, approaches, declaration IDs and depletion history
remain stable. The footprint may grow to preserve them: this is not removal of
the floor under an existing route or an arbitrary multi-surface underground mine.
No ores, built stairs, tunnels, tool production or artificial resource sinks.
Existing production demand gates expansion; a covered reserve correctly holds it.

## Source finding and ownership

The active AdjacentExcavationPlanner prefers level ground before descending,
and has no policy defining a working layer or a bench between drops. Its
single-surface-per-column constraint and ExtractionGroundKnowledge protection
are valid safety invariants, not restrictions to remove as a shortcut.

Extend the generic geometric planner through an explicit front-selection
strategy. A commodity-independent terrace policy bounds total descent and
requires a known open horizontal landing/run between successive descents.
The extraction owner supplies its root datum, current retained surfaces,
geological knowledge and current reachability. New tunables belong to a pinned
ruleset, not mutable global constants or guessed dimensions from identifiers.

The proposal remains the existing typed versioned ExtractionAreaExtended.
Its owner admits append-only source/dependency declarations. Upper clearance
is mined before lower clearance; only after those receipts is the next landing
walkable. An admitted proposal creates no items and performs no block removal.
The shared geometry view observes resulting depletion; navigation/UAE execute
ordinary journeys. Existing block extraction, custody and hauling own receipts.
Player changes revoke knowledge rather than being healed or overwritten.

## Implementation and acceptance

1. Add reusable bounded terrace selection and wire it into extraction admission.
2. Add a new immutable selector with hashed depth/bench policy; retain unchanged
   selectors exactly. No old-world migration or silent retuning.
   Final graybox r6 starts with a real8×4 two-high source face (64blocks), rather than
   r4's512. Maximum additional descent4, minimum horizontal bench run4. This
   exposes development during ordinary reserve filling, not by disabling stock
   policy, synthesizing demand or adding an artificial consumption sink.
3. Expose planned/open depth and preparation state in existing diagnostics.
4. Check connected preparation ordering, safe routes back to storage, stable
   identity, unknown/protected/damaged fronts, stock hold/reopen, payload and
   snapshot/replay recovery. Admission is not execution evidence.
5. Verify actual block removal and ordinary worker movement on a non-flat
   landing; inspect a real-client view of the current excavation when ready.
   Use one relevant scenario, not repeated unchanged acceptance campaigns.
6. Deploy the verified artifact with a fresh disposable world if required by
   its selector. Report actual limits and evidence; no M3 claim by diagnostics.

Every new helper has this immediate mining consumer. No duplicate navigator,
resource ledger, actuator, family dispatch or terrain generator is introduced.

## Result

Implementation is wired through the existing extraction event and effect path.
Prior stock-demand work and all inherited WIP are preserved. The new general
`ExcavationTerraces` Strategy owns geometric ordering and bench/depth policy;
`ExtractionAreaPlanning` supplies exact site knowledge and admits the existing
versioned event. `ExtractionTerraceView` was a read-only diagnostic in this historical aggregate
implementation. It had no current production consumer and was retired during
the architecture audit; current mining belongs to independent mining/stock owners.
The retained kernel experiment below is evidence for that revision, not native
acceptance of the current owner composition.

Focused policy, connected preparation and recovery checks PASS. The real
canonical engine mined the original64 sources and additional preparation,
opened a lower landing and retained real cobblestone in the common inventory.
The test uses the host's ordinary checkpoint/compaction boundary: its initial
missing compactor hit the existing transaction retention guard; no production
guard or finite bound was weakened. Current run has3 extraction-terrace tests
plus the separate general-policy test; unchanged adjacent-planning/stock tests
also passed. Local navigation GameTests27/27 PASS, including the same native
villager descending two excavated benches without body replacement.

Initial private release source99688db70f9e9fae8460bc08edcbffd77300bf46, tree
eb24361c285c25a9aebbaff17f4dcbe73a4ee4a1. Final camera-corrected source
1a40e65bc5d2049bc7ca6fae639099d29c3b901e, tree
840c6531062e86d5b4c479b3c1c66c864334d389, detached clean worktree
`/home/rd/proj/pm-quarry-terraces-r100-release-20261011`.
FinalCoreSHA5122c9f2838bf4a02abe3e4b1404f3212c6f0c257e5414e55319070404a98cfbd35764f6663ab3135193a203df210758d92b50921eaf63af2a1d3f83a8d8d1a2fec.
Visuals unchanged. Focused gates are in the implementation build's
`quarry-terraces-{compile,focused,kernel,native-gates}.log`; the original
retention failure remains in focused.log. Frozen guardrails/check/build/package
PASS with affected focused evidence reused (`-x test`); actual19 architecture
tool tests passed, not an invented fresh full Java suite.

Fresh world `frontier-v3-quarry-terraces-r100-20261011`, seed20260918065,
schema269, selector `frontier-v3-quarry-graybox-r5` installed and startup verified.
Initial wrapper4069977/start1791666359/invocationcad81f45cbf94b83a4fa0a4fbe6649e4.
All prior dimensions saved before normal stop. The first preflight was called
before selecting the new world and correctly rejected the old level-name;
after installation, the exact fresh-world preflight and post-start verifier PASS.
No old world was erased. The first graphical run had an invalid airborne camera
offset: actual player feet fell from its expected63 to61, flying=false, while
visit correctly required the exact arrival. It was stopped explicitly; failed
manifest `build/quarry-terraces-r100-native.json` retains run
f0846795-1368-4bcf-a020-b900f2a43216/0 frames. Only scenario offsets were fixed
to actual retained supports, with no timeout or assertion weakening. R100b
package rebuild PASS; unaffected code gates are reused, not repeated for a
camera correction. Checked-in scenarioSHA256
2e29f35fea52eb88e2243918e0cde1436045c35756e0d21e3467d916212d9a1f.

Same-world normal save/restart PASS: final wrapper4083149/start1791666692/
invocation321521bc1cee4494b3db0d258ab1a94a, exact post-start verifier PASS.
Actual post-recovery tick24300 retains112 declared cells,96 extracted
(32 adjacent), planned/open depth2/2, same lower support(-320,58,-337),
depth limit4 and stable selector policy. Summary0 required conflicts.
Managed cobblestone96 covers target64+known outgoing23, so productionRequested
is correctly false; planned unmined clearance16 is not an opening or new stock.
Initial fast-forward12000 COMPLETED. The second22000 request was REJECTED at
21087 by a newly HOT pending field effect after player ingress, as required by
the existing physical fence; no completion of that interval is claimed.
Graphical ingress/departure evidence remains pending; no full HOT
excavation-cycle, abrupt-save atomicity or M3 claim yet.

### Blocking exterior-opening finding

The R100c oracle9actions/2assertions/2frames passed natural ingress/departure
for the exact deployed R100b artifact. Harness source
d67129af75a23eb8c361231ea7bc4a2435809064/tree36b1e36abca28b7dfadc9e6699a24dd698f3e746
differs from R100b only by one ordinary setup visit to overworld; scenario hash
19e0ff4f958b08e7f2e31414b72b509cc517807565da33bc4178325984365621.
Run4a911cb6-c373-49c2-bbcf-28182cd4d4f4 manifest is
`build/quarry-terraces-r100c-native.json`. Actual images were opened: they
prove a physical landing, not readable open-air terraces. This is **not** full
product acceptance.

Static trace then identified missing overburden: the generic proposal samples
only floor+1/+2, while adjacent untouched graybox columns retain stone through
Y62 and the grass cap at63. A lowered head-clearance pocket can therefore have
a roof. Bounded ordinary-client exploration confirmed it: at exact retained
lower support(-320,58,-337), client saw minecraft:stone at(-320,61,-337), not
air. The view upward shows a stone ceiling. Probe manifest
`build/quarry-terraces-exterior-probe-result.json`, run
e88ba503-8a63-4e83-8320-50bd09aac792, contains the actual linked frame and failure.
The probe is exploratory, not a checked-in acceptance scenario; no forced chunk
load, block edit or fake receipt was used.

Required correction: generic proposals must carry the bounded whole vertical
clearance, with an explicit known open-surface datum. The extraction owner must
declare ordered real source definitions for stone and the native grass cap,
not project air or award stone for dirt. Shared mining/custody must handle
different one-kind carried parts, settling a part before switching kind; stock
demand remains the site's primary production mandate, not an invented demand
for a preparation byproduct. Keep exact support/port/history protection and
top-down prerequisites. Version the changed proposal wire format explicitly
and use another fresh pinned selector/world. This prototype is not acceptance.

### Exterior correction and final candidate

The generic proposal now carries every known public block up to the declared
open-surface cap, bounded by eight clearance levels. Unknown/protected samples
reject the whole column. Top-down dependencies use actual content recipes:
grass cap produces dirt; stone produces cobblestone. Immutable single-kind jobs
settle their carried part and return the tool before another output is admitted.
Their production mandate remains the site's primary stock shortage; dirt is a
real preparation byproduct, not artificial demand or mislabelled stone.

`ExtractionTerrainFacts` supplies exact declared stratum/cap knowledge to
proposal, unowned player-write invalidation and exclusion validation. Shared
`BlockInteractionReach` bounds cuts against existing working supports; the
native adapter checks the real worker eye before an effect. This is bounded
pedestrian reach, not remote mining or a new line-of-sight/pathfinder subsystem.
Proposal format is explicitly `frontier.extraction_area_extended.v2`; the old
unversioned wire type is rejected. The uncommitted experimental r5 is superseded
by pinned r6; established earlier selectors remain unchanged. Use a fresh world,
not replay of the prototype's saved plan with a new meaning.

Corrective focused policy/domain/kernel/recovery and affected existing tests
PASS in `build/quarry-terraces-exterior-final-focused.log` (49s). Native block
extraction1/1 PASS, including actual grass-cap loot and physical removal,
in `build/quarry-terraces-exterior-native-extraction.log`; prior navigation27/27
is reused, not rerun without a changed navigator. Frozen guardrails/check/build/
packaging PASS (12s; affected focused tests reused with `-x test`). Private
immutable source737a44605c7b7a624abce957bd2a0b45c78f0170,
tree40a066bb12915b24c2bccf72c18be90cec41fea8, clean worktree
`/home/rd/proj/pm-quarry-terraces-r101-release-20261011`.
CoreSHA512bf46b3ab52c7c0f764c996b507f0c70ecd5e98edc04824127b98260b363e2e223dd0ec834dddaa7cdf46e46d6f24d754d8173c6f9cab810fc69fa76205509032.
Visuals unchanged. Branch/index and prior stock-demand WIP are preserved.
R101 was installed into fresh `frontier-v3-quarry-terraces-r101-20261011`,
schema269/selectorr6/seed20260918065. Wrapper4141172/start1791668377/
invocation20823096833b4d0b8eb31d9cacd60244; exact ready verifier PASS. Both normal
COLD advances12000 and20000 completed at12199 and32299 respectively. Real
mining opened depth1, with20 adjacent sources extracted and no required conflicts.

Static review of player intervention then found one remaining single-kind bypass:
`ExtractionExternalChanges` could select the lowest remaining cell without
matching the job's immutable output kind. It now uses the same owner-local
matching predicate; `ExtractionSiteState` also rejects a target/output mismatch
at construction, before any labour or physical effect. Focused terrace and
source-custody tests PASS (49s), including a negative registry check. No bypass
or widened resource identity was added. This is a concrete static finding,
not a speculative test campaign.

Final private sourceb72f34ca959b333979b78e20eea28e9063bb0516,
tree34fbbae283265e7582f891dc5a837c09c5f2e974, clean worktree
`/home/rd/proj/pm-quarry-terraces-r102-release-20261011`.
CoreSHA512621d0b73bc211cd6f09a5ae24ab42da2208f1d1636a68ef3bc12a3e620a94b699f68b5fddff11228703caee44fdd07d2626bbe7076c584742a8b326acb515627.
Frozen guardrails/check/build/package PASS (16s; relevant focused tests reused),
native block extraction and navigation evidence unchanged/reused. Normal save
stopped all dimensions before installing R102 in the same already-correct r6
world: selector, schema, plan payload, stock and depletion meaning unchanged.
No additional world reset or whole-matrix run was needed. Official scenario
SHA256ab904fff949109eddb84ff5e3bbafefcc11f672d7c34b4b74edd9aef6a108f38;
scenario parser tests53/53 PASS.

Final live wrapper4153066/start1791668664/
invocation17e9e887768043e38e66adf31cb73da3, exact post-start verifier PASS.
Saved recovery preserves87 declared/84 extracted sources,20 adjacent receipts,
development revision11, open depth1, the same lower support(-321,59,-342),
home cobblestone69 and managed cobblestone78 before further ordinary progress.
Before/after JSONL are `build/quarry-terraces-r101-saved-boundary.jsonl` and
`build/quarry-terraces-r102-recovery.jsonl` in the implementation checkout.

Official full-pack native scenario9actions/2assertions/2frames PASS, run
0c80f155-b9a4-4430-ae44-d974a1be6710, frozen manifest
`build/quarry-terraces-r102-native.json`. The ordinary client stood on the actual
lower landing, saw its retained stone support and confirmed AIR at the exact
surface-cap position. Both real PNGs were opened: the second visibly shows
open sky and the one-block ascent toward the retained torch/storage, not the
prototype's roofed pocket. Natural departure returns source regions to0 and
workers toCOLD. This is exterior materialization and bounded navigation evidence,
not a full four-level live mining cycle, an authored-art quality gate or M3.

Final post-exit tick34561:95 declared/87 extracted sources (23 adjacent),
open depth1, stock held81/home75, no required/inventory/scene/custody conflicts.
No queued ready/deadline lag. Recent64 host ticks average14.34ms/max32.17ms;
the retained max518ms is not a claimed steady-state TPS measurement.
`build/quarry-terraces-r102-final.jsonl` retains the read-only evidence. The
client is disconnected; task-owned Xvfb96 is stopped after capture. Earlier
failed prototype receipts remain explicit and are not presented as acceptance.

Scope complete: bounded real terraced development, no undermining of retained
supports/ports, real cover byproducts and stone custody, save/recovery and
natural HOT/COLD materialization. New r6 world remains live for human testing.

## Follow-up findings: expedition funding and miners, 2026-10-11

### Active universal storage/resource-source change

Implemented resource/storage foundation, schema270: source-neutral shipment/actor transfer,
explicit Ground custody and a registered local hauling review replace the
quarry-only hauling policy. Internal hauls publish receiving-capacity demand;
physical slot claims cover that same demand once. Unbegun hauling/mining
placement can retarget only at a proved movement checkpoint, preserving title
and cargo. Storage declarations and policy updates have registered payloads.
Ordinary storage uses actual load-bearing terrain without claiming ownership of
it. Its chest retains exact provenance/custody. Native causal vanilla slot/drop
and unclaimed same-title item-merge adapters retain handoff receipts in the
shared physical journal. Courier pickup, exact ground destruction and causal
player withdrawal use typed durable witnesses; external player withdrawal follows
the existing managed-stock-exit policy, not inferred player inventory ownership.
Bakery and resident meals select/retain ordinary filtered warehouses, reuse their
registered service geometry and pass full COLD terminal/snapshot fixtures without
food/grain in the bootstrap depot. Settlement food reserves and activity wake
dependencies account for those warehouses. These additions are not native-accepted
or deployed. Farmer destination replacement passes terminal COLD delivery and
snapshot recovery through an explicit storage revision and immutable effect
successor. Bakery source reallocation/output replacement likewise preserve
accepted work and pass terminal/snapshot fixtures. Prepared/ambiguous effects
may not be redirected. Common admission excludes physically conflicted storage
even before a replica-conflict record exists. Ground destruction refuses
unwitnessed stack drift rather than leaving ghost canonical stock.

`/pale_mirror v3 storage create <home> <container> <chest xyz> <station_support xyz>
<items> <priority>` declares one empty, supported, reachable owned warehouse;
`storage configure <container> <items> <priority>` changes its item filter and
priority without moving custody or adopting stock. `items` is `all` or an explicit
quoted comma-separated namespaced list (for example, `"minecraft:bread,minecraft:wheat"`);
home/container IDs use the native resource-location parser. Domain category membership is supported by the
persisted policy, not an implicit ID-prefix classifier. The accepted follow-up
default admits existing empty or plain-stock player chests inside exactly one
settlement residential perimeter as its warehouse. Already-declared owners,
production stations, roles and filters retain priority. Native discovery inspects
only loaded territory chunks; it persists ResourceStorageAdopted and ADOPTING
before stamping identity. It never creates/reorders stacks. The existing single
lot/custody ledger owns the observed stock, and dependent use is blocked until
physical confirmation. `storage configure <id> "none" <priority>` disables that
warehouse's eligible resource categories without erasing its stock/title.
Modified-component stock and unverifiable old player custody are not silently
converted into new settlement stock. Category-editing GUI remains unimplemented.
Schema271 requires a fresh disposable world. Bounded native current4 PASS:
ordinary empty chest placement and existing17-cobblestone chest admission,
graceful restart, both ACTIVE and original slot9 retained; linked frame reviewed.
Receipt `build/frontier-v3-scenarios/storage-territorial-adoption-current4.json`,
run59df698b-97d6-46d3-803e-525b81096a3d. Task processes stopped/25595 closed.
Policy changes also invalidate container/settlement wake dependencies; focused
24-domain/guardrails PASS25s and53 parser checks PASS. Source and dependent prior
storage/ground/quarry/funding WIP committed and pushed as275d11e6; clean detached
R104 packaging and deployment PASS, not full M3 acceptance. Clean detached source
275d11e62404b71b0e8f77277215b760ec087950/treec36baa8c4faf1b16fd003b67184c2551676f7143;
core SHA5122309d96f6b31b411cb2b2fef32366321de459244ba15c60afd731f386992685e47caaba3633455ee57b422901584f7c64635fe9a8702110b1b312c80de0265a9.
Fresh world `frontier-v3-storage-r104-20261011`, seed20260918065, Java22,
wrapperPID1587959/start1791719638; preflight and post-start verifier PASS.
Read-only startup summary revision540/instant403:12 settlements/366 residents,
zero retained conflicts; no loaded product progress claim. Prior world retained,
old JAR recoverably archived by installer. Hosted client artifact updated.
Double-container
menus, modified-component stock and old known Player custody returns remain
explicit unsupported boundaries, not silently accepted stock.

Focused95270 PASS56s covers storage/ground/hauling/bakery/harvest and native build
preparation. Full domain54172 was stopped after7m56s; the captured Java stack
located unrelated hive multi-front fixture preparation. It is not a passing full
gate. `disposable-storage-ground-hauling.json` now declares an ordinary stocked
chest break, filtered replacement warehouse, graceful restart, actual ground
delivery receipt and linked frames. Native startup found a stale pilot crash
mixin targeting deleted `observeOnePlayerDeparture`; it now binds the retained
world-carrier/player handoff. Managed container withdrawals instead use their
own causal stock-exit journal and are not evidence for that historical crash
payload. Native current5 reached the declared
terminal Ground shipment and observed16 actual cobblestone in a current filtered
warehouse after ordinary chest destruction and graceful restart. Initial and
drop frames are useful; the terminal frame showed sky and is not visual delivery
acceptance. The test-only storage-ground profile supplies finite initial owned
cobblestone instead of wheat to avoid the ordinary baker taking test stock before
the break; it injects no job, drop, pickup or delivery outcome. Follow-up checks
all64 units and a read-only visible-block fence. Initial farmer/bakery/mining
storage admission now checks shared geometry reachability, not capacity alone.

current6 exposed a real partial-haul deadlock:49 units arrived,15 remained in the
exact courier hand, with no lost cargo. Ground discovery/journey geometry omitted
the declared public exit of the building where the drops landed. Fixed in the
shared navigation layer: public entrances remain walkable independently of a
container transaction; private station/stock permission is not granted, and
physical obstructions still close passages. Common actor-body creation also
disables unjournaled autonomous Vanilla loot pickup. current7 then delivered
all64 units after graceful restart with an ACTIVE/OBSERVED_CURRENT destination,
exact current binding64 and no conflict. The visual fence still failed because
the camera chunk, not the neighbouring storage chunk, had arrived on the client.
The follow-up camera is in the target chunk, making the existing ordinary visit
readiness cover the actual inspected block; no forced loading or relaxed oracle.
Focused52743 PASS29s (27 checks, zero failures) additionally verifies that initial
mining tool admission shares extraction eligibility and the common storage route
check, refusing blocked access without acquiring a worker or stock.

**Terminal native receipt:** `build/frontier-v3-scenarios/storage-ground-hauling-current9.json`
PASS, run0add90c6-b92a-456b-9e56-ea0279ef964e. Ordinary player destruction,
actual Vanilla drops, witnessed ground-source hauling, graceful restart and
all64 finite owned cobblestone delivered to the filtered replacement warehouse.
The final destination is ACTIVE/OBSERVED_CURRENT with exact physical binding64;
the destroyed container remains unavailable, not rebuilt. All three actual
frames were reviewed: original chest, dropped resources, visible new warehouse.
This is the bounded declared causal flow, not a complete M2/M3 product campaign,
an abrupt cross-save guarantee or a released/full-pack deployment.
WIP source HEADfed1c94293a72431aaa7ed862e126e0b3502d313 plus source-content SHA256
1e1962e7326cb16f2030b0f18dfee907a42d851e5def0a8a70f56b60b53c623d;
prepared core SHA2567e0543f9300fda297b06d6639d661fe9738a4518801a015dd85e171aeff865ec.
Task server1487675 and client stopped; isolated port25595 closed. Live R103 unchanged.

current8 confirmed why changing the camera alone could not help: first visibility
of chunk-22,-21 was STATIC_CURRENT and waited forever for the destroyed depot,
whose old custody was CHECKPOINTED with an obsolete pre-drop fingerprint.
`release` correctly refused to invent confirmation of that physical mutation;
the missing-provider branch incorrectly waited for impossible confirmation.
The existing container custody owner now retains a confirmed missing loaded
provider as exact PROVIDER_LOST uncertainty and conflicts its surface. Stock is
not erased, native drops are not invented and no new stock ledger is introduced.
The presentation barrier can show the classified local loss rather than hide
the entire chunk. current9 asserts this loss and still reaches actual delivery.
Focused88339 PASS23s:21 domain and4 native-adapter/presentation checks, zero
failures, guardrails and native preparation. Initial storage route admission
also retains declared public exits, regardless of which destination is selected.
Final8450 PASS47s:45 affected bakery HOT/COLD/partial-batch and farmer process
checks, zero failures, including alternate storage and safe replacement across
state-codec recovery. No extra confidence native rerun was performed.

Remaining explicit limits: native ItemEntity custody is not synthetically
consumed in COLD; ground sources currently haul ordinary fungible resource
stacks, not separately identified tools/equipment. Those tools may remain
locally unavailable after a destroyed chest, never fabricated at a substitute.
Unknown player drops are not auto-owned. Existing stocked player chest adoption,
category GUI and automatic warehouse-to-warehouse filter rebalancing are not
implemented; empty-socket commands, policy API and explicit container-source
transport remain available. No old-world migration is supported; use a fresh
schema270 world for deployment. Abrupt journal/world cross-save atomicity and
full lifecycle/product acceptance remain separate work, not implied by current9.

Accepted2026-10-11; main-alone implementation and bounded checks above. Storage is a
replaceable resource service, not a required lifetime dependency of a mine.
Container/ground are typed source capabilities over the existing exact resource
lot/account/claim ledger. No second quantity, title or haul queue is permitted.
Storage declarations retain explicit resource filters (items and named category
membership), priority and supported access; the institution owns placement
policy, shared selection owns admission, and navigation/transfer owners execute.
Selection reserves the source quantity and destination capacity in the existing
claim/owner-demand protocol. Continuing work retains its exact selected endpoint;
an unbegun invalid destination may replan, but prepared/applied/ambiguous effects
must reconcile against their original witness before any replacement.
Recognized container destruction invalidates storage, conserves owned lots in
actual world drops and retires its pending unbegun allocations atomically.
Unknown or unsaved physical outcomes remain local uncertainty, never fabricated
drops or a second stock balance. Ground pickup, partial pickup/merge, player
withdrawal/destruction and current-schema restart need corresponding evidence.
Production station input/output and expedition attachment remain separate
capabilities, not implicit general warehouses. Foreign stock/access is not a gift.
Completion requires wired consumers, not an unused catalog: miners/hauls and
existing settlement resource consumers must use common eligible storage/source
selection, with focused conservation/negative/recovery and native destruction/
pickup verification. No older R103 acceptance proves this new causal flow.

1. **Confirmed commercial deadlock.** Clearwater had304 available treasury units,
   zero stone and real purchase demand. Its known suppliers Hearthvale and
   Ironmeadow each held128 stone but no available money. Matching, reservation,
   source withdrawal, logistics availability and dispatch independently demanded
   the same20-unit replenishment reserve. A supplied seller could not earn its
   first delivery payment. Fixed: remove those commercial transport-cash guards;
   the expedition owner verifies real full-round-trip provisions and reserves only
   available optional contingency. Buyer escrow, local food protection, actual
   supply loading, foreign paid purchases and exact acceptance/payment remain.
2. **Confirmed nonlocal courtesy target.** Ironmeadow's miner8-1 repeatedly yielded
   from support398/58/-8 to397/64/-8; miner8-10 retained TRAFFIC_BLOCKED behind it.
   Both were nourished. Retained observations do not prove a shared hunger
   barrier:12 log entries show the same high destination selected every6.5s. The generic
   selector ranked only horizontal columns. Fixed: lazy bounded3-D ranking and
   known-route validation before a bounded native candidate probe.
3. **Confirmed crowded work-selection policy.** Mining admission independently
   picked blocks nearest the shared chest; continuation independently picked the
   nearest remaining block. Unique source reservations did not distribute workers.
   Fixed: admission and continuation reuse AreaWorkSelection's soft spread/local
   policies, with no worker pairing, fixed territories or second navigator.
4. **Observed player destruction, not restored infrastructure.** The destroyed
   chest is Westhaven's quarry container0cb794ca at163/61/342. Its retained replica
   reports FINGERPRINT_AND_PROVENANCE_MISMATCH with missing-container evidence.
   The local jobs retain tools/cargo; no global quarantine was observed. This is
   not evidence that another miner's meal stops the mine. Automatic rebuilding
   and disposition of a destroyed owned chest are not implemented by this fix;
   never heal it or erase stock to produce a green receipt.
5. **Confirmed misleading mining diagnostic.** The affected tool-waiting job was
   labelled STATION_OPERATION/ELIGIBLE despite that chest conflict. Fixed read-only
   projection: STORAGE_RECONCILIATION_CONFLICT/RECOVERY_UNKNOWN names the actual
   fence without granting recovery or movement authority.

Pre-deploy receipts: implementation build/expedition-funding-focused.log
(44 selected tests PASS, including paid foreign refill and actual cashless
delivery/payment/return across recovery); build/expedition-miner-focused.log
(20 selected checks PASS, including non-flat courtesy, meal navigation and
source-change/current-or-suspended owner negatives). Guardrails/check/package
PASS with those focused Java results reused;19 architecture-tool checks executed.
These are not a claim that every live miner completes without traffic, nor M3.
Retained read-only evidence: /tmp/pm-funding-r103-predeploy.jsonl,
/tmp/pm-ironmeadow-miner-details.jsonl and /tmp/pm-miner-followup.jsonl.

R103 deployed to the same world frontier-v3-quarry-terraces-r101-20261011/r6,
schema269, without rebuilding the destroyed chest or resetting depletion.
Frozen source d7ae68ce34ad52a3a6ebf96d5f6bd19fe2c9b089, tree
a752efc941875b55ac0311fbd4fd6ea2c0383b1b; private release ref only,
implementation branch/index unchanged. Exact startup/world/artifact verifier PASS
for wrapper918631, start1791702322, invocationc3e4aed4cae34f4fab360ddea45ad0c3.
Post-restart evidence: /tmp/pm-funding-r103-postdeploy-initial.jsonl and
/tmp/pm-funding-r103-postdeploy-details.jsonl. Hearthvale still had zero available
money, but its64-stone contract for Clearwater was CARRYING, mission OUTBOUND,
food provisioned and budget absent. Final receipts
/tmp/pm-funding-r103-delivery-observation.jsonl and
/tmp/pm-funding-r103-delivery-settlement.jsonl confirm DELIVERED/accepted64,
Clearwater owned64 stone, seller available money64 and mission RETURNING.
This proves live cashless dispatch, acceptance, payment and return commencement;
completed home return is covered by the focused recovery test, not yet by this
live observation. Westhaven's two jobs now explicitly report
STORAGE_RECONCILIATION_CONFLICT/RECOVERY_UNKNOWN; the one known chest conflict
remains, with no new inventory/scene conflict. Ironmeadow has already reached
the declared depth4 and extracted202 cells; no active miner remains there to
repeat the changed HOT courtesy interaction. Physical independence/courtesy
after this change therefore still needs a nonexhausted-site player observation;
do not claim a fresh native mining acceptance from these COLD receipts.
