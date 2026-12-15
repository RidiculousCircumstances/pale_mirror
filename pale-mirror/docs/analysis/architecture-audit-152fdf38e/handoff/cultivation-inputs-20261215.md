# CYCLE-03 / FIELD-01 / FIELD-02 · 15 December 2026

Basee72b3120d54c0198c30205a2d8d70574504cb404.
Resultb957267b20520241efbcbaf52cb33f990989ff56; verified and deployed.
Original audit matrix/queue152fdf38e unchanged.

## CYCLE-03 / S1467: researched, retain

The helper→coordinator edge is only the immutable nested Input type. No helper
calls coordinator behavior. The input already represents one snapshot; release
ownership is singular. Actual accessed fields:

| Consumer | Input reads |
| --- | --- |
| ProductionEquipmentReview.advance | authority,station,actuation,coldActor,produced,equipment,equipmentAction,equipmentRejected,tick |
| ProductionMaintenanceReview.advance | authority,station,equipment,equipmentAction,equipmentRejected,tick |
| ProductionEquipmentReview.relinquish | authority,tick |

A nine-field record would duplicate almost half the19-field public Input and
add three conversions, without removing behavioral coupling. An accessor
interface avoids copies but adds another abstract contract solely to erase a
type-only graph edge, without an independent consumer. Retain the current input.
No new projection, mutation, cache or second release implementation.
The retired-item maintenance branch is materially different: it creates activity
release while preserving equipment transport. Common relinquish clears its
reservation/request. Merging those releases would change behavior.
Read-only independent review confirms the actual fields and distinct effects.
No new tests/game experiment for this unchanged source conclusion.

## FIELD-01 / H13

SELECT_CELL is now one private transition method in CultivationWorkReview. Same
state/rules/input/job/tool/tick references; no repeated source lookup, allocation
or extra evaluation before the branch. fieldBoundary remains canonical:
closed quota unloads cargo or returns tool, sowing/current work may continue,
partial labour can unload/recover its cursor, stale cells retire before new
selection, another worker cannot acquire the same cell, harvested output needs
source/tool backing. UUID is created only for the original TO_CELL transition.
All early returns and following labour accrual remain at original positions.
Temporary source expansion exactly reproduces the previous whole class modulo
whitespace; receipt field-cell-equivalence.json in implementation ignored build.

## FIELD-02 / H04

Entry still removes actor from readyActors, then respects an exclusive reply
before other preparation: a nonempty input batch plus incomplete EFFECT or
native ACKNOWLEDGE wakes this actor once and returns. The predicate is now named;
its expression exactly matches the original, field-worker-equivalence.json.

missingWorkerObservation checks person→authorityView→bodyView→actuationFacts,
short-circuiting at first missing prerequisite. Assigned jobs still only return;
only a new offer is refused. home.wake/refuseOffer, retained/tentative state,
selection and later healthy-path reads remain at the original positions.
The old new-offer reason expression reread authority/body after the failed guard:
a concurrently arriving/disappearing publication could select a different reason
than the prerequisite actually seen missing. Now the first observed absence
supplies the reason without those classification rereads. This reduces reads;
it does not claim atomicity of different owner publications. Reason does not
select another recovery policy: decline/retire and next-tick retry are unchanged.

## Checks

50 cases PASS;1 explicitly skipped existing journal integration case:
consumerRepliesDoNotReleaseTheFieldBeforeBothDirectoryPublications requires
PM_OWNER_JOURNAL_TEST_CONFIG. Counts:staffing6,harvestadmission6,
selectionattempt4,preparationadmission3,ownercontinuation28PASS/1SKIP,
fieldselections3. Main/test/pilot compile PASS. Existing cases cover quota/cargo,
sowing,limited output,stale cursor,partial work,shift boundary,recovery and earned
results. No test change needed;no retired test path revived.
Evidence build/architecture-audit/field-checks.log,field-verification.json and
field-{cell,worker}-equivalence.json. No test failure this series. Independent
review found no regressions;all edits/checks/delivery by main.
Two Java files49added/37deleted,net+12;no new file/type/framework.
No full-suite/performance/nativephysicalgameplay/product acceptance claim.
Graph stale/partial;source/Serena exact symbols authoritative.
Native kernel unchanged/reused;freshRust unavailable/notclaimed.
Existing GEO-02 projection mismatch/general guardrail size failures remain.

## Host OOM and paired recovery

Before this series' heavy tests started, e72b3120d Java2058105 was killed by GLOBAL
host OOM at15December15:46:30UTC. Initial service state was still active while stop
was being requested;baseline.stop found Java already gone and correctly refused
fresh native-save certification. No concurrent solver/test JVM from this series.
Available host memory was1.9GiB before kill,21GiB after it. This incident shows
that stopping before heavy tests alone does not resolve overall host pressure;
no application leak or fixed memory cause is claimed.
Evidence field-host-oom.log,field-stop.log. Restored BOTH world and database via
pack baseline tool from immutable joint stop-1797240366-70600550;3.8sPASS.
Installed e72b identity retained during recovery. after-stop validated the
restored stopped pair/retained owner receipt, not the unsaved lost runtime.
field-joint-restore.json/log and field-restored-stop.log. Later game progress was
rolled back as authorized. No isolated DB/world replacement or invented save.
--max-workers=1,server remains stopped during heavy checks.151GiBfree before
restore/staging. Host capacity risk remains OPS-01;not an application regression
introduced by this refactor. Runtime/config/schema unchanged.

JAR/verifyPackagedJar PASS,clean source ref. Preflight183-file pack index,
publish and checksum-pinned installation PASS;Visuals/nativekernel unchanged.
InstalledSHA256a7fb7124e16eb60456f920baff55dbab7d2b1b4fe14e67c8cfca8fdd22c83a3a.
SHA512483819f052982328cb93e3d9b6785d0407b981380b42edee0bdc2d125cf46d7e1bb46bd671a5b10422779f4a5b14da7f252e3ae8efa17775620e3b5c93bf5640.
FreshdeployverifyPASS notBefore1797349938,port25565,
far-frontier-v3-live.service MainPID2137122,actualJava2137147.
Processd22ab25d-7945-4c58-8f13-5efb9222648a,
worldInstance3b6f6706-4880-47a0-be14-44ab30f5b3d1.
At3806REGISTERED,recovered330/failed0/conflicted0,security12recovered/failed0.
Runtime/home/rd/far-frontier-server,worldnatural-causal-handoff-seed140-20261214,
DBpm_main_causal_handoff_20261214. Fresh compatible resume bound to old697853303...
after restored stopped-pair certification. Later game progress rolledback.
Evidence field-{package,preflight,publish,install,deployment-verify}.log,
field-live-status.json,field-final-receipt.json. Hostavailable9.2GiBafterstartup;
this does not close the overallhostcapacity/OOM issue. No test/client/display/
capture remains. Source/packtrackedclean,unrelated governance WIP/originalaudit
and pack.f0v-baseline preserved. No SSH/push/unrelated WIP/config/schema edit.
