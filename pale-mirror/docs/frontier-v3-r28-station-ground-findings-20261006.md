# R28 quarantine: authored facility station missing from common ground

## Confirmed cause and exact reproduction

R28 quarantined at 2026-10-06T08:17:14Z during resident meal progress.
Recovered read-only from the retained snapshot revision41789/tick45000 plus
283 WAL records: revision42072/tick45135. The historical installed artifact
was `ad7d68d9`, state254/envelope98, SHA512:
`f98a040f72bd6a2b97e0f2a6ae96db6636fb1b57d89c7476cadad6c0cdce5ed54e14a945a0ef112ac077d020b1616c712afe27771bbf652832de444bcf408dcc`.

`resident:2-9` was at workshop work station support(-142,64,-324).
Its accepted 63-support meal route next crossed the input station(-142,64,-325).
Both stations have authored physical floors at y64. `SettlementPedestrianGround`
registered the facility ingress but omitted `FacilityTraversalPort.stations()`;
the common geometry therefore fell back to natural terrain y63. Refining only
the exact retained departure allowed the first cell, but the reducer rejected
the next station with `accepted pedestrian route differs from current known geometry`.
There was no witnessed physical delta at that support.

## Repair boundary

Register all nominal facility stations in the existing common ground provider,
alongside ingress. No meal-specific geometry, relaxed reducer, new body writer,
cache workaround, state repair or alternate route authority. Passage permission
and witnessed damage remain independently enforced. Existing graybox projection
preserves station floor semantics/ownership when a support already exists.
No canonical schema change; retained R29 can restart normally.

## Verification and limits

- Two focused regressions failed on the original implementation and passed with
  the repair: every facility station agrees with authored support while entry
  remains permission-bound; the exact R28 workshop meal departure is accepted
  and payload-replayed without a planner cache. Floor loss and stale departure
  still reject the accepted step.
- Offline differential uses the exact historical artifact/codecs and immutable
  R28 save, replacing only the compiled common provider on the probe classpath.
  Original: accepted0/failure1, exact actor fails. Fixed: accepted1/failure0,
  exact actor accepted. Historical world files are untouched. This is not a
  restored R28 production server or native visual acceptance.
- Expanded focused run:58/59 passed, including16/17 graybox tests; guardrails
  and NeoForge compileTestJava passed. The remaining legacy convoy fixture
  `activeConvoyFormationAndCargoHaveExactPlannedSupportAcrossTheWholeCarriageway`
  fails at tick6549 in `OperationAssemblyCorridor.compileJoint` before its
  assertion. A scoped original-provider baseline fails identically. That
  distinct preexisting assembly issue is unresolved; do not claim the entire
  graybox suite green or silently disable the test.
- Final affected rerun/result and deployed identity are recorded in CONTINUITY.
  Native end-to-end group/meal and manual visual acceptance remain unproved.

Local read-only probe: implementation Gradle root `build/R28NavigationProbe.java`;
historical classpath `build/r28-nav-probe` plus the archived JAR. Fixed differential
prepends `build/r28-fixed-probe`, compiled solely from SettlementPedestrianGround.
Assertions explicitly require the original exact failure or fixed exact success.
