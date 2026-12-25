# Guard ammunition self-supply

Scope: economic ranged staffing and retained duties -> gross ammunition reserve
-> common production allocation -> existing timber/metal/cotton intermediate
recipes -> actual warehouse pickup -> native shot/depletion -> manufactured
replacement pickup and resumed shooting. Weapon manufacture/repair is a separate
next cut. Hive, trade, scheduler and COLD combat expansion remain excluded.

The dependency audit precedes changes:

- The legacy AmmunitionReserveSupply holds the useful reserve policy but reads
  FrontierWorldState. OwnedGuardAmmunitionDemand takes independent economic and
  security publications, reuses the configured ranged split/reserve, and issues
  no jobs. Retained active ranged appointments remain covered during staffing
  transitions. The target is gross: OwnedProductionDemand already counts carried
  and promised stock; subtracting that coverage here would count it twice.
- FrontierV3OwnedManufacturing composes the target beside bread/bandages through
  its existing SupplyPlanner. Cotton, forestry, mining, fuel and industry already
  consume its result. Capture economy/security explicitly and wait for their
  bootstrap publications instead of interpreting missing state as zero demand.
- Existing guard supply uses common stock custody, source selection and native
  transfer. Empty-stock selection previously returned before patrol/perception;
  skip source work when nothing is withdrawable. While actually preparing an
  available source, stop only this owned body's old movement so its captured
  departure remains stable. Preserve that intent across its own geometry read
  publications; current body/duty/stock/source facts still invalidate, and actual
  navigation/stock permission revalidate execution.
- Existing ranged preparation and shared native executor own ammunition decrement,
  weapon wear and projectile. Add confirmed shot lot identity to activity_trace
  after owner acknowledgement, not a second recorder or combat implementation.
- Extend economy graph with security publication and ammunition consumer/target;
  missing security remains UNKNOWN. No recipe copy or diagnostic mutation.

Focused questions: carried+stored reserve is covered once; actual consumption
reopens production; the same finite cloth cannot back both arrows and medicine;
missing publications cannot appear as satisfied zero demand. Native setup uses
ordinary natural genesis with finite two swords/one crossbow/32 arrows and raw
cotton/ore/timber/coal only. No forced doctor/guard/job/output. A bounded native
hostile target is a separately arranged combat prerequisite; it is not ordinary
world generation. Initial magazine and manufactured lots must be distinguished
through transfers, confirmed shot lot IDs and actual native/canonical counts.

No new actor, writer, persistence format, stock authority or scheduler. MAIN
adoption must use ordinary genesis without any pilot input and a fresh world/DB.

R71 exposed a connected omission during the shooting check: a one-point wound
started clinical suspension of the guard, but security only acknowledged its own
retirement requests. The external handoff remained pending after native healing.
The repair follows the existing authority protocol, not a clinical exception:
security closes its old stock borrow (retaining any admitted transfer until its
outcome), acknowledges ACTIVITY, acknowledges RESUMING_ACTIVITY for its exact
continuation, requests resumption after the patient releases authority, and
persists the successor GuardDuty execution. A closed old stock service becomes
one new borrow for that grant. The exact weapon loan and carried resources stay
owned. Physical effect quiescence remains the shared body owner's responsibility.
An addressed authority projection read restores the same continuation after owner
recovery; transient per-duty waits use Pekko timers and bounded appointment maps.

Relevant boundaries: GuardRecruitmentEvent/State/Codec, security's existing
authority publication handler and stock continuation, and the existing resident
authority read surface. No body, clinical, combat or equipment permission is
weakened. Protocol coverage rejects resumption before stock release completion
and a delayed previous-generation resumption. Native follow-up must establish
actual guarded-body return and manufactured-lot shooting, not just model states.

R71 component evidence (source e4767ddbe): native COLD manufactured 28 arrows
as lot:production-resident-1-27-7 via cloth_arrows, with exact intermediate lots
for cotton/thread/cloth, timber/planks/sticks and smelted iron/arrowheads. Complete
capture 67b462e6-5042-464f-ad59-16a0c78f714b has no internal sequence holes,
producer errors or JFR loss. Actual economical archer resident:1-10 took 32
initial arrows and fired three; both counts became 29 and weapon wear became 3.
These shots do not establish depletion/reload. Command-summoned enemies were
rejected by sterile-world entity admission, so the final method uses the existing
full-pack native client. R71 was normally stopped with saved dimensions/JVM0,
eight loaded roots unchanged and a retained paired capture; quiescence still
reported one pending operation. Do not describe that run as a clean whole-chain
acceptance. Receipts: build/ammunition-r71-20261117/{cold-production-lineage,
region-final,exit-root-check}.json and native-client-4.log/native-observe.log.

R72 (a9a4f6df3) established actual clinical return, generation 2 -> 4,
retained crossbow and all 32 initial arrows fired with matching native/canonical
empty inventories. Reload selection exposed a stricter duplicate check in
GuardRecruitmentRules: it required the original loan's successor generation.
Use ExactEquipmentState.borrowerMatches there, as the weapon-use path already
does; it retains exact actor/task/kind identity and rejects older generations.
The connected protocol test now reaches the real supply Drools gate after
resumption, accepts the retained weapon and rejects the stale body permission.
R72 receipts under build/ammunition-r72-20261117 include the initial partial
diagnostic failure (`response_too_large`), paired same-code restart, corrected
observer, actual shot/authority trace and unchanged eight loaded roots. The
native observer treats unavailable diagnostic fields as UNKNOWN. R72 does not
establish manufactured replacement pickup; R73 is the focused final follow-up.

R73 source034da0d27 closes that follow-up. Complete COLD/HOT captures
6f276f29-8cc0-42de-9c73-903591d56140 and
5105f213-a9ab-4cbe-834d-2e5bd52ba7b6 link actual cloth_arrows output
lot:production-resident-1-27-7 to the replacement shot. Economically appointed
resident:1-22 took 32 initial arrows, returned from clinical suspension with
generation 2 -> 4, fired all 32, took 28 manufactured arrows and fired one of
that exact lot. Native and canonical ammunition were both 27; crossbow damage
was 33. No internal capture holes, JFR loss, producer errors or duplicate effects.

The first HOT approach to equipment did not complete within the diagnostic
observation. Shared COLD travel arranged the already-appointed guard's arrival
at the warehouse; no actor teleport or forced appointment was used. Weapon
pickup, shooting, replacement pickup and the replacement shot were native HOT.
That initial HOT approach delay remains a separate investigation, not a result
established by this ammunition cut. All eight loaded roots stayed unchanged.
Normal stop saved all dimensions and retained paired image
stop-1794910124-221fc9a4; quiescence reported three pending operations, not zero.
The source and effect lineage receipts are in
build/ammunition-r73-20261117/ammunition-evidence.json.

Ordinary MAIN adoption uses fresh natural-ammunition-seed140-20261117,
DB pm_main_ammunition_20261117, namespace5817322b-8437-441f-b7fc-38c2494363f8,
without pilot input. Its closed bootstrap saved/quiesced with pending0, paired
capture/restore passed, then original access was restored. Exact installed and
published JAR, service, fresh graph and deployment verification are retained in
build/main-ammunition-20261117/deployment-receipt.json. No full migration,
weapon manufacture, scale or graphical acceptance claim follows from this cut.
