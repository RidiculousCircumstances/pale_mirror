# Current REST seat recovery and terminal death

Source prerequisite5f084d454 plus connected terminal-death follow-up07684da2e.
This is a partial T4/T5 transfer, not closure of seating or DINING.

## Cause and decision

A recovered pending native ENTER could be invoked again after its former passenger
was already displaced. A pending intent is not permission to repeat a physical
mutation. The producer now grants a process-local, exact one-shot invocation only
from its own accepted preparation receipt. It consumes that permission before
third-party code, including UNKNOWN and exceptions. Recovery observes the exact
current passenger/body; positive standing may abandon the old intent without
claiming it never applied. Foreign/unknown carrier evidence retains the intent.
No additional receipt ledger or compatibility layer was added. Two producerless
native protocol enum keys REST_PLACE/SEAT_CONTACT were removed; the separate SDK
activity-duration declaration is unchanged. Startup diagnostics use the existing
registration Optional and report NOT_READY before namespace readiness.

Durable death can retire REST intent. Physical corpse occupancy remains under
the native seat provider, which excludes another actor at planning, readiness
and immediately before insertion. Death revokes the old body/activity authority;
live attempts are removed and a late accepted preparation receipt cannot grant
a new attempt to a deceased resident. Authority changes wake retained REST jobs,
not only SAFETY jobs. Seat retirement is not an UNUSED receipt or resource refund.
A proposed ResidentSeatRelease record/provider port/dead-job waiting protocol was
rejected and removed: it added chunk-load dependencies without a needed effect.
The rejected experiment failed compilation (nonexistent tombstone getter); its
diff/log remain ignored diagnostic evidence, not accepted implementation.
Read-only adviser independently corrected its earlier reservation-retention
premise. No extra timer, poll, store or death-recovery API remains.

Old T2119 stored a pending effect in global HumanPopulation.SeatState after routine
death. That representation is obsolete. Its live obligations move to current
ResidentBehaviourLifecycleTest (four real body-death stages with event/snapshot
recovery), one-shot native guard tests, and the actual native busy-chair check.
The historical method is removed; the other ten SeatedLeisure methods remain
pending their distinct obligations, not assumed covered.

## Evidence

-23focused JUnit executions PASS0SKIP: Lifecycle10, architecture10, native guard3;
57s build including compilePilot. Prior prerequisite22PASS retained separately.
-Native dying-passenger check1PASS788.7ms/30s: actual Villager death leaves it
mounted, another actor sees chair unavailable, vanilla terminal release makes
intact chair available. No forced stopRiding or fake corpse state.
-Native saved-passenger/unload check1PASS542.2ms/26s: exact pre-dismount contact
survives vehicle-tree serialization/root removal/passenger removal.
-Both native servers completed saves and exited normally (final logs retained).
-Patch check PASS. Existing global verifyJavaStyle fails on unchanged
PedestrianTransitionKnowledgeTest.java:104 (>250columns); no suppression added.
Architecture, architecture-contract, source-isolation and architecture-debt checks PASS; final compileTestJava PASS. Paired main/visuals artifacts verified from clean07684da2e;23recursiveJARs contain0/859retired production types; native library checksum unchanged. Delivery07684da2e verified: same world/namespace6576 restored;330+12REGISTERED0failed/conflicted; actualJava3014561/processd7e48dad-28f3-427c-a674-1d1ede5edeed;nativeRCONstop saved7521/pending0/all dimensions saved/actualJVMexit. No world/DB reset or restore. MainSHA256264e1f691c4529a4ce9c3b220efe442374e41ad791e60140498880f1a9dc15c5.

## Limits

DINING integration remains open: current household meal does not retain SeatUse.
The HOT corpse exclusion result does not license COLD entry over a physical
passenger. Meal/resource settlement must remain independent of seat retirement.
Full main suite, remaining T4/T8/T9 methods and final inventory remain open.
Native payload cuts and historical simulator retirement are retained unchanged.
