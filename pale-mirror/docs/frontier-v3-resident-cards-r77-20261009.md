# R77 named residents and settlement inspection delivery

User authorized deployment2026-10-09. Main alone; no subagents or active goal.
Implementation and affected verification are recorded in
[the work order](work-orders/PM-RESIDENT-CARDS-20261009.md).
This is a player-test deployment of the named-resident/card slice, not whole
0.3 release acceptance or renewed farming/caravan lifecycle acceptance.

## Frozen source and artifact

Clean detached source `/home/rd/proj/pm-resident-cards-r77-release-20261009`,
commit `2b4b0e4600ebfcab155f9997d4bca1fe0f3d77e8`, tree
`8b2a10a0cd8d8a8efd5cbab39ac67406d2ca9d6b`.
Private local ref `refs/pm-releases/resident-cards-r77-20261009`; no remote push,
branch advancement or staging-index mutation in the implementation checkout.
Its branch remains63a7c011 with task WIP preserved. The two private release
objects freeze the verified task, then fix the full-pack pilot's launch flag.

Pale Mirror SHA512:
`7618ce26dcb69efca602fc2d19e4c09e288611d03c84e7ab79ad94168c59c2a44d469719c983323bfc8ea0e2e0b29e8c570b3385e713d6aab1b94302cfe5135b`.
Unchanged Visuals SHA512:
`2fd468cb382d64fa62eaa2cb2239d7bd75c89a4a06c21ce1bf2a15f0775db02e5daf2591b91863b74d4dc87a90067ef714dd631e4174daf79c9caad78f994601`.
Clean release guardrails/JAR/package passed11s; windowed release rebuild also
passed11s. Reused affected unit/recovery and native card evidence; no unchanged
farming/caravan matrix rerun. JAR comparisons against verified WIP differ only
in build-owned source provenance, not packaged code/resource entry CRCs.

Pack validation passed. Published with `publish-client-artifacts.sh`; installed
with `install-server.sh`, then its common checksum-pinned PM installer after
the harness-only snapshot update. Hosted endpoint, installed JAR and source
artifact checksum agree. Preflight validated clean source/pack, Java22, selected
world and profile; post-start `frontier-v3-deploy-verify.sh` passed for both starts.
Matching clients obtain the card-v2 implementation through the ordinary updater.

## Runtime

Runtime `/home/rd/far-frontier-server`, `far-frontier-v3-live.service`,25565.
Fresh world `frontier-v3-resident-cards-r77-20261009`, seed20260918065, snapshot263,
existing trade-playtest-r3 ruleset, Java22, view8/simulation6, heap4–12GiB.
Datapack installed before genesis. Final start1791534455, invocation
`0193cdc915124847b39c0f34bfb160ae`, wrapper3982723/Java3982751.
The short second restart retained the same new R77 world; both stops used
acknowledged ordinary save-all flush/stop. Initial canonical holds released.

Latest inspected summary instant6325/revision2581: status ok/verdict green,
366 residents,12 settlements; required/scene/inventory/custody conflicts all0.
This is bounded current health evidence, not a long-duration TPS/feature claim.

## Actual full-pack player inspection

Checked-in `live-resident-townhall-cards.json`, full-pack source is the installed
server's filtered client inputs; required mod inventory admitted, client20FPS,
physical DISPLAY=:0. Report `build/r77-live-cards-windowed.json` in the
implementation Gradle root, run `d7a266d5-a2aa-4601-90b8-ebdea2708c19`, PASS71s.
Ordinary empty-hand hall-block and resident interactions delivered both cards.
Main inspected both exact rendered frames in the release Gradle root:

- `build/frontier-v3-scenarios/live_resident_townhall_cards-d7a266d5-a2aa-4601-90b8-ebdea2708c19-live-townhall-finances.png`:
  treasury100,held0,available100,credit0; citizens39,hungry0,bread64,expeditions0.
- `build/frontier-v3-scenarios/live_resident_townhall_cards-d7a266d5-a2aa-4601-90b8-ebdea2708c19-live-resident-inspection.png`:
  Iris Brooks, Northwatch, current task/role/activity, all six skills/eight
  abilities, actual hunger multiplier/nutrition and work modifiers readable.

Earlier full-pack startup failed before joining: retained --fullscreen caused
GLFW65540 invalid window size0x0 and a blocking tinyfd/zenity crash dialog.
Thread evidence `build/r77-client-threads.txt`; failed run `build/r77-live-cards.json`.
Removed only that launch flag, matching the already-windowed lite pilot. No
simulation workaround or weakened assertion. Corrected run completed and its
task-owned client/Gradle exited; no private display or profiler remains.
One recvAddress Connection reset by peer at the pilot's final disconnect is a
transport-close record, not a PM invariant/quarantine; postdisconnect summary
remains green. No automatic repeated confidence campaign.

## World and repository disposition

R76 saved/stopped normally; old Java3801108 exited before installation. Its exact
45MiB disposable world was moved to the desktop trash after healthy R77 startup:
`/home/rd/far-frontier-server/frontier-v3-shared-storage-r76-20261009`.
It is recoverable from trash; no schema migration or separate world backup.
Installer recoverably archives displaced PM JARs. Evidence/histories retained.
Outer pack retains only unrelated `.f0v-baseline/`; original nested source keeps
its23 unrelated WIP paths. Neither tracked tree changed. No speed/spacing change.
