# Continuity Ledger

2026-10-06. Main alone; Terra stopped, no subagents or new system goal.
CURRENT ASSIGNMENT: reusable unit groups, roster/roles, coordinated formation and
transport missions with return through UAE/navigation; implement, verify, deploy.
Accepted shared hierarchical pedestrian routing is IMPLEMENTED and INSTALLED:
source ad7d68d9c60a11d9a45f6281b9ee3bb0c1c67ca7, private commit, no push.
Checkout /home/rd/proj/pm-f06r3-facility-lane-recovery, Gradle root pale-mirror/.
Pure immutable geometry -> connected16x16 regions/portals -> fair bounded planning
-> exact accepted route receipt -> existing UAE/native HOT or timed COLD executor.
Meals, trade reachability and shipments use deferred requests; replay validates
retained legs without searching. Positive/negative and component caches are
bounded, invalidate on geometry revision and do not pin historical world views.
Remaining local callers use the SAME algorithm synchronously; their deferred
conversion is not claimed. Durable legs4096; shipment prefixes retain the final
goal; meals explain SAFETY_LIMIT above4096. No unlimited-world meal claim.
Broad focused Frontier90 and NeoForge3 PASS; separate bakery8/recovery4/architecture6
PASS. Final affected meals21+architecture6 PASS after custody/admission checks.
3,000-block, non-flat portals, blocked/unknown geometry, fairness, cancellation,
negative reuse and cache-free replay covered. Guards/adapter test compile/JAR
verification PASS; clean detached package10s. This is NOT native scale acceptance.
New R28 frontier-v3-trade-r28-20261006, seed20260918065, envelope98/state254;
PM SHA512 f98a040f72bd6a2b97e0f2a6ae96db6636fb1b57d89c7476cadad6c0cdce5ed54e14a945a0ef112ac077d020b1616c712afe27771bbf652832de444bcf408dcc.
Pinned root installer, clean preflight and fresh startup verification PASS.
Started2026-10-06T07:46:51Z, invocation cca4b09b09da43e986e3c7b6930b7010,
wrapper3710394/Java3710418/port25565. Hold released; initial active summary
tick256/rev526 green/zero required conflicts. Visuals unchanged; client OFF.
Release receipt: build/hierarchical-navigation-r28-release.md; later tick927 green.
Old R27 watchdog crashed12:35:42 local in OLD synchronous meal search; retain
R27/crash report for diagnosis. New native speedup is unmeasured; no native
client/journey acceptance claimed. Prior62136897 clock repair below is complete.
User accepted the execution-clock correction and authorized its implementation
and deployment. Source62136897b4d0f44da688978ae9fd964482d7c65a is privately
committed and INSTALLED; implementation and detached source/pack are clean.
Participant periodic/opportunity reviews and delivery receipt followups consume
kernel execution SimInstant, not dueAt. No guard relaxation, extra quote lifetime,
schema change or world reset. Final trade29/29 plus architecture6/6, guardrails,
adapter compileTestJava/JAR/package verification PASS. Clean detached build11s.
Read-only replay of exact R27 snapshot/WAL (317 records, revision13282,tick24059)
with fixed registered planner/reducer PASS: due24000 seller quote expired24012
is not used, no new contract, review at24059, fresh quotes expire48059. Receipt:
build/trade-r27-clock-fixed-offline-replay.txt. Existing contracts still accept/pay
after quotation expiry (both local and shipped tests). Normative clock distinction
is recorded in docs/frontier-v3-execution-semantics.md.
Same R27 world restarted2026-10-06T07:00:34Z, invocation
f452d179b0274c959ba96c8d75784fee, wrapper3617268/Java3617329/port25565.
New PM SHA5125c4bcca9a9cc295d66ac2360049748be1c6549d45b199cfbf2b9b1ebac525dd5187a087e92adceecfe6f54f70c2f1479b2b5894c9b5b3b194b67cc6c5de64430;
Visuals unchanged. Normal save/stop and pinned installer; preflight/start verify
PASS. Startup hold released normally. Native recovered old pending review:
nextReview24459, fresh quote expiry48059, new valid2-bread contract64b9732b;
previous fulfilled contracts retained. At07:02:24Z summary tick25760/rev15768,
green/zero required conflicts; no new quarantine. Receipts build/trade-r27-clock-*.
This closes the expired-quote failure, NOT a performance or Step5 acceptance.
Short30s active-simulation JFR identifies a separate actual CPU bottleneck:
1359/1579 server samples include meal MOVE->KnownPedestrianNavigation->
BoundedPedestrianApproach. Runtime resident7-12 progress22 samples total16.37s,
max1.014s. The delivered courier is at(-111,64,14), home settlement7 depot
service(135,65,14); its retained meal MOVE has no route. Source meal path uses
forSettlement/local scope(radius96), tries waiting destinations and retries
every20 canonical ticks. Goal246 blocks away cannot be reached by that scope.
Diagnosis/profile receipts build/trade-r27-clock-active-profile.json,
build/trade-r27-clock-slow-resident.jsonl and distant-courier.jsonl. This is NOT
fixed by the trade clock patch. Resolve general out-of-home self-care journey
and cheap rejection/appropriate retry at the navigation boundary, not a special
courier teleport or a wider meal-only search. No additional source scope started.
NeoForge reports20TPS/0.260ms at07:01:13Z with zero players, but JFR sees expensive
Post-tick Frontier work: that reported average is NOT full-loop performance proof.
No push, subagents, stone or return-home implementation; owned client remains off.
Latest live check2026-10-06T06:21:56Z: Minecraft20.000TPS, average1.923ms/tick,
P95=2.4ms/P99=2.8ms(100 samples), rd online. This is AFTER Frontier quarantined
at local11:20:23.769: goods agreement names an expired participant order,
scheduled frontier.goods.participant.review/schedule:goods-participant/settlement-6.
Runtime diagnostics were runtime_unavailable before the correction above.
Before quarantine log repeatedly reported5.6–6.8-second tick backlog at11:18–11:20;
current cheap ticks do not establish active-simulation performance. This is the
pre-repair status; the source throw is GoodsTradeState.admit.
Read-only snapshot12965/WAL12966+13222 replay confirms its cause: participant6
review due24000, last recorded canonical tick24059, selected seller order
order:goods-policy/e6c1925cf8454fea597b5514cd428c60 expires24012. Plan proposes
contract:goods/77c8aaffd1cfbc15848384c4cd15a563 at due24000; same reserve at24059
reproduces EXACT_FAILURE expired participant order. GoodsParticipantProcess.plan
uses action.dueAt as now; registered three-argument planner/default drops kernel
currentInstant. Matcher already filters expiry, but against wrong clock; reducer
uses actual event instant. Repair proposal: consume explicit execution instant
for both periodic/opportunity reviews, all trade eligibility/TTL/retirement and
next wake; retain historical due as ordering only and expired orders as required
contract references. Preserve atomic admission guard and accepted obligations.
The correction above is now installed; retained pre-repair cheap ticks alone
could not attribute active-simulation TPS. New active JFR evidence is above.
Prior user delivery inspection confirmed Ironmeadow49 bread accepted across four
shipments, paid98, all four couriers idle OUTSIDE service points. General activity
review already runs after delivery and service exit; return-home opportunity is
missing, not the entire next-activity selector. No return code implemented.
Current assignment: prepare autonomous bread-trade for the user's manual
diagnostic visit. Sourcee8c7db09 is clean in
/home/rd/proj/pm-f06r3-facility-lane-recovery. Installed schema15 playtest ruleset
adds finite public Clearwater genesis+256 bread(total320), no extra money or
fabricated quotes/contracts; default R12 remains unchanged. Canonical schema254.
Fresh R27 world(seed20260918065), exact clean detached source/pack, pinned JAR,
deploy-preflight and fresh startup verification PASS. Service
far-frontier-v3-live.service invocation6d5180cb7c3a40e88bba9f59ee3d7609,
wrapper PID3405390/Java PID3405436/port25565, started2026-10-06T05:00:30Z.
Canonical time held at0; tester starts /pale_mirror v3 release_advance_hold.
Hold reapplies after restart. Initial diagnostics green:12 settlements,
366 residents, zero conflicts, seller320 bread, known buyers6/8, no seeded trades.
Exploratory access, NOT RELEASE/HUMAN/M3 promotion; exact instructions/checksums
in docs/frontier-v3-trade-playtest.md. Owned20FPS full-pack client confirmed
visible roads/buildings and ACTIVE current depot with five64-bread stacks;
reviewed frame build/trade-r27-depot-scene.png. Owned client/Xvfb593 stopped
after this initial-view check; server remains active for the user at tick0.
Native R25 preview exposed loaded custody-release bypass, fixed1f27dc8c. R26
confirmed saved-hand/COLD continuity, then exposed retained blocked distant
route fallback, fixed3ca626e4. Its restart resumed travel and physically
delivered11 bread to Ironmeadow; ordinary acceptance paid22 to Clearwater.
Next visiting courier was blocked by delivered courier remaining at a foreign
service point. E8c uses actual declared facility ownership for turnover and
wakes ordinary resident activity after terminal unload; no business-specific
release/teleport/payment shortcut. Focused47/47 and guards/JAR/package PASS;
last foreign-service correction still needs native confirmation in manual visit.
Prior three assembly diagnostic failures now PASS. Historical failed aggregate
is not promoted/repeated. R24/R25/R26 preserved; R27 initial launch was rejected
before world creation for missing datapack, installer provisioned it and subsequent
fresh preflight/start passed. No remote push, subagent or stone/Step4 implementation.
The earlier UAE assignment is historical; it is not the current system goal.
The world-switch blocker is RESOLVED: the user says test worlds have zero value
and may be recreated when a scoped implementation needs it, without confirmation.
Current user accepted autonomous trade for independent settlements/companies,
first commodities bread and stone, and now explicitly authorized implementation
of the documented plan. Main alone implements PM-TRADE001, no subagents.
The user can provide a human test when a connected playable candidate exists.
Step3 participant agency and autonomous goods matching/dispatch using existing
bread and money (no stone) are implemented and focused verification is complete.
Current goal closes that scoped M0/M1 result, not whole trade or product release.
User requested private commits: Step2 source3a6e9d7c; Step3 source5846ba4d and
company scheduled-reference closure fix72732be7. Implementation worktree clean,
no push/deploy. Independent policies, explicit production rights and common
admission/ledgers/Shipment/UAE replace neither inventory nor body ownership.
Company buys grain, uses the shared baker/station on its own account with one
wage, and sells bread before it becomes public food. The actual engine also
matches/dispatches/delivers/accepts16 bread between settlements, paying32.
Initial focused51/51 PASS26s; latest autonomous6/6 and ordinary persisted server
24,000-tick COLD interval1/1 PASS30s. Guardrails/JAR/package verification PASS.
Adapter aggregate701/19 FAILED at5846ba4d; retained complete reports at
build/trade-step3-adapter-failed-5846ba4d/test/. Fifteen errors explicitly name
the missing company scheduled-subject surface; the COLD interval also stopped
at1000. Nominal CompanyRegistry existence now supplies that closed reference
surface; real foundation/review and full-day runtime checks pass. Three assembly
boundary failures remain unpromoted, and no repeat aggregate/green release is
claimed. Prior aggregate failures also remain retained. Step3 native/HUMAN
acceptance is not claimed; Step2 native evidence retains only its narrow scope.
Fresh candidate requires canonical schema254 / production R12/ruleset schema14.
Next planned work is Step4 finite stone extraction plus real consumer, then
Step5 connected bread/stone native/release acceptance. Do not start that scope
under this just-completed Step3 goal without the next user assignment.
Step2 goal is COMPLETE for recipient-neutral logistics,
including actual courier load/journey/unload through common navigation/UAE,
HOT/COLD/recovery identity and custody, and independent receiver title/payment
acceptance. Main alone, no new resource in this goal. Closure includes the actual
native journey, not a private helper checkpoint or canonical-only evidence.
Plan fixed in docs/frontier-v3-trade-logistics-contract.md and
docs/work-orders/PM-TRADE001-AUTONOMOUS-TRADE-01.md; main roadmap/architecture
linked. Step1 commercial/resource/financial core is committed at
460b1c59c8afb6ae4edf4c1448c212f351aae9ab after user authorization,
with focused canonical evidence. Step2 is wired through registered shipment
commands/events, shared movement/UAE and the native container/hand executor;
autonomous market dispatch remains Step3. Existing live server is unchanged.
Disposable isolated native runs do not establish formal F0.6/UAE closure.
Reuse sole resource/financial ledgers, UAE/navigation/geometry; separate company
policy, goods market, commercial obligation and recipient-neutral logistics.
Seller title persists until exact accepted delivery; pay only accepted quantities.
Finite cobblestone quarry and real stone consumer form second commodity content.
Current implementation HEAD is e8c7db09 at
/home/rd/proj/pm-f06r3-facility-lane-recovery (Gradle root pale-mirror/).
PM-TRADE001 steps1-3 have scoped implementation; steps4-5 remain.
Planning architecture/ledger validators, documentation links and whitespace PASS.
Implementation is clean at the current checkpoint; outer pack's pre-existing
.f0v-baseline and original nested checkout's23 dirty entries are unchanged.
Canonical trade contract/work order/relation notes committed separately at
7b10b2c8; governance pre-existing WIP is preserved. No push or runtime operation.

Step2 WIP (not deployed): ShipmentState owns explicit endpoints, exact COURIER
UAE generation, common navigation and registered durable HOT container/hand effects.
Closed permission, movement, physical authority and resumption ports preserve
original claims/title and actual body/cargo through safe interruption and recovery.
Current fresh-world schema253 adds exact partial reception/preimage evidence
and explicitly tagged cargo disposition after the common recorded body death.
Partial unload partitions the pinned resource claim atomically with the commercial
obligation; separate buyer acknowledgement pays only accepted units. The 17/43
split of a60-unit shipment survives snapshot recovery without duplicate payment.
Goods18/18 includes actual kernel schedule/route/load/acceptance lifecycle;
earlier catalog25/25 and goods17/17 PASS1m32, confirming ordinary bakery regression
repair. Latest absolute-control9/9 PASS6s; goods reused unchanged in that command.
Guards PASS on the preceding source cut without changing debt ceilings.
Inventory-only custody returns its contribution without constructing an invalid
halfway root; the job owner commits stock and phase together.

First native declaration goods-shipment on physical:0/20FPS found a real schedule
failure at arrival: transport cancelled its timer then tried to reschedule it.
Fixed by retaining its held timer across travel; receiver notices now create one
exact per-reception timer and consume it independently. The same run exposed the
operator release receipt rejecting tick0 after removing the initial hold. Fixed
zero-time release only, preserving rejection of zero-time advance. Native failure
bundle build/trade-step2-native.failure retained; server2173189 normally saved
22:41:03+05, ports25596/25597 closed. Live1364682/25565 and RCON25575 untouched.
Native2 physically loaded32 bread, retained exact resident1-1/body/cargo through
HOT→COLD and a graceful restart, then unloaded to settlement2 and separately
accepted/paid32. The wrapper did not PASS: its terminal assertion referred to
the process while its exact action queried a resource, so no matching receipt
could arrive. Corrected the declaration and added prelaunch rejection of this
mismatch. Task client2191625 stopped, owned server2195051 saved normally
22:54:32+05; ports25596/25597 closed. Failure bundle build/trade-step2-native2.failure
is preserved; actual trace is build/trade-step2-native2.pmv3.jsonl. No false PASS.

Latest focused goods20/20, body lifetime7/7 and absolute control9/9 PASS.
Confirmed cargo disposition preserves seller title/world drop or records an
exact pre-loot absence, releases unfulfilled payment and cannot sell/duplicate.
Prepared ambiguous effects remain retained, never guessed from a missing body.
Closed terminal records retire explicitly on bounded admission pressure.
An actual travelling-courier meal/resumption test now passes: common activity
interruption needed an explicit resident in its acknowledgement because waking
the retained shipment is a valid event with a different subject. Cargo remains
separate from personal food, same resident resumes at its real post-meal position.
Owner-declared canonical progress monitoring is wired into the graphical runner;
it is scoped Shipment evidence, not full OBS-002 or HUMAN promotion.
The full integration attempt completed1253 frontier tests with6 failures and
421 GameTests with1 failure; it is NOT a green release gate. Focused repaired
checks pass for the catalog representative map, an ambient projection fixture,
harvest reconciliation fixtures missing their real acknowledgement, and the
current schema253 rejection range. Latest focused goods21, catalog17, ambient6,
harvest reconciliation5, persistence4 and native scenario parser43 PASS28s,
with guardrails/build/packaged JAR. The original full reports overlapped a
focused writer: do not claim an exhaustive identity-bound failure inventory.
The old cargo-impact GameTest rejected synchronous body admission as DEFERRED;
its cargo slice is running separately, with no weakened production guard.
Native3 failed before actions because Java had not mirrored Node's shipment
camera anchor whitelist. Actual checked-in declaration now parses in both.
Native4 caught a real HOT→COLD ordering defect: ambient projection closed while
the courier hand still had physical bindings, so common body departure rejected
the unsettled cargo. The shipment's registered projection-release capability
now retains the scope until its exact saved-hand receipt, as its body checkpoint
already required. The focused case uses actual projection release, not a forged
CLOSED lease. Native4 failure bundle is retained; its server saved normally.
Native5 PASS, receipt build/trade-step2-native5.json and correlated .pmv3.jsonl,
run4e86c2dc-5dff-4f23-bee9-45e032b4bd9c, world
v3-disposable_goods_shipment_hot_cold_r-e32a231b. All17 actions completed:
HOT pickup32, exact COLD hand/body departure, graceful restart, shared receiver
approach, HOT unload and separate buyer acceptance32 at canonical4820.
Same resident1-1/entity1b400b9e-14eb-318c-8d11-467cc5bc9e01/generation1 retained.
DELIVERED/remaining0/accepted32/fulfilled, no pending effect or reception;
canonical progress SATISFIED. Receiver account owns96 bread (initial64+32),
observed slots64/32; real opened-chest frame reviewed and agrees. The clean
courier frame does not isolate the loaded worker, so no M3/HUMAN claim.
Native exact local motion supplies narrower nominal M2; disruptions remain M0.
Cargo GameTest slice19/19 PASS3m41, including the aggregate's old DEFERRED case.
That does not make the failed full aggregate green or resolve its isolation debt.
Final source review moved blocked shipment retry from private20 ticks to the
persisted terminal-logistics review cadence; partial-full receiver test checks
retained43 cargo and that cadence. Native5 covers only the unchanged success
path, not this blocked branch. Its source-content/JAR hashes remain in the receipt
(JARsha2567a74b9487bbe20aa8a6396eaa997b3bbd719b096c1260621bf5284472d182a37).
Task server2304230/client2300909 stopped normally, ports25596/25597 closed;
live1364682 unchanged. No task-owned physical server/client remains.
The production supply
planner offers no bread-to-hive task; old supply fixtures are unit-only and remain
for unrelated combat/recovery coverage, not active native/commercial dispatch.
Market policy and stone remain steps3-4, outside this goal. No new commit, push,
live deploy or subagent. Step2 is functionally complete within the stated scope.
Final scoped command guardrails + goods21 + native parser43 + JAR/packaged-JAR
PASS10s; goods21 is correctly labelled UP-TO-DATE from the immediately preceding
execution on the same blocked-retry source. Final artifact SHA256
0bb9fbdd4f4aa74fb556eb759c2e0684dd254d7fe84c1e6c0ff3f955a461b07d.
An accidental repeated full NeoForge suite was stopped normally (exit130): it
was spending time on the old reference graybox first year, outside this change;
never label that interrupted command PASS. Earlier full-suite evidence keeps its
own source/dependency scope. Canonical architecture/ledger validators and both
source/governance diff checks PASS. Implementation121 task-owned WIP entries,
governance23 total dirty entries (pre-existing WIP preserved); no staging.
Step2 goal is complete; the new user assignment authorizes Step3 implementation
and private commits, not push or live deployment. Broad release/visual debts
remain explicit, not waived.

Commercial core: GoodsTradeState beside the production-service order book,
registered event-only goods-trade reducer/codecs, explicit buyer/seller consent,
stock/funds/shared receiver-capacity admission, exact partial title/payment,
independently movable claim partitions, source-side cancellation and observed
allocation-change disposition. Generic resource handoff dispatches the new claim
owner through a composition port; it does not contain trade business logic.
EconomicLedger alone releases/settles partial holds; FungibleResourceLedger alone
partitions claims/retitles lots, preserving physical layout/epochs/fences.
Container/cargo holder is no longer required to own fungible goods; every lot
still requires a registered economic owner. Public food policy excludes foreign
goods. Legacy exact-item equipment rules are unchanged. Receipt evidence retains
last128 results with cumulative accepted/disposed counts; expired closed order
components have explicit reference-closed retirement, not live-obligation erasure.
Step1 used schema249; current Step2 uses253, live remains248.
Latest focused78/78 canonical tests + guardrails + NeoForge compile PASS27s;
prior adapter test compilation also PASS. Tests include partial recovery/replay,
divided shipments/cancellation, player extraction without payment, bounded small
receipts, physical binding preservation and foreign-stock food exclusion.
This is neither a cargo journey nor native visual acceptance. No broad matrix.
Shared ActorItemCustody now separates fungible title from endpoint ownership and
uses the existing ContainerPhysicalAuthorityComposition port instead of bakery/
meal inspection. Subsequent commercial/station/bakery/meal45/45 checks PASS27s;
commercial test body placement is declared-station fixture setup, not journey proof.
Final food-view correction separates total owned stock from outgoing goods/supply
commitments and truly unclaimed COLD stock; discretionary growth cannot spend the
outgoing reserve. Latest coherent goods/food/station/bakery/meal49/49 + guardrails
PASS29s. Earlier78/78 includes the broader ledger/relation regressions; do not sum
overlapping runs. Source and governance whitespace clean. No running test session.
The old SupplyOperationProcess hive/two-escort route is not the new commercial
path. Step2 adopts declared goals through UAE/navigation/item transfer; next
implementation scope is Step3 participant policy/market dispatch, not another
private cargo helper. No human trade candidate exists yet.
The claimant/executor seam now has explicit validated delegated use in the Step2
WIP, without copied claims or commercial IDs masquerading as shipment IDs.
Shipment's actual physical-effect producer/fence is implemented and registered
in the common container composition; native5 confirms loaded execution.
Details recorded in the active work order.

Last completed runtime change: fix baker waiting for64 wheat despite partial stock.
Implemented bounded partial batch selection1..64, aggregating same-owner unclaimed
lots across slots and reducing the proposal to actual output capacity. The
declared graybox recipe remains1 wheat:1 bread. Existing jobs retain their exact
quantity; new admission, claim, station conversion and output use that quantity.
Snapshot/WAL writers now always retain the explicit lot map, including singleton
partial lots; existing compact64-unit tags retain their defined reader meaning.
No schema/world reset, alternate resource/body owner or direct live repair.
Focused74/74 tests plus guardrails/NeoForge compile PASS1m23; includes COLD
pickup/station/conversion/delivery for1/60/64 and80 stock, bound30+30 pickup,
capacity-limited4 and snapshot/WAL portion preservation. No new native visual
partial-batch acceptance claim and no broad matrix rerun.
Private source checkpointd1f9e10a46ce8db3b520e649ebe159ec8e7d8b29,
tree7a3ad4384ada7c248ad3dcd67718f7c121540c0c; implementation/release clean.
Detached scoped guardrails/JAR/package verification PASS10s. New artifact
SHA512f5d5fd0f2607e855182655ced68de6c23d9287e9f832bfa790a1cef53278fe59fa3fd941bae8894edc3adf02584dbdb4e448a5eb3eaffc2e2343e8fe8449adf7.
Deployed15:12-15:13 to preserved frontier-v3-uae-r24-20261005 after ordinary
save-all flush/stop; prior JAR archived recoverably, Visuals checksum unchanged.
Fresh deploy verifier PASS; invocation1f17ddc58adf4cda8121abe7a09a5f9e,
launcher1364658/start1791195176. Read-only r464490/t345805: summarygreen,
requiredConflicts0/inventoryConflicts0/replicaCustodyDiagnostics0, Clearwater
SECURE/nourished21/21/DEPOT_FULL. This is startup/scoped evidence, not whole UAE
acceptance. Human rd was disconnected by this announced normal restart; afterward
players0, no task client/display launched. Source no push; outer pack unchanged
apart from ignored hosted outputs (pre-existing .f0v-baseline untracked), original
nested repository's23 pre-existing dirty entries preserved. Bakery contract
updated in docs/frontier-v3-bakery-item-handling.md; governance WIP preserved.

Earlier user-requested server check and test-client connection (prior artifact):
Read-only check14:22: same R24 service/artifact, summarygreen/conflicts0, no new
exception/quarantine. Settlement5 all25 nourished/bread1331;11 nourished31/32,
bread1222, no starving. Former harvest4/5/6 are no longer active; subsequent
production21/23 proves continued COLD progress, not whole HOT acceptance.
Full-pack PMTestPilot connected14:23:41; ordinary camera placed at Clearwater
140/68/-2, confirmed dimension pale_mirror:frontier_graybox. Client unit
pm-r24-service-hot-player.service invocation38ad7cdb73b140689fa8e5f142004be3,
task-private Xvfb:592; generated options maxFps20. RuntimeMaxSec10min from
14:23:11 bounds this requested observation; stop earlier when finished. No
server restart, time advance, NPC mutation or deployment. Connection is exploratory,
not graphical acceptance. Clearwater remains DEPOT_FULL (intentional admission
pause); inspect exact HOT scene/receipt diagnostics if a new symptom appears.
Latest user-requested read-only check12:15-12:16: same R24 invocation, server
active, no quarantine/new simulation exception; client remains OFF. Native
tick sample100: mean0.2ms/P990.3ms. Clearwater progresses in COLD (job25
retired, same farmer newly on job28 and accruing labour), bread1113->1176,
two hungry residents with active meals, no starving at the sampled settlement.
New observed issue outside Clearwater: settlements5 and11 have available
bread but7 STARVING each. Exact resident5-24 meal claim68105 is still MOVE/
waitingPocket/serviceAvailable=false/actionHeld at t134902; resident11-31
same wait on claim121271 at t134903. Settlement5 some other meals do advance
(claims15->13, bread125->123), so do not call the whole queue deadlocked.
Subsequent diagnosis establishes an exact COLD access dependency cycle in both
settlements: admitted meal5-12's intermediate entrance target is occupied by
farmer5-1/job6; admitted meal11-1's target is occupied by baker11-9/DEPOT_DELIVERY.
Both targets rejected, both workers serviceDenied; workers' phase-level gates
block their approach while meal priority owns the turn. Route interruption then
reselects the same blocked intermediate target; waiting peers remain held.
Established on checksummed snapshotr222492/t139200 by existing pure owners,
no live writes/restart/client. Findings and exact operands:
docs/frontier-v3-r24-cold-service-access-findings.md. Systemic source fix is NOT
implemented at diagnosis time; the latest user now explicitly authorized repair.
Source correction is now implemented: incumbent turn precedes arriving priority,
escape-ring transit is not occupancy, meal entrance retains its semantic endpoint,
and farmer/baker COLD approach uses the shared exact-owner boundary-entry policy.
No new schema/state/queue/body owner. HOT uses existing shared navigator with
corrected arbitration. Final focused62/62 plus guardrails PASS1m26; Node FPS
prepared-profile test PASS213ms. Private checkpointebb054d840ffbca8c5073755ee8ecfa1f4823368,
treea623d92edd7e8ee5fa50148309c81eee7a3dd5b3; runtime fix is committed.
Implementation and detached release are now clean at test-only successor
ace0ccb5ffb04cf8a3fc44d1550a8fc95253df91/tree9bc4da9565351804f46d904b473a00791aee0a5c.
Scoped recovery/guards/JAR PASS10s. Broad NeoForge build was deliberately stopped
after4m44 on the unchanged legacy reference first-year simulation:698 completed,
1 obsolete WAL file-count failure,1 skipped; intentional JVM exit143. Corrected
test checks disk WAL revisions[1,2], PASS14s in source/10s scoped detached.
NOT a green full gate; completed partial reports retained in release build/.
Earlier new-fixture failures were setup/API issues
(nutrition/current window and typed port boundary), corrected without weakening
product assertions. Clean verified artifact is deployed to preserved R24 after
normal save/stop12:40:48. Fresh verifier PASS; service invocation
e6fcd2bb650b4749b8b458c93cab2a52/start1791186068/launcher1001841.
SHA512de52c258ccffe450ed35eb96cb826b35414e5db95ce1e229b95921b65d3d9829848c4eed1fb58e895667072f05240f873b81d35c2b1b6d6e0433e87360ba0857.
No world deleted; prior JAR recoverably archived by installer. Visuals checksum
unchanged, reused verified hosted input; no Visuals build needed.
On new buildr271819/t164159 resident5-24 is NOURISHED/1000, meal retired at164120;
at r272899/t164751 independent clearance movement also retired. No player was
connected, no time advance or canonical repair. This is scoped COLD evidence,
not an isolated fix-versus-restart experiment or whole feeding/UAE acceptance.
At r274756/t165845 settlement5 is SECURE/all25 nourished,0 hungry/starving/meals,
stock225. Settlement11 still processes peers: meals18->11, nourished14->21.
Resident11-19's valid full service arrival on snapshotr273655/t165166 completed
consumption at165257 and independent movement retirement by165844. No old
checkpoint cycle in this observed turn; no FIFO/whole-world/HOT visual claim.
Final r276549/t167004: settlement11 nourished28/32, activeMeals4 (18 before),
hungry3/starving1; settlement5 remains SECURE25/25. Service active,0 players,
task client/display and verification processes OFF; live JVM1001865.
Source FPS20 changes are
included deliberately in this authorized checkpoint. At predeployr258203/t157380,
resident5-24 still STARVING on old claim68105; resident11-1 and11-31 already ate on
the old build, so later nourishment alone cannot attribute their recovery to this fix.
Current cut/receipt: docs/frontier-v3-r24-cold-service-access-findings.md, explicit
user-authorized repair. Parent field order: docs/work-orders/PM-FIELD-WORK-ACCEPTANCE-20261005.md.

### Earlier R24 field-acceptance deployment (superseded runtime identity)

Implementation now retains exact accepted physical work in canonical job progress;
the resource-site executor independently retires the complete original witness,
persists a bounded exact cell seal, then acknowledges canonically. No next-cell,
current-hand or scene inference. Release/restart/yield/COLD/terminal paths fence
the obligation. Canonical schema248/field format8 requires a fresh R24; this
supersedes the earlier R23-preservation restriction for body-residency work.
Implemented private checkpoint00ec6962ea124996f13af8ba8716479739ede3b6,
treef1d4abfbb7afe3c0f0373a502e4fd5ea9f58c6e5; implementation/release clean.
Focused Frontier45 + architecture6, witness16 + release barrier2 PASS;
native field-turns14/14 PASS54s, detached package/guards PASS21s.
Deployed fresh frontier-v3-uae-r24-20261005, seed20260918065; exact verifierPASS.
SHA512fdfeb248e85763b7d8878d01f832b1b1f3fb0ab4047a7e1f9e76e8c5a97c807642195fd94ff894669095a37d8059db2797cda9762c0e642f17eea23dccc254d9.
Service invocationd77d96dfef564a169052a81e8555d717, launcher780333/start1791178786.
R23 saved/stopped10:39:11 and preserved, old server/client/display absent.
Ordinary no-player advance_to21100 request1 reached its target and HELD;
ordinary release_advance_hold request2 RELEASED it before player inspection.
Full-pack PMTestPilot joined10:42:01; task client was stopped at11:26:47 by
current user instruction. Actual game JVM784904, launcher784286 and private
Xvfb784303/:592 are absent;784407 was the Gradle wrapper, not the game JVM.
R24 server remains active under the same invocation/PID780369, unchanged.
User rule:20 FPS for task test clients; launch only for a bounded check and
stop client/display between checks. Do not keep an idle observer connected.
Current generated pack options now maxFps20. Source pack/lite/prepared bootstrap
defaults20 FPS; these client-only source changes are uncommitted, no new JAR.
This clean release's older preparation resets options; on its next pack launch
add -I /home/rd/proj/pm-uae-r21-common-body-release-20261005/pale-mirror/build/frontier-v3-pilot-fps.init.gradle.
The untracked build-only overlay caps the generated profile after sync, without
changing the clean release source or human-client/immutable pack inputs.
At Clearwater the first two farmers already had3 COLD crops each before their
HOT scenes were admitted. Initial field preparation completed; actual native
frame build/r24-clearwater-eye-current.png shows all three farmers and both
growing and mature cells. This is exploratory evidence, not graphical M3.
Exact live protocol discriminator: job2/r11085/t25745 retained acceptance for
cell39/cause harvest-cell:job:site-harvest-7-wheat-field-2:1:39; at r11326/t25929
acceptance cleared and completed crops advanced19->20, same HOT actor/UUID.
Read-only persisted field NBT: format8/ACTIVE,52 sealed cells, no pending WORK;
cell39 has a221-byte retirement seal containing that exact job2, no pending.
Source/protocol tests plus this live sequence close this defect's scoped cut.
No heuristic state repair, push, whole-UAE closure or long confidence campaign.
Summary/scene conflicts0 in the sampled live interval, not a future guarantee.

## Previous R23 observations (historical, superseded by R24 above)

Follow-up: user requested test-client connection and time advance to harvest.
Full-pack PMTestPilot reconnected10:00:37 and placed at Clearwater140/68/-2;
pm-r23-body-player.service remains active (invocation21d1e6182b53424980328de7fa6dbb13).
The relative advance1000 request1 was REJECTED at t153017 because job25 already
had a HOT harvesting scene/pending physical work. No time-control bypass/retry.
Farmer7-7 ate at10:03:03, resumed that job in HOT and moved to130/64/-7
(r253931/t153340), NOURISHED/WORK; physical labour receipts continue. This is
ordinary exploratory observation, not complete graphical epic acceptance.
Latest read-only server check10:16-10:17: service/client still active, R23 same
artifact. New connected defect: job25 sceneCONFLICT since10:05:16/r258424,
reason pending-cell-hand-postcondition:pending-cell-cause-or-transition-mismatch.
Farmer7-7 stopped at54 completed cells, pending slot99/cell100, carried54 at
124/64/-14, due/labour tick155558 unchanged through t169246. WorkYield holds a
pending physical effect. Job28 (worker7-13) remains PREPARED/0 cells. Summary
green/required conflicts0 does not reflect this scene conflict; no quarantine.
All21 Clearwater residents nourished, bread1270, depot full. Native tick query
20TPS target, mean2.5ms/P954.1/P996.0, sample100; not a long-duration guarantee.
Follow-up diagnosis establishes the failing cause operand: persisted field
witness cell100 contains WORK/handConfirmed=true/completed2of2, cause
harvest-cell:job:site-harvest-7-wheat-field-18:1:100, actor7-13, lease revision90613,
hand5->6. Current job25 expects harvest-cell:job:site-harvest-7-wheat-field-25:1:100.
This is an orphaned completed physical effect, not new player's obstruction,
food shortage or absent NPC. Read-only NBT inspection; no world bytes changed.
Original scope90613 was released08:56:17/r92967 after restart; later job18
scope102425 released09:02:20, job18 no longer active. Field witness survived.
Static connected gap: canonical confirm clears pendingCrop before the separate
physical witness acknowledgement; that acknowledgement runs only on HOT work
and looks up lastCompletedCropSlotIndex. Harvest release/restart barrier checks
pendingCrop and delivery, not retained WORK cell witnesses. COLD can advance
past the acknowledgement and the old job can retire, leaving the orphan.
Current conflict correctly rejects adopting another job's witness. The exact
pre-restart event interleaving was not retained; do not invent its revision.
No source edits/restart/reset during diagnosis; client stays connected.
Source private checkpoint3a776b3b implements the bounded native residency bridge;
focused18 tests/guards PASS10s, native ambient-physics5/5 PASS33s, detached
package/guards PASS9s. Deployed to preserved R23. Ordinary player visit/exit
settled farmer7-7's saved body absence and resumed the same job25 in COLD:
completed cells10->12, same UUID/cargo. The new reconciliation event did not
occur in this sample; do not attribute ordinary unload recovery to that bridge.
The prior b39e1e13 traffic correction is deployed; its actual request-to-passive-
yield acceptance remains OPEN (no live request observed).
Active cut: [body residency drain](docs/work-orders/PM-UAE-BODY-RESIDENCY-DRAIN-20261005.md).
All four accepted R22 performance source corrections are implemented in
[bounded HOT-path order](docs/work-orders/PM-PERF-R22-BOUNDED-HOT-PATH.md), then
retain the connected farmer/bakery/feeding acceptance objective.
User-requested deployment completed: clean3a776b3b now runs in preserved R23;
startup/identity/recovery/feeding checks pass, not full graphical acceptance.
[Execution protocol](docs/engineering-agent-protocol.md) owns workflow.
No epic completion: exact-new-build integrated graphical acceptance remains open.
Detailed prior evidence: [preserved ledger](docs/archive/continuity-before-uae811e-recovery-closure-20261005.md)
and [R21 findings](docs/frontier-v3-r21-connected-execution-findings-20261005.md).

## Authority and repositories

Implementation Git root /home/rd/proj/pm-f06r3-facility-lane-recovery,
branch feat/baker-carry-orders-20260926; Gradle root pale-mirror/.
HEADace0ccb5ffb04cf8a3fc44d1550a8fc95253df91, clean private service-access checkpoint;
state layout248, filesystem store format2, field witness8. All four accepted performance caller
paths are connected; no scene-owned body or permission relaxation.
Clean detached package checkout /home/rd/proj/pm-uae-r21-common-body-release-20261005
now atace0ccb5, clean. Scoped detached recovery/guards/JAR PASS10s;
current artifact/service identity is the service-access cut above; field-acceptance
package log is historical. Preserved R24; tree9bc4da9565351804f46d904b473a00791aee0a5c.
Governance is this directory; its existing changes/findings are uncommitted.
Private source checkpoints, verified test deployment and scoped test-world
recreation are authorized. No push, unrelated operations or subagents.
The current acceptance layout requires fresh R24; R23 remains historical
diagnostic evidence. Do not open an older schema or add a compatibility bypass.
Ordinary scoped source fixes/tests need no new permission.
Original pack /home/rd/proj/minecraft: only untracked .f0v-baseline/.
Original nested pale-mirror:23 pre-existing dirty entries, untouched.
Both separately inspected this turn. Do not stage/migrate either history.
Optional repository-context index targets a stale checkout; direct source is valid.

## Source changes and architecture

Current3a776b3b: exact current common-body probes can requeue vanilla HIDDEN
entity-section save/unload when ready terrain is absent and its native holder
is INACCESSIBLE/absent. Loaded or pending FULL/ticking holders cannot be hidden.
No direct body removal, COLD bypass, family inference or schema change. Existing
native write/removal/sync/read evidence and declared family checkpoint remain
mandatory. The engine notification history producing the old ghost is unknown.
Work order: docs/work-orders/PM-UAE-BODY-RESIDENCY-DRAIN-20261005.md.
Focused eligibility2/lifetime7/departure-persistence9 PASS; native physics5/5
retains loaded physical custody under presentation closure. Live sample below
proves ordinary body absence-to-COLD progress, not new bridge invocation.

Current b39e1e13: bounded common native traffic evidence distinguishes living-body
obstruction from terrain/scope/budget failure. Ephemeral requests address exact
actor/body epoch/UUID/observed bounds under the original requester's permission;
only passive PRESENCE independently adopts a supported reachable courtesy move
under its own current UAE permission. No active-worker commandeering, teleport,
second activity queue or durable movement schema. Body-aware canReach matches
execution; waiting targets reconsider with bounded probes; idle destinations leave
standing clearance. Native status/reason/targets/blocker epochs are read-only
actor diagnostics. Architecture records source adoption, not closed live acceptance.
Work order: docs/work-orders/PM-NAV-TRAFFIC-YIELD-20261005.md.
Focused final checks/guards PASS47s; native local-navigation23/23 PASS28s.
The first new native enclosure fixture failed without onGround initialization;
corrected the fixture, no provider check/assertion weakened. Diagnostics initially
failed the1000-line guard; extracted a formatter rather than raising the ceiling.
Full matrix not rerun; unchanged coverage reused. Native query success does not
establish actual participant yielding and consuming in the live world.

Earlier connected repair: shared denied-occupant clearance; prepared effects
settle under original witnesses rather than acquiring a new service turn;
common indexed-body readiness precedes activity HOT; supported target settling
uses the existing permission-fenced navigator, never teleportation.
5f55 registers meal/production/harvest access-demand Strategies. Families own
stages, claims, pending effects and semantic completion; the shared arbiter only
arbitrates immutable typed actor/owner/point demands and witnessed spatial exit.
Architecture, execution semantics and claim-specific negative gates retained.

f1e6 closes three actual seams: scene handoff no longer writes HOT pose;
work interruption delegates to the declared actual UAE family checkpoint rather
than a scene-membership veto; ownerless AmbientActorObserved command/event/codec
removed. Pending physical effects still fence yield. Suspended field/bakery scopes
drain without taking successor actuation permission or deleting the common body.
Jobs, cargo and actor identity retained.18 registered consumers remain adopted;
cohort families explicitly TERMINAL_ONLY, not unexplained kind-wide defaults.

Latest811e477e fixes a real recovery contradiction found by native gate:
UNKNOWN ambient processing called release as a probe, closing the restored
actor's scope before normal recovery. Now it recognizes the indexed same-
incarnation body; independently saved departures keep their separate body-owner
protocol. Native2/2 confirm recovery with the same restored body/UUID.
Cargo single-successor test is batch-isolated from neighbours releasing equal
stacks; production ambiguity rejection/custody/quantity assertions unchanged.

## Verification: retain failures and reuse unaffected coverage

First full f1e6 gate: Java54483 FAILED16m16, Frontier1217/10 failures,
NeoForge685/0 failures; native93834 FAILED11m11,419/2 required failures.
These are NOT retroactively labelled passing runs.
Full reports preserved before overwrite in implementation Gradle
build/r21-connected-service-fix/f1e6-terminal-gates/; parent logs
uae-source-closure-check.log and uae-terminal-native.log.

All identified failed subjects now addressed with focused checks:
- Ambient restart reclaim78912 PASS34s/all2; cargo95798 PASS3m47/all19.
- Java80935:41 Frontier/2 failures,20 NeoForge/0 failures. The remaining2
  exposed an old test constructor dropping unrelated scout execution references.
  Replaced by withChanges; TerminalLogistics98269 PASS37s/all4 plus6 architecture.
  All failed broad-gate classes now pass by combined focused coverage.
- Other Java fixture contradictions: actual shipment ordinal12 vs obsolete14
  (read-only seed41/91 probe); hive review's4 registered presence activities;
  schema247 vs246; obsolete autonomous construction WAL must be rejected;
  generic-hand negative requires independent modeled body admission.
  Pinned scenario identities updated consistently; Node identity checks5/5 pass.
- Guardrails, compiled/pilot/package and architecture/actuation checks passed.
  No repeated whole matrix and no runtime validator weakened.
- Clean detached811e package11545 PASS10s: guardrails/JAR/verifyPackagedJar.
  SHA512 e9d1d73806e09c2bb81d948a7cd74d76fc88d1e1cda8c8d1597fd27852c3f14ee21847518f0b972d3bfc61cb6aa803d64ae87efcab55ed0c9c7d295dd6673d8b.
  JAR pale-mirror-neoforge/build/libs/pale_mirror-0.3.0-SNAPSHOT.jar.
These remain source/component evidence, not811e live acceptance.
Whole/Java gates and GameTests are terminal; subsequent ordinary pilot evidence below.

## Exact811e declared ordinary-player evidence

Worker-meal isolated scenario23396 PASS: client run
c148ffa6-5e4e-441b-b813-ce68548f5d1f, world
v3-disposable_resident_worker_meal-3d58cf60, seed125, game25592/RCON25593.
Clean811e source identity verified; resident1-13's active FIELD job yielded to
HUNGRY/EAT, actual bread64->63, NOURISHED/WORK then terminal intentCONFIRMED,
field GROWING/no active work.12 actions complete; job/worker/receipt correlated.
Normal stop/durable save confirmed03:52:27+05; exact server4172461/client4173187
absent/ports closed. World deliberately preserved, R21 untouched.
Receipt build/r21-connected-service-fix/811e-worker-meal-native.json.
Both frames personally inspected: dark/distant/HUD, NOT clean visual acceptance.
Disposable lite is not full-pack or3farmers/2bakers acceptance.
Bakery811e isolated scenario20319 failed at action7 BEFORE restart:
actual depot pickup and station load succeeded; the local baker exists3 blocks
away but LOS=false. Source-plan probe shows camera was outside behind the wall.
No vanished actor or failed production inference; no assertion weakened.
World v3-disposable_bakery_full_cycle_restart-e9422b4f preserved, server4179576
absent and ports25592/25593 closed after graceful save03:55:42+05.
18553502 changes only declared camera offset to a free interior viewpoint.
Focused declaration validation/diff checks pass. Targeted restart71027 PASS3m07:
all13 actions, real depot pickup/station load/80 owned processing units/station
unload/depot delivery, final64 bread and OBSERVED_CURRENT depot; same retained
job survives graceful save/restart. Receipt uae-bakery-restart-camera-native.json
under the same evidence root.
World v3-disposable_bakery_full_cycle_restart-77564a25 preserved; ports closed.
Actual frame opened: station and baker are visible, framing clips his head;
this is narrow native evidence, not clean full-pack M3. Source18553502 is clean.
Prepared environment rebuilt incrementally in1s to bind that identity.
Concurrent two-farmer HOT/COLD/restart37618 FAILED at action9 before restart.
Both admitted HOT and semantic crop progress passed; worker1-1's scene closes,
worker1-13 remains DRAINING with5 carried wheat. Preserved world
v3-disposable_concurrent_field_harvest_-86101efd; graceful save/stop confirmed,
ports closed. Receipt failure bundle/log under same evidence root.
Offline verified snapshot147 + exact vanilla entity NBT: both bodies RUNNING,
same execution/UUID, alive/onGround; first has5 wheat, no departure/carrier conflict.
Diagnostic83394 confirmed familyReady=true/storagePending=true/indexed=false;
same failure on the other worker. Static vanilla lifecycle + saved NBT establish
the cause: hasChunkAt/getChunkNow are ticket/status-gated before final entity
save/removal, so physically supported farmland63.9375 lost its support witness
and no departure was captured. Body remains alive; UUID absence is not loss.
Terrain-event-only native13583 failed the same gate; reverse callback order.
Current repair's departure-only read uses the actual full object still held by
the visible/pending-save ChunkHolder, no load/future join. When terrain leaves
first, a primitive object-bound contact is captured from the outgoing LevelChunk
and existing hidden sections; it requires unchanged physical XYZ, reobserves
loaded geometry and is invalidated at join. All identity/residency/hand and actual
entity-write/sync/return-read fences remain mandatory. No canonical pose guess.
Generic scene release now delegates to explicit family-keyed resource Strategies,
not crop/bakery jobs. Shared hand helper reads physical evidence only. Missing/
foreign registration fails. Unused ambient tracking-end no-op and obsolete
body-retention policy removed. Component75629 passes41 checks/guards in25s;
no broad rerun. The last accessor compile passed native prepare, but89260 startup
failed: Mixin accessor interface incorrectly also contained a default helper.
Move the helper outside that interface; native66646 then captured the missing
departure but failed waiting for its saved marker. Static source traced ordinary
stored-chunk callbacks publishing raw evidence only; acknowledgement awaited
autoSave/saveAll. The completed-store callback now confirms only positive
departure batches (body/ambient/scene and cargo), waiting on actual recorded write
futures + sync and rechecking current proof, never granting global adoption/cleanup
absence evidence. Common body and cargo release also fence the reservation window
before vanilla's durable return-read marker. Focused19816 passes44 checks/guards
in39s, then the final small read-fence adapter compiles in native prepare.
Declared native84888 PASS: uae-positive-departure-concurrent-native.log;
both workers advanced in HOT; both scope exits completed within2s after the
ordinary player left04:38:47, without saveAll/rejoin. Graceful save completed
04:39:02; both workers then advanced after restart and completed their jobs.
At04:43:43 both intents CONFIRMED, field GROWING with no active jobs,
depot128 wheat (bootstrap64 + harvested64), claims empty. Normal stop/save and
ports closed; world v3-disposable_concurrent_field_harvest_-87e17a68 preserved.
This closes the previously failing ordinary unload/restart path, not full-pack M3.
Final read-fence/guard focused24868 passes11 checks in37s; earlier unchanged
affected coverage remains valid. Bakery native56230 failed its initial fixture:
the declaration retained an obsolete job/lot ID. Its failed world is preserved;
the task-owned client was stopped, then server normally saved/stopped04:48:06.
Correct the declaration to the profile's existing explicitly named development
job/lot, not a runtime fallback. Native61453 then FAILED its natural-COLD boundary.
Saved NBT proves the exact baker alive with64 wheat, airborne Y64.766/onGround0.
Static source: ordinary NoAI gravity registration still lived only in ambient
admission/processing. A directly scene-created worker lost all gravity when its
native path stopped, froze unsupported, and correctly could not certify departure.
Move idempotent gravity registration to common body join/confirm/inspection;
remove ambient registrations. Existing native-path bridge still avoids double
gravity, support/write/identity safety unchanged. First focused command99049
failed before execution because I named a nonexistent compile task; corrected
72159 passes12s (7 body-lifetime +3 architecture checks, guardrails and pilot
compilation). Native26002 still FAILED the same departure; retained NBT shows
Y65/onGround1, no contact at the observed block, no receipt. World e11767e3 saved
normally04:56:13. Gravity registration is necessary owner closure, not sufficient
for natural unload during a jump. Actual entity ticking can stop before landing.
Static source also shows offline saved witness already accepts explicit kind2
unsupported pose, whereas final callback accepts supported poses only: inconsistent
custody semantics. Final unload now captures the common classified actual pose,
not a future grounded checkpoint; live inspect/arrival remain supported-only.
COLD route/station eligibility, exact NBT pose, hands, write/sync/read fences stay
independent. No teleport, landing force or historical support. Focused7004 PASS12s:
19 body/storage/architecture checks, guards/pilot compile. Execution semantics and
findings record this deliberate boundary clarification. Corrected native bakery
story40533 failed its next boundary: depot PREPARING/DEPOT_PHYSICAL_AUTHORITY.
Natural body/scene release now passed within3 seconds; retained failed world
a40c7749 normally saved/stopped05:04:19. Static common-container cause:
fenced catch-up slots were written, but confirmation awaited another discovery
turn after ordinary unload. Reference owner now writes and confirms the actual
slot/provenance image in the same loaded turn, remembers that witnessed epoch,
and no longer repacks an emitted HOT mutation without a new projection fence.
All8 reference projection GameTests90768 PASS; guards pass. New declared bakery
native52756 passed all12 actual bakery actions (pickup, natural release, COLD
route/station work,64 bread/empty claims and OBSERVED_CURRENT on reentry), but
FAILED final cleanup: durable-save acknowledgement absent; task JVM152710
busy-looped inside vanilla ChunkMap.scheduleUnload/processUnloads at stopServer.
Cause attribution unconfirmed, no timeout/vanilla patch. Runner retained the
world/failure and stopped only its exact JVM; all25592/25593 ports closed.
Client action manifest is OK, whole isolated run is NOT PASS.
Latest-source worker-food native28518 PASS/all12: same resident1-13/exact field
job yielded HUNGRY/EAT t16123, bread64->63, CONSUME t16395, NOURISHED/WORK
t16415, harvest intent CONFIRMED t16967. Native world4cfde06c normally saved
05:12:06; server159515/ports25596/25597 closed. Receipt
uae-connected-worker-meal-native.json/.log. Both frames personally opened:
dark/distant/HUD, not clean M3. No live/new-world/deployment claim.
Final focused40181 PASS19s/59 Java checks (9 Frontier,50 NeoForge) and guards.
Private checkpoint8f375 source content equals the native worker-meal recorded
dirty source byte-for-byte, independently checked by fingerprintPreparedSource:
24feadce0fe730c2014dd1bb11812d444ec4118be55a9f4d402a9cd7fb37cde9.
Build-local receipt8f375-connected-source-checkpoint.json owns exact claim limits.
Both implementation and clean release trees clean; no push. Governance WIP kept.
All failure bundles/worlds retained, R21 untouched. Findings document details.

## Actual live server and prior connected product evidence

Current R24 source/artifact/service/client/protocol observations are recorded at
the top of this ledger and in PM-FIELD-WORK-ACCEPTANCE-20261005.md.
The following R23 evidence is historical, not the current runtime identity.

Historical update09:57:18+05: preserved frontier-v3-uae-r23-20261005, seed20260918065;
installed/hosted3a776b3b with the current SHA512 above. Old580830/580858 normally
saved all dimensions and stopped09:57:00, ports closed before install. No world
deleted. Pack/checksum installer and fresh exact deployment verification PASS.
far-frontier-v3-live.service invocationb74bba45d0e44b3c8663038bed1150c0,
launcher694530, start epoch1791176238, ready09:57:29/runtime09:57:31.
Full-pack PMTestPilot joined09:58:00, visited140/68/-2, disconnected09:58:26.
Task clientpm-r23-body-player.service is stopped; private Xvfb695135 absent.
Farmer7-7 retained the same epoch5/body/job25. After natural chunk unload:
r242130/t147583 physical recovery RETIRED/RESUME_COLD/observed-saved-body-absence;
r242727/t147893 completed cells12 (was10), carried12, nextslot206, active work
rate1330 and future cold due147945. No PMV3_BODY_RESIDENCY_DRAIN event observed;
native reconciliation activation remains unverified in live evidence. Do not
force a ghost, teleport an NPC or loop for confidence. Summarygreen, required/
inventory/replica conflicts and incidents0. Attribution drops in performance
view mean it is partial; no speed/stable-TPS claim. Startup optional-mod warnings
and connection reset at stopping the task client are not simulation failures.

Historical traffic update08:55:53+05: preserved R23,
installed/hosted b39e1e13. Normal save/stop of old
0299 completed08:55:37; old479478/479502 absent before install. Previous JAR
recoverably archived by installer, no world deleted. Publisher/pack/checksum
installer and fresh exact deployment verification PASS. Java22/NeoForge21.1.248.
far-frontier-v3-live.service invocation b79ef5e4c7e649929245093513e95a63,
launcher580830/actual Java580858, start epoch1791172553;
dedicated ready08:56:04, v3 runtime started08:56:06.
PMTestPilot full-pack login08:59:47, ordinary Clearwater visit recovered indexed
bodies. r101498/t78210: medical worker7-17 HUNGRY/MOVE at132/64/14;
r102550/t78672: same UUID NOURISHED at126/64/12, depot521->518.
r103109/t78957:21 nourished/0 hungry,0 active meals, bread579; subsequent
r104172/t79518 green, required/inventory/replica conflicts and incidents0.
Three current harvest jobs17/18/19 present; farmer7-1 physically on field.
No PMV3_TRAFFIC_YIELD request adoption observed in this finite live sample.
Original logistician7-6 had already eaten at08:55:35 on OLD0299 before restart;
never attribute that recovery to b39e1e13. No synthetic NPC repositioning or time
advance used to manufacture a new obstruction. Courtesy live acceptance OPEN.
Task-owned full-pack pilot unit pm-r23-traffic-player.service stopped after the
finite check; private Xvfb:592 PID587904 is absent. Invocation was
9427cdd56bad473ab2fcb5a06ba46fe3. Server remains active. Final r106662/t80772
green,21 nourished/0 hungry; farmer7-1 moved from131/-18 to131/-10 on the field.
Frames build/r23-traffic-live-{1,2,3,4}.png inspected: loading terrain,
gravity-displaced floor, inside wall and underside views; none clean visual acceptance.
One startup/visit Can't keep up warning at08:59:59; no stable-TPS/speedup claim.

Historical initial R23 deployment below (not current artifact/process):

Current live deployment20261005: fresh world frontier-v3-uae-r23-20261005,
seed20260918065, installed/hosted clean0299c253 with SHA512 above.
Old R22 and its same-user full-pack client were stopped normally; R22 all
dimensions saved08:01:13+05, old server301595/client317327/Xvfb317020 absent,
ports closed before install. No world was deleted; old R22 is no longer selected.
Publisher, pack validation and checksum-pinned installer passed; previous JAR
archived under runtime .far-frontier-installer-cache/retired-pale-mirror/.
Fresh world received exact unchanged repository graybox datapack before start.
Java22.0.2, NeoForge21.1.248; source-tree metadata matches detached0299c253.
far-frontier-v3-live.service invocation3a7ea380a62440bf9d530e006a7a0f61,
launcher479478/actual Java479502, start epoch1791169314.
Dedicated ready08:02:04+05, v3 runtime started08:02:06+05.
frontier-v3-deploy-verify PASS: exact JAR/world/port25565/fresh records,
no new quarantine; runtime format marker is PM-FRONTIER-STORE-2.
Read-only r440/t225 then r441/t611 green:12 settlements/366 residents/48 bioforms,
required/inventory/replica conflicts and incidents0. Clearwater field GROWING
stage0;64 bread/21 nourished, depot UNMATERIALIZED before first visit, as expected.
This is deployment/startup evidence, not measured speed or connected acceptance.
Task-owned graphical pilot remains STOPPED; no client installer/config changed.
Implementation/detached source clean; pack only existing .f0v-baseline/ and
original nested23 existing dirty entries unchanged. No push.

Historical R22 deployment/evidence (not current): fresh world frontier-v3-uae-r22-20261005,
seed20260918065, installed/hosted fad218a0 with the SHA512 above.
Old R21 stopped normally (all dimensions saved, ports closed) at06:26:56+05.
Fresh world received the unchanged repository graybox datapack before start.
Publisher and checksum installer passed; previous JAR archived by installer.
far-frontier-v3-live.service active, launcher301543,
invocation355a3efdd34042c0b7ee6b33b9b7a9b5, start epoch1791163647.
Fresh deployment verifier PASS, actual new runtime started06:27:39+05.
Initial read-only R22 r604/t2623: green, required/inventory/replica conflicts
and incidents0. Clearwater site7 GROWING, no active work;64 available bread,
21 nourished; depot UNMATERIALIZED before a player visit. This is deployment,
not integrated graphical acceptance. Full-pack PMTestPilot now connected;
pm-r22-test-player.service invocationd23fcfb5f593436fbebfdf232a1e693c,
one task-private Xvfb:592 (317020). Source-client started from clean fad218a0.
First connection failed because the implementation's pack input was still the
old September pack (Better Combat required absent channels). Stopped that exact
client, synchronized its generated railway-client input with the current root
install-client.sh, checksums verified. Removed retired content dependencies;
hosted PM excluded by the Gradle source profile. Loader inventory PASS, actual
server login06:35:20+05. No code/schema change or server restart for this fix.
Ordinary exploratory player visit/advance (not checked-in integrated acceptance):
three jobs1/2/3 admitted at maturity21000. First absolute advance correctly
rejected at physical work admission; no bypass. Player left to overworld;
all scenes CLOSED, bodies UNLOADED, hands unbound, depot custody RELEASED.
Second ordinary advance reached26500; hold released before player returned.
At t27368 all3 workers progressing in HOT (3/2/17 accounted cells); all21
residents NOURISHED,0 hungry, bread64->43. No conflicts/quarantine.
COLD limitation still UNRESOLVED: jobs1/2 retained due21628/21641 and one
accounted cell until return; job3 advanced in COLD. No cause or repair claimed.
Actual screenshots inspected, exploratory daytime frame poorly aimed after
creative gravity, NOT M3. Receipts/frames in release Gradle
build/r22-connected-live/. Two terminal outcomes/restart and formal connected
graphical acceptance remain OPEN; deployment/feeding/progress do not close epic.
Full-pack client input is the implementation Gradle root's
pale-mirror-neoforge/build/runs/railway-client; use that absolute input from the
clean detached release checkout; now synchronized to current lean pack.
No older-world preservation requirement remains.

Historical R21 deployment/evidence (not current):
Server /home/rd/far-frontier-server, port25565.
World frontier-v3-uae-r21-20261004, seed20260918065; stopped, directory retained.
Installed/hosted5f55a808, SHA512
5e154dc38b877c4cbca01623fca69d2918200b718ebd9648823da75f797084caae0ac3f58419e6fc8ef3b1a0e42e7af705edafd8dbea9643cd27e62bc849d506.
Unit far-frontier-v3-live.service; rollback03:30:40+05, launcher4128534,
invocationeaf912954a774476b157adb59608cc1e, start epoch1791153040.
Fresh deployment verifier PASS03:31+05. Latest read-only r926147/t460237:
green, required/inventory/replica conflicts and incidents0. Clearwater has1336bread,
21 active meals/21 hungry in the older retained sample; latest summary alone
does NOT prove feeding. Live source/hash/world/unit unchanged, fresh rechecked.
No current graphical client. pm-r21-test-player.service stopped03:23+05;
prior launcher4064122/client4064593/daemon4064216 absent, private display:592.
Ordinary PMTestPilot UUIDbf39347d-cb86-3221-b6b7-7b89a1dcb4cf.

Actual old-build connected evidence (do not attribute to811e): all3 farmers
delivered64-unit batches/resumed/terminal physical receipts confirmed; both
bakers performed all5 transfers/processing stages and delivered successors;
21 nourished/0 hungry repeatedly. Farmer UUIDs retained through graceful restart.
Ordinary pilot freed storage by moving384bread to player inventory, no deletion,
canonical repair, NPC teleport or fast-forward. Oracle job30 PASS:TERMINAL,
but build-local diagnostic declaration, not checked-in formal integrated acceptance.
Later late-bound oracle correctly rejected terminal_without_observed_progress;
retained, not waived. Reviewed frames exploratory, not clean M3.
Repeated Can't keep up warnings remain unlocalized; no stable-TPS claim.

Attempted f1e6 same-R21 startup correctly rejected incompatible descriptor
inventory. R21 preserved, exact5f55 restored through publisher/checksum installer;
failed JAR recoverably archived. No decoder bypass/world repair.
Own earlier deploy chain mistakenly continued after missing Visuals input;
corrected, now gate every mutable successor on predecessor success.
Unchanged Visuals JAR is root hosted/pale_mirror_visuals-current.jar
(SHA5122fd468cb382d64fa62eaa2cb2239d7bd75c89a4a06c21ce1bf2a15f0775db02e5daf2591b91863b74d4dc87a90067ef714dd631e4174daf79c9caad78f994601).

## Current next boundary

The accepted orphaned field-work correction is implemented, privately committed,
scoped-verified and deployed. Leave the R24 server available, task client OFF
between checks per the current user rule. Whole connected farmer/bakery/feeding/UAE acceptance remains open;
do not infer it from this receipt-retirement sequence or start another proof
campaign for confidence. Investigate any new exact live contradiction on its
own connected source boundary, retaining the existing scoped evidence.

## Historical next-boundary notes and tools (R22/R23)

Read-only R22 lag diagnosis20261005: task-owned server JVM301595 profiled for136s
with JFR; recording stopped, no server/client restart or source/config change.
Evidence: implementation pale-mirror/build/profiles/r22-lag-20261005-0717.jfr.
Captured cumulative tick-debt warning7.24s, not an established single7s pause.
4136/4557 combined Java/native server-thread samples contain PM post-tick work;
these are stack-sampling counts, not exclusive CPU percentages. Board baseline
compile1225 samples rebuilds all stable object geometry when inventory/jobs/sites/
population identities change. Service-access availability799 samples repeatedly
gathers global family demands inside due-action eligibility checks; harvest waits
have no wake-key parking. Growth projection90 samples all in07:16:50–07:17:11,
overlapping112 ledger-save samples (83 in that window): each changed cell persists
the whole physical field ledger before/after effects. WAL separately forces every
record on the server thread. GC pauses total156.6ms/max65.3ms, no multi-second GC.
Client317327 uses llvmpipe/maxFps120 and consumed10–11 logical cores in6s sample;
host contention is evidenced, its exact contribution is unmeasured. No isolated
A/B or speedup claim. The accepted source corrections are implemented below;
the baseline capture describes the unchanged old live build, not new-build speed.

R22 performance cut0299c253: all four caller paths implemented in the active checkout.
Stable geometry/index survive stock/job/nutrition revisions; only eight selected
local boards format current facts. Growth publishes up to eight exact cell intents
before blocks, then independent results; no harvest/cargo protocol changed.
Demand memoization is bounded by immutable state/point; immutable depot port cache
is bounded. Registered activity/meal/harvest planners declare wake keys, and live
body release resumes the parked harvest without restart. Format-2 append-only WAL
segments bound bytes/records, checksum headers and payloads, group BATCHABLE force
inside a server turn and force the complete prefix before critical physical effects.
Turn exit and shutdown close the durability/lifetime boundary; snapshots precede
covered compaction. Old storage is explicitly rejected: future deployment needs a
fresh disposable world, not live R22 reuse. No client-FPS/config change or subagents.
Focused checks/guards PASS (final-focused2m05; field-boundary1m05; final-WAL20s).
Native field-turns14/14 includes individually recovered split physical batch;
ordinary save/stop finished07:54:56+05. Final store10/10 includes corrupt complete
header rejection vs a torn final frame and rollover/snapshot/compaction recovery.
Logs in implementation pale-mirror/build/r22-perf-{final-focused,field-boundary,wal-final}.log.
Clean0299c253 JAR/verifyPackagedJar PASS16s (r22-perf-package.log).
Artifact implementation pale-mirror/pale-mirror-neoforge/build/libs/pale_mirror-0.3.0-SNAPSHOT.jar;
SHA5127953fd3c7439fffce16b792cd9f4dfbbaf18b073f42f01c98979a3020c7cfe58efb53ecbb7ca0b4e98d6864df7f42937adc6c42e19a743bf82c33deb1427c9b2.
These are source/component evidence; live speed and connected full-pack acceptance
remain unclaimed. R22 was unchanged during implementation; subsequent authorized
R23 deployment is recorded above. Focused GameTest server is stopped.
Implementation is clean, no push; original pack/untracked baseline and nested23
pre-existing dirty entries unchanged; detached release now clean0299c253.

Verified b39e1e13 now runs in preserved R23. Current courtesy work order owns the
remaining actual yield discriminator; broader connected acceptance remains open.
No long confidence campaign waiting for an incidental crowd, no reset confirmation.
Do not launch a
confidence campaign or manufacture cleanup work to keep the goal busy.
Current inspected boundaries:18 explicit activity registrations with mandatory
body checkpoint ports; one ACTOR_BODY producer; common controller alone creates,
positions initial bodies and discards fenced/dead incarnations. Scene handoff
closes presentation without writing pose; work-yield delegates registered family
checkpoints; captured actuation validates current execution/body generation.
These inspections do not establish full-pack integrated acceptance.
Historical blocked audit reconfirmed clean implementation/package fad218a0,
then-old5f55 live artifact and closed native25592/25593. That world-switch
authority gap is now resolved; repeated narrow runs cannot close the remaining
full-pack criterion.
The isolated bakery shutdown failure is now closed by fad218a0: vanilla's
always-true shutdown budget could consume the same immediate unready retry
forever, starving outer generation/dependency progress. Only selected-v3
natural shutdown drains at most the observed initial queue count per pass;
callbacks/readiness/refcounts/write/ack/hasWork remain unchanged. Normal runtime
is untouched. Three focused queue checks/guards/pilot compilation67099 PASS10s.
Same declared bakery story88780 PASS/all12 plus normal durable save05:23:42;
server188104/run148fa408-903e-4369-89e1-0a30d0b176fc and client188884 absent,
ports25592/25593 closed. World acaaeb68 retained. Receipt
uae-bounded-shutdown-bakery-native.json/.log; source content
41d84906de1cf31dffd08733ca7f42447677282217ca407a6578e4ef7a3db697
is identical to committed fad218a0. No timeout or failed evidence waived.
No measured speed/full-pack/live acceptance claim. Canonical architecture
records this narrow adapter boundary; findings own the diagnosis and results.
Next: ordinary full-pack client, checked-in relevant declarations
(concurrent-field-harvest-restart/resident-worker-meal/bakery-full-cycle-restart
or coherent integrated extension), semantic progress and readable reviewed frames.
Verify3farmers/2bakers, work→food→resumption, two terminal cycles, identities/cargo,
HOT/COLD and graceful recovery. No outcome-forcing diagnostics or new blanket proof campaign.

Read-only build/live-r20-read.mjs takes space-separated suffixes:
summary; 'settlement settlement:7'; 'actor resident:7-1'; 'site site:7-wheat-field'.
Admin build/r20-purpose-admin.mjs only list/save-all flush/stop and ordinary pilot
camera; no canonical/NPC/resource repair. RCON25575, game25565.
Pack publisher scripts/publish-client-artifacts.sh; checksum installer
scripts/lib/install-hosted-pale-mirror.sh; scripts/frontier-v3-deploy-verify.sh.
Java22 /home/rd/.local/share/far-frontier/java/temurin-22.0.2+9/bin/java;
scripts/run-server-java22.sh. Server transient unit disappears on stop.
Capture uses scripts/visual-audit-x11.py/ordinary F2; xdotool absent.
Receipt f1e6-source-closure-verification.json records rejected deployment and
original failed gates; latest811e correction receipt and findings track closure.
