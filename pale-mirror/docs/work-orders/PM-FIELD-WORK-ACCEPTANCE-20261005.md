# Field work: durable acceptance and physical retirement

Main alone implements the user-authorized systemic fix. No subagents or push.
This supersedes the previous cut's preserve-R23/no-schema restriction: the
accepted fix needs a fresh disposable world, canonical schema248 and field
witness format8. R23 remains diagnostic evidence, not a world to heuristically heal.

## Established contradiction

Clearwater job25, farmer7-7, stopped at cell100 with54 completed crops. The
persisted physical cell contains a complete2/2, hand-confirmed effect from
job18/farmer7-13, original scene revision90613, hand5->6. Its cause is
`harvest-cell:job:site-harvest-7-wheat-field-18:1:100`, not current job25's cause.
No new path, hunger or obstruction defect is inferred from that symptom.

Canonical confirmation previously cleared pendingCrop while physical retirement
ran only on the next HOT work turn, addressing lastCompletedCropSlotIndex.
Release/restart checked pendingCrop and delivery but not accepted-unretired work.
COLD or later work could advance that cursor, then retire the job and strand the
old physical effect. The historical event interleaving is not available; these
contradictory source paths and the exact persisted operands are established.

## Owned protocol

1. Physical cell writes and, for harvest, the exact actor-hand increment are
   witnessed and persisted under the original cause/actor/body/authority.
2. Canonical HOT progress is durably accepted with one bounded immutable
   ResourceSiteHarvestWorkAcceptance: exact receipt plus before/after transition.
   COLD work and a physically skipped cell create no invented physical receipt.
3. The registered resource-site executor retires one exact acceptance per turn,
   independently of HOT scene, next selection, current hand or chunk residency.
   It validates the original completed physical pair; no new block/body write.
4. Physical retirement persists one exact seal per CellId, replacing only its
   preceding seal, then submits the registered canonical acknowledgement.
   A crash in between is replay-safe only with that exact seal. An empty pending
   field is not evidence. Foreign causes, incomplete effects and missing owners
   fail visibly, never disappear as a repair fallback.
5. The owning field capability, scene/restart barrier, COLD continuation and
   terminal retirement retain the unacknowledged obligation. Unrelated cell
   loss/growth preserves it. The old last-cursor acknowledgement path is removed.

No scene, generic activity coordinator or diagnostic layer acquires field
business logic. Existing actor/resource custody and physical permission remain
the only writers of their respective facts. Receipt retirement never accrues
wheat, moves an actor or resets a plant.

## Scoped verification and delivery

Focused pure checks cover owner/payload registration, receipt snapshot/WAL
roundtrip, wrong evidence, no repeated yield and pending-effect checkpoints.
Physical witness checks cover paired hand completion, exact foreign rejection,
persisted seal recovery and missing-seal refusal. Scene-release regression covers
accepted work after pendingCrop cleared. The relevant native plant receipt slice
checks real block observations against independent canonical growth.

After those checks, checkpoint and package from a clean detached identity,
deploy a fresh R24 through pack scripts, and inspect ordinary full-pack work
with the existing test client. This is a private defect correction, not a new
whole-epic proof campaign or automatic graphical acceptance. Append exact results.

## Implemented and verified cut

Private source checkpoint00ec6962ea124996f13af8ba8716479739ede3b6,
treef1d4abfbb7afe3c0f0373a502e4fd5ea9f58c6e5; implementation and detached
package checkout clean. No push. Canonical schema248 and field witness8.

Focused Frontier45 semantic/codec/catalog tests and6 architecture tests PASS.
NeoForge witness16 PASS; release barrier2 PASS after correcting the new fixture
to use its prepared job and successor generation (not weakening production).
Guardrails PASS. Logs under implementation pale-mirror/build/:
`r24-acceptance-focused.log`, `r24-acceptance-focused-final.log`,
`r24-acceptance-release-barrier.log`. Failed intermediate fixture runs remain
failed evidence; combined affected coverage is reused, not a confidence rerun.
Native field-turns14/14 required PASS54s, normal save/stop; log
`r24-acceptance-native.log`. This is real block/field evidence, not full-pack M3.
Detached guardrails/JAR/verifyPackagedJar PASS21s; log
`r24-field-acceptance-package.log`. JAR SHA512:
fdfeb248e85763b7d8878d01f832b1b1f3fb0ab4047a7e1f9e76e8c5a97c807642195fd94ff894669095a37d8059db2797cda9762c0e642f17eea23dccc254d9.

R23 saved and stopped normally10:39:11; server694554 absent, ports closed,
task-owned player/display stopped. R23 remains for exact diagnostic evidence;
no world deletion or repair. New world frontier-v3-uae-r24-20261005,
seed20260918065 installed through pack scripts; Java22/NeoForge21.1.248.
Service invocationd77d96dfef564a169052a81e8555d717, launcher780333,
start1791178786, dedicated ready10:39:57/runtime10:39:59. Exact deployment
verifier PASS, no startup quarantine. No active user present before the ordinary
COLD advance_to21100 request1.

## Ordinary live connected result

Request1 reached21100/HELD; ordinary release_advance_hold request2 RELEASED
the clock before the test visit. PMTestPilot joined10:42:01 via the full pack,
then visited Clearwater140/68/-2, camera114/65/-12/yaw-90/pitch10. No NPC edits,
forged receipts, bypass or additional time advancement. The task-owned client
pm-r24-acceptance-player.service and R24 server remain available.

Before HOT admission the first two farmers had already harvested3 cells each
in COLD; progress did not begin with player arrival. Native field initialization
was initially330/508 writes and the first screenshot was Loading terrain,
not evidence of rendering success. Preparation later reached ACTIVE; personally
opened build/r24-clearwater-eye-current.png shows all three farmers, growing
harvested cells and remaining mature wheat. HUD/tutorial remains; no clean M3
visual acceptance is claimed from this exploratory frame.

Exact new-protocol sample: job2/r11085/t25745 retained the accepted physical
receipt for cell39, cause harvest-cell:job:site-harvest-7-wheat-field-2:1:39.
At r11326/t25929 the acceptance was cleared,20 completed crops vs19, same HOT
worker7-7/UUIDb96f2000-c03f-3032-bc4f-cac3de52fc7e and current body. A read-only
inspection of saved R24 field NBT then found ACTIVE/format8,52 retired cell
seals, zero pending WORK witnesses, and cell39's221-byte exact job2 seal with
no pending effect. This witnesses the independent accepted->physically sealed
->acknowledged path; no repeated crop yield or scene conflict in that sample.
Saved follow-up diagnostics: build/r24-acceptance-live-ack.jsonl.

The scoped defect correction is delivered. Focused recovery tests, not this
live sample, cover the crash-between-seal-and-ACK interleaving. No live crash,
full restart/cycle/epic acceptance or stable performance guarantee is claimed.
Implementation/release clean; pack still only untracked .f0v-baseline/;
original nested checkout's23 existing dirty entries untouched. Governance WIP
retained separately, no push.
