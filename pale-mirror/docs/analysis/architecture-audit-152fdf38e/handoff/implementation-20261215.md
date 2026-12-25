# Architecture implementation, 15 December 2026

## DEL-01

Checkpoint a2a253c0f removes P007 labour() and P031 routeAdvice(Supplier).
Independent full-word source searches and Serena route references found no consumers.
Active labour(List) and routePlan with water crossing remain. Route tests 6/6,
single HOT navigation architecture 1/1 passed. OwnedProductionDemandTest had two
failures, resumed result identity and station-local grain exposure, in the broad
first-series run. The removed method had no caller. No full suite claim.

## FIX-01

Checkpoint 2161451bd declares MEDICAL/MEDICINE zero-demand ports in both fixtures,
including the mismatched-capability negative scenario. That negative test passes.
All 11 actual tests were executed, 4 passed and 7 failed. The card's 21-test count
does not match the current file. Four failures expect 3/1 workers but see zero.
Current HumanPopulation.bootstrap intentionally leaves residents empty.
FrontierComponentValidation.validateResidentOwnership forbids populating this
legacy world state. Two real-policy tests fail because ProductionStationSelection
rejects competing usable machines. The conflict test fails inside its old harvest
helper before a job is admitted (Index 1 Size 1). Replacing its crop address cannot
fix that failure and that speculative edit was removed.

The card needs adaptation to independent ResidentAuthorityState,
SettlementEconomyEvent.Staffed and the common allocate input. Existing meaningful
obligations must be mapped before deleting these seven stale scenarios.
CultivationStaffingScopeTest passed all five current cases, including final
whole-cell output. Staffing implementation has not been changed.

## ECO-01 and ECO-02

Independent read-only review found a reachable publication ordering.
After reconciliation Read confirms plan N and productionAdmitted=N, the economy
handle can be updated before ResourcePublished(N). If station preparation is
also delayed, its revision remains r. The stock view still has plan M without
the promised order. The new projection can drop the economy fallback without a
matching completion and prepare another cap under sequence r+1 and the same
output. admit previously skipped the key through existing, retaining its old
charge. Binding a larger operation then violates observe.

This is a source-proven permissible ordering. The crash at 11:36:48 +05 on
15 December has the matching exception and call chain but no conflicting order
fields, so its exact cause remains unproven.

The patch gates common capture on identical economy/stock plans and admitted
sequence, retaining completed preparation until publication. The economic state
for this comparison comes from the captured manufacturing input. Both initial
adoption and continuation use common capture. Stock notifications now compare
the whole allocation plan in the existing notification map, providing a wakeup
even when consumption commitments are unchanged. Known charge identity/recipe/cap
is checked before the existing-order exemption.

Focused verification passed 32 ProductionStationOwnerTest cases and one
publication handoff case. Coverage includes exact repetition, 1→2 and 2→1
rejection with and without existing IDs, partial binding refund, disappearing
work, refinement and repeated repair. The publication test checks initial state,
economy ahead, stock ahead, and aligned continuation. A full actor reconciliation
and native server acceptance remain unverified.

## Environment and evidence

Implementation build/architecture-audit retains first-series.log,
first-series-verified-native.log, economy-handoff.log, economy-handoff-focused.log
and package.log. Initial verification lacked cargo. The unchanged native kernel
was reused from build/resources, SHA256
c3b8d3d1bde78133bdd7d05a80cd06c626f82ecaaa004df302b4157205995928,
identical to the installed baseline JAR member. Commands explicitly excluded
buildNativeNavigation. This verifies Java changes against that kernel and does
not claim a fresh Rust build. Server is inactive following the allowance failure.
Packaging and verifyPackagedJar passed. Delivery is pending.

## Delivery

ECO-02 checkpoint 2dbf86bd7 passed independent read-only review with no supported
regression. Pack commits 0c414c7 and a8b377c explicitly bind an accepted
configuration change through clean resume and later recovery. Eleven pack
boundary tests pass, including rejection of missing/wrong previous configuration
and absence of compatibility metadata during recovery.

Installation initially used the wrong Visuals artifact and default terrain mode.
The default mode refused the existing natural world. Reinstalled with natural mode.
Visuals was restored to exact baseline SHA256
80a1d30a46e686d25079d6d72e36d150aa12170f0d51b4bed922d6e6725bb5e9.
The installer changed config semantics from fingerprint 1a56965e... to d49639fd...
The explicit compatibility update records this choice. Runtime settings are now
the pack's natural C2ME profile. No claim of controlled performance comparison.

Restored paired point stop-1797240366-70600550 before installation, so later
game progress is rolled back. The first restart exposed the additional recovery
binding requirement, fixed in a8b377c. Recovered its compatibility metadata from
the successful explicit clean-resume receipt and exact recorded hashes.

Deployment verification PASS, Java process PID25527, processInstance
b689a35c-1543-4f7c-a269-ed996a8bfb49, same worldInstance
3b6f6706-4880-47a0-be14-44ab30f5b3d1, 330 recovered residents, zero failed/conflicted.
Installed game SHA256 820661cd4731e1322c0c4e532e8714fdc95151c741eb7d8032332fb02c5156e3.
Game reports REGISTERED, economic choice publication in progress. This establishes
fresh startup and recovery, not sustained production or reproduction of the
original exception. Runtime remains active for normal use.
