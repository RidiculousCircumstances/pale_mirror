# R64: continuous caravan pace

2026-10-08. Main executor alone; no subagents. Scope: frequent brief caravan
stops, not a general server-performance or production-conflict campaign.

## Confirmed causes and changes

R63 live logs repeatedly stopped advancing members for GROUP_PROGRESS_STRETCH.
The gate compared discrete route vertices and native STOP discarded the path.
The shared native route follower also braked at advisory intermediate hints.

- GroupTravelCohesion now projects precise observed feet onto route segments and
  emits a positive TravelPace for ordinary elastic separation. No physical leader.
- The existing maximum-stretch bound remains a hard hold. Its exact-command
  local hysteresis resumes at half normal spacing rather than toggling at the
  same stop threshold. Mission/stock holds retain their own authority.
- The common navigator converts requested distance rate to bounded native
  MoveControl speed, refreshing an accepted path without replacing it or changing
  movement attributes. Calibration is flat-ground Minecraft 1.21 physics; jumps,
  collision and individual capability remain native, not promised exact timings.
- An intermediate hint keeps momentum and installs its successor in the same
  provider refresh. Only a final station reports semantic arrival and brakes.
- Sparse COLD journeys keep the declared base rate and existing bounded prefix;
  no new pose store, persisted latch, schema migration or per-tick WAL recording.
- Read-only group diagnostics expose requestedPaceBlocksPerTick. This is a
  requested rate, not measured physical velocity or the actual native hold latch.

## Verification

Active checkout: /home/rd/proj/pm-f06r3-facility-lane-recovery.
Source: 3f251f21bab4d59e93900327fe268208a6e6fb7b, clean; no push.

- ExpeditionSupplyFlowTest: three checks passed, including added positive-pace,
  hysteresis and fractional-position assertions in the real expedition flow.
  AutonomousGoodsTrade checks also passed. No full matrix was launched.
- Final focused run: UnitGroupTransportTest four checks, FrontierArchitectureTest
  seven and twelve NeoForge pace/scope/route/UAE architecture checks passed.
- runFrontierV3SceneGameTestServer with frontierV3GameTestSlice=local-navigation:
  all 26 required tests passed, including real intermediate-hint motion/arrival.
- guardrails, jar and verifyPackagedJar passed in the detached release checkout:
  /home/rd/proj/pm-caravan-pace-r64-release-20261008.

Earlier attempts are not positive evidence: a concurrent compile invalidated a
test JVM's classpath; the new physical fixture initially had an incorrect scope,
an overstrict path-only centering assertion, and overlapping tiny-template bounds.
The final fixture uses the interior of a 38x48x38 template. Product obstacles and
arrival/authority checks were not weakened to accommodate those fixture errors.

## Deployment and remaining limits

Preflight, checksum-pinned publication/installation and fresh startup verification
passed. The previous process saved/flushed and exited normally before replacement.
Runtime: /home/rd/far-frontier-server, far-frontier-v3-live.service.
Start: 1791447619; invocation f5f35cb7b84048f99d13cbfcc6768e31; wrapper PID1166949.
JAR SHA512:
e86888fdc75a344cded6122ce72b9885fc4bc2e3b130da1dd7ce362c5d8fccf129480412b7194a693c448b30b77de8658cda3eb629936939de7cc0a2020ac346
World retained: frontier-v3-pocket-release-r63-20261008, seed20260918065.
No reset, canonical repair, time skip, client installer change or push.

Read-only post-start group cuts expose positive rates 0.05/0.03333/0.01667 for
ordinary spacing and a hard spatial hold at actual excessive separation. These
are COLD/unobserved actors, not a new graphical HOT smoothness acceptance.
No task client/display was started; no player was online at the final read.

The retained world already had three production scene conflicts before this
deployment. Post-start requiredConflicts=0, inventoryConflicts=0, sceneConflicts=3;
runtime is serving and not quarantined, but its aggregate verdict is blocked.
Those unrelated incidents and historical TPS lag are not claimed fixed here.
Graphical full-pack caravan observation and measured performance remain open;
this delivery is not a HUMAN/M3/full-trip visual acceptance claim.
