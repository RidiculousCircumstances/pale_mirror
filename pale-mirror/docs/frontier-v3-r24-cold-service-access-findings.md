# R24: COLD service approach mutual blocking

Established by read-only live inspection and evaluation of existing pure owners
against one persisted snapshot. No runtime repair, client visit, tick advance,
server restart or production source change in this diagnosis.

Runtime R24/source00ec6962, canonical248, service invocation
d77d96dfef564a169052a81e8555d717. Exact snapshot:
`frontier-v3-uae-r24-20261005/frontier-v3/frontier_graybox/snapshot-00000000000000222492.bin`,
revision222492/tick139200. The diagnostic helper decoded the checksummed snapshot
and evaluated owners on that immutable state; it did not open a mutable store,
write world files or replay a hypothetical outcome as native evidence.

## Exact dependency cycles

Settlement5: meal resident5-12, started132035, ENTERING and serviceAvailable=true.
Its retained COLD route ends at support(-346,64,12), just outside the shared
access boundary. waitingStationAvailable=false because farmer resident5-1
occupies that support (body(-346,65,12)). The farmer owns job6, goalDEPOT_SERVICE,
but HarvestServiceAccess.available=false. The food claimant cannot commit its
approach arrival; the worker cannot continue its delivery approach.

Settlement11: meal resident11-1, started97965, is OCCUPIED because its body
support(133,63,353) is on the escape perimeter, not the service socket. Its
retained route ends at support(133,63,354), occupied by baker resident11-9,
job production-food-expansion-0d4c10126df0bcfdae4a81b0fe692cc0/DEPOT_DELIVERY.
Meal serviceAvailable=true, waitingStationAvailable=false; baker serviceAvailable=false.
At the route's due instant+1 both exact food winners produce a MOVE ColdStep
without nextSurface, not an admitted arrival. Their waiting peers remain held;
resident5-24 has been retained since68105, resident11-31 since121271.

Other meals in settlement5 sometimes progress (claims15->13/bread125->123),
so this is not a whole-world or permanent whole-queue deadlock. It is an exact
cyclic dependency and recurring route-interruption loop that prevents particular
turns and starves their waiting peers despite available food. No unknown chunks,
food shortage, slow TPS or orphaned field-cell acceptance is inferred as its cause.

## Connected source contradictions

- ResidentMealProcess.routeToBoundary truncates a complete semantic entrance
  route to an intermediate point immediately before the service boundary.
- arrivedTravelStep treats that intermediate point as an exclusive destination;
  ResidentMealKnownNavigation.waitingStationAvailable rejects another actor's
  position through ServiceDestinationClaims.forImmediateExit.
- reduceColdStep handles the rejected intermediate arrival by preserving the
  pre-arrival position and removing coldTravel; the same route can be selected
  again, without any mechanism resolving the blocking participant.
- ResidentMealServiceAccess labels an approach to the escape perimeter ENTERING
  and a MOVE actor standing on it OCCUPIED. ServiceAccessCoordinator denies WORK
  whenever such a self-care claimant owns that turn.
- BakeryProcess.coldBlocker gates the entire DEPOT_PICKUP/DEPOT_DELIVERY phase
  on service availability. ResourceSiteHarvestPlanning likewise gates the
  DEPOT_SERVICE goal before movement. Thus the participant blocking the approach
  is itself denied the progress that would remove the dependency.

The mismatch is between approach movement, temporary spatial occupancy and
exclusive service permission. An exclusive intermediate COLD route checkpoint
can be blocked by a lower-priority worker whose entire approach is denied by
that checkpoint's claimant. Permission arbitration does not resolve this cycle.
Correction must separate approach/clearance progress from the atomic service
turn and address participants through the shared navigation/execution/access
owners. Do not bypass physical custody, overlap exclusive final stations,
teleport, clear claims by timeout or special-case settlement/food identities.

## Retained evidence

Implementation pale-mirror/build/:
`r24-cold-meal-waits-latest.jsonl`, `r24-cold-access-diagnosis.jsonl`,
`r24-cold-access-snapshot-blockers.txt`, read-only helper `ColdAccessRead.java`.
The helper called planColdStep at the retained arrival instant+1 to discriminate
the rejection branch on immutable evidence; it did not move the live clock.
Native server tick sample100: mean0.2ms/P990.3ms. Task client remains stopped.
Two initial helper launches failed on JRE missing compiler and source-launch
classloader package access; ordinary JDK21 compile/run resolved the diagnostic
tool setup, not a product fault. No new product acceptance claimed.

## Authorized correction (2026-10-05)

The user authorized source repair. The shared coordinator now gives an existing
occupied owner its atomic turn before an incoming higher-priority visitor.
The registered meal capability distinguishes actual occupancy from escape-ring
transit. Its retained entrance journey ends at the semantic service socket;
only an actual waiting pocket, not an artificial penultimate route checkpoint,
is a separately exclusive approach destination.

Both COLD worker owners use the shared typed `mayAdvance` boundary policy:
outside transit can progress without a service turn; entry cannot. The API
rejects an absent/foreign current owner declaration. Farmer held-action planning,
movement planning and replay validation use the same entry policy; delivery
planning/reduction still require the actual turn. Baker transfer eligibility
and movement planning/reduction similarly separate approach from service.
Route diagnostics retain an explicit service-entry wait. HOT workers continue
to use the existing shared wait/clearance navigator, now with corrected incumbent
arbitration. No family introspection was added to the coordinator, no new queue,
durable field/schema, body writer or resource account was introduced.

Focused checks cover the exact old artificial-checkpoint cycle through confirmed
COLD meal consumption; occupied actual service remains denied, including while
its incumbent is a worker. They also exercise worker approach without permission,
forged owner rejection and the existing authority/physical-binding/recovery cases.
These are source/component results, not whole-world/native acceptance. Deployment
and actual prior-victim progress remain to be recorded below.

Final source slice:62/62 tests and guardrails PASS1m26, prepared-client FPS
test PASS213ms. Runtime fix private checkpoint:ebb054d8. Clean detached package
passed JAR verification, but `:neoforge:build` pulled the complete legacy test
inventory. Its one completed failure expected two WAL files for two events;
format2 intentionally stores both in one segment. State, revision, receipt,
idempotency and disk-resume assertions before that file-count assertion passed.
The test now asserts exactly recovered revisions[1,2], not a layout detail;
focused correction PASS14s, private test-only checkpointace0ccb5.

The broad run was stopped after4m44 when its active stack was
`SourceGrayboxPresentationPlanTest.everySourceClaimRemainsSpatiallyDistinctThroughoutTheSeededFirstYear`
inside legacy reference-market shortest-path processing, unrelated to this cut.
It reported698 completed/1 failed/1 skipped plus intentional JVM exit143.
This is NOT a green full gate. Completed reports are retained in the clean
release's build/r24-service-adapter-partial; fixed recovery and packaged artifact
are verified separately atace0ccb5, without another confidence aggregate.

## Deployment and scoped live result

Clean sourceace0ccb5ffb04cf8a3fc44d1550a8fc95253df91,
tree9bc4da9565351804f46d904b473a00791aee0a5c. Corrected recovery, guards,
JAR and verifyPackagedJar PASS10s at that detached ref. Artifact SHA512:
de52c258ccffe450ed35eb96cb826b35414e5db95ce1e229b95921b65d3d9829848c4eed1fb58e895667072f05240f873b81d35c2b1b6d6e0433e87360ba0857.
Visuals reused at its unchanged verified checksum; initial publication attempt
found no Visuals build in this detached checkout and replaced nothing. The
existing verified hosted Visuals was then used by the normal pack publisher.

Old invocation saved/stopped normally12:40:48. Installer archived the previous
JAR recoverably; no world deleted. The same R24/seed20260918065 is now running
invocatione6fcd2bb650b4749b8b458c93cab2a52, launcher1001841/start1791186068.
Fresh pack deploy verifier PASS; no quarantine/conflicts in the sampled interval.

No player connection or tick advance was used. On new buildr271819/t164159,
prior waiting resident5-24 is NOURISHED/1000; meal is retired at164120. Independent
idle-clearance travel is also retired by r272899/t164751. Predeploy evidence
showed its old claim68105 still STARVING at r258203/t157380; there is no exact
last-before-stop snapshot retained, so this is observed post-update recovery,
not an isolated fix-versus-restart causal experiment.

By r274756/t165845 settlement5 is SECURE, all25 nourished, hungry/starving0,
activeMeals0, stock225. Settlement11's admitted resident11-19 had a complete
semantic arrival on checksummed snapshotr273655/t165166, then consumed at165257;
at165844 it is NOURISHED, no meal or movement retained. That settlement's active
meals18->11 and nourished14->21 establish turnover, not a blocked intermediate
checkpoint. Remaining11 hungry/starving peers were still processing at this
sample; no whole-world/fairness/HOT visual or UAE completion is claimed.
Final read-only r276549/t167004: settlement11 nourished28/32, activeMeals4,
hungry3/starving1; settlement5 remains SECURE25/25. No quarantine;0 players.

Both source checkouts are clean, no push. Root pack retains only its existing
untracked baseline; original nested repository retains23 pre-existing changes.
Task client/display stayed OFF; disposable profiles now default20 FPS.
